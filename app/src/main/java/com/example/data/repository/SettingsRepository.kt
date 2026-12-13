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
import com.example.data.model.PdfQuality
import com.example.data.model.ScannerCleanupMode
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
    val appLockEnabled: Boolean = false,
    val biometricUnlockEnabled: Boolean = false,
    val appLockGracePeriod: AppLockGracePeriod = AppLockGracePeriod.IMMEDIATE,
    val failedPinAttempts: Int = 0,
    val pinLockoutUntilElapsedMs: Long = 0L,
    val pinLockoutBootCount: Int = -1,
    val pinLockoutDurationMs: Long = 0L,
    val defaultPdfQuality: PdfQuality = PdfQuality.STANDARD,
    val defaultSearchablePdf: Boolean = true,
    val filesViewMode: FilesViewMode = FilesViewMode.LIST
) {
    val hasPinConfigured: Boolean get() = pinHash.isNotBlank() && pinSalt.isNotBlank()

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
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_UNLOCK_ENABLED = booleanPreferencesKey("biometric_unlock_enabled")
        val APP_LOCK_GRACE_PERIOD = stringPreferencesKey("app_lock_grace_period")
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val PIN_LOCKOUT_UNTIL_MS = longPreferencesKey("pin_lockout_until_ms")
        val LOCKOUT_STATE_ENC = stringPreferencesKey("lockout_state_enc")
        val DEFAULT_PDF_QUALITY = stringPreferencesKey("default_pdf_quality")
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
            val pinHash = cryptoHelper.decrypt(prefs[Keys.PIN_HASH])
            val pinSalt = cryptoHelper.decrypt(prefs[Keys.PIN_SALT])
            val boundToken = cryptoHelper.decrypt(prefs[Keys.ORG_BOUND_TOKEN])

            // Derive effective organization mode strictly by cryptographically verifying the bound token
            // rather than blindly trusting a plaintext boolean flag.
            val verifiedOrg = if (boundToken.isNotBlank()) {
                organizationUnlockManager.validateAndBind(boundToken) as? OrganizationUnlockResult.Activated
            } else {
                null
            }
            val effectiveOrgEnabled = verifiedOrg != null
            val effectiveOrgLabel = verifiedOrg?.profile?.orgLabel ?: ""
            val effectiveOrgSupport = verifiedOrg?.profile?.supportContact ?: ""

            val lockout = decodeLockoutState(
                encryptedPayload = prefs[Keys.LOCKOUT_STATE_ENC],
                legacyAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0
            )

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
                appLockEnabled = (prefs[Keys.APP_LOCK_ENABLED] ?: false) && pinHash.isNotBlank() && pinSalt.isNotBlank(),
                biometricUnlockEnabled = prefs[Keys.BIOMETRIC_UNLOCK_ENABLED] ?: false,
                appLockGracePeriod = AppLockGracePeriod.fromKey(prefs[Keys.APP_LOCK_GRACE_PERIOD]),
                failedPinAttempts = lockout.failedAttempts.coerceAtLeast(0),
                pinLockoutUntilElapsedMs = lockout.lockoutUntilElapsedMs.coerceAtLeast(0L),
                pinLockoutBootCount = lockout.lockoutBootCount,
                pinLockoutDurationMs = lockout.lockoutDurationMs.coerceAtLeast(0L),
                defaultPdfQuality = PdfQuality.fromKey(prefs[Keys.DEFAULT_PDF_QUALITY]),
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

    suspend fun setDefaultSearchablePdf(searchable: Boolean) {
        context.scanKaroDataStore.edit { it[Keys.DEFAULT_SEARCHABLE_PDF] = searchable }
    }

    suspend fun setFilesViewMode(mode: FilesViewMode) {
        context.scanKaroDataStore.edit { it[Keys.FILES_VIEW_MODE] = mode.storageKey }
    }

    suspend fun savePinCredentials(hash: String, salt: String) {
        val encHash = cryptoHelper.encrypt(hash)
        val encSalt = cryptoHelper.encrypt(salt)
        val encZeroLockout = encodeLockoutState(LockoutSnapshot())
        context.scanKaroDataStore.edit {
            it[Keys.PIN_HASH] = encHash
            it[Keys.PIN_SALT] = encSalt
            it[Keys.LOCKOUT_STATE_ENC] = encZeroLockout
            it.remove(Keys.FAILED_PIN_ATTEMPTS)
            it.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
    }

    suspend fun clearPinCredentials() {
        context.scanKaroDataStore.edit {
            it.remove(Keys.PIN_HASH)
            it.remove(Keys.PIN_SALT)
            it[Keys.APP_LOCK_ENABLED] = false
            it[Keys.BIOMETRIC_UNLOCK_ENABLED] = false
            it.remove(Keys.LOCKOUT_STATE_ENC)
            it.remove(Keys.FAILED_PIN_ATTEMPTS)
            it.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.scanKaroDataStore.edit {
            it[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setBiometricUnlockEnabled(enabled: Boolean) {
        context.scanKaroDataStore.edit {
            it[Keys.BIOMETRIC_UNLOCK_ENABLED] = enabled
        }
    }

    suspend fun setAppLockGracePeriod(period: AppLockGracePeriod) {
        context.scanKaroDataStore.edit {
            it[Keys.APP_LOCK_GRACE_PERIOD] = period.storageKey
        }
    }

    suspend fun recordFailedPinAttempt(
        elapsedRealtimeNowMs: Long = SystemClock.elapsedRealtime(),
        currentBootCount: Int = readDeviceBootCount()
    ): LockoutSnapshot {
        var result = LockoutSnapshot()
        context.scanKaroDataStore.edit { prefs ->
            val current = decodeLockoutState(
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
            prefs[Keys.LOCKOUT_STATE_ENC] = encodeLockoutState(result)
            prefs.remove(Keys.FAILED_PIN_ATTEMPTS)
            prefs.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
        return result
    }

    suspend fun resetPinAttempts() {
        val encZero = encodeLockoutState(LockoutSnapshot())
        context.scanKaroDataStore.edit { prefs ->
            prefs[Keys.LOCKOUT_STATE_ENC] = encZero
            prefs.remove(Keys.FAILED_PIN_ATTEMPTS)
            prefs.remove(Keys.PIN_LOCKOUT_UNTIL_MS)
        }
    }

    suspend fun saveOrganizationActivation(
        boundToken: String,
        orgLabel: String,
        supportContact: String
    ) {
        val encToken = cryptoHelper.encrypt(boundToken)
        context.scanKaroDataStore.edit {
            it.remove(Keys.ORG_MODE_ENABLED)
            it[Keys.ORG_BOUND_TOKEN] = encToken
            it[Keys.ORG_LABEL] = orgLabel
            it[Keys.ORG_SUPPORT_CONTACT] = supportContact
        }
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

    private fun encodeLockoutState(snapshot: LockoutSnapshot): String {
        val raw = "${snapshot.failedAttempts}|${snapshot.lockoutUntilElapsedMs}|${snapshot.lockoutBootCount}|${snapshot.lockoutDurationMs}"
        return cryptoHelper.encrypt(raw)
    }

    private fun decodeLockoutState(
        encryptedPayload: String?,
        legacyAttempts: Int
    ): LockoutSnapshot {
        if (!encryptedPayload.isNullOrBlank()) {
            val decrypted = cryptoHelper.decrypt(encryptedPayload)
            val parts = decrypted.split('|')
            if (parts.size == 4) {
                return LockoutSnapshot(
                    failedAttempts = parts[0].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    lockoutUntilElapsedMs = parts[1].toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                    lockoutBootCount = parts[2].toIntOrNull() ?: -1,
                    lockoutDurationMs = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                )
            }
        }
        return LockoutSnapshot(failedAttempts = legacyAttempts.coerceAtLeast(0))
    }
}
