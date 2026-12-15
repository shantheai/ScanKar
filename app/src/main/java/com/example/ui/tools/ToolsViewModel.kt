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
import com.example.data.model.ScanKaroToolId
import com.example.data.repository.DocumentOcrProgress
import com.example.data.repository.DocumentRepository
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.PageNumberResult
import com.example.data.repository.PdfImportOutcome
import com.example.data.repository.SettingsRepository
import com.example.data.repository.TargetKbExportOutcome
import com.example.data.repository.TargetKbProgress
import com.example.data.repository.UnlockPdfOutcome
import com.example.data.security.AppLockSessionManager
import com.example.data.security.AppPinVerifyResult
import com.example.data.security.PinLockManager
import com.example.data.storage.DevicePdfItem
import com.example.data.storage.DevicePdfManager
import com.example.scanner.CompressionStats
import com.example.scanner.ExportFileResult
import com.example.scanner.ImageBatchExportResult
import com.example.scanner.NormalizedStroke
import com.example.scanner.PdfInfoSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/** PERF-01 & ENG-02: Live determinate progress exposed to the Tools busy banner. */
sealed interface ToolOperationProgress {
    data class TargetKb(val progress: TargetKbProgress) : ToolOperationProgress
    data class DocumentOcr(val progress: DocumentOcrProgress) : ToolOperationProgress
}

sealed interface PinVerifyOutcome {
    data object Success : PinVerifyOutcome
    data class Incorrect(val failedAttempts: Int) : PinVerifyOutcome
    data class LockedOut(val remainingSeconds: Long) : PinVerifyOutcome
    data object KeystoreCorrupted : PinVerifyOutcome
}

sealed interface ToolsEvent {
    data class OpenDocument(val documentId: Long) : ToolsEvent
    data class ImportedForTool(val document: DocumentWithDetails, val tool: ScanKaroToolId) : ToolsEvent
    data class ImportedForMerge(val documentId: Long) : ToolsEvent
    data class ExportReady(val result: ExportFileResult) : ToolsEvent
    data class TargetKbCompressionDone(val outcome: TargetKbExportOutcome) : ToolsEvent
    data class ImagesExported(val result: ImageBatchExportResult) : ToolsEvent
    data class PrintReady(val pdfFile: File, val title: String) : ToolsEvent
    data class ShareReady(val uri: Uri, val mimeType: String, val title: String) : ToolsEvent
    data class CompressionDone(val stats: CompressionStats) : ToolsEvent
    data class PdfInfoLoaded(val info: PdfInfoSummary) : ToolsEvent
    data class ShowMessage(val key: ToolMessageKey, val detail: String = "") : ToolsEvent
}

enum class ToolMessageKey {
    PDF_IMPORTED,
    PDF_IMPORTED_PARTIAL,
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
    PAGE_NUMBERS_ALREADY_APPLIED,
    PAGE_NUMBERS_PARTIAL_FAILED,
    GRAYSCALE_APPLIED,
    EDIT_SAVED,
    EDIT_FAILED,
    WATERMARK_APPLIED,
    DOC_LOCKED,
    DOC_UNLOCKED,
    PDF_UNLOCKED,
    PDF_WRONG_PASSWORD,
    PDF_NOT_ENCRYPTED,
    SIGNATURE_SAVED,
    GALLERY_IMPORT_DISABLED,
    PIN_REQUIRED_FIRST,
    OPERATION_CANCELLED,
    OPERATION_FAILED
}

@HiltViewModel
class ToolsViewModel @Inject constructor(
    private val documentRepository: DocumentRepository,
    private val toolsRepository: DocumentToolsRepository,
    private val settingsRepository: SettingsRepository,
    private val pinLockManager: PinLockManager,
    private val appLockSessionManager: AppLockSessionManager,
    private val devicePdfManager: DevicePdfManager
) : ViewModel() {

    private val operationMutex = Mutex()
    @Volatile
    private var activeOperationJob: Job? = null
    private val userCancelledOperation = AtomicBoolean(false)

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _operationProgress = MutableStateFlow<ToolOperationProgress?>(null)
    val operationProgress: StateFlow<ToolOperationProgress?> = _operationProgress.asStateFlow()

    fun cancelActiveOperation() {
        val job = activeOperationJob
        if (job != null && job.isActive) {
            userCancelledOperation.set(true)
            job.cancel()
        }
    }

    private val _isScanningDevicePdfs = MutableStateFlow(false)
    val isScanningDevicePdfs: StateFlow<Boolean> = _isScanningDevicePdfs.asStateFlow()

    private val _devicePdfs = MutableStateFlow<List<DevicePdfItem>>(emptyList())
    val devicePdfs: StateFlow<List<DevicePdfItem>> = _devicePdfs.asStateFlow()

    private val _estimatedDocBytes = MutableStateFlow(0L)
    val estimatedDocBytes: StateFlow<Long> = _estimatedDocBytes.asStateFlow()

    private val _savedSignatures = MutableStateFlow<List<File>>(emptyList())
    val savedSignatures: StateFlow<List<File>> = _savedSignatures.asStateFlow()

    private val _events = Channel<ToolsEvent>(Channel.BUFFERED)
    val events: Flow<ToolsEvent> = _events.receiveAsFlow()

    val allDocuments: StateFlow<List<DocumentWithDetails>> =
        documentRepository.observeDocuments(query = "", folderId = null)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    fun beginExternalIntentFlow() {
        appLockSessionManager.beginExternalIntentFlow()
    }

    fun endExternalIntentFlow() {
        appLockSessionManager.endExternalIntentFlow()
    }

    fun cancelExternalIntentFlow() {
        appLockSessionManager.cancelExternalIntentFlow()
    }

    fun markDocumentUnlocked(documentId: Long) {
        appLockSessionManager.markDocumentUnlocked(documentId)
    }

    fun markDocumentsUnlocked(documentIds: Collection<Long>) {
        documentIds.forEach { appLockSessionManager.markDocumentUnlocked(it) }
    }

    suspend fun remainingLockoutSeconds(): Long = appLockSessionManager.remainingLockoutSeconds()

    suspend fun onBiometricUnlockVerified(): Boolean = appLockSessionManager.onBiometricUnlockVerified()

    fun refreshSavedSignatures() {
        viewModelScope.launch {
            _savedSignatures.value = toolsRepository.listSavedSignatures()
        }
    }

    fun saveSignatureStrokes(strokes: List<NormalizedStroke>) {
        viewModelScope.launch {
            val saved = toolsRepository.saveSignatureStrokes(strokes)
            if (saved != null) {
                _savedSignatures.value = toolsRepository.listSavedSignatures()
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.SIGNATURE_SAVED))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun deleteSavedSignature(file: File) {
        viewModelScope.launch {
            if (toolsRepository.deleteSavedSignature(file)) {
                _savedSignatures.value = toolsRepository.listSavedSignatures()
            }
        }
    }

    fun stampSavedSignature(documentId: Long, pageId: Long, signatureFile: File) {
        runSerializedBusy {
            val ok = toolsRepository.stampSavedSignatureOnPage(documentId, pageId, signatureFile)
            if (ok) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_SAVED))
                _events.send(ToolsEvent.OpenDocument(documentId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_FAILED))
            }
        }
    }

    private inline fun runSerializedBusy(crossinline block: suspend () -> Unit) {
        viewModelScope.launch {
            operationMutex.withLock {
                activeOperationJob = coroutineContext[Job]
                userCancelledOperation.set(false)
                _isBusy.value = true
                _operationProgress.value = null
                try {
                    block()
                } catch (ce: CancellationException) {
                    if (userCancelledOperation.getAndSet(false)) {
                        _events.trySend(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_CANCELLED))
                    }
                    throw ce
                } finally {
                    _operationProgress.value = null
                    _isBusy.value = false
                    if (activeOperationJob === coroutineContext[Job]) {
                        activeOperationJob = null
                    }
                }
            }
        }
    }

    fun refreshDevicePdfs() {
        viewModelScope.launch {
            if (_isScanningDevicePdfs.value) return@launch
            _isScanningDevicePdfs.value = true
            try {
                _devicePdfs.value = devicePdfManager.scanDevicePdfs()
            } finally {
                _isScanningDevicePdfs.value = false
            }
        }
    }

    fun importDevicePdfItem(
        item: DevicePdfItem,
        targetTool: ScanKaroToolId? = null,
        forMerge: Boolean = false,
        targetFolderId: Long? = null
    ) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val outcome = if (item.contentUri != null) {
                toolsRepository.importPdfDocumentDetailed(
                    pdfUri = item.contentUri,
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    targetFolderId = targetFolderId
                )
            } else {
                toolsRepository.importPdfFileDetailed(
                    pdfFile = File(item.filePath),
                    defaultOcrLanguage = settings.defaultOcrLanguage,
                    targetFolderId = targetFolderId
                )
            }
            handleImportedPdfOutcome(outcome, targetTool, forMerge)
        }
    }

    fun importDevicePdfFile(pdfFile: File, targetFolderId: Long? = null) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val outcome = toolsRepository.importPdfFileDetailed(
                pdfFile = pdfFile,
                defaultOcrLanguage = settings.defaultOcrLanguage,
                targetFolderId = targetFolderId
            )
            handleImportedPdfOutcome(outcome, targetTool = null, forMerge = false)
        }
    }

    fun importPdf(pdfUri: Uri, targetFolderId: Long? = null) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val outcome = toolsRepository.importPdfDocumentDetailed(
                pdfUri = pdfUri,
                defaultOcrLanguage = settings.defaultOcrLanguage,
                targetFolderId = targetFolderId
            )
            handleImportedPdfOutcome(outcome, targetTool = null, forMerge = false)
        }
    }

    fun importPdfForTool(pdfUri: Uri, tool: ScanKaroToolId, targetFolderId: Long? = null) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val outcome = toolsRepository.importPdfDocumentDetailed(
                pdfUri = pdfUri,
                defaultOcrLanguage = settings.defaultOcrLanguage,
                targetFolderId = targetFolderId
            )
            handleImportedPdfOutcome(outcome, targetTool = tool, forMerge = false)
        }
    }

    fun importPdfForMerge(pdfUri: Uri, targetFolderId: Long? = null) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val outcome = toolsRepository.importPdfDocumentDetailed(
                pdfUri = pdfUri,
                defaultOcrLanguage = settings.defaultOcrLanguage,
                targetFolderId = targetFolderId
            )
            handleImportedPdfOutcome(outcome, targetTool = null, forMerge = true)
        }
    }

    private suspend fun handleImportedPdfOutcome(
        outcome: PdfImportOutcome?,
        targetTool: ScanKaroToolId?,
        forMerge: Boolean
    ) {
        if (outcome == null) {
            _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PDF_IMPORT_FAILED))
            return
        }
        val docId = outcome.documentId
        val importMsgEvent = if (outcome.hasWarning) {
            ToolsEvent.ShowMessage(
                ToolMessageKey.PDF_IMPORTED_PARTIAL,
                "${outcome.importedPages}/${outcome.totalSourcePages}"
            )
        } else {
            ToolsEvent.ShowMessage(ToolMessageKey.PDF_IMPORTED)
        }
        if (forMerge) {
            _events.send(importMsgEvent)
            _events.send(ToolsEvent.ImportedForMerge(docId))
            return
        }
        if (targetTool != null) {
            if (outcome.hasWarning) {
                _events.send(importMsgEvent)
            }
            val snapshot = documentRepository.getDocumentSnapshot(docId)
            if (snapshot != null) {
                _events.send(ToolsEvent.ImportedForTool(snapshot, targetTool))
                return
            }
        }
        _events.send(importMsgEvent)
        _events.send(ToolsEvent.OpenDocument(docId))
    }

    suspend fun verifyPinWithLockout(pin: String): PinVerifyOutcome {
        return when (val result = appLockSessionManager.verifyPin(pin)) {
            is AppPinVerifyResult.Success -> PinVerifyOutcome.Success
            is AppPinVerifyResult.Incorrect -> PinVerifyOutcome.Incorrect(result.failedAttempts)
            is AppPinVerifyResult.LockedOut -> PinVerifyOutcome.LockedOut(result.remainingSeconds)
            is AppPinVerifyResult.KeystoreCorrupted -> PinVerifyOutcome.KeystoreCorrupted
        }
    }

    fun saveNewPin(pin: String, enableAppLock: Boolean = false, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val creds = pinLockManager.createCredentialsAsync(pin)
            if (creds != null) {
                settingsRepository.savePinCredentials(creds.hash, creds.salt, pin.length)
                if (enableAppLock) settingsRepository.setAppLockEnabled(true)
                onDone(true)
            } else {
                onDone(false)
            }
        }
    }

    fun importBookSpread(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val docId = toolsRepository.importBookSpreadUris(uris, settings.defaultOcrLanguage)
            if (docId != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.BOOK_SPLIT_CREATED))
                _events.send(ToolsEvent.OpenDocument(docId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun importTimestampedPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val docId = toolsRepository.importTimestampedUris(uris, settings.defaultOcrLanguage)
            if (docId != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.TIMESTAMP_CREATED))
                _events.send(ToolsEvent.OpenDocument(docId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun createIdPhotoSheet(portraitUri: Uri, format: IdPhotoFormat, customTitle: String?) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val docId = toolsRepository.createIdPhotoDocument(
                portraitUri = portraitUri,
                format = format,
                defaultOcrLanguage = settings.defaultOcrLanguage,
                customTitle = customTitle
            )
            if (docId != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.ID_PHOTO_CREATED))
                _events.send(ToolsEvent.OpenDocument(docId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun mergeDocuments(documentIds: List<Long>, mergedTitle: String) {
        if (documentIds.size < 2) return
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val docId = toolsRepository.mergeDocuments(documentIds, mergedTitle, settings.defaultOcrLanguage)
            if (docId != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.MERGED_SUCCESS))
                _events.send(ToolsEvent.OpenDocument(docId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun extractPages(sourceDocumentId: Long, selectedPageIds: Set<Long>, newTitle: String) {
        if (selectedPageIds.isEmpty()) return
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val docId = toolsRepository.extractPagesToNewDocument(
                sourceDocumentId = sourceDocumentId,
                selectedPageIds = selectedPageIds,
                newTitle = newTitle,
                defaultOcrLanguage = settings.defaultOcrLanguage
            )
            if (docId != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EXTRACTED_SUCCESS))
                _events.send(ToolsEvent.OpenDocument(docId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun loadEstimatedSize(documentId: Long) {
        viewModelScope.launch {
            _estimatedDocBytes.value = toolsRepository.estimateDocumentSizeBytes(documentId)
        }
    }

    fun compressDocument(documentId: Long, level: CompressionLevel) {
        runSerializedBusy {
            val stats = toolsRepository.compressDocument(documentId, level)
            if (stats != null) {
                _events.send(ToolsEvent.CompressionDone(stats))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun compressDocumentToTargetKb(documentId: Long, targetKb: Int) {
        runSerializedBusy {
            val outcome = toolsRepository.compressDocumentToTargetKb(
                documentId = documentId,
                targetKb = targetKb,
                onProgress = { progress ->
                    _operationProgress.value = ToolOperationProgress.TargetKb(progress)
                }
            )
            if (outcome != null) {
                _events.send(ToolsEvent.TargetKbCompressionDone(outcome))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun protectDocumentAsEncryptedPdf(
        documentId: Long,
        password: String,
        allowContentExtraction: Boolean = true
    ) {
        runSerializedBusy {
            val exported = toolsRepository.protectDocumentAsEncryptedPdf(
                documentId = documentId,
                password = password,
                allowContentExtraction = allowContentExtraction
            )
            if (exported != null) {
                _events.send(ToolsEvent.ExportReady(exported))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    suspend fun inspectPdfProtection(pdfUri: Uri): com.example.scanner.PdfProtectionType =
        toolsRepository.inspectPdfProtectionUri(pdfUri)

    fun unlockEncryptedPdf(pdfUri: Uri, password: String) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            when (val res = toolsRepository.unlockEncryptedPdfUri(pdfUri, password, settings.defaultOcrLanguage)) {
                is UnlockPdfOutcome.Success -> {
                    // V7-HIGH-11b: Keep ExportReady snackbar visible instead of immediately navigating away
                    if (res.exportedFile != null) {
                        _events.send(ToolsEvent.ExportReady(res.exportedFile))
                    } else {
                        _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PDF_UNLOCKED))
                        _events.send(ToolsEvent.OpenDocument(res.documentId))
                    }
                }
                is UnlockPdfOutcome.WrongPassword -> {
                    _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PDF_WRONG_PASSWORD))
                }
                is UnlockPdfOutcome.NotEncrypted -> {
                    _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PDF_NOT_ENCRYPTED))
                }
                is UnlockPdfOutcome.Failed -> {
                    _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            }
        }
    }

    fun mergeExternalPdfsLossless(pdfUris: List<Uri>, mergedTitle: String) {
        if (pdfUris.size < 2) return
        runSerializedBusy {
            val exported = toolsRepository.mergeExternalPdfsLossless(pdfUris, mergedTitle)
            if (exported != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.MERGED_SUCCESS))
                _events.send(ToolsEvent.ExportReady(exported))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun extractExternalPdfPagesLossless(pdfUri: Uri, oneBasedPages: List<Int>, outputTitle: String) {
        if (oneBasedPages.isEmpty()) return
        runSerializedBusy {
            val exported = toolsRepository.extractExternalPdfPagesLossless(pdfUri, oneBasedPages, outputTitle)
            if (exported != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EXTRACTED_SUCCESS))
                _events.send(ToolsEvent.ExportReady(exported))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun rotateExternalPdfLossless(
        pdfUri: Uri,
        degrees: Int,
        outputTitle: String,
        oneBasedPages: Set<Int>? = null
    ) {
        runSerializedBusy {
            val exported = toolsRepository.rotateExternalPdfLossless(pdfUri, degrees, outputTitle, oneBasedPages)
            if (exported != null) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PAGES_ROTATED))
                _events.send(ToolsEvent.ExportReady(exported))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun exportDirect(documentId: Long, format: ExportFormat) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val result = toolsRepository.exportDocumentDirect(
                documentId = documentId,
                format = format,
                ocrLanguage = settings.defaultOcrLanguage,
                organizationMode = settings.organizationModeEnabled,
                searchablePdf = settings.defaultSearchablePdf,
                pdfQuality = settings.defaultPdfQuality,
                onOcrProgress = { progress ->
                    _operationProgress.value = ToolOperationProgress.DocumentOcr(progress)
                }
            )
            if (result != null) {
                _events.send(ToolsEvent.ExportReady(result))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun exportDirectMultiple(documentIds: List<Long>, format: ExportFormat) {
        if (documentIds.isEmpty()) return
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            var lastResult: ExportFileResult? = null
            documentIds.forEach { docId ->
                val res = toolsRepository.exportDocumentDirect(
                    documentId = docId,
                    format = format,
                    ocrLanguage = settings.defaultOcrLanguage,
                    organizationMode = settings.organizationModeEnabled,
                    searchablePdf = settings.defaultSearchablePdf,
                    pdfQuality = settings.defaultPdfQuality,
                    onOcrProgress = { progress ->
                        _operationProgress.value = ToolOperationProgress.DocumentOcr(progress)
                    }
                )
                if (res != null) lastResult = res
            }
            val emitted = lastResult
            if (emitted != null) {
                _events.send(ToolsEvent.ExportReady(emitted))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun shareDocumentPdf(documentId: Long, title: String) {
        runSerializedBusy {
            val uri = documentRepository.getShareablePdfUri(documentId)
            if (uri != null) {
                _events.send(ToolsEvent.ShareReady(uri, "application/pdf", title))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun exportPdfToImages(documentId: Long) {
        runSerializedBusy {
            val res = toolsRepository.exportPdfToImages(documentId)
            if (res != null) {
                _events.send(ToolsEvent.ImagesExported(res))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun exportPdfToLongImage(documentId: Long) {
        runSerializedBusy {
            val res = toolsRepository.exportPdfToLongImage(documentId)
            if (res != null) {
                _events.send(ToolsEvent.ExportReady(res))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun preparePrint(documentId: Long) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val pair = toolsRepository.preparePdfForPrint(documentId, settings.defaultPdfQuality)
            if (pair != null) {
                _events.send(ToolsEvent.PrintReady(pair.first, pair.second))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun toggleDocumentLock(documentId: Long, currentlyLocked: Boolean) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            if (!currentlyLocked && !settings.hasPinConfigured) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PIN_REQUIRED_FIRST))
                return@runSerializedBusy
            }
            documentRepository.setDocumentLocked(documentId, !currentlyLocked)
            _events.send(
                ToolsEvent.ShowMessage(
                    if (!currentlyLocked) ToolMessageKey.DOC_LOCKED else ToolMessageKey.DOC_UNLOCKED
                )
            )
        }
    }

    fun setDocumentsLocked(documentIds: List<Long>, locked: Boolean) {
        if (documentIds.isEmpty()) return
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            if (locked && !settings.hasPinConfigured) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PIN_REQUIRED_FIRST))
                return@runSerializedBusy
            }
            documentIds.forEach { id ->
                documentRepository.setDocumentLocked(id, locked)
            }
            _events.send(
                ToolsEvent.ShowMessage(
                    if (locked) ToolMessageKey.DOC_LOCKED else ToolMessageKey.DOC_UNLOCKED
                )
            )
        }
    }

    fun applyStrokesToPage(documentId: Long, pageId: Long, strokes: List<NormalizedStroke>) {
        applyStrokesToPages(documentId, mapOf(pageId to strokes))
    }

    fun applyStrokesToPages(documentId: Long, strokesByPageId: Map<Long, List<NormalizedStroke>>) {
        runSerializedBusy {
            val ok = toolsRepository.applyStrokesToPages(documentId, strokesByPageId)
            if (ok) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_SAVED))
                _events.send(ToolsEvent.OpenDocument(documentId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_FAILED))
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
        runSerializedBusy {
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
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.WATERMARK_APPLIED))
                _events.send(ToolsEvent.OpenDocument(documentId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_FAILED))
            }
        }
    }

    fun applyRestorePhoto(documentId: Long, pageId: Long, strength: Float) {
        runSerializedBusy {
            val ok = toolsRepository.applyRestorePhotoToPage(documentId, pageId, strength)
            if (ok) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_SAVED))
                _events.send(ToolsEvent.OpenDocument(documentId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.EDIT_FAILED))
            }
        }
    }

    fun splitDocument(sourceDocumentId: Long, groupsOneBased: List<List<Int>>, baseTitle: String) {
        if (groupsOneBased.isEmpty()) return
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val ids = toolsRepository.splitDocumentByGroups(
                sourceDocumentId = sourceDocumentId,
                pageGroupsOneBased = groupsOneBased,
                baseTitle = baseTitle,
                defaultOcrLanguage = settings.defaultOcrLanguage
            )
            if (ids.isNotEmpty()) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.SPLIT_SUCCESS, ids.size.toString()))
                _events.send(ToolsEvent.OpenDocument(ids.first()))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun removePages(documentId: Long, pageIdsToRemove: Set<Long>) {
        if (pageIdsToRemove.isEmpty()) return
        runSerializedBusy {
            val ok = toolsRepository.removePagesFromDocument(documentId, pageIdsToRemove)
            if (ok) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PAGES_REMOVED))
                _events.send(ToolsEvent.OpenDocument(documentId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun rotatePages(documentId: Long, pageIds: Set<Long>, degrees: Int) {
        runSerializedBusy {
            val ok = toolsRepository.rotateDocumentPages(documentId, pageIds, degrees)
            if (ok) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PAGES_ROTATED))
                _events.send(ToolsEvent.OpenDocument(documentId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun addPageNumbers(documentId: Long, position: PageNumberPosition, style: PageNumberStyle) {
        runSerializedBusy {
            when (val result = toolsRepository.applyPageNumbersToDocument(documentId, position, style)) {
                is PageNumberResult.Success -> {
                    _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PAGE_NUMBERS_ADDED))
                    _events.send(ToolsEvent.OpenDocument(documentId))
                }
                PageNumberResult.AlreadyNumbered -> {
                    _events.send(ToolsEvent.ShowMessage(ToolMessageKey.PAGE_NUMBERS_ALREADY_APPLIED))
                }
                is PageNumberResult.PartialFailure -> {
                    _events.send(
                        ToolsEvent.ShowMessage(
                            ToolMessageKey.PAGE_NUMBERS_PARTIAL_FAILED,
                            "${result.stampedCount}/${result.stampedCount + result.failedCount}"
                        )
                    )
                    _events.send(ToolsEvent.OpenDocument(documentId))
                }
                PageNumberResult.Failed -> {
                    _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
                }
            }
        }
    }

    fun applyGrayscalePdf(documentId: Long) {
        runSerializedBusy {
            val ok = toolsRepository.applyGrayscaleToDocument(documentId)
            if (ok) {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.GRAYSCALE_APPLIED))
                _events.send(ToolsEvent.OpenDocument(documentId))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun exportPdfToText(documentId: Long) {
        runSerializedBusy {
            val settings = settingsRepository.settingsFlow.first()
            val res = toolsRepository.exportPdfToText(
                documentId = documentId,
                ocrLanguage = settings.defaultOcrLanguage,
                onOcrProgress = { progress ->
                    _operationProgress.value = ToolOperationProgress.DocumentOcr(progress)
                }
            )
            if (res != null) {
                _events.send(ToolsEvent.ExportReady(res))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun loadPdfInfo(documentId: Long) {
        runSerializedBusy {
            val info = toolsRepository.getPdfInfoSummary(documentId)
            if (info != null) {
                _events.send(ToolsEvent.PdfInfoLoaded(info))
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }

    fun importImagesAsPdf(uris: List<Uri>, targetFolderId: Long? = null) {
        if (uris.isEmpty()) return
        runSerializedBusy {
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
                    // V7-HIGH-11b: Preserve ExportReady snackbar with Share action instead of discarding via immediate navigation
                    _events.send(ToolsEvent.ExportReady(res))
                } else {
                    _events.send(ToolsEvent.OpenDocument(docId))
                }
            } else {
                _events.send(ToolsEvent.ShowMessage(ToolMessageKey.OPERATION_FAILED))
            }
        }
    }
}
