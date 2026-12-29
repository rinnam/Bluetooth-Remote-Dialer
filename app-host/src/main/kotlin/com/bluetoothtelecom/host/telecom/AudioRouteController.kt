package com.bluetoothtelecom.host.telecom

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.bluetoothtelecom.protocol.AudioRoute
import com.bluetoothtelecom.protocol.AudioStateEvent

class AudioRouteController(private val context: Context) {

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun setAudioRoute(route: AudioRoute): AudioStateEvent {
        val manager = audioManager ?: return AudioStateEvent(
            currentRoute = AudioRoute.EARPIECE,
            availableRoutes = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = manager.availableCommunicationDevices
            when (route) {
                AudioRoute.SPEAKER -> {
                    val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) {
                        manager.setCommunicationDevice(speaker)
                    }
                }

                AudioRoute.BLUETOOTH -> {
                    val btDevice = devices.firstOrNull { isBluetoothDeviceType(it.type) }
                    if (btDevice != null) {
                        manager.setCommunicationDevice(btDevice)
                    }
                }

                AudioRoute.EARPIECE -> {
                    val earpiece = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                    if (earpiece != null) {
                        manager.setCommunicationDevice(earpiece)
                    } else {
                        manager.clearCommunicationDevice()
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.mode = AudioManager.MODE_IN_CALL
                when (route) {
                    AudioRoute.SPEAKER -> {
                        manager.stopBluetoothSco()
                        manager.isBluetoothScoOn = false
                        manager.isSpeakerphoneOn = true
                    }

                    AudioRoute.BLUETOOTH -> {
                        manager.isSpeakerphoneOn = false
                        manager.startBluetoothSco()
                        manager.isBluetoothScoOn = true
                    }

                    AudioRoute.EARPIECE -> {
                        manager.stopBluetoothSco()
                        manager.isBluetoothScoOn = false
                        manager.isSpeakerphoneOn = false
                    }
                }
            }
        }

        return getCurrentAudioState()
    }

    fun getCurrentAudioState(): AudioStateEvent {
        val manager = audioManager ?: return AudioStateEvent(
            currentRoute = AudioRoute.EARPIECE,
            availableRoutes = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = manager.availableCommunicationDevices
            val available = buildList {
                if (devices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }) {
                    add(AudioRoute.EARPIECE)
                }
                if (devices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }) {
                    add(AudioRoute.SPEAKER)
                }
                if (devices.any { isBluetoothDeviceType(it.type) }) {
                    add(AudioRoute.BLUETOOTH)
                }
            }.ifEmpty { listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER) }

            val activeType = manager.communicationDevice?.type
            val current = when {
                activeType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.SPEAKER
                activeType != null && isBluetoothDeviceType(activeType) -> AudioRoute.BLUETOOTH
                else -> AudioRoute.EARPIECE
            }
            return AudioStateEvent(currentRoute = current, availableRoutes = available)
        } else {
            val available = buildList {
                add(AudioRoute.EARPIECE)
                add(AudioRoute.SPEAKER)
                if (hasLegacyBluetoothHeadset()) {
                    add(AudioRoute.BLUETOOTH)
                }
            }
            @Suppress("DEPRECATION")
            val current = when {
                manager.isSpeakerphoneOn -> AudioRoute.SPEAKER
                manager.isBluetoothScoOn -> AudioRoute.BLUETOOTH
                else -> AudioRoute.EARPIECE
            }
            return AudioStateEvent(currentRoute = current, availableRoutes = available)
        }
    }

    private fun isBluetoothDeviceType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_HEARING_AID) {
            return true
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    @SuppressLint("MissingPermission")
    private fun hasLegacyBluetoothHeadset(): Boolean {
        if (!HostPermissionHelper.hasBluetoothConnect(context)) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter = btManager?.adapter ?: return false
        return runCatching {
            adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
        }.getOrDefault(false)
    }
}
