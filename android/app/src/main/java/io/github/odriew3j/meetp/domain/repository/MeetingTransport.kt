package io.github.odriew3j.meetp.domain.repository

import io.github.odriew3j.meetp.domain.model.MediaFrame
import io.github.odriew3j.meetp.domain.model.MediaKind
import io.github.odriew3j.meetp.domain.model.ProtocolErrorCode
import kotlinx.coroutines.flow.Flow

/**
 * Signaling events delivered by the underlying transport. Media frames use [MeetingTransport.media].
 */
sealed interface TransportEvent {
    data object Open : TransportEvent
    data class Joined(
        val room: String,
        val members: List<String>,
        val states: Map<String, Pair<Boolean, Boolean>>,
        val sharer: String?,
    ) : TransportEvent

    data class MemberJoined(val name: String) : TransportEvent
    data class MemberLeft(val name: String) : TransportEvent
    data class Chat(val sender: String, val text: String, val timestampSeconds: Double) : TransportEvent
    data class StateChanged(val name: String, val mic: Boolean, val cam: Boolean) : TransportEvent
    data class ShareChanged(val name: String?) : TransportEvent
    data class Error(val code: ProtocolErrorCode, val detail: String) : TransportEvent
    data class Closed(val code: Int, val reason: String?) : TransportEvent
    data class Failure(val reason: String?) : TransportEvent
}

/**
 * Abstraction over the single WebSocket connection so tests can substitute a fake socket.
 */
interface MeetingTransport {
    /** Control events, delivered in order and never dropped. Intended for a single collector. */
    val events: Flow<TransportEvent>

    /** Incoming media frames. Lossy: the oldest frames are dropped if the collector falls behind. */
    val media: Flow<MediaFrame>

    fun connect(serverUrl: String)
    fun sendJoin(name: String, room: String, token: String): Boolean
    fun sendChat(text: String): Boolean
    fun sendState(mic: Boolean, cam: Boolean): Boolean
    fun sendShareStart(): Boolean
    fun sendShareStop(): Boolean
    fun sendLeave(): Boolean
    fun sendMedia(kind: MediaKind, payload: ByteArray): Boolean
    fun queueSizeBytes(): Long
    fun disconnect(graceful: Boolean)
}

data class SavedJoinPrefs(
    val serverUrl: String,
    val displayName: String,
)

interface PreferencesRepository {
    val savedPrefs: Flow<SavedJoinPrefs>
    suspend fun saveJoinPrefs(serverUrl: String, displayName: String)
}
