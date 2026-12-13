package com.example.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class OrganizationUnlockManagerTest {

    private fun generateEcP256KeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        return generator.generateKeyPair()
    }

    private fun signToken(payload: String, keyPair: KeyPair): String {
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keyPair.private)
        signer.update(payloadBytes)
        val sigBytes = signer.sign()
        val enc = Base64.getUrlEncoder().withoutPadding()
        return "${OrganizationUnlockManager.TOKEN_PREFIX}.${enc.encodeToString(payloadBytes)}.${enc.encodeToString(sigBytes)}"
    }

    @Test
    fun `ecdsa signed token activates only for matching device fingerprint`() {
        val keyPair = generateEcP256KeyPair()
        val deviceA = "android-device-alpha-01"
        val deviceB = "android-device-beta-02"
        val fpA = OrganizationUnlockManager.deviceFingerprintFor(deviceA)
        val fpB = OrganizationUnlockManager.deviceFingerprintFor(deviceB)
        assertNotEquals(fpA, fpB)

        val token = signToken("$fpA|ScanKaro Enterprise|support@org.example", keyPair)

        val resultA = OrganizationUnlockManager.verifySignedToken(token, deviceA, keyPair.public)
        assertTrue(resultA is OrganizationUnlockResult.Activated)
        val activated = resultA as OrganizationUnlockResult.Activated
        assertEquals("ScanKaro Enterprise", activated.profile.orgLabel)
        assertEquals("support@org.example", activated.profile.supportContact)

        val resultB = OrganizationUnlockManager.verifySignedToken(token, deviceB, keyPair.public)
        assertTrue(resultB is OrganizationUnlockResult.InvalidCode)
    }

    @Test
    fun `tampered payload or signature is rejected`() {
        val keyPair = generateEcP256KeyPair()
        val otherKeyPair = generateEcP256KeyPair()
        val deviceId = "android-device-gamma-03"
        val fp = OrganizationUnlockManager.deviceFingerprintFor(deviceId)

        val validToken = signToken("$fp|Field Team|ops@org.example", keyPair)
        val parts = validToken.split('.')

        // Tamper payload while reusing original signature
        val forgedPayload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("$fp|Forged Org|attacker@bad.example".toByteArray(Charsets.UTF_8))
        val tamperedToken = "${parts[0]}.$forgedPayload.${parts[2]}"
        assertTrue(
            OrganizationUnlockManager.verifySignedToken(tamperedToken, deviceId, keyPair.public)
                is OrganizationUnlockResult.InvalidCode
        )

        // Wrong verifying public key must fail
        assertTrue(
            OrganizationUnlockManager.verifySignedToken(validToken, deviceId, otherKeyPair.public)
                is OrganizationUnlockResult.InvalidCode
        )

        // Legacy or malformed tokens are rejected
        assertTrue(
            OrganizationUnlockManager.verifySignedToken("SKO-FEEDER-2026", deviceId, keyPair.public)
                is OrganizationUnlockResult.InvalidCode
        )
    }

    @Test
    fun `default embedded P-256 public key decodes cleanly and rejects forged tokens`() {
        val defaultKey = OrganizationUnlockManager.loadDefaultPublicKey()!!
        assertEquals("EC", defaultKey.algorithm)
        assertEquals(91, defaultKey.encoded.size)

        val attackerKey = generateEcP256KeyPair()
        val deviceId = "android-device-default-check"
        val fp = OrganizationUnlockManager.deviceFingerprintFor(deviceId)
        val forgedToken = signToken("$fp|Fake Org|fake@evil.example", attackerKey)

        // Verify using default embedded key (publicKeyOverride = null) must reject attacker's signature
        val result = OrganizationUnlockManager.verifySignedToken(forgedToken, deviceId)
        assertTrue(result is OrganizationUnlockResult.InvalidCode)
    }
}
