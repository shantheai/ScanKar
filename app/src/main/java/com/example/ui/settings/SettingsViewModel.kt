package com.example.ui.settings

import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AppLanguage
import com.example.data.model.AppLockGracePeriod
import com.example.data.model.AppThemeMode
import com.example.data.model.FilesViewMode
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.data.model.ScannerCleanupMode
import com.example.data.repository.AppSettings
import com.example.data.repository.DocumentRepository
import com.example.data.repository.SettingsRepository
import com.example.data.security.AppLockSessionManager
import com.example.data.security.AppPinVerifyResult
import com.example.data.security.BackupDuplicatePolicy
import com.example.data.security.BackupInspectOutcome
import com.example.data.security.BackupInspectionSummary
import com.example.data.security.BackupRestoreResult
import com.example.data.security.EncryptedBackupManager
import com.example.data.security.OrganizationUnlockManager
import com.example.data.security.OrganizationUnlockResult
import com.example.data.security.PinLockManager
import com.example.data.storage.FileStorageManager
import com.example.data.storage.StorageStats
import com.example.scanner.ExportFileResult
import com.example.scanner.PdfGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class PendingBackupRestore(
    val sourceUri: Uri,
    val password: String,
    val summary: BackupInspectionSummary,
    val requiresPinSetupForLockedDocs: Boolean = false
)

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val storageStats: StorageStats = StorageStats(0L, 0L),
    val documentCount: Int = 0,
    val hasLockedDocuments: Boolean = false,
    val lockedDocumentCount: Int = 0,
    val deviceFingerprint: String = "",
    val isClearingStorage: Boolean = false,
    val isBackupBusy: Boolean = false,
    val pendingBackupRestore: PendingBackupRestore? = null
)

sealed interface SettingsEvent {
    data class CacheCleared(val freedBytes: Long) : SettingsEvent
    data class HistoryCleared(val deletedCount: Int, val freedBytes: Long) : SettingsEvent
    data class OrganizationActivated(val orgLabel: String) : SettingsEvent
    data object OrganizationInvalidCode : SettingsEvent
    data object OrganizationDeactivated : SettingsEvent
    data class BackupCreated(val result: ExportFileResult) : SettingsEvent
    data class BackupRestored(
        val documentCount: Int,
        val folderCount: Int,
        val replacedCount: Int = 0,
        val skippedCount: Int = 0
    ) : SettingsEvent
    data object BackupWrongPassword : SettingsEvent
    data object BackupFailed : SettingsEvent
    data class PinRemovalBlockedByLockedDocs(val lockedCount: Int) : SettingsEvent
    data object PinRemoved : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val documentRepository: DocumentRepository,
    private val organizationUnlockManager: OrganizationUnlockManager,
    private val pinLockManager: PinLockManager,
    private val appLockSessionManager: AppLockSessionManager,
    private val encryptedBackupManager: EncryptedBackupManager,
    private val fileStorageManager: FileStorageManager,
    private val pdfGenerator: PdfGenerator
) : ViewModel() {

    private val _storageStats = MutableStateFlow(StorageStats(0L, 0L))
    private val _documentCount = MutableStateFlow(0)
    private val _lockedDocumentCount = MutableStateFlow(0)
    private val _isClearingStorage = MutableStateFlow(false)
    private val _isBackupBusy = MutableStateFlow(false)
    private val _pendingBackupRestore = MutableStateFlow<PendingBackupRestore?>(null)
    private val fingerprint = organizationUnlockManager.deviceFingerprint()

    private val _events = Channel<SettingsEvent>(Channel.BUFFERED)
    val events: Flow<SettingsEvent> = _events.receiveAsFlow()

    private val storageSummaryFlow = combine(
        _storageStats,
        _documentCount,
        _lockedDocumentCount
    ) { stats, count, lockedCount -> Triple(stats, count, lockedCount) }

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settingsFlow,
        storageSummaryFlow,
        _isClearingStorage,
        _isBackupBusy,
        _pendingBackupRestore
    ) { settings, (stats, count, lockedCount), clearing, backupBusy, pendingRestore ->
        SettingsUiState(
            settings = settings,
            storageStats = stats,
            documentCount = count,
            hasLockedDocuments = lockedCount > 0,
            lockedDocumentCount = lockedCount,
            deviceFingerprint = fingerprint,
            isClearingStorage = clearing,
            isBackupBusy = backupBusy,
            pendingBackupRestore = pendingRestore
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

    fun beginExternalIntentFlow() {
        appLockSessionManager.beginExternalIntentFlow()
    }

    fun endExternalIntentFlow() {
        appLockSessionManager.endExternalIntentFlow()
    }

    fun cancelExternalIntentFlow() {
        appLockSessionManager.cancelExternalIntentFlow()
    }

    suspend fun hasLockedDocumentsLive(): Boolean {
        val count = documentRepository.getLockedDocumentCount()
        _lockedDocumentCount.value = count
        return count > 0
    }

    suspend fun getLockedDocumentCountLive(): Int {
        val count = documentRepository.getLockedDocumentCount()
        _lockedDocumentCount.value = count
        return count
    }

    suspend fun remainingLockoutSeconds(): Long {
        return appLockSessionManager.remainingLockoutSeconds()
    }

    suspend fun onBiometricUnlockVerified(): Boolean {
        return appLockSessionManager.onBiometricUnlockVerified()
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _storageStats.value = documentRepository.computeStorageStats()
            _documentCount.value = documentRepository.getDocumentCount()
            _lockedDocumentCount.value = documentRepository.getLockedDocumentCount()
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

    fun setDefaultPdfPageSizeMode(mode: PdfPageSizeMode) {
        viewModelScope.launch {
            settingsRepository.setDefaultPdfPageSizeMode(mode)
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

    fun setPin(pin: String, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val creds = pinLockManager.createCredentialsAsync(pin)
            if (creds == null) {
                onComplete(false)
                return@launch
            }
            settingsRepository.savePinCredentials(creds.hash, creds.salt, pin.length)
            settingsRepository.resetPinAttempts()
            appLockSessionManager.unlockSession()
            onComplete(true)
        }
    }

    suspend fun verifyCurrentPinWithLockout(pin: String): AppPinVerifyResult {
        return appLockSessionManager.verifyPin(pin)
    }

    /**
     * SEC-03: Refuses to remove the App PIN while any locked document exists so vault protection
     * can never be silently disarmed.
     */
    fun removePin() {
        viewModelScope.launch {
            val lockedCount = documentRepository.getLockedDocumentCount()
            _lockedDocumentCount.value = lockedCount
            if (lockedCount > 0) {
                _events.send(SettingsEvent.PinRemovalBlockedByLockedDocs(lockedCount))
                return@launch
            }
            settingsRepository.clearPinCredentials()
            settingsRepository.resetPinAttempts()
            appLockSessionManager.lockSession()
            _events.send(SettingsEvent.PinRemoved)
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) appLockSessionManager.unlockSession()
            settingsRepository.setAppLockEnabled(enabled)
        }
    }

    fun setBiometricUnlockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBiometricUnlockEnabled(enabled)
        }
    }

    fun setScreenshotProtectionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setScreenshotProtectionEnabled(enabled)
        }
    }

    fun setAppLockGracePeriod(period: AppLockGracePeriod) {
        viewModelScope.launch {
            appLockSessionManager.updateGracePeriodMs(period.durationMs)
            settingsRepository.setAppLockGracePeriod(period)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            _isClearingStorage.value = true
            try {
                val freed = documentRepository.clearCache()
                refreshStorageStats()
                _events.send(SettingsEvent.CacheCleared(freed))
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
                _events.send(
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

    fun createEncryptedBackup(password: String) {
        if (password.length < EncryptedBackupManager.MIN_PASSWORD_LENGTH) {
            viewModelScope.launch { _events.send(SettingsEvent.BackupFailed) }
            return
        }
        viewModelScope.launch {
            _isBackupBusy.value = true
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.ENGLISH).format(Date())
            val displayName = "ScanKaro_Backup_$stamp.scankaro"
            val tempFile = fileStorageManager.createExportTempFile(displayName)
            try {
                val ok = encryptedBackupManager.createEncryptedBackup(password, tempFile)
                if (!ok) {
                    _events.send(SettingsEvent.BackupFailed)
                    return@launch
                }
                val saved = pdfGenerator.saveFileToDownloads(
                    sourceFile = tempFile,
                    displayName = displayName,
                    mimeType = "application/octet-stream"
                )
                if (saved != null) {
                    _events.send(SettingsEvent.BackupCreated(saved))
                } else {
                    _events.send(SettingsEvent.BackupFailed)
                }
            } finally {
                runCatching { tempFile.delete() }
                _isBackupBusy.value = false
            }
        }
    }

    fun restoreEncryptedBackup(sourceUri: Uri, password: String) {
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                when (val inspected = encryptedBackupManager.inspectEncryptedBackupFromUri(sourceUri, password)) {
                    is BackupInspectOutcome.Inspected -> {
                        val currentSettings = settingsRepository.settingsFlow.first()
                        val needsPinForLocked = inspected.summary.lockedDocumentCount > 0 &&
                            !currentSettings.hasPinConfigured
                        if (needsPinForLocked || inspected.summary.duplicateCount > 0) {
                            _pendingBackupRestore.value = PendingBackupRestore(
                                sourceUri = sourceUri,
                                password = password,
                                summary = inspected.summary,
                                requiresPinSetupForLockedDocs = needsPinForLocked
                            )
                        } else {
                            executeBackupRestore(sourceUri, password, BackupDuplicatePolicy.SKIP)
                        }
                    }

                    BackupInspectOutcome.WrongPasswordOrCorrupt -> {
                        _events.send(SettingsEvent.BackupWrongPassword)
                    }

                    BackupInspectOutcome.Failed -> {
                        _events.send(SettingsEvent.BackupFailed)
                    }
                }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    /**
     * SEC-03: Saves a new PIN before restoring an archive containing locked documents onto a
     * PIN-less device, then proceeds seamlessly to conflict resolution or restore execution.
     */
    fun confirmPinAndContinueBackupRestore(pin: String, onComplete: (Boolean) -> Unit = {}) {
        val pending = _pendingBackupRestore.value ?: run {
            onComplete(false)
            return
        }
        viewModelScope.launch {
            val creds = pinLockManager.createCredentialsAsync(pin)
            if (creds == null) {
                onComplete(false)
                return@launch
            }
            val saved = settingsRepository.savePinCredentials(creds.hash, creds.salt, pin.length)
            if (!saved) {
                onComplete(false)
                return@launch
            }
            settingsRepository.resetPinAttempts()
            appLockSessionManager.unlockSession()
            onComplete(true)
            if (pending.summary.duplicateCount > 0) {
                _pendingBackupRestore.value = pending.copy(requiresPinSetupForLockedDocs = false)
            } else {
                _pendingBackupRestore.value = null
                _isBackupBusy.value = true
                try {
                    executeBackupRestore(pending.sourceUri, pending.password, BackupDuplicatePolicy.SKIP)
                } finally {
                    _isBackupBusy.value = false
                }
            }
        }
    }

    fun confirmBackupRestore(policy: BackupDuplicatePolicy) {
        val pending = _pendingBackupRestore.value ?: return
        _pendingBackupRestore.value = null
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                executeBackupRestore(pending.sourceUri, pending.password, policy)
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun dismissPendingBackupRestore() {
        _pendingBackupRestore.value = null
    }

    private suspend fun executeBackupRestore(
        sourceUri: Uri,
        password: String,
        policy: BackupDuplicatePolicy
    ) {
        when (val result = encryptedBackupManager.restoreEncryptedBackupFromUri(sourceUri, password, policy)) {
            is BackupRestoreResult.Restored -> {
                refreshStorageStats()
                _events.send(
                    SettingsEvent.BackupRestored(
                        documentCount = result.documentCount,
                        folderCount = result.folderCount,
                        replacedCount = result.replacedCount,
                        skippedCount = result.skippedCount
                    )
                )
            }

            BackupRestoreResult.WrongPasswordOrCorrupt -> {
                _events.send(SettingsEvent.BackupWrongPassword)
            }

            BackupRestoreResult.Failed -> {
                _events.send(SettingsEvent.BackupFailed)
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
                    _events.send(SettingsEvent.OrganizationActivated(result.profile.orgLabel))
                }

                OrganizationUnlockResult.InvalidCode -> {
                    _events.send(SettingsEvent.OrganizationInvalidCode)
                }
            }
        }
    }

    fun deactivateOrganizationMode() {
        viewModelScope.launch {
            settingsRepository.clearOrganizationActivation()
            _events.send(SettingsEvent.OrganizationDeactivated)
        }
    }
}
