package com.bluetoothtelecom.host.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import com.bluetoothtelecom.protocol.ClipboardSyncGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates foreground [ClipboardManager] listener, background [ClipboardAccessibilityService]
 * probes, and 3-second echo suppression for bidirectional clipboard synchronization.
 */
class AutoClipboardManager(
    private val context: Context,
    private val onSendClipboard: (String) -> Unit
) {

    private val prefs = context.getSharedPreferences("simlink_hub_prefs", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val guard = ClipboardSyncGuard()
    private val clipboardManager: ClipboardManager? =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    private val _isAutoSyncEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CLIPBOARD, true))
    val isAutoSyncEnabled: StateFlow<Boolean> = _isAutoSyncEnabled.asStateFlow()

    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!_isAutoSyncEnabled.value) return@OnPrimaryClipChangedListener
        val text = readClipboard() ?: return@OnPrimaryClipChangedListener
        if (guard.shouldSend(text)) {
            onSendClipboard(text)
        }
    }

    init {
        mainHandler.post {
            runCatching {
                clipboardManager?.addPrimaryClipChangedListener(clipChangedListener)
            }
        }
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CLIPBOARD, enabled).apply()
        _isAutoSyncEnabled.value = enabled
    }

    fun isAccessibilityEnabled(serviceClass: Class<*>): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val expectedFull = ComponentName(context, serviceClass).flattenToString()
        val expectedShort = ComponentName(context, serviceClass).flattenToShortString()
        return enabledServices.split(':').any { entry ->
            entry.equals(expectedFull, ignoreCase = true) ||
                entry.equals(expectedShort, ignoreCase = true)
        }
    }

    fun onClipboardReadFromAccessibility(text: String) {
        if (!_isAutoSyncEnabled.value) return
        if (guard.shouldSend(text)) {
            onSendClipboard(text)
        }
    }

    fun onIncomingClipboard(text: String, sourceDeviceName: String?) {
        if (text.isBlank()) return
        guard.recordReceived(text)
        mainHandler.post {
            runCatching {
                clipboardManager?.setPrimaryClip(ClipData.newPlainText("SimLinkClipboard", text))
                val label = sourceDeviceName?.takeIf { it.isNotBlank() } ?: "thiết bị điều khiển"
                Toast.makeText(context, "Đã đồng bộ clipboard từ $label", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun readClipboard(): String? {
        return runCatching {
            val clip = clipboardManager?.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            clip.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private companion object {
        const val KEY_AUTO_CLIPBOARD = "auto_clipboard_sync_enabled"
    }
}
