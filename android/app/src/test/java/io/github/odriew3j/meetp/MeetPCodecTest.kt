package io.github.odriew3j.meetp

import io.github.odriew3j.meetp.data.protocol.ClientMessage
import io.github.odriew3j.meetp.data.protocol.MeetPCodec
import io.github.odriew3j.meetp.data.protocol.ServerMessage
import io.github.odriew3j.meetp.domain.model.MediaKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class MeetPCodecTest {

    private val codec = MeetPCodec()

    @Test
    fun encodeClientMessagesContainExpectedTypeAndFields() {
        val join = codec.encodeClientMessage(ClientMessage.Join("ali", "AB12", "deadbeef"))
        assertTrue(join.contains("\"type\":\"join\""))
        assertTrue(join.contains("\"name\":\"ali\""))
        assertTrue(join.contains("\"room\":\"AB12\""))
        assertTrue(join.contains("\"token\":\"deadbeef\""))

        val chat = codec.encodeClientMessage(ClientMessage.Chat("سلام"))
        assertTrue(chat.contains("\"type\":\"chat\""))
        assertTrue(chat.contains("سلام"))

        val state = codec.encodeClientMessage(ClientMessage.State(mic = true, cam = false))
        assertTrue(state.contains("\"type\":\"state\""))
        assertTrue(state.contains("\"mic\":true"))
        assertTrue(state.contains("\"cam\":false"))

        assertEquals("{\"type\":\"share_start\"}", codec.encodeClientMessage(ClientMessage.ShareStart))
        assertEquals("{\"type\":\"share_stop\"}", codec.encodeClientMessage(ClientMessage.ShareStop))
        assertEquals("{\"type\":\"leave\"}", codec.encodeClientMessage(ClientMessage.Leave))
    }

    @Test
    fun decodeJoinedWithStatesAndNullSharer() {
        val raw = """
            {"type":"joined","room":"ROOM42","members":["ali","مریم"],"states":{"ali":[true,false],"مریم":[false,true]},"sharer":null}
        """.trimIndent()
        val msg = codec.decodeServerMessage(raw) as ServerMessage.Joined
        assertEquals("ROOM42", msg.room)
        assertEquals(listOf("ali", "مریم"), msg.members)
        assertEquals(listOf(true, false), msg.states["ali"])
        assertEquals(listOf(false, true), msg.states["مریم"])
        assertNull(msg.sharer)
    }

    @Test
    fun decodeOtherServerMessages() {
        val memberJoined = codec.decodeServerMessage("""{"type":"member_joined","name":"sara"}""")
        assertEquals(ServerMessage.MemberJoined("sara"), memberJoined)

        val memberLeft = codec.decodeServerMessage("""{"type":"member_left","name":"sara"}""")
        assertEquals(ServerMessage.MemberLeft("sara"), memberLeft)

        val chat = codec.decodeServerMessage("""{"type":"chat","sender":"ali","text":"<b>hi</b>","ts":1730000000.5}""")
        assertEquals(ServerMessage.Chat("ali", "<b>hi</b>", 1730000000.5), chat)

        val state = codec.decodeServerMessage("""{"type":"state","name":"ali","mic":false,"cam":true}""")
        assertEquals(ServerMessage.State("ali", mic = false, cam = true), state)

        val share = codec.decodeServerMessage("""{"type":"share","name":"ali"}""")
        assertEquals(ServerMessage.Share("ali"), share)

        val shareNull = codec.decodeServerMessage("""{"type":"share","name":null}""")
        assertEquals(ServerMessage.Share(null), shareNull)

        val error = codec.decodeServerMessage("""{"type":"error","code":"name_taken","detail":"Name already used"}""")
        assertEquals(ServerMessage.Error("name_taken", "Name already used"), error)
    }

    @Test
    fun decodeMalformedAndUnknownMessagesReturnNull() {
        assertNull(codec.decodeServerMessage("not json"))
        assertNull(codec.decodeServerMessage("""{"foo":"bar"}"""))
        assertNull(codec.decodeServerMessage("""{"type":"future_event","data":123}"""))
    }

    @Test
    fun encodeBinaryFrameRejectsOversizedAndEmpty() {
        val encoded = codec.encodeBinaryFrame(MediaKind.VIDEO_JPEG, byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        assertNotNull(encoded)
        assertArrayEquals(byteArrayOf(1, 0xFF.toByte(), 0xD8.toByte()), encoded)

        assertNull(codec.encodeBinaryFrame(MediaKind.AUDIO_PCM, ByteArray(0)))
        assertNull(codec.encodeBinaryFrame(MediaKind.VIDEO_JPEG, ByteArray(MeetPCodec.MAX_FRAME_BYTES)))
    }

    @Test
    fun decodeBinaryFrameHandlesPersianUtf8Name() {
        val sender = "محمد موسوی"
        val senderBytes = sender.toByteArray(StandardCharsets.UTF_8)
        val payload = byteArrayOf(10, 20, 30, 40)
        val raw = ByteArray(2 + senderBytes.size + payload.size)
        raw[0] = MediaKind.AUDIO_PCM.wireByte
        raw[1] = senderBytes.size.toByte()
        senderBytes.copyInto(raw, destinationOffset = 2)
        payload.copyInto(raw, destinationOffset = 2 + senderBytes.size)

        val frame = codec.decodeBinaryFrame(raw)
        assertNotNull(frame)
        assertEquals(MediaKind.AUDIO_PCM, frame!!.kind)
        assertEquals(sender, frame.sender)
        assertArrayEquals(payload, frame.payload)
    }

    @Test
    fun decodeBinaryFrameHandlesUnsignedNameLengthOver127() {
        val sender = "a".repeat(140)
        val senderBytes = sender.toByteArray(StandardCharsets.UTF_8)
        val payload = byteArrayOf(1, 2, 3)
        val raw = ByteArray(2 + senderBytes.size + payload.size)
        raw[0] = MediaKind.VIDEO_JPEG.wireByte
        raw[1] = senderBytes.size.toByte() // -116 signed, 140 unsigned
        senderBytes.copyInto(raw, destinationOffset = 2)
        payload.copyInto(raw, destinationOffset = 2 + senderBytes.size)

        val frame = codec.decodeBinaryFrame(raw)
        assertNotNull(frame)
        assertEquals(sender, frame!!.sender)
        assertArrayEquals(payload, frame.payload)
    }

    @Test
    fun decodeBinaryFrameRejectsInvalidKindOrTruncated() {
        assertNull(codec.decodeBinaryFrame(byteArrayOf()))
        assertNull(codec.decodeBinaryFrame(byteArrayOf(1)))
        assertNull(codec.decodeBinaryFrame(byteArrayOf(9, 3, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 1)))
        assertNull(codec.decodeBinaryFrame(byteArrayOf(1, 5, 'a'.code.toByte(), 'b'.code.toByte())))
        assertNull(codec.decodeBinaryFrame(byteArrayOf(1, 0, 42)))
    }
}
