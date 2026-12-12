package com.example.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganizationUnlockManagerTest {

    @Test
    fun `bound HMAC token validates only for matching device ID`() {
        val profileDigest = OrganizationUnlockManager.hmacSha256(
            key = "scankaro.v2.org.access.salt.2026",
            message = "SKOFEEDER2026"
        )
        val deviceA = "android-device-alpha-01"
        val deviceB = "android-device-beta-02"

        val tokenForA = OrganizationUnlockManager.computeBoundToken(profileDigest, deviceA)
        val tokenForB = OrganizationUnlockManager.computeBoundToken(profileDigest, deviceB)

        assertTrue(tokenForA.length == 64)
        assertFalse(tokenForA == tokenForB)

        val issuedForA = OrganizationUnlockManager.computeDeviceIssuedCode(profileDigest, deviceA)
        val issuedForB = OrganizationUnlockManager.computeDeviceIssuedCode(profileDigest, deviceB)
        assertEquals(12, issuedForA.length)
        assertFalse(issuedForA == issuedForB)
    }

    @Test
    fun `normalizeCode strips dashes and spaces case-insensitively`() {
        assertEquals(
            "SKOFEEDER2026",
            OrganizationUnlockManager.normalizeCode(" sko-feeder-2026 ")
        )
    }
}
