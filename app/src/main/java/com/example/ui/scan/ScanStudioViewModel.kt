package com.example.ui.scan

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.BarcodeDetection
import com.example.data.model.ExportFormat
import com.example.data.model.IdCardSubType
import com.example.data.model.ScanStudioMode
import com.example.data.repository.DocumentRepository
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.SettingsRepository
import com.example.scanner.BarcodeScannerEngine
import com.example.scanner.DocumentScannerManager
import com.example.scanner.ExportFileResult
import com.example.scanner.NormalizedCropRect
import com.example.scanner.ScanFilterEngine
import com.example.scanner.ScanPageFilter
import com.example.scanner.ScanReviewMath
import com.example.scanner.ScannedPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

enum class ScanStudioStage {
    CAMERA,
    REVIEW
}

data class CapturedReviewPage(
    val id: Long,
    val originalFile: File,
    val rotationDegrees: Int = 0,
    val filter: ScanPageFilter = ScanPageFilter.ENHANCE,
    val brightness: Float = ScanReviewMath.DEFAULT_BRIGHTNESS,
    val contrast: Float = ScanReviewMath.DEFAULT_CONTRAST,
    val cropRect: NormalizedCropRect = NormalizedCropRect.FULL
)

sealed interface ScanStudioEvent {
    data class OpenDocument(val documentId: Long) : ScanStudioEvent
    data class ExportReady(val result: ExportFileResult, val documentId: Long) : ScanStudioEvent
    data class ShowMessage(val key: ScanStudioMessageKey) : ScanStudioEvent
}

enum class ScanStudioMessageKey {
    CAPTURE_FAILED,
    NO_BARCODE_FOUND,
    ID_FRONT_CAPTURED,
    SAVE_FAILED,
    PDF_IMPORTED,
    PDF_IMPORT_FAILED,
    FILTER_APPLIED_ALL
}

@HiltViewModel
class ScanStudioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentRepository: DocumentRepository,
    private val toolsRepository: DocumentToolsRepository,
    private val settingsRepository: SettingsRepository,
    private val barcodeScannerEngine: BarcodeScannerEngine,
    val scannerManager: DocumentScannerManager,
    val filterEngine: ScanFilterEngine
) : ViewModel() {

    private val pageIdCounter = AtomicLong(1L)
    private var returningFromAddPage = false

    private val _reviewPages = MutableStateFlow<List<CapturedReviewPage>>(emptyList())
    val reviewPages: StateFlow<List<CapturedReviewPage>> = _reviewPages.asStateFlow()

    private val _idCardFrontFile = MutableStateFlow<File?>(null)
    val idCardFrontFile: StateFlow<File?> = _idCardFrontFile.asStateFlow()

    private val _stage = MutableStateFlow(ScanStudioStage.CAMERA)
    val stage: StateFlow<ScanStudioStage> = _stage.asStateFlow()

    private val _documentTitle = MutableStateFlow(ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis()))
    val documentTitle: StateFlow<String> = _documentTitle.asStateFlow()

    private val _retakePageIndex = MutableStateFlow<Int?>(null)
    val retakePageIndex: StateFlow<Int?> = _retakePageIndex.asStateFlow()

    private val _preferredReviewIndex = MutableStateFlow(0)
    val preferredReviewIndex: StateFlow<Int> = _preferredReviewIndex.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _barcodeResults = MutableStateFlow<List<BarcodeDetection>?>(null)
    val barcodeResults: StateFlow<List<BarcodeDetection>?> = _barcodeResults.asStateFlow()

    private val _events = MutableSharedFlow<ScanStudioEvent>()
    val events: SharedFlow<ScanStudioEvent> = _events.asSharedFlow()

    fun createCaptureTempFile(): File {
        val dir = File(context.cacheDir, "scan_studio").apply { mkdirs() }
        return File(dir, "cap_${System.currentTimeMillis()}_${pageIdCounter.getAndIncrement()}.jpg")
    }

    fun dismissBarcodeResults() {
        _barcodeResults.value = null
    }

    fun clearSession() {
        _reviewPages.value.forEach { runCatching { it.originalFile.delete() } }
        _reviewPages.value = emptyList()
        _idCardFrontFile.value?.let { runCatching { it.delete() } }
        _idCardFrontFile.value = null
        _retakePageIndex.value = null
        _stage.value = ScanStudioStage.CAMERA
        _preferredReviewIndex.value = 0
        returningFromAddPage = false
    }

    fun clearIdCardSession() {
        _idCardFrontFile.value?.let { runCatching { it.delete() } }
        _idCardFrontFile.value = null
    }

    fun undoLastCaptured() {
        val current = _reviewPages.value
        if (current.isEmpty()) return
        runCatching { current.last().originalFile.delete() }
        _reviewPages.value = current.dropLast(1)
        if (_reviewPages.value.isEmpty()) {
            _stage.value = ScanStudioStage.CAMERA
            _retakePageIndex.value = null
        }
    }

    fun openReviewFromCamera() {
        val pages = _reviewPages.value
        if (pages.isEmpty()) return
        _preferredReviewIndex.value = if (returningFromAddPage) pages.lastIndex else 0
        returningFromAddPage = false
        _retakePageIndex.value = null
        _stage.value = ScanStudioStage.REVIEW
    }

    fun returnToCameraFromReview() {
        _retakePageIndex.value = null
        returningFromAddPage = false
        _stage.value = ScanStudioStage.CAMERA
    }

    fun returnToCameraToAddPage() {
        _retakePageIndex.value = null
        returningFromAddPage = true
        _stage.value = ScanStudioStage.CAMERA
    }

    fun startRetakePage(index: Int) {
        if (index !in _reviewPages.value.indices) return
        _retakePageIndex.value = index
        _stage.value = ScanStudioStage.CAMERA
    }

    fun cancelRetake() {
        _retakePageIndex.value = null
        if (_reviewPages.value.isNotEmpty()) {
            _stage.value = ScanStudioStage.REVIEW
        }
    }

    fun deleteReviewPage(index: Int) {
        val current = _reviewPages.value
        if (index !in current.indices) return
        runCatching { current[index].originalFile.delete() }
        val updated = current.filterIndexed { i, _ -> i != index }
        _reviewPages.value = updated
        if (updated.isEmpty()) {
            _stage.value = ScanStudioStage.CAMERA
            _retakePageIndex.value = null
        } else {
            _preferredReviewIndex.value = index.coerceAtMost(updated.lastIndex)
        }
    }

    fun rotatePageLeft(index: Int) {
        val current = _reviewPages.value
        if (index !in current.indices) return
        _reviewPages.value = current.mapIndexed { i, page ->
            if (i == index) {
                page.copy(rotationDegrees = ScanReviewMath.rotateLeftDegrees(page.rotationDegrees))
            } else {
                page
            }
        }
    }

    fun updatePageFilter(
        index: Int,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float
    ) {
        val current = _reviewPages.value
        if (index !in current.indices) return
        val b = ScanReviewMath.clampBrightness(brightness)
        val c = ScanReviewMath.clampContrast(contrast)
        _reviewPages.value = current.mapIndexed { i, page ->
            if (i == index) {
                page.copy(filter = filter, brightness = b, contrast = c)
            } else {
                page
            }
        }
    }

    fun applyFilterToAllPages(
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float
    ) {
        val b = ScanReviewMath.clampBrightness(brightness)
        val c = ScanReviewMath.clampContrast(contrast)
        _reviewPages.value = _reviewPages.value.map { page ->
            page.copy(filter = filter, brightness = b, contrast = c)
        }
        viewModelScope.launch {
            _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.FILTER_APPLIED_ALL))
        }
    }

    fun updatePageCrop(index: Int, cropRect: NormalizedCropRect) {
        val current = _reviewPages.value
        if (index !in current.indices) return
        val clamped = cropRect.clamped()
        _reviewPages.value = current.mapIndexed { i, page ->
            if (i == index) page.copy(cropRect = clamped) else page
        }
    }

    fun updateDocumentTitle(title: String) {
        val cleaned = title.trim()
        if (cleaned.isNotEmpty()) {
            _documentTitle.value = cleaned
        }
    }

    fun onPhotoCaptured(
        capturedFile: File,
        mode: ScanStudioMode,
        idCardSubType: IdCardSubType,
        autoEnhance: Boolean
    ) {
        val retakeIdx = _retakePageIndex.value
        if (retakeIdx != null && retakeIdx in _reviewPages.value.indices) {
            val oldPage = _reviewPages.value[retakeIdx]
            runCatching { oldPage.originalFile.delete() }
            val replacement = CapturedReviewPage(
                id = pageIdCounter.getAndIncrement(),
                originalFile = capturedFile,
                rotationDegrees = 0,
                filter = oldPage.filter,
                brightness = oldPage.brightness,
                contrast = oldPage.contrast,
                cropRect = NormalizedCropRect.FULL
            )
            _reviewPages.value = _reviewPages.value.mapIndexed { i, p ->
                if (i == retakeIdx) replacement else p
            }
            _retakePageIndex.value = null
            _preferredReviewIndex.value = retakeIdx
            _stage.value = ScanStudioStage.REVIEW
            return
        }

        val initialFilter = if (autoEnhance) ScanPageFilter.ENHANCE else ScanPageFilter.ORIGINAL

        when (mode) {
            ScanStudioMode.BATCH -> {
                if (_reviewPages.value.isEmpty()) {
                    _documentTitle.value = ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis())
                }
                val newPage = CapturedReviewPage(
                    id = pageIdCounter.getAndIncrement(),
                    originalFile = capturedFile,
                    filter = initialFilter
                )
                _reviewPages.value = _reviewPages.value + newPage
                _preferredReviewIndex.value = _reviewPages.value.lastIndex
            }
            ScanStudioMode.SINGLE -> {
                if (_reviewPages.value.isEmpty()) {
                    _documentTitle.value = ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis())
                }
                val newPage = CapturedReviewPage(
                    id = pageIdCounter.getAndIncrement(),
                    originalFile = capturedFile,
                    filter = initialFilter
                )
                _reviewPages.value = _reviewPages.value + newPage
                _preferredReviewIndex.value = _reviewPages.value.lastIndex
                returningFromAddPage = false
                _stage.value = ScanStudioStage.REVIEW
            }
            ScanStudioMode.ID_CARDS -> {
                val front = _idCardFrontFile.value
                if (front == null) {
                    _idCardFrontFile.value = capturedFile
                    viewModelScope.launch {
                        _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.ID_FRONT_CAPTURED))
                    }
                } else {
                    _idCardFrontFile.value = null
                    commitIdCardPair(front, capturedFile, idCardSubType)
                }
            }
            ScanStudioMode.SCAN_CODE -> {
                scanBarcodeFile(capturedFile)
            }
            else -> {
                commitFiles(
                    files = listOf(capturedFile),
                    mode = mode,
                    autoEnhance = autoEnhance
                )
            }
        }
    }

    fun saveReviewedDocument(sourceMode: ScanStudioMode) {
        val pages = _reviewPages.value
        if (pages.isEmpty() || _isProcessing.value) return
        val titleToSave = _documentTitle.value.trim().ifEmpty {
            ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis())
        }

        viewModelScope.launch {
            _isProcessing.value = true
            val bakedFiles = mutableListOf<File>()
            try {
                val bakeDir = File(context.cacheDir, "scan_studio_baked").apply { mkdirs() }
                pages.forEachIndexed { idx, page ->
                    val outFile = File(bakeDir, "baked_${idx + 1}_${System.currentTimeMillis()}.jpg")
                    val ok = filterEngine.bakePageToFile(
                        originalFile = page.originalFile,
                        outputFile = outFile,
                        rotationDegrees = page.rotationDegrees,
                        cropRect = page.cropRect,
                        filter = page.filter,
                        brightness = page.brightness,
                        contrast = page.contrast
                    )
                    if (ok && outFile.exists()) {
                        bakedFiles.add(outFile)
                    } else if (page.originalFile.exists()) {
                        bakedFiles.add(page.originalFile)
                    }
                }

                if (bakedFiles.isEmpty()) {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    return@launch
                }

                val settings = settingsRepository.settingsFlow.first()
                val tagsCsv = if (pages.size > 1 || sourceMode == ScanStudioMode.BATCH) "Batch" else ""
                val docId = toolsRepository.importLocalFilesAsDocument(
                    imageFiles = bakedFiles,
                    titlePrefix = "ScanKaro",
                    tagsCsv = tagsCsv,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    autoEnhance = false,
                    customTitle = titleToSave
                )

                bakedFiles.forEach { file ->
                    if (file.parentFile?.name == "scan_studio_baked") {
                        runCatching { file.delete() }
                    }
                }

                if (docId != null) {
                    clearSession()
                    _events.emit(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    private fun scanBarcodeFile(file: File) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val detections = barcodeScannerEngine.scanImageFile(file)
                runCatching { file.delete() }
                if (detections.isEmpty()) {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.NO_BARCODE_FOUND))
                } else {
                    _barcodeResults.value = detections
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    private fun commitIdCardPair(front: File, back: File, subType: IdCardSubType) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val label = when (subType) {
                    IdCardSubType.GENERAL -> "ID Card"
                    IdCardSubType.DRIVER_LICENSE -> "Driver License"
                    IdCardSubType.PASSPORT -> "Passport"
                }
                val docId = documentRepository.createIdCardDocument(
                    frontUri = Uri.fromFile(front),
                    backUri = Uri.fromFile(back),
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    customTitle = label
                )
                runCatching { front.delete() }
                runCatching { back.delete() }
                if (docId != null) {
                    _events.emit(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    private fun commitFiles(
        files: List<File>,
        mode: ScanStudioMode,
        autoEnhance: Boolean
    ) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId: Long? = when (mode) {
                    ScanStudioMode.WHITEBOARD -> toolsRepository.importWhiteboardOrSlidesFiles(
                        imageFiles = files,
                        isSlides = false,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                    ScanStudioMode.SLIDES -> toolsRepository.importWhiteboardOrSlidesFiles(
                        imageFiles = files,
                        isSlides = true,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                    ScanStudioMode.QUESTION_SET -> toolsRepository.importQuestionSetFiles(
                        imageFiles = files,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                    ScanStudioMode.BOOK -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = files,
                        titlePrefix = "Book",
                        tagsCsv = "Book",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        bookSplit = true
                    )
                    ScanStudioMode.TIMESTAMP -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = files,
                        titlePrefix = "Stamped",
                        tagsCsv = "Timestamp",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        autoEnhance = autoEnhance,
                        timestamp = true
                    )
                    ScanStudioMode.RESTORE_PHOTO -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = files,
                        titlePrefix = "Restored",
                        tagsCsv = "Photo",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        restorePhoto = true
                    )
                    else -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = files,
                        titlePrefix = if (mode == ScanStudioMode.BATCH) "Batch Scan" else "Scan",
                        tagsCsv = if (mode == ScanStudioMode.BATCH) "Batch" else "",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        autoEnhance = autoEnhance
                    )
                }

                files.forEach { runCatching { it.delete() } }

                if (docId == null) {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    return@launch
                }

                if (mode == ScanStudioMode.TO_WORD || mode == ScanStudioMode.TO_EXCEL) {
                    val format = if (mode == ScanStudioMode.TO_WORD) ExportFormat.WORD else ExportFormat.EXCEL
                    val exportRes = toolsRepository.exportDocumentDirect(
                        documentId = docId,
                        format = format,
                        ocrLanguage = settings.defaultOcrLanguage,
                        organizationMode = settings.organizationModeEnabled,
                        searchablePdf = settings.defaultSearchablePdf,
                        pdfQuality = settings.defaultPdfQuality
                    )
                    if (exportRes != null) {
                        _events.emit(ScanStudioEvent.ExportReady(exportRes, docId))
                    } else {
                        _events.emit(ScanStudioEvent.OpenDocument(docId))
                    }
                } else {
                    _events.emit(ScanStudioEvent.OpenDocument(docId))
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun importGalleryImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = documentRepository.importScanResult(
                    pageUris = uris,
                    pdfUri = null,
                    defaultOcrLanguage = settings.defaultOcrLanguage
                )
                if (docId != null) {
                    _events.emit(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun importPdfUri(uri: Uri) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.importPdfDocument(
                    pdfUri = uri,
                    defaultOcrLanguage = settings.defaultOcrLanguage
                )
                if (docId != null) {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PDF_IMPORTED))
                    _events.emit(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PDF_IMPORT_FAILED))
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun importMlKitPayload(payload: ScannedPayload) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = documentRepository.importScanResult(
                    pageUris = payload.pageUris,
                    pdfUri = payload.pdfUri,
                    defaultOcrLanguage = settings.defaultOcrLanguage
                )
                if (docId != null) {
                    _events.emit(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                }
            } finally {
                _isProcessing.value = false
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        clearSession()
    }
}
