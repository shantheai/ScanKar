package com.example.ui.home

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ads.AdManager
import com.example.data.local.entity.FolderEntity
import com.example.data.local.model.DocumentWithDetails
import com.example.data.repository.AppSettings
import com.example.data.repository.DocumentRepository
import com.example.data.repository.SettingsRepository
import com.example.scanner.DocumentScannerManager
import com.example.scanner.PlayServicesStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val documents: List<DocumentWithDetails> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val searchQuery: String = "",
    val selectedFolderId: Long? = null,
    val selectedDocumentIds: Set<Long> = emptySet(),
    val isImportingScan: Boolean = false,
    val isLaunchingScanner: Boolean = false,
    val playServicesError: PlayServicesStatus.Unavailable? = null,
    val showScannerFallbackDialog: Boolean = false,
    val settings: AppSettings = AppSettings()
) {
    val isMultiSelectMode: Boolean get() = selectedDocumentIds.isNotEmpty()
}

sealed interface HomeUiEvent {
    data class LaunchScanner(val intentSender: IntentSender) : HomeUiEvent
    data class OpenDocument(val documentId: Long) : HomeUiEvent
    data object ScanCanceled : HomeUiEvent
    data object ScanFailed : HomeUiEvent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val documentRepository: DocumentRepository,
    private val settingsRepository: SettingsRepository,
    private val scannerManager: DocumentScannerManager,
    private val adManager: AdManager
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val selectedFolderIdFlow = MutableStateFlow<Long?>(null)
    private val selectedDocumentIdsFlow = MutableStateFlow<Set<Long>>(emptySet())
    private val isImportingScanFlow = MutableStateFlow(false)
    private val isLaunchingScannerFlow = MutableStateFlow(false)
    private val playServicesErrorFlow = MutableStateFlow<PlayServicesStatus.Unavailable?>(null)
    private val showScannerFallbackDialogFlow = MutableStateFlow(false)

    private val _events = MutableSharedFlow<HomeUiEvent>()
    val events = _events.asSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val documentsFlow = combine(searchQueryFlow, selectedFolderIdFlow) { query, folderId ->
        query to folderId
    }.flatMapLatest { (query, folderId) ->
        documentRepository.observeDocuments(query = query, folderId = folderId)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        combine(documentsFlow, documentRepository.observeFolders(), settingsRepository.settingsFlow) { docs, folders, settings ->
            Triple(docs, folders, settings)
        },
        combine(searchQueryFlow, selectedFolderIdFlow, selectedDocumentIdsFlow) { query, folderId, selected ->
            Triple(query, folderId, selected)
        },
        combine(
            isImportingScanFlow,
            isLaunchingScannerFlow,
            playServicesErrorFlow,
            showScannerFallbackDialogFlow
        ) { importing, launching, gmsError, fallbackDialog ->
            ScannerUiFlags(importing, launching, gmsError, fallbackDialog)
        }
    ) { (docs, folders, settings), (query, folderId, selected), flags ->
        val validSelection = selected.intersect(docs.map { it.document.id }.toSet())
        HomeUiState(
            documents = docs,
            folders = folders,
            searchQuery = query,
            selectedFolderId = folderId,
            selectedDocumentIds = validSelection,
            isImportingScan = flags.isImporting,
            isLaunchingScanner = flags.isLaunching,
            playServicesError = flags.gmsError,
            showScannerFallbackDialog = flags.showFallbackDialog,
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    init {
        viewModelScope.launch {
            documentRepository.ensurePresetFoldersSeeded()
        }
        viewModelScope.launch {
            scannerManager.warmUpScannerModuleIfNeeded()
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQueryFlow.value = query
    }

    fun onSelectFolder(folderId: Long?) {
        selectedFolderIdFlow.value = folderId
        clearSelection()
    }

    fun onToggleSelection(documentId: Long) {
        selectedDocumentIdsFlow.update { current ->
            if (documentId in current) current - documentId else current + documentId
        }
    }

    fun onSelectAll() {
        val allIds = uiState.value.documents.map { it.document.id }.toSet()
        selectedDocumentIdsFlow.value = allIds
    }

    fun clearSelection() {
        selectedDocumentIdsFlow.value = emptySet()
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            documentRepository.createFolder(name)
        }
    }

    fun moveSelectedToFolder(targetFolderId: Long?) {
        val ids = selectedDocumentIdsFlow.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            documentRepository.moveDocumentsToFolder(ids, targetFolderId)
            clearSelection()
        }
    }

    fun deleteSelectedDocuments() {
        val ids = selectedDocumentIdsFlow.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            documentRepository.deleteDocuments(ids)
            clearSelection()
        }
    }

    fun requestScan(activity: Activity) {
        // Guard against double taps launching overlapping GmsDocumentScanningDelegateActivity instances
        if (isLaunchingScannerFlow.value || isImportingScanFlow.value) return

        when (val status = scannerManager.checkPlayServicesAvailability()) {
            is PlayServicesStatus.Unavailable -> {
                playServicesErrorFlow.value = status
                return
            }

            PlayServicesStatus.Available -> {
                if (!scannerManager.hasSufficientRamForScanner()) {
                    showScannerFallbackDialogFlow.value = true
                    return
                }
                val currentSettings = uiState.value.settings
                isLaunchingScannerFlow.value = true
                viewModelScope.launch {
                    try {
                        val intentSender = scannerManager.getStartScanIntentSender(
                            activity = activity,
                            allowGalleryImport = currentSettings.allowGalleryImport,
                            pageLimit = currentSettings.scanPageLimit
                        )
                        _events.emit(HomeUiEvent.LaunchScanner(intentSender))
                    } catch (_: Exception) {
                        isLaunchingScannerFlow.value = false
                        showScannerFallbackDialogFlow.value = true
                    }
                }
            }
        }
    }

    fun onScannerLaunchFailed() {
        isLaunchingScannerFlow.value = false
        showScannerFallbackDialogFlow.value = true
    }

    fun dismissPlayServicesDialog() {
        playServicesErrorFlow.value = null
    }

    fun dismissScannerFallbackDialog() {
        showScannerFallbackDialogFlow.value = false
    }

    fun resolvePlayServices(activity: Activity) {
        val error = playServicesErrorFlow.value ?: return
        playServicesErrorFlow.value = null
        scannerManager.showPlayServicesResolution(activity, error.errorCode)
    }

    fun onScannerActivityResult(resultCode: Int, data: Intent?, activity: Activity?) {
        isLaunchingScannerFlow.value = false

        if (resultCode == Activity.RESULT_CANCELED) {
            viewModelScope.launch {
                _events.emit(HomeUiEvent.ScanCanceled)
            }
            return
        }

        if (resultCode != Activity.RESULT_OK) {
            showScannerFallbackDialogFlow.value = true
            return
        }

        val payload = scannerManager.parseActivityResult(data)
        if (payload == null) {
            showScannerFallbackDialogFlow.value = true
            return
        }

        importPages(
            pageUris = payload.pageUris,
            pdfUri = payload.pdfUri,
            activity = activity
        )
    }

    /**
     * Zero-permission fallback gallery import via Android Photo Picker when users prefer
     * importing images directly or when Play Services scanner hits an upstream GMS error.
     */
    fun onGalleryPhotosPicked(uris: List<Uri>, activity: Activity?) {
        if (uris.isEmpty()) return
        val limit = uiState.value.settings.scanPageLimit
        importPages(
            pageUris = uris.take(limit),
            pdfUri = null,
            activity = activity
        )
    }

    private fun importPages(
        pageUris: List<Uri>,
        pdfUri: Uri?,
        activity: Activity?
    ) {
        val activeFolder = selectedFolderIdFlow.value
        val defaultOcrLang = uiState.value.settings.defaultOcrLanguage

        viewModelScope.launch {
            isImportingScanFlow.value = true
            try {
                val documentId = documentRepository.importScanResult(
                    pageUris = pageUris,
                    pdfUri = pdfUri,
                    defaultOcrLanguage = defaultOcrLang,
                    targetFolderId = activeFolder
                )
                if (documentId != null) {
                    adManager.onScanCompleted(activity)
                    _events.emit(HomeUiEvent.OpenDocument(documentId))
                } else {
                    _events.emit(HomeUiEvent.ScanFailed)
                }
            } catch (_: Exception) {
                _events.emit(HomeUiEvent.ScanFailed)
            } finally {
                isImportingScanFlow.value = false
            }
        }
    }

    private data class ScannerUiFlags(
        val isImporting: Boolean,
        val isLaunching: Boolean,
        val gmsError: PlayServicesStatus.Unavailable?,
        val showFallbackDialog: Boolean
    )
}
