package com.example.data.security

import com.example.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AppPinVerifyResult {
    data object Success : AppPinVerifyResult
    data class Incorrect(val failedAttempts: Int) : AppPinVerifyResult
    data class LockedOut(val remainingSeconds: Long) : AppPinVerifyResult
}

/**
 * Process-scoped app lock session holder and centralized PIN verifier.
 *
 * Intentionally held in memory (NOT persisted via rememberSaveable/SavedStateHandle) so
 * backgrounding or process death always re-engages the lock screen when App Lock is enabled.
 */
@Singleton
class AppLockSessionManager @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val pinLockManager: PinLockManager
) {
    private val _isSessionUnlocked = MutableStateFlow(false)
    val isSessionUnlocked: StateFlow<Boolean> = _isSessionUnlocked.asStateFlow()

    fun unlockSession() {
        _isSessionUnlocked.value = true
    }

    fun lockSession() {
        _isSessionUnlocked.value = false
    }

    suspend fun verifyPin(pin: String): AppPinVerifyResult {
        val settings = settingsRepository.settingsFlow.first()
        val now = System.currentTimeMillis()
        val remaining = PinLockManager.remainingLockoutSeconds(settings.pinLockoutUntilMs, now)
        if (remaining > 0L) {
            return AppPinVerifyResult.LockedOut(remaining)
        }
        val ok = pinLockManager.verifyPin(pin, settings.pinHash, settings.pinSalt)
        return if (ok) {
            settingsRepository.resetPinAttempts()
            if (pinLockManager.needsHashUpgrade(settings.pinHash)) {
                pinLockManager.createCredentials(pin)?.let { upgraded ->
                    settingsRepository.savePinCredentials(upgraded.hash, upgraded.salt)
                }
            }
            AppPinVerifyResult.Success
        } else {
            val nextAttempts = settings.failedPinAttempts + 1
            val lockoutUntil = settingsRepository.recordFailedPinAttempt(now)
            val lockoutRemaining = PinLockManager.remainingLockoutSeconds(lockoutUntil, now)
            if (lockoutRemaining > 0L) {
                AppPinVerifyResult.LockedOut(lockoutRemaining)
            } else {
                AppPinVerifyResult.Incorrect(nextAttempts)
            }
        }
    }
}
