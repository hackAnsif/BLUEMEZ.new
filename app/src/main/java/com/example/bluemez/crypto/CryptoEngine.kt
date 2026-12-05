package com.example.bluemez.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class IdentityKeyPairBundle(
    val peerId: String,
    val fingerprint: String,
    val signingPublicKey: ByteArray,
    val signingPrivateKey: ByteArray,
    val agreementPublicKey: ByteArray,
    val agreementPrivateKey: ByteArray
) {
    fun toSerializedBytes(): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeUTF(peerId)
        out.writeUTF(fingerprint)
        writeBytes(out, signingPublicKey)
        writeBytes(out, signingPrivateKey)
        writeBytes(out, agreementPublicKey)
        writeBytes(out, agreementPrivateKey)
        out.flush()
        return baos.toByteArray()
    }

    companion object {
        fun fromSerializedBytes(bytes: ByteArray): IdentityKeyPairBundle {
            val inp = DataInputStream(ByteArrayInputStream(bytes))
            return IdentityKeyPairBundle(
                peerId = inp.readUTF(),
                fingerprint = inp.readUTF(),
                signingPublicKey = readBytes(inp),
                signingPrivateKey = readBytes(inp),
                agreementPublicKey = readBytes(inp),
                agreementPrivateKey = readBytes(inp)
            )
        }

        private fun writeBytes(out: DataOutputStream, data: ByteArray) {
            out.writeInt(data.size)
            out.write(data)
        }

        private fun readBytes(inp: DataInputStream): ByteArray {
            val len = inp.readInt()
            require(len in 1..16384) { "Invalid key byte length: $len" }
            val b = ByteArray(len)
            inp.readFully(b)
            return b
        }
    }
}

data class EncryptedEnvelope(
    val messageId: String,
    val senderId: String,
    val recipientId: String,
    val createdAt: Long,
    val ephemeralPublicKey: ByteArray,
    val iv: ByteArray,
    val ciphertext: ByteArray,
    val signature: ByteArray
) {
    fun encode(): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeUTF(messageId)
        out.writeUTF(senderId)
        out.writeUTF(recipientId)
        out.writeLong(createdAt)
        writeBytes(out, ephemeralPublicKey)
        writeBytes(out, iv)
        writeBytes(out, ciphertext)
        writeBytes(out, signature)
        out.flush()
        return baos.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): EncryptedEnvelope {
            val inp = DataInputStream(ByteArrayInputStream(bytes))
            return EncryptedEnvelope(
                messageId = inp.readUTF(),
                senderId = inp.readUTF(),
                recipientId = inp.readUTF(),
                createdAt = inp.readLong(),
                ephemeralPublicKey = readBytes(inp),
                iv = readBytes(inp),
                ciphertext = readBytes(inp),
                signature = readBytes(inp)
            )
        }

        private fun writeBytes(out: DataOutputStream, data: ByteArray) {
            out.writeInt(data.size)
            out.write(data)
        }

        private fun readBytes(inp: DataInputStream): ByteArray {
            val len = inp.readInt()
            require(len in 1..524288) { "Invalid envelope array length: $len" }
            val b = ByteArray(len)
            inp.readFully(b)
            return b
        }
    }
}

/**
 * Authenticated Application-Level End-to-End Cryptography Engine.
 *
 * Design:
 * - Identity: Dual EC P-256 (secp256r1) keypairs (ECDSA signing + static ECDH agreement)
 * - Key Exchange: Ephemeral-Static ECDH (P-256)
 * - Key Derivation: RFC 5869 HKDF-SHA256
 * - Authenticated Encryption: AES-256-GCM (12-byte random IV, 128-bit authentication tag)
 * - Sender Authentication: SHA256withECDSA signature over envelope metadata and ciphertext
 */
object CryptoEngine {
    private const val EC_CURVE = "secp256r1"
    private const val AES_GCM_TAG_BITS = 128
    private const val AES_IV_BYTES = 12
    private val random = SecureRandom()

    fun generateIdentity(): IdentityKeyPairBundle {
        val signingPair = generateEcKeyPair()
        val agreementPair = generateEcKeyPair()
        val sigPub = signingPair.public.encoded
        val agrPub = agreementPair.public.encoded
        return IdentityKeyPairBundle(
            peerId = derivePeerId(sigPub, agrPub),
            fingerprint = deriveFingerprint(sigPub, agrPub),
            signingPublicKey = sigPub,
            signingPrivateKey = signingPair.private.encoded,
            agreementPublicKey = agrPub,
            agreementPrivateKey = agreementPair.private.encoded
        )
    }

    fun generateEcKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(EC_CURVE), random)
        return kpg.generateKeyPair()
    }

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also { random.nextBytes(it) }

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun sha256Hex(data: ByteArray): String = sha256(data).joinToString("") { "%02x".format(it) }

    fun derivePeerId(signingPublicKey: ByteArray, agreementPublicKey: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(signingPublicKey)
            update(agreementPublicKey)
        }.digest()
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun deriveFingerprint(signingPublicKey: ByteArray, agreementPublicKey: ByteArray): String {
        val hex = MessageDigest.getInstance("SHA-256").apply {
            update(signingPublicKey)
            update(agreementPublicKey)
        }.digest().joinToString("") { "%02X".format(it) }
        return hex.chunked(4).joinToString(" ")
    }

    /**
     * Symmetric 6-digit Short Authentication String (SAS) computed deterministically
     * from both parties' cryptographic public keys.
     */
    fun deriveSasCode(
        localSigningPub: ByteArray,
        localAgreementPub: ByteArray,
        remoteSigningPub: ByteArray,
        remoteAgreementPub: ByteArray
    ): String {
        val localId = derivePeerId(localSigningPub, localAgreementPub)
        val remoteId = derivePeerId(remoteSigningPub, remoteAgreementPub)
        val first = if (localId <= remoteId) localSigningPub + localAgreementPub else remoteSigningPub + remoteAgreementPub
        val second = if (localId <= remoteId) remoteSigningPub + remoteAgreementPub else localSigningPub + localAgreementPub
        val hash = MessageDigest.getInstance("SHA-256").apply {
            update("BlueMez-SAS-v1".toByteArray(Charsets.UTF_8))
            update(first)
            update(second)
        }.digest()
        val num = ((hash[0].toInt() and 0x7F) shl 24) or
            ((hash[1].toInt() and 0xFF) shl 16) or
            ((hash[2].toInt() and 0xFF) shl 8) or
            (hash[3].toInt() and 0xFF)
        return "%06d".format(num % 1_000_000)
    }

    fun signData(signingPrivateKeyBytes: ByteArray, data: ByteArray): ByteArray {
        val kf = KeyFactory.getInstance("EC")
        val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(signingPrivateKeyBytes))
        return Signature.getInstance("SHA256withECDSA").apply {
            initSign(privKey, random)
            update(data)
        }.sign()
    }

    fun verifySignature(signingPublicKeyBytes: ByteArray, data: ByteArray, signature: ByteArray): Boolean {
        return try {
            val kf = KeyFactory.getInstance("EC")
            val pubKey = kf.generatePublic(X509EncodedKeySpec(signingPublicKeyBytes))
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(pubKey)
                update(data)
            }.verify(signature)
        } catch (_: Exception) {
            false
        }
    }

    fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        outputLength: Int = 32
    ): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val extractMac = Mac.getInstance("HmacSHA256")
        extractMac.init(SecretKeySpec(actualSalt, "HmacSHA256"))
        val prk = extractMac.doFinal(ikm)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))

        val result = ByteArrayOutputStream(outputLength)
        var t = ByteArray(0)
        var counter = 1
        while (result.size() < outputLength) {
            expandMac.reset()
            expandMac.update(t)
            expandMac.update(info)
            expandMac.update(counter.toByte())
            t = expandMac.doFinal()
            val needed = minOf(t.size, outputLength - result.size())
            result.write(t, 0, needed)
            counter++
        }
        return result.toByteArray()
    }

    fun encryptEnvelope(
        senderIdentity: IdentityKeyPairBundle,
        recipientId: String,
        recipientAgreementPubKey: ByteArray,
        messageId: String,
        plaintext: ByteArray,
        createdAt: Long = System.currentTimeMillis()
    ): EncryptedEnvelope {
        val ephemeralPair = generateEcKeyPair()
        val kf = KeyFactory.getInstance("EC")
        val recipientPub = kf.generatePublic(X509EncodedKeySpec(recipientAgreementPubKey))

        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(ephemeralPair.private)
            doPhase(recipientPub, true)
            generateSecret()
        }

        val info = "BlueMez-E2EE-v1|$messageId|${senderIdentity.peerId}|$recipientId".toByteArray(Charsets.UTF_8)
        val salt = messageId.toByteArray(Charsets.UTF_8)
        val aesKey = hkdfSha256(sharedSecret, salt, info, 32)
        val iv = randomBytes(AES_IV_BYTES)
        val aad = buildEnvelopeAad(messageId, senderIdentity.peerId, recipientId, createdAt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)

        val ephPubBytes = ephemeralPair.public.encoded
        val signedPayload = aad + ephPubBytes + iv + ciphertext
        val signature = signData(senderIdentity.signingPrivateKey, signedPayload)

        return EncryptedEnvelope(
            messageId = messageId,
            senderId = senderIdentity.peerId,
            recipientId = recipientId,
            createdAt = createdAt,
            ephemeralPublicKey = ephPubBytes,
            iv = iv,
            ciphertext = ciphertext,
            signature = signature
        )
    }

    fun decryptEnvelope(
        recipientIdentity: IdentityKeyPairBundle,
        senderSigningPubKey: ByteArray,
        envelope: EncryptedEnvelope
    ): ByteArray {
        require(envelope.recipientId == recipientIdentity.peerId) {
            "Envelope recipient ${envelope.recipientId} does not match local identity ${recipientIdentity.peerId}"
        }
        val aad = buildEnvelopeAad(envelope.messageId, envelope.senderId, envelope.recipientId, envelope.createdAt)
        val signedPayload = aad + envelope.ephemeralPublicKey + envelope.iv + envelope.ciphertext
        if (!verifySignature(senderSigningPubKey, signedPayload, envelope.signature)) {
            throw GeneralSecurityException("Sender ECDSA signature verification failed for ${envelope.senderId}")
        }

        val kf = KeyFactory.getInstance("EC")
        val recipientPriv = kf.generatePrivate(PKCS8EncodedKeySpec(recipientIdentity.agreementPrivateKey))
        val ephPub = kf.generatePublic(X509EncodedKeySpec(envelope.ephemeralPublicKey))

        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(recipientPriv)
            doPhase(ephPub, true)
            generateSecret()
        }

        val info = "BlueMez-E2EE-v1|${envelope.messageId}|${envelope.senderId}|${envelope.recipientId}".toByteArray(Charsets.UTF_8)
        val salt = envelope.messageId.toByteArray(Charsets.UTF_8)
        val aesKey = hkdfSha256(sharedSecret, salt, info, 32)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, envelope.iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(envelope.ciphertext)
    }

    /**
     * Derives a symmetric 256-bit AES session key for streaming file chunk encryption.
     */
    fun deriveTransferSessionKeySender(
        senderIdentity: IdentityKeyPairBundle,
        recipientId: String,
        recipientAgreementPubKey: ByteArray,
        transferId: String
    ): Triple<ByteArray, ByteArray, ByteArray> {
        val ephPair = generateEcKeyPair()
        val kf = KeyFactory.getInstance("EC")
        val recipientPub = kf.generatePublic(X509EncodedKeySpec(recipientAgreementPubKey))
        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(ephPair.private)
            doPhase(recipientPub, true)
            generateSecret()
        }
        val info = "BlueMez-File-v1|$transferId|${senderIdentity.peerId}|$recipientId".toByteArray(Charsets.UTF_8)
        val sessionKey = hkdfSha256(sharedSecret, transferId.toByteArray(Charsets.UTF_8), info, 32)
        val ephPubBytes = ephPair.public.encoded
        val sig = signData(senderIdentity.signingPrivateKey, info + ephPubBytes)
        return Triple(sessionKey, ephPubBytes, sig)
    }

    fun deriveTransferSessionKeyRecipient(
        recipientIdentity: IdentityKeyPairBundle,
        senderId: String,
        senderSigningPubKey: ByteArray,
        transferId: String,
        ephemeralPublicKey: ByteArray,
        keySignature: ByteArray
    ): ByteArray {
        val info = "BlueMez-File-v1|$transferId|$senderId|${recipientIdentity.peerId}".toByteArray(Charsets.UTF_8)
        if (!verifySignature(senderSigningPubKey, info + ephemeralPublicKey, keySignature)) {
            throw GeneralSecurityException("Transfer session key signature verification failed")
        }
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(recipientIdentity.agreementPrivateKey))
        val ephPub = kf.generatePublic(X509EncodedKeySpec(ephemeralPublicKey))
        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(priv)
            doPhase(ephPub, true)
            generateSecret()
        }
        return hkdfSha256(sharedSecret, transferId.toByteArray(Charsets.UTF_8), info, 32)
    }

    fun encryptChunk(
        sessionKey: ByteArray,
        transferId: String,
        chunkIndex: Int,
        plainChunk: ByteArray
    ): Pair<ByteArray, ByteArray> {
        val iv = randomBytes(AES_IV_BYTES)
        val aad = "$transferId|$chunkIndex".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return iv to cipher.doFinal(plainChunk)
    }

    fun decryptChunk(
        sessionKey: ByteArray,
        transferId: String,
        chunkIndex: Int,
        iv: ByteArray,
        encryptedChunk: ByteArray
    ): ByteArray {
        val aad = "$transferId|$chunkIndex".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(AES_GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(encryptedChunk)
    }

    private fun buildEnvelopeAad(
        messageId: String,
        senderId: String,
        recipientId: String,
        createdAt: Long
    ): ByteArray = "$messageId|$senderId|$recipientId|$createdAt".toByteArray(Charsets.UTF_8)
}
