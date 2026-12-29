package com.bluetoothtelecom.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCodecTest {

    @Test
    fun `encode and decode DIAL command preserves discriminator and fields`() {
        val cmd = DialCommand(phoneNumber = "0901234567", timestamp = 1700000000000L)
        val encoded = ProtocolCodec.encode(cmd)

        assertTrue(encoded.contains(""""type":"DIAL""""))
        assertTrue(encoded.contains(""""phoneNumber":"0901234567""""))
        assertFalse(encoded.contains("\n"))

        val decoded = ProtocolCodec.decode(encoded).getOrThrow()
        assertEquals(cmd, decoded)
    }

    @Test
    fun `decode spec JSON payloads works for all message types`() {
        val rawPayloads = listOf(
            """{"type": "DIAL", "phoneNumber": "0901234567", "timestamp": 1700000000000}""",
            """{"type": "END_CALL", "timestamp": 1700000000000}""",
            """{"type": "SYNC_CALL_LOG", "limit": 50, "sinceTimestamp": 0}""",
            """{"type": "PING", "timestamp": 1700000000000}""",
            """{"type": "PONG", "timestamp": 1700000000000}""",
            """{"type": "CALL_STATE", "state": "OFFHOOK", "phoneNumber": "0901234567", "errorMessage": null}""",
            """{"type": "CALL_LOG_DATA", "items": [{"id": "1024", "phoneNumber": "0901234567", "callType": "OUTGOING", "origin": "REMOTE_B", "timestamp": 1700000000000, "durationSeconds": 125}]}""",
            """{"type": "ERROR", "code": "NO_PERMISSION", "message": "Missing CALL_PHONE"}"""
        )

        val decoded = rawPayloads.map { ProtocolCodec.decode(it).getOrThrow() }
        assertTrue(decoded[0] is DialCommand)
        assertTrue(decoded[1] is EndCallCommand)
        assertTrue(decoded[2] is SyncCallLogCommand)
        assertTrue(decoded[3] is PingCommand)
        assertTrue(decoded[4] is PongResponse)
        assertTrue(decoded[5] is CallStateEvent)
        assertTrue(decoded[6] is CallLogDataEvent)
        assertTrue(decoded[7] is ErrorEvent)

        val callLog = decoded[6] as CallLogDataEvent
        assertEquals(1, callLog.items.size)
        assertEquals(CallOrigin.REMOTE_B, callLog.items.first().origin)
        assertEquals(125L, callLog.items.first().durationSeconds)
    }

    @Test
    fun `phone normalizer keeps USSD and international symbols while normalizing +84`() {
        assertEquals("+84901234567", PhoneNumberNormalizer.sanitizeForDial("tel: +84 (901) 234-567"))
        assertEquals("*101#", PhoneNumberNormalizer.sanitizeForDial(" *101# "))
        assertTrue(PhoneNumberNormalizer.areSameNumber("+84 901 234 567", "0901-234-567"))
        assertTrue(PhoneNumberNormalizer.areSameNumber("0084901234567", "0901234567"))
        assertTrue(PhoneNumberNormalizer.areSameNumber("84901234567", "0901234567"))
        assertFalse(PhoneNumberNormalizer.areSameNumber("0901234567", "0901234568"))
    }
}
