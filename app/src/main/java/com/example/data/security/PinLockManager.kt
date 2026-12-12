package com.example.data.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

data class PinCredentials(
    val hash: String,
    val salt: String
)

/**
 * Local salted SHA-256 PIN lock verifier. Never stores raw PIN digits.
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
        val hash = hashPin(pin, salt)
        return PinCredentials(hash = hash, salt = salt)
    }

    fun verifyPin(pin: String, storedHash: String, storedSalt: String): Boolean {
        if (!isValidPinFormat(pin) || storedHash.isBlank() || storedSalt.isBlank()) return false
        val candidate = hashPin(pin, storedSalt)
        return constantTimeEquals(candidate, storedHash)
    }

    internal fun hashPin(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$SALT_PREFIX:$salt:$pin".toByteArray(Charsets.UTF_8))
        return bytes.toHexString()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    private fun ByteArray.toHexString(): String =
        joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xFF) }

    companion object {
        const val PIN_LENGTH = 4
        private const val SALT_PREFIX = "SCANKARO_PIN_V1"
    }
}
