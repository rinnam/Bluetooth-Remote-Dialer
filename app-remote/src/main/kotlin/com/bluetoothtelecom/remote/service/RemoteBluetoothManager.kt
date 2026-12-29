package com.bluetoothtelecom.remote.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.bluetoothtelecom.protocol.AudioRoute
import com.bluetoothtelecom.protocol.AudioStateEvent
import com.bluetoothtelecom.protocol.BluetoothConstants
import com.bluetoothtelecom.protocol.CallLogDataEvent
import com.bluetoothtelecom.protocol.CallStateEvent
import com.bluetoothtelecom.protocol.CallStateType
import com.bluetoothtelecom.protocol.ClipboardSource
import com.bluetoothtelecom.protocol.ClipboardSyncEvent
import com.bluetoothtelecom.protocol.DialCommand
import com.bluetoothtelecom.protocol.EndCallCommand
import com.bluetoothtelecom.protocol.ErrorEvent
import com.bluetoothtelecom.protocol.GetSimListCommand
import com.bluetoothtelecom.protocol.OpenZaloCommand
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import com.bluetoothtelecom.protocol.PingCommand
import com.bluetoothtelecom.protocol.PongResponse
import com.bluetoothtelecom.protocol.ProtocolCodec
import com.bluetoothtelecom.protocol.ProtocolMessage
import com.bluetoothtelecom.protocol.SetAudioRouteCommand
import com.bluetoothtelecom.protocol.SimInfo
import com.bluetoothtelecom.protocol.SimListEvent
import com.bluetoothtelecom.protocol.SyncCallLogCommand
import com.bluetoothtelecom.remote.data.AutoClipboardManager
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
    val lastSyncTimestamp: Long? = null,
    val sims: List<SimInfo> = emptyList(),
    val audioState: AudioStateEvent? = null
)

class RemoteBluetoothManager(
    private val context: Context,
    private val preferences: RemotePreferences,
    private val callLogCache: CallLogCacheRepository,
    private val autoClipboardManager: AutoClipboardManager
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())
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
            _uiMessages.tryEmit("Chưa chọn thiết bị SIM trong Cài đặt")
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
                isSyncingCallLog = false,
                audioState = null
            )
        }
        RemoteBluetoothService.stop(context)
    }

    fun requestDialAsync(rawPhoneNumber: String) {
        scope.launch {
            dial(rawPhoneNumber, preferences.selectedSimSubscriptionId.value)
        }
    }

    suspend fun dial(
        rawPhoneNumber: String,
        subscriptionId: Int? = preferences.selectedSimSubscriptionId.value
    ): Result<String> {
        val sanitized = PhoneNumberNormalizer.sanitizeForDial(rawPhoneNumber)
        if (sanitized.isBlank()) {
            val msg = "Số điện thoại không hợp lệ"
            _uiMessages.tryEmit(msg)
            return Result.failure(IllegalArgumentException(msg))
        }

        if (!ensureConnectedOrReconnect(timeoutMs = 3_000L)) {
            return Result.failure(IOException("Không thể kết nối tới thiết bị SIM"))
        }

        val sent = sendMessage(
            DialCommand(
                phoneNumber = sanitized,
                subscriptionId = subscriptionId,
                timestamp = System.currentTimeMillis()
            )
        )
        if (!sent) {
            val msg = "Gửi lệnh gọi thất bại"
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

    suspend fun openZalo(rawPhoneNumber: String): Result<String> {
        val cleanPhone = PhoneNumberNormalizer.sanitizeForZalo(rawPhoneNumber)
        if (cleanPhone.isBlank()) {
            val msg = "Số điện thoại mở Zalo không hợp lệ"
            _uiMessages.tryEmit(msg)
            return Result.failure(IllegalArgumentException(msg))
        }

        if (!ensureConnectedOrReconnect(timeoutMs = 3_000L)) {
            return Result.failure(IOException("Không thể kết nối tới thiết bị SIM"))
        }

        val sent = sendMessage(
            OpenZaloCommand(
                phoneNumber = cleanPhone,
                timestamp = System.currentTimeMillis()
            )
        )
        if (!sent) {
            val msg = "Gửi lệnh mở Zalo thất bại"
            _uiMessages.tryEmit(msg)
            return Result.failure(IOException(msg))
        }

        val hostName = _state.value.connectedDeviceName ?: preferences.savedHost.value?.name ?: "thiết bị SIM"
        _uiMessages.tryEmit("Đang mở Zalo ($cleanPhone) trên $hostName")
        return Result.success(cleanPhone)
    }

    fun endCall() {
        scope.launch {
            if (_state.value.connectionStatus != RemoteConnectionStatus.CONNECTED) {
                _uiMessages.tryEmit("Chưa kết nối tới thiết bị SIM")
                return@launch
            }
            val sent = sendMessage(EndCallCommand(timestamp = System.currentTimeMillis()))
            if (!sent) {
                _uiMessages.tryEmit("Không gửi được lệnh kết thúc cuộc gọi")
            }
        }
    }

    fun setAudioRoute(route: AudioRoute) {
        scope.launch {
            if (_state.value.connectionStatus != RemoteConnectionStatus.CONNECTED) {
                _uiMessages.tryEmit("Chưa kết nối tới thiết bị SIM")
                return@launch
            }
            val sent = sendMessage(SetAudioRouteCommand(route = route, timestamp = System.currentTimeMillis()))
            if (!sent) {
                _uiMessages.tryEmit("Không gửi được lệnh chuyển âm thanh")
            }
        }
    }

    fun requestSimList() {
        scope.launch {
            if (_state.value.connectionStatus == RemoteConnectionStatus.CONNECTED) {
                sendMessage(GetSimListCommand(timestamp = System.currentTimeMillis()))
            }
        }
    }

    fun sendClipboard(text: String, isAutoSync: Boolean = false) {
        scope.launch {
            if (_state.value.connectionStatus != RemoteConnectionStatus.CONNECTED) {
                if (!isAutoSync) {
                    _uiMessages.tryEmit("Chưa kết nối tới thiết bị SIM để gửi clipboard")
                }
                return@launch
            }
            val sent = sendMessage(
                ClipboardSyncEvent(
                    text = text,
                    source = ClipboardSource.REMOTE_B,
                    timestamp = System.currentTimeMillis()
                )
            )
            val hostName = _state.value.connectedDeviceName ?: preferences.savedHost.value?.name ?: "thiết bị SIM"
            if (sent && !isAutoSync) {
                _uiMessages.tryEmit("Đã gửi clipboard sang $hostName")
            } else if (!sent && !isAutoSync) {
                _uiMessages.tryEmit("Gửi clipboard sang $hostName thất bại")
            }
        }
    }

    fun syncCallLog() {
        scope.launch {
            if (_state.value.connectionStatus != RemoteConnectionStatus.CONNECTED) {
                _uiMessages.tryEmit("Chưa kết nối tới thiết bị SIM để đồng bộ lịch sử")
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

    private suspend fun ensureConnectedOrReconnect(timeoutMs: Long): Boolean {
        val savedHost = preferences.savedHost.value
        if (savedHost == null) {
            _uiMessages.tryEmit("Chưa chọn thiết bị SIM. Vui lòng vào Cài đặt để chọn.")
            return false
        }

        if (!RemotePermissionHelper.hasBluetoothConnect(context)) {
            _uiMessages.tryEmit("Thiếu quyền BLUETOOTH_CONNECT")
            return false
        }

        if (_state.value.connectionStatus == RemoteConnectionStatus.CONNECTED) {
            return true
        }

        autoReconnectEnabled = true
        RemoteBluetoothService.start(context)
        if (connectionLoopJob?.isActive != true) {
            ensureConnectionLoopRunning()
        } else {
            wakeReconnectSignal?.complete(Unit)
        }

        val connected = withTimeoutOrNull(timeoutMs) {
            _state.first { it.connectionStatus == RemoteConnectionStatus.CONNECTED }
        }
        if (connected == null) {
            _uiMessages.tryEmit("Không thể kết nối tới ${savedHost.name} trong 3 giây")
            return false
        }
        return true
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
                        isSyncingCallLog = false,
                        audioState = null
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
            sendMessage(GetSimListCommand(timestamp = System.currentTimeMillis()))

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
            _uiMessages.tryEmit("Thiếu quyền Bluetooth để kết nối")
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
                        callStartedAtMillis = nextStartTime,
                        audioState = if (isOngoing) current.audioState else null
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

            is SimListEvent -> {
                _state.update { it.copy(sims = message.sims) }
                // Clear saved SIM selection if it no longer exists on Host A.
                val savedSim = preferences.selectedSimSubscriptionId.value
                if (savedSim != null && message.sims.none { it.subscriptionId == savedSim }) {
                    preferences.saveSelectedSim(null)
                }
            }

            is AudioStateEvent -> {
                _state.update { it.copy(audioState = message) }
            }

            is ClipboardSyncEvent -> {
                if (message.source == ClipboardSource.HOST_A && message.text.isNotBlank()) {
                    writeClipboardToLocalDevice(message.text)
                }
            }

            is ErrorEvent -> {
                _state.update { it.copy(isSyncingCallLog = false) }
                _uiMessages.tryEmit(message.message)
            }

            else -> Unit
        }
    }

    private fun writeClipboardToLocalDevice(text: String) {
        val hostName = _state.value.connectedDeviceName ?: preferences.savedHost.value?.name ?: "thiết bị SIM"
        autoClipboardManager.onIncomingClipboard(text) {
            _uiMessages.tryEmit("Đã đồng bộ clipboard từ $hostName")
            mainHandler.post {
                Toast.makeText(context, "Đã đồng bộ clipboard từ $hostName", Toast.LENGTH_SHORT).show()
            }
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
