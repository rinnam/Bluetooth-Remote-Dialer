package com.bluetoothtelecom.protocol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardSyncGuardTest {

    @Test
    fun `echo within 3 seconds is suppressed`() {
        val guard = ClipboardSyncGuard(echoSuppressionWindowMs = 3_000L)
        guard.recordReceived("0901234567", nowMs = 10_000L)

        assertFalse(guard.shouldSend("0901234567", nowMs = 10_150L))
        assertFalse(guard.shouldSend("0901234567", nowMs = 12_999L))
        assertTrue(guard.shouldSend("0901234567", nowMs = 13_000L))
    }

    @Test
    fun `blank and duplicate outgoing text are suppressed`() {
        val guard = ClipboardSyncGuard()
        assertFalse(guard.shouldSend("   ", nowMs = 1_000L))
        assertTrue(guard.shouldSend("Hello", nowMs = 2_000L))
        assertFalse(guard.shouldSend("Hello", nowMs = 5_000L))
        assertTrue(guard.shouldSend("World", nowMs = 6_000L))
    }
}
