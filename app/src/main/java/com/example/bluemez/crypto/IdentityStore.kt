package com.example.bluemez.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import java.security.Security
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

interface MasterKeyCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

/**
 * Protects BlueMez local identity private keys using an Android Keystore AES-256-GCM master key.
 * In Robolectric JVM tests (where AndroidKeyStore is not registered), falls back to a local
 * deterministic AES-256-GCM cipher so application startup and integration tests run cleanly.
 */
class AndroidKeystoreMasterCipher(
    private val keyAlias: String = "BlueMezIdentityMasterKey"
) : MasterKeyCipher {

    private val hasAndroidKeyStore: Boolean =
        Build.FINGERPRINT != "robolectric" && Security.getProvider("AndroidKeyStore") != null

    private fun getOrCreateKey(): SecretKey {
        if (!hasAndroidKeyStore) {
            // Robolectric JVM-only fallback key
            val seed = CryptoEngine.sha256("BlueMezRobolectricMasterKey:$keyAlias".toByteArray(Charsets.UTF_8))
            return SecretKeySpec(seed, "AES")
        }

        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext)
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeInt(iv.size)
        out.write(iv)
        out.writeInt(encrypted.size)
        out.write(encrypted)
        out.flush()
        return baos.toByteArray()
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        val inp = DataInputStream(ByteArrayInputStream(ciphertext))
        val ivLen = inp.readInt()
        require(ivLen in 8..32) { "Invalid IV length: $ivLen" }
        val iv = ByteArray(ivLen).also { inp.readFully(it) }
        val encLen = inp.readInt()
        require(encLen in 1..65536) { "Invalid encrypted identity length: $encLen" }
        val enc = ByteArray(encLen).also { inp.readFully(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(enc)
    }
}

class IdentityStore(
    private val identityFile: File,
    private val masterCipher: MasterKeyCipher
) {
    constructor(context: Context) : this(
        identityFile = File(context.filesDir, "bluemez_identity.enc"),
        masterCipher = AndroidKeystoreMasterCipher()
    )

    @Synchronized
    fun getOrCreateIdentity(): IdentityKeyPairBundle {
        if (identityFile.exists()) {
            try {
                val wrapped = identityFile.readBytes()
                val raw = masterCipher.decrypt(wrapped)
                return IdentityKeyPairBundle.fromSerializedBytes(raw)
            } catch (_: Exception) {
                // If keystore key was invalidated after backup restore, regenerate clean identity
            }
        }
        val fresh = CryptoEngine.generateIdentity()
        saveIdentity(fresh)
        return fresh
    }

    @Synchronized
    fun regenerateIdentity(): IdentityKeyPairBundle {
        val fresh = CryptoEngine.generateIdentity()
        saveIdentity(fresh)
        return fresh
    }

    @Synchronized
    fun deleteIdentity() {
        if (identityFile.exists()) {
            identityFile.delete()
        }
    }

    private fun saveIdentity(bundle: IdentityKeyPairBundle) {
        identityFile.parentFile?.mkdirs()
        val wrapped = masterCipher.encrypt(bundle.toSerializedBytes())
        identityFile.writeBytes(wrapped)
    }
}
