package com.example.data.repository

import android.content.Context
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
import com.example.data.model.AppThemeMode
import com.example.data.model.FilesViewMode
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfQuality
import com.example.data.model.ScannerCleanupMode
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
    val failedPinAttempts: Int = 0,
    val pinLockoutUntilMs: Long = 0L,
    val defaultPdfQuality: PdfQuality = PdfQuality.STANDARD,
    val defaultSearchablePdf: Boolean = true,
    val filesViewMode: FilesViewMode = FilesViewMode.LIST
) {
    val hasPinConfigured: Boolean get() = pinHash.isNotBlank() && pinSalt.isNotBlank()

    companion object {
        const val DEFAULT_PAGE_LIMIT = 10
        const val MIN_PAGE_LIMIT = 1
        const val MAX_PAGE_LIMIT = 30
    }
}

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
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
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val PIN_LOCKOUT_UNTIL_MS = longPreferencesKey("pin_lockout_until_ms")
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
            AppSettings(
                appLanguage = AppLanguage.fromTag(prefs[Keys.APP_LANGUAGE]),
                defaultOcrLanguage = OcrLanguage.fromKey(prefs[Keys.DEFAULT_OCR_LANGUAGE]),
                scanPageLimit = (prefs[Keys.SCAN_PAGE_LIMIT] ?: AppSettings.DEFAULT_PAGE_LIMIT)
                    .coerceIn(AppSettings.MIN_PAGE_LIMIT, AppSettings.MAX_PAGE_LIMIT),
                allowGalleryImport = prefs[Keys.ALLOW_GALLERY_IMPORT] ?: true,
                scannerCleanupMode = ScannerCleanupMode.fromKey(prefs[Keys.SCANNER_CLEANUP_MODE]),
                themeMode = AppThemeMode.fromKey(prefs[Keys.THEME_MODE]),
                hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
                organizationModeEnabled = prefs[Keys.ORG_MODE_ENABLED] ?: false,
                organizationBoundToken = prefs[Keys.ORG_BOUND_TOKEN] ?: "",
                organizationLabel = prefs[Keys.ORG_LABEL] ?: "",
                organizationSupportContact = prefs[Keys.ORG_SUPPORT_CONTACT] ?: "",
                pinHash = prefs[Keys.PIN_HASH] ?: "",
                pinSalt = prefs[Keys.PIN_SALT] ?: "",
                appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
                failedPinAttempts = (prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0).coerceAtLeast(0),
                pinLockoutUntilMs = (prefs[Keys.PIN_LOCKOUT_UNTIL_MS] ?: 0L).coerceAtLeast(0L),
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
        context.scanKaroDataStore.edit {
            it[Keys.PIN_HASH] = hash
            it[Keys.PIN_SALT] = salt
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun clearPinCredentials() {
        context.scanKaroDataStore.edit {
            it.remove(Keys.PIN_HASH)
            it.remove(Keys.PIN_SALT)
            it[Keys.APP_LOCK_ENABLED] = false
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.scanKaroDataStore.edit {
            it[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun recordFailedPinAttempt(nowMs: Long = System.currentTimeMillis()): Long {
        var nextLockoutUntil = 0L
        context.scanKaroDataStore.edit { prefs ->
            val nextAttempts = (prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0) + 1
            val durationMs = PinLockManager.computeLockoutDurationMs(nextAttempts)
            nextLockoutUntil = if (durationMs > 0L) nowMs + durationMs else 0L
            prefs[Keys.FAILED_PIN_ATTEMPTS] = nextAttempts
            prefs[Keys.PIN_LOCKOUT_UNTIL_MS] = nextLockoutUntil
        }
        return nextLockoutUntil
    }

    suspend fun resetPinAttempts() {
        context.scanKaroDataStore.edit { prefs ->
            prefs[Keys.FAILED_PIN_ATTEMPTS] = 0
            prefs[Keys.PIN_LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun saveOrganizationActivation(
        boundToken: String,
        orgLabel: String,
        supportContact: String
    ) {
        context.scanKaroDataStore.edit {
            it[Keys.ORG_MODE_ENABLED] = true
            it[Keys.ORG_BOUND_TOKEN] = boundToken
            it[Keys.ORG_LABEL] = orgLabel
            it[Keys.ORG_SUPPORT_CONTACT] = supportContact
        }
    }

    suspend fun clearOrganizationActivation() {
        context.scanKaroDataStore.edit {
            it[Keys.ORG_MODE_ENABLED] = false
            it.remove(Keys.ORG_BOUND_TOKEN)
            it.remove(Keys.ORG_LABEL)
            it.remove(Keys.ORG_SUPPORT_CONTACT)
        }
    }
}
