package com.example.data.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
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
 * Local PIN lock verifier backed by PBKDF2WithHmacSHA256 (API 26+) with an automatic
 * PBKDF2WithHmacSHA1 fallback on API 23-25 so minSdk 23 never throws NoSuchAlgorithmException.
 * Runs 210,000 iterations with constant-time comparison and never stores raw PIN digits.
 */
@Singleton
class PinLockManager @Inject constructor() {

    fun isValidPinFormat(pin: String): Boolean =
        pin.length in ALLOWED_PIN_LENGTHS && pin.all { it.isDigit() }

    suspend fun createCredentialsAsync(pin: String): PinCredentials? =
        withContext(Dispatchers.Default) { createCredentials(pin) }

    suspend fun verifyPinAsync(pin: String, storedHash: String, storedSalt: String): Boolean =
        withContext(Dispatchers.Default) { verifyPin(pin, storedHash, storedSalt) }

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
        return when {
            storedHash.startsWith(PBKDF2_SHA256_PREFIX) -> {
                val parts = storedHash.split('$')
                val iterations = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(10_000, 1_000_000)
                    ?: PBKDF2_ITERATIONS
                val candidate = hashPinPbkdf2WithAlgorithm(
                    pin = pin,
                    salt = storedSalt,
                    iterations = iterations,
                    algorithm = ALGO_PBKDF2_SHA256,
                    prefix = PBKDF2_SHA256_PREFIX
                ) ?: return false
                constantTimeEquals(candidate, storedHash)
            }
            storedHash.startsWith(PBKDF2_SHA1_PREFIX) -> {
                val parts = storedHash.split('$')
                val iterations = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(10_000, 1_000_000)
                    ?: PBKDF2_ITERATIONS
                val candidate = hashPinPbkdf2WithAlgorithm(
                    pin = pin,
                    salt = storedSalt,
                    iterations = iterations,
                    algorithm = ALGO_PBKDF2_SHA1,
                    prefix = PBKDF2_SHA1_PREFIX
                ) ?: return false
                constantTimeEquals(candidate, storedHash)
            }
            else -> {
                // Backward-compatible verification for legacy SHA-256 PINs prior to v0.0.6
                val candidate = hashPinLegacySha256(pin, storedSalt)
                constantTimeEquals(candidate, storedHash)
            }
        }
    }

    fun needsHashUpgrade(storedHash: String): Boolean {
        if (storedHash.isBlank()) return false
        if (storedHash.startsWith(PBKDF2_SHA256_PREFIX)) return false
        if (storedHash.startsWith(PBKDF2_SHA1_PREFIX)) {
            return isAlgorithmSupported(ALGO_PBKDF2_SHA256)
        }
        return true
    }

    internal fun hashPinPbkdf2(pin: String, salt: String, iterations: Int = PBKDF2_ITERATIONS): String {
        return hashPinPbkdf2WithAlgorithm(
            pin = pin,
            salt = salt,
            iterations = iterations,
            algorithm = ALGO_PBKDF2_SHA256,
            prefix = PBKDF2_SHA256_PREFIX
        ) ?: hashPinPbkdf2WithAlgorithm(
            pin = pin,
            salt = salt,
            iterations = iterations,
            algorithm = ALGO_PBKDF2_SHA1,
            prefix = PBKDF2_SHA1_PREFIX
        ) ?: hashPinLegacySha256(pin, salt)
    }

    internal fun hashPinPbkdf2WithAlgorithm(
        pin: String,
        salt: String,
        iterations: Int,
        algorithm: String,
        prefix: String
    ): String? {
        val factory = try {
            SecretKeyFactory.getInstance(algorithm)
        } catch (_: NoSuchAlgorithmException) {
            return null
        }
        val spec = PBEKeySpec(
            pin.toCharArray(),
            "$SALT_PREFIX_V2:$salt".toByteArray(Charsets.UTF_8),
            iterations,
            KEY_LENGTH_BITS
        )
        return try {
            val encoded = factory.generateSecret(spec).encoded
            "$prefix$iterations\$${encoded.toHexString()}"
        } finally {
            spec.clearPassword()
        }
    }

    internal fun hashPinLegacySha256(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$SALT_PREFIX_V1:$salt:$pin".toByteArray(Charsets.UTF_8))
        return bytes.toHexString()
    }

    private fun isAlgorithmSupported(algorithm: String): Boolean = try {
        SecretKeyFactory.getInstance(algorithm)
        true
    } catch (_: NoSuchAlgorithmException) {
        false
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
        const val PIN_LENGTH_4 = 4
        const val PIN_LENGTH_6 = 6
        const val DEFAULT_PIN_LENGTH = PIN_LENGTH_6
        /** Legacy 4-digit alias preserved for compatibility. */
        const val PIN_LENGTH = PIN_LENGTH_4
        val ALLOWED_PIN_LENGTHS: Set<Int> = setOf(PIN_LENGTH_4, PIN_LENGTH_6)
        const val PBKDF2_ITERATIONS = 210_000
        private const val KEY_LENGTH_BITS = 256
        private const val ALGO_PBKDF2_SHA256 = "PBKDF2WithHmacSHA256"
        private const val ALGO_PBKDF2_SHA1 = "PBKDF2WithHmacSHA1"
        private const val PBKDF2_SHA256_PREFIX = "pbkdf2$"
        private const val PBKDF2_SHA1_PREFIX = "pbkdf2_sha1$"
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

        /**
         * Computes remaining lockout seconds anchored to monotonic [elapsedRealtimeNowMs] and [currentBootCount].
         * Advancing wall-clock time has zero effect on lockout duration.
         * If the device rebooted during a lockout, the remaining cooldown starts from the new boot.
         */
        fun remainingMonotonicLockoutSeconds(
            lockoutUntilElapsedMs: Long,
            lockoutBootCount: Int,
            lockoutDurationMs: Long,
            elapsedRealtimeNowMs: Long,
            currentBootCount: Int
        ): Long {
            if (lockoutUntilElapsedMs <= 0L && lockoutDurationMs <= 0L) return 0L
            val bootCountChanged = lockoutBootCount >= 0 && currentBootCount >= 0 && lockoutBootCount != currentBootCount
            // On API 23, Settings.Global.BOOT_COUNT is unavailable (always 0). Detect a reboot when
            // monotonic elapsedRealtime jumps backward before the original lockout start timestamp.
            val lockoutStartedAt = (lockoutUntilElapsedMs - lockoutDurationMs).coerceAtLeast(0L)
            val backwardClockJump = lockoutDurationMs > 0L && elapsedRealtimeNowMs < lockoutStartedAt
            val diffMs = if (bootCountChanged || backwardClockJump) {
                (lockoutDurationMs - elapsedRealtimeNowMs).coerceAtLeast(0L)
            } else {
                (lockoutUntilElapsedMs - elapsedRealtimeNowMs).coerceAtLeast(0L)
            }
            return if (diffMs <= 0L) 0L else (diffMs + 999L) / 1000L
        }

        fun remainingLockoutSeconds(lockoutUntilMs: Long, nowMs: Long = System.currentTimeMillis()): Long {
            val diff = lockoutUntilMs - nowMs
            return if (diff <= 0L) 0L else (diff + 999L) / 1000L
        }
    }
}
