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
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.SettingsRepository
import com.example.ocr.OcrEngine
import com.example.ocr.OcrResult
import com.example.ocr.StructureEngine
import com.example.scanner.BarcodeScanResult
import com.example.scanner.BarcodeScannerEngine
import com.example.scanner.DocumentScannerManager
import com.example.scanner.ExportFileResult
import com.example.scanner.ScannedPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class HomeUiState(
    val homeSearchQuery: String = "",
    val searchQuery: String = "",
    val selectedFolderId: Long? = null,
    val activeFilter: LibraryFilter = LibraryFilter.ALL,
    val sortOrder: LibrarySort = LibrarySort.RECENT,
    val folders: List<FolderEntity> = emptyList(),
    val documents: List<DocumentWithDetails> = emptyList(),
    val totalDocumentCount: Int = 0,
    val hasMoreDocuments: Boolean = false,
    val recentDocuments: List<DocumentWithDetails> = emptyList(),
    val verifiedThumbnails: Map<Long, String?> = emptyMap(),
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
    BARCODE_SCAN_FAILED,
    EXPORT_FAILED
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val toolsRepository: DocumentToolsRepository,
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
    private val _libraryPageLimit = MutableStateFlow(PAGE_SIZE)
    private val _selectedIds = MutableStateFlow<Set<Long>>(
        savedStateHandle.get<LongArray>(KEY_SELECTED_IDS)?.toSet() ?: emptySet()
    )
    private val _pendingDeleteIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _isImportingScan = MutableStateFlow(false)
    private val _isScanningBarcode = MutableStateFlow(false)
    private val _barcodeResults = MutableStateFlow<List<BarcodeDetection>?>(null)

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = _events.receiveAsFlow()

    private var pendingDeleteJobs = mutableMapOf<Long, Job>()

    val settingsFlow: StateFlow<AppSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    private val debouncedFilesQuery = _searchQuery.debounce(150L)
    private val debouncedHomeQuery = _homeSearchQuery.debounce(150L)

    // UX-02: Paginated Library window when browsing; full-table indexed FTS when searching.
    private val libraryQuerySpecFlow = combine(
        debouncedFilesQuery,
        _selectedFolderId,
        _activeFilter,
        _sortOrder,
        _libraryPageLimit
    ) { query, folderId, filter, sort, limit ->
        LibraryQuerySpec(query.trim(), folderId, filter, sort, limit)
    }

    private val libraryWindowFlow = libraryQuerySpecFlow.flatMapLatest { spec ->
        val docType = when (spec.filter) {
            LibraryFilter.TABLES -> DocumentType.TABLE.name
            LibraryFilter.TEXT -> DocumentType.TEXT.name
            else -> null
        }
        val onlyStarred = spec.filter == LibraryFilter.STARRED
        val minUpdatedAt = if (spec.filter == LibraryFilter.THIS_WEEK) {
            System.currentTimeMillis() - SEVEN_DAYS_MS
        } else {
            0L
        }
        val sortKey = when (spec.sort) {
            LibrarySort.RECENT -> "RECENT"
            LibrarySort.NAME -> "NAME"
            LibrarySort.PAGES -> "PAGES"
        }
        if (spec.query.isEmpty()) {
            combine(
                documentRepository.observeDocumentsWindow(
                    query = "",
                    folderId = spec.folderId,
                    docType = docType,
                    onlyStarred = onlyStarred,
                    minUpdatedAt = minUpdatedAt,
                    sortKey = sortKey,
                    limit = spec.limit
                ),
                documentRepository.observeMatchingDocumentCount(
                    folderId = spec.folderId,
                    docType = docType,
                    onlyStarred = onlyStarred,
                    minUpdatedAt = minUpdatedAt
                )
            ) { windowDocs, totalCount ->
                RawLibraryWindow(
                    documents = windowDocs,
                    totalCount = totalCount,
                    hasMore = windowDocs.size < totalCount
                )
            }
        } else {
            documentRepository.observeDocuments(query = spec.query, folderId = spec.folderId).map { docs ->
                val filtered = when (spec.filter) {
                    LibraryFilter.ALL -> docs
                    LibraryFilter.TABLES -> docs.filter { it.document.parsedDocType() == DocumentType.TABLE }
                    LibraryFilter.TEXT -> docs.filter { it.document.parsedDocType() == DocumentType.TEXT }
                    LibraryFilter.STARRED -> docs.filter { it.document.isStarred }
                    LibraryFilter.THIS_WEEK -> docs.filter { it.document.updatedAt >= minUpdatedAt }
                }
                val sorted = when (spec.sort) {
                    LibrarySort.RECENT -> filtered.sortedByDescending { it.document.updatedAt }
                    LibrarySort.NAME -> filtered.sortedBy { it.document.title.lowercase() }
                    LibrarySort.PAGES -> filtered.sortedByDescending { it.document.pageCount }
                }
                RawLibraryWindow(
                    documents = sorted,
                    totalCount = sorted.size,
                    hasMore = false
                )
            }
        }
    }

    private val filteredLibraryWindowFlow = combine(
        libraryWindowFlow,
        _pendingDeleteIds
    ) { window, hiddenIds ->
        val visible = if (hiddenIds.isEmpty()) {
            window.documents
        } else {
            window.documents.filter { it.document.id !in hiddenIds }
        }
        val adjustedTotal = (window.totalCount - hiddenIds.count { id ->
            window.documents.any { it.document.id == id }
        }).coerceAtLeast(0)
        RawLibraryWindow(
            documents = visible,
            totalCount = adjustedTotal,
            hasMore = window.hasMore
        )
    }

    // UX-02: Home recents use a LIMIT-bounded Room query when not searching, and indexed FTS when searching.
    private val homeRecentsFlow = combine(
        debouncedHomeQuery.flatMapLatest { query ->
            if (query.isBlank()) {
                documentRepository.observeRecentDocuments(limit = HOME_RECENT_FETCH_LIMIT)
            } else {
                documentRepository.observeDocuments(query = query, folderId = null)
            }
        },
        _pendingDeleteIds
    ) { docs, hiddenIds ->
        docs.filter { it.document.id !in hiddenIds }.take(HOME_RECENT_DISPLAY_LIMIT)
    }

    // UX-02: Probe thumbnail existence strictly off the main thread on Dispatchers.IO.
    private val documentsAndThumbsFlow = combine(
        filteredLibraryWindowFlow,
        homeRecentsFlow
    ) { libraryWindow, recents ->
        libraryWindow to recents
    }.map { (libraryWindow, recents) ->
        val verifiedThumbs = HashMap<Long, String?>(libraryWindow.documents.size + recents.size)
        for (item in libraryWindow.documents) {
            val doc = item.document
            if (!doc.isLocked) {
                verifiedThumbs[doc.id] = doc.thumbnailPath?.takeIf { path -> File(path).exists() }
            }
        }
        for (item in recents) {
            val doc = item.document
            if (!doc.isLocked && !verifiedThumbs.containsKey(doc.id)) {
                verifiedThumbs[doc.id] = doc.thumbnailPath?.takeIf { path -> File(path).exists() }
            }
        }
        DocumentsBundle(
            libraryWindow = libraryWindow,
            recentDocuments = recents,
            verifiedThumbnails = verifiedThumbs
        )
    }.flowOn(Dispatchers.IO)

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
        documentsAndThumbsFlow,
        auxStateFlow
    ) { base, bundle, aux ->
        HomeUiState(
            homeSearchQuery = base.homeQuery,
            searchQuery = base.filesQuery,
            selectedFolderId = base.folderId,
            activeFilter = base.filter,
            sortOrder = base.sort,
            folders = base.folders,
            documents = bundle.libraryWindow.documents,
            totalDocumentCount = bundle.libraryWindow.totalCount,
            hasMoreDocuments = bundle.libraryWindow.hasMore,
            recentDocuments = bundle.recentDocuments,
            verifiedThumbnails = bundle.verifiedThumbnails,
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
            _libraryPageLimit.value = PAGE_SIZE
            clearSelection()
        }
    }

    fun onSelectFolder(folderId: Long?) {
        _selectedFolderId.value = folderId
        savedStateHandle[KEY_FOLDER_ID] = folderId ?: -1L
        _libraryPageLimit.value = PAGE_SIZE
        clearSelection()
    }

    fun onSelectFilter(filter: LibraryFilter) {
        if (_activeFilter.value != filter) {
            _activeFilter.value = filter
            savedStateHandle[KEY_FILTER] = filter.name
            _libraryPageLimit.value = PAGE_SIZE
            clearSelection()
        }
    }

    fun onSelectSort(sort: LibrarySort) {
        _sortOrder.value = sort
        savedStateHandle[KEY_SORT] = sort.name
        _libraryPageLimit.value = PAGE_SIZE
    }

    fun loadMoreDocuments() {
        _libraryPageLimit.value += PAGE_SIZE
    }

    fun toggleLightDarkTheme(currentlyDark: Boolean) {
        viewModelScope.launch {
            val next = if (currentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK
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
                _events.send(HomeEvent.ShowMessage(HomeMessageKey.FOLDER_CREATED, name.trim()))
            }
        }
    }

    fun moveSelectedDocumentsToFolder(folderId: Long?) {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            documentRepository.moveDocumentsToFolder(ids, folderId)
            clearSelection()
            _events.send(HomeEvent.ShowMessage(HomeMessageKey.DOCUMENTS_MOVED))
        }
    }

    fun renameDocument(documentId: Long, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            documentRepository.renameDocument(documentId, cleaned)
            clearSelection()
            _events.send(HomeEvent.ShowMessage(HomeMessageKey.DOCUMENT_RENAMED))
        }
    }

    fun deleteSelectedDocuments() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            documentRepository.deleteDocuments(ids)
            clearSelection()
            _events.send(HomeEvent.ShowMessage(HomeMessageKey.DOCUMENTS_DELETED))
        }
    }

    fun scheduleSwipeDelete(documentId: Long, title: String) {
        _pendingDeleteIds.value = _pendingDeleteIds.value + documentId
        pendingDeleteJobs[documentId]?.cancel()
        pendingDeleteJobs[documentId] = viewModelScope.launch {
            _events.send(HomeEvent.ShowUndoDelete(documentId, title))
            // Matches SnackbarDuration.Long (10s) so Undo stays actionable for the entire snackbar lifetime.
            delay(10_500L)
            if (documentId in _pendingDeleteIds.value) {
                documentRepository.deleteDocuments(listOf(documentId))
                _pendingDeleteIds.value = _pendingDeleteIds.value - documentId
                pendingDeleteJobs.remove(documentId)
            }
        }
    }

    fun commitPendingDelete(documentId: Long) {
        if (documentId !in _pendingDeleteIds.value) return
        pendingDeleteJobs.remove(documentId)?.cancel()
        viewModelScope.launch {
            if (documentId in _pendingDeleteIds.value) {
                documentRepository.deleteDocuments(listOf(documentId))
                _pendingDeleteIds.value = _pendingDeleteIds.value - documentId
            }
        }
    }

    fun undoSwipeDelete(documentId: Long) {
        pendingDeleteJobs.remove(documentId)?.cancel()
        _pendingDeleteIds.value = _pendingDeleteIds.value - documentId
    }

    override fun onCleared() {
        val remaining = _pendingDeleteIds.value.toList()
        pendingDeleteJobs.values.forEach { it.cancel() }
        pendingDeleteJobs.clear()
        if (remaining.isNotEmpty()) {
            _pendingDeleteIds.value = emptySet()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { documentRepository.deleteDocuments(remaining) }
            }
        }
        super.onCleared()
    }

    fun importScannedPayload(payload: ScannedPayload) {
        viewModelScope.launch {
            _isImportingScan.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = if (payload.pageUris.isEmpty() && payload.pdfUri != null) {
                    toolsRepository.importPdfDocument(
                        pdfUri = payload.pdfUri,
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        targetFolderId = _selectedFolderId.value
                    )
                } else {
                    documentRepository.importScanResult(
                        pageUris = payload.pageUris,
                        pdfUri = payload.pdfUri,
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        targetFolderId = _selectedFolderId.value
                    )
                }
                if (docId != null) {
                    analyzeFirstPageInBackground(docId, settings)
                    _events.send(HomeEvent.ShowMessage(HomeMessageKey.SCAN_IMPORTED))
                    _events.send(HomeEvent.OpenDocument(docId))
                } else {
                    _events.send(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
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
                    _events.send(HomeEvent.ShowMessage(HomeMessageKey.ID_CARD_CREATED))
                    _events.send(HomeEvent.OpenDocument(docId))
                } else {
                    _events.send(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(HomeEvent.ShowMessage(HomeMessageKey.SCAN_FAILED))
            } finally {
                _isImportingScan.value = false
            }
        }
    }

    fun scanBarcodeFromUri(uri: Uri) {
        viewModelScope.launch {
            _isScanningBarcode.value = true
            try {
                when (val result = barcodeScannerEngine.scanUri(uri)) {
                    is BarcodeScanResult.Success -> {
                        if (result.detections.isEmpty()) {
                            _events.send(HomeEvent.ShowMessage(HomeMessageKey.NO_BARCODE_FOUND))
                        } else {
                            _barcodeResults.value = result.detections
                        }
                    }
                    is BarcodeScanResult.Error -> {
                        _events.send(HomeEvent.ShowMessage(HomeMessageKey.BARCODE_SCAN_FAILED))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(HomeEvent.ShowMessage(HomeMessageKey.BARCODE_SCAN_FAILED))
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

    private data class LibraryQuerySpec(
        val query: String,
        val folderId: Long?,
        val filter: LibraryFilter,
        val sort: LibrarySort,
        val limit: Int
    )

    private data class RawLibraryWindow(
        val documents: List<DocumentWithDetails>,
        val totalCount: Int,
        val hasMore: Boolean
    )

    private data class DocumentsBundle(
        val libraryWindow: RawLibraryWindow,
        val recentDocuments: List<DocumentWithDetails>,
        val verifiedThumbnails: Map<Long, String?>
    )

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
        private const val PAGE_SIZE = 40
        private const val HOME_RECENT_DISPLAY_LIMIT = 8
        private const val HOME_RECENT_FETCH_LIMIT = 12
        private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
        private const val KEY_HOME_SEARCH = "home_search"
        private const val KEY_FILES_SEARCH = "files_search"
        private const val KEY_FOLDER_ID = "selected_folder_id"
        private const val KEY_FILTER = "active_filter"
        private const val KEY_SORT = "sort_order"
        private const val KEY_SELECTED_IDS = "selected_doc_ids"
    }
}
