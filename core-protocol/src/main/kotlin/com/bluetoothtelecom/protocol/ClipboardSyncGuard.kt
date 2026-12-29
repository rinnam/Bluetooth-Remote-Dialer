package com.bluetoothtelecom.protocol

/**
 * Pure echo-suppression and deduplication guard for bidirectional auto-clipboard sync.
 * Prevents infinite ping-pong loops when writing received clipboard text triggers local
 * clipboard listeners.
 */
class ClipboardSyncGuard(
    private val echoSuppressionWindowMs: Long = DEFAULT_ECHO_WINDOW_MS
) {
    private var lastReceivedText: String? = null
    private var lastReceivedTimeMs: Long = 0L
    private var lastSentText: String? = null

    @Synchronized
    fun recordReceived(text: String, nowMs: Long = System.currentTimeMillis()) {
        lastReceivedText = text
        lastReceivedTimeMs = nowMs
    }

    @Synchronized
    fun shouldSend(newText: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (newText.isBlank()) return false
        val received = lastReceivedText
        if (received != null && newText == received && (nowMs - lastReceivedTimeMs) < echoSuppressionWindowMs) {
            return false
        }
        if (newText == lastSentText) {
            return false
        }
        lastSentText = newText
        return true
    }

    @Synchronized
    fun seedInitial(text: String?) {
        if (!text.isNullOrBlank() && lastSentText == null) {
            lastSentText = text
        }
    }

    companion object {
        const val DEFAULT_ECHO_WINDOW_MS: Long = 3_000L
    }
}
