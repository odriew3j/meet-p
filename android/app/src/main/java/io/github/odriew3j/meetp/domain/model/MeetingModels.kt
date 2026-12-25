package io.github.odriew3j.meetp.domain.model

import io.github.odriew3j.meetp.domain.util.RoomCodeValidator

/**
 * Core domain models for Meet-P. Pure Kotlin with zero Android imports.
 */
data class Participant(
    val name: String,
    val micEnabled: Boolean = true,
    val camEnabled: Boolean = true,
    val isSharing: Boolean = false,
    val isSelf: Boolean = false,
    val isLocallyMuted: Boolean = false,
    val isLocallyHidden: Boolean = false,
)

data class ChatMessage(
    val id: Long,
    val sender: String,
    val text: String,
    /** Unix timestamp in seconds (floating-point from Python `time.time()`). */
    val timestampSeconds: Double,
    val isSelf: Boolean,
)

enum class MediaKind(val wireByte: Byte) {
    VIDEO_JPEG(1),
    AUDIO_PCM(2);

    companion object {
        fun fromWireByte(value: Byte): MediaKind? = entries.firstOrNull { it.wireByte == value }
    }
}

/**
 * Relayed binary media frame decoded from `[kind][nameLen][sender][payload]`.
 * Uses custom equals/hashCode so data-class comparisons work on ByteArray payloads.
 */
data class MediaFrame(
    val kind: MediaKind,
    val sender: String,
    val payload: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MediaFrame) return false
        return kind == other.kind && sender == other.sender && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + sender.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/** Normalized protocol error codes from `meetp/server.py`. */
enum class ProtocolErrorCode(val wireCode: String) {
    BAD_MESSAGE("bad_message"),
    INVALID_INPUT("invalid_input"),
    NOT_JOINED("not_joined"),
    NAME_TAKEN("name_taken"),
    ROOM_FULL("room_full"),
    RATE_LIMITED("rate_limited"),
    UNKNOWN_TYPE("unknown_type"),
    SHARE_BUSY("share_busy"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(code: String): ProtocolErrorCode =
            entries.firstOrNull { it.wireCode == code } ?: UNKNOWN
    }
}

sealed interface MeetingError {
    data class ServerError(val code: ProtocolErrorCode, val detail: String) : MeetingError
    data object EmptyName : MeetingError
    data object InvalidServerUrl : MeetingError
    data object CleartextNotAllowed : MeetingError
    data object InvalidRoomCode : MeetingError
    data object MicPermissionDenied : MeetingError
    data object MicUnavailable : MeetingError
    data class ConnectionFailed(val reason: String?) : MeetingError
}

enum class AudioOutputRoute {
    SPEAKER,
    EARPIECE,
    HEADSET,
    BLUETOOTH,
}

sealed interface ConnectionPhase {
    data object Disconnected : ConnectionPhase
    data object Connecting : ConnectionPhase
    data object Connected : ConnectionPhase
    data class Reconnecting(val attempt: Int, val nextRetrySeconds: Int) : ConnectionPhase
}

enum class Screen {
    JOIN,
    MEETING,
}

/**
 * Complete unidirectional UI state for the single-activity Meet-P client.
 */
data class MeetingState(
    val screen: Screen = Screen.JOIN,
    val serverUrl: String = "",
    val displayName: String = "",
    val roomCodeInput: String = "",
    val activeRoomCode: String = "",
    val sessionToken: String = "",
    val connectionPhase: ConnectionPhase = ConnectionPhase.Disconnected,
    val hasJoinedOnce: Boolean = false,
    val isQuitting: Boolean = false,
    val participants: List<Participant> = emptyList(),
    val sharerName: String? = null,
    val localMicEnabled: Boolean = false,
    val localCamEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val isLocalSharing: Boolean = false,
    val audioRoute: AudioOutputRoute = AudioOutputRoute.SPEAKER,
    val chatMessages: List<ChatMessage> = emptyList(),
    val isChatOpen: Boolean = false,
    val unreadChatCount: Int = 0,
    val chatDraft: String = "",
    val roomCapacity: Int = RoomCodeValidator.DEFAULT_CAPACITY,
    val error: MeetingError? = null,
    val nextMessageId: Long = 1L,
) {
    val visibleParticipants: List<Participant>
        get() = participants.filterNot { it.isLocallyHidden }

    val hiddenParticipants: List<Participant>
        get() = participants.filter { it.isLocallyHidden }
}
