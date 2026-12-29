package com.bluetoothtelecom.host.telecom

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

data class HostPermissionStatus(
    val bluetoothConnect: Boolean,
    val bluetoothScan: Boolean,
    val callPhone: Boolean,
    val readPhoneState: Boolean,
    val readCallLog: Boolean,
    val answerPhoneCalls: Boolean,
    val postNotifications: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val systemAlertWindow: Boolean,
    val modifyAudioSettings: Boolean
) {
    val allCoreGranted: Boolean
        get() = bluetoothConnect &&
            callPhone &&
            readPhoneState &&
            readCallLog &&
            answerPhoneCalls
}

object HostPermissionHelper {

    fun hasPermission(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBluetoothConnect(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            hasPermission(context, Manifest.permission.BLUETOOTH)
        }
    }

    fun hasBluetoothScan(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            hasPermission(context, Manifest.permission.BLUETOOTH_ADMIN)
        }
    }

    fun hasCallPhone(context: Context): Boolean =
        hasPermission(context, Manifest.permission.CALL_PHONE)

    fun hasReadPhoneState(context: Context): Boolean =
        hasPermission(context, Manifest.permission.READ_PHONE_STATE)

    fun hasReadCallLog(context: Context): Boolean =
        hasPermission(context, Manifest.permission.READ_CALL_LOG)

    fun hasAnswerPhoneCalls(context: Context): Boolean =
        hasPermission(context, Manifest.permission.ANSWER_PHONE_CALLS)

    fun hasPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasSystemAlertWindow(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun hasModifyAudioSettings(context: Context): Boolean {
        return hasPermission(context, Manifest.permission.MODIFY_AUDIO_SETTINGS)
    }

    fun getStatus(context: Context): HostPermissionStatus {
        return HostPermissionStatus(
            bluetoothConnect = hasBluetoothConnect(context),
            bluetoothScan = hasBluetoothScan(context),
            callPhone = hasCallPhone(context),
            readPhoneState = hasReadPhoneState(context),
            readCallLog = hasReadCallLog(context),
            answerPhoneCalls = hasAnswerPhoneCalls(context),
            postNotifications = hasPostNotifications(context),
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
            systemAlertWindow = hasSystemAlertWindow(context),
            modifyAudioSettings = hasModifyAudioSettings(context)
        )
    }

    fun requiredRuntimePermissions(): Array<String> {
        return buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }
}
