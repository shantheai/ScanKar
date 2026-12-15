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
 * Sealed decryption outcome so callers can fail closed on Keystore/GCM errors
 * instead of silently treating corrupted or unreadable ciphertexts as empty values.
 */
sealed interface CryptoResult {
    data class Success(val plaintext: String) : CryptoResult
    data class LegacyPlaintext(val plaintext: String) : CryptoResult
    data object Empty : CryptoResult
    data object DecryptionFailed : CryptoResult

    fun valueOrEmpty(): String = when (this) {
        is Success -> plaintext
        is LegacyPlaintext -> plaintext
        Empty, DecryptionFailed -> ""
    }
}

/**
 * Encrypts sensitive local preference values using Android Keystore AES-256-GCM
 * with per-key Associated Authenticated Data (AAD) binding.
 *
 * - `enc2:` ciphertexts bind [aad] (the DataStore key name) into the GCM authentication tag,
 *   preventing cross-key ciphertext swapping.
 * - `enc1:` legacy v0.0.7 ciphertexts (without AAD) remain readable for seamless migration.
 * - On real Android devices, Keystore failures fail closed rather than falling back to an
 *   ephemeral in-memory RAM key that would be lost on restart.
 */
@Singleton
class KeystoreCryptoHelper @Inject constructor() {

    private val lock = Any()

    @Volatile
    private var testOnlyKey: SecretKey? = null

    fun encrypt(plaintext: String, aad: String = ""): String? {
        if (plaintext.isEmpty()) return ""
        return synchronized(lock) {
            try {
                val key = getOrCreateSecretKey() ?: return null
                val cipher = Cipher.getInstance(TRANSFORMATION)
                val iv = ByteArray(IV_LENGTH_BYTES)
                val encrypted: ByteArray
                if (isKeystoreBackedKey(key)) {
                    cipher.init(Cipher.ENCRYPT_MODE, key)
                    val generatedIv = cipher.iv
                    System.arraycopy(generatedIv, 0, iv, 0, minOf(generatedIv.size, IV_LENGTH_BYTES))
                    if (aad.isNotEmpty()) {
                        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
                    }
                    encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
                } else {
                    SecureRandom().nextBytes(iv)
                    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
                    if (aad.isNotEmpty()) {
                        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
                    }
                    encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
                }
                val combined = ByteArray(iv.size + encrypted.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
                val prefix = if (aad.isNotEmpty()) PREFIX_V2 else PREFIX_V1
                prefix + encodeBase64(combined)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun decryptResult(storedValue: String?, aad: String = ""): CryptoResult {
        if (storedValue.isNullOrEmpty()) return CryptoResult.Empty
        val isV2 = storedValue.startsWith(PREFIX_V2)
        val isV1 = !isV2 && storedValue.startsWith(PREFIX_V1)
        if (!isV2 && !isV1) {
            return CryptoResult.LegacyPlaintext(storedValue)
        }
        return synchronized(lock) {
            try {
                val encoded = if (isV2) storedValue.removePrefix(PREFIX_V2) else storedValue.removePrefix(PREFIX_V1)
                val raw = decodeBase64(encoded) ?: return CryptoResult.DecryptionFailed
                if (raw.size <= IV_LENGTH_BYTES + 16) return CryptoResult.DecryptionFailed
                val iv = raw.copyOfRange(0, IV_LENGTH_BYTES)
                val cipherBytes = raw.copyOfRange(IV_LENGTH_BYTES, raw.size)
                val key = getOrCreateSecretKey() ?: return CryptoResult.DecryptionFailed
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
                if (isV2 && aad.isNotEmpty()) {
                    cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
                }
                val plainBytes = cipher.doFinal(cipherBytes)
                CryptoResult.Success(plainBytes.toString(Charsets.UTF_8))
            } catch (_: Exception) {
                CryptoResult.DecryptionFailed
            }
        }
    }

    fun decrypt(storedValue: String?, aad: String = ""): String =
        decryptResult(storedValue, aad).valueOrEmpty()

    fun isEncrypted(storedValue: String?): Boolean =
        !storedValue.isNullOrEmpty() && (storedValue.startsWith(PREFIX_V2) || storedValue.startsWith(PREFIX_V1))

    /**
     * Deletes the Android Keystore entry (and any local JVM test key) so a fresh AES-256-GCM key
     * can be generated after an OS/hardware Keystore invalidation (SEC-01).
     */
    fun resetMasterKey(): Boolean = synchronized(lock) {
        testOnlyKey = null
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS)
            }
            true
        } catch (_: Exception) {
            isLocalJvmTestEnvironment()
        }
    }

    private fun getOrCreateSecretKey(): SecretKey? {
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
            // Only permit an in-memory key inside local JVM / Robolectric test harnesses
            // where AndroidKeyStore does not exist; production Android devices fail closed.
            if (!isLocalJvmTestEnvironment()) {
                return null
            }
        }
        if (!isLocalJvmTestEnvironment()) return null
        return testOnlyKey ?: synchronized(lock) {
            testOnlyKey ?: run {
                val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                SecretKeySpec(bytes, "AES").also { testOnlyKey = it }
            }
        }
    }

    private fun isLocalJvmTestEnvironment(): Boolean {
        val fingerprint = try {
            Build.FINGERPRINT
        } catch (_: Throwable) {
            null
        }
        return fingerprint.isNullOrEmpty() || fingerprint.equals("robolectric", ignoreCase = true)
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
        private const val PREFIX_V2 = "enc2:"
    }
}
