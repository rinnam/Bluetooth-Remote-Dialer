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
import com.bluetoothtelecom.host.service.HostBluetoothService
import com.bluetoothtelecom.host.telecom.DualSimCheckResult
import com.bluetoothtelecom.host.telecom.HostPermissionHelper
import com.bluetoothtelecom.host.telecom.HostPermissionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HostUiState(
    val runtime: HostRuntimeState = HostRuntimeState(),
    val permissions: HostPermissionStatus,
    val isBluetoothEnabled: Boolean = true,
    val dualSimCheck: DualSimCheckResult = DualSimCheckResult(false, true)
)

class HostViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as HostApplication

    private val _permissions = MutableStateFlow(HostPermissionHelper.getStatus(app))
    private val _bluetoothEnabled = MutableStateFlow(checkBluetoothEnabled())
    private val _dualSimCheck = MutableStateFlow(app.callController.checkDualSimStatus())

    val uiState: StateFlow<HostUiState> = combine(
        app.stateStore.state,
        _permissions,
        _bluetoothEnabled,
        _dualSimCheck
    ) { runtime, permissions, btEnabled, dualSim ->
        HostUiState(
            runtime = runtime,
            permissions = permissions,
            isBluetoothEnabled = btEnabled,
            dualSimCheck = dualSim
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HostUiState(
            runtime = app.stateStore.state.value,
            permissions = _permissions.value,
            isBluetoothEnabled = _bluetoothEnabled.value,
            dualSimCheck = _dualSimCheck.value
        )
    )

    fun refreshStatus() {
        _permissions.value = HostPermissionHelper.getStatus(app)
        _bluetoothEnabled.value = checkBluetoothEnabled()
        _dualSimCheck.value = app.callController.checkDualSimStatus()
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

    fun sendCurrentClipboard(): Boolean {
        val text = app.clipboardSyncManager.readClipboard() ?: return false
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

    fun buildPhoneAccountSettingsIntent(): Intent {
        return Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)
    }

    private fun checkBluetoothEnabled(): Boolean {
        val manager = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter?.isEnabled == true
    }
}
