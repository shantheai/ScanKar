package com.example.data.security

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
    fun `createCredentials generates unique salt and verifies matching PIN`() {
        val credsA = manager.createCredentials("2580")
        val credsB = manager.createCredentials("2580")
        assertNotNull(credsA)
        assertNotNull(credsB)
        assertNotEquals(credsA!!.salt, credsB!!.salt)
        assertNotEquals(credsA.hash, credsB.hash)
        assertTrue(manager.verifyPin("2580", credsA.hash, credsA.salt))
        assertTrue(manager.verifyPin("2580", credsB.hash, credsB.salt))
        assertFalse(manager.verifyPin("2581", credsA.hash, credsA.salt))
        assertFalse(manager.verifyPin("0000", credsA.hash, credsA.salt))
    }

    @Test
    fun `createCredentials returns null for invalid PIN`() {
        assertNull(manager.createCredentials("12"))
        assertNull(manager.createCredentials("abcd"))
    }
}
