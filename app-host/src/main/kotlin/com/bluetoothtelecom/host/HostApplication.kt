package com.bluetoothtelecom.host

import android.app.Application
import com.bluetoothtelecom.host.data.AutoClipboardManager
import com.bluetoothtelecom.host.data.HostConnectionStatus
import com.bluetoothtelecom.host.data.HostStateStore
import com.bluetoothtelecom.host.data.RemoteCallTracker
import com.bluetoothtelecom.host.service.HostBluetoothService
import com.bluetoothtelecom.host.telecom.AudioRouteController
import com.bluetoothtelecom.host.telecom.CallController
import com.bluetoothtelecom.host.telecom.CallLogSyncManager
import com.bluetoothtelecom.host.telecom.SimManager
import com.bluetoothtelecom.host.telecom.ZaloLauncher

class HostApplication : Application() {

    val stateStore: HostStateStore by lazy { HostStateStore() }
    val remoteCallTracker: RemoteCallTracker by lazy { RemoteCallTracker(this) }
    val simManager: SimManager by lazy { SimManager(this) }
    val callController: CallController by lazy { CallController(this, remoteCallTracker, simManager) }
    val callLogSyncManager: CallLogSyncManager by lazy { CallLogSyncManager(this, remoteCallTracker) }
    val zaloLauncher: ZaloLauncher by lazy { ZaloLauncher(this) }
    val audioRouteController: AudioRouteController by lazy { AudioRouteController(this) }
    val autoClipboardManager: AutoClipboardManager by lazy {
        AutoClipboardManager(this) { text ->
            if (stateStore.state.value.connectionStatus == HostConnectionStatus.CONNECTED) {
                HostBluetoothService.sendClipboard(this, text)
            }
        }
    }
}
