package com.bluetoothtelecom.host.ui

import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bluetoothtelecom.host.HostApplication
import com.bluetoothtelecom.host.data.HostRuntimeState
import com.bluetoothtelecom.host.service.ClipboardAccessibilityService
import com.bluetoothtelecom.host.service.HostBluetoothService
import com.bluetoothtelecom.host.telecom.DualSimCheckResult
import com.bluetoothtelecom.host.telecom.HostPermissionHelper
import com.bluetoothtelecom.host.telecom.HostPermissionStatus
import com.bluetoothtelecom.protocol.SimInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HostUiState(
    val runtime: HostRuntimeState = HostRuntimeState(),
    val permissions: HostPermissionStatus,
    val isBluetoothEnabled: Boolean = true,
    val dualSimCheck: DualSimCheckResult = DualSimCheckResult(false, true),
    val activeSims: List<SimInfo> = emptyList(),
    val isAutoClipboardEnabled: Boolean = true,
    val isAccessibilityEnabled: Boolean = false
)

class HostViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as HostApplication

    private val _permissions = MutableStateFlow(HostPermissionHelper.getStatus(app))
    private val _bluetoothEnabled = MutableStateFlow(checkBluetoothEnabled())
    private val _dualSimCheck = MutableStateFlow(app.callController.checkDualSimStatus())
    private val _activeSims = MutableStateFlow(app.simManager.getActiveSims())
    private val _accessibilityEnabled = MutableStateFlow(
        app.autoClipboardManager.isAccessibilityEnabled(ClipboardAccessibilityService::class.java)
    )

    val uiState: StateFlow<HostUiState> = combine(
        app.stateStore.state,
        _permissions,
        _bluetoothEnabled,
        _dualSimCheck,
        _activeSims,
        app.autoClipboardManager.isAutoSyncEnabled,
        _accessibilityEnabled
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        HostUiState(
            runtime = values[0] as HostRuntimeState,
            permissions = values[1] as HostPermissionStatus,
            isBluetoothEnabled = values[2] as Boolean,
            dualSimCheck = values[3] as DualSimCheckResult,
            activeSims = values[4] as List<SimInfo>,
            isAutoClipboardEnabled = values[5] as Boolean,
            isAccessibilityEnabled = values[6] as Boolean
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HostUiState(
            runtime = app.stateStore.state.value,
            permissions = _permissions.value,
            isBluetoothEnabled = _bluetoothEnabled.value,
            dualSimCheck = _dualSimCheck.value,
            activeSims = _activeSims.value,
            isAutoClipboardEnabled = app.autoClipboardManager.isAutoSyncEnabled.value,
            isAccessibilityEnabled = _accessibilityEnabled.value
        )
    )

    fun refreshStatus() {
        _permissions.value = HostPermissionHelper.getStatus(app)
        _bluetoothEnabled.value = checkBluetoothEnabled()
        _dualSimCheck.value = app.callController.checkDualSimStatus()
        _activeSims.value = app.simManager.getActiveSims()
        _accessibilityEnabled.value =
            app.autoClipboardManager.isAccessibilityEnabled(ClipboardAccessibilityService::class.java)
    }

    fun toggleService() {
        if (app.stateStore.state.value.isServiceRunning) {
            HostBluetoothService.stop(app)
        } else {
            HostBluetoothService.start(app)
        }
    }

    fun setUiForeground(foreground: Boolean) {
        app.stateStore.setUiForeground(foreground)
    }

    fun setAutoClipboardEnabled(enabled: Boolean) {
        app.autoClipboardManager.setAutoSyncEnabled(enabled)
    }

    fun sendCurrentClipboard(): Boolean {
        val text = app.autoClipboardManager.readClipboard() ?: return false
        HostBluetoothService.sendClipboard(app, text)
        return true
    }

    fun buildBatteryOptimizationIntent(): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${app.packageName}")
        }
    }

    fun buildOverlayPermissionIntent(): Intent {
        return Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.parse("package:${app.packageName}")
        }
    }

    fun buildAccessibilitySettingsIntent(): Intent {
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }

    fun buildPhoneAccountSettingsIntent(): Intent {
        return Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)
    }

    private fun checkBluetoothEnabled(): Boolean {
        val manager = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter?.isEnabled == true
    }
}
