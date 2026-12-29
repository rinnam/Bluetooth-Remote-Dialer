package com.bluetoothtelecom.remote.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bluetoothtelecom.protocol.AudioRoute
import com.bluetoothtelecom.protocol.CallLogItem
import com.bluetoothtelecom.protocol.CallLogType
import com.bluetoothtelecom.protocol.CallOrigin
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import com.bluetoothtelecom.remote.RemoteApplication
import com.bluetoothtelecom.remote.data.SavedHostDevice
import com.bluetoothtelecom.remote.service.ClipboardAccessibilityService
import com.bluetoothtelecom.remote.service.RemoteRuntimeState
import com.bluetoothtelecom.remote.telecom.RemotePermissionHelper
import com.bluetoothtelecom.remote.telecom.RemotePermissionStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class CallHistoryFilter(val label: String) {
    ALL("Tất cả"),
    REMOTE_B("Máy này gọi"),
    HOST_A("Máy SIM gọi"),
    MISSED("Gọi nhỡ"),
    INCOMING("Cuộc gọi đến")
}

enum class RemoteTab(val label: String) {
    DIALPAD("Bàn phím"),
    HISTORY("Lịch sử")
}

data class RemoteUiState(
    val runtime: RemoteRuntimeState = RemoteRuntimeState(),
    val savedHost: SavedHostDevice? = null,
    val selectedSimId: Int? = null,
    val dialInput: TextFieldValue = TextFieldValue(""),
    val isSystemKeyboardEnabled: Boolean = false,
    val selectedTab: RemoteTab = RemoteTab.DIALPAD,
    val selectedFilter: CallHistoryFilter = CallHistoryFilter.ALL,
    val callHistory: List<CallLogItem> = emptyList(),
    val contactNames: Map<String, String> = emptyMap(),
    val permissions: RemotePermissionStatus,
    val isBluetoothEnabled: Boolean = true,
    val bondedDevices: List<SavedHostDevice> = emptyList(),
    val isAutoClipboardEnabled: Boolean = true,
    val isAccessibilityEnabled: Boolean = false
)

object DialInputEditor {

    fun insertAtCursor(current: TextFieldValue, inserted: String): TextFieldValue {
        val min = current.selection.min.coerceIn(0, current.text.length)
        val max = current.selection.max.coerceIn(0, current.text.length)
        val updated = current.text.substring(0, min) + inserted + current.text.substring(max)
        val nextCursor = min + inserted.length
        return TextFieldValue(
            text = updated,
            selection = TextRange(nextCursor)
        )
    }

    fun backspaceAtCursor(current: TextFieldValue): TextFieldValue {
        val min = current.selection.min.coerceIn(0, current.text.length)
        val max = current.selection.max.coerceIn(0, current.text.length)
        return when {
            min != max -> {
                val updated = current.text.removeRange(min, max)
                TextFieldValue(text = updated, selection = TextRange(min))
            }

            min > 0 -> {
                val updated = current.text.removeRange(min - 1, min)
                TextFieldValue(text = updated, selection = TextRange(min - 1))
            }

            else -> current
        }
    }
}

class RemoteViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RemoteApplication

    private val _dialInput = MutableStateFlow(TextFieldValue(""))
    private val _isSystemKeyboardEnabled = MutableStateFlow(false)
    private val _selectedTab = MutableStateFlow(RemoteTab.DIALPAD)
    private val _selectedFilter = MutableStateFlow(CallHistoryFilter.ALL)
    private val _contactNames = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _permissions = MutableStateFlow(RemotePermissionHelper.getStatus(app))
    private val _bluetoothEnabled = MutableStateFlow(app.bluetoothManager.isBluetoothEnabled())
    private val _bondedDevices = MutableStateFlow(app.bluetoothManager.getBondedBluetoothDevices())
    private val _accessibilityEnabled = MutableStateFlow(
        app.autoClipboardManager.isAccessibilityEnabled(ClipboardAccessibilityService::class.java)
    )
    private val _localUiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    val uiMessages: SharedFlow<String> = merge(
        app.bluetoothManager.uiMessages,
        _localUiMessages
    ).let { flow ->
        val shared = MutableSharedFlow<String>(extraBufferCapacity = 24)
        viewModelScope.launch {
            flow.collect { shared.emit(it) }
        }
        shared
    }

    private val filteredHistoryFlow = combine(
        app.callLogCache.items,
        _selectedFilter
    ) { items, filter ->
        when (filter) {
            CallHistoryFilter.ALL -> items
            CallHistoryFilter.REMOTE_B -> items.filter { it.origin == CallOrigin.REMOTE_B }
            CallHistoryFilter.HOST_A -> items.filter { it.origin == CallOrigin.HOST_A }
            CallHistoryFilter.MISSED -> items.filter { it.callType == CallLogType.MISSED }
            CallHistoryFilter.INCOMING -> items.filter {
                it.origin == CallOrigin.INCOMING && it.callType != CallLogType.MISSED
            }
        }
    }

    val uiState: StateFlow<RemoteUiState> = combine(
        app.bluetoothManager.state,
        app.preferences.savedHost,
        app.preferences.selectedSimSubscriptionId,
        _dialInput,
        _isSystemKeyboardEnabled,
        _selectedTab,
        _selectedFilter,
        filteredHistoryFlow,
        _contactNames,
        _permissions,
        _bluetoothEnabled,
        _bondedDevices,
        app.autoClipboardManager.isAutoSyncEnabled,
        _accessibilityEnabled
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        RemoteUiState(
            runtime = values[0] as RemoteRuntimeState,
            savedHost = values[1] as SavedHostDevice?,
            selectedSimId = values[2] as Int?,
            dialInput = values[3] as TextFieldValue,
            isSystemKeyboardEnabled = values[4] as Boolean,
            selectedTab = values[5] as RemoteTab,
            selectedFilter = values[6] as CallHistoryFilter,
            callHistory = values[7] as List<CallLogItem>,
            contactNames = values[8] as Map<String, String>,
            permissions = values[9] as RemotePermissionStatus,
            isBluetoothEnabled = values[10] as Boolean,
            bondedDevices = values[11] as List<SavedHostDevice>,
            isAutoClipboardEnabled = values[12] as Boolean,
            isAccessibilityEnabled = values[13] as Boolean
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RemoteUiState(
            permissions = _permissions.value,
            isBluetoothEnabled = _bluetoothEnabled.value,
            bondedDevices = _bondedDevices.value,
            isAutoClipboardEnabled = app.autoClipboardManager.isAutoSyncEnabled.value,
            isAccessibilityEnabled = _accessibilityEnabled.value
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
        _accessibilityEnabled.value =
            app.autoClipboardManager.isAccessibilityEnabled(ClipboardAccessibilityService::class.java)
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

    fun onDialInputValueChange(newValue: TextFieldValue) {
        _dialInput.value = newValue
    }

    fun appendDialChar(ch: String) {
        _dialInput.value = DialInputEditor.insertAtCursor(_dialInput.value, ch)
    }

    fun backspaceDialChar() {
        _dialInput.value = DialInputEditor.backspaceAtCursor(_dialInput.value)
    }

    fun clearDialInput() {
        _dialInput.value = TextFieldValue("")
    }

    fun toggleSystemKeyboard() {
        _isSystemKeyboardEnabled.value = !_isSystemKeyboardEnabled.value
    }

    fun selectSim(subscriptionId: Int?) {
        app.preferences.saveSelectedSim(subscriptionId)
    }

    fun setAutoClipboardEnabled(enabled: Boolean) {
        app.autoClipboardManager.setAutoSyncEnabled(enabled)
    }

    fun buildAccessibilitySettingsIntent(): Intent {
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }

    fun placeCallFromDialpad() {
        placeCall(_dialInput.value.text)
    }

    fun placeCall(
        phoneNumber: String,
        subscriptionId: Int? = app.preferences.selectedSimSubscriptionId.value
    ) {
        val sanitized = PhoneNumberNormalizer.sanitizeForDial(phoneNumber)
        if (sanitized.isBlank()) {
            _localUiMessages.tryEmit("Vui lòng nhập số điện thoại hợp lệ")
            return
        }
        viewModelScope.launch {
            app.bluetoothManager.dial(sanitized, subscriptionId)
        }
    }

    fun openZaloFromDialpad() {
        openZalo(_dialInput.value.text)
    }

    fun openZalo(phoneNumber: String) {
        val clean = PhoneNumberNormalizer.sanitizeForZalo(phoneNumber)
        if (clean.isBlank()) {
            _localUiMessages.tryEmit("Số điện thoại mở Zalo không hợp lệ")
            return
        }
        viewModelScope.launch {
            app.bluetoothManager.openZalo(clean)
        }
    }

    fun setAudioRoute(route: AudioRoute) {
        app.bluetoothManager.setAudioRoute(route)
    }

    fun endActiveCall() {
        app.bluetoothManager.endCall()
    }

    fun syncCallLog() {
        app.bluetoothManager.syncCallLog()
    }

    fun sendClipboardFromApp() {
        val text = app.autoClipboardManager.readClipboard()
        if (text.isNullOrBlank()) {
            _localUiMessages.tryEmit("Clipboard hiện đang trống")
            return
        }
        app.bluetoothManager.sendClipboard(text, isAutoSync = false)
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
                    _dialInput.value = TextFieldValue(rawNumber, TextRange(rawNumber.length))
                    _selectedTab.value = RemoteTab.DIALPAD
                    placeCall(rawNumber)
                }
            }

            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> {
                if (!rawNumber.isNullOrBlank()) {
                    _dialInput.value = TextFieldValue(rawNumber, TextRange(rawNumber.length))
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
