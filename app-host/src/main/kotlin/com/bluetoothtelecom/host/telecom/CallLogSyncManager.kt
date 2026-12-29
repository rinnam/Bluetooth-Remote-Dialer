package com.bluetoothtelecom.host.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.provider.CallLog
import com.bluetoothtelecom.host.data.CallOriginResolver
import com.bluetoothtelecom.host.data.RemoteCallTracker
import com.bluetoothtelecom.protocol.BluetoothConstants
import com.bluetoothtelecom.protocol.CallLogItem
import com.bluetoothtelecom.protocol.CallLogType
import com.bluetoothtelecom.protocol.ProtocolErrorCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface CallLogSyncResult {
    data class Success(val items: List<CallLogItem>) : CallLogSyncResult
    data class Failure(val errorCode: ProtocolErrorCode, val message: String) : CallLogSyncResult
}

class CallLogSyncManager(
    private val context: Context,
    private val remoteCallTracker: RemoteCallTracker
) {

    @SuppressLint("MissingPermission")
    suspend fun readRecentCallLogs(
        limit: Int = BluetoothConstants.DEFAULT_CALL_LOG_SYNC_LIMIT,
        sinceTimestamp: Long = 0L
    ): CallLogSyncResult = withContext(Dispatchers.IO) {
        if (!HostPermissionHelper.hasReadCallLog(context)) {
            return@withContext CallLogSyncResult.Failure(
                ProtocolErrorCode.NO_PERMISSION,
                "Thiết bị SIM chưa được cấp quyền READ_CALL_LOG"
            )
        }

        val effectiveLimit = limit.coerceIn(1, 200)
        val remoteRecords = remoteCallTracker.getRecentRecords()

        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )

        val selection = if (sinceTimestamp > 0L) "${CallLog.Calls.DATE} > ?" else null
        val selectionArgs = if (sinceTimestamp > 0L) arrayOf(sinceTimestamp.toString()) else null
        val sortOrder = "${CallLog.Calls.DATE} DESC"

        val items = mutableListOf<CallLogItem>()

        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                val numberIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durationIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)

                while (cursor.moveToNext() && items.size < effectiveLimit) {
                    val id = if (idIdx >= 0) cursor.getString(idIdx) ?: "" else ""
                    val number = if (numberIdx >= 0) cursor.getString(numberIdx) ?: "" else ""
                    val rawType = if (typeIdx >= 0) cursor.getInt(typeIdx) else CallLog.Calls.OUTGOING_TYPE
                    val timestamp = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val duration = if (durationIdx >= 0) cursor.getLong(durationIdx) else 0L

                    val mappedType = mapCallType(rawType) ?: continue
                    val origin = CallOriginResolver.resolveOrigin(
                        callType = mappedType,
                        phoneNumber = number,
                        callTimestamp = timestamp,
                        remoteRecords = remoteRecords
                    )

                    items.add(
                        CallLogItem(
                            id = id.ifBlank { "${timestamp}_${items.size}" },
                            phoneNumber = number.ifBlank { "Không rõ số" },
                            callType = mappedType,
                            origin = origin,
                            timestamp = timestamp,
                            durationSeconds = duration.coerceAtLeast(0L)
                        )
                    )
                }
            }
        }.onFailure { error ->
            return@withContext CallLogSyncResult.Failure(
                ProtocolErrorCode.CALL_FAILED,
                "Lỗi đọc lịch sử cuộc gọi: ${error.localizedMessage ?: "Không rõ"}"
            )
        }

        CallLogSyncResult.Success(items)
    }

    private fun mapCallType(systemType: Int): CallLogType? {
        return when (systemType) {
            CallLog.Calls.OUTGOING_TYPE -> CallLogType.OUTGOING
            CallLog.Calls.INCOMING_TYPE -> CallLogType.INCOMING
            CallLog.Calls.MISSED_TYPE -> CallLogType.MISSED
            CallLog.Calls.REJECTED_TYPE -> CallLogType.REJECTED
            CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> CallLogType.INCOMING
            else -> null
        }
    }
}
