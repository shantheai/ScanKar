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
import javax.inject.Inject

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
    PDF_IMPORT_FAILED
}

@HiltViewModel
class ScanStudioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentRepository: DocumentRepository,
    private val toolsRepository: DocumentToolsRepository,
    private val settingsRepository: SettingsRepository,
    private val barcodeScannerEngine: BarcodeScannerEngine,
    val scannerManager: DocumentScannerManager
) : ViewModel() {

    private val _sessionFiles = MutableStateFlow<List<File>>(emptyList())
    val sessionFiles: StateFlow<List<File>> = _sessionFiles.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _barcodeResults = MutableStateFlow<List<BarcodeDetection>?>(null)
    val barcodeResults: StateFlow<List<BarcodeDetection>?> = _barcodeResults.asStateFlow()

    private val _events = MutableSharedFlow<ScanStudioEvent>()
    val events: SharedFlow<ScanStudioEvent> = _events.asSharedFlow()

    fun createCaptureTempFile(): File {
        val dir = File(context.cacheDir, "scan_studio").apply { mkdirs() }
        return File(dir, "cap_${System.currentTimeMillis()}.jpg")
    }

    fun dismissBarcodeResults() {
        _barcodeResults.value = null
    }

    fun clearSession() {
        _sessionFiles.value.forEach { runCatching { it.delete() } }
        _sessionFiles.value = emptyList()
    }

    fun removeLastCaptured() {
        val current = _sessionFiles.value
        if (current.isEmpty()) return
        runCatching { current.last().delete() }
        _sessionFiles.value = current.dropLast(1)
    }

    fun onPhotoCaptured(
        capturedFile: File,
        mode: ScanStudioMode,
        idCardSubType: IdCardSubType,
        autoEnhance: Boolean
    ) {
        when (mode) {
            ScanStudioMode.BATCH -> {
                _sessionFiles.value = _sessionFiles.value + capturedFile
            }
            ScanStudioMode.ID_CARDS -> {
                val updated = _sessionFiles.value + capturedFile
                if (updated.size < 2) {
                    _sessionFiles.value = updated
                    viewModelScope.launch {
                        _events.emit(ScanStudioEvent.ShowMessage(ScanStudioMessageKey.ID_FRONT_CAPTURED))
                    }
                } else {
                    _sessionFiles.value = emptyList()
                    commitIdCardPair(updated[0], updated[1], idCardSubType)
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

    fun finishBatchSession(autoEnhance: Boolean) {
        val files = _sessionFiles.value
        if (files.isEmpty()) return
        _sessionFiles.value = emptyList()
        commitFiles(files = files, mode = ScanStudioMode.BATCH, autoEnhance = autoEnhance)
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
