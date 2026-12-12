package com.example.ui.viewer

import android.app.Activity
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.example.ads.AdManager
import com.example.data.local.entity.FolderEntity
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.OcrLanguage
import com.example.data.repository.DocumentRepository
import com.example.ocr.OcrEngine
import com.example.ocr.OcrResult
import com.example.scanner.PdfExportResult
import com.example.ui.navigation.DocumentViewerRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface OcrOverlayState {
    data object Idle : OcrOverlayState
    data object Running : OcrOverlayState
    data class Content(
        val text: String,
        val resolvedLanguage: OcrLanguage?
    ) : OcrOverlayState
    data object EmptyPage : OcrOverlayState
    data class Error(val message: String) : OcrOverlayState
}

data class DocumentViewerUiState(
    val documentDetails: DocumentWithDetails? = null,
    val folders: List<FolderEntity> = emptyList(),
    val isProcessing: Boolean = false,
    val imageCacheVersion: Long = 0L,
    val ocrOverlayState: OcrOverlayState = OcrOverlayState.Idle,
    val selectedOcrLanguage: OcrLanguage = OcrLanguage.ENGLISH
)

sealed interface DocumentViewerEvent {
    data object DocumentDeleted : DocumentViewerEvent
    data class PdfExported(val result: PdfExportResult) : DocumentViewerEvent
    data object PdfExportFailed : DocumentViewerEvent
    data class ShareFile(val uri: Uri, val mimeType: String, val title: String) : DocumentViewerEvent
    data object ShareFailed : DocumentViewerEvent
    data object RotateFailed : DocumentViewerEvent
}

@HiltViewModel
class DocumentViewerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val ocrEngine: OcrEngine,
    private val adManager: AdManager
) : ViewModel() {

    private val route = savedStateHandle.toRoute<DocumentViewerRoute>()
    private val documentId: Long = route.documentId

    private val isProcessingFlow = MutableStateFlow(false)
    private val imageCacheVersionFlow = MutableStateFlow(0L)
    private val ocrOverlayStateFlow = MutableStateFlow<OcrOverlayState>(OcrOverlayState.Idle)
    private val selectedOcrLanguageFlow = MutableStateFlow<OcrLanguage?>(null)

    private val _events = MutableSharedFlow<DocumentViewerEvent>()
    val events = _events.asSharedFlow()

    val uiState: StateFlow<DocumentViewerUiState> = combine(
        documentRepository.observeDocument(documentId),
        documentRepository.observeFolders(),
        isProcessingFlow,
        imageCacheVersionFlow,
        combine(ocrOverlayStateFlow, selectedOcrLanguageFlow) { ocr, lang -> ocr to lang }
    ) { docDetails, folders, busy, cacheVersion, (ocrState, langOverride) ->
        val resolvedLang = langOverride
            ?: OcrLanguage.fromKey(docDetails?.document?.ocrLanguage)
        DocumentViewerUiState(
            documentDetails = docDetails,
            folders = folders,
            isProcessing = busy,
            imageCacheVersion = cacheVersion,
            ocrOverlayState = ocrState,
            selectedOcrLanguage = resolvedLang
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DocumentViewerUiState()
    )

    fun renameDocument(newTitle: String) {
        viewModelScope.launch {
            documentRepository.renameDocument(documentId, newTitle)
        }
    }

    fun updateTags(tags: List<String>) {
        viewModelScope.launch {
            documentRepository.updateDocumentTags(documentId, tags)
        }
    }

    fun moveToFolder(folderId: Long?) {
        viewModelScope.launch {
            documentRepository.moveDocumentsToFolder(listOf(documentId), folderId)
        }
    }

    fun createFolderAndMove(folderName: String) {
        viewModelScope.launch {
            val newId = documentRepository.createFolder(folderName)
            if (newId != null) {
                documentRepository.moveDocumentsToFolder(listOf(documentId), newId)
            }
        }
    }

    fun rotatePage(pageId: Long) {
        viewModelScope.launch {
            isProcessingFlow.value = true
            try {
                val ok = documentRepository.rotatePage(documentId, pageId)
                if (ok) {
                    imageCacheVersionFlow.value = System.currentTimeMillis()
                } else {
                    _events.emit(DocumentViewerEvent.RotateFailed)
                }
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    fun deletePage(pageId: Long) {
        viewModelScope.launch {
            isProcessingFlow.value = true
            try {
                val deletedEntireDoc = documentRepository.deletePage(documentId, pageId)
                if (deletedEntireDoc) {
                    _events.emit(DocumentViewerEvent.DocumentDeleted)
                }
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    fun reorderPages(orderedPageIds: List<Long>) {
        viewModelScope.launch {
            isProcessingFlow.value = true
            try {
                documentRepository.reorderPages(documentId, orderedPageIds)
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    fun deleteDocument() {
        viewModelScope.launch {
            isProcessingFlow.value = true
            try {
                documentRepository.deleteDocuments(listOf(documentId))
                _events.emit(DocumentViewerEvent.DocumentDeleted)
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    fun setOcrLanguage(language: OcrLanguage) {
        selectedOcrLanguageFlow.value = language
        viewModelScope.launch {
            documentRepository.updateDocumentOcrLanguage(documentId, language)
        }
    }

    fun openOcrForPage(pageIndex: Int, forceRefresh: Boolean = false) {
        val page = uiState.value.documentDetails?.orderedPages?.getOrNull(pageIndex) ?: return
        if (!forceRefresh && page.extractedText.isNotBlank()) {
            ocrOverlayStateFlow.value = OcrOverlayState.Content(
                text = page.extractedText,
                resolvedLanguage = null
            )
            return
        }

        val language = uiState.value.selectedOcrLanguage
        viewModelScope.launch {
            ocrOverlayStateFlow.value = OcrOverlayState.Running
            when (val result = ocrEngine.recognize(page.imagePath, language)) {
                is OcrResult.Success -> {
                    documentRepository.savePageOcrText(documentId, page.id, result.text)
                    ocrOverlayStateFlow.value = OcrOverlayState.Content(
                        text = result.text,
                        resolvedLanguage = result.resolvedLanguage
                    )
                }

                OcrResult.Empty -> {
                    ocrOverlayStateFlow.value = OcrOverlayState.EmptyPage
                }

                is OcrResult.Error -> {
                    ocrOverlayStateFlow.value = OcrOverlayState.Error(result.message)
                }
            }
        }
    }

    fun resetOcrOverlay() {
        ocrOverlayStateFlow.value = OcrOverlayState.Idle
    }

    fun exportPdf(activity: Activity?) {
        viewModelScope.launch {
            isProcessingFlow.value = true
            try {
                val result = documentRepository.exportPdfToDownloads(documentId)
                if (result != null) {
                    adManager.onPdfExported(activity)
                    _events.emit(DocumentViewerEvent.PdfExported(result))
                } else {
                    _events.emit(DocumentViewerEvent.PdfExportFailed)
                }
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    fun sharePdf() {
        val title = uiState.value.documentDetails?.document?.title ?: "ScanKar"
        viewModelScope.launch {
            isProcessingFlow.value = true
            try {
                val uri = documentRepository.getShareablePdfUri(documentId)
                if (uri != null) {
                    _events.emit(
                        DocumentViewerEvent.ShareFile(
                            uri = uri,
                            mimeType = "application/pdf",
                            title = "$title.pdf"
                        )
                    )
                } else {
                    _events.emit(DocumentViewerEvent.ShareFailed)
                }
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    fun sharePageImage(pageIndex: Int) {
        val docDetails = uiState.value.documentDetails ?: return
        val page = docDetails.orderedPages.getOrNull(pageIndex) ?: return
        viewModelScope.launch {
            val uri = documentRepository.getShareableImageUri(page.imagePath)
            if (uri != null) {
                _events.emit(
                    DocumentViewerEvent.ShareFile(
                        uri = uri,
                        mimeType = "image/jpeg",
                        title = "${docDetails.document.title}_p${pageIndex + 1}.jpg"
                    )
                )
            } else {
                _events.emit(DocumentViewerEvent.ShareFailed)
            }
        }
    }
}
