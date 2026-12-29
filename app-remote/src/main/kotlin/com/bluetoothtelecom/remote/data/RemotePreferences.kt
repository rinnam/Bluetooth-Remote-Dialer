package com.bluetoothtelecom.remote.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SavedHostDevice(
    val address: String,
    val name: String
)

class RemotePreferences(context: Context) {

    private val prefs = context.getSharedPreferences("remote_dialer_prefs", Context.MODE_PRIVATE)

    private val _savedHost = MutableStateFlow(loadSavedHost())
    val savedHost: StateFlow<SavedHostDevice?> = _savedHost.asStateFlow()

    fun saveHostDevice(address: String, name: String) {
        val cleanName = name.ifBlank { address }
        prefs.edit()
            .putString(KEY_HOST_MAC, address)
            .putString(KEY_HOST_NAME, cleanName)
            .apply()
        _savedHost.value = SavedHostDevice(address = address, name = cleanName)
    }

    fun clearHostDevice() {
        prefs.edit()
            .remove(KEY_HOST_MAC)
            .remove(KEY_HOST_NAME)
            .apply()
        _savedHost.value = null
    }

    private fun loadSavedHost(): SavedHostDevice? {
        val mac = prefs.getString(KEY_HOST_MAC, null)?.takeIf { it.isNotBlank() } ?: return null
        val name = prefs.getString(KEY_HOST_NAME, null)?.takeIf { it.isNotBlank() } ?: mac
        return SavedHostDevice(address = mac, name = name)
    }

    private companion object {
        const val KEY_HOST_MAC = "host_mac_address"
        const val KEY_HOST_NAME = "host_device_name"
    }
}
