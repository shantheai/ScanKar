package com.example.data.security

import android.os.SystemClock
import com.example.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AppPinVerifyResult {
    data object Success : AppPinVerifyResult
    data class Incorrect(val failedAttempts: Int) : AppPinVerifyResult
    data class LockedOut(val remainingSeconds: Long) : AppPinVerifyResult
    data object KeystoreCorrupted : AppPinVerifyResult
}

/**
 * Monotonic time and boot-count provider for tamper-resistant lockouts and grace periods.
 */
interface MonotonicClockProvider {
    fun elapsedRealtimeMs(): Long
    fun bootCount(): Int
}

/**
 * Process-scoped app lock session holder, document unlock tracker, and centralized PIN verifier.
 *
 * Security & UX guarantees:
 * - Driven by ProcessLifecycleOwner so screen rotation never leaks or disables App Lock.
 * - Always records lastBackgroundedElapsedMs on background so expiring external-intent windows
 *   can never bypass re-locking (V7-CRIT-01).
 * - Uses monotonic elapsedRealtime() + BOOT_COUNT + API 23 backward-jump detection.
 * - Executes PBKDF2 off the Main thread under a Mutex to eliminate UI ANRs and failure-count races.
 * - Blocks biometric unlock while monotonic PIN lockout is active and resets failed attempts on success.
 * - Drives repository-level fail-closed isLocked authorization and reactive Viewer re-locking.
 */
@Singleton
class AppLockSessionManager(
    private val settingsRepository: SettingsRepository,
    private val pinLockManager: PinLockManager,
    private val clockProvider: MonotonicClockProvider
) {
    @Inject
    constructor(
        settingsRepository: SettingsRepository,
        pinLockManager: PinLockManager
    ) : this(
        settingsRepository = settingsRepository,
        pinLockManager = pinLockManager,
        clockProvider = object : MonotonicClockProvider {
            override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
            override fun bootCount(): Int = settingsRepository.readDeviceBootCount()
        }
    )

    private val verifyMutex = Mutex()

    private val _isSessionUnlocked = MutableStateFlow(false)
    val isSessionUnlocked: StateFlow<Boolean> = _isSessionUnlocked.asStateFlow()

    private val _unlockedDocumentIds = MutableStateFlow<Set<Long>>(emptySet())
    val unlockedDocumentIds: StateFlow<Set<Long>> = _unlockedDocumentIds.asStateFlow()

    private val _isViewingLockedDocument = MutableStateFlow(false)
    val isViewingLockedDocument: StateFlow<Boolean> = _isViewingLockedDocument.asStateFlow()

    @Volatile
    private var lastBackgroundedElapsedMs: Long = -1L

    @Volatile
    private var externalIntentExemptUntilElapsedMs: Long = 0L

    @Volatile
    private var cachedGracePeriodMs: Long = 0L

    fun updateGracePeriodMs(gracePeriodMs: Long) {
        cachedGracePeriodMs = gracePeriodMs.coerceAtLeast(0L)
    }

    fun unlockSession() {
        lastBackgroundedElapsedMs = -1L
        _isSessionUnlocked.value = true
    }

    fun lockSession() {
        lastBackgroundedElapsedMs = -1L
        externalIntentExemptUntilElapsedMs = 0L
        _isSessionUnlocked.value = false
        _unlockedDocumentIds.value = emptySet()
    }

    /**
     * Grants a bounded transient exemption (default 45s) when launching Android system pickers
     * (Photo Picker, SAF), share sheets, or print dialogs so quick round trips do not force a
     * redundant PIN prompt. Returning AFTER the window always locks the session.
     */
    fun beginExternalIntentFlow(maxWindowMs: Long = EXTERNAL_INTENT_EXEMPT_WINDOW_MS) {
        externalIntentExemptUntilElapsedMs = clockProvider.elapsedRealtimeMs() + maxWindowMs.coerceIn(5_000L, 60_000L)
    }

    /** Clears transient exemption immediately when an ActivityResult callback fires. */
    fun endExternalIntentFlow() {
        externalIntentExemptUntilElapsedMs = 0L
    }

    /** Clears transient exemption immediately if launching the external intent failed. */
    fun cancelExternalIntentFlow() {
        externalIntentExemptUntilElapsedMs = 0L
    }

    /**
     * Invoked by ProcessLifecycleOwner.onStop() when the whole app moves to background
     * (never invoked on activity rotation / configuration changes).
     */
    fun onAppBackgrounded() {
        val now = clockProvider.elapsedRealtimeMs()
        // ALWAYS record background timestamp so returning after an external intent window expires
        // still computes elapsedAway accurately and locks the session (V7-CRIT-01).
        lastBackgroundedElapsedMs = now
        if (now <= externalIntentExemptUntilElapsedMs) {
            return
        }
        if (cachedGracePeriodMs <= 0L) {
            lockSession()
        }
    }

    /**
     * Invoked by ProcessLifecycleOwner.onStart() when the app returns to the foreground.
     */
    fun onAppForegrounded() {
        val now = clockProvider.elapsedRealtimeMs()
        val exemptUntil = externalIntentExemptUntilElapsedMs
        externalIntentExemptUntilElapsedMs = 0L
        val bgAt = lastBackgroundedElapsedMs
        lastBackgroundedElapsedMs = -1L

        if (exemptUntil > 0L && now <= exemptUntil) {
            // Returned within the bounded external intent window
            return
        }
        if (bgAt >= 0L && (_isSessionUnlocked.value || _unlockedDocumentIds.value.isNotEmpty())) {
            val elapsedAway = (now - bgAt).coerceAtLeast(0L)
            if (elapsedAway >= cachedGracePeriodMs) {
                lockSession()
            }
        }
    }

    fun markDocumentUnlocked(documentId: Long) {
        if (documentId > 0L) {
            _unlockedDocumentIds.value = _unlockedDocumentIds.value + documentId
        }
    }

    fun revokeDocumentUnlock(documentId: Long) {
        _unlockedDocumentIds.value = _unlockedDocumentIds.value - documentId
    }

    fun clearAllDocumentUnlocks() {
        _unlockedDocumentIds.value = emptySet()
    }

    fun isDocumentUnlocked(documentId: Long): Boolean =
        documentId in _unlockedDocumentIds.value

    fun setViewingLockedDocument(viewing: Boolean) {
        _isViewingLockedDocument.value = viewing
    }

    suspend fun remainingLockoutSeconds(): Long {
        val settings = settingsRepository.settingsFlow.first()
        return PinLockManager.remainingMonotonicLockoutSeconds(
            lockoutUntilElapsedMs = settings.pinLockoutUntilElapsedMs,
            lockoutBootCount = settings.pinLockoutBootCount,
            lockoutDurationMs = settings.pinLockoutDurationMs,
            elapsedRealtimeNowMs = clockProvider.elapsedRealtimeMs(),
            currentBootCount = clockProvider.bootCount()
        )
    }

    /**
     * Validates that no monotonic PIN lockout or Keystore corruption blocks biometric unlock,
     * and resets failed PIN attempts upon verified strong biometric authentication (V7-HIGH-02).
     */
    suspend fun onBiometricUnlockVerified(): Boolean = verifyMutex.withLock {
        val settings = settingsRepository.settingsFlow.first()
        if (settings.keystoreDecryptionFailed || !settings.biometricUnlockEnabled) {
            return@withLock false
        }
        val remaining = PinLockManager.remainingMonotonicLockoutSeconds(
            lockoutUntilElapsedMs = settings.pinLockoutUntilElapsedMs,
            lockoutBootCount = settings.pinLockoutBootCount,
            lockoutDurationMs = settings.pinLockoutDurationMs,
            elapsedRealtimeNowMs = clockProvider.elapsedRealtimeMs(),
            currentBootCount = clockProvider.bootCount()
        )
        if (remaining > 0L) {
            return@withLock false
        }
        settingsRepository.resetPinAttempts()
        true
    }

    suspend fun verifyPin(pin: String): AppPinVerifyResult = verifyMutex.withLock {
        val settings = settingsRepository.settingsFlow.first()
        if (settings.keystoreDecryptionFailed) {
            return@withLock AppPinVerifyResult.KeystoreCorrupted
        }
        val nowElapsed = clockProvider.elapsedRealtimeMs()
        val bootCount = clockProvider.bootCount()
        val remaining = PinLockManager.remainingMonotonicLockoutSeconds(
            lockoutUntilElapsedMs = settings.pinLockoutUntilElapsedMs,
            lockoutBootCount = settings.pinLockoutBootCount,
            lockoutDurationMs = settings.pinLockoutDurationMs,
            elapsedRealtimeNowMs = nowElapsed,
            currentBootCount = bootCount
        )
        if (remaining > 0L) {
            return@withLock AppPinVerifyResult.LockedOut(remaining)
        }

        val ok = pinLockManager.verifyPinAsync(pin, settings.pinHash, settings.pinSalt)
        if (ok) {
            settingsRepository.resetPinAttempts()
            if (pinLockManager.needsHashUpgrade(settings.pinHash)) {
                pinLockManager.createCredentialsAsync(pin)?.let { upgraded ->
                    settingsRepository.savePinCredentials(upgraded.hash, upgraded.salt, pin.length)
                }
            }
            AppPinVerifyResult.Success
        } else {
            val nextLockout = settingsRepository.recordFailedPinAttempt(
                elapsedRealtimeNowMs = nowElapsed,
                currentBootCount = bootCount
            )
            val lockoutRemaining = PinLockManager.remainingMonotonicLockoutSeconds(
                lockoutUntilElapsedMs = nextLockout.lockoutUntilElapsedMs,
                lockoutBootCount = nextLockout.lockoutBootCount,
                lockoutDurationMs = nextLockout.lockoutDurationMs,
                elapsedRealtimeNowMs = nowElapsed,
                currentBootCount = bootCount
            )
            if (lockoutRemaining > 0L) {
                AppPinVerifyResult.LockedOut(lockoutRemaining)
            } else {
                AppPinVerifyResult.Incorrect(nextLockout.failedAttempts)
            }
        }
    }

    companion object {
        const val EXTERNAL_INTENT_EXEMPT_WINDOW_MS = 45_000L
    }
}
