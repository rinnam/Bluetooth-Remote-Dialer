package com.bluetoothtelecom.remote.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.bluetoothtelecom.protocol.BluetoothConstants
import com.bluetoothtelecom.protocol.CallLogDataEvent
import com.bluetoothtelecom.protocol.CallStateEvent
import com.bluetoothtelecom.protocol.CallStateType
import com.bluetoothtelecom.protocol.DialCommand
import com.bluetoothtelecom.protocol.EndCallCommand
import com.bluetoothtelecom.protocol.ErrorEvent
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import com.bluetoothtelecom.protocol.PingCommand
import com.bluetoothtelecom.protocol.PongResponse
import com.bluetoothtelecom.protocol.ProtocolCodec
import com.bluetoothtelecom.protocol.ProtocolMessage
import com.bluetoothtelecom.protocol.SyncCallLogCommand
import com.bluetoothtelecom.remote.data.CallLogCacheRepository
import com.bluetoothtelecom.remote.data.RemotePreferences
import com.bluetoothtelecom.remote.data.SavedHostDevice
import com.bluetoothtelecom.remote.telecom.RemotePermissionHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter

enum class RemoteConnectionStatus {
    DISCONNECTED,
    RECONNECTING,
    CONNECTED
}

data class RemoteRuntimeState(
    val connectionStatus: RemoteConnectionStatus = RemoteConnectionStatus.DISCONNECTED,
    val connectedDeviceName: String? = null,
    val activeCallState: CallStateType = CallStateType.IDLE,
    val activePhoneNumber: String? = null,
    val callStartedAtMillis: Long? = null,
    val isSyncingCallLog: Boolean = false,
    val lastSyncTimestamp: Long? = null
)

class RemoteBluetoothManager(
    private val context: Context,
    private val preferences: RemotePreferences,
    private val callLogCache: CallLogCacheRepository
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val reconnectBackoffMs = longArrayOf(3_000L, 5_000L, 10_000L)

    private val _state = MutableStateFlow(RemoteRuntimeState())
    val state: StateFlow<RemoteRuntimeState> = _state.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private var connectionLoopJob: Job? = null
    private var heartbeatJob: Job? = null
    private var autoReconnectEnabled: Boolean = true
    private var wakeReconnectSignal: CompletableDeferred<Unit>? = null

    @Volatile
    private var activeSocket: BluetoothSocket? = null
    @Volatile
    private var activeWriter: BufferedWriter? = null
    @Volatile
    private var lastPongTimestamp: Long = 0L

    init {
        scope.launch {
            callLogCache.loadInitial()
        }
    }

    fun startIfHostConfigured() {
        if (preferences.savedHost.value != null) {
            autoReconnectEnabled = true
            RemoteBluetoothService.start(context)
            ensureConnectionLoopRunning()
        }
    }

    fun selectAndConnectHost(address: String, name: String) {
        preferences.saveHostDevice(address, name)
        autoReconnectEnabled = true
        RemoteBluetoothService.start(context)
        restartConnectionLoop()
    }

    fun reconnectNow() {
        val host = preferences.savedHost.value
        if (host == null) {
            _uiMessages.tryEmit("Chưa chọn thiết bị Máy A trong Cài đặt")
            return
        }
        autoReconnectEnabled = true
        RemoteBluetoothService.start(context)
        if (connectionLoopJob?.isActive == true) {
            wakeReconnectSignal?.complete(Unit)
        } else {
            ensureConnectionLoopRunning()
        }
    }

    fun disconnect() {
        autoReconnectEnabled = false
        connectionLoopJob?.cancel()
        connectionLoopJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        closeActiveSocket()
        _state.update {
            it.copy(
                connectionStatus = RemoteConnectionStatus.DISCONNECTED,
                connectedDeviceName = null,
                activeCallState = CallStateType.IDLE,
                activePhoneNumber = null,
                callStartedAtMillis = null,
                isSyncingCallLog = false
            )
        }
        RemoteBluetoothService.stop(context)
    }

    fun requestDialAsync(rawPhoneNumber: String) {
        scope.launch {
            dial(rawPhoneNumber)
        }
    }

    suspend fun dial(rawPhoneNumber: String): Result<String> {
        val sanitized = PhoneNumberNormalizer.sanitizeForDial(rawPhoneNumber)
        if (sanitized.isBlank()) {
            val msg = "Số điện thoại không hợp lệ"
            _uiMessages.tryEmit(msg)
            return Result.failure(IllegalArgumentException(msg))
        }

        val savedHost = preferences.savedHost.value
        if (savedHost == null) {
            val msg = "Chưa chọn thiết bị Máy A. Vui lòng vào Cài đặt để chọn."
            _uiMessages.tryEmit(msg)
            return Result.failure(IllegalStateException(msg))
        }

        if (!RemotePermissionHelper.hasBluetoothConnect(context)) {
            val msg = "Thiếu quyền BLUETOOTH_CONNECT"
            _uiMessages.tryEmit(msg)
            return Result.failure(SecurityException(msg))
        }

        if (_state.value.connectionStatus != RemoteConnectionStatus.CONNECTED) {
            autoReconnectEnabled = true
            RemoteBluetoothService.start(context)
            if (connectionLoopJob?.isActive != true) {
                ensureConnectionLoopRunning()
            } else {
                wakeReconnectSignal?.complete(Unit)
            }

            val connected = withTimeoutOrNull(3_000L) {
                _state.first { it.connectionStatus == RemoteConnectionStatus.CONNECTED }
            }
            if (connected == null) {
                val msg = "Không thể kết nối tới Máy A (${savedHost.name}) trong 3 giây"
                _uiMessages.tryEmit(msg)
                return Result.failure(IOException(msg))
            }
        }

        val sent = sendMessage(DialCommand(phoneNumber = sanitized, timestamp = System.currentTimeMillis()))
        if (!sent) {
            val msg = "Gửi lệnh gọi sang Máy A thất bại"
            _uiMessages.tryEmit(msg)
            return Result.failure(IOException(msg))
        }

        _state.update {
            it.copy(
                activeCallState = CallStateType.DIALING,
                activePhoneNumber = sanitized,
                callStartedAtMillis = it.callStartedAtMillis ?: System.currentTimeMillis()
            )
        }
        return Result.success(sanitized)
    }

    fun endCall() {
        scope.launch {
            if (_state.value.connectionStatus != RemoteConnectionStatus.CONNECTED) {
                _uiMessages.tryEmit("Chưa kết nối tới Máy A")
                return@launch
            }
            val sent = sendMessage(EndCallCommand(timestamp = System.currentTimeMillis()))
            if (!sent) {
                _uiMessages.tryEmit("Không gửi được lệnh kết thúc cuộc gọi")
            }
        }
    }

    fun syncCallLog() {
        scope.launch {
            if (_state.value.connectionStatus != RemoteConnectionStatus.CONNECTED) {
                _uiMessages.tryEmit("Chưa kết nối tới Máy A để đồng bộ lịch sử")
                return@launch
            }
            _state.update { it.copy(isSyncingCallLog = true) }
            val sent = sendMessage(
                SyncCallLogCommand(
                    limit = BluetoothConstants.DEFAULT_CALL_LOG_SYNC_LIMIT,
                    sinceTimestamp = 0L
                )
            )
            if (!sent) {
                _state.update { it.copy(isSyncingCallLog = false) }
                _uiMessages.tryEmit("Gửi yêu cầu đồng bộ lịch sử thất bại")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun getBondedBluetoothDevices(): List<SavedHostDevice> {
        if (!RemotePermissionHelper.hasBluetoothConnect(context)) return emptyList()
        val adapter = getBluetoothAdapter() ?: return emptyList()
        return runCatching {
            adapter.bondedDevices
                ?.map { device ->
                    SavedHostDevice(
                        address = device.address,
                        name = device.name?.takeIf { it.isNotBlank() } ?: device.address
                    )
                }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun isBluetoothEnabled(): Boolean {
        return getBluetoothAdapter()?.isEnabled == true
    }

    private fun getBluetoothAdapter(): BluetoothAdapter? {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter
    }

    private fun restartConnectionLoop() {
        connectionLoopJob?.cancel()
        heartbeatJob?.cancel()
        closeActiveSocket()
        ensureConnectionLoopRunning()
    }

    private fun ensureConnectionLoopRunning() {
        if (connectionLoopJob?.isActive == true) return
        connectionLoopJob = scope.launch {
            var attemptIndex = 0
            while (isActive && autoReconnectEnabled) {
                val host = preferences.savedHost.value
                if (host == null) {
                    _state.update {
                        it.copy(
                            connectionStatus = RemoteConnectionStatus.DISCONNECTED,
                            connectedDeviceName = null
                        )
                    }
                    break
                }

                val adapter = getBluetoothAdapter()
                if (adapter == null || !adapter.isEnabled || !RemotePermissionHelper.hasBluetoothConnect(context)) {
                    _state.update {
                        it.copy(
                            connectionStatus = RemoteConnectionStatus.RECONNECTING,
                            connectedDeviceName = host.name
                        )
                    }
                    waitForNextAttempt(reconnectBackoffMs[attemptIndex])
                    attemptIndex = (attemptIndex + 1).coerceAtMost(reconnectBackoffMs.lastIndex)
                    continue
                }

                _state.update {
                    it.copy(
                        connectionStatus = RemoteConnectionStatus.RECONNECTING,
                        connectedDeviceName = host.name
                    )
                }

                val connectedCleanly = connectAndRunSession(adapter, host)
                if (connectedCleanly) {
                    attemptIndex = 0
                }

                if (!isActive || !autoReconnectEnabled) break

                _state.update {
                    it.copy(
                        connectionStatus = RemoteConnectionStatus.RECONNECTING,
                        activeCallState = CallStateType.IDLE,
                        activePhoneNumber = null,
                        callStartedAtMillis = null,
                        isSyncingCallLog = false
                    )
                }

                val backoffDelay = reconnectBackoffMs[attemptIndex]
                attemptIndex = (attemptIndex + 1).coerceAtMost(reconnectBackoffMs.lastIndex)
                waitForNextAttempt(backoffDelay)
            }
        }
    }

    private suspend fun waitForNextAttempt(delayMs: Long) {
        val signal = CompletableDeferred<Unit>()
        wakeReconnectSignal = signal
        withTimeoutOrNull(delayMs) {
            signal.await()
        }
        wakeReconnectSignal = null
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectAndRunSession(
        adapter: BluetoothAdapter,
        host: SavedHostDevice
    ): Boolean {
        var socket: BluetoothSocket? = null
        return try {
            val device = adapter.getRemoteDevice(host.address)
            if (RemotePermissionHelper.hasBluetoothScan(context)) {
                runCatching { adapter.cancelDiscovery() }
            }
            socket = device.createRfcommSocketToServiceRecord(BluetoothConstants.APP_UUID)
            activeSocket = socket
            socket.connect()

            val connectedName = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: host.name
            lastPongTimestamp = System.currentTimeMillis()
            _state.update {
                it.copy(
                    connectionStatus = RemoteConnectionStatus.CONNECTED,
                    connectedDeviceName = connectedName
                )
            }

            val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
            writeMutex.withLock {
                activeWriter = writer
            }

            startHeartbeatLoop()
            sendMessage(
                SyncCallLogCommand(
                    limit = BluetoothConstants.DEFAULT_CALL_LOG_SYNC_LIMIT,
                    sinceTimestamp = 0L
                )
            )

            while (scope.isActive) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) continue
                ProtocolCodec.decode(line).onSuccess { message ->
                    handleIncomingMessage(message)
                }
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            _uiMessages.tryEmit("Thiếu quyền Bluetooth để kết nối Máy A")
            false
        } catch (_: IllegalArgumentException) {
            _uiMessages.tryEmit("Địa chỉ MAC Bluetooth không hợp lệ")
            false
        } finally {
            heartbeatJob?.cancel()
            heartbeatJob = null
            writeMutex.withLock {
                activeWriter = null
            }
            runCatching { socket?.close() }
            if (activeSocket === socket) {
                activeSocket = null
            }
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(BluetoothConstants.HEARTBEAT_INTERVAL_MS)
                val now = System.currentTimeMillis()
                if (now - lastPongTimestamp > BluetoothConstants.HEARTBEAT_TIMEOUT_MS) {
                    closeActiveSocket()
                    break
                }
                val sent = sendMessage(PingCommand(timestamp = now))
                if (!sent) {
                    closeActiveSocket()
                    break
                }
            }
        }
    }

    private suspend fun handleIncomingMessage(message: ProtocolMessage) {
        when (message) {
            is PongResponse -> {
                lastPongTimestamp = System.currentTimeMillis()
            }

            is CallStateEvent -> {
                if (!message.errorMessage.isNullOrBlank()) {
                    _uiMessages.tryEmit(message.errorMessage!!)
                }
                _state.update { current ->
                    val isOngoing = message.state == CallStateType.DIALING ||
                        message.state == CallStateType.OFFHOOK ||
                        message.state == CallStateType.RINGING

                    val nextStartTime = when {
                        message.state == CallStateType.OFFHOOK -> current.callStartedAtMillis ?: System.currentTimeMillis()
                        isOngoing -> current.callStartedAtMillis ?: System.currentTimeMillis()
                        else -> null
                    }

                    current.copy(
                        activeCallState = message.state,
                        activePhoneNumber = if (isOngoing) {
                            message.phoneNumber ?: current.activePhoneNumber
                        } else {
                            null
                        },
                        callStartedAtMillis = nextStartTime
                    )
                }
            }

            is CallLogDataEvent -> {
                callLogCache.replaceAll(message.items)
                _state.update {
                    it.copy(
                        isSyncingCallLog = false,
                        lastSyncTimestamp = System.currentTimeMillis()
                    )
                }
            }

            is ErrorEvent -> {
                _state.update { it.copy(isSyncingCallLog = false) }
                _uiMessages.tryEmit("Lỗi từ Máy A (${message.code}): ${message.message}")
            }

            else -> Unit
        }
    }

    private suspend fun sendMessage(message: ProtocolMessage): Boolean {
        val line = ProtocolCodec.encodeLine(message)
        return writeMutex.withLock {
            val writer = activeWriter ?: return@withLock false
            runCatching {
                writer.write(line)
                writer.flush()
                true
            }.getOrElse {
                closeActiveSocket()
                false
            }
        }
    }

    private fun closeActiveSocket() {
        runCatching { activeSocket?.close() }
        activeSocket = null
    }
}
