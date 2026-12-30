package com.nearmount

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Authenticated encryption for NearMount's private state files.
 *
 * Files are encrypted with an app-specific AES-256-GCM key held by
 * Android Keystore. Legacy plaintext files are still readable and are
 * rewritten in the encrypted format on first access.
 */
object SecureStore {
    private const val KEY_ALIAS = "nearmount_secure_store_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH = 12
    private const val TAG_BITS = 128
    private const val MAGIC_LENGTH = 4
    private val MAGIC = byteArrayOf(
        'N'.code.toByte(),
        'M'.code.toByte(),
        'K'.code.toByte(),
        '1'.code.toByte(),
    )

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore",
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun isEncrypted(data: ByteArray): Boolean {
        if (data.size < MAGIC_LENGTH) return false
        for (index in MAGIC.indices) {
            if (data[index] != MAGIC[index]) return false
        }
        return true
    }

    private fun encryptBytes(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        check(iv.size == IV_LENGTH) { "Unexpected GCM IV length" }
        val ciphertext = cipher.doFinal(plain)
        val output = ByteArray(MAGIC_LENGTH + IV_LENGTH + ciphertext.size)
        MAGIC.copyInto(output, 0)
        iv.copyInto(output, MAGIC_LENGTH)
        ciphertext.copyInto(output, MAGIC_LENGTH + IV_LENGTH)
        return output
    }

    private fun decryptBytes(data: ByteArray): ByteArray {
        if (!isEncrypted(data)) return data
        if (data.size < MAGIC_LENGTH + IV_LENGTH + TAG_BITS / 8) {
            throw IOException("Encrypted state file is truncated")
        }
        val iv = data.copyOfRange(MAGIC_LENGTH, MAGIC_LENGTH + IV_LENGTH)
        val ciphertext = data.copyOfRange(MAGIC_LENGTH + IV_LENGTH, data.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun writeBytes(path: String, plain: ByteArray) {
        val file = File(path)
        file.parentFile?.mkdirs()
        val encrypted = encryptBytes(plain)
        val tmp = File("${file.absolutePath}.${System.nanoTime()}.tmp")
        tmp.writeBytes(encrypted)
        if (!tmp.renameTo(file)) {
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.delete()
                throw IOException("Could not replace secure state file: $path")
            }
        }
    }

    /** Returns null when the file does not exist. Legacy plaintext is migrated. */
    @JvmStatic
    @Synchronized
    fun readText(path: String): String? {
        val file = File(path)
        if (!file.isFile) return null
        val raw = file.readBytes()
        val plain = decryptBytes(raw)
        val text = String(plain, Charsets.UTF_8)
        if (!isEncrypted(raw)) {
            runCatching { writeBytes(path, plain) }
        }
        return text
    }

    @JvmStatic
    @Synchronized
    fun writeText(path: String, text: String) {
        writeBytes(path, text.toByteArray(Charsets.UTF_8))
    }
}
