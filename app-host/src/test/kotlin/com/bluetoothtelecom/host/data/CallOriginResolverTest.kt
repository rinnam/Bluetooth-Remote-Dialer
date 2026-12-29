package com.bluetoothtelecom.host.data

import com.bluetoothtelecom.protocol.CallLogType
import com.bluetoothtelecom.protocol.CallOrigin
import org.junit.Assert.assertEquals
import org.junit.Test

class CallOriginResolverTest {

    @Test
    fun `incoming missed and rejected always resolve to INCOMING`() {
        val remoteRecords = listOf(
            RemoteCallRecord("0901234567", "0901234567", 1_000_000L)
        )
        assertEquals(
            CallOrigin.INCOMING,
            CallOriginResolver.resolveOrigin(CallLogType.INCOMING, "0901234567", 1_001_000L, remoteRecords)
        )
        assertEquals(
            CallOrigin.INCOMING,
            CallOriginResolver.resolveOrigin(CallLogType.MISSED, "0901234567", 1_001_000L, remoteRecords)
        )
        assertEquals(
            CallOrigin.INCOMING,
            CallOriginResolver.resolveOrigin(CallLogType.REJECTED, "0901234567", 1_001_000L, remoteRecords)
        )
    }

    @Test
    fun `outgoing matching normalized number within 15s resolves to REMOTE_B`() {
        val remoteRecords = listOf(
            RemoteCallRecord("0901234567", "0901 234 567", 1_000_000L)
        )
        val origin = CallOriginResolver.resolveOrigin(
            callType = CallLogType.OUTGOING,
            phoneNumber = "+84 901 234 567",
            callTimestamp = 1_012_000L,
            remoteRecords = remoteRecords
        )
        assertEquals(CallOrigin.REMOTE_B, origin)
    }

    @Test
    fun `outgoing outside 15s window or different number resolves to HOST_A`() {
        val remoteRecords = listOf(
            RemoteCallRecord("0901234567", "0901234567", 1_000_000L)
        )
        assertEquals(
            CallOrigin.HOST_A,
            CallOriginResolver.resolveOrigin(
                callType = CallLogType.OUTGOING,
                phoneNumber = "0901234567",
                callTimestamp = 1_016_000L,
                remoteRecords = remoteRecords
            )
        )
        assertEquals(
            CallOrigin.HOST_A,
            CallOriginResolver.resolveOrigin(
                callType = CallLogType.OUTGOING,
                phoneNumber = "0988888888",
                callTimestamp = 1_002_000L,
                remoteRecords = remoteRecords
            )
        )
    }
}
