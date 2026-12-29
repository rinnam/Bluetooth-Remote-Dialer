package com.bluetoothtelecom.host.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.bluetoothtelecom.host.ClipboardReadActivity
import com.bluetoothtelecom.host.HostApplication
import com.bluetoothtelecom.host.MainActivity
import com.bluetoothtelecom.host.R
import com.bluetoothtelecom.host.telecom.CallActionResult
import com.bluetoothtelecom.host.telecom.CallLogSyncResult
import com.bluetoothtelecom.host.telecom.CallStateMonitor
import com.bluetoothtelecom.host.telecom.HostPermissionHelper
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
import com.bluetoothtelecom.protocol.PingCommand
import com.bluetoothtelecom.protocol.PongResponse
import com.bluetoothtelecom.protocol.ProtocolCodec
import com.bluetoothtelecom.protocol.ProtocolMessage
import com.bluetoothtelecom.protocol.SetAudioRouteCommand
import com.bluetoothtelecom.protocol.SimListEvent
import com.bluetoothtelecom.protocol.SyncCallLogCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter

class HostBluetoothService : Service() {

    companion object {
        const val ACTION_START = "com.bluetoothtelecom.host.action.START"
        const val ACTION_STOP = "com.bluetoothtelecom.host.action.STOP"
        const val ACTION_SEND_CLIPBOARD = "com.bluetoothtelecom.host.action.SEND_CLIPBOARD"
        const val EXTRA_CLIPBOARD_TEXT = "extra_clipboard_text"

        private const val CHANNEL_ID = "host_bluetooth_channel"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, HostBluetoothService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, HostBluetoothService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun sendClipboard(context: Context, text: String) {
            val intent = Intent(context, HostBluetoothService::class.java).apply {
                action = ACTION_SEND_CLIPBOARD
                putExtra(EXTRA_CLIPBOARD_TEXT, text)
            }
            context.startForegroundService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    private lateinit var app: HostApplication
    private lateinit var callStateMonitor: CallStateMonitor

    private var serverJob: Job? = null
    private var delayedSyncJob: Job? = null

    @Volatile
    private var activeServerSocket: BluetoothServerSocket? = null
    @Volatile
    private var activeClientSocket: BluetoothSocket? = null
    @Volatile
    private var activeWriter: BufferedWriter? = null

    override fun onCreate() {
        super.onCreate()
        app = application as HostApplication
        createNotificationChannel()

        callStateMonitor = CallStateMonitor(this) { state, phoneNumber, transitionedToIdle ->
            app.stateStore.updateCallState(state.name, phoneNumber)
            serviceScope.launch {
                sendMessage(
                    CallStateEvent(
                        state = state,
                        phoneNumber = phoneNumber,
                        errorMessage = null
                    )
                )
                if (state == CallStateType.OFFHOOK) {
                    sendMessage(app.audioRouteController.getCurrentAudioState())
                }
                if (transitionedToIdle) {
                    schedulePostCallLogSync()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                app.stateStore.addLog("Service", "Đã dừng Host Service")
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SEND_CLIPBOARD -> {
                val text = intent.getStringExtra(EXTRA_CLIPBOARD_TEXT)
                promoteToForeground("Đang duy trì kết nối Bluetooth...")
                app.stateStore.setServiceRunning(true)
                callStateMonitor.start()
                startAcceptLoopIfNeeded()
                if (!text.isNullOrBlank()) {
                    serviceScope.launch {
                        val targetName = app.stateStore.state.value.connectedDeviceName ?: "thiết bị điều khiển"
                        val sent = sendMessage(
                            ClipboardSyncEvent(
                                text = text,
                                source = ClipboardSource.HOST_A,
                                timestamp = System.currentTimeMillis()
                            )
                        )
                        if (sent) {
                            app.stateStore.addLog("CLIPBOARD", "Đã gửi clipboard sang $targetName (${text.take(24)})")
                        } else {
                            app.stateStore.addLog("CLIPBOARD Lỗi", "Chưa có thiết bị kết nối", isError = true)
                        }
                    }
                }
                return START_STICKY
            }
        }

        promoteToForeground("Đang chờ kết nối Bluetooth...")
        app.stateStore.setServiceRunning(true)
        callStateMonitor.start()
        startAcceptLoopIfNeeded()

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        callStateMonitor.stop()
        delayedSyncJob?.cancel()
        serverJob?.cancel()
        closeSockets()
        app.stateStore.setServiceRunning(false)
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAcceptLoopIfNeeded() {
        if (serverJob?.isActive == true) return
        serverJob = serviceScope.launch {
            val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter: BluetoothAdapter? = bluetoothManager?.adapter

            if (adapter == null) {
                app.stateStore.addLog("Bluetooth", "Thiết bị không hỗ trợ Bluetooth", isError = true)
                stopSelf()
                return@launch
            }

            while (isActive) {
                if (!HostPermissionHelper.hasBluetoothConnect(this@HostBluetoothService)) {
                    app.stateStore.addLog("Quyền", "Thiếu quyền BLUETOOTH_CONNECT", isError = true)
                    updateNotification("Thiếu quyền Bluetooth để lắng nghe")
                    delay(3_000L)
                    continue
                }

                if (!adapter.isEnabled) {
                    app.stateStore.setListening()
                    updateNotification("Bluetooth đang tắt - Hãy bật Bluetooth")
                    delay(3_000L)
                    continue
                }

                var serverSocket: BluetoothServerSocket? = null
                try {
                    app.stateStore.setListening()
                    updateNotification("Đang chờ kết nối Bluetooth...")
                    @SuppressLint("MissingPermission")
                    serverSocket = adapter.listenUsingRfcommWithServiceRecord(
                        BluetoothConstants.SPP_SERVICE_NAME,
                        BluetoothConstants.APP_UUID
                    )
                    activeServerSocket = serverSocket

                    val clientSocket = serverSocket.accept()
                    runCatching { serverSocket.close() }
                    activeServerSocket = null

                    handleClientSession(clientSocket)
                } catch (e: IOException) {
                    if (isActive) {
                        app.stateStore.addLog(
                            "Socket",
                            "Ngắt kết nối hoặc lỗi lắng nghe: ${e.message ?: "IOException"}",
                            isError = true
                        )
                    }
                    delay(1_000L)
                } catch (e: SecurityException) {
                    app.stateStore.addLog("Quyền", "SecurityException Bluetooth: ${e.message}", isError = true)
                    delay(3_000L)
                } finally {
                    runCatching { serverSocket?.close() }
                    activeServerSocket = null
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun handleClientSession(socket: BluetoothSocket) {
        activeClientSocket = socket
        val remoteName = runCatching { socket.remoteDevice?.name }.getOrNull() ?: "Thiết bị điều khiển"
        val remoteAddress = runCatching { socket.remoteDevice?.address }.getOrNull()

        app.stateStore.setConnected(remoteName, remoteAddress)
        app.stateStore.addLog("Kết nối", "Đã kết nối với $remoteName (${remoteAddress ?: "?"})")
        updateNotification("Đã kết nối với $remoteName")

        try {
            val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
            writeMutex.withLock {
                activeWriter = writer
            }

            // Automatically push active SIM list upon successful connection.
            pushSimList()

            while (serviceScope.isActive) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) continue
                ProtocolCodec.decode(line)
                    .onSuccess { message -> handleIncomingMessage(message) }
                    .onFailure { err ->
                        app.stateStore.addLog(
                            "Giao thức",
                            "Không đọc được gói tin: ${err.message}",
                            isError = true
                        )
                    }
            }
        } finally {
            writeMutex.withLock {
                activeWriter = null
            }
            runCatching { socket.close() }
            activeClientSocket = null
            app.stateStore.setListening()
            app.stateStore.addLog("Kết nối", "Mất kết nối với $remoteName, quay lại lắng nghe")
            updateNotification("Đang chờ kết nối Bluetooth...")
        }
    }

    private suspend fun handleIncomingMessage(message: ProtocolMessage) {
        when (message) {
            is PingCommand -> {
                sendMessage(PongResponse(timestamp = System.currentTimeMillis()))
            }

            is DialCommand -> {
                val simSuffix = message.subscriptionId?.let { " (SIM subId=$it)" } ?: ""
                app.stateStore.addLog("DIAL", "Nhận lệnh gọi: ${message.phoneNumber}$simSuffix")
                when (
                    val result = app.callController.placeCall(
                        rawPhoneNumber = message.phoneNumber,
                        commandTimestamp = message.timestamp,
                        subscriptionId = message.subscriptionId
                    )
                ) {
                    is CallActionResult.Success -> {
                        val number = result.sanitizedNumber ?: message.phoneNumber
                        callStateMonitor.setActiveNumberHint(number)
                        app.stateStore.updateCallState(CallStateType.DIALING.name, number)
                        sendMessage(
                            CallStateEvent(
                                state = CallStateType.DIALING,
                                phoneNumber = number,
                                errorMessage = null
                            )
                        )
                    }

                    is CallActionResult.Failure -> {
                        app.stateStore.addLog("DIAL Lỗi", result.message, isError = true)
                        sendMessage(ErrorEvent(code = result.errorCode, message = result.message))
                        sendMessage(
                            CallStateEvent(
                                state = CallStateType.IDLE,
                                phoneNumber = message.phoneNumber,
                                errorMessage = result.message
                            )
                        )
                    }
                }
            }

            is EndCallCommand -> {
                app.stateStore.addLog("END_CALL", "Nhận lệnh kết thúc cuộc gọi")
                when (val result = app.callController.endCall()) {
                    is CallActionResult.Success -> Unit
                    is CallActionResult.Failure -> {
                        app.stateStore.addLog("END_CALL Lỗi", result.message, isError = true)
                        sendMessage(ErrorEvent(code = result.errorCode, message = result.message))
                    }
                }
            }

            is SyncCallLogCommand -> {
                app.stateStore.addLog("SYNC_CALL_LOG", "Đồng bộ lịch sử (limit=${message.limit})")
                pushCallLog(limit = message.limit, sinceTimestamp = message.sinceTimestamp)
            }

            is OpenZaloCommand -> {
                app.stateStore.addLog("OPEN_ZALO", "Mở Zalo cho số: ${message.phoneNumber}")
                when (
                    val result = app.zaloLauncher.openProfile(
                        rawPhoneNumber = message.phoneNumber,
                        isAppInForeground = app.stateStore.state.value.isUiForeground
                    )
                ) {
                    is CallActionResult.Success -> Unit
                    is CallActionResult.Failure -> {
                        app.stateStore.addLog("ZALO Lỗi", result.message, isError = true)
                        sendMessage(ErrorEvent(code = result.errorCode, message = result.message))
                    }
                }
            }

            is SetAudioRouteCommand -> {
                app.stateStore.addLog("AUDIO_ROUTE", "Chuyển âm thanh sang: ${message.route}")
                val audioState = app.audioRouteController.setAudioRoute(message.route)
                sendMessage(audioState)
            }

            is GetSimListCommand -> {
                app.stateStore.addLog("GET_SIM_LIST", "Gửi danh sách SIM")
                pushSimList()
            }

            is ClipboardSyncEvent -> {
                if (message.source == ClipboardSource.REMOTE_B && message.text.isNotBlank()) {
                    val remoteName = app.stateStore.state.value.connectedDeviceName
                    app.autoClipboardManager.onIncomingClipboard(message.text, remoteName)
                    app.stateStore.addLog(
                        "CLIPBOARD",
                        "Nhận từ ${remoteName ?: "thiết bị điều khiển"}: ${message.text.take(24)}"
                    )
                }
            }

            else -> Unit
        }
    }

    private suspend fun pushSimList() {
        val sims = app.simManager.getActiveSims()
        sendMessage(SimListEvent(sims = sims))
        app.stateStore.addLog("SIM_LIST", "Đã gửi ${sims.size} SIM")
    }

    private fun schedulePostCallLogSync() {
        delayedSyncJob?.cancel()
        delayedSyncJob = serviceScope.launch {
            delay(BluetoothConstants.CALL_LOG_POST_IDLE_DELAY_MS)
            pushCallLog(
                limit = BluetoothConstants.DEFAULT_CALL_LOG_SYNC_LIMIT,
                sinceTimestamp = 0L
            )
        }
    }

    private suspend fun pushCallLog(limit: Int, sinceTimestamp: Long) {
        when (val result = app.callLogSyncManager.readRecentCallLogs(limit, sinceTimestamp)) {
            is CallLogSyncResult.Success -> {
                sendMessage(CallLogDataEvent(items = result.items))
                app.stateStore.addLog("CALL_LOG_DATA", "Đã gửi ${result.items.size} mục lịch sử")
            }

            is CallLogSyncResult.Failure -> {
                app.stateStore.addLog("CALL_LOG Lỗi", result.message, isError = true)
                sendMessage(ErrorEvent(code = result.errorCode, message = result.message))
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
            }.getOrElse { error ->
                app.stateStore.addLog(
                    "Gửi lỗi",
                    error.message ?: "Không gửi được gói tin",
                    isError = true
                )
                runCatching { activeClientSocket?.close() }
                false
            }
        }
    }

    private fun closeSockets() {
        runCatching { activeServerSocket?.close() }
        activeServerSocket = null
        runCatching { activeClientSocket?.close() }
        activeClientSocket = null
    }

    private fun promoteToForeground(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(statusText: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val clipboardIntent = Intent(this, ClipboardReadActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val clipboardPendingIntent = PendingIntent.getActivity(
            this,
            1,
            clipboardIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setContentIntent(pendingIntent)
            .addAction(
                android.R.drawable.ic_menu_share,
                "Gửi Clipboard",
                clipboardPendingIntent
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }
}
