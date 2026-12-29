package com.bluetoothtelecom.remote

import android.app.Application
import com.bluetoothtelecom.remote.data.AutoClipboardManager
import com.bluetoothtelecom.remote.data.CallLogCacheRepository
import com.bluetoothtelecom.remote.data.ContactsLookup
import com.bluetoothtelecom.remote.data.RemotePreferences
import com.bluetoothtelecom.remote.service.RemoteBluetoothManager
import com.bluetoothtelecom.remote.service.RemoteConnectionStatus

class RemoteApplication : Application() {

    val preferences: RemotePreferences by lazy { RemotePreferences(this) }
    val callLogCache: CallLogCacheRepository by lazy { CallLogCacheRepository(this) }
    val contactsLookup: ContactsLookup by lazy { ContactsLookup(this) }
    val autoClipboardManager: AutoClipboardManager by lazy {
        AutoClipboardManager(this).apply {
            setSender { text ->
                if (bluetoothManager.state.value.connectionStatus == RemoteConnectionStatus.CONNECTED) {
                    bluetoothManager.sendClipboard(text, isAutoSync = true)
                }
            }
        }
    }
    val bluetoothManager: RemoteBluetoothManager by lazy {
        RemoteBluetoothManager(this, preferences, callLogCache, autoClipboardManager)
    }
}
