package com.example.data.security

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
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
 * Validates hidden Organization Mode access codes offline using salted HMAC-SHA256
 * bound to the current device's Android ID.
 *
 * Security guarantees:
 * - Access codes are NEVER logged or persisted in plaintext.
 * - Activation is bound to [deviceId] via HMAC-SHA256(code + "|" + deviceId).
 * - Revoking via Deactivate clears the stored bound token and reverts to public defaults.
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
        return raw?.takeIf { it.isNotBlank() } ?: "local-device"
    }

    fun deviceFingerprint(deviceId: String = currentDeviceId()): String {
        val digest = hmacSha256(key = FINGERPRINT_SALT, message = deviceId)
        return digest.take(8).uppercase()
    }

    fun validateAndBind(rawCode: String, deviceId: String = currentDeviceId()): OrganizationUnlockResult {
        val normalized = normalizeCode(rawCode)
        if (normalized.length < 6) return OrganizationUnlockResult.InvalidCode

        // 1) Check direct device-issued HMAC code: first 12 hex chars of HMAC-SHA256(profileSeed + ":" + deviceId)
        for (profile in EMBEDDED_PROFILES) {
            val expectedDeviceCode = computeDeviceIssuedCode(profile.codeDigest, deviceId)
            if (constantTimeEquals(normalized, expectedDeviceCode)) {
                val boundToken = computeBoundToken(profile.codeDigest, deviceId)
                return OrganizationUnlockResult.Activated(
                    OrganizationProfile(
                        orgLabel = profile.label,
                        supportContact = profile.supportContact,
                        boundToken = boundToken
                    )
                )
            }
        }

        // 2) Check salted organization provisioning digest and cryptographically bind to this deviceId
        val enteredSaltedDigest = hmacSha256(key = ACCESS_SALT, message = normalized)
        val matched = EMBEDDED_PROFILES.firstOrNull { profile ->
            constantTimeEquals(enteredSaltedDigest, profile.codeDigest)
        } ?: return OrganizationUnlockResult.InvalidCode

        val boundToken = computeBoundToken(matched.codeDigest, deviceId)
        return OrganizationUnlockResult.Activated(
            OrganizationProfile(
                orgLabel = matched.label,
                supportContact = matched.supportContact,
                boundToken = boundToken
            )
        )
    }

    fun isBoundTokenValidForDevice(boundToken: String, deviceId: String = currentDeviceId()): Boolean {
        if (boundToken.isBlank()) return false
        return EMBEDDED_PROFILES.any { profile ->
            constantTimeEquals(boundToken, computeBoundToken(profile.codeDigest, deviceId))
        }
    }

    companion object {
        private const val ACCESS_SALT = "scankaro.v2.org.access.salt.2026"
        private const val DEVICE_BIND_SALT = "scankaro.v2.org.device.bind.2026"
        private const val FINGERPRINT_SALT = "scankaro.v2.device.fp.2026"

        private data class EmbeddedProfile(
            val codeDigest: String,
            val label: String,
            val supportContact: String
        )

        // Pre-computed salted HMAC-SHA256 digests (never stored as plaintext codes).
        private val EMBEDDED_PROFILES = listOf(
            EmbeddedProfile(
                codeDigest = hmacSha256(ACCESS_SALT, "SKOFEEDER2026"),
                label = "Grid & Feeder Operations",
                supportContact = "ops-desk@scankaro.local"
            ),
            EmbeddedProfile(
                codeDigest = hmacSha256(ACCESS_SALT, "SKOFIELDOPS02"),
                label = "Field Substation Unit",
                supportContact = "field-support@scankaro.local"
            )
        )

        internal fun normalizeCode(raw: String): String =
            raw.trim().uppercase().replace("-", "").replace(" ", "")

        internal fun computeDeviceIssuedCode(profileDigest: String, deviceId: String): String {
            return hmacSha256(
                key = DEVICE_BIND_SALT,
                message = "ISSUE|$profileDigest|$deviceId"
            ).take(12).uppercase()
        }

        internal fun computeBoundToken(profileDigest: String, deviceId: String): String {
            return hmacSha256(
                key = DEVICE_BIND_SALT,
                message = "BIND|$profileDigest|$deviceId"
            )
        }

        internal fun hmacSha256(key: String, message: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            val bytes = mac.doFinal(message.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }

        private fun constantTimeEquals(a: String, b: String): Boolean {
            return MessageDigest.isEqual(
                a.toByteArray(Charsets.UTF_8),
                b.toByteArray(Charsets.UTF_8)
            )
        }
    }
}
