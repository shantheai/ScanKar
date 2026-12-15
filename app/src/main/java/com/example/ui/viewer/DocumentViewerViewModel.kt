package com.example.ui.viewer

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.example.data.local.entity.FolderEntity
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.BarcodeDetection
import com.example.data.model.DocumentType
import com.example.data.model.ExportFormat
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.data.model.TableData
import com.example.data.repository.AppSettings
import com.example.data.repository.DocumentOcrProgress
import com.example.data.repository.DocumentOcrRunResult
import com.example.data.repository.DocumentRepository
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.SettingsRepository
import com.example.data.security.AppLockSessionManager
import com.example.data.security.AppPinVerifyResult
import com.example.ocr.OcrEngine
import com.example.ocr.OcrResult
import com.example.ocr.StructureEngine
import com.example.scanner.BarcodeScanResult
import com.example.scanner.BarcodeScannerEngine
import com.example.scanner.ExportFileResult
import com.example.scanner.SmartNameGenerator
import com.example.ui.navigation.DocumentViewerRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

enum class StudioTab {
    PAGES,
    TABLE,
    TEXT
}

sealed interface ExportSheetStatus {
    data object Idle : ExportSheetStatus
    data object Exporting : ExportSheetStatus
    data class Saved(val result: ExportFileResult) : ExportSheetStatus
    data object Failed : ExportSheetStatus
}

data class DocumentViewerUiState(
    val documentDetails: DocumentWithDetails? = null,
    val folders: List<FolderEntity> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val activeTab: StudioTab = StudioTab.PAGES,
    val isLoading: Boolean = true,
    val hasLoadedDocument: Boolean = false,
    val isRunningOcr: Boolean = false,
    val ocrProgress: DocumentOcrProgress? = null,
    val isMutatingPage: Boolean = false,
    val isExporting: Boolean = false,
    val exportSheetStatus: ExportSheetStatus = ExportSheetStatus.Idle,
    val ocrLanguage: OcrLanguage = OcrLanguage.AUTO,
    val editableTable: TableData? = null,
    val tableDirty: Boolean = false,
    val canUndoTable: Boolean = false,
    val canRedoTable: Boolean = false,
    val highlightedColumn: Int? = null,
    val editableBlocks: List<OcrBlockData> = emptyList(),
    val textDirty: Boolean = false,
    val findInDocumentQuery: String = "",
    val barcodeResults: List<BarcodeDetection>? = null,
    val imageVersionCounter: Int = 0
) {
    val isLowOcrConfidence: Boolean
        get() {
            if (editableBlocks.isEmpty()) return false
            val combined = editableBlocks.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            return OcrEngine.isLowConfidenceBlocks(combined, editableBlocks)
        }

    val suggestedExportName: String
        get() = SmartNameGenerator.suggestName(
            documentTitle = documentDetails?.document?.title,
            docType = documentDetails?.document?.parsedDocType() ?: DocumentType.DOCUMENT,
            folderName = documentDetails?.folder?.name,
            timestampMillis = documentDetails?.document?.updatedAt ?: System.currentTimeMillis(),
            ocrText = documentDetails?.orderedPages
                ?.map { it.extractedText.trim() }
                ?.filter { it.isNotEmpty() }
                ?.joinToString("\n")
                .orEmpty()
        )
}

sealed interface ViewerEvent {
    data object DocumentDeleted : ViewerEvent
    data class ExportSaved(val result: ExportFileResult) : ViewerEvent
    data class QuickShareReady(val result: ExportFileResult, val preferWhatsApp: Boolean) : ViewerEvent
    data class ShowMessage(val key: ViewerMessageKey, val detail: String = "") : ViewerEvent
}

enum class ViewerMessageKey {
    OCR_SUCCESS,
    OCR_EMPTY,
    OCR_ERROR,
    OCR_CANCELLED,
    TABLE_SAVED,
    TEXT_SAVED,
    PAGE_ROTATED,
    PAGE_DELETED,
    PAGES_REORDERED,
    PAGES_ADDED,
    EXPORT_FAILED,
    SHARE_FAILED,
    NO_BARCODE_FOUND,
    BARCODE_SCAN_FAILED,
    DOCUMENT_RENAMED,
    SMART_RENAMED,
    SMART_RENAME_NO_OCR,
    TAGS_SAVED,
    DOCUMENT_MOVED
}

@HiltViewModel
class DocumentViewerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val documentToolsRepository: DocumentToolsRepository,
    settingsRepository: SettingsRepository,
    private val appLockSessionManager: AppLockSessionManager,
    private val ocrEngine: OcrEngine,
    private val structureEngine: StructureEngine,
    private val barcodeScannerEngine: BarcodeScannerEngine
) : ViewModel() {

    private val route = savedStateHandle.toRoute<DocumentViewerRoute>()
    val documentId: Long = route.documentId
    val openReorderOnStart: Boolean = route.openReorderOnStart

    private val _hasLoadedDocument = MutableStateFlow(false)
    private val _activeTab = MutableStateFlow(
        when (route.initialTab) {
            1 -> StudioTab.TEXT
            2 -> StudioTab.TABLE
            else -> StudioTab.PAGES
        }
    )
    private val _isRunningOcr = MutableStateFlow(false)
    private val _ocrProgress = MutableStateFlow<DocumentOcrProgress?>(null)
    @Volatile
    private var activeOcrJob: Job? = null
    private val _isMutatingPage = MutableStateFlow(false)
    private val _isExporting = MutableStateFlow(false)
    private val _exportSheetStatus = MutableStateFlow<ExportSheetStatus>(ExportSheetStatus.Idle)
    private val _selectedOcrLanguage = MutableStateFlow<OcrLanguage?>(null)
    private val _editableTable = MutableStateFlow<TableData?>(null)
    private val _tableDirty = MutableStateFlow(false)
    private val _tableUndoStack = MutableStateFlow<List<TableData>>(emptyList())
    private val _tableRedoStack = MutableStateFlow<List<TableData>>(emptyList())
    private val _highlightedColumn = MutableStateFlow<Int?>(null)
    private val _editableBlocks = MutableStateFlow<List<OcrBlockData>>(emptyList())
    private val _textDirty = MutableStateFlow(false)
    private val _findQuery = MutableStateFlow("")
    private val _barcodeResults = MutableStateFlow<List<BarcodeDetection>?>(null)
    private val _imageVersionCounter = MutableStateFlow(0)

    private var syncedTableSource: String? = null
    private var syncedBlocksSignature: String = ""

    private val _events = Channel<ViewerEvent>(Channel.BUFFERED)
    val events: Flow<ViewerEvent> = _events.receiveAsFlow()

    private val docFlow = documentRepository.observeDocument(documentId)
    private val foldersFlow = documentRepository.observeFolders()
    private val settingsFlow = settingsRepository.settingsFlow

    init {
        viewModelScope.launch {
            docFlow.collect { details ->
                _hasLoadedDocument.value = true
                if (details != null) {
                    if (!_tableDirty.value && details.document.tableJson != syncedTableSource) {
                        syncedTableSource = details.document.tableJson
                        _editableTable.value = documentRepository.decodeTable(details.document.tableJson)
                    }
                    val blockSig = details.orderedPages.joinToString("|") {
                        "${it.id}:${it.updatedAt}:${it.extractedText.length}"
                    }
                    if (!_textDirty.value && blockSig != syncedBlocksSignature) {
                        syncedBlocksSignature = blockSig
                        _editableBlocks.value = extractBlocksFromDocument(details)
                    }
                }
            }
        }
    }

    val unlockedDocumentIds: StateFlow<Set<Long>> = appLockSessionManager.unlockedDocumentIds

    suspend fun verifyDocumentPin(pin: String): AppPinVerifyResult =
        appLockSessionManager.verifyPin(pin)

    fun isInitiallyUnlocked(): Boolean = appLockSessionManager.isDocumentUnlocked(documentId)

    suspend fun remainingLockoutSeconds(): Long = appLockSessionManager.remainingLockoutSeconds()

    suspend fun onBiometricUnlockVerified(): Boolean {
        val ok = appLockSessionManager.onBiometricUnlockVerified()
        if (ok) appLockSessionManager.markDocumentUnlocked(documentId)
        return ok
    }

    fun markDocumentUnlocked() {
        appLockSessionManager.markDocumentUnlocked(documentId)
    }

    fun setViewingLockedDocument(viewing: Boolean) {
        appLockSessionManager.setViewingLockedDocument(viewing)
    }

    fun beginExternalIntentFlow() {
        appLockSessionManager.beginExternalIntentFlow()
    }

    fun endExternalIntentFlow() {
        appLockSessionManager.endExternalIntentFlow()
    }

    private val busyFlow = combine(
        _activeTab,
        combine(_isRunningOcr, _ocrProgress) { ocr, prog -> ocr to prog },
        _isMutatingPage,
        combine(_isExporting, _exportSheetStatus) { exporting, status -> exporting to status },
        _selectedOcrLanguage
    ) { tab, (ocr, ocrProg), mutating, (exporting, status), lang ->
        BusyState(tab, ocr, ocrProg, mutating, exporting, status, lang)
    }

    private val tableEditorFlow = combine(
        _editableTable,
        _tableDirty,
        _tableUndoStack,
        _tableRedoStack,
        _highlightedColumn
    ) { table, dirty, undo, redo, col ->
        TableEditorState(table, dirty, undo.isNotEmpty(), redo.isNotEmpty(), col)
    }

    private val textEditorFlow = combine(
        _editableBlocks,
        _textDirty,
        _findQuery,
        _barcodeResults,
        _imageVersionCounter
    ) { blocks, dirty, find, barcodes, imgVersion ->
        TextEditorState(blocks, dirty, find, barcodes, imgVersion)
    }

    val uiState: StateFlow<DocumentViewerUiState> = combine(
        combine(docFlow, _hasLoadedDocument) { details, loaded -> details to loaded },
        foldersFlow,
        settingsFlow,
        busyFlow,
        combine(tableEditorFlow, textEditorFlow) { t, txt -> t to txt }
    ) { (details, hasLoaded), folders, settings, busy, (tableState, textState) ->
        val resolvedLang = busy.selectedOcrLang
            ?: details?.document?.ocrLanguage?.let { OcrLanguage.fromKey(it) }
            ?: settings.defaultOcrLanguage

        DocumentViewerUiState(
            documentDetails = details,
            folders = folders,
            settings = settings,
            activeTab = busy.tab,
            isLoading = !hasLoaded,
            hasLoadedDocument = hasLoaded,
            isRunningOcr = busy.isRunningOcr,
            ocrProgress = busy.ocrProgress,
            isMutatingPage = busy.isMutatingPage,
            isExporting = busy.isExporting,
            exportSheetStatus = busy.exportSheetStatus,
            ocrLanguage = resolvedLang,
            editableTable = tableState.table,
            tableDirty = tableState.dirty,
            canUndoTable = tableState.canUndo,
            canRedoTable = tableState.canRedo,
            highlightedColumn = tableState.highlightedCol,
            editableBlocks = textState.blocks,
            textDirty = textState.dirty,
            findInDocumentQuery = textState.findQuery,
            barcodeResults = textState.barcodes,
            imageVersionCounter = textState.imgVersion
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DocumentViewerUiState()
    )

    private fun extractBlocksFromDocument(details: DocumentWithDetails): List<OcrBlockData> {
        val list = mutableListOf<OcrBlockData>()
        details.orderedPages.forEachIndexed { pageIdx, page ->
            val decoded = documentRepository.decodeBlocks(page.ocrBlocksJson)
            if (decoded.isNotEmpty()) {
                decoded.forEach { b -> list.add(b.copy(pageIndex = pageIdx)) }
            } else if (page.extractedText.isNotBlank()) {
                page.extractedText.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEachIndexed { lineIdx, line ->
                        list.add(
                            OcrBlockData(
                                id = "p${page.id}_l$lineIdx",
                                text = line,
                                pageIndex = pageIdx
                            )
                        )
                    }
            }
        }
        return list
    }

    fun selectTab(tab: StudioTab) {
        _activeTab.value = tab
    }

    fun selectOcrLanguage(language: OcrLanguage) {
        _selectedOcrLanguage.value = language
        viewModelScope.launch {
            documentRepository.updateDocumentOcrLanguage(documentId, language)
        }
    }

    fun toggleStar() {
        val doc = uiState.value.documentDetails?.document ?: return
        viewModelScope.launch {
            documentRepository.toggleStar(doc.id, !doc.isStarred)
        }
    }

    fun cancelOcr() {
        val job = activeOcrJob
        if (job != null && job.isActive) {
            job.cancel()
            viewModelScope.launch {
                _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.OCR_CANCELLED))
            }
        }
    }

    fun retryOcrWithLanguage(language: OcrLanguage, pageIndex: Int) {
        if (_isRunningOcr.value) return
        _selectedOcrLanguage.value = language
        viewModelScope.launch {
            documentRepository.updateDocumentOcrLanguage(documentId, language)
        }
        runOcrOnPage(pageIndex, overrideLanguage = language)
    }

    fun runOcrOnAllPages(overrideLanguage: OcrLanguage? = null) {
        val details = uiState.value.documentDetails ?: return
        if (details.orderedPages.isEmpty() || _isRunningOcr.value) return
        val lang = overrideLanguage ?: uiState.value.ocrLanguage
        val orgMode = uiState.value.settings.organizationModeEnabled

        val job = viewModelScope.launch {
            _isRunningOcr.value = true
            _ocrProgress.value = DocumentOcrProgress(currentPage = 1, totalPages = details.orderedPages.size)
            try {
                when (
                    val res = documentToolsRepository.runDocumentOcr(
                        documentId = documentId,
                        ocrLanguage = lang,
                        organizationMode = orgMode,
                        onlyMissingPages = false,
                        onProgress = { progress -> _ocrProgress.value = progress }
                    )
                ) {
                    is DocumentOcrRunResult.Success -> {
                        _tableDirty.value = false
                        _tableUndoStack.value = emptyList()
                        _tableRedoStack.value = emptyList()
                        _textDirty.value = false
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.OCR_SUCCESS))
                    }
                    DocumentOcrRunResult.Empty -> {
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.OCR_EMPTY))
                    }
                    is DocumentOcrRunResult.Error -> {
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.OCR_ERROR, res.message))
                    }
                }
            } finally {
                _ocrProgress.value = null
                _isRunningOcr.value = false
                if (activeOcrJob === coroutineContext[Job]) {
                    activeOcrJob = null
                }
            }
        }
        activeOcrJob = job
    }

    fun runOcrOnPage(pageIndex: Int, overrideLanguage: OcrLanguage? = null) {
        val details = uiState.value.documentDetails ?: return
        val pages = details.orderedPages
        if (pages.size > 1) {
            runOcrOnAllPages(overrideLanguage = overrideLanguage)
            return
        }
        val page = pages.getOrNull(pageIndex) ?: pages.firstOrNull() ?: return
        val lang = overrideLanguage ?: uiState.value.ocrLanguage
        val orgMode = uiState.value.settings.organizationModeEnabled

        val job = viewModelScope.launch {
            _isRunningOcr.value = true
            _ocrProgress.value = DocumentOcrProgress(currentPage = 1, totalPages = 1)
            try {
                when (val result = ocrEngine.recognize(page.imagePath, lang)) {
                    is OcrResult.Success -> {
                        documentRepository.savePageOcrText(
                            documentId = documentId,
                            pageId = page.id,
                            extractedText = result.text,
                            blocks = result.blocks,
                            imageWidth = result.imageWidth.takeIf { it > 0 },
                            imageHeight = result.imageHeight.takeIf { it > 0 }
                        )
                        val refreshed = documentRepository.getDocumentSnapshot(documentId)
                        val multiPageBlocks = refreshed?.orderedPages
                            ?.map { p -> documentRepository.decodeBlocks(p.ocrBlocksJson) }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty()
                        val analysis = if (multiPageBlocks.size > 1) {
                            structureEngine.analyzeMultiPage(
                                pagesBlocks = multiPageBlocks,
                                organizationMode = orgMode
                            )
                        } else {
                            structureEngine.analyze(
                                blocks = result.blocks,
                                organizationMode = orgMode
                            )
                        }
                        if (analysis.table != null) {
                            _tableDirty.value = false
                            _tableUndoStack.value = emptyList()
                            _tableRedoStack.value = emptyList()
                            documentRepository.saveDocumentStructure(
                                documentId = documentId,
                                docType = analysis.documentType,
                                table = analysis.table
                            )
                        } else if (details.document.parsedDocType() == DocumentType.DOCUMENT) {
                            documentRepository.saveDocumentStructure(
                                documentId = documentId,
                                docType = DocumentType.TEXT,
                                table = null
                            )
                        }
                        _textDirty.value = false
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.OCR_SUCCESS))
                    }

                    OcrResult.Empty -> {
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.OCR_EMPTY))
                    }

                    is OcrResult.Error -> {
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.OCR_ERROR, result.message))
                    }
                }
            } finally {
                _ocrProgress.value = null
                _isRunningOcr.value = false
                if (activeOcrJob === coroutineContext[Job]) {
                    activeOcrJob = null
                }
            }
        }
        activeOcrJob = job
    }

    fun convertCurrentTextToTable() {
        val combined = _editableBlocks.value.joinToString("\n") { it.text }.trim()
        val built = structureEngine.buildTableFromPlainText(combined) ?: return
        pushTableMutation(built)
        saveTableChanges()
    }

    // --- S3 Table Editor mutations with full Undo/Redo ---

    private fun pushTableMutation(next: TableData) {
        val prev = _editableTable.value
        if (prev != null) {
            _tableUndoStack.value = (_tableUndoStack.value + prev).takeLast(30)
        }
        _tableRedoStack.value = emptyList()
        _editableTable.value = next.normalized()
        _tableDirty.value = true
    }

    fun highlightColumn(colIndex: Int?) {
        _highlightedColumn.value = if (_highlightedColumn.value == colIndex) null else colIndex
    }

    fun updateHeaderCell(colIndex: Int, newValue: String) {
        val current = _editableTable.value?.normalized() ?: return
        if (colIndex !in current.headers.indices) return
        val updatedHeaders = current.headers.toMutableList().apply { this[colIndex] = newValue }
        pushTableMutation(current.copy(headers = updatedHeaders))
    }

    fun updateBodyCell(rowIndex: Int, colIndex: Int, newValue: String) {
        val current = _editableTable.value?.normalized() ?: return
        if (rowIndex !in current.rows.indices || colIndex !in 0 until current.columnCount) return
        val updatedRows = current.rows.mapIndexed { r, row ->
            if (r == rowIndex) row.toMutableList().apply { this[colIndex] = newValue } else row
        }
        pushTableMutation(current.copy(rows = updatedRows))
    }

    fun addTableRow() {
        val current = _editableTable.value?.normalized() ?: return
        val blankRow = List(current.columnCount) { "" }
        pushTableMutation(current.copy(rows = current.rows + listOf(blankRow)))
    }

    fun deleteTableRow(rowIndex: Int) {
        val current = _editableTable.value?.normalized() ?: return
        if (rowIndex !in current.rows.indices) return
        val updated = current.rows.filterIndexed { idx, _ -> idx != rowIndex }
        pushTableMutation(current.copy(rows = updated))
    }

    fun mergeRowWithNext(rowIndex: Int) {
        val current = _editableTable.value?.normalized() ?: return
        if (rowIndex < 0 || rowIndex + 1 >= current.rows.size) return
        val a = current.rows[rowIndex]
        val b = current.rows[rowIndex + 1]
        val merged = (0 until current.columnCount).map { col ->
            listOf(a[col].trim(), b[col].trim()).filter { it.isNotEmpty() }.joinToString(" ")
        }
        val updated = current.rows.toMutableList().apply {
            this[rowIndex] = merged
            removeAt(rowIndex + 1)
        }
        pushTableMutation(current.copy(rows = updated))
    }

    fun addTableColumn(columnPrefix: String) {
        val current = _editableTable.value?.normalized() ?: return
        val newHeaders = current.headers + "$columnPrefix ${current.columnCount + 1}"
        val newRows = current.rows.map { it + "" }
        pushTableMutation(current.copy(headers = newHeaders, rows = newRows))
    }

    fun deleteTableColumn(colIndex: Int) {
        val current = _editableTable.value?.normalized() ?: return
        if (current.columnCount <= 1 || colIndex !in current.headers.indices) return
        val newHeaders = current.headers.filterIndexed { idx, _ -> idx != colIndex }
        val newRows = current.rows.map { row -> row.filterIndexed { idx, _ -> idx != colIndex } }
        _highlightedColumn.value = null
        pushTableMutation(current.copy(headers = newHeaders, rows = newRows))
    }

    fun mergeColumnWithNext(colIndex: Int) {
        val current = _editableTable.value?.normalized() ?: return
        if (colIndex < 0 || colIndex + 1 >= current.columnCount) return
        val mergedHeader = listOf(current.headers[colIndex].trim(), current.headers[colIndex + 1].trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val newHeaders = current.headers.toMutableList().apply {
            this[colIndex] = mergedHeader
            removeAt(colIndex + 1)
        }
        val newRows = current.rows.map { row ->
            val mergedCell = listOf(row[colIndex].trim(), row[colIndex + 1].trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            row.toMutableList().apply {
                this[colIndex] = mergedCell
                removeAt(colIndex + 1)
            }
        }
        _highlightedColumn.value = null
        pushTableMutation(current.copy(headers = newHeaders, rows = newRows))
    }

    fun undoTableEdit() {
        val undoList = _tableUndoStack.value
        val current = _editableTable.value ?: return
        if (undoList.isEmpty()) return
        val previous = undoList.last()
        _tableUndoStack.value = undoList.dropLast(1)
        _tableRedoStack.value = (_tableRedoStack.value + current).takeLast(30)
        _editableTable.value = previous
        _tableDirty.value = true
    }

    fun redoTableEdit() {
        val redoList = _tableRedoStack.value
        val current = _editableTable.value ?: return
        if (redoList.isEmpty()) return
        val next = redoList.last()
        _tableRedoStack.value = redoList.dropLast(1)
        _tableUndoStack.value = (_tableUndoStack.value + current).takeLast(30)
        _editableTable.value = next
        _tableDirty.value = true
    }

    fun saveTableChanges() {
        val table = _editableTable.value ?: return
        viewModelScope.launch {
            documentRepository.saveDocumentStructure(
                documentId = documentId,
                docType = DocumentType.TABLE,
                table = table.normalized()
            )
            _tableDirty.value = false
            _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.TABLE_SAVED))
        }
    }

    // --- S4 Block Text Editor ---

    fun updateFindQuery(query: String) {
        _findQuery.value = query
    }

    fun updateBlockText(blockId: String, newText: String) {
        _editableBlocks.value = _editableBlocks.value.map { block ->
            if (block.id == blockId) block.copy(text = newText) else block
        }
        _textDirty.value = true
    }

    fun addTextBlock(pageIndex: Int = 0, initialText: String = "") {
        val pageCount = uiState.value.documentDetails?.orderedPages?.size ?: 1
        val safePageIndex = pageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        val newBlock = OcrBlockData(
            id = "usr_${UUID.randomUUID().toString().take(8)}",
            text = initialText,
            pageIndex = safePageIndex
        )
        _editableBlocks.value = _editableBlocks.value + newBlock
        _textDirty.value = true
    }

    fun deleteTextBlock(blockId: String) {
        _editableBlocks.value = _editableBlocks.value.filterNot { it.id == blockId }
        _textDirty.value = true
    }

    private suspend fun persistTextBlocksInternal() {
        val details = documentRepository.getDocumentSnapshot(documentId)
            ?: uiState.value.documentDetails
            ?: return
        val pages = details.orderedPages
        if (pages.isEmpty()) return
        val allBlocks = _editableBlocks.value

        pages.forEachIndexed { idx, page ->
            val pageBlocks = if (pages.size == 1) {
                allBlocks
            } else {
                allBlocks.filter { it.pageIndex == idx }
            }
            val combined = pageBlocks.map { it.text.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            documentRepository.savePageOcrText(
                documentId = documentId,
                pageId = page.id,
                extractedText = combined,
                blocks = pageBlocks
            )
        }
        _textDirty.value = false
    }

    private suspend fun flushPendingEdits() {
        if (_tableDirty.value) {
            _editableTable.value?.let {
                documentRepository.saveDocumentStructure(documentId, DocumentType.TABLE, it.normalized())
                _tableDirty.value = false
            }
        }
        if (_textDirty.value) {
            persistTextBlocksInternal()
        }
    }

    fun saveAllPendingEdits(onComplete: () -> Unit) {
        viewModelScope.launch {
            try {
                flushPendingEdits()
            } catch (e: CancellationException) {
                throw e
            } finally {
                onComplete()
            }
        }
    }

    fun saveTextBlocks() {
        viewModelScope.launch {
            persistTextBlocksInternal()
            _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.TEXT_SAVED))
        }
    }

    // --- Page Editing & Barcode Detection ---

    fun scanBarcodesOnPage(pageIndex: Int) {
        val page = uiState.value.documentDetails?.orderedPages?.getOrNull(pageIndex) ?: return
        viewModelScope.launch {
            when (val result = barcodeScannerEngine.scanImageFile(File(page.imagePath))) {
                is BarcodeScanResult.Success -> {
                    if (result.detections.isEmpty()) {
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.NO_BARCODE_FOUND))
                    } else {
                        _barcodeResults.value = result.detections
                    }
                }
                is BarcodeScanResult.Error -> {
                    _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.BARCODE_SCAN_FAILED))
                }
            }
        }
    }

    fun dismissBarcodeResults() {
        _barcodeResults.value = null
    }

    fun rotatePage(pageId: Long) {
        viewModelScope.launch {
            _isMutatingPage.value = true
            try {
                val ok = documentRepository.rotatePage(documentId, pageId)
                if (ok) {
                    _imageVersionCounter.value += 1
                    _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.PAGE_ROTATED))
                }
            } finally {
                _isMutatingPage.value = false
            }
        }
    }

    fun deletePage(pageId: Long) {
        viewModelScope.launch {
            _isMutatingPage.value = true
            try {
                when (documentRepository.deletePage(documentId, pageId)) {
                    com.example.data.repository.DeletePageResult.DOCUMENT_DELETED -> {
                        _events.send(ViewerEvent.DocumentDeleted)
                    }
                    com.example.data.repository.DeletePageResult.PAGE_DELETED -> {
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.PAGE_DELETED))
                    }
                    com.example.data.repository.DeletePageResult.FAILED -> {
                        _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.EXPORT_FAILED))
                    }
                }
            } finally {
                _isMutatingPage.value = false
            }
        }
    }

    fun reorderPages(orderedPageIds: List<Long>) {
        viewModelScope.launch {
            _isMutatingPage.value = true
            try {
                documentRepository.reorderPages(documentId, orderedPageIds)
                _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.PAGES_REORDERED))
            } finally {
                _isMutatingPage.value = false
            }
        }
    }

    fun appendPages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val settings = uiState.value.settings
        if (!settings.allowGalleryImport) return
        val currentCount = uiState.value.documentDetails?.orderedPages?.size ?: 0
        val remaining = (settings.scanPageLimit - currentCount).coerceAtLeast(0)
        val allowedUris = if (remaining > 0) uris.take(remaining) else emptyList()
        if (allowedUris.isEmpty()) return
        viewModelScope.launch {
            _isMutatingPage.value = true
            try {
                val added = documentRepository.appendPagesToDocument(documentId, allowedUris)
                if (added > 0) {
                    _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.PAGES_ADDED, added.toString()))
                }
            } finally {
                _isMutatingPage.value = false
            }
        }
    }

    // --- Document metadata ---

    fun renameDocument(newTitle: String) {
        viewModelScope.launch {
            if (documentRepository.renameDocument(documentId, newTitle)) {
                _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.DOCUMENT_RENAMED))
            }
        }
    }

    fun applySmartRenameFromOcr() {
        viewModelScope.launch {
            val suggested = documentRepository.suggestSmartNameFromOcr(documentId)
            if (suggested.isNullOrBlank()) {
                _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.SMART_RENAME_NO_OCR))
            } else if (documentRepository.renameDocument(documentId, suggested)) {
                _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.SMART_RENAMED, suggested))
            }
        }
    }

    fun updateTags(tags: List<String>) {
        viewModelScope.launch {
            documentRepository.updateDocumentTags(documentId, tags)
            _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.TAGS_SAVED))
        }
    }

    fun moveDocumentToFolder(folderId: Long?) {
        viewModelScope.launch {
            documentRepository.moveDocumentsToFolder(listOf(documentId), folderId)
            _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.DOCUMENT_MOVED))
        }
    }

    fun createFolderAndMove(name: String) {
        viewModelScope.launch {
            val newId = documentRepository.createFolder(name)
            if (newId != null) {
                documentRepository.moveDocumentsToFolder(listOf(documentId), newId)
                _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.DOCUMENT_MOVED))
            }
        }
    }

    fun deleteEntireDocument() {
        viewModelScope.launch {
            documentRepository.deleteDocuments(listOf(documentId))
            _events.send(ViewerEvent.DocumentDeleted)
        }
    }

    // --- S5 Multi-Format Export & WhatsApp-first Share ---

    fun resetExportSheetStatus() {
        _exportSheetStatus.value = ExportSheetStatus.Idle
    }

    fun exportDocument(
        fileNameBase: String,
        format: ExportFormat,
        searchablePdf: Boolean,
        pdfQuality: PdfQuality,
        pageRange: IntRange?,
        pdfPassword: String? = null,
        pdfPageSizeMode: PdfPageSizeMode = uiState.value.settings.defaultPdfPageSizeMode,
        allowContentExtraction: Boolean = true
    ) {
        viewModelScope.launch {
            _isExporting.value = true
            _exportSheetStatus.value = ExportSheetStatus.Exporting
            try {
                // Save pending table and text edits first so export always reflects latest user changes
                flushPendingEdits()
                val result = if (format == ExportFormat.PDF && !pdfPassword.isNullOrBlank()) {
                    documentRepository.exportEncryptedPdf(
                        documentId = documentId,
                        fileNameBase = fileNameBase,
                        password = pdfPassword,
                        searchablePdf = searchablePdf,
                        pdfQuality = pdfQuality,
                        pageRange = pageRange,
                        pdfPageSizeMode = pdfPageSizeMode,
                        allowContentExtraction = allowContentExtraction
                    )
                } else {
                    documentRepository.exportDocument(
                        documentId = documentId,
                        fileNameBase = fileNameBase,
                        format = format,
                        searchablePdf = searchablePdf,
                        pdfQuality = pdfQuality,
                        pageRange = pageRange,
                        pdfPageSizeMode = pdfPageSizeMode
                    )
                }
                if (result != null) {
                    _exportSheetStatus.value = ExportSheetStatus.Saved(result)
                    _events.send(ViewerEvent.ExportSaved(result))
                } else {
                    _exportSheetStatus.value = ExportSheetStatus.Failed
                    _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.EXPORT_FAILED))
                }
            } catch (e: CancellationException) {
                _exportSheetStatus.value = ExportSheetStatus.Idle
                throw e
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun exportAndShare(
        fileNameBase: String,
        format: ExportFormat,
        searchablePdf: Boolean,
        pdfQuality: PdfQuality,
        pageRange: IntRange?,
        preferWhatsApp: Boolean,
        pdfPassword: String? = null,
        pdfPageSizeMode: PdfPageSizeMode = uiState.value.settings.defaultPdfPageSizeMode,
        allowContentExtraction: Boolean = true
    ) {
        viewModelScope.launch {
            _isExporting.value = true
            _exportSheetStatus.value = ExportSheetStatus.Exporting
            try {
                // Save pending table and text edits first so shared file always reflects latest user changes
                flushPendingEdits()
                val result = if (format == ExportFormat.PDF && !pdfPassword.isNullOrBlank()) {
                    documentRepository.exportEncryptedPdf(
                        documentId = documentId,
                        fileNameBase = fileNameBase,
                        password = pdfPassword,
                        searchablePdf = searchablePdf,
                        pdfQuality = pdfQuality,
                        pageRange = pageRange,
                        pdfPageSizeMode = pdfPageSizeMode,
                        allowContentExtraction = allowContentExtraction
                    )
                } else {
                    documentRepository.exportDocument(
                        documentId = documentId,
                        fileNameBase = fileNameBase,
                        format = format,
                        searchablePdf = searchablePdf,
                        pdfQuality = pdfQuality,
                        pageRange = pageRange,
                        pdfPageSizeMode = pdfPageSizeMode
                    )
                }
                if (result != null) {
                    _exportSheetStatus.value = ExportSheetStatus.Idle
                    _events.send(ViewerEvent.QuickShareReady(result, preferWhatsApp))
                } else {
                    _exportSheetStatus.value = ExportSheetStatus.Failed
                    _events.send(ViewerEvent.ShowMessage(ViewerMessageKey.SHARE_FAILED))
                }
            } catch (e: CancellationException) {
                _exportSheetStatus.value = ExportSheetStatus.Idle
                throw e
            } finally {
                _isExporting.value = false
            }
        }
    }

    private data class BusyState(
        val tab: StudioTab,
        val isRunningOcr: Boolean,
        val ocrProgress: DocumentOcrProgress?,
        val isMutatingPage: Boolean,
        val isExporting: Boolean,
        val exportSheetStatus: ExportSheetStatus,
        val selectedOcrLang: OcrLanguage?
    )

    private data class TableEditorState(
        val table: TableData?,
        val dirty: Boolean,
        val canUndo: Boolean,
        val canRedo: Boolean,
        val highlightedCol: Int?
    )

    private data class TextEditorState(
        val blocks: List<OcrBlockData>,
        val dirty: Boolean,
        val findQuery: String,
        val barcodes: List<BarcodeDetection>?,
        val imgVersion: Int
    )
}
