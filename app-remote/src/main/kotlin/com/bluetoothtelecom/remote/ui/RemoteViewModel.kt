package com.bluetoothtelecom.remote.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bluetoothtelecom.protocol.CallLogItem
import com.bluetoothtelecom.protocol.CallOrigin
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import com.bluetoothtelecom.remote.RemoteApplication
import com.bluetoothtelecom.remote.data.SavedHostDevice
import com.bluetoothtelecom.remote.service.RemoteRuntimeState
import com.bluetoothtelecom.remote.telecom.RemotePermissionHelper
import com.bluetoothtelecom.remote.telecom.RemotePermissionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class CallHistoryFilter(val label: String) {
    ALL("Tất cả"),
    REMOTE_B("Từ Máy B"),
    HOST_A("Từ Máy A"),
    INCOMING("Gọi đến/Nhỡ")
}

enum class RemoteTab(val label: String) {
    DIALPAD("Bàn phím"),
    HISTORY("Lịch sử")
}

data class RemoteUiState(
    val runtime: RemoteRuntimeState = RemoteRuntimeState(),
    val savedHost: SavedHostDevice? = null,
    val dialInput: String = "",
    val selectedTab: RemoteTab = RemoteTab.DIALPAD,
    val selectedFilter: CallHistoryFilter = CallHistoryFilter.ALL,
    val callHistory: List<CallLogItem> = emptyList(),
    val contactNames: Map<String, String> = emptyMap(),
    val permissions: RemotePermissionStatus,
    val isBluetoothEnabled: Boolean = true,
    val bondedDevices: List<SavedHostDevice> = emptyList()
)

class RemoteViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RemoteApplication

    private val _dialInput = MutableStateFlow("")
    private val _selectedTab = MutableStateFlow(RemoteTab.DIALPAD)
    private val _selectedFilter = MutableStateFlow(CallHistoryFilter.ALL)
    private val _contactNames = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _permissions = MutableStateFlow(RemotePermissionHelper.getStatus(app))
    private val _bluetoothEnabled = MutableStateFlow(app.bluetoothManager.isBluetoothEnabled())
    private val _bondedDevices = MutableStateFlow(app.bluetoothManager.getBondedBluetoothDevices())

    val uiMessages: SharedFlow<String> = app.bluetoothManager.uiMessages

    private val filteredHistoryFlow = combine(
        app.callLogCache.items,
        _selectedFilter
    ) { items, filter ->
        when (filter) {
            CallHistoryFilter.ALL -> items
            CallHistoryFilter.REMOTE_B -> items.filter { it.origin == CallOrigin.REMOTE_B }
            CallHistoryFilter.HOST_A -> items.filter { it.origin == CallOrigin.HOST_A }
            CallHistoryFilter.INCOMING -> items.filter { it.origin == CallOrigin.INCOMING }
        }
    }

    val uiState: StateFlow<RemoteUiState> = combine(
        app.bluetoothManager.state,
        app.preferences.savedHost,
        _dialInput,
        _selectedTab,
        _selectedFilter,
        filteredHistoryFlow,
        _contactNames,
        _permissions,
        _bluetoothEnabled,
        _bondedDevices
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        RemoteUiState(
            runtime = values[0] as RemoteRuntimeState,
            savedHost = values[1] as SavedHostDevice?,
            dialInput = values[2] as String,
            selectedTab = values[3] as RemoteTab,
            selectedFilter = values[4] as CallHistoryFilter,
            callHistory = values[5] as List<CallLogItem>,
            contactNames = values[6] as Map<String, String>,
            permissions = values[7] as RemotePermissionStatus,
            isBluetoothEnabled = values[8] as Boolean,
            bondedDevices = values[9] as List<SavedHostDevice>
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RemoteUiState(
            permissions = _permissions.value,
            isBluetoothEnabled = _bluetoothEnabled.value,
            bondedDevices = _bondedDevices.value
        )
    )

    init {
        app.bluetoothManager.startIfHostConfigured()
        viewModelScope.launch {
            app.callLogCache.items.collect { items ->
                refreshContactNames(items)
            }
        }
    }

    fun refreshEnvironment() {
        app.contactsLookup.clearCache()
        _permissions.value = RemotePermissionHelper.getStatus(app)
        _bluetoothEnabled.value = app.bluetoothManager.isBluetoothEnabled()
        _bondedDevices.value = app.bluetoothManager.getBondedBluetoothDevices()
        viewModelScope.launch {
            refreshContactNames(app.callLogCache.items.value)
        }
    }

    fun selectTab(tab: RemoteTab) {
        _selectedTab.value = tab
    }

    fun selectFilter(filter: CallHistoryFilter) {
        _selectedFilter.value = filter
    }

    fun appendDialChar(ch: String) {
        _dialInput.value += ch
    }

    fun backspaceDialChar() {
        val current = _dialInput.value
        if (current.isNotEmpty()) {
            _dialInput.value = current.dropLast(1)
        }
    }

    fun clearDialInput() {
        _dialInput.value = ""
    }

    fun placeCallFromDialpad() {
        placeCall(_dialInput.value)
    }

    fun placeCall(phoneNumber: String) {
        val sanitized = PhoneNumberNormalizer.sanitizeForDial(phoneNumber)
        if (sanitized.isBlank()) return
        viewModelScope.launch {
            app.bluetoothManager.dial(sanitized)
        }
    }

    fun endActiveCall() {
        app.bluetoothManager.endCall()
    }

    fun syncCallLog() {
        app.bluetoothManager.syncCallLog()
    }

    fun selectHostDevice(device: SavedHostDevice) {
        app.bluetoothManager.selectAndConnectHost(device.address, device.name)
    }

    fun reconnectHost() {
        app.bluetoothManager.reconnectNow()
    }

    fun disconnectHost() {
        app.bluetoothManager.disconnect()
    }

    fun createRequestDefaultDialerIntent(): Intent? {
        return RemotePermissionHelper.createRequestDefaultDialerIntent(app)
    }

    /**
     * Handles incoming DIAL / VIEW / CALL intents from contacts, browsers, and external apps.
     */
    fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        val dataUri = intent.data
        val rawNumber = extractPhoneNumber(dataUri)

        when (action) {
            Intent.ACTION_CALL -> {
                if (!rawNumber.isNullOrBlank()) {
                    _dialInput.value = rawNumber
                    _selectedTab.value = RemoteTab.DIALPAD
                    placeCall(rawNumber)
                }
            }

            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> {
                if (!rawNumber.isNullOrBlank()) {
                    _dialInput.value = rawNumber
                    _selectedTab.value = RemoteTab.DIALPAD
                }
            }
        }
    }

    private fun extractPhoneNumber(uri: Uri?): String? {
        if (uri == null) return null
        if (!uri.scheme.equals("tel", ignoreCase = true)) return null
        val decoded = Uri.decode(uri.schemeSpecificPart ?: return null)
        return PhoneNumberNormalizer.sanitizeForDial(decoded).takeIf { it.isNotBlank() }
    }

    private suspend fun refreshContactNames(items: List<CallLogItem>) {
        val numbers = buildList {
            items.forEach { add(it.phoneNumber) }
            app.bluetoothManager.state.value.activePhoneNumber?.let { add(it) }
        }
        if (numbers.isEmpty()) return
        val resolved = app.contactsLookup.resolveDisplayNames(numbers)
        if (resolved.isNotEmpty()) {
            _contactNames.value = _contactNames.value + resolved
        }
    }
}
