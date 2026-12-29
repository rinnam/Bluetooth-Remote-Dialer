package com.bluetoothtelecom.host.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class HostConnectionStatus {
    STOPPED,
    LISTENING,
    CONNECTED
}

data class HostCommandLogEntry(
    val id: Long,
    val timestamp: Long,
    val title: String,
    val detail: String,
    val isError: Boolean = false
)

data class HostRuntimeState(
    val isServiceRunning: Boolean = false,
    val connectionStatus: HostConnectionStatus = HostConnectionStatus.STOPPED,
    val connectedDeviceName: String? = null,
    val connectedDeviceAddress: String? = null,
    val lastCallStateLabel: String = "IDLE",
    val activePhoneNumber: String? = null,
    val isUiForeground: Boolean = false,
    val recentLogs: List<HostCommandLogEntry> = emptyList()
)

class HostStateStore {
    private val _state = MutableStateFlow(HostRuntimeState())
    val state: StateFlow<HostRuntimeState> = _state.asStateFlow()

    private var nextLogId = 1L

    fun setServiceRunning(running: Boolean) {
        _state.update { current ->
            if (running) {
                current.copy(
                    isServiceRunning = true,
                    connectionStatus = if (current.connectionStatus == HostConnectionStatus.STOPPED) {
                        HostConnectionStatus.LISTENING
                    } else {
                        current.connectionStatus
                    }
                )
            } else {
                current.copy(
                    isServiceRunning = false,
                    connectionStatus = HostConnectionStatus.STOPPED,
                    connectedDeviceName = null,
                    connectedDeviceAddress = null
                )
            }
        }
    }

    fun setListening() {
        _state.update {
            it.copy(
                isServiceRunning = true,
                connectionStatus = HostConnectionStatus.LISTENING,
                connectedDeviceName = null,
                connectedDeviceAddress = null
            )
        }
    }

    fun setConnected(deviceName: String?, deviceAddress: String?) {
        _state.update {
            it.copy(
                isServiceRunning = true,
                connectionStatus = HostConnectionStatus.CONNECTED,
                connectedDeviceName = deviceName?.takeIf { name -> name.isNotBlank() } ?: "Thiết bị điều khiển",
                connectedDeviceAddress = deviceAddress
            )
        }
    }

    fun updateCallState(stateLabel: String, phoneNumber: String?) {
        _state.update {
            it.copy(
                lastCallStateLabel = stateLabel,
                activePhoneNumber = phoneNumber
            )
        }
    }

    fun setUiForeground(foreground: Boolean) {
        _state.update { it.copy(isUiForeground = foreground) }
    }

    fun addLog(title: String, detail: String, isError: Boolean = false) {
        val entry = HostCommandLogEntry(
            id = nextLogId++,
            timestamp = System.currentTimeMillis(),
            title = title,
            detail = detail,
            isError = isError
        )
        _state.update { current ->
            current.copy(recentLogs = (listOf(entry) + current.recentLogs).take(10))
        }
    }
}
