package com.example.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinLockManagerTest {

    private val manager = PinLockManager()

    @Test
    fun `validates exact 4-digit numeric PIN format`() {
        assertTrue(manager.isValidPinFormat("1234"))
        assertTrue(manager.isValidPinFormat("0000"))
        assertFalse(manager.isValidPinFormat("123"))
        assertFalse(manager.isValidPinFormat("12345"))
        assertFalse(manager.isValidPinFormat("12ab"))
        assertFalse(manager.isValidPinFormat(""))
    }

    @Test
    fun `createCredentials uses PBKDF2 format with unique salt and verifies matching PIN`() {
        val credsA = manager.createCredentials("2580")
        val credsB = manager.createCredentials("2580")
        assertNotNull(credsA)
        assertNotNull(credsB)
        assertTrue(credsA!!.hash.startsWith("pbkdf2\$${PinLockManager.PBKDF2_ITERATIONS}\$"))
        assertFalse(manager.needsHashUpgrade(credsA.hash))
        assertNotEquals(credsA.salt, credsB!!.salt)
        assertNotEquals(credsA.hash, credsB.hash)
        assertTrue(manager.verifyPin("2580", credsA.hash, credsA.salt))
        assertTrue(manager.verifyPin("2580", credsB.hash, credsB.salt))
        assertFalse(manager.verifyPin("2581", credsA.hash, credsA.salt))
        assertFalse(manager.verifyPin("0000", credsA.hash, credsA.salt))
    }

    @Test
    fun `legacy sha256 pin still verifies and flags upgrade needed`() {
        val salt = "00112233445566778899aabbccddeeff"
        val legacyHash = manager.hashPinLegacySha256("4321", salt)

        assertTrue(manager.needsHashUpgrade(legacyHash))
        assertTrue(manager.verifyPin("4321", legacyHash, salt))
        assertFalse(manager.verifyPin("9999", legacyHash, salt))
    }

    @Test
    fun `exponential lockout scales after 5 consecutive failures`() {
        assertEquals(0L, PinLockManager.computeLockoutDurationMs(0))
        assertEquals(0L, PinLockManager.computeLockoutDurationMs(4))
        assertEquals(30_000L, PinLockManager.computeLockoutDurationMs(5))
        assertEquals(60_000L, PinLockManager.computeLockoutDurationMs(6))
        assertEquals(120_000L, PinLockManager.computeLockoutDurationMs(7))
        assertEquals(300_000L, PinLockManager.computeLockoutDurationMs(8))
        assertEquals(600_000L, PinLockManager.computeLockoutDurationMs(12))

        assertEquals(0L, PinLockManager.remainingLockoutSeconds(1000L, nowMs = 1500L))
        assertEquals(5L, PinLockManager.remainingLockoutSeconds(6000L, nowMs = 1001L))
    }

    @Test
    fun `createCredentials returns null for invalid PIN`() {
        assertNull(manager.createCredentials("12"))
        assertNull(manager.createCredentials("abcd"))
    }
}
