package com.bluetoothtelecom.host.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.bluetoothtelecom.protocol.CallStateType

class CallStateMonitor(
    private val context: Context,
    private val onStateChanged: (state: CallStateType, phoneNumber: String?, transitionedFromActiveToIdle: Boolean) -> Unit
) {

    private val telephonyManager: TelephonyManager? =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isRegistered = false
    private var lastTelephonyState: Int = TelephonyManager.CALL_STATE_IDLE
    @Volatile
    private var activeNumberHint: String? = null

    private var api31Callback: Any? = null
    @Suppress("DEPRECATION")
    private var legacyListener: PhoneStateListener? = null

    fun setActiveNumberHint(phoneNumber: String?) {
        activeNumberHint = phoneNumber
    }

    @SuppressLint("MissingPermission")
    fun start() {
        val manager = telephonyManager ?: return
        if (isRegistered) return
        if (!HostPermissionHelper.hasReadPhoneState(context)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = Api31CallStateCallback { state ->
                handleRawCallState(state, null)
            }
            api31Callback = callback
            runCatching {
                manager.registerTelephonyCallback(
                    ContextCompat.getMainExecutor(context),
                    callback
                )
                isRegistered = true
            }
        } else {
            mainHandler.post {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleRawCallState(state, phoneNumber)
                    }
                }
                legacyListener = listener
                @Suppress("DEPRECATION")
                runCatching {
                    manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                    isRegistered = true
                }
            }
        }
    }

    fun stop() {
        val manager = telephonyManager ?: return
        if (!isRegistered) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = api31Callback as? TelephonyCallback
            if (callback != null) {
                runCatching { manager.unregisterTelephonyCallback(callback) }
            }
            api31Callback = null
            isRegistered = false
        } else {
            mainHandler.post {
                @Suppress("DEPRECATION")
                val listener = legacyListener
                if (listener != null) {
                    @Suppress("DEPRECATION")
                    runCatching { manager.listen(listener, PhoneStateListener.LISTEN_NONE) }
                }
                legacyListener = null
                isRegistered = false
            }
        }
    }

    private fun handleRawCallState(state: Int, incomingNumber: String?) {
        val wasActive = lastTelephonyState == TelephonyManager.CALL_STATE_OFFHOOK ||
            lastTelephonyState == TelephonyManager.CALL_STATE_RINGING
        lastTelephonyState = state

        val resolvedNumber = incomingNumber?.takeIf { it.isNotBlank() } ?: activeNumberHint

        val mappedState = when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                if (!incomingNumber.isNullOrBlank()) {
                    activeNumberHint = incomingNumber
                }
                CallStateType.RINGING
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> CallStateType.OFFHOOK
            else -> CallStateType.IDLE
        }

        val transitionedToIdle = wasActive && mappedState == CallStateType.IDLE
        if (transitionedToIdle) {
            activeNumberHint = null
        }

        onStateChanged(mappedState, resolvedNumber, transitionedToIdle)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private class Api31CallStateCallback(
        private val onState: (Int) -> Unit
    ) : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            onState(state)
        }
    }
}
