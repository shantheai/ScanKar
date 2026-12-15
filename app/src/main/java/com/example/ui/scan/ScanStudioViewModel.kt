package com.example.ui.scan

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.model.BarcodeDetection
import com.example.data.model.ExportFormat
import com.example.data.model.IdCardSubType
import com.example.data.model.ScanStudioMode
import com.example.data.model.DocumentType
import com.example.data.repository.AppSettings
import com.example.data.repository.DocumentRepository
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.SettingsRepository
import com.example.data.security.AppLockSessionManager
import com.example.ocr.OcrEngine
import com.example.ocr.OcrResult
import com.example.ocr.StructureEngine
import com.example.scanner.BarcodeScanResult
import com.example.scanner.BarcodeScannerEngine
import com.example.scanner.DocumentEdgeDetector
import com.example.scanner.DocumentScannerManager
import com.example.scanner.ExportFileResult
import com.example.scanner.NormalizedCropRect
import com.example.scanner.NormalizedQuad
import com.example.scanner.ScanFilterEngine
import com.example.scanner.ScanPageFilter
import com.example.scanner.ScanReviewMath
import com.example.scanner.ScannedPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
    val cropQuad: NormalizedQuad = NormalizedQuad.FULL
)

@Serializable
private data class PersistedReviewPage(
    val id: Long,
    val path: String,
    val rotationDegrees: Int,
    val filterName: String,
    val brightness: Float,
    val contrast: Float,
    val tlX: Float = 0f,
    val tlY: Float = 0f,
    val trX: Float = 1f,
    val trY: Float = 0f,
    val brX: Float = 1f,
    val brY: Float = 1f,
    val blX: Float = 0f,
    val blY: Float = 1f
)

sealed interface ScanStudioEvent {
    data class OpenDocument(val documentId: Long, val initialTab: Int = 0) : ScanStudioEvent
    data class ExportReady(val result: ExportFileResult, val documentId: Long) : ScanStudioEvent
    data class ShowMessage(val key: ScanStudioMessageKey, val detail: String = "") : ScanStudioEvent
}

enum class ScanStudioMessageKey {
    CAPTURE_FAILED,
    NO_BARCODE_FOUND,
    BARCODE_SCAN_FAILED,
    ID_FRONT_CAPTURED,
    SAVE_FAILED,
    PDF_IMPORTED,
    PDF_IMPORT_FAILED,
    FILTER_APPLIED_ALL,
    PAGE_LIMIT_REACHED,
    GALLERY_IMPORT_DISABLED
}

@HiltViewModel
class ScanStudioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val toolsRepository: DocumentToolsRepository,
    private val settingsRepository: SettingsRepository,
    private val appLockSessionManager: AppLockSessionManager,
    private val ocrEngine: OcrEngine,
    private val structureEngine: StructureEngine,
    private val barcodeScannerEngine: BarcodeScannerEngine,
    val scannerManager: DocumentScannerManager,
    val filterEngine: ScanFilterEngine,
    val edgeDetector: DocumentEdgeDetector
) : ViewModel() {

    private val sessionJson = Json { ignoreUnknownKeys = true }
    private val pageIdCounter = AtomicLong(1L)
    private var returningFromAddPage = false

    val appSettings: StateFlow<AppSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    private val _appendToDocumentId = MutableStateFlow<Long?>(
        savedStateHandle.get<Long>(KEY_APPEND_DOC_ID)?.takeIf { it > 0L }
    )
    val appendToDocumentId: StateFlow<Long?> = _appendToDocumentId.asStateFlow()

    fun setAppendTarget(documentId: Long?) {
        val valid = documentId?.takeIf { it > 0L }
        _appendToDocumentId.value = valid
        savedStateHandle[KEY_APPEND_DOC_ID] = valid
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

    private val _reviewPages = MutableStateFlow<List<CapturedReviewPage>>(emptyList())
    val reviewPages: StateFlow<List<CapturedReviewPage>> = _reviewPages.asStateFlow()

    private val _idCardFrontFile = MutableStateFlow<File?>(null)
    val idCardFrontFile: StateFlow<File?> = _idCardFrontFile.asStateFlow()

    private val _stage = MutableStateFlow(ScanStudioStage.CAMERA)
    val stage: StateFlow<ScanStudioStage> = _stage.asStateFlow()

    private val _documentTitle = MutableStateFlow(
        savedStateHandle.get<String>(KEY_DOC_TITLE)
            ?: ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis())
    )
    val documentTitle: StateFlow<String> = _documentTitle.asStateFlow()

    private val _retakePageIndex = MutableStateFlow<Int?>(null)
    val retakePageIndex: StateFlow<Int?> = _retakePageIndex.asStateFlow()

    private val _preferredReviewIndex = MutableStateFlow(
        savedStateHandle.get<Int>(KEY_PREFERRED_INDEX) ?: 0
    )
    val preferredReviewIndex: StateFlow<Int> = _preferredReviewIndex.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _saveProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val saveProgress: StateFlow<Pair<Int, Int>?> = _saveProgress.asStateFlow()

    private val _barcodeResults = MutableStateFlow<List<BarcodeDetection>?>(null)
    val barcodeResults: StateFlow<List<BarcodeDetection>?> = _barcodeResults.asStateFlow()

    private val _events = Channel<ScanStudioEvent>(Channel.BUFFERED)
    val events: Flow<ScanStudioEvent> = _events.receiveAsFlow()

    init {
        restorePersistedSession()
    }

    private fun restorePersistedSession() {
        val rawPages = savedStateHandle.get<String>(KEY_REVIEW_PAGES)
        if (!rawPages.isNullOrBlank()) {
            val restored = runCatching {
                sessionJson.decodeFromString<List<PersistedReviewPage>>(rawPages)
            }.getOrNull().orEmpty().mapNotNull { item ->
                val file = File(item.path)
                if (!file.exists()) return@mapNotNull null
                val filter = ScanPageFilter.entries.firstOrNull { it.name == item.filterName }
                    ?: ScanPageFilter.ENHANCE
                CapturedReviewPage(
                    id = item.id,
                    originalFile = file,
                    rotationDegrees = item.rotationDegrees,
                    filter = filter,
                    brightness = ScanReviewMath.clampBrightness(item.brightness),
                    contrast = ScanReviewMath.clampContrast(item.contrast),
                    cropQuad = NormalizedQuad(
                        tlX = item.tlX,
                        tlY = item.tlY,
                        trX = item.trX,
                        trY = item.trY,
                        brX = item.brX,
                        brY = item.brY,
                        blX = item.blX,
                        blY = item.blY
                    ).clamped().let { if (it.isValidConvex()) it else NormalizedQuad.FULL }
                )
            }
            if (restored.isNotEmpty()) {
                val maxId = restored.maxOf { it.id }
                pageIdCounter.set(maxId + 1L)
                _reviewPages.value = restored
                val savedStageName = savedStateHandle.get<String>(KEY_STAGE)
                val restoredStage = ScanStudioStage.entries.firstOrNull { it.name == savedStageName }
                    ?: ScanStudioStage.CAMERA
                _stage.value = restoredStage
                _preferredReviewIndex.value = _preferredReviewIndex.value.coerceIn(0, restored.lastIndex)
            }
        }
        val frontPath = savedStateHandle.get<String>(KEY_ID_FRONT_PATH)
        if (!frontPath.isNullOrBlank()) {
            val f = File(frontPath)
            if (f.exists()) _idCardFrontFile.value = f
        }
    }

    private fun persistSessionState() {
        val pages = _reviewPages.value
        val serialized = pages.map { p ->
            PersistedReviewPage(
                id = p.id,
                path = p.originalFile.absolutePath,
                rotationDegrees = p.rotationDegrees,
                filterName = p.filter.name,
                brightness = p.brightness,
                contrast = p.contrast,
                tlX = p.cropQuad.tlX,
                tlY = p.cropQuad.tlY,
                trX = p.cropQuad.trX,
                trY = p.cropQuad.trY,
                brX = p.cropQuad.brX,
                brY = p.cropQuad.brY,
                blX = p.cropQuad.blX,
                blY = p.cropQuad.blY
            )
        }
        savedStateHandle[KEY_REVIEW_PAGES] = runCatching { sessionJson.encodeToString(serialized) }.getOrDefault("")
        savedStateHandle[KEY_STAGE] = _stage.value.name
        savedStateHandle[KEY_DOC_TITLE] = _documentTitle.value
        savedStateHandle[KEY_PREFERRED_INDEX] = _preferredReviewIndex.value
        savedStateHandle[KEY_ID_FRONT_PATH] = _idCardFrontFile.value?.absolutePath
    }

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
        persistSessionState()
    }

    fun clearIdCardSession() {
        _idCardFrontFile.value?.let { runCatching { it.delete() } }
        _idCardFrontFile.value = null
        persistSessionState()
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
        persistSessionState()
    }

    fun openReviewFromCamera() {
        val pages = _reviewPages.value
        if (pages.isEmpty()) return
        _preferredReviewIndex.value = if (returningFromAddPage) pages.lastIndex else 0
        returningFromAddPage = false
        _retakePageIndex.value = null
        _stage.value = ScanStudioStage.REVIEW
        persistSessionState()
    }

    fun returnToCameraFromReview() {
        _retakePageIndex.value = null
        returningFromAddPage = false
        _stage.value = ScanStudioStage.CAMERA
        persistSessionState()
    }

    fun returnToCameraToAddPage() {
        _retakePageIndex.value = null
        returningFromAddPage = true
        _stage.value = ScanStudioStage.CAMERA
        persistSessionState()
    }

    fun startRetakePage(index: Int) {
        if (index !in _reviewPages.value.indices) return
        _retakePageIndex.value = index
        _stage.value = ScanStudioStage.CAMERA
        persistSessionState()
    }

    fun cancelRetake() {
        _retakePageIndex.value = null
        if (_reviewPages.value.isNotEmpty()) {
            _stage.value = ScanStudioStage.REVIEW
        }
        persistSessionState()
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
        persistSessionState()
    }

    fun rotatePageLeft(index: Int) {
        val current = _reviewPages.value
        if (index !in current.indices) return
        _reviewPages.value = current.mapIndexed { i, page ->
            if (i == index) {
                page.copy(
                    rotationDegrees = ScanReviewMath.rotateLeftDegrees(page.rotationDegrees),
                    cropQuad = if (page.cropQuad.isFullFrame()) {
                        NormalizedQuad.FULL
                    } else {
                        page.cropQuad.rotatedCcw90()
                    }
                )
            } else {
                page
            }
        }
        persistSessionState()
    }

    fun updatePageFilter(
        index: Int,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float,
        persist: Boolean = true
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
        if (persist) {
            persistSessionState()
        }
    }

    fun commitReviewSessionState() {
        persistSessionState()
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
        persistSessionState()
        viewModelScope.launch {
            _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.FILTER_APPLIED_ALL))
        }
    }

    fun updatePageCropQuad(index: Int, cropQuad: NormalizedQuad) {
        val current = _reviewPages.value
        if (index !in current.indices) return
        val clamped = cropQuad.clamped().let { if (it.isValidConvex()) it else NormalizedQuad.FULL }
        _reviewPages.value = current.mapIndexed { i, page ->
            if (i == index) page.copy(cropQuad = clamped) else page
        }
        persistSessionState()
    }

    suspend fun detectQuadForPage(page: CapturedReviewPage): NormalizedQuad = withContext(Dispatchers.Default) {
        edgeDetector.detectQuadFromFile(page.originalFile, page.rotationDegrees) ?: NormalizedQuad.FULL
    }

    fun updateDocumentTitle(title: String) {
        val cleaned = title.trim()
        if (cleaned.isNotEmpty()) {
            _documentTitle.value = cleaned
            persistSessionState()
        }
    }

    fun onPhotoCaptured(
        capturedFile: File,
        mode: ScanStudioMode,
        idCardSubType: IdCardSubType,
        autoEnhance: Boolean,
        hintQuad: NormalizedQuad? = null
    ) {
        val retakeIdx = _retakePageIndex.value
        if (retakeIdx != null && retakeIdx in _reviewPages.value.indices) {
            val oldPage = _reviewPages.value[retakeIdx]
            viewModelScope.launch {
                _isProcessing.value = true
                try {
                    val detected = withContext(Dispatchers.Default) {
                        edgeDetector.detectQuadFromFile(capturedFile)
                    } ?: hintQuad?.takeIf { it.isValidConvex() && !it.isFullFrame() } ?: NormalizedQuad.FULL
                    runCatching { oldPage.originalFile.delete() }
                    val replacement = CapturedReviewPage(
                        id = pageIdCounter.getAndIncrement(),
                        originalFile = capturedFile,
                        rotationDegrees = 0,
                        filter = oldPage.filter,
                        brightness = oldPage.brightness,
                        contrast = oldPage.contrast,
                        cropQuad = detected
                    )
                    _reviewPages.value = _reviewPages.value.mapIndexed { i, p ->
                        if (i == retakeIdx) replacement else p
                    }
                    _retakePageIndex.value = null
                    _preferredReviewIndex.value = retakeIdx
                    _stage.value = ScanStudioStage.REVIEW
                    persistSessionState()
                } finally {
                    _isProcessing.value = false
                }
            }
            return
        }

        val initialFilter = if (autoEnhance) ScanPageFilter.ENHANCE else ScanPageFilter.ORIGINAL
        val maxPages = appSettings.value.scanPageLimit

        when (mode) {
            ScanStudioMode.BATCH, ScanStudioMode.MEGA_SCAN -> {
                if (_reviewPages.value.size >= maxPages) {
                    runCatching { capturedFile.delete() }
                    viewModelScope.launch {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PAGE_LIMIT_REACHED, maxPages.toString()))
                    }
                    return
                }
                viewModelScope.launch {
                    _isProcessing.value = true
                    try {
                        val detected = withContext(Dispatchers.Default) {
                            edgeDetector.detectQuadFromFile(capturedFile)
                        } ?: hintQuad?.takeIf { it.isValidConvex() && !it.isFullFrame() } ?: NormalizedQuad.FULL
                        if (_reviewPages.value.isEmpty()) {
                            _documentTitle.value = ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis())
                        }
                        val newPage = CapturedReviewPage(
                            id = pageIdCounter.getAndIncrement(),
                            originalFile = capturedFile,
                            filter = initialFilter,
                            cropQuad = detected
                        )
                        _reviewPages.value = _reviewPages.value + newPage
                        _preferredReviewIndex.value = _reviewPages.value.lastIndex
                        persistSessionState()
                    } finally {
                        _isProcessing.value = false
                    }
                }
            }
            ScanStudioMode.SINGLE -> {
                if (_reviewPages.value.size >= maxPages) {
                    runCatching { capturedFile.delete() }
                    viewModelScope.launch {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PAGE_LIMIT_REACHED, maxPages.toString()))
                    }
                    return
                }
                viewModelScope.launch {
                    _isProcessing.value = true
                    try {
                        val detected = withContext(Dispatchers.Default) {
                            edgeDetector.detectQuadFromFile(capturedFile)
                        } ?: hintQuad?.takeIf { it.isValidConvex() && !it.isFullFrame() } ?: NormalizedQuad.FULL
                        if (_reviewPages.value.isEmpty()) {
                            _documentTitle.value = ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis())
                        }
                        val newPage = CapturedReviewPage(
                            id = pageIdCounter.getAndIncrement(),
                            originalFile = capturedFile,
                            filter = initialFilter,
                            cropQuad = detected
                        )
                        _reviewPages.value = _reviewPages.value + newPage
                        _preferredReviewIndex.value = _reviewPages.value.lastIndex
                        returningFromAddPage = false
                        _stage.value = ScanStudioStage.REVIEW
                        persistSessionState()
                    } finally {
                        _isProcessing.value = false
                    }
                }
            }
            ScanStudioMode.ID_CARDS -> {
                val front = _idCardFrontFile.value
                if (front == null) {
                    _idCardFrontFile.value = capturedFile
                    persistSessionState()
                    viewModelScope.launch {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.ID_FRONT_CAPTURED))
                    }
                } else {
                    _idCardFrontFile.value = null
                    persistSessionState()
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
                    autoEnhance = autoEnhance,
                    hintQuad = hintQuad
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
        val targetAppendId = _appendToDocumentId.value

        viewModelScope.launch {
            _isProcessing.value = true
            val bakedFiles = mutableListOf<File>()
            try {
                val bakeDir = File(context.cacheDir, "scan_studio_baked").apply { mkdirs() }
                pages.forEachIndexed { idx, page ->
                    _saveProgress.value = (idx + 1) to pages.size
                    val outFile = File(bakeDir, "baked_${idx + 1}_${System.currentTimeMillis()}.jpg")
                    val ok = filterEngine.bakePageToFile(
                        originalFile = page.originalFile,
                        outputFile = outFile,
                        rotationDegrees = page.rotationDegrees,
                        cropQuad = page.cropQuad,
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
                    _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    return@launch
                }

                if (targetAppendId != null) {
                    val added = documentRepository.appendLocalFilesToDocument(
                        documentId = targetAppendId,
                        sourceFiles = bakedFiles
                    )
                    if (added > 0) {
                        clearSession()
                        _events.send(ScanStudioEvent.OpenDocument(targetAppendId))
                    } else {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    }
                } else {
                    val settings = settingsRepository.settingsFlow.first()
                    val tagsCsv = when {
                        sourceMode == ScanStudioMode.MEGA_SCAN -> "MegaScan"
                        pages.size > 1 || sourceMode == ScanStudioMode.BATCH -> "Batch"
                        else -> ""
                    }
                    val docId = toolsRepository.importLocalFilesAsDocument(
                        imageFiles = bakedFiles,
                        titlePrefix = context.getString(R.string.app_name),
                        tagsCsv = tagsCsv,
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        autoEnhance = false,
                        customTitle = titleToSave
                    )

                    if (docId != null) {
                        clearSession()
                        _events.send(ScanStudioEvent.OpenDocument(docId))
                    } else {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
            } finally {
                bakedFiles.forEach { file ->
                    if (file.parentFile?.name == "scan_studio_baked") {
                        runCatching { file.delete() }
                    }
                }
                _saveProgress.value = null
                _isProcessing.value = false
            }
        }
    }

    private fun scanBarcodeFile(file: File) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                when (val result = barcodeScannerEngine.scanImageFile(file)) {
                    is BarcodeScanResult.Success -> {
                        if (result.detections.isEmpty()) {
                            _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.NO_BARCODE_FOUND))
                        } else {
                            _barcodeResults.value = result.detections
                        }
                    }
                    is BarcodeScanResult.Error -> {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.BARCODE_SCAN_FAILED))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.BARCODE_SCAN_FAILED))
            } finally {
                runCatching { file.delete() }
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
                    IdCardSubType.GENERAL -> context.getString(R.string.tool_id_cards)
                    IdCardSubType.DRIVER_LICENSE -> context.getString(R.string.id_type_driver_license)
                    IdCardSubType.PASSPORT -> context.getString(R.string.id_type_passport)
                }
                val docId = documentRepository.createIdCardDocument(
                    frontUri = Uri.fromFile(front),
                    backUri = Uri.fromFile(back),
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    customTitle = label,
                    subType = subType
                )
                if (docId != null) {
                    _events.send(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
            } finally {
                runCatching { front.delete() }
                runCatching { back.delete() }
                _isProcessing.value = false
            }
        }
    }

    private fun commitFiles(
        files: List<File>,
        mode: ScanStudioMode,
        autoEnhance: Boolean,
        hintQuad: NormalizedQuad? = null
    ) {
        viewModelScope.launch {
            _isProcessing.value = true
            val warpedFiles = mutableListOf<File>()
            try {
                // Auto-crop and straighten single-page document capture modes before committing
                val shouldAutoWarp = mode != ScanStudioMode.BOOK && mode != ScanStudioMode.RESTORE_PHOTO
                val readyFiles = if (shouldAutoWarp) {
                    val warpDir = File(context.cacheDir, "scan_studio_warped").apply { mkdirs() }
                    files.mapIndexed { idx, src ->
                        val detected = withContext(Dispatchers.Default) {
                            edgeDetector.detectQuadFromFile(src)
                        } ?: hintQuad?.takeIf { it.isValidConvex() && !it.isFullFrame() }
                        if (detected != null && !detected.isFullFrame()) {
                            val warped = File(warpDir, "warped_${idx}_${System.currentTimeMillis()}.jpg")
                            val ok = filterEngine.bakePageToFile(
                                originalFile = src,
                                outputFile = warped,
                                rotationDegrees = 0,
                                cropQuad = detected,
                                filter = ScanPageFilter.ORIGINAL,
                                brightness = ScanReviewMath.DEFAULT_BRIGHTNESS,
                                contrast = ScanReviewMath.DEFAULT_CONTRAST
                            )
                            if (ok && warped.exists()) {
                                warpedFiles.add(warped)
                                warped
                            } else {
                                src
                            }
                        } else {
                            src
                        }
                    }
                } else {
                    files
                }

                val targetAppendId = _appendToDocumentId.value
                if (targetAppendId != null && mode != ScanStudioMode.TO_WORD && mode != ScanStudioMode.TO_EXCEL) {
                    val added = documentRepository.appendLocalFilesToDocument(
                        documentId = targetAppendId,
                        sourceFiles = readyFiles
                    )
                    if (added > 0) {
                        _events.send(ScanStudioEvent.OpenDocument(targetAppendId, initialTab = 0))
                    } else {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    }
                    return@launch
                }

                val settings = settingsRepository.settingsFlow.first()
                val docId: Long? = when (mode) {
                    ScanStudioMode.WHITEBOARD -> toolsRepository.importWhiteboardOrSlidesFiles(
                        imageFiles = readyFiles,
                        isSlides = false,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                    ScanStudioMode.SLIDES -> toolsRepository.importWhiteboardOrSlidesFiles(
                        imageFiles = readyFiles,
                        isSlides = true,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                    ScanStudioMode.QUESTION_SET -> toolsRepository.importQuestionSetFiles(
                        imageFiles = readyFiles,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                    ScanStudioMode.BOOK -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = readyFiles,
                        titlePrefix = context.getString(R.string.tool_book),
                        tagsCsv = "Book",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        bookSplit = true
                    )
                    ScanStudioMode.TIMESTAMP -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = readyFiles,
                        titlePrefix = context.getString(R.string.tool_timestamp),
                        tagsCsv = "Timestamp",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        autoEnhance = autoEnhance,
                        timestamp = true
                    )
                    ScanStudioMode.RESTORE_PHOTO -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = readyFiles,
                        titlePrefix = context.getString(R.string.tool_restore_photo),
                        tagsCsv = "Photo",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        restorePhoto = true
                    )
                    ScanStudioMode.EXTRACT_TEXT -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = readyFiles,
                        titlePrefix = context.getString(R.string.tool_extract_text),
                        tagsCsv = "OCR",
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        autoEnhance = autoEnhance
                    )
                    else -> toolsRepository.importLocalFilesAsDocument(
                        imageFiles = readyFiles,
                        titlePrefix = when (mode) {
                            ScanStudioMode.MEGA_SCAN -> context.getString(R.string.tool_mega_scan)
                            ScanStudioMode.BATCH -> context.getString(R.string.scan_mode_batch)
                            else -> context.getString(R.string.scan_mode_single)
                        },
                        tagsCsv = when (mode) {
                            ScanStudioMode.MEGA_SCAN -> "MegaScan"
                            ScanStudioMode.BATCH -> "Batch"
                            else -> ""
                        },
                        defaultOcrLanguage = settings.defaultOcrLanguage,
                        autoEnhance = autoEnhance
                    )
                }

                if (docId == null) {
                    _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    return@launch
                }

                when (mode) {
                    ScanStudioMode.TO_WORD, ScanStudioMode.TO_EXCEL -> {
                        val format = if (mode == ScanStudioMode.TO_WORD) ExportFormat.WORD else ExportFormat.EXCEL
                        val exportRes = toolsRepository.exportDocumentDirect(
                            documentId = docId,
                            format = format,
                            ocrLanguage = settings.defaultOcrLanguage,
                            organizationMode = settings.organizationModeEnabled,
                            searchablePdf = settings.defaultSearchablePdf,
                            pdfQuality = settings.defaultPdfQuality
                        )
                        _events.send(resolveDirectExportEvent(exportRes, docId))
                    }
                    ScanStudioMode.EXTRACT_TEXT -> {
                        // Run OCR directly on pages and persist in Room without writing an orphan .txt export
                        runCatching {
                            val details = documentRepository.getDocumentSnapshot(docId)
                            val pagesBlocks = mutableListOf<List<com.example.data.model.OcrBlockData>>()
                            details?.orderedPages?.forEach { page ->
                                val res = ocrEngine.recognize(page.imagePath, settings.defaultOcrLanguage)
                                if (res is OcrResult.Success) {
                                    documentRepository.savePageOcrText(
                                        documentId = docId,
                                        pageId = page.id,
                                        extractedText = res.text,
                                        blocks = res.blocks,
                                        imageWidth = res.imageWidth.takeIf { it > 0 },
                                        imageHeight = res.imageHeight.takeIf { it > 0 }
                                    )
                                    if (res.blocks.isNotEmpty()) pagesBlocks.add(res.blocks)
                                }
                            }
                            if (pagesBlocks.isNotEmpty()) {
                                val analysis = structureEngine.analyzeMultiPage(
                                    pagesBlocks = pagesBlocks,
                                    organizationMode = settings.organizationModeEnabled
                                )
                                documentRepository.saveDocumentStructure(
                                    documentId = docId,
                                    docType = if (analysis.table != null) analysis.documentType else DocumentType.TEXT,
                                    table = analysis.table
                                )
                            }
                        }
                        _events.send(ScanStudioEvent.OpenDocument(docId, initialTab = 1))
                    }
                    else -> {
                        _events.send(ScanStudioEvent.OpenDocument(docId, initialTab = 0))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
            } finally {
                files.forEach { runCatching { it.delete() } }
                warpedFiles.forEach { runCatching { it.delete() } }
                _isProcessing.value = false
            }
        }
    }

    fun importGalleryImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val settings = settingsRepository.settingsFlow.first()
            if (!settings.allowGalleryImport) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.GALLERY_IMPORT_DISABLED))
                return@launch
            }
            val limit = settings.scanPageLimit.coerceAtLeast(1)
            val remaining = (limit - _reviewPages.value.size).coerceAtLeast(0)
            if (remaining <= 0) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PAGE_LIMIT_REACHED, limit.toString()))
                return@launch
            }
            val cappedUris = if (uris.size > remaining) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PAGE_LIMIT_REACHED, limit.toString()))
                uris.take(remaining)
            } else {
                uris
            }

            _isProcessing.value = true
            try {
                // Copy gallery images into review session with automatic document edge detection & straighten
                val addedPages = withContext(Dispatchers.IO) {
                    cappedUris.mapNotNull { uri ->
                        val tempFile = createCaptureTempFile()
                        val copied = runCatching {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                tempFile.outputStream().use { out -> input.copyTo(out) }
                                true
                            } ?: false
                        }.getOrDefault(false)
                        if (!copied || !tempFile.exists() || tempFile.length() == 0L) {
                            runCatching { tempFile.delete() }
                            return@mapNotNull null
                        }
                        val detected = edgeDetector.detectQuadFromFile(tempFile) ?: NormalizedQuad.FULL
                        CapturedReviewPage(
                            id = pageIdCounter.getAndIncrement(),
                            originalFile = tempFile,
                            filter = ScanPageFilter.ENHANCE,
                            cropQuad = detected
                        )
                    }
                }
                if (addedPages.isNotEmpty()) {
                    if (_reviewPages.value.isEmpty()) {
                        _documentTitle.value = ScanReviewMath.formatDefaultScanTitle(System.currentTimeMillis())
                    }
                    _reviewPages.value = _reviewPages.value + addedPages
                    _preferredReviewIndex.value = (_reviewPages.value.size - addedPages.size).coerceAtLeast(0)
                    _stage.value = ScanStudioStage.REVIEW
                    persistSessionState()
                } else {
                    _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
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
                    _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PDF_IMPORTED))
                    _events.send(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PDF_IMPORT_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.PDF_IMPORT_FAILED))
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun importMlKitPayload(payload: ScannedPayload) {
        viewModelScope.launch {
            _isProcessing.value = true
            try {
                val targetAppendId = _appendToDocumentId.value
                if (targetAppendId != null) {
                    val added = when {
                        payload.pageUris.isNotEmpty() -> documentRepository.appendPagesToDocument(
                            documentId = targetAppendId,
                            pageUris = payload.pageUris
                        )
                        payload.pdfUri != null -> toolsRepository.appendPdfUriToDocument(
                            documentId = targetAppendId,
                            pdfUri = payload.pdfUri
                        )
                        else -> 0
                    }
                    if (added > 0) {
                        _events.send(ScanStudioEvent.OpenDocument(targetAppendId))
                    } else {
                        _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                    }
                    return@launch
                }
                val settings = settingsRepository.settingsFlow.first()
                // ENG-07: Accept PDF-only scanner payloads via the existing PDF import path
                val docId = if (payload.pageUris.isEmpty() && payload.pdfUri != null) {
                    toolsRepository.importPdfDocument(
                        pdfUri = payload.pdfUri,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                } else {
                    documentRepository.importScanResult(
                        pageUris = payload.pageUris,
                        pdfUri = payload.pdfUri,
                        defaultOcrLanguage = settings.defaultOcrLanguage
                    )
                }
                if (docId != null) {
                    _events.send(ScanStudioEvent.OpenDocument(docId))
                } else {
                    _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED))
            } finally {
                _isProcessing.value = false
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        clearSession()
    }

    internal companion object {
        const val KEY_REVIEW_PAGES = "scan_review_pages_json"
        const val KEY_STAGE = "scan_studio_stage"
        const val KEY_DOC_TITLE = "scan_studio_doc_title"
        const val KEY_PREFERRED_INDEX = "scan_studio_pref_index"
        const val KEY_ID_FRONT_PATH = "scan_studio_id_front_path"
        const val KEY_APPEND_DOC_ID = "scan_studio_append_doc_id"

        /**
         * NEW-01: Never report false success by navigating to OpenDocument when a direct export
         * (Word/Excel/PDF/etc.) returns null; always emit SAVE_FAILED.
         */
        fun resolveDirectExportEvent(exportRes: ExportFileResult?, documentId: Long): ScanStudioEvent {
            return if (exportRes != null) {
                ScanStudioEvent.ExportReady(exportRes, documentId)
            } else {
                ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED)
            }
        }
    }
}
