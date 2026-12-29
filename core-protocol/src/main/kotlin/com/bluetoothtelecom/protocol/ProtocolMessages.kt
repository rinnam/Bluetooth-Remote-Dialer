package com.bluetoothtelecom.protocol

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator

@Serializable
enum class CallStateType {
    IDLE,
    RINGING,
    OFFHOOK,
    DIALING,
    DISCONNECTED
}

@Serializable
enum class CallLogType {
    OUTGOING,
    INCOMING,
    MISSED,
    REJECTED
}

@Serializable
enum class CallOrigin {
    REMOTE_B,
    HOST_A,
    INCOMING
}

@Serializable
enum class ProtocolErrorCode {
    NO_PERMISSION,
    CALL_FAILED
}

@Serializable
enum class AudioRoute {
    EARPIECE,
    SPEAKER,
    BLUETOOTH
}

@Serializable
enum class ClipboardSource {
    HOST_A,
    REMOTE_B
}

@Serializable
data class SimInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String
)

@Serializable
data class CallLogItem(
    val id: String,
    val phoneNumber: String,
    val callType: CallLogType,
    val origin: CallOrigin,
    val timestamp: Long,
    val durationSeconds: Long
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("type")
sealed interface ProtocolMessage

// --- Remote (App B) -> Host (App A) ---

@Serializable
@SerialName("DIAL")
data class DialCommand(
    val phoneNumber: String,
    val subscriptionId: Int? = null,
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

@Serializable
@SerialName("END_CALL")
data class EndCallCommand(
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

@Serializable
@SerialName("SYNC_CALL_LOG")
data class SyncCallLogCommand(
    val limit: Int = BluetoothConstants.DEFAULT_CALL_LOG_SYNC_LIMIT,
    val sinceTimestamp: Long = 0L
) : ProtocolMessage

@Serializable
@SerialName("PING")
data class PingCommand(
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

@Serializable
@SerialName("OPEN_ZALO")
data class OpenZaloCommand(
    val phoneNumber: String,
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

@Serializable
@SerialName("SET_AUDIO_ROUTE")
data class SetAudioRouteCommand(
    val route: AudioRoute,
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

@Serializable
@SerialName("GET_SIM_LIST")
data class GetSimListCommand(
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

// --- Host (App A) -> Remote (App B) ---

@Serializable
@SerialName("PONG")
data class PongResponse(
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

@Serializable
@SerialName("CALL_STATE")
data class CallStateEvent(
    val state: CallStateType,
    val phoneNumber: String? = null,
    val errorMessage: String? = null
) : ProtocolMessage

@Serializable
@SerialName("CALL_LOG_DATA")
data class CallLogDataEvent(
    val items: List<CallLogItem>
) : ProtocolMessage

@Serializable
@SerialName("SIM_LIST")
data class SimListEvent(
    val sims: List<SimInfo>
) : ProtocolMessage

@Serializable
@SerialName("AUDIO_STATE")
data class AudioStateEvent(
    val currentRoute: AudioRoute,
    val availableRoutes: List<AudioRoute>
) : ProtocolMessage

@Serializable
@SerialName("ERROR")
data class ErrorEvent(
    val code: ProtocolErrorCode,
    val message: String
) : ProtocolMessage

// --- Bidirectional (App A <-> App B) ---

@Serializable
@SerialName("CLIPBOARD_SYNC")
data class ClipboardSyncEvent(
    val text: String,
    val source: ClipboardSource,
    val timestamp: Long = System.currentTimeMillis()
) : ProtocolMessage

/**
 * NDJSON encoder/decoder for [ProtocolMessage] packets.
 */
object ProtocolCodec {

    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
        prettyPrint = false
    }

    /**
     * Serializes a [ProtocolMessage] to a single-line JSON string (without trailing newline).
     */
    fun encode(message: ProtocolMessage): String {
        return json.encodeToString(ProtocolMessage.serializer(), message)
    }

    /**
     * Serializes a [ProtocolMessage] to a newline-delimited JSON line.
     */
    fun encodeLine(message: ProtocolMessage): String {
        return encode(message) + "\n"
    }

    /**
     * Parses a single NDJSON line into a [ProtocolMessage].
     */
    fun decode(line: String): Result<ProtocolMessage> = runCatching {
        val trimmed = line.trim()
        require(trimmed.isNotEmpty()) { "Empty protocol message line" }
        json.decodeFromString(ProtocolMessage.serializer(), trimmed)
    }
}
