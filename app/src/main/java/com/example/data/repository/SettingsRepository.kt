package com.example.data.repository

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import com.example.data.model.AppLockGracePeriod
import com.example.data.model.AppThemeMode
import com.example.data.model.FilesViewMode
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.data.model.ScannerCleanupMode
import com.example.data.security.CryptoResult
import com.example.data.security.KeystoreCryptoHelper
import com.example.data.security.OrganizationUnlockManager
import com.example.data.security.OrganizationUnlockResult
import com.example.data.security.PinLockManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.scanKaroDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "scankaro_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class AppSettings(
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val defaultOcrLanguage: OcrLanguage = OcrLanguage.AUTO,
    val scanPageLimit: Int = DEFAULT_PAGE_LIMIT,
    val allowGalleryImport: Boolean = true,
    val scannerCleanupMode: ScannerCleanupMode = ScannerCleanupMode.FULL,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val hasCompletedOnboarding: Boolean = false,
    val organizationModeEnabled: Boolean = false,
    val organizationBoundToken: String = "",
    val organizationLabel: String = "",
    val organizationSupportContact: String = "",
    val pinHash: String = "",
    val pinSalt: String = "",
    val pinLength: Int = PinLockManager.PIN_LENGTH_4,
    val appLockEnabled: Boolean = false,
    val biometricUnlockEnabled: Boolean = false,
    val screenshotProtectionEnabled: Boolean = false,
    val appLockGracePeriod: AppLockGracePeriod = AppLockGracePeriod.IMMEDIATE,
    val keystoreDecryptionFailed: Boolean = false,
    val failedPinAttempts: Int = 0,
    val pinLockoutUntilElapsedMs: Long = 0L,
    val pinLockoutBootCount: Int = -1,
    val pinLockoutDurationMs: Long = 0L,
    val defaultPdfQuality: PdfQuality = PdfQuality.STANDARD,
    val defaultPdfPageSizeMode: PdfPageSizeMode = PdfPageSizeMode.FIT_IMAGE,
    val defaultSearchablePdf: Boolean = true,
    val filesViewMode: FilesViewMode = FilesViewMode.LIST
) {
    val hasPinConfigured: Boolean get() = (pinHash.isNotBlank() && pinSalt.isNotBlank()) || keystoreDecryptionFailed

    /** Back-compat alias kept for existing callers expecting lockout timestamp. */
    val pinLockoutUntilMs: Long get() = pinLockoutUntilElapsedMs

    companion object {
        const val DEFAULT_PAGE_LIMIT = 10
        const val MIN_PAGE_LIMIT = 1
        const val MAX_PAGE_LIMIT = 30
    }
}

data class LockoutSnapshot(
    val failedAttempts: Int = 0,
    val lockoutUntilElapsedMs: Long = 0L,
    val lockoutBootCount: Int = -1,
    val lockoutDurationMs: Long = 0L
)

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoHelper: KeystoreCryptoHelper,
    private val organizationUnlockManager: OrganizationUnlockManager
) {
    private object Keys {
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val DEFAULT_OCR_LANGUAGE = stringPreferencesKey("default_ocr_language")
        val SCAN_PAGE_LIMIT = intPreferencesKey("scan_page_limit")
        val ALLOW_GALLERY_IMPORT = booleanPreferencesKey("allow_gallery_import")
        val SCANNER_CLEANUP_MODE = stringPreferencesKey("scanner_cleanup_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val ORG_MODE_ENABLED = booleanPreferencesKey("org_mode_enabled")
        val ORG_BOUND_TOKEN = stringPreferencesKey("org_bound_token")
        val ORG_LABEL = stringPreferencesKey("org_label")
        val ORG_SUPPORT_CONTACT = stringPreferencesKey("org_support_contact")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val PIN_LENGTH_ENC = stringPreferencesKey("pin_length_enc")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_ENABLED_ENC = stringPreferencesKey("app_lock_enabled_enc")
        val BIOMETRIC_UNLOCK_ENABLED = booleanPreferencesKey("biometric_unlock_enabled")
        val BIOMETRIC_UNLOCK_ENABLED_ENC = stringPreferencesKey("biometric_unlock_enabled_enc")
        val SCREENSHOT_PROTECTION_ENC = stringPreferencesKey("screenshot_protection_enc")
        val APP_LOCK_GRACE_PERIOD = stringPreferencesKey("app_lock_grace_period")
        val APP_LOCK_GRACE_PERIOD_ENC = stringPreferencesKey("app_lock_grace_period_enc")
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val PIN_LOCKOUT_UNTIL_MS = longPreferencesKey("pin_lockout_until_ms")
        val LOCKOUT_STATE_ENC = stringPreferencesKey("lockout_state_enc")
        val DEFAULT_PDF_QUALITY = stringPreferencesKey("default_pdf_quality")
        val DEFAULT_PDF_PAGE_SIZE_MODE = stringPreferencesKey("default_pdf_page_size_mode")
        val DEFAULT_SEARCHABLE_PDF = booleanPreferencesKey("default_searchable_pdf")
        val FILES_VIEW_MODE = stringPreferencesKey("files_view_mode")
    }

    val settingsFlow: Flow<AppSettings> = context.scanKaroDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val pinHashRes = cryptoHelper.decryptResult(prefs[Keys.PIN_HASH], AAD_PIN_HASH)
            val pinSaltRes = cryptoHelper.decryptResult(prefs[Keys.PIN_SALT], AAD_PIN_SALT)
            val pinLengthRes = cryptoHelper.decryptResult(prefs[Keys.PIN_LENGTH_ENC], AAD_PIN_LENGTH)
            val tokenRes = cryptoHelper.decryptResult(prefs[Keys.ORG_BOUND_TOKEN], AAD_ORG_TOKEN)
            val appLockRes = cryptoHelper.decryptResult(prefs[Keys.APP_LOCK_ENABLED_ENC], AAD_APP_LOCK)
            val bioRes = cryptoHelper.decryptResult(prefs[Keys.BIOMETRIC_UNLOCK_ENABLED_ENC], AAD_BIOMETRIC)
            val screenshotRes = cryptoHelper.decryptResult(prefs[Keys.SCREENSHOT_PROTECTION_ENC], AAD_SCREENSHOT)
            val graceRes = cryptoHelper.decryptResult(prefs[Keys.APP_LOCK_GRACE_PERIOD_ENC], AAD_GRACE)

            val pinHash = pinHashRes.valueOrEmpty()
            val pinSalt = pinSaltRes.valueOrEmpty()
            val boundToken = tokenRes.valueOrEmpty()
            val resolvedPinLength = pinLengthRes.valueOrEmpty().toIntOrNull()
                ?.takeIf { it in PinLockManager.ALLOWED_PIN_LENGTHS }
                ?: if (pinHash.isNotBlank() && pinSalt.isNotBlank()) {
                    PinLockManager.PIN_LENGTH_4
                } else {
                    PinLockManager.DEFAULT_PIN_LENGTH
                }

            val (lockout, lockoutDecryptFailed) = decodeLockoutState(
                encryptedPayload = prefs[Keys.LOCKOUT_STATE_ENC],
                legacyAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0
            )

            // Fail CLOSED if any encrypted security preference fails Keystore/GCM decryption
            val securityDecryptFailed = pinHashRes is CryptoResult.DecryptionFailed ||
                pinSaltRes is CryptoResult.DecryptionFailed ||
                appLockRes is CryptoResult.DecryptionFailed ||
                lockoutDecryptFailed

            val verifiedOrg = if (boundToken.isNotBlank()) {
                organizationUnlockManager.validateAndBind(boundToken) as? OrganizationUnlockResult.Activated
            } else {
                null
            }
            val effectiveOrgEnabled = verifiedOrg != null
            val effectiveOrgLabel = verifiedOrg?.profile?.orgLabel ?: ""
            val effectiveOrgSupport = verifiedOrg?.profile?.supportContact ?: ""

            val rawAppLock = when (appLockRes) {
                is CryptoResult.Success -> appLockRes.plaintext == "1"
                is CryptoResult.LegacyPlaintext -> appLockRes.plaintext == "1" || appLockRes.plaintext.equals("true", true)
                CryptoResult.DecryptionFailed -> true
                CryptoResult.Empty -> prefs[Keys.APP_LOCK_ENABLED] ?: false
            }

            val rawBio = when (bioRes) {
                is CryptoResult.Success -> bioRes.plaintext == "1"
                is CryptoResult.LegacyPlaintext -> bioRes.plaintext == "1" || bioRes.plaintext.equals("true", true)
                CryptoResult.DecryptionFailed -> false
                CryptoResult.Empty -> prefs[Keys.BIOMETRIC_UNLOCK_ENABLED] ?: false
            }

            val rawScreenshot = when (screenshotRes) {
                is CryptoResult.Success -> screenshotRes.plaintext == "1"
                is CryptoResult.LegacyPlaintext -> screenshotRes.plaintext == "1" || screenshotRes.plaintext.equals("true", true)
                CryptoResult.DecryptionFailed -> true
                CryptoResult.Empty -> false
            }

            val rawGrace = when (graceRes) {
                is CryptoResult.Success -> AppLockGracePeriod.fromKey(graceRes.plaintext)
                is CryptoResult.LegacyPlaintext -> AppLockGracePeriod.fromKey(graceRes.plaintext)
                CryptoResult.DecryptionFailed -> AppLockGracePeriod.IMMEDIATE
                CryptoResult.Empty -> AppLockGracePeriod.fromKey(prefs[Keys.APP_LOCK_GRACE_PERIOD])
            }

            val effectiveAppLock = if (securityDecryptFailed) {
                true
            } else {
                rawAppLock && pinHash.isNotBlank() && pinSalt.isNotBlank()
            }

            AppSettings(
                appLanguage = AppLanguage.fromTag(prefs[Keys.APP_LANGUAGE]),
                defaultOcrLanguage = OcrLanguage.fromKey(prefs[Keys.DEFAULT_OCR_LANGUAGE]),
                scanPageLimit = (prefs[Keys.SCAN_PAGE_LIMIT] ?: AppSettings.DEFAULT_PAGE_LIMIT)
                    .coerceIn(AppSettings.MIN_PAGE_LIMIT, AppSettings.MAX_PAGE_LIMIT),
                allowGalleryImport = prefs[Keys.ALLOW_GALLERY_IMPORT] ?: true,
                scannerCleanupMode = ScannerCleanupMode.fromKey(prefs[Keys.SCANNER_CLEANUP_MODE]),
                themeMode = AppThemeMode.fromKey(prefs[Keys.THEME_MODE]),
                hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
                organizationModeEnabled = effectiveOrgEnabled,
                organizationBoundToken = if (effectiveOrgEnabled) boundToken else "",
                organizationLabel = effectiveOrgLabel,
                organizationSupportContact = effectiveOrgSupport,
                pinHash = pinHash,
                pinSalt = pinSalt,
                pinLength = resolvedPinLength,
                appLockEnabled = effectiveAppLock,
                biometricUnlockEnabled = rawBio && !securityDecryptFailed,
                screenshotProtectionEnabled = rawScreenshot || securityDecryptFailed,
                appLockGracePeriod = rawGrace,
                keystoreDecryptionFailed = securityDecryptFailed,
                failedPinAttempts = lockout.failedAttempts.coerceAtLeast(0),
                pinLockoutUntilElapsedMs = lockout.lockoutUntilElapsedMs.coerceAtLeast(0L),
                pinLockoutBootCount = lockout.lockoutBootCount,
                pinLockoutDurationMs = lockout.lockoutDurationMs.coerceAtLeast(0L),
                defaultPdfQuality = PdfQuality.fromKey(prefs[Keys.DEFAULT_PDF_QUALITY]),
                defaultPdfPageSizeMode = PdfPageSizeMode.fromKey(prefs[Keys.DEFAULT_PDF_PAGE_SIZE_MODE]),
                defaultSearchablePdf = prefs[Keys.DEFAULT_SEARCHABLE_PDF] ?: true,
                filesViewMode = FilesViewMode.fromKey(prefs[Keys.FILES_VIEW_MODE])
            )
        }

    suspend fun setAppLanguage(language: AppLanguage) {
        context.scanKaroDataStore.edit { it[Keys.APP_LANGUAGE] = language.tag }
    }

    suspend fun setDefaultOcrLanguage(language: OcrLanguage) {
        context.scanKaroDataStore.edit { it[Keys.DEFAULT_OCR_LANGUAGE] = language.storageKey }
    }

    suspend fun setScanPageLimit(limit: Int) {
        val clamped = limit.coerceIn(AppSettings.MIN_PAGE_LIMIT, AppSettings.MAX_PAGE_LIMIT)
        context.scanKaroDataStore.edit { it[Keys.SCAN_PAGE_LIMIT] = clamped }
    }

    suspend fun setAllowGalleryImport(allowed: Boolean) {
        context.scanKaroDataStore.edit { it[Keys.ALLOW_GALLERY_IMPORT] = allowed }
    }

    suspend fun setScannerCleanupMode(mode: ScannerCleanupMode) {
        context.scanKaroDataStore.edit { it[Keys.SCANNER_CLEANUP_MODE] = mode.storageKey }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.scanKaroDataStore.edit { it[Keys.THEME_MODE] = mode.storageKey }
    }

    suspend fun setHasCompletedOnboarding(completed: Boolean) {
        context.scanKaroDataStore.edit { it[Keys.HAS_COMPLETED_ONBOARDING] = completed }
    }

    suspend fun setDefaultPdfQuality(quality: PdfQuality) {
        context.scanKaroDataStore.edit { it[Keys.DEFAULT_PDF_QUALITY] = quality.storageKey }
    }

    suspend fun setDefaultPdfPageSizeMode(mode: PdfPageSizeMode) {
        context.scanKaroDataStore.edit { it[Keys.DEFAULT_PDF_PAGE_SIZE_MODE] = mode.storageKey }
    }

    suspend fun setDefaultSearchablePdf(searchable: Boolean) {
        context.scanKaroDataStore.edit { it[Keys.DEFAULT_SEARCHABLE_PDF] = searchable }
    }

    suspend fun setFilesViewMode(mode: FilesViewMode) {
        context.scanKaroDataStore.edit { it[Keys.FILES_VIEW_MODE] = mode.storageKey }
    }

    suspend fun savePinCredentials(
        hash: String,
        salt: String,
        pinLength: Int = PinLockManager.PIN_LENGTH_4
    ): Boolean {
        val safeLength = if (pinLength in PinLockManager.ALLOWED_PIN_LENGTHS) {
            pinLength
        } else {
            PinLockManager.PIN_LENGTH_4
        }
        val encHash = cryptoHelper.encrypt(hash, AAD_PIN_HASH) ?: return false
        val encSalt = cryptoHelper.encrypt(salt, AAD_PIN_SALT) ?: return false
        val encPinLen = cryptoHelper.encrypt(safeLength.toString(), AAD_PIN_LENGTH) ?: return false
        val encZeroLockout = encodeLockoutState(LockoutSnapshot()) ?: return false
        context.scanKaroDataStore.edit {
            it[Keys.PIN_HASH] = encHash
            it[Keys.PIN_SALT] = encSalt
            it[Keys.PIN_LENGTH_ENC] = encPinLen
            it[Keys.LOCKOUT_STATE_ENC] = encZeroLockout
            it.remove(Keys.FAILED_PIN_ATTEMPTS)
            it.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
        return true
    }

    suspend fun clearPinCredentials() {
        val encFalseApp = cryptoHelper.encrypt("0", AAD_APP_LOCK)
        val encFalseBio = cryptoHelper.encrypt("0", AAD_BIOMETRIC)
        context.scanKaroDataStore.edit {
            it.remove(Keys.PIN_HASH)
            it.remove(Keys.PIN_SALT)
            it.remove(Keys.PIN_LENGTH_ENC)
            it.remove(Keys.APP_LOCK_ENABLED)
            it.remove(Keys.BIOMETRIC_UNLOCK_ENABLED)
            if (encFalseApp != null) it[Keys.APP_LOCK_ENABLED_ENC] = encFalseApp else it.remove(Keys.APP_LOCK_ENABLED_ENC)
            if (encFalseBio != null) it[Keys.BIOMETRIC_UNLOCK_ENABLED_ENC] = encFalseBio else it.remove(Keys.BIOMETRIC_UNLOCK_ENABLED_ENC)
            it.remove(Keys.LOCKOUT_STATE_ENC)
            it.remove(Keys.FAILED_PIN_ATTEMPTS)
            it.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
    }

    /**
     * SEC-01 recovery: Removes every encrypted and legacy lock/security preference directly
     * without calling Keystore encryption, then deletes the corrupted Keystore key alias so
     * the user can re-enter ScanKaro and configure a fresh PIN.
     */
    suspend fun resetCorruptedLockState() {
        context.scanKaroDataStore.edit { prefs ->
            prefs.remove(Keys.PIN_HASH)
            prefs.remove(Keys.PIN_SALT)
            prefs.remove(Keys.PIN_LENGTH_ENC)
            prefs.remove(Keys.APP_LOCK_ENABLED)
            prefs.remove(Keys.APP_LOCK_ENABLED_ENC)
            prefs.remove(Keys.BIOMETRIC_UNLOCK_ENABLED)
            prefs.remove(Keys.BIOMETRIC_UNLOCK_ENABLED_ENC)
            prefs.remove(Keys.SCREENSHOT_PROTECTION_ENC)
            prefs.remove(Keys.APP_LOCK_GRACE_PERIOD)
            prefs.remove(Keys.APP_LOCK_GRACE_PERIOD_ENC)
            prefs.remove(Keys.LOCKOUT_STATE_ENC)
            prefs.remove(Keys.FAILED_PIN_ATTEMPTS)
            prefs.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
        cryptoHelper.resetMasterKey()
    }

    suspend fun setAppLockEnabled(enabled: Boolean): Boolean {
        val enc = cryptoHelper.encrypt(if (enabled) "1" else "0", AAD_APP_LOCK) ?: return false
        context.scanKaroDataStore.edit {
            it[Keys.APP_LOCK_ENABLED_ENC] = enc
            it.remove(Keys.APP_LOCK_ENABLED)
        }
        return true
    }

    suspend fun setBiometricUnlockEnabled(enabled: Boolean): Boolean {
        val enc = cryptoHelper.encrypt(if (enabled) "1" else "0", AAD_BIOMETRIC) ?: return false
        context.scanKaroDataStore.edit {
            it[Keys.BIOMETRIC_UNLOCK_ENABLED_ENC] = enc
            it.remove(Keys.BIOMETRIC_UNLOCK_ENABLED)
        }
        return true
    }

    suspend fun setScreenshotProtectionEnabled(enabled: Boolean): Boolean {
        val enc = cryptoHelper.encrypt(if (enabled) "1" else "0", AAD_SCREENSHOT) ?: return false
        context.scanKaroDataStore.edit {
            it[Keys.SCREENSHOT_PROTECTION_ENC] = enc
        }
        return true
    }

    suspend fun setAppLockGracePeriod(period: AppLockGracePeriod): Boolean {
        val enc = cryptoHelper.encrypt(period.storageKey, AAD_GRACE) ?: return false
        context.scanKaroDataStore.edit {
            it[Keys.APP_LOCK_GRACE_PERIOD_ENC] = enc
            it.remove(Keys.APP_LOCK_GRACE_PERIOD)
        }
        return true
    }

    suspend fun recordFailedPinAttempt(
        elapsedRealtimeNowMs: Long = SystemClock.elapsedRealtime(),
        currentBootCount: Int = readDeviceBootCount()
    ): LockoutSnapshot {
        var result = LockoutSnapshot()
        context.scanKaroDataStore.edit { prefs ->
            val (current, _) = decodeLockoutState(
                encryptedPayload = prefs[Keys.LOCKOUT_STATE_ENC],
                legacyAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0
            )
            val nextAttempts = current.failedAttempts + 1
            val durationMs = PinLockManager.computeLockoutDurationMs(nextAttempts)
            val nextUntil = if (durationMs > 0L) elapsedRealtimeNowMs + durationMs else 0L
            result = LockoutSnapshot(
                failedAttempts = nextAttempts,
                lockoutUntilElapsedMs = nextUntil,
                lockoutBootCount = if (durationMs > 0L) currentBootCount else -1,
                lockoutDurationMs = durationMs
            )
            val encoded = encodeLockoutState(result)
            if (encoded != null) {
                prefs[Keys.LOCKOUT_STATE_ENC] = encoded
            }
            prefs.remove(Keys.FAILED_PIN_ATTEMPTS)
            prefs.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
        return result
    }

    suspend fun resetPinAttempts() {
        val encZero = encodeLockoutState(LockoutSnapshot())
        context.scanKaroDataStore.edit { prefs ->
            if (encZero != null) {
                prefs[Keys.LOCKOUT_STATE_ENC] = encZero
            }
            prefs.remove(Keys.FAILED_PIN_ATTEMPTS)
            prefs.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
    }

    suspend fun saveOrganizationActivation(
        boundToken: String,
        orgLabel: String,
        supportContact: String
    ): Boolean {
        val encToken = cryptoHelper.encrypt(boundToken, AAD_ORG_TOKEN) ?: return false
        context.scanKaroDataStore.edit {
            it.remove(Keys.ORG_MODE_ENABLED)
            it[Keys.ORG_BOUND_TOKEN] = encToken
            it[Keys.ORG_LABEL] = orgLabel
            it[Keys.ORG_SUPPORT_CONTACT] = supportContact
        }
        return true
    }

    suspend fun clearOrganizationActivation() {
        context.scanKaroDataStore.edit {
            it.remove(Keys.ORG_MODE_ENABLED)
            it.remove(Keys.ORG_BOUND_TOKEN)
            it.remove(Keys.ORG_LABEL)
            it.remove(Keys.ORG_SUPPORT_CONTACT)
        }
    }

    fun readDeviceBootCount(): Int {
        return try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        } catch (_: Exception) {
            0
        }
    }

    private fun encodeLockoutState(snapshot: LockoutSnapshot): String? {
        val raw = "${snapshot.failedAttempts}|${snapshot.lockoutUntilElapsedMs}|${snapshot.lockoutBootCount}|${snapshot.lockoutDurationMs}"
        return cryptoHelper.encrypt(raw, AAD_LOCKOUT)
    }

    private fun decodeLockoutState(
        encryptedPayload: String?,
        legacyAttempts: Int
    ): Pair<LockoutSnapshot, Boolean> {
        if (!encryptedPayload.isNullOrBlank()) {
            val res = cryptoHelper.decryptResult(encryptedPayload, AAD_LOCKOUT)
            if (res is CryptoResult.DecryptionFailed) {
                // Fail conservatively: treat corrupted lockout state as maxed attempts rather than resetting to 0
                return LockoutSnapshot(failedAttempts = 5) to true
            }
            val parts = res.valueOrEmpty().split('|')
            if (parts.size == 4) {
                return LockoutSnapshot(
                    failedAttempts = parts[0].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    lockoutUntilElapsedMs = parts[1].toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                    lockoutBootCount = parts[2].toIntOrNull() ?: -1,
                    lockoutDurationMs = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                ) to false
            }
        }
        return LockoutSnapshot(failedAttempts = legacyAttempts.coerceAtLeast(0)) to false
    }

    companion object {
        private const val AAD_PIN_HASH = "sk_pin_hash"
        private const val AAD_PIN_SALT = "sk_pin_salt"
        private const val AAD_PIN_LENGTH = "sk_pin_length"
        private const val AAD_ORG_TOKEN = "sk_org_token"
        private const val AAD_APP_LOCK = "sk_app_lock"
        private const val AAD_BIOMETRIC = "sk_biometric"
        private const val AAD_SCREENSHOT = "sk_screenshot_prot"
        private const val AAD_GRACE = "sk_grace_period"
        private const val AAD_LOCKOUT = "sk_lockout_state"
    }
}
