package com.example.ui.tools

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.CompressionLevel
import com.example.data.model.ExportFormat
import com.example.data.model.IdPhotoFormat
import com.example.data.model.PageNumberPosition
import com.example.data.model.PageNumberStyle
import com.example.data.repository.DocumentRepository
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.SettingsRepository
import com.example.data.security.PinLockManager
import com.example.data.storage.DevicePdfItem
import com.example.data.storage.DevicePdfManager
import com.example.scanner.CompressionStats
import com.example.scanner.ExportFileResult
import com.example.scanner.ImageBatchExportResult
import com.example.scanner.NormalizedStroke
import com.example.scanner.PdfInfoSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

sealed interface ToolsEvent {
    data class OpenDocument(val documentId: Long) : ToolsEvent
    data class ExportReady(val result: ExportFileResult) : ToolsEvent
    data class ImagesExported(val result: ImageBatchExportResult) : ToolsEvent
    data class PrintReady(val pdfFile: File, val title: String) : ToolsEvent
    data class ShareReady(val uri: Uri, val mimeType: String, val title: String) : ToolsEvent
    data class CompressionDone(val stats: CompressionStats) : ToolsEvent
    data class PdfInfoLoaded(val info: PdfInfoSummary) : ToolsEvent
    data class ShowMessage(val key: ToolMessageKey, val detail: String = "") : ToolsEvent
}

enum class ToolMessageKey {
    PDF_IMPORTED,
    PDF_IMPORT_FAILED,
    BOOK_SPLIT_CREATED,
    TIMESTAMP_CREATED,
    ID_PHOTO_CREATED,
    MERGED_SUCCESS,
    SPLIT_SUCCESS,
    EXTRACTED_SUCCESS,
    PAGES_REMOVED,
    PAGES_ROTATED,
    PAGE_NUMBERS_ADDED,
    GRAYSCALE_APPLIED,
    EDIT_SAVED,
    EDIT_FAILED,
    WATERMARK_APPLIED,
    DOC_LOCKED,
    DOC_UNLOCKED,
    PIN_REQUIRED_FIRST,
    OPERATION_FAILED
}

@HiltViewModel
class ToolsViewModel @Inject constructor(
    private val documentRepository: DocumentRepository,
    private val toolsRepository: DocumentToolsRepository,
    private val settingsRepository: SettingsRepository,
    private val pinLockManager: PinLockManager,
    private val devicePdfManager: DevicePdfManager
) : ViewModel() {

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isScanningDevicePdfs = MutableStateFlow(false)
    val isScanningDevicePdfs: StateFlow<Boolean> = _isScanningDevicePdfs.asStateFlow()

    private val _devicePdfs = MutableStateFlow<List<DevicePdfItem>>(emptyList())
    val devicePdfs: StateFlow<List<DevicePdfItem>> = _devicePdfs.asStateFlow()

    private val _estimatedDocBytes = MutableStateFlow(0L)
    val estimatedDocBytes: StateFlow<Long> = _estimatedDocBytes.asStateFlow()

    private val _events = MutableSharedFlow<ToolsEvent>()
    val events: SharedFlow<ToolsEvent> = _events.asSharedFlow()

    fun refreshDevicePdfs() {
        viewModelScope.launch {
            _isScanningDevicePdfs.value = true
            try {
                _devicePdfs.value = devicePdfManager.scanDevicePdfs()
            } finally {
                _isScanningDevicePdfs.value = false
            }
        }
    }

    fun importDevicePdfFile(pdfFile: File, targetFolderId: Long? = null) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.importPdfFile(
                    pdfFile = pdfFile,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    targetFolderId = targetFolderId
                )
                if (docId != null) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PDF_IMPORTED))
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PDF_IMPORT_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    val allDocuments: StateFlow<List<DocumentWithDetails>> =
        documentRepository.observeDocuments(query = "", folderId = null)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    fun verifyPin(pin: String, storedHash: String, storedSalt: String): Boolean =
        pinLockManager.verifyPin(pin, storedHash, storedSalt)

    fun saveNewPin(pin: String, enableAppLock: Boolean = false, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val creds = pinLockManager.createCredentials(pin)
            if (creds != null) {
                settingsRepository.savePinCredentials(creds.hash, creds.salt)
                if (enableAppLock) settingsRepository.setAppLockEnabled(true)
                onDone(true)
            } else {
                onDone(false)
            }
        }
    }

    fun importPdf(pdfUri: Uri, targetFolderId: Long? = null) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.importPdfDocument(
                    pdfUri = pdfUri,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    targetFolderId = targetFolderId
                )
                if (docId != null) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PDF_IMPORTED))
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PDF_IMPORT_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun importBookSpread(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.importBookSpreadUris(uris, settings.defaultOcrLanguage)
                if (docId != null) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.BOOK_SPLIT_CREATED))
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun importTimestampedPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.importTimestampedUris(uris, settings.defaultOcrLanguage)
                if (docId != null) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.TIMESTAMP_CREATED))
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun createIdPhotoSheet(portraitUri: Uri, format: IdPhotoFormat, customTitle: String?) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.createIdPhotoDocument(
                    portraitUri = portraitUri,
                    format = format,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    customTitle = customTitle
                )
                if (docId != null) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.ID_PHOTO_CREATED))
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun mergeDocuments(documentIds: List<Long>, mergedTitle: String) {
        if (documentIds.size < 2) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.mergeDocuments(documentIds, mergedTitle, settings.defaultOcrLanguage)
                if (docId != null) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.MERGED_SUCCESS))
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun extractPages(sourceDocumentId: Long, selectedPageIds: Set<Long>, newTitle: String) {
        if (selectedPageIds.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = toolsRepository.extractPagesToNewDocument(
                    sourceDocumentId = sourceDocumentId,
                    selectedPageIds = selectedPageIds,
                    newTitle = newTitle,
                    defaultOcrLanguage = settings.defaultOcrLanguage
                )
                if (docId != null) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.EXTRACTED_SUCCESS))
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun loadEstimatedSize(documentId: Long) {
        viewModelScope.launch {
            _estimatedDocBytes.value = toolsRepository.estimateDocumentSizeBytes(documentId)
        }
    }

    fun compressDocument(documentId: Long, level: CompressionLevel) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val stats = toolsRepository.compressDocument(documentId, level)
                if (stats != null) {
                    _events.emit(ToolsEvent.CompressionDone(stats))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportDirect(documentId: Long, format: ExportFormat) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val result = toolsRepository.exportDocumentDirect(
                    documentId = documentId,
                    format = format,
                    ocrLanguage = settings.defaultOcrLanguage,
                    organizationMode = settings.organizationModeEnabled,
                    searchablePdf = settings.defaultSearchablePdf,
                    pdfQuality = settings.defaultPdfQuality
                )
                if (result != null) {
                    _events.emit(ToolsEvent.ExportReady(result))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun shareDocumentPdf(documentId: Long, title: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val uri = documentRepository.getShareablePdfUri(documentId)
                if (uri != null) {
                    _events.emit(ToolsEvent.ShareReady(uri, "application/pdf", title))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportPdfToImages(documentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = toolsRepository.exportPdfToImages(documentId)
                if (res != null) {
                    _events.emit(ToolsEvent.ImagesExported(res))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportPdfToLongImage(documentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = toolsRepository.exportPdfToLongImage(documentId)
                if (res != null) {
                    _events.emit(ToolsEvent.ExportReady(res))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun preparePrint(documentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val pair = toolsRepository.preparePdfForPrint(documentId, settings.defaultPdfQuality)
                if (pair != null) {
                    _events.emit(ToolsEvent.PrintReady(pair.first, pair.second))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleDocumentLock(documentId: Long, currentlyLocked: Boolean) {
        viewModelScope.launch {
            val settings = settingsRepository.settingsFlow.first()
            if (!currentlyLocked && !settings.hasPinConfigured) {
                _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PIN_REQUIRED_FIRST))
                return@launch
            }
            documentRepository.setDocumentLocked(documentId, !currentlyLocked)
            _events.emit(
                ToolsEvent.ShowMessage(
                    if (!currentlyLocked) ToolMessageKey.DOC_LOCKED else ToolMessageKey.DOC_UNLOCKED
                )
            )
        }
    }

    fun applyStrokesToPage(documentId: Long, pageId: Long, strokes: List<NormalizedStroke>) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = toolsRepository.applyStrokesToPage(documentId, pageId, strokes)
                if (ok) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_SAVED))
                    _events.emit(ToolsEvent.OpenDocument(documentId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun applyWatermark(
        documentId: Long,
        text: String,
        opacity: Float,
        angleDegrees: Float,
        tiled: Boolean,
        allPages: Boolean,
        singlePageId: Long?
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = toolsRepository.applyWatermarkToDocument(
                    documentId = documentId,
                    watermarkText = text,
                    opacity = opacity,
                    angleDegrees = angleDegrees,
                    tiled = tiled,
                    allPages = allPages,
                    singlePageId = singlePageId
                )
                if (ok) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.WATERMARK_APPLIED))
                    _events.emit(ToolsEvent.OpenDocument(documentId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun applyRestorePhoto(documentId: Long, pageId: Long, strength: Float) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = toolsRepository.applyRestorePhotoToPage(documentId, pageId, strength)
                if (ok) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_SAVED))
                    _events.emit(ToolsEvent.OpenDocument(documentId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun splitDocument(sourceDocumentId: Long, groupsOneBased: List<List<Int>>, baseTitle: String) {
        if (groupsOneBased.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val ids = toolsRepository.splitDocumentByGroups(
                    sourceDocumentId = sourceDocumentId,
                    pageGroupsOneBased = groupsOneBased,
                    baseTitle = baseTitle,
                    defaultOcrLanguage = settings.defaultOcrLanguage
                )
                if (ids.isNotEmpty()) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.SPLIT_SUCCESS, ids.size.toString()))
                    _events.emit(ToolsEvent.OpenDocument(ids.first()))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun removePages(documentId: Long, pageIdsToRemove: Set<Long>) {
        if (pageIdsToRemove.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = toolsRepository.removePagesFromDocument(documentId, pageIdsToRemove)
                if (ok) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PAGES_REMOVED))
                    _events.emit(ToolsEvent.OpenDocument(documentId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun rotatePages(documentId: Long, pageIds: Set<Long>, degrees: Int) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = toolsRepository.rotateDocumentPages(documentId, pageIds, degrees)
                if (ok) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PAGES_ROTATED))
                    _events.emit(ToolsEvent.OpenDocument(documentId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addPageNumbers(documentId: Long, position: PageNumberPosition, style: PageNumberStyle) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = toolsRepository.applyPageNumbersToDocument(documentId, position, style)
                if (ok) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.PAGE_NUMBERS_ADDED))
                    _events.emit(ToolsEvent.OpenDocument(documentId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun applyGrayscalePdf(documentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ok = toolsRepository.applyGrayscaleToDocument(documentId)
                if (ok) {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.GRAYSCALE_APPLIED))
                    _events.emit(ToolsEvent.OpenDocument(documentId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportPdfToText(documentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val res = toolsRepository.exportPdfToText(documentId, settings.defaultOcrLanguage)
                if (res != null) {
                    _events.emit(ToolsEvent.ExportReady(res))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun loadPdfInfo(documentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val info = toolsRepository.getPdfInfoSummary(documentId)
                if (info != null) {
                    _events.emit(ToolsEvent.PdfInfoLoaded(info))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun importImagesAsPdf(uris: List<Uri>, targetFolderId: Long? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val settings = settingsRepository.settingsFlow.first()
                val docId = documentRepository.importScanResult(
                    pageUris = uris,
                    pdfUri = null,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    targetFolderId = targetFolderId
                )
                if (docId != null) {
                    val res = toolsRepository.exportDocumentDirect(
                        documentId = docId,
                        format = ExportFormat.PDF,
                        ocrLanguage = settings.defaultOcrLanguage,
                        organizationMode = settings.organizationModeEnabled,
                        searchablePdf = settings.defaultSearchablePdf,
                        pdfQuality = settings.defaultPdfQuality
                    )
                    if (res != null) {
                        _events.emit(ToolsEvent.ExportReady(res))
                    }
                    _events.emit(ToolsEvent.OpenDocument(docId))
                } else {
                    _events.emit(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            } finally {
                _isBusy.value = false
            }
        }
    }
}

