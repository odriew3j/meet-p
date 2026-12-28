package io.github.odriew3j.meetp.data.network

import io.github.odriew3j.meetp.data.protocol.ClientMessage
import io.github.odriew3j.meetp.data.protocol.MeetPCodec
import io.github.odriew3j.meetp.data.protocol.ServerMessage
import io.github.odriew3j.meetp.domain.model.MediaFrame
import io.github.odriew3j.meetp.domain.model.MediaKind
import io.github.odriew3j.meetp.domain.model.ProtocolErrorCode
import io.github.odriew3j.meetp.domain.repository.MeetingTransport
import io.github.odriew3j.meetp.domain.repository.TransportEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real OkHttp WebSocket implementation of [MeetingTransport].
 *
 * Uses a single TCP WebSocket connection for signaling, chat, and relayed media frames,
 * matching `meetp/server.py`. Ping/pong heartbeat (10s) is configured on the injected [OkHttpClient]
 * so dead connections are detected cleanly even when Wi-Fi drops silently.
 */
@Singleton
class OkHttpMeetingTransport @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val codec: MeetPCodec,
) : MeetingTransport {

    // Unlimited, so joined/member_left are never dropped; control traffic is small.
    private val _events = Channel<TransportEvent>(Channel.UNLIMITED)
    override val events: Flow<TransportEvent> = _events.receiveAsFlow()

    private val _media = MutableSharedFlow<MediaFrame>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val media: Flow<MediaFrame> = _media.asSharedFlow()

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var connectionGeneration: Long = 0L

    @Synchronized
    override fun connect(serverUrl: String) {
        // Close any previous socket cleanly before opening a replacement.
        activeSocket?.cancel()
        val generation = ++connectionGeneration
        val request = Request.Builder().url(serverUrl).build()
        activeSocket = okHttpClient.newWebSocket(
            request,
            MeetPWebSocketListener(generation),
        )
    }

    override fun sendJoin(name: String, room: String, token: String): Boolean =
        sendText(ClientMessage.Join(name = name, room = room, token = token))

    override fun sendChat(text: String): Boolean =
        sendText(ClientMessage.Chat(text = text))

    override fun sendState(mic: Boolean, cam: Boolean): Boolean =
        sendText(ClientMessage.State(mic = mic, cam = cam))

    override fun sendShareStart(): Boolean =
        sendText(ClientMessage.ShareStart)

    override fun sendShareStop(): Boolean =
        sendText(ClientMessage.ShareStop)

    override fun sendLeave(): Boolean =
        sendText(ClientMessage.Leave)

    override fun sendMedia(kind: MediaKind, payload: ByteArray): Boolean {
        val socket = activeSocket ?: return false
        val encoded = codec.encodeBinaryFrame(kind, payload) ?: return false
        return socket.send(encoded.toByteString())
    }

    override fun queueSizeBytes(): Long = activeSocket?.queueSize() ?: 0L

    @Synchronized
    override fun disconnect(graceful: Boolean) {
        connectionGeneration += 1
        val socket = activeSocket
        activeSocket = null
        if (graceful) {
            socket?.close(NORMAL_CLOSURE_CODE, "Client left")
        } else {
            socket?.cancel()
        }
    }

    private fun sendText(message: ClientMessage): Boolean {
        val socket = activeSocket ?: return false
        return socket.send(codec.encodeClientMessage(message))
    }

    private inner class MeetPWebSocketListener(
        private val generation: Long,
    ) : WebSocketListener() {

        private fun isCurrent(): Boolean = generation == connectionGeneration

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (!isCurrent()) return
            _events.trySend(TransportEvent.Open)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!isCurrent()) return
            val decoded = codec.decodeServerMessage(text) ?: return
            val event = when (decoded) {
                is ServerMessage.Joined -> TransportEvent.Joined(
                    room = decoded.room,
                    members = decoded.members,
                    states = decoded.states.mapValues { (_, pair) ->
                        val mic = pair.getOrNull(0) ?: true
                        val cam = pair.getOrNull(1) ?: true
                        mic to cam
                    },
                    sharer = decoded.sharer,
                )
                is ServerMessage.MemberJoined -> TransportEvent.MemberJoined(decoded.name)
                is ServerMessage.MemberLeft -> TransportEvent.MemberLeft(decoded.name)
                is ServerMessage.Chat -> TransportEvent.Chat(
                    sender = decoded.sender,
                    text = decoded.text,
                    timestampSeconds = decoded.ts,
                )
                is ServerMessage.State -> TransportEvent.StateChanged(
                    name = decoded.name,
                    mic = decoded.mic,
                    cam = decoded.cam,
                )
                is ServerMessage.Share -> TransportEvent.ShareChanged(decoded.name)
                is ServerMessage.Error -> TransportEvent.Error(
                    code = ProtocolErrorCode.fromWire(decoded.code),
                    detail = decoded.detail,
                )
            }
            _events.trySend(event)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (!isCurrent()) return
            val frame = codec.decodeBinaryFrame(bytes.toByteArray()) ?: return
            _media.tryEmit(frame)
        }

        /** OkHttp reports [onClosed] only after we answer the server's close frame. */
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSURE_CODE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (!isCurrent()) return
            activeSocket = null
            _events.trySend(TransportEvent.Closed(code, reason.ifBlank { null }))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (!isCurrent()) return
            activeSocket = null
            _events.trySend(TransportEvent.Failure(t.localizedMessage ?: t.javaClass.simpleName))
        }
    }

    companion object {
        private const val NORMAL_CLOSURE_CODE = 1000
    }
}
