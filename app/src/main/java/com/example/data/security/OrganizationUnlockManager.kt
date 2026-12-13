package com.example.data.security

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class OrganizationProfile(
    val orgLabel: String,
    val supportContact: String,
    val boundToken: String
)

sealed interface OrganizationUnlockResult {
    data class Activated(val profile: OrganizationProfile) : OrganizationUnlockResult
    data object InvalidCode : OrganizationUnlockResult
}

/**
 * Verifies offline Organization Mode activation tokens using asymmetric ECDSA P-256
 * (SHA256withECDSA) public-key signature verification bound to the current device's
 * unique fingerprint.
 *
 * Security guarantees:
 * - Zero plaintext unlock codes or signing secrets are embedded in the APK.
 * - Only the public verification key is shipped; device-bound tokens must be signed
 *   externally with the corresponding private key.
 * - Falls back to a persisted per-install random UUID when ANDROID_ID is unavailable.
 */
@Singleton
class OrganizationUnlockManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    @SuppressLint("HardwareIds")
    fun currentDeviceId(): String {
        val raw = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (_: Exception) {
            null
        }
        if (!raw.isNullOrBlank()) return raw

        val prefs = context.getSharedPreferences(INSTALL_ID_PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_INSTALL_UUID, null)
        if (!existing.isNullOrBlank()) return existing

        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL_UUID, generated).apply()
        return generated
    }

    fun deviceFingerprint(deviceId: String = currentDeviceId()): String =
        deviceFingerprintFor(deviceId)

    /**
     * Validates a signed offline organization token of the format:
     *   `SKO3.<base64url(payload)>.<base64url(ecdsaDerSignature)>`
     * where payload is `deviceFingerprint|orgLabel|supportContact`.
     */
    fun validateAndBind(
        rawCode: String,
        deviceId: String = currentDeviceId(),
        publicKeyOverride: PublicKey? = null
    ): OrganizationUnlockResult = verifySignedToken(rawCode, deviceId, publicKeyOverride)

    fun isBoundTokenValidForDevice(
        boundToken: String,
        deviceId: String = currentDeviceId(),
        publicKeyOverride: PublicKey? = null
    ): Boolean {
        if (boundToken.isBlank()) return false
        return validateAndBind(boundToken, deviceId, publicKeyOverride) is OrganizationUnlockResult.Activated
    }

    companion object {
        const val TOKEN_PREFIX = "SKO3"
        private const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
        private const val INSTALL_ID_PREFS = "scankaro_device_identity"
        private const val KEY_INSTALL_UUID = "install_uuid"

        // Genuine offline-generated 91-byte X.509 SPKI DER ECDSA P-256 public verification key.
        // No private signing key or plaintext unlock code is shipped in the APK.
        private const val PUBLIC_KEY_SPKI_BASE64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEKfI0pJxpxp/MTCMLmKDRqShKOBdD" +
                "19UOqraFBNIdMRde7gUZRmdOvSEnatmVkFmGDkt7HgmEK522dz1RV7MqFA=="

        fun deviceFingerprintFor(deviceId: String): String {
            val digest = sha256Hex("SCANKARO_DEVICE_FP_V3:$deviceId")
            return digest.take(8).uppercase()
        }

        fun verifySignedToken(
            rawCode: String,
            deviceId: String,
            publicKeyOverride: PublicKey? = null
        ): OrganizationUnlockResult {
            val trimmed = rawCode.trim()
            val parts = trimmed.split('.')
            if (parts.size != 3 || parts[0] != TOKEN_PREFIX) {
                return OrganizationUnlockResult.InvalidCode
            }

            val payloadBytes = decodeBase64Url(parts[1]) ?: return OrganizationUnlockResult.InvalidCode
            val sigBytes = decodeBase64Url(parts[2]) ?: return OrganizationUnlockResult.InvalidCode
            val verifyKey = publicKeyOverride ?: loadDefaultPublicKey() ?: return OrganizationUnlockResult.InvalidCode

            val verified = try {
                val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
                verifier.initVerify(verifyKey)
                verifier.update(payloadBytes)
                verifier.verify(sigBytes)
            } catch (_: Exception) {
                false
            }
            if (!verified) return OrganizationUnlockResult.InvalidCode

            val payloadText = payloadBytes.toString(Charsets.UTF_8)
            val fields = payloadText.split('|')
            if (fields.size < 3) return OrganizationUnlockResult.InvalidCode

            val targetFingerprint = fields[0].trim().uppercase()
            val orgLabel = fields[1].trim()
            val supportContact = fields[2].trim()
            if (orgLabel.isEmpty() || supportContact.isEmpty()) return OrganizationUnlockResult.InvalidCode

            val localFingerprint = deviceFingerprintFor(deviceId)
            if (!constantTimeEquals(targetFingerprint, localFingerprint)) {
                return OrganizationUnlockResult.InvalidCode
            }

            return OrganizationUnlockResult.Activated(
                OrganizationProfile(
                    orgLabel = orgLabel,
                    supportContact = supportContact,
                    boundToken = trimmed
                )
            )
        }

        internal fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }

        internal fun loadDefaultPublicKey(): PublicKey? {
            return try {
                val decoded = decodeBase64(PUBLIC_KEY_SPKI_BASE64) ?: return null
                if (decoded.size != 91) return null
                KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoded))
            } catch (_: Exception) {
                null
            }
        }

        internal fun decodeBase64Url(input: String): ByteArray? =
            decodeBase64(input.replace('-', '+').replace('_', '/'))

        internal fun decodeBase64(input: String): ByteArray? {
            val clean = input.filterNot { it.isWhitespace() }.trimEnd('=')
            if (clean.isEmpty() || clean.length % 4 == 1) return null
            val out = ByteArray((clean.length * 3) / 4)
            var outIdx = 0
            var buffer = 0
            var bits = 0
            for (ch in clean) {
                val value = when (ch) {
                    in 'A'..'Z' -> ch.code - 'A'.code
                    in 'a'..'z' -> ch.code - 'a'.code + 26
                    in '0'..'9' -> ch.code - '0'.code + 52
                    '+' -> 62
                    '/' -> 63
                    else -> return null
                }
                buffer = (buffer shl 6) or value
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out[outIdx++] = ((buffer shr bits) and 0xFF).toByte()
                }
            }
            return if (outIdx == out.size) out else out.copyOf(outIdx)
        }

        private fun constantTimeEquals(a: String, b: String): Boolean {
            return MessageDigest.isEqual(
                a.toByteArray(Charsets.UTF_8),
                b.toByteArray(Charsets.UTF_8)
            )
        }
    }
}
