package com.bluetoothtelecom.host.data

import android.content.Context
import com.bluetoothtelecom.protocol.BluetoothConstants
import com.bluetoothtelecom.protocol.CallLogType
import com.bluetoothtelecom.protocol.CallOrigin
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs

@Serializable
data class RemoteCallRecord(
    val normalizedNumber: String,
    val rawNumber: String,
    val timestamp: Long
)

/**
 * Pure matching logic for determining whether a system CallLog entry originated from Remote (App B),
 * Host (App A), or an incoming call.
 */
object CallOriginResolver {

    fun resolveOrigin(
        callType: CallLogType,
        phoneNumber: String,
        callTimestamp: Long,
        remoteRecords: List<RemoteCallRecord>,
        matchWindowMs: Long = BluetoothConstants.REMOTE_CALL_MATCH_WINDOW_MS
    ): CallOrigin {
        if (callType != CallLogType.OUTGOING) {
            return CallOrigin.INCOMING
        }
        val matched = remoteRecords.any { record ->
            PhoneNumberNormalizer.areSameNumber(record.normalizedNumber, phoneNumber) &&
                abs(callTimestamp - record.timestamp) <= matchWindowMs
        }
        return if (matched) CallOrigin.REMOTE_B else CallOrigin.HOST_A
    }
}

/**
 * Persists remote-initiated DIAL timestamps so [CallLogSyncManager] can label outgoing calls
 * with [CallOrigin.REMOTE_B] vs [CallOrigin.HOST_A].
 * Keeps up to 200 recent records and prunes records older than 30 days.
 */
class RemoteCallTracker(context: Context) {

    private val storageFile = File(context.filesDir, "remote_call_tracker.json")
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var cachedRecords: MutableList<RemoteCallRecord>? = null

    suspend fun recordRemoteDial(phoneNumber: String, timestamp: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val records = loadRecordsLocked()
                val normalized = PhoneNumberNormalizer.normalizeForComparison(phoneNumber)
                if (normalized.isNotEmpty()) {
                    records.add(
                        RemoteCallRecord(
                            normalizedNumber = normalized,
                            rawNumber = phoneNumber,
                            timestamp = timestamp
                        )
                    )
                }
                val pruned = pruneRecords(records, now = timestamp)
                cachedRecords = pruned.toMutableList()
                saveRecordsLocked(pruned)
            }
        }
    }

    suspend fun getRecentRecords(now: Long = System.currentTimeMillis()): List<RemoteCallRecord> {
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                val records = loadRecordsLocked()
                val pruned = pruneRecords(records, now = now)
                if (pruned.size != records.size) {
                    cachedRecords = pruned.toMutableList()
                    saveRecordsLocked(pruned)
                }
                pruned.toList()
            }
        }
    }

    private fun pruneRecords(records: List<RemoteCallRecord>, now: Long): List<RemoteCallRecord> {
        val cutoff = now - BluetoothConstants.REMOTE_CALL_RETENTION_MS
        return records
            .filter { it.timestamp >= cutoff }
            .sortedByDescending { it.timestamp }
            .take(BluetoothConstants.MAX_TRACKED_REMOTE_CALLS)
    }

    private fun loadRecordsLocked(): MutableList<RemoteCallRecord> {
        cachedRecords?.let { return it }
        if (!storageFile.exists()) {
            return mutableListOf<RemoteCallRecord>().also { cachedRecords = it }
        }
        val loaded = runCatching {
            val content = storageFile.readText(Charsets.UTF_8)
            if (content.isBlank()) {
                emptyList()
            } else {
                json.decodeFromString(ListSerializer(RemoteCallRecord.serializer()), content)
            }
        }.getOrDefault(emptyList())
        return loaded.toMutableList().also { cachedRecords = it }
    }

    private fun saveRecordsLocked(records: List<RemoteCallRecord>) {
        runCatching {
            val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tempFile.writeText(
                json.encodeToString(ListSerializer(RemoteCallRecord.serializer()), records),
                Charsets.UTF_8
            )
            if (!tempFile.renameTo(storageFile)) {
                storageFile.writeText(tempFile.readText(Charsets.UTF_8), Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }
}
