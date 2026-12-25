package io.github.odriew3j.meetp.data.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Outbound JSON signaling messages sent to `meetp/server.py` over the WebSocket text channel.
 *
 * The discriminator field `"type"` matches the Python server's `@handles("...")` registry.
 */
@Serializable
sealed interface ClientMessage {
    @Serializable
    @SerialName("join")
    data class Join(
        val name: String,
        val room: String,
        val token: String,
    ) : ClientMessage

    @Serializable
    @SerialName("chat")
    data class Chat(val text: String) : ClientMessage

    @Serializable
    @SerialName("state")
    data class State(val mic: Boolean, val cam: Boolean) : ClientMessage

    @Serializable
    @SerialName("share_start")
    data object ShareStart : ClientMessage

    @Serializable
    @SerialName("share_stop")
    data object ShareStop : ClientMessage

    @Serializable
    @SerialName("leave")
    data object Leave : ClientMessage
}

/**
 * Inbound JSON signaling messages received from `meetp/server.py`.
 *
 * TCP gives us ordered, reliable delivery for control and chat events so presence,
 * share locks, and chat ordering match across browser and Android clients.
 */
@Serializable
sealed interface ServerMessage {
    @Serializable
    @SerialName("joined")
    data class Joined(
        val room: String,
        val members: List<String> = emptyList(),
        /** Maps member name -> `[micEnabled, camEnabled]`. */
        val states: Map<String, List<Boolean>> = emptyMap(),
        val sharer: String? = null,
    ) : ServerMessage

    @Serializable
    @SerialName("member_joined")
    data class MemberJoined(val name: String) : ServerMessage

    @Serializable
    @SerialName("member_left")
    data class MemberLeft(val name: String) : ServerMessage

    @Serializable
    @SerialName("chat")
    data class Chat(
        val sender: String,
        val text: String,
        val ts: Double,
    ) : ServerMessage

    @Serializable
    @SerialName("state")
    data class State(
        val name: String,
        val mic: Boolean,
        val cam: Boolean,
    ) : ServerMessage

    @Serializable
    @SerialName("share")
    data class Share(val name: String? = null) : ServerMessage

    @Serializable
    @SerialName("error")
    data class Error(
        val code: String = "unknown",
        val detail: String = "",
    ) : ServerMessage
}
