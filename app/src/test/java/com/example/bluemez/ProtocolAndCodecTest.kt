package com.example.bluemez

import com.example.bluemez.protocol.BlueMezProtocol
import com.example.bluemez.protocol.InvalidPacketException
import com.example.bluemez.protocol.MeshPacket
import com.example.bluemez.protocol.PacketCodec
import com.example.bluemez.protocol.PacketType
import com.example.bluemez.protocol.PayloadCodecs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class ProtocolAndCodecTest {

    @Test
    fun `packet framing roundtrip handles unicode and all fields`() {
        val payload = PayloadCodecs.encodeChatContent(
            PayloadCodecs.EncryptedChatContent(
                messageId = "msg-101",
                textBody = "ഹലോ BlueMez 🚀",
                replyToMessageId = "msg-100",
                replyToPreview = "Earlier text"
            )
        )
        val packet = MeshPacket(
            type = PacketType.ENCRYPTED_ENVELOPE,
            packetId = "pkt-1",
            senderId = "peerA",
            recipientId = "peerC",
            previousHopId = "peerB",
            createdAt = 1700000000L,
            expiresAt = 1700086400L,
            hopCount = 1,
            ttl = 4,
            payload = payload
        )
        val encoded = PacketCodec.encode(packet)
        val decoded = PacketCodec.decodeFrameBytes(encoded)
        assertEquals(packet, decoded)
        val decodedChat = PayloadCodecs.decodeChatContent(decoded.payload)
        assertEquals("ഹലോ BlueMez 🚀", decodedChat.textBody)
        assertEquals("msg-100", decodedChat.replyToMessageId)
    }

    @Test
    fun `partial stream reads decode complete packet accurately`() {
        val packet = MeshPacket(
            type = PacketType.ROUTE_REQUEST,
            packetId = "rreq-1",
            senderId = "A",
            recipientId = BlueMezProtocol.BROADCAST_RECIPIENT,
            payload = PayloadCodecs.encodeRouteRequest(
                PayloadCodecs.RouteRequestPayload("r1", "A", "Device A", "*", listOf("A"))
            )
        )
        val bytes = PacketCodec.encode(packet)
        val trickleStream = object : InputStream() {
            private var pos = 0
            override fun read(): Int = if (pos < bytes.size) bytes[pos++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= bytes.size) return -1
                val take = minOf(2, len, bytes.size - pos)
                System.arraycopy(bytes, pos, b, off, take)
                pos += take
                return take
            }
        }
        val decoded = PacketCodec.readFrame(trickleStream)
        assertEquals(packet, decoded)
        assertNull(PacketCodec.readFrame(trickleStream))
    }

    @Test(expected = InvalidPacketException::class)
    fun `invalid magic header is rejected`() {
        val bad = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x00, 0x00, 0x00, 0x20) + ByteArray(32)
        PacketCodec.readFrame(ByteArrayInputStream(bad))
    }

    @Test(expected = InvalidPacketException::class)
    fun `corrupted CRC32 byte is rejected`() {
        val packet = MeshPacket(
            type = PacketType.KEEPALIVE,
            packetId = "ka-1",
            senderId = "peerA",
            recipientId = "*"
        )
        val encoded = PacketCodec.encode(packet)
        encoded[encoded.size - 1] = (encoded[encoded.size - 1].toInt() xor 0xFF).toByte()
        PacketCodec.decodeFrameBytes(encoded)
    }

    @Test
    fun `file chunk payload roundtrip preserves binary bytes`() {
        val chunk = PayloadCodecs.FileChunkPayload(
            transferId = "tr-9",
            chunkIndex = 3,
            totalChunks = 10,
            iv = ByteArray(12) { it.toByte() },
            encryptedChunk = ByteArray(1024) { (it * 3).toByte() }
        )
        val encoded = PayloadCodecs.encodeFileChunk(chunk)
        val decoded = PayloadCodecs.decodeFileChunk(encoded)
        assertEquals("tr-9", decoded.transferId)
        assertEquals(3, decoded.chunkIndex)
        assertArrayEquals(chunk.iv, decoded.iv)
        assertArrayEquals(chunk.encryptedChunk, decoded.encryptedChunk)
    }
}
