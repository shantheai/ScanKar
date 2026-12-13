package com.example.data.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts sensitive local preference values using Android Keystore AES-256-GCM.
 *
 * Ciphertexts use the prefix `enc1:` followed by Base64(12-byte IV || ciphertext + 128-bit tag).
 * Unprefixed legacy plaintext values remain readable for seamless migration and are re-encrypted
 * on the next write.
 */
@Singleton
class KeystoreCryptoHelper @Inject constructor() {

    private val lock = Any()

    @Volatile
    private var fallbackKey: SecretKey? = null

    fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return synchronized(lock) {
            try {
                val key = getOrCreateSecretKey()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                val iv = ByteArray(IV_LENGTH_BYTES)
                val encrypted: ByteArray
                if (isKeystoreBackedKey(key)) {
                    cipher.init(Cipher.ENCRYPT_MODE, key)
                    val generatedIv = cipher.iv
                    System.arraycopy(generatedIv, 0, iv, 0, minOf(generatedIv.size, IV_LENGTH_BYTES))
                    encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
                } else {
                    SecureRandom().nextBytes(iv)
                    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
                    encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
                }
                val combined = ByteArray(iv.size + encrypted.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
                PREFIX_V1 + encodeBase64(combined)
            } catch (_: Exception) {
                // Should never happen on Android 6+, fail closed with empty string rather than leaking plaintext
                ""
            }
        }
    }

    fun decrypt(storedValue: String?): String {
        if (storedValue.isNullOrEmpty()) return ""
        if (!storedValue.startsWith(PREFIX_V1)) {
            // Backward compatibility with pre-v0.0.7 plaintext DataStore values
            return storedValue
        }
        return synchronized(lock) {
            try {
                val raw = decodeBase64(storedValue.removePrefix(PREFIX_V1)) ?: return ""
                if (raw.size <= IV_LENGTH_BYTES) return ""
                val iv = raw.copyOfRange(0, IV_LENGTH_BYTES)
                val cipherBytes = raw.copyOfRange(IV_LENGTH_BYTES, raw.size)
                val key = getOrCreateSecretKey()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
                val plainBytes = cipher.doFinal(cipherBytes)
                plainBytes.toString(Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
        }
    }

    fun isEncrypted(storedValue: String?): Boolean =
        !storedValue.isNullOrEmpty() && storedValue.startsWith(PREFIX_V1)

    private fun getOrCreateSecretKey(): SecretKey {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    ANDROID_KEYSTORE
                )
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                return keyGenerator.generateKey()
            }
        } catch (_: Exception) {
            // JVM / Robolectric environments do not register the AndroidKeyStore provider.
        }
        return fallbackKey ?: synchronized(lock) {
            fallbackKey ?: run {
                val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                SecretKeySpec(bytes, "AES").also { fallbackKey = it }
            }
        }
    }

    private fun isKeystoreBackedKey(key: SecretKey): Boolean =
        key !is SecretKeySpec

    private fun encodeBase64(bytes: ByteArray): String = try {
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    } catch (_: Throwable) {
        encodeBase64Pure(bytes)
    }

    private fun decodeBase64(input: String): ByteArray? = try {
        Base64.decode(input, Base64.NO_WRAP)
    } catch (_: Throwable) {
        OrganizationUnlockManager.decodeBase64(input)
    }

    private fun encodeBase64Pure(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            out.append(alphabet[(b0 ushr 2) and 0x3F])
            out.append(alphabet[((b0 shl 4) or (b1 ushr 4)) and 0x3F])
            out.append(if (i + 1 < bytes.size) alphabet[((b1 shl 2) or (b2 ushr 6)) and 0x3F] else '=')
            out.append(if (i + 2 < bytes.size) alphabet[b2 and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "scankaro_security_prefs_aes256_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH_BYTES = 12
        private const val TAG_LENGTH_BITS = 128
        private const val PREFIX_V1 = "enc1:"
    }
}
