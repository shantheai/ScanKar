package com.example.ui.home

import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.entity.FolderEntity
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.AppLanguage
import com.example.data.model.AppThemeMode
import com.example.data.model.BarcodeDetection
import com.example.data.model.DocumentType
import com.example.data.model.FilesViewMode
import com.example.data.model.LibraryFilter
import com.example.data.model.LibrarySort
import com.example.data.repository.AppSettings
import com.example.data.repository.DocumentRepository
import com.example.data.repository.SettingsRepository
import com.example.ocr.OcrEngine
import com.example.ocr.OcrResult
import com.example.ocr.StructureEngine
import com.example.scanner.BarcodeScannerEngine
import com.example.scanner.DocumentScannerManager
import com.example.scanner.ExportFileResult
import com.example.scanner.PlayServicesStatus
import com.example.scanner.ScannedPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val homeSearchQuery: String = "",
    val searchQuery: String = "",
    val selectedFolderId: Long? = null,
    val activeFilter: LibraryFilter = LibraryFilter.ALL,
    val sortOrder: LibrarySort = LibrarySort.RECENT,
    val folders: List<FolderEntity> = emptyList(),
    val documents: List<DocumentWithDetails> = emptyList(),
    val recentDocuments: List<DocumentWithDetails> = emptyList(),
    val selectedDocumentIds: Set<Long> = emptySet(),
    val isImportingScan: Boolean = false,
    val isScanningBarcode: Boolean = false,
    val barcodeResults: List<BarcodeDetection>? = null,
    val settings: AppSettings = AppSettings()
) {
    val isSelectionMode: Boolean get() = selectedDocumentIds.isNotEmpty()
}

sealed interface HomeEvent {
    data class OpenDocument(val documentId: Long) : HomeEvent
    data class ShowMessage(val messageKey: HomeMessageKey, val detail: String = "") : HomeEvent
    data class ShowUndoDelete(val documentId: Long, val title: String) : HomeEvent
    data class ExportReady(val result: ExportFileResult) : HomeEvent
}

enum class HomeMessageKey {
    SCAN_IMPORTED,
    ID_CARD_CREATED,
    SCAN_FAILED,
    DOCUMENTS_DELETED,
    DOCUMENTS_MOVED,
    DOCUMENT_RENAMED,
    FOLDER_CREATED,
    NO_BARCODE_FOUND,
    EXPORT_FAILED
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val settingsRepository: SettingsRepository,
    val scannerManager: DocumentScannerManager,
    private val ocrEngine: OcrEngine,
    private val structureEngine: StructureEngine,
    private val barcodeScannerEngine: BarcodeScannerEngine
) : ViewModel() {

    private val _homeSearchQuery = MutableStateFlow(savedStateHandle.get<String>(KEY_HOME_SEARCH).orEmpty())
    private val _searchQuery = MutableStateFlow(savedStateHandle.get<String>(KEY_FILES_SEARCH).orEmpty())
    private val _selectedFolderId = MutableStateFlow<Long?>(savedStateHandle.get<Long>(KEY_FOLDER_ID)?.takeIf { it >= 0L })
    private val _activeFilter = MutableStateFlow(
        savedStateHandle.get<String>(KEY_FILTER)?.let { runCatching { LibraryFilter.valueOf(it) }.getOrNull() }
            ?: LibraryFilter.ALL
    )
    private val _sortOrder = MutableStateFlow(
        savedStateHandle.get<String>(KEY_SORT)?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() }
            ?: LibrarySort.RECENT
    )
    private val _selectedIds = MutableStateFlow<Set<Long>>(
        savedStateHandle.get<LongArray>(KEY_SELECTED_IDS)?.toSet() ?: emptySet()
    )
    private val _pendingDeleteIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _isImportingScan = MutableStateFlow(false)
    private val _isScanningBarcode = MutableStateFlow(false)
    private val _barcodeResults = MutableStateFlow<List<BarcodeDetection>?>(null)

    private val _events = MutableSharedFlow<HomeEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<HomeEvent> = _events.asSharedFlow()

    private var pendingDeleteJobs = mutableMapOf<Long, Job>()

    val settingsFlow: StateFlow<AppSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    private val debouncedFilesQuery = _searchQuery.debounce(150L)
    private val debouncedHomeQuery = _homeSearchQuery.debounce(150L)

    // Files tab query (respects folder + filter + sort)
    private val rawDocumentsFlow = combine(
        debouncedFilesQuery,
        _selectedFolderId
    ) { query, folderId ->
        query to folderId
    }.flatMapLatest { (query, folderId) ->
        documentRepository.observeDocuments(query = query, folderId = folderId)
    }

    // Home tab search (decoupled from Files tab folder & filter selections)
    private val homeRecentsFlow = debouncedHomeQuery.flatMapLatest { query ->
        documentRepository.observeDocuments(query = query, folderId = null)
    }

    private val filterAndSortFlow = combine(
        rawDocumentsFlow,
        _activeFilter,
        _sortOrder,
        _pendingDeleteIds
    ) { docs, filter, sort, hiddenIds ->
        val visible = docs.filter { it.document.id !in hiddenIds }
        val weekCutoff = System.currentTimeMillis() - SEVEN_DAYS_MS
        val filtered = when (filter) {
            LibraryFilter.ALL -> visible
            LibraryFilter.TABLES -> visible.filter { it.document.parsedDocType() == DocumentType.TABLE }
            LibraryFilter.TEXT -> visible.filter { it.document.parsedDocType() == DocumentType.TEXT }
            LibraryFilter.STARRED -> visible.filter { it.document.isStarred }
            LibraryFilter.THIS_WEEK -> visible.filter { it.document.updatedAt >= weekCutoff }
        }
        when (sort) {
            LibrarySort.RECENT -> filtered.sortedByDescending { it.document.updatedAt }
            LibrarySort.NAME -> filtered.sortedBy { it.document.title.lowercase() }
            LibrarySort.PAGES -> filtered.sortedByDescending { it.document.pageCount }
        }
    }

    private val queryAndFolderFlow = combine(
        _homeSearchQuery,
        _searchQuery,
        _selectedFolderId,
        _activeFilter,
        _sortOrder
    ) { homeQuery, filesQuery, folderId, filter, sort ->
        QueryState(homeQuery, filesQuery, folderId, filter, sort)
    }

    private val baseStateFlow = combine(
        queryAndFolderFlow,
        documentRepository.observeFolders()
    ) { q, folders ->
        BaseState(q.homeQuery, q.filesQuery, q.folderId, q.filter, q.sort, folders)
    }

    private val auxStateFlow = combine(
        _selectedIds,
        _isImportingScan,
        _isScanningBarcode,
        _barcodeResults,
        settingsFlow
    ) { selected, importing, scanningQr, qrResults, settings ->
        AuxState(selected, importing, scanningQr, qrResults, settings)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        baseStateFlow,
        filterAndSortFlow,
        homeRecentsFlow,
        _pendingDeleteIds,
        auxStateFlow
    ) { base, filteredDocs, homeDocs, hiddenIds, aux ->
        val recent = homeDocs
            .filter { it.document.id !in hiddenIds }
            .take(8)
        HomeUiState(
            homeSearchQuery = base.homeQuery,
            searchQuery = base.filesQuery,
            selectedFolderId = base.folderId,
            activeFilter = base.filter,
            sortOrder = base.sort,
            folders = base.folders,
            documents = filteredDocs,
            recentDocuments = recent,
            selectedDocumentIds = aux.selectedIds,
            isImportingScan = aux.importing,
            isScanningBarcode = aux.scanningQr,
            barcodeResults = aux.qrResults,
            settings = aux.settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    init {
        viewModelScope.launch {
            documentRepository.ensurePresetFoldersSeeded()
            scannerManager.warmUpScannerModuleIfNeeded()
        }
    }

    fun checkPlayServices(): PlayServicesStatus = scannerManager.checkPlayServicesAvailability()

    fun hasSufficientRamForScanner(): Boolean = scannerManager.hasSufficientRamForScanner()

    fun onHomeSearchQueryChange(query: String) {
        if (_homeSearchQuery.value != query) {
            _homeSearchQuery.value = query
            savedStateHandle[KEY_HOME_SEARCH] = query
            clearSelection()
        }
    }

    fun onSearchQueryChange(query: String) {
        if (_searchQuery.value != query) {
            _searchQuery.value = query
            savedStateHandle[KEY_FILES_SEARCH] = query
            clearSelection()
        }
    }

    fun onSelectFolder(folderId: Long?) {
        _selectedFolderId.value = folderId
        savedStateHandle[KEY_FOLDER_ID] = folderId ?: -1L
        clearSelection()
    }

    fun onSelectFilter(filter: LibraryFilter) {
        if (_activeFilter.value != filter) {
            _activeFilter.value = filter
            savedStateHandle[KEY_FILTER] = filter.name
            clearSelection()
        }
    }

    fun onSelectSort(sort: LibrarySort) {
        _sortOrder.value = sort
        savedStateHandle[KEY_SORT] = sort.name
    }

    fun toggleLightDarkTheme() {
        viewModelScope.launch {
            val current = settingsRepository.settingsFlow.first().themeMode
            val next = if (current == AppThemeMode.DARK) AppThemeMode.LIGHT else AppThemeMode.DARK
            settingsRepository.setThemeMode(next)
        }
    }

    fun toggleFilesViewMode() {
        viewModelScope.launch {
            val current = settingsRepository.settingsFlow.first().filesViewMode
            val next = if (current == FilesViewMode.LIST) FilesViewMode.GRID else FilesViewMode.LIST
            settingsRepository.setFilesViewMode(next)
        }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch {
            // Persist to DataStore BEFORE applying AppCompat locale change to avoid race on recreate
            settingsRepository.setAppLanguage(language)
            val locales = when (language) {
                AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
                AppLanguage.ENGLISH -> LocaleListCompat.forLanguageTags("en")
                AppLanguage.HINDI -> LocaleListCompat.forLanguageTags("hi")
            }
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            settingsRepository.setHasCompletedOnboarding(true)
        }
    }

    fun toggleStar(documentId: Long, currentlyStarred: Boolean) {
        viewModelScope.launch {
            documentRepository.toggleStar(documentId, !currentlyStarred)
        }
    }

    private fun updateSelection(next: Set<Long>) {
        _selectedIds.value = next
        savedStateHandle[KEY_SELECTED_IDS] = next.toLongArray()
    }

    fun toggleSelection(documentId: Long) {
        val current = _selectedIds.value
        updateSelection(if (documentId in current) current - documentId else current + documentId)
    }

    fun toggleSelectAll(visibleIds: List<Long>) {
        if (visibleIds.isEmpty()) {
            clearSelection()
            return
        }
        val visibleSet = visibleIds.toSet()
        val allAlreadySelected = visibleSet.all { it in _selectedIds.value }
        updateSelection(if (allAlreadySelected) emptySet() else visibleSet)
    }

    fun clearSelection() {
        updateSelection(emptySet())
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            val id = documentRepository.createFolder(name)
            if (id != null) {
                _events.emit(HomeEvent.ShowMessage(HomeMessageKey.FOLDER_CREATED, name.trim()))
            }
        }
    }

    fun moveSelectedDocumentsToFolder(folderId: Long?) {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            documentRepository.moveDocumentsToFolder(ids, folderId)
            clearSelection()
            _events.emit(HomeEvent.ShowMessage(HomeMessageKey.DOCUMENTS_MOVED))
        }
    }

    fun renameDocument(documentId: Long, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            documentRepository.renameDocument(documentId, cleaned)
            clearSelection()
            _events.emit(HomeEvent.ShowMessage(HomeMessageKey.DOCUMENT_RENAMED))
        }
    }

    fun deleteSelectedDocuments() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            documentRepository.deleteDocuments(ids)
            clearSelection()
            _events.emit(HomeEvent.ShowMessage(HomeMessageKey.DOCUMENTS_DELETED))
        }
    }

    fun scheduleSwipeDelete(documentId: Long, title: String) {
        _pendingDeleteIds.value = _pendingDeleteIds.value + documentId
        pendingDeleteJobs[documentId]?.cancel()
        pendingDeleteJobs[documentId] = viewModelScope.launch {
            _events.emit(HomeEvent.ShowUndoDelete(documentId, title))
            delay(4_500L)
            if (documentId in _pendingDeleteIds.value) {
                documentRepository.deleteDocuments(listOf(documentId))
                _pendingDeleteIds.value = _pendingDeleteIds.value - documentId
                pendingDeleteJobs.remove(documentId)
            }
        }
    }

    fun undoSwipeDelete(documentId: Long) {
        pendingDeleteJobs.remove(documentId)?.cancel()
        _pendingDeleteIds.value = _pendingDeleteIds.value - documentId
    }

    fun importScannedPayload(payload: ScannedPayload) {
        viewModelScope.launch {
            _isImportingScan.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = documentRepository.importScanResult(
                    pageUris = payload.pageUris,
                    pdfUri = payload.pdfUri,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    targetFolderId = _selectedFolderId.value
                )
                if (docId != null) {
                    analyzeFirstPageInBackground(docId, settings)
                    _events.emit(HomeEvent.ShowMessage(HomeMessageKey.SCAN_IMPORTED))
                    _events.emit(HomeEvent.OpenDocument(docId))
                } else {
                    _events.emit(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
            } finally {
                _isImportingScan.value = false
            }
        }
    }

    fun importGalleryUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val settings = settingsRepository.settingsFlow.first()
            if (!settings.allowGalleryImport) return@launch
            importScannedPayload(
                ScannedPayload(
                    pageUris = uris.take(settings.scanPageLimit.coerceAtLeast(1)),
                    pdfUri = null
                )
            )
        }
    }

    fun createIdCardDocument(frontUri: Uri, backUri: Uri, title: String?) {
        viewModelScope.launch {
            _isImportingScan.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = documentRepository.createIdCardDocument(
                    frontUri = frontUri,
                    backUri = backUri,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    customTitle = title
                )
                if (docId != null) {
                    _events.emit(HomeEvent.ShowMessage(HomeMessageKey.ID_CARD_CREATED))
                    _events.emit(HomeEvent.OpenDocument(docId))
                } else {
                    _events.emit(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
            } finally {
                _isImportingScan.value = false
            }
        }
    }

    fun scanBarcodeFromUri(uri: Uri) {
        viewModelScope.launch {
            _isScanningBarcode.value = true
            try {
                val detections = barcodeScannerEngine.scanUri(uri)
                if (detections.isEmpty()) {
                    _events.emit(HomeEvent.ShowMessage(HomeMessageKey.NO_BARCODE_FOUND))
                } else {
                    _barcodeResults.value = detections
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(HomeEvent.ShowMessage(HomeMessageKey.NO_BARCODE_FOUND))
            } finally {
                _isScanningBarcode.value = false
            }
        }
    }

    fun dismissBarcodeResults() {
        _barcodeResults.value = null
    }

    private fun analyzeFirstPageInBackground(documentId: Long, settings: AppSettings) {
        viewModelScope.launch {
            try {
                val details = documentRepository.getDocumentSnapshot(documentId) ?: return@launch
                val firstPage = details.orderedPages.firstOrNull() ?: return@launch
                val ocrResult = ocrEngine.recognize(firstPage.imagePath, settings.defaultOcrLanguage)
                if (ocrResult is OcrResult.Success) {
                    documentRepository.savePageOcrText(
                        documentId = documentId,
                        pageId = firstPage.id,
                        extractedText = ocrResult.text,
                        blocks = ocrResult.blocks,
                        imageWidth = ocrResult.imageWidth.takeIf { it > 0 },
                        imageHeight = ocrResult.imageHeight.takeIf { it > 0 }
                    )
                    val analysis = structureEngine.analyze(
                        blocks = ocrResult.blocks,
                        organizationMode = settings.organizationModeEnabled
                    )
                    documentRepository.saveDocumentStructure(
                        documentId = documentId,
                        docType = analysis.documentType,
                        table = analysis.table
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Non-fatal background enrichment; user can always re-run OCR in the Studio.
            }
        }
    }

    private data class QueryState(
        val homeQuery: String,
        val filesQuery: String,
        val folderId: Long?,
        val filter: LibraryFilter,
        val sort: LibrarySort
    )

    private data class BaseState(
        val homeQuery: String,
        val filesQuery: String,
        val folderId: Long?,
        val filter: LibraryFilter,
        val sort: LibrarySort,
        val folders: List<FolderEntity>
    )

    private data class AuxState(
        val selectedIds: Set<Long>,
        val importing: Boolean,
        val scanningQr: Boolean,
        val qrResults: List<BarcodeDetection>?,
        val settings: AppSettings
    )

    companion object {
        private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
        private const val KEY_HOME_SEARCH = "home_search"
        private const val KEY_FILES_SEARCH = "files_search"
        private const val KEY_FOLDER_ID = "selected_folder_id"
        private const val KEY_FILTER = "active_filter"
        private const val KEY_SORT = "sort_order"
        private const val KEY_SELECTED_IDS = "selected_doc_ids"
    }
}
