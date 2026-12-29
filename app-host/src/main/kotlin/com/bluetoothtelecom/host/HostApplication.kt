package com.bluetoothtelecom.host

import android.app.Application
import com.bluetoothtelecom.host.data.HostStateStore
import com.bluetoothtelecom.host.data.RemoteCallTracker
import com.bluetoothtelecom.host.telecom.CallController
import com.bluetoothtelecom.host.telecom.CallLogSyncManager

class HostApplication : Application() {

    val stateStore: HostStateStore by lazy { HostStateStore() }
    val remoteCallTracker: RemoteCallTracker by lazy { RemoteCallTracker(this) }
    val callController: CallController by lazy { CallController(this, remoteCallTracker) }
    val callLogSyncManager: CallLogSyncManager by lazy { CallLogSyncManager(this, remoteCallTracker) }
}
