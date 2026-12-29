package com.bluetoothtelecom.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCodecTest {

    @Test
    fun `encode and decode DIAL command preserves discriminator and fields`() {
        val cmd = DialCommand(phoneNumber = "0901234567", subscriptionId = 2, timestamp = 1700000000000L)
        val encoded = ProtocolCodec.encode(cmd)

        assertTrue(encoded.contains(""""type":"DIAL""""))
        assertTrue(encoded.contains(""""phoneNumber":"0901234567""""))
        assertTrue(encoded.contains(""""subscriptionId":2"""))
        assertFalse(encoded.contains("\n"))

        val decoded = ProtocolCodec.decode(encoded).getOrThrow()
        assertEquals(cmd, decoded)
    }

    @Test
    fun `decode spec v1 and v2 JSON payloads works for all message types`() {
        val rawPayloads = listOf(
            """{"type": "DIAL", "phoneNumber": "0901234567", "timestamp": 1700000000000}""",
            """{"type": "DIAL", "phoneNumber": "0901234567", "subscriptionId": 1, "timestamp": 1700000000000}""",
            """{"type": "END_CALL", "timestamp": 1700000000000}""",
            """{"type": "SYNC_CALL_LOG", "limit": 50, "sinceTimestamp": 0}""",
            """{"type": "PING", "timestamp": 1700000000000}""",
            """{"type": "PONG", "timestamp": 1700000000000}""",
            """{"type": "CALL_STATE", "state": "OFFHOOK", "phoneNumber": "0901234567", "errorMessage": null}""",
            """{"type": "CALL_LOG_DATA", "items": [{"id": "1024", "phoneNumber": "0901234567", "callType": "OUTGOING", "origin": "REMOTE_B", "timestamp": 1700000000000, "durationSeconds": 125}]}""",
            """{"type": "ERROR", "code": "NO_PERMISSION", "message": "Missing CALL_PHONE"}""",
            """{"type": "OPEN_ZALO", "phoneNumber": "0901234567", "timestamp": 1700000000000}""",
            """{"type": "SET_AUDIO_ROUTE", "route": "SPEAKER", "timestamp": 1700000000000}""",
            """{"type": "GET_SIM_LIST", "timestamp": 1700000000000}""",
            """{"type": "SIM_LIST", "sims": [{"subscriptionId": 1, "slotIndex": 0, "displayName": "Viettel", "carrierName": "Viettel Telecom"}]}""",
            """{"type": "AUDIO_STATE", "currentRoute": "SPEAKER", "availableRoutes": ["EARPIECE", "SPEAKER", "BLUETOOTH"]}""",
            """{"type": "CLIPBOARD_SYNC", "text": "0901234567", "source": "REMOTE_B", "timestamp": 1700000000000}"""
        )

        val decoded = rawPayloads.map { ProtocolCodec.decode(it).getOrThrow() }
        val v1Dial = decoded[0] as DialCommand
        assertNull(v1Dial.subscriptionId)
        val v2Dial = decoded[1] as DialCommand
        assertEquals(1, v2Dial.subscriptionId)

        assertTrue(decoded[9] is OpenZaloCommand)
        assertTrue(decoded[10] is SetAudioRouteCommand)
        assertEquals(AudioRoute.SPEAKER, (decoded[10] as SetAudioRouteCommand).route)
        assertTrue(decoded[11] is GetSimListCommand)

        val simList = decoded[12] as SimListEvent
        assertEquals(1, simList.sims.size)
        assertEquals("Viettel", simList.sims.first().displayName)

        val audioState = decoded[13] as AudioStateEvent
        assertEquals(AudioRoute.SPEAKER, audioState.currentRoute)
        assertEquals(listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER, AudioRoute.BLUETOOTH), audioState.availableRoutes)

        val clipboard = decoded[14] as ClipboardSyncEvent
        assertEquals(ClipboardSource.REMOTE_B, clipboard.source)
        assertEquals("0901234567", clipboard.text)
    }

    @Test
    fun `phone normalizer keeps USSD and international symbols while sanitizing Zalo numbers`() {
        assertEquals("+84901234567", PhoneNumberNormalizer.sanitizeForDial("tel: +84 (901) 234-567"))
        assertEquals("*101#", PhoneNumberNormalizer.sanitizeForDial(" *101# "))
        assertEquals("+84901234567", PhoneNumberNormalizer.sanitizeForZalo("tel: +84 (901) 234-567 *#"))
        assertTrue(PhoneNumberNormalizer.areSameNumber("+84 901 234 567", "0901-234-567"))
        assertTrue(PhoneNumberNormalizer.areSameNumber("0084901234567", "0901234567"))
        assertTrue(PhoneNumberNormalizer.areSameNumber("84901234567", "0901234567"))
        assertFalse(PhoneNumberNormalizer.areSameNumber("0901234567", "0901234568"))
    }
}
