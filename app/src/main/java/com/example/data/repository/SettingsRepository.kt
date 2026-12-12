package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import com.example.data.model.AppThemeMode
import com.example.data.model.OcrLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.scanKarDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "scankar_settings"
)

data class AppSettings(
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val defaultOcrLanguage: OcrLanguage = OcrLanguage.ENGLISH,
    val scanPageLimit: Int = DEFAULT_PAGE_LIMIT,
    val allowGalleryImport: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM
) {
    companion object {
        const val DEFAULT_PAGE_LIMIT = 10
        const val MIN_PAGE_LIMIT = 1
        const val MAX_PAGE_LIMIT = 20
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
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settingsFlow: Flow<AppSettings> = context.scanKarDataStore.data.map { prefs ->
        AppSettings(
            appLanguage = AppLanguage.fromTag(prefs[Keys.APP_LANGUAGE]),
            defaultOcrLanguage = OcrLanguage.fromKey(prefs[Keys.DEFAULT_OCR_LANGUAGE]),
            scanPageLimit = (prefs[Keys.SCAN_PAGE_LIMIT] ?: AppSettings.DEFAULT_PAGE_LIMIT)
                .coerceIn(AppSettings.MIN_PAGE_LIMIT, AppSettings.MAX_PAGE_LIMIT),
            allowGalleryImport = prefs[Keys.ALLOW_GALLERY_IMPORT] ?: true,
            themeMode = AppThemeMode.fromKey(prefs[Keys.THEME_MODE])
        )
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        context.scanKarDataStore.edit { it[Keys.APP_LANGUAGE] = language.tag }
    }

    suspend fun setDefaultOcrLanguage(language: OcrLanguage) {
        context.scanKarDataStore.edit { it[Keys.DEFAULT_OCR_LANGUAGE] = language.storageKey }
    }

    suspend fun setScanPageLimit(limit: Int) {
        val clamped = limit.coerceIn(AppSettings.MIN_PAGE_LIMIT, AppSettings.MAX_PAGE_LIMIT)
        context.scanKarDataStore.edit { it[Keys.SCAN_PAGE_LIMIT] = clamped }
    }

    suspend fun setAllowGalleryImport(allowed: Boolean) {
        context.scanKarDataStore.edit { it[Keys.ALLOW_GALLERY_IMPORT] = allowed }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.scanKarDataStore.edit { it[Keys.THEME_MODE] = mode.storageKey }
    }
}
