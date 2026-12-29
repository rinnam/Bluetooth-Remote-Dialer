package com.bluetoothtelecom.protocol

import java.util.UUID

/**
 * Shared Bluetooth Classic RFCOMM/SPP and protocol timing constants used by both
 * `:app-host` and `:app-remote`.
 */
object BluetoothConstants {
    const val SPP_SERVICE_NAME: String = "BluetoothRemoteDialerService"
    const val APP_UUID_STRING: String = "8ce255c0-200a-11e0-ac64-0800200c9a66"
    val APP_UUID: UUID = UUID.fromString(APP_UUID_STRING)

    const val HEARTBEAT_INTERVAL_MS: Long = 10_000L
    const val HEARTBEAT_TIMEOUT_MS: Long = 15_000L
    const val REMOTE_CALL_MATCH_WINDOW_MS: Long = 15_000L
    const val CALL_LOG_POST_IDLE_DELAY_MS: Long = 1_500L
    const val DEFAULT_CALL_LOG_SYNC_LIMIT: Int = 50
    const val MAX_TRACKED_REMOTE_CALLS: Int = 200
    const val REMOTE_CALL_RETENTION_MS: Long = 30L * 24L * 60L * 60L * 1000L
}
