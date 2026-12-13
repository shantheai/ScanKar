package com.example.data.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLockSessionManagerTest {

    private lateinit var context: Context
    private lateinit var settingsRepository: SettingsRepository
    private val pinLockManager = PinLockManager()

    private class FakeClock(
        var elapsedMs: Long = 10_000L,
        var bootCountValue: Int = 1
    ) : MonotonicClockProvider {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun bootCount(): Int = bootCountValue
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val keystoreHelper = KeystoreCryptoHelper()
        val orgUnlockManager = OrganizationUnlockManager(context)
        settingsRepository = SettingsRepository(context, keystoreHelper, orgUnlockManager)
    }

    @Test
    fun `immediate grace period locks session on background and clears unlocked docs`() {
        val clock = FakeClock(elapsedMs = 5_000L)
        val manager = AppLockSessionManager(settingsRepository, pinLockManager, clock)
        manager.updateGracePeriodMs(0L)
        manager.unlockSession()
        manager.markDocumentUnlocked(42L)
        assertTrue(manager.isSessionUnlocked.value)
        assertTrue(manager.isDocumentUnlocked(42L))

        manager.onAppBackgrounded()
        assertFalse(manager.isSessionUnlocked.value)
        assertFalse(manager.isDocumentUnlocked(42L))
    }

    @Test
    fun `thirty second grace period preserves session for quick switches and locks after timeout`() {
        val clock = FakeClock(elapsedMs = 20_000L)
        val manager = AppLockSessionManager(settingsRepository, pinLockManager, clock)
        manager.updateGracePeriodMs(30_000L)
        manager.unlockSession()

        // Background for 10 seconds (< 30s grace) -> stays unlocked
        manager.onAppBackgrounded()
        assertTrue(manager.isSessionUnlocked.value)
        clock.elapsedMs += 10_000L
        manager.onAppForegrounded()
        assertTrue(manager.isSessionUnlocked.value)

        // Background for 35 seconds (>= 30s grace) -> locks on return
        manager.onAppBackgrounded()
        clock.elapsedMs += 35_000L
        manager.onAppForegrounded()
        assertFalse(manager.isSessionUnlocked.value)
    }

    @Test
    fun `external intent flow grants transient exemption for system picker round trip`() {
        val clock = FakeClock(elapsedMs = 100_000L)
        val manager = AppLockSessionManager(settingsRepository, pinLockManager, clock)
        manager.updateGracePeriodMs(0L)
        manager.unlockSession()

        manager.beginExternalIntentFlow(maxWindowMs = 60_000L)
        manager.onAppBackgrounded()
        clock.elapsedMs += 5_000L
        manager.onAppForegrounded()
        assertTrue(manager.isSessionUnlocked.value)

        // Subsequent normal backgrounding locks immediately again
        manager.onAppBackgrounded()
        assertFalse(manager.isSessionUnlocked.value)
    }

    @Test
    fun `monotonic lockout triggers after five wrong PINs and resists clock rewind or reboot`() = runTest {
        val clock = FakeClock(elapsedMs = 50_000L, bootCountValue = 3)
        val manager = AppLockSessionManager(settingsRepository, pinLockManager, clock)
        val creds = pinLockManager.createCredentials("2468")!!
        settingsRepository.savePinCredentials(creds.hash, creds.salt)
        settingsRepository.resetPinAttempts()

        // 4 failed attempts -> Incorrect
        for (attempt in 1..4) {
            val res = manager.verifyPin("1111")
            assertTrue(res is AppPinVerifyResult.Incorrect)
            assertEquals(attempt, (res as AppPinVerifyResult.Incorrect).failedAttempts)
        }

        // 5th failed attempt -> LockedOut for 30s
        val fifth = manager.verifyPin("1111")
        assertTrue(fifth is AppPinVerifyResult.LockedOut)
        assertTrue((fifth as AppPinVerifyResult.LockedOut).remainingSeconds >= 29L)

        // Even right PIN is rejected during active lockout
        val duringLockout = manager.verifyPin("2468")
        assertTrue(duringLockout is AppPinVerifyResult.LockedOut)

        // Simulated reboot (bootCount increments, elapsedRealtime resets to 1s) must NOT bypass lockout
        clock.bootCountValue = 4
        clock.elapsedMs = 1_000L
        val afterReboot = manager.verifyPin("2468")
        assertTrue(afterReboot is AppPinVerifyResult.LockedOut)

        // Advancing monotonic clock past full lockout duration allows unlocking
        clock.elapsedMs = 35_000L
        val afterExpiry = manager.verifyPin("2468")
        assertEquals(AppPinVerifyResult.Success, afterExpiry)
    }

    @Test
    fun `settings repository persists biometric, screenshot protection, and grace period preferences cleanly`() = runTest {
        settingsRepository.setBiometricUnlockEnabled(true)
        settingsRepository.setScreenshotProtectionEnabled(true)
        settingsRepository.setAppLockGracePeriod(com.example.data.model.AppLockGracePeriod.MINUTES_5)

        val settings = settingsRepository.settingsFlow.first()
        assertTrue(settings.biometricUnlockEnabled)
        assertTrue(settings.screenshotProtectionEnabled)
        assertEquals(com.example.data.model.AppLockGracePeriod.MINUTES_5, settings.appLockGracePeriod)
    }

    @Test
    fun `external intent flow expires after maxWindowMs and biometric unlock is blocked during PIN lockout`() = runTest {
        val clock = FakeClock(elapsedMs = 100_000L, bootCountValue = 2)
        val manager = AppLockSessionManager(settingsRepository, pinLockManager, clock)
        manager.updateGracePeriodMs(0L)
        manager.unlockSession()

        // Exceeding external intent window must lock on foreground
        manager.beginExternalIntentFlow(maxWindowMs = 45_000L)
        manager.onAppBackgrounded()
        clock.elapsedMs += 60_000L
        manager.onAppForegrounded()
        assertFalse(manager.isSessionUnlocked.value)

        // Trigger 5 wrong PIN attempts -> lockout
        val creds = pinLockManager.createCredentials("4321")!!
        settingsRepository.savePinCredentials(creds.hash, creds.salt)
        settingsRepository.resetPinAttempts()
        repeat(5) { manager.verifyPin("0000") }

        // Biometric unlock must be rejected while PIN lockout is active (V7-HIGH-02)
        assertFalse(manager.onBiometricUnlockVerified())
        assertFalse(manager.isSessionUnlocked.value)
    }

    @Test
    fun `SEC-01 backgrounding inside 120s exemption window and returning 3h later locks session`() {
        val clock = FakeClock(elapsedMs = 1_000L)
        val manager = AppLockSessionManager(settingsRepository, pinLockManager, clock)
        manager.updateGracePeriodMs(60_000L) // 1 minute grace period
        manager.unlockSession()
        assertTrue(manager.isSessionUnlocked.value)

        // Start default 120s external-intent exemption window, background at t = +10s (inside window)
        manager.beginExternalIntentFlow()
        clock.elapsedMs += 10_000L
        manager.onAppBackgrounded()

        // Spend 3 hours away and return to foreground -> must be locked
        clock.elapsedMs += 3L * 60L * 60L * 1_000L
        manager.onAppForegrounded()
        assertFalse(manager.isSessionUnlocked.value)
    }
}
