package io.github.odriew3j.meetp.data.protocol

import io.github.odriew3j.meetp.domain.model.MediaFrame
import io.github.odriew3j.meetp.domain.model.MediaKind
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single codec responsible for encoding/decoding Meet-P text (JSON) and binary (media relay) frames.
 *
 * Binary wire format (from `meetp/server.py` `_relay_media`):
 * - Client → Server: `[1 byte kind][payload]`
 * - Server → Client: `[1 byte kind][1 byte unsigned nameLen][sender UTF-8][payload]`
 *   where `kind = 1` is JPEG video and `kind = 2` is 16 kHz mono Int16 LE PCM audio.
 */
@Singleton
class MeetPCodec @Inject constructor() {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
        isLenient = false
    }

    /** Encodes a [ClientMessage] into a JSON WebSocket text frame. */
    fun encodeClientMessage(message: ClientMessage): String =
        json.encodeToString(ClientMessage.serializer(), message)

    /**
     * Decodes a JSON WebSocket text frame into a [ServerMessage].
     *
     * Returns `null` for malformed JSON or unrecognized `"type"` values so the socket reader
     * stays resilient against unexpected frames.
     */
    fun decodeServerMessage(raw: String): ServerMessage? {
        val type = try {
            json.parseToJsonElement(raw).jsonObject["type"]?.jsonPrimitive?.content
        } catch (_: Exception) {
            return null
        } ?: return null

        return try {
            when (type) {
                "joined" -> json.decodeFromString(ServerMessage.Joined.serializer(), raw)
                "member_joined" -> json.decodeFromString(ServerMessage.MemberJoined.serializer(), raw)
                "member_left" -> json.decodeFromString(ServerMessage.MemberLeft.serializer(), raw)
                "chat" -> json.decodeFromString(ServerMessage.Chat.serializer(), raw)
                "state" -> json.decodeFromString(ServerMessage.State.serializer(), raw)
                "share" -> json.decodeFromString(ServerMessage.Share.serializer(), raw)
                "error" -> json.decodeFromString(ServerMessage.Error.serializer(), raw)
                else -> null
            }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Encodes an outbound media payload as `[kind][payload]`.
     *
     * Returns `null` if the resulting frame would exceed the server's 256 KB WebSocket limit.
     */
    fun encodeBinaryFrame(kind: MediaKind, payload: ByteArray): ByteArray? {
        if (payload.isEmpty()) return null
        val total = 1 + payload.size
        if (total > MAX_FRAME_BYTES) return null
        val frame = ByteArray(total)
        frame[0] = kind.wireByte
        payload.copyInto(frame, destinationOffset = 1)
        return frame
    }

    /**
     * Decodes an inbound relayed media frame `[kind][nameLen (unsigned)][sender UTF-8][payload]`.
     *
     * Uses `and 0xFF` on the length byte so multi-byte UTF-8 sender names (e.g. Persian) up to
     * 255 bytes are parsed without signed-byte wraparound.
     */
    fun decodeBinaryFrame(raw: ByteArray): MediaFrame? {
        if (raw.size < 2) return null
        val kind = MediaKind.fromWireByte(raw[0]) ?: return null
        val nameLen = raw[1].toInt() and 0xFF
        val payloadOffset = 2 + nameLen
        if (nameLen == 0 || raw.size <= payloadOffset) return null
        val sender = String(raw, 2, nameLen, StandardCharsets.UTF_8)
        val payload = raw.copyOfRange(payloadOffset, raw.size)
        return MediaFrame(kind = kind, sender = sender, payload = payload)
    }

    companion object {
        /** Matches `max_size=256 * 1024` in `meetp/server.py`. */
        const val MAX_FRAME_BYTES = 256 * 1024
    }
}
