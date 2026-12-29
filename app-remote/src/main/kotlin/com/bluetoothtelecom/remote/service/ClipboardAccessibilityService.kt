package com.bluetoothtelecom.remote.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.bluetoothtelecom.remote.RemoteApplication

/**
 * Listens for copy/selection accessibility events while the app is in the background, briefly
 * attaches a 1x1 transparent focusable overlay to read the system clipboard on Android 10+,
 * and forwards new clips to [AutoClipboardManager].
 */
class ClipboardAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var selectionDebounceRunnable: Runnable? = null
    private var activeOverlayView: View? = null
    private var overlayCleanupRunnable: Runnable? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val app = application as? RemoteApplication ?: return
        if (!app.autoClipboardManager.isAutoSyncEnabled.value) return
        if (event.packageName?.toString() == packageName) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (looksLikeCopyAction(event)) {
                    scheduleClipboardProbe(delayMs = 70L)
                }
            }

            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED,
            AccessibilityEvent.TYPE_ANNOUNCEMENT -> {
                if (looksLikeCopyConfirmation(event)) {
                    scheduleClipboardProbe(delayMs = 40L)
                }
            }

            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                selectionDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    probeClipboardWithFocusOverlay()
                }
                selectionDebounceRunnable = runnable
                mainHandler.postDelayed(runnable, 600L)
            }
        }
    }

    override fun onInterrupt() {
        clearPendingCallbacksAndOverlay()
    }

    override fun onDestroy() {
        super.onDestroy()
        clearPendingCallbacksAndOverlay()
    }

    private fun scheduleClipboardProbe(delayMs: Long) {
        mainHandler.postDelayed({ probeClipboardWithFocusOverlay() }, delayMs)
    }

    private fun probeClipboardWithFocusOverlay() {
        val app = application as? RemoteApplication ?: return
        if (!app.autoClipboardManager.isAutoSyncEnabled.value) return

        removeOverlaySafely()

        val windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return

        val probeView = object : View(this) {
            private var handled = false

            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                if (hasWindowFocus && !handled) {
                    handled = true
                    val text = runCatching {
                        val clip = clipboardManager.primaryClip
                        if (clip != null && clip.itemCount > 0) {
                            clip.getItemAt(0)?.coerceToText(context)?.toString()
                        } else {
                            null
                        }
                    }.getOrNull()

                    if (!text.isNullOrBlank()) {
                        app.autoClipboardManager.onClipboardReadFromAccessibility(text)
                    }
                    removeOverlaySafely()
                }
            }
        }

        val params = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        runCatching {
            windowManager.addView(probeView, params)
            activeOverlayView = probeView
            val cleanup = Runnable { removeOverlaySafely() }
            overlayCleanupRunnable = cleanup
            mainHandler.postDelayed(cleanup, 120L)
        }
    }

    private fun removeOverlaySafely() {
        overlayCleanupRunnable?.let { mainHandler.removeCallbacks(it) }
        overlayCleanupRunnable = null
        val view = activeOverlayView ?: return
        activeOverlayView = null
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun clearPendingCallbacksAndOverlay() {
        selectionDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
        selectionDebounceRunnable = null
        removeOverlaySafely()
    }

    private fun looksLikeCopyAction(event: AccessibilityEvent): Boolean {
        val combined = buildString {
            event.text.forEach { append(it).append(' ') }
            event.contentDescription?.let { append(it) }
        }.lowercase()
        return COPY_ACTION_KEYWORDS.any { combined.contains(it) }
    }

    private fun looksLikeCopyConfirmation(event: AccessibilityEvent): Boolean {
        val combined = buildString {
            event.text.forEach { append(it).append(' ') }
            event.contentDescription?.let { append(it) }
        }.lowercase()
        return COPY_CONFIRM_KEYWORDS.any { combined.contains(it) }
    }

    private companion object {
        val COPY_ACTION_KEYWORDS = listOf("copy", "sao chép", "cut", "cắt")
        val COPY_CONFIRM_KEYWORDS = listOf("copied", "clipboard", "đã sao chép", "bộ nhớ tạm")
    }
}
