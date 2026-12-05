package com.example.bluemez

import com.example.bluemez.crypto.CryptoEngine
import com.example.bluemez.transfer.FileValidation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException

class CryptoAndValidationTest {

    @Test
    fun `E2EE envelope encrypts and decrypts Malayalam and emoji text`() {
        val alice = CryptoEngine.generateIdentity()
        val bob = CryptoEngine.generateIdentity()

        val message = "സ്വകാര്യ ബ്ലൂടൂത്ത് മെഷ് സന്ദേശം 🔐📡"
        val envelope = CryptoEngine.encryptEnvelope(
            senderIdentity = alice,
            recipientId = bob.peerId,
            recipientAgreementPubKey = bob.agreementPublicKey,
            messageId = "m-1",
            plaintext = message.toByteArray(Charsets.UTF_8)
        )

        val wireBytes = envelope.encode()
        val decodedEnv = com.example.bluemez.crypto.EncryptedEnvelope.decode(wireBytes)
        val decrypted = CryptoEngine.decryptEnvelope(bob, alice.signingPublicKey, decodedEnv)
        assertEquals(message, String(decrypted, Charsets.UTF_8))
    }

    @Test(expected = GeneralSecurityException::class)
    fun `tampered ciphertext fails authenticated decryption`() {
        val alice = CryptoEngine.generateIdentity()
        val bob = CryptoEngine.generateIdentity()
        val envelope = CryptoEngine.encryptEnvelope(
            senderIdentity = alice,
            recipientId = bob.peerId,
            recipientAgreementPubKey = bob.agreementPublicKey,
            messageId = "m-2",
            plaintext = "secret payload".toByteArray(Charsets.UTF_8)
        )
        val tamperedCipher = envelope.ciphertext.copyOf()
        tamperedCipher[0] = (tamperedCipher[0].toInt() xor 0x55).toByte()
        val tampered = envelope.copy(ciphertext = tamperedCipher)
        CryptoEngine.decryptEnvelope(bob, alice.signingPublicKey, tampered)
    }

    @Test(expected = GeneralSecurityException::class)
    fun `relay node cannot decrypt envelope intended for another peer`() {
        val alice = CryptoEngine.generateIdentity()
        val relay = CryptoEngine.generateIdentity()
        val charlie = CryptoEngine.generateIdentity()

        val envelope = CryptoEngine.encryptEnvelope(
            senderIdentity = alice,
            recipientId = charlie.peerId,
            recipientAgreementPubKey = charlie.agreementPublicKey,
            messageId = "m-3",
            plaintext = "confidential".toByteArray(Charsets.UTF_8)
        )
        // Relay tries to decrypt with its own private key and spoofed recipient check or fails
        CryptoEngine.decryptEnvelope(
            relay,
            alice.signingPublicKey,
            envelope.copy(recipientId = relay.peerId)
        )
    }

    @Test
    fun `SAS verification code matches symmetrically for both peers`() {
        val a = CryptoEngine.generateIdentity()
        val b = CryptoEngine.generateIdentity()
        val sasA = CryptoEngine.deriveSasCode(a.signingPublicKey, a.agreementPublicKey, b.signingPublicKey, b.agreementPublicKey)
        val sasB = CryptoEngine.deriveSasCode(b.signingPublicKey, b.agreementPublicKey, a.signingPublicKey, a.agreementPublicKey)
        assertEquals(6, sasA.length)
        assertEquals(sasA, sasB)
    }

    @Test
    fun `streaming transfer session key encrypts and decrypts file chunks`() {
        val alice = CryptoEngine.generateIdentity()
        val charlie = CryptoEngine.generateIdentity()
        val transferId = "tr-video-1"

        val (senderKey, ephPub, sig) = CryptoEngine.deriveTransferSessionKeySender(
            senderIdentity = alice,
            recipientId = charlie.peerId,
            recipientAgreementPubKey = charlie.agreementPublicKey,
            transferId = transferId
        )
        val recipientKey = CryptoEngine.deriveTransferSessionKeyRecipient(
            recipientIdentity = charlie,
            senderId = alice.peerId,
            senderSigningPubKey = alice.signingPublicKey,
            transferId = transferId,
            ephemeralPublicKey = ephPub,
            keySignature = sig
        )
        assertArrayEquals(senderKey, recipientKey)

        val chunkData = "chunk-binary-video-frame-bytes".toByteArray()
        val (iv, encrypted) = CryptoEngine.encryptChunk(senderKey, transferId, 0, chunkData)
        val decrypted = CryptoEngine.decryptChunk(recipientKey, transferId, 0, iv, encrypted)
        assertArrayEquals(chunkData, decrypted)
    }

    @Test
    fun `filename sanitization and MIME size limits behave safely`() {
        assertEquals("report_2026.pdf", FileValidation.sanitizeFilename("../../etc/report_2026.pdf"))
        assertEquals("bluemez_file.bin", FileValidation.sanitizeFilename("..."))
        assertTrue(FileValidation.isSupportedMime("image/webp"))
        assertTrue(FileValidation.isSupportedMime("video/mp4"))
        assertFalse(FileValidation.isSupportedMime("application/x-msdownload"))

        assertTrue(
            FileValidation.isSizeWithinLimit(
                sizeBytes = 10L * 1024L * 1024L,
                category = FileValidation.MediaCategory.IMAGE,
                maxImageMb = 25,
                maxVideoMb = 100,
                maxDocumentMb = 50
            )
        )
        assertFalse(
            FileValidation.isSizeWithinLimit(
                sizeBytes = 30L * 1024L * 1024L,
                category = FileValidation.MediaCategory.IMAGE,
                maxImageMb = 25,
                maxVideoMb = 100,
                maxDocumentMb = 50
            )
        )
    }
}
