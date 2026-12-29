package com.example.bluemez

import com.example.bluemez.call.MuLawCodec
import com.example.bluemez.protocol.MeshPacket
import com.example.bluemez.protocol.PacketCodec
import com.example.bluemez.protocol.PacketType
import com.example.bluemez.protocol.PayloadCodecs
import com.example.bluemez.transfer.FileValidation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AdvancedFeaturesTest {

    @Test
    fun muLawCodec_compressesTwoToOneAndPreservesSignal() {
        val sampleCount = 640
        val pcm = ShortArray(sampleCount) { i ->
            (sin(2.0 * PI * 440.0 * i / 16_000.0) * 18_000.0).toInt().toShort()
        }

        val encoded = MuLawCodec.encode(pcm)
        assertEquals(sampleCount, encoded.size) // 1 byte/sample vs 2 bytes/sample PCM16

        val decoded = MuLawCodec.decode(encoded)
        assertEquals(sampleCount, decoded.size)

        val maxError = pcm.indices.maxOf { idx -> abs(pcm[idx].toInt() - decoded[idx].toInt()) }
        assertTrue("Expected bounded G.711 quantization error, got $maxError", maxError < 900)
    }

    @Test
    fun muLawCodec_handlesSilenceAndClipping() {
        val pcm = shortArrayOf(0, 32767, -32768)
        val decoded = MuLawCodec.decode(MuLawCodec.encode(pcm))
        assertTrue(abs(decoded[0].toInt()) <= 8)
        assertTrue(decoded[1] > 30_000)
        assertTrue(decoded[2] < -30_000)
    }

    @Test
    fun callSignalPacket_roundTripsThroughPacketCodec() {
        val payload = PayloadCodecs.CallSignalPayload(
            callId = "call-123",
            callerName = "Alice Phone",
            sampleRate = 16_000,
            reason = "",
            ephemeralPublicKey = byteArrayOf(1, 2, 3, 4),
            keySignature = byteArrayOf(5, 6, 7, 8)
        )
        val packet = MeshPacket(
            type = PacketType.CALL_INVITE,
            packetId = "cinv-123",
            senderId = "peerA",
            recipientId = "peerB",
            ttl = 1,
            payload = PayloadCodecs.encodeCallSignal(payload)
        )

        val wire = PacketCodec.encode(packet)
        val parsed = PacketCodec.decodeFrameBytes(wire)
        assertEquals(PacketType.CALL_INVITE, parsed.type)

        val decoded = PayloadCodecs.decodeCallSignal(parsed.payload)
        assertEquals("call-123", decoded.callId)
        assertEquals("Alice Phone", decoded.callerName)
        assertEquals(16_000, decoded.sampleRate)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), decoded.ephemeralPublicKey)
        assertArrayEquals(byteArrayOf(5, 6, 7, 8), decoded.keySignature)
    }

    @Test
    fun callAudioPacket_roundTripsThroughPacketCodec() {
        val fakeIv = ByteArray(12) { it.toByte() }
        val fakeCipher = ByteArray(656) { (it * 3).toByte() }
        val packet = MeshPacket(
            type = PacketType.CALL_AUDIO,
            packetId = "caud-123-7",
            senderId = "peerA",
            recipientId = "peerB",
            ttl = 1,
            payload = PayloadCodecs.encodeCallAudio(
                PayloadCodecs.CallAudioPayload(
                    callId = "call-123",
                    sequence = 7,
                    iv = fakeIv,
                    encryptedFrame = fakeCipher
                )
            )
        )

        val parsed = PacketCodec.decodeFrameBytes(PacketCodec.encode(packet))
        assertEquals(PacketType.CALL_AUDIO, parsed.type)

        val decoded = PayloadCodecs.decodeCallAudio(parsed.payload)
        assertEquals("call-123", decoded.callId)
        assertEquals(7, decoded.sequence)
        assertArrayEquals(fakeIv, decoded.iv)
        assertArrayEquals(fakeCipher, decoded.encryptedFrame)
    }

    @Test
    fun avatarUpdatePacket_roundTripsThroughPacketCodec() {
        val img = ByteArray(2048) { (it % 251).toByte() }
        val ts = 1_735_000_123_456L
        val packet = MeshPacket(
            type = PacketType.AVATAR_UPDATE,
            packetId = "av-1",
            senderId = "peerA",
            recipientId = "peerB",
            ttl = 1,
            payload = PayloadCodecs.encodeAvatarUpdate(
                PayloadCodecs.AvatarUpdatePayload(
                    mimeType = "image/jpeg",
                    avatarBytes = img,
                    updatedAt = ts
                )
            )
        )

        val parsed = PacketCodec.decodeFrameBytes(PacketCodec.encode(packet))
        assertEquals(PacketType.AVATAR_UPDATE, parsed.type)

        val decoded = PayloadCodecs.decodeAvatarUpdate(parsed.payload)
        assertEquals("image/jpeg", decoded.mimeType)
        assertEquals(ts, decoded.updatedAt)
        assertArrayEquals(img, decoded.avatarBytes)
    }

    @Test
    fun fileValidation_categorizesAudioAndResolvesMimeExtensions() {
        assertEquals(FileValidation.MediaCategory.AUDIO, FileValidation.categorizeMime("audio/mp4"))
        assertEquals(FileValidation.MediaCategory.AUDIO, FileValidation.categorizeMime("audio/m4a; codecs=mp4a.40.2"))
        assertEquals(FileValidation.MediaCategory.AUDIO, FileValidation.categorizeMime("audio/aac"))
        assertEquals(FileValidation.MediaCategory.AUDIO, FileValidation.categorizeMime("audio/mpeg"))

        assertEquals("image/jpeg", FileValidation.resolveMimeType("photo.JPG", "application/octet-stream"))
        assertEquals("video/mp4", FileValidation.resolveMimeType("clip.mp4", "*/*"))
        assertEquals("audio/mp4", FileValidation.resolveMimeType("voice_note.m4a", null))
        assertEquals("application/pdf", FileValidation.resolveMimeType("report.pdf", "*/*"))
        assertEquals("application/pdf", FileValidation.resolveMimeType("doc.bin", "application/pdf; charset=utf-8"))
    }
}
