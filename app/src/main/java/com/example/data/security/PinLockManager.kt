package com.example.data.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

data class PinCredentials(
    val hash: String,
    val salt: String
)

/**
 * Local PIN lock verifier backed by PBKDF2WithHmacSHA256 (210,000 iterations) with
 * constant-time comparison and exponential brute-force lockout calculation.
 * Never stores raw PIN digits.
 */
@Singleton
class PinLockManager @Inject constructor() {

    fun isValidPinFormat(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { it.isDigit() }

    fun createCredentials(pin: String): PinCredentials? {
        if (!isValidPinFormat(pin)) return null
        val saltBytes = ByteArray(16)
        SecureRandom().nextBytes(saltBytes)
        val salt = saltBytes.toHexString()
        val hash = hashPinPbkdf2(pin, salt, PBKDF2_ITERATIONS)
        return PinCredentials(hash = hash, salt = salt)
    }

    fun verifyPin(pin: String, storedHash: String, storedSalt: String): Boolean {
        if (!isValidPinFormat(pin) || storedHash.isBlank() || storedSalt.isBlank()) return false
        return if (storedHash.startsWith(PBKDF2_PREFIX)) {
            val parts = storedHash.split('$')
            val iterations = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(10_000, 1_000_000)
                ?: PBKDF2_ITERATIONS
            val candidate = hashPinPbkdf2(pin, storedSalt, iterations)
            constantTimeEquals(candidate, storedHash)
        } else {
            // Backward-compatible verification for legacy SHA-256 PINs prior to v0.0.6
            val candidate = hashPinLegacySha256(pin, storedSalt)
            constantTimeEquals(candidate, storedHash)
        }
    }

    fun needsHashUpgrade(storedHash: String): Boolean =
        storedHash.isNotBlank() && !storedHash.startsWith(PBKDF2_PREFIX)

    internal fun hashPinPbkdf2(pin: String, salt: String, iterations: Int = PBKDF2_ITERATIONS): String {
        val spec = PBEKeySpec(
            pin.toCharArray(),
            "$SALT_PREFIX_V2:$salt".toByteArray(Charsets.UTF_8),
            iterations,
            KEY_LENGTH_BITS
        )
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val encoded = factory.generateSecret(spec).encoded
            "$PBKDF2_PREFIX$iterations\$${encoded.toHexString()}"
        } finally {
            spec.clearPassword()
        }
    }

    internal fun hashPinLegacySha256(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$SALT_PREFIX_V1:$salt:$pin".toByteArray(Charsets.UTF_8))
        return bytes.toHexString()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8)
        )
    }

    private fun ByteArray.toHexString(): String =
        joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xFF) }

    companion object {
        const val PIN_LENGTH = 4
        const val PBKDF2_ITERATIONS = 210_000
        private const val KEY_LENGTH_BITS = 256
        private const val PBKDF2_PREFIX = "pbkdf2$"
        private const val SALT_PREFIX_V1 = "SCANKARO_PIN_V1"
        private const val SALT_PREFIX_V2 = "SCANKARO_PIN_V2"

        /**
         * Returns exponential lockout cooldown duration in milliseconds for consecutive wrong PIN entries.
         * First 4 failures allow immediate retry; 5th locks for 30s, scaling up to 10 minutes.
         */
        fun computeLockoutDurationMs(failedAttempts: Int): Long = when {
            failedAttempts < 5 -> 0L
            failedAttempts == 5 -> 30_000L
            failedAttempts == 6 -> 60_000L
            failedAttempts == 7 -> 120_000L
            failedAttempts == 8 -> 300_000L
            else -> 600_000L
        }

        fun remainingLockoutSeconds(lockoutUntilMs: Long, nowMs: Long = System.currentTimeMillis()): Long {
            val diff = lockoutUntilMs - nowMs
            return if (diff <= 0L) 0L else (diff + 999L) / 1000L
        }
    }
}
