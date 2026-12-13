package com.example.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AppLanguage
import com.example.data.model.AppThemeMode
import com.example.data.model.FilesViewMode
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfQuality
import com.example.data.model.ScannerCleanupMode
import com.example.data.repository.AppSettings
import com.example.data.repository.DocumentRepository
import com.example.data.repository.SettingsRepository
import com.example.data.security.AppLockSessionManager
import com.example.data.security.AppPinVerifyResult
import com.example.data.security.OrganizationUnlockManager
import com.example.data.security.OrganizationUnlockResult
import com.example.data.security.PinLockManager
import com.example.data.storage.StorageStats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val storageStats: StorageStats = StorageStats(0L, 0L),
    val documentCount: Int = 0,
    val deviceFingerprint: String = "",
    val isClearingStorage: Boolean = false
)

sealed interface SettingsEvent {
    data class CacheCleared(val freedBytes: Long) : SettingsEvent
    data class HistoryCleared(val deletedCount: Int, val freedBytes: Long) : SettingsEvent
    data class OrganizationActivated(val orgLabel: String) : SettingsEvent
    data object OrganizationInvalidCode : SettingsEvent
    data object OrganizationDeactivated : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val documentRepository: DocumentRepository,
    private val organizationUnlockManager: OrganizationUnlockManager,
    private val pinLockManager: PinLockManager,
    private val appLockSessionManager: AppLockSessionManager
) : ViewModel() {

    private val _storageStats = MutableStateFlow(StorageStats(0L, 0L))
    private val _documentCount = MutableStateFlow(0)
    private val _isClearingStorage = MutableStateFlow(false)
    private val fingerprint = organizationUnlockManager.deviceFingerprint()

    private val _events = MutableSharedFlow<SettingsEvent>()
    val events: SharedFlow<SettingsEvent> = _events.asSharedFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settingsFlow,
        _storageStats,
        _documentCount,
        _isClearingStorage
    ) { settings, stats, count, clearing ->
        SettingsUiState(
            settings = settings,
            storageStats = stats,
            documentCount = count,
            deviceFingerprint = fingerprint,
            isClearingStorage = clearing
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(deviceFingerprint = fingerprint)
    )

    init {
        refreshStorageStats()
        verifyDeviceBoundOrganization()
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _storageStats.value = documentRepository.computeStorageStats()
            _documentCount.value = documentRepository.getDocumentCount()
        }
    }

    private fun verifyDeviceBoundOrganization() {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                if (settings.organizationModeEnabled &&
                    !organizationUnlockManager.isBoundTokenValidForDevice(settings.organizationBoundToken)
                ) {
                    settingsRepository.clearOrganizationActivation()
                }
            }
        }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsRepository.setAppLanguage(language)
            val locales = when (language) {
                AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
                AppLanguage.ENGLISH -> LocaleListCompat.forLanguageTags("en")
                AppLanguage.HINDI -> LocaleListCompat.forLanguageTags("hi")
            }
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }

    fun setDefaultOcrLanguage(language: OcrLanguage) {
        viewModelScope.launch {
            settingsRepository.setDefaultOcrLanguage(language)
        }
    }

    fun setScanPageLimit(limit: Int) {
        viewModelScope.launch {
            settingsRepository.setScanPageLimit(limit)
        }
    }

    fun setAllowGalleryImport(allowed: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAllowGalleryImport(allowed)
        }
    }

    fun setScannerCleanupMode(mode: ScannerCleanupMode) {
        viewModelScope.launch {
            settingsRepository.setScannerCleanupMode(mode)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setDefaultPdfQuality(quality: PdfQuality) {
        viewModelScope.launch {
            settingsRepository.setDefaultPdfQuality(quality)
        }
    }

    fun setDefaultSearchablePdf(searchable: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDefaultSearchablePdf(searchable)
        }
    }

    fun setFilesViewMode(mode: FilesViewMode) {
        viewModelScope.launch {
            settingsRepository.setFilesViewMode(mode)
        }
    }

    fun setPin(pin: String): Boolean {
        val creds = pinLockManager.createCredentials(pin) ?: return false
        viewModelScope.launch {
            settingsRepository.savePinCredentials(creds.hash, creds.salt)
            settingsRepository.resetPinAttempts()
            appLockSessionManager.unlockSession()
        }
        return true
    }

    suspend fun verifyCurrentPinWithLockout(pin: String): AppPinVerifyResult {
        return appLockSessionManager.verifyPin(pin)
    }

    fun removePin() {
        viewModelScope.launch {
            settingsRepository.clearPinCredentials()
            settingsRepository.resetPinAttempts()
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) appLockSessionManager.unlockSession()
            settingsRepository.setAppLockEnabled(enabled)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            _isClearingStorage.value = true
            try {
                val freed = documentRepository.clearCache()
                refreshStorageStats()
                _events.emit(SettingsEvent.CacheCleared(freed))
            } finally {
                _isClearingStorage.value = false
            }
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            _isClearingStorage.value = true
            try {
                val result = documentRepository.clearAllHistory()
                refreshStorageStats()
                _events.emit(
                    SettingsEvent.HistoryCleared(
                        deletedCount = result.deletedDocumentCount,
                        freedBytes = result.freedBytes
                    )
                )
            } finally {
                _isClearingStorage.value = false
            }
        }
    }

    fun submitOrganizationCode(code: String) {
        viewModelScope.launch {
            when (val result = organizationUnlockManager.validateAndBind(code)) {
                is OrganizationUnlockResult.Activated -> {
                    settingsRepository.saveOrganizationActivation(
                        boundToken = result.profile.boundToken,
                        orgLabel = result.profile.orgLabel,
                        supportContact = result.profile.supportContact
                    )
                    _events.emit(SettingsEvent.OrganizationActivated(result.profile.orgLabel))
                }

                OrganizationUnlockResult.InvalidCode -> {
                    _events.emit(SettingsEvent.OrganizationInvalidCode)
                }
            }
        }
    }

    fun deactivateOrganizationMode() {
        viewModelScope.launch {
            settingsRepository.clearOrganizationActivation()
            _events.emit(SettingsEvent.OrganizationDeactivated)
        }
    }
}
