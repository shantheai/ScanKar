package com.example.ui.main

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.ExportFormat
import com.example.data.model.PageEditMode
import com.example.data.model.ScanKaroToolId
import com.example.data.model.ScanStudioMode
import com.example.data.model.ToolCategory
import com.example.data.repository.AppSettings
import com.example.scanner.DocumentPrintHelper
import com.example.scanner.PdfInfoSummary
import com.example.scanner.ShareIntentHelper
import com.example.ui.common.BarcodeResultsBottomSheet
import com.example.ui.common.ConfirmDeleteDialog
import com.example.ui.common.CreateFolderDialog
import com.example.ui.common.IdCardCaptureSheet
import com.example.ui.common.MoveToFolderBottomSheet
import com.example.ui.common.PinEntryDialog
import com.example.ui.common.PinSetupDialog
import com.example.ui.common.QuickScanActionsSheet
import com.example.ui.common.RenameDocumentDialog
import com.example.ui.common.ToolOperationProgressBanner
import com.example.ui.files.DevicePdfManagerSheet
import com.example.ui.home.HomeEvent
import com.example.ui.home.HomeMessageKey
import com.example.ui.home.HomeTabContent
import com.example.ui.home.HomeViewModel
import com.example.ui.library.LibraryTabContent
import com.example.ui.onboarding.OnboardingScreen
import com.example.ui.settings.SettingsTabContent
import com.example.ui.settings.formatReadableBytes
import com.example.ui.tools.AddPageNumbersSheet
import com.example.ui.tools.CompressDocumentSheet
import com.example.ui.tools.DocumentPickerSheet
import com.example.ui.tools.ExtractPagesSheet
import com.example.ui.tools.IdPhotoMakerSheet
import com.example.ui.tools.MergeDocumentsSheet
import com.example.ui.tools.PageCanvasEditorDialog
import com.example.ui.tools.PdfInfoDialog
import com.example.ui.tools.PinVerifyOutcome
import com.example.ui.tools.RemovePagesSheet
import com.example.ui.tools.RotatePdfSheet
import com.example.ui.tools.SplitPdfSheet
import com.example.ui.tools.ToolMessageKey
import com.example.ui.tools.ToolsEvent
import com.example.ui.tools.ToolsTabContent
import com.example.ui.tools.ToolsViewModel
import android.net.Uri
import com.example.data.security.BiometricHelper
import com.example.ui.tools.ProtectPdfOptionsDialog
import com.example.ui.tools.UnlockPdfPasswordDialog
import kotlinx.coroutines.launch

enum class MainTab {
    HOME,
    FILES,
    TOOLS,
    ME
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainShellScreen(
    loadedAppSettings: AppSettings,
    pendingOrgActivationCode: String? = null,
    onConsumeOrgActivationCode: () -> Unit = {},
    onOpenDocument: (Long, Int) -> Unit,
    onOpenDocumentReorder: (Long) -> Unit = { onOpenDocument(it, 0) },
    onOpenMoreSettings: () -> Unit,
    onOpenPdfTools: () -> Unit,
    onOpenScanStudio: (ScanStudioMode) -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
    toolsViewModel: ToolsViewModel = hiltViewModel()
) {
    val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val allDocuments by toolsViewModel.allDocuments.collectAsStateWithLifecycle()
    val isToolBusy by toolsViewModel.isBusy.collectAsStateWithLifecycle()
    val toolOperationProgress by toolsViewModel.operationProgress.collectAsStateWithLifecycle()
    val estimatedDocBytes by toolsViewModel.estimatedDocBytes.collectAsStateWithLifecycle()
    val devicePdfs by toolsViewModel.devicePdfs.collectAsStateWithLifecycle()
    val isScanningDevicePdfs by toolsViewModel.isScanningDevicePdfs.collectAsStateWithLifecycle()
    val savedSignatures by toolsViewModel.savedSignatures.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    if (!loadedAppSettings.hasCompletedOnboarding) {
        OnboardingScreen(
            currentLanguage = loadedAppSettings.appLanguage,
            onSelectLanguage = { homeViewModel.setAppLanguage(it) },
            onComplete = { homeViewModel.completeOnboarding() }
        )
        return
    }

    var currentTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    var toolsTargetCategory by rememberSaveable { mutableStateOf<ToolCategory?>(null) }

    LaunchedEffect(pendingOrgActivationCode) {
        if (pendingOrgActivationCode != null) {
            currentTab = MainTab.ME
        }
    }

    // Standard sheets & dialogs
    var showQuickActionsSheet by remember { mutableStateOf(false) }
    var showIdCardSheet by remember { mutableStateOf(false) }
    var showIdPhotoSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showMoveSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // Tool workflow states
    var showDevicePdfSheet by remember { mutableStateOf(false) }
    var pendingPickerTool by remember { mutableStateOf<ScanKaroToolId?>(null) }
    var pendingImportForTool by remember { mutableStateOf<ScanKaroToolId?>(null) }
    var showMergeSheet by remember { mutableStateOf(false) }
    var mergePreselectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var extractTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var splitTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var removeTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var rotateTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var pageNumberTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var compressTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var protectTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var unlockPdfUri by remember { mutableStateOf<Uri?>(null) }
    var canvasEditorState by remember { mutableStateOf<Pair<DocumentWithDetails, PageEditMode>?>(null) }
    var renameTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var pendingPinAction by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var pinDialogError by remember { mutableStateOf<String?>(null) }
    var pinLockoutSeconds by remember { mutableStateOf(0L) }
    var isVerifyingPin by remember { mutableStateOf(false) }
    var showPinSetupForLockIds by remember { mutableStateOf<List<Long>?>(null) }
    var pdfInfoSummary by remember { mutableStateOf<PdfInfoSummary?>(null) }

    BackHandler(enabled = uiState.isSelectionMode || currentTab != MainTab.HOME) {
        if (uiState.isSelectionMode) {
            homeViewModel.clearSelection()
        } else {
            currentTab = MainTab.HOME
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        toolsViewModel.endExternalIntentFlow()
        if (uris.isNotEmpty()) homeViewModel.importGalleryUris(uris)
    }

    val imagesToPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        toolsViewModel.endExternalIntentFlow()
        if (uris.isNotEmpty()) toolsViewModel.importImagesAsPdf(uris, uiState.selectedFolderId)
    }

    val pdfImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        toolsViewModel.endExternalIntentFlow()
        if (uri != null) toolsViewModel.importPdf(uri, uiState.selectedFolderId)
    }

    val toolImportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        toolsViewModel.endExternalIntentFlow()
        val tool = pendingImportForTool
        pendingImportForTool = null
        if (uri != null && tool != null) {
            toolsViewModel.importPdfForTool(uri, tool, uiState.selectedFolderId)
        }
    }

    val mergeImportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        toolsViewModel.endExternalIntentFlow()
        if (uri != null) {
            toolsViewModel.importPdfForMerge(uri, uiState.selectedFolderId)
        }
    }

    val unlockPdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        toolsViewModel.endExternalIntentFlow()
        if (uri != null) {
            unlockPdfUri = uri
        }
    }

    val losslessMergePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        toolsViewModel.endExternalIntentFlow()
        if (uris.size >= 2) {
            showMergeSheet = false
            toolsViewModel.mergeExternalPdfsLossless(uris, "Merged_PDF")
        } else if (uris.size == 1) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.merge_external_need_two_msg))
            }
        }
    }

    fun resolveSelectedDocs(ids: Set<Long>): Pair<List<DocumentWithDetails>, Boolean> {
        val byId = LinkedHashMap<Long, DocumentWithDetails>()
        allDocuments.forEach { byId[it.document.id] = it }
        uiState.documents.forEach { if (!byId.containsKey(it.document.id)) byId[it.document.id] = it }
        uiState.recentDocuments.forEach { if (!byId.containsKey(it.document.id)) byId[it.document.id] = it }
        val resolved = ids.mapNotNull { byId[it] }
        return resolved to (resolved.size < ids.size)
    }

    fun runWithPinGateIfLocked(
        items: List<DocumentWithDetails>,
        subtitle: String,
        forcePinGate: Boolean = false,
        allIdsForUnlock: List<Long> = emptyList(),
        action: () -> Unit
    ) {
        val lockedIds = items.filter { it.document.isLocked }.map { it.document.id }
        val unlockIds = (lockedIds + allIdsForUnlock).distinct()
        if ((lockedIds.isNotEmpty() || forcePinGate) && loadedAppSettings.hasPinConfigured) {
            pinDialogError = null
            scope.launch {
                pinLockoutSeconds = toolsViewModel.remainingLockoutSeconds()
            }
            pendingPinAction = subtitle to {
                if (unlockIds.isNotEmpty()) {
                    toolsViewModel.markDocumentsUnlocked(unlockIds)
                }
                action()
            }
        } else {
            action()
        }
    }

    fun openDocumentWithLockCheck(item: DocumentWithDetails) {
        runWithPinGateIfLocked(listOf(item), item.document.title) {
            if (item.document.isLocked) {
                toolsViewModel.markDocumentUnlocked(item.document.id)
            }
            onOpenDocument(item.document.id, 0)
        }
    }

    fun executeToolOnUnlockedDocument(tool: ScanKaroToolId, item: DocumentWithDetails) {
        val docId = item.document.id
        when (tool) {
            ScanKaroToolId.EXTRACT_TEXT -> {
                if (item.document.isLocked) toolsViewModel.markDocumentUnlocked(docId)
                onOpenDocument(docId, 1)
            }
            ScanKaroToolId.REORDER_PAGES -> {
                if (item.document.isLocked) toolsViewModel.markDocumentUnlocked(docId)
                onOpenDocumentReorder(docId)
            }
            ScanKaroToolId.TO_WORD -> toolsViewModel.exportDirect(docId, ExportFormat.WORD)
            ScanKaroToolId.TO_EXCEL -> toolsViewModel.exportDirect(docId, ExportFormat.EXCEL)
            ScanKaroToolId.TO_PPT -> toolsViewModel.exportDirect(docId, ExportFormat.PPTX)
            ScanKaroToolId.PDF_TO_IMAGES -> toolsViewModel.exportPdfToImages(docId)
            ScanKaroToolId.PDF_TO_LONG_IMAGE -> toolsViewModel.exportPdfToLongImage(docId)
            ScanKaroToolId.PDF_TO_TEXT -> toolsViewModel.exportPdfToText(docId)
            ScanKaroToolId.SIGN -> {
                toolsViewModel.refreshSavedSignatures()
                canvasEditorState = item to PageEditMode.SIGN
            }
            ScanKaroToolId.ADD_WATERMARK -> canvasEditorState = item to PageEditMode.WATERMARK
            ScanKaroToolId.SMART_ERASE -> canvasEditorState = item to PageEditMode.SMART_ERASE
            ScanKaroToolId.ERASE_MARKS -> canvasEditorState = item to PageEditMode.ERASE_MARKS
            ScanKaroToolId.RESTORE_PHOTO -> canvasEditorState = item to PageEditMode.RESTORE_PHOTO
            ScanKaroToolId.SPLIT_PDF -> splitTargetDoc = item
            ScanKaroToolId.EXTRACT_PDF_PAGES -> extractTargetDoc = item
            ScanKaroToolId.REMOVE_PAGES -> removeTargetDoc = item
            ScanKaroToolId.ROTATE_PDF -> rotateTargetDoc = item
            ScanKaroToolId.ADD_PAGE_NUMBERS -> pageNumberTargetDoc = item
            ScanKaroToolId.GRAYSCALE_PDF -> toolsViewModel.applyGrayscalePdf(docId)
            ScanKaroToolId.PDF_INFO -> toolsViewModel.loadPdfInfo(docId)
            ScanKaroToolId.COMPRESS -> {
                toolsViewModel.loadEstimatedSize(docId)
                compressTargetDoc = item
            }
            ScanKaroToolId.LOCK_DOC -> {
                protectTargetDoc = item
            }
            ScanKaroToolId.UNLOCK_PDF -> {
                toolsViewModel.beginExternalIntentFlow()
                unlockPdfPickerLauncher.launch(arrayOf("application/pdf"))
            }
            ScanKaroToolId.PRINT -> toolsViewModel.preparePrint(docId)
            // Capture/import tools are dispatched directly before picker
            ScanKaroToolId.SMART_SCAN,
            ScanKaroToolId.ID_CARDS,
            ScanKaroToolId.ID_PHOTO_MAKER,
            ScanKaroToolId.BOOK_SPLIT,
            ScanKaroToolId.SLIDES,
            ScanKaroToolId.WHITEBOARD,
            ScanKaroToolId.QUESTION_SET,
            ScanKaroToolId.TIMESTAMP,
            ScanKaroToolId.MEGA_SCAN,
            ScanKaroToolId.IMPORT_IMAGES,
            ScanKaroToolId.IMPORT_FILES,
            ScanKaroToolId.IMAGES_TO_PDF,
            ScanKaroToolId.MERGE_FILES,
            ScanKaroToolId.SCAN_CODE -> Unit
        }
    }

    fun executeToolOnDocument(tool: ScanKaroToolId, item: DocumentWithDetails) {
        runWithPinGateIfLocked(listOf(item), item.document.title) {
            executeToolOnUnlockedDocument(tool, item)
        }
    }

    fun dispatchTool(tool: ScanKaroToolId) {
        if (isToolBusy) return
        when (tool) {
            ScanKaroToolId.SMART_SCAN -> onOpenScanStudio(ScanStudioMode.SINGLE)
            ScanKaroToolId.MEGA_SCAN -> onOpenScanStudio(ScanStudioMode.MEGA_SCAN)
            ScanKaroToolId.SLIDES -> onOpenScanStudio(ScanStudioMode.SLIDES)
            ScanKaroToolId.WHITEBOARD -> onOpenScanStudio(ScanStudioMode.WHITEBOARD)
            ScanKaroToolId.QUESTION_SET -> onOpenScanStudio(ScanStudioMode.QUESTION_SET)
            ScanKaroToolId.BOOK_SPLIT -> onOpenScanStudio(ScanStudioMode.BOOK)
            ScanKaroToolId.TIMESTAMP -> onOpenScanStudio(ScanStudioMode.TIMESTAMP)
            ScanKaroToolId.ID_CARDS -> onOpenScanStudio(ScanStudioMode.ID_CARDS)
            ScanKaroToolId.SCAN_CODE -> onOpenScanStudio(ScanStudioMode.SCAN_CODE)
            ScanKaroToolId.IMPORT_IMAGES -> {
                if (!loadedAppSettings.allowGalleryImport) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.tool_gallery_import_disabled))
                    }
                    return
                }
                toolsViewModel.beginExternalIntentFlow()
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
            ScanKaroToolId.IMAGES_TO_PDF -> {
                if (!loadedAppSettings.allowGalleryImport) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.tool_gallery_import_disabled))
                    }
                    return
                }
                toolsViewModel.beginExternalIntentFlow()
                imagesToPdfPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
            ScanKaroToolId.IMPORT_FILES -> {
                toolsViewModel.beginExternalIntentFlow()
                pdfImportLauncher.launch(arrayOf("application/pdf"))
            }
            ScanKaroToolId.UNLOCK_PDF -> {
                toolsViewModel.beginExternalIntentFlow()
                unlockPdfPickerLauncher.launch(arrayOf("application/pdf"))
            }
            ScanKaroToolId.ID_PHOTO_MAKER -> {
                if (!loadedAppSettings.allowGalleryImport) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.tool_gallery_import_disabled))
                    }
                    return
                }
                showIdPhotoSheet = true
            }
            ScanKaroToolId.MERGE_FILES -> {
                mergePreselectedIds = emptySet()
                showMergeSheet = true
            }
            ScanKaroToolId.EXTRACT_TEXT,
            ScanKaroToolId.TO_WORD,
            ScanKaroToolId.TO_EXCEL,
            ScanKaroToolId.TO_PPT,
            ScanKaroToolId.PDF_TO_IMAGES,
            ScanKaroToolId.PDF_TO_LONG_IMAGE,
            ScanKaroToolId.PDF_TO_TEXT,
            ScanKaroToolId.SIGN,
            ScanKaroToolId.ADD_WATERMARK,
            ScanKaroToolId.SMART_ERASE,
            ScanKaroToolId.ERASE_MARKS,
            ScanKaroToolId.RESTORE_PHOTO,
            ScanKaroToolId.SPLIT_PDF,
            ScanKaroToolId.EXTRACT_PDF_PAGES,
            ScanKaroToolId.REMOVE_PAGES,
            ScanKaroToolId.REORDER_PAGES,
            ScanKaroToolId.ROTATE_PDF,
            ScanKaroToolId.ADD_PAGE_NUMBERS,
            ScanKaroToolId.GRAYSCALE_PDF,
            ScanKaroToolId.LOCK_DOC,
            ScanKaroToolId.COMPRESS,
            ScanKaroToolId.PDF_INFO,
            ScanKaroToolId.PRINT -> pendingPickerTool = tool
        }
    }

    fun handleMultiSelectMerge() {
        val ids = uiState.selectedDocumentIds
        val (selectedDocs, hasMissing) = resolveSelectedDocs(ids)
        runWithPinGateIfLocked(
            items = selectedDocs,
            subtitle = context.getString(R.string.tool_merge_files),
            forcePinGate = hasMissing,
            allIdsForUnlock = if (hasMissing) ids.toList() else emptyList()
        ) {
            mergePreselectedIds = ids
            homeViewModel.clearSelection()
            showMergeSheet = true
        }
    }

    fun handleMultiSelectMove() {
        val ids = uiState.selectedDocumentIds
        val (selectedDocs, hasMissing) = resolveSelectedDocs(ids)
        runWithPinGateIfLocked(
            items = selectedDocs,
            subtitle = context.getString(R.string.action_move),
            forcePinGate = hasMissing,
            allIdsForUnlock = if (hasMissing) ids.toList() else emptyList()
        ) {
            showMoveSheet = true
        }
    }

    fun handleMultiSelectExport() {
        val selectedIds = uiState.selectedDocumentIds
        val (selectedDocs, hasMissing) = resolveSelectedDocs(selectedIds)
        val ids = if (hasMissing) selectedIds.toList() else selectedDocs.map { it.document.id }
        if (ids.isEmpty()) return
        runWithPinGateIfLocked(
            items = selectedDocs,
            subtitle = context.getString(R.string.action_export),
            forcePinGate = hasMissing,
            allIdsForUnlock = if (hasMissing) ids else emptyList()
        ) {
            homeViewModel.clearSelection()
            toolsViewModel.exportDirectMultiple(ids, ExportFormat.PDF)
        }
    }

    fun handleMultiSelectLock() {
        val selectedIds = uiState.selectedDocumentIds
        val (selectedDocs, hasMissing) = resolveSelectedDocs(selectedIds)
        val ids = if (hasMissing) selectedIds.toList() else selectedDocs.map { it.document.id }
        if (ids.isEmpty()) return
        val shouldLock = !hasMissing && selectedDocs.any { !it.document.isLocked }
        if (shouldLock) {
            if (!loadedAppSettings.hasPinConfigured) {
                homeViewModel.clearSelection()
                showPinSetupForLockIds = ids
            } else {
                homeViewModel.clearSelection()
                toolsViewModel.setDocumentsLocked(ids, locked = true)
            }
        } else {
            runWithPinGateIfLocked(
                items = selectedDocs,
                subtitle = context.getString(R.string.tool_lock),
                forcePinGate = hasMissing,
                allIdsForUnlock = ids
            ) {
                homeViewModel.clearSelection()
                toolsViewModel.setDocumentsLocked(ids, locked = false)
            }
        }
    }

    fun handleMultiSelectDelete() {
        val ids = uiState.selectedDocumentIds
        val (selectedDocs, hasMissing) = resolveSelectedDocs(ids)
        runWithPinGateIfLocked(
            items = selectedDocs,
            subtitle = context.getString(R.string.action_delete),
            forcePinGate = hasMissing,
            allIdsForUnlock = if (hasMissing) ids.toList() else emptyList()
        ) {
            showDeleteConfirm = true
        }
    }

    fun handleMultiSelectRename() {
        val ids = uiState.selectedDocumentIds
        if (ids.size != 1) return
        val (selectedDocs, hasMissing) = resolveSelectedDocs(ids)
        val target = selectedDocs.firstOrNull() ?: return
        runWithPinGateIfLocked(
            items = listOf(target),
            subtitle = target.document.title,
            forcePinGate = hasMissing,
            allIdsForUnlock = listOf(target.document.id)
        ) {
            homeViewModel.clearSelection()
            renameTargetDoc = target
        }
    }

    fun handleMultiSelectShare() {
        val ids = uiState.selectedDocumentIds
        if (ids.size != 1) return
        val (selectedDocs, hasMissing) = resolveSelectedDocs(ids)
        val target = selectedDocs.firstOrNull() ?: return
        runWithPinGateIfLocked(
            items = listOf(target),
            subtitle = target.document.title,
            forcePinGate = hasMissing,
            allIdsForUnlock = listOf(target.document.id)
        ) {
            homeViewModel.clearSelection()
            toolsViewModel.shareDocumentPdf(target.document.id, target.document.title)
        }
    }

    LaunchedEffect(Unit) {
        homeViewModel.events.collect { event ->
            when (event) {
                is HomeEvent.OpenDocument -> onOpenDocument(event.documentId, 0)
                is HomeEvent.ShowUndoDelete -> scope.launch {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.library_deleted_undo_msg, event.title),
                        actionLabel = context.getString(R.string.action_undo),
                        duration = SnackbarDuration.Long
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        homeViewModel.undoSwipeDelete(event.documentId)
                    } else {
                        homeViewModel.commitPendingDelete(event.documentId)
                    }
                }
                is HomeEvent.ExportReady -> scope.launch {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.export_saved_toast, event.result.fileName),
                        actionLabel = context.getString(R.string.action_open),
                        duration = SnackbarDuration.Long
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        toolsViewModel.beginExternalIntentFlow()
                        ShareIntentHelper.openExportedFile(context, event.result.shareUri, event.result.mimeType)
                    }
                }
                is HomeEvent.ShowMessage -> scope.launch {
                    val msg = when (event.messageKey) {
                        HomeMessageKey.SCAN_IMPORTED -> context.getString(R.string.home_scan_saved)
                        HomeMessageKey.ID_CARD_CREATED -> context.getString(R.string.id_card_created_toast)
                        HomeMessageKey.SCAN_FAILED -> context.getString(R.string.home_scan_failed)
                        HomeMessageKey.DOCUMENTS_DELETED -> context.getString(R.string.home_deleted_message)
                        HomeMessageKey.DOCUMENTS_MOVED -> context.getString(R.string.home_moved_message)
                        HomeMessageKey.DOCUMENT_RENAMED -> context.getString(R.string.viewer_renamed)
                        HomeMessageKey.FOLDER_CREATED -> context.getString(R.string.home_folder_created, event.detail)
                        HomeMessageKey.NO_BARCODE_FOUND -> context.getString(R.string.barcode_none_found)
                        HomeMessageKey.BARCODE_SCAN_FAILED -> context.getString(R.string.barcode_scan_failed)
                        HomeMessageKey.EXPORT_FAILED -> context.getString(R.string.viewer_export_failed)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        toolsViewModel.events.collect { event ->
            when (event) {
                is ToolsEvent.OpenDocument -> onOpenDocument(event.documentId, 0)
                is ToolsEvent.ImportedForTool -> {
                    executeToolOnUnlockedDocument(event.tool, event.document)
                }
                is ToolsEvent.ImportedForMerge -> {
                    mergePreselectedIds = mergePreselectedIds + event.documentId
                    showMergeSheet = true
                }
                is ToolsEvent.ExportReady -> scope.launch {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.export_saved_toast, event.result.fileName),
                        actionLabel = context.getString(R.string.action_share),
                        duration = SnackbarDuration.Long
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        toolsViewModel.beginExternalIntentFlow()
                        ShareIntentHelper.shareFileSystemChooser(
                            context = context,
                            uri = event.result.shareUri,
                            mimeType = event.result.mimeType,
                            title = event.result.fileName,
                            chooserTitle = context.getString(R.string.action_share)
                        )
                    }
                }
                is ToolsEvent.TargetKbCompressionDone -> scope.launch {
                    val comp = event.outcome.compressionResult
                    val msg = context.getString(
                        if (comp.metTarget) R.string.compress_target_done_msg else R.string.compress_target_best_effort_msg,
                        formatReadableBytes(comp.finalBytes),
                        comp.targetKb
                    )
                    val res = snackbarHostState.showSnackbar(
                        message = msg,
                        actionLabel = context.getString(R.string.action_share),
                        duration = SnackbarDuration.Long
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        toolsViewModel.beginExternalIntentFlow()
                        ShareIntentHelper.shareFileSystemChooser(
                            context = context,
                            uri = event.outcome.exportResult.shareUri,
                            mimeType = event.outcome.exportResult.mimeType,
                            title = event.outcome.exportResult.fileName,
                            chooserTitle = context.getString(R.string.action_share)
                        )
                    }
                }
                is ToolsEvent.ImagesExported -> scope.launch {
                    val msg = if (event.result.failedCount > 0) {
                        context.getString(
                            R.string.tool_images_saved_partial_msg,
                            event.result.exportedCount,
                            event.result.totalCount,
                            event.result.failedCount
                        )
                    } else {
                        context.getString(R.string.tool_images_saved_msg, event.result.exportedCount)
                    }
                    val res = snackbarHostState.showSnackbar(
                        message = msg,
                        actionLabel = context.getString(R.string.action_open),
                        duration = SnackbarDuration.Long
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        toolsViewModel.beginExternalIntentFlow()
                        ShareIntentHelper.openExportedFile(context, event.result.primaryShareUri, "image/jpeg")
                    }
                }
                is ToolsEvent.PrintReady -> {
                    toolsViewModel.beginExternalIntentFlow()
                    val started = DocumentPrintHelper.printPdfFile(context, event.pdfFile, event.title)
                    if (!started) {
                        scope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.tool_print_failed))
                        }
                    }
                }
                is ToolsEvent.ShareReady -> {
                    toolsViewModel.beginExternalIntentFlow()
                    ShareIntentHelper.shareFileSystemChooser(
                        context = context,
                        uri = event.uri,
                        mimeType = event.mimeType,
                        title = event.title,
                        chooserTitle = context.getString(R.string.action_share)
                    )
                }
                is ToolsEvent.CompressionDone -> scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(
                            R.string.compress_done_msg,
                            formatReadableBytes(event.stats.beforeBytes),
                            formatReadableBytes(event.stats.afterBytes),
                            event.stats.savedPercent
                        )
                    )
                }
                is ToolsEvent.PdfInfoLoaded -> {
                    pdfInfoSummary = event.info
                }
                is ToolsEvent.ShowMessage -> scope.launch {
                    val msg = when (event.key) {
                        ToolMessageKey.PDF_IMPORTED -> context.getString(R.string.tool_pdf_imported_msg)
                        ToolMessageKey.PDF_IMPORTED_PARTIAL -> context.getString(R.string.tool_pdf_imported_partial_msg, event.detail)
                        ToolMessageKey.PDF_IMPORT_FAILED -> context.getString(R.string.tool_pdf_import_failed)
                        ToolMessageKey.BOOK_SPLIT_CREATED -> context.getString(R.string.tool_book_created_msg)
                        ToolMessageKey.TIMESTAMP_CREATED -> context.getString(R.string.tool_timestamp_created_msg)
                        ToolMessageKey.ID_PHOTO_CREATED -> context.getString(R.string.tool_id_photo_created_msg)
                        ToolMessageKey.MERGED_SUCCESS -> context.getString(R.string.tool_merged_msg)
                        ToolMessageKey.SPLIT_SUCCESS -> context.getString(R.string.tool_split_success_msg, event.detail)
                        ToolMessageKey.EXTRACTED_SUCCESS -> context.getString(R.string.tool_extracted_msg)
                        ToolMessageKey.PAGES_REMOVED -> context.getString(R.string.tool_pages_removed_msg)
                        ToolMessageKey.PAGES_ROTATED -> context.getString(R.string.tool_pages_rotated_msg)
                        ToolMessageKey.PAGE_NUMBERS_ADDED -> context.getString(R.string.tool_page_numbers_msg)
                        ToolMessageKey.PAGE_NUMBERS_ALREADY_APPLIED -> context.getString(R.string.tool_page_numbers_already_applied)
                        ToolMessageKey.PAGE_NUMBERS_PARTIAL_FAILED -> context.getString(R.string.tool_page_numbers_partial_failed, event.detail)
                        ToolMessageKey.GRAYSCALE_APPLIED -> context.getString(R.string.tool_grayscale_applied_msg)
                        ToolMessageKey.EDIT_SAVED -> context.getString(R.string.tool_edit_saved_msg)
                        ToolMessageKey.EDIT_FAILED -> context.getString(R.string.tool_operation_failed)
                        ToolMessageKey.WATERMARK_APPLIED -> context.getString(R.string.tool_watermark_applied_msg)
                        ToolMessageKey.DOC_LOCKED -> context.getString(R.string.tool_doc_locked_msg)
                        ToolMessageKey.DOC_UNLOCKED -> context.getString(R.string.tool_doc_unlocked_msg)
                        ToolMessageKey.PDF_UNLOCKED -> context.getString(R.string.unlock_pdf_success_msg)
                        ToolMessageKey.PDF_WRONG_PASSWORD -> context.getString(R.string.unlock_pdf_wrong_password)
                        ToolMessageKey.PDF_NOT_ENCRYPTED -> context.getString(R.string.unlock_pdf_not_encrypted)
                        ToolMessageKey.SIGNATURE_SAVED -> context.getString(R.string.signature_saved_to_library_msg)
                        ToolMessageKey.GALLERY_IMPORT_DISABLED -> context.getString(R.string.tool_gallery_import_disabled)
                        ToolMessageKey.PIN_REQUIRED_FIRST -> context.getString(R.string.tool_pin_required_msg)
                        ToolMessageKey.OPERATION_CANCELLED -> context.getString(R.string.tool_operation_cancelled)
                        ToolMessageKey.OPERATION_FAILED -> context.getString(R.string.tool_operation_failed)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 720.dp
        val fabCd = stringResource(R.string.cd_scan_fab)

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (tab != MainTab.TOOLS) toolsTargetCategory = null
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(tabLabelRes(tab))) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = Color.Transparent,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (currentTab == MainTab.HOME || currentTab == MainTab.FILES) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shadowElevation = 6.dp,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .semantics {
                                contentDescription = fabCd
                                role = Role.Button
                            }
                            .combinedClickable(
                                onClick = { onOpenScanStudio(ScanStudioMode.SINGLE) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showQuickActionsSheet = true
                                }
                            )
                            .testTag("main_camera_fab")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = null,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (tab != MainTab.TOOLS) toolsTargetCategory = null
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(tabLabelRes(tab))) },
                                modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    ToolOperationProgressBanner(
                        progress = toolOperationProgress,
                        isBusy = isToolBusy,
                        onCancel = toolsViewModel::cancelActiveOperation,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        when (currentTab) {
                            MainTab.HOME -> HomeTabContent(
                                uiState = uiState,
                                isToolBusy = isToolBusy,
                                onSearchQueryChange = homeViewModel::onHomeSearchQueryChange,
                                onToggleTheme = { currentlyDark -> homeViewModel.toggleLightDarkTheme(currentlyDark) },
                                onToolSelected = ::dispatchTool,
                                onOpenAllTools = {
                                    toolsTargetCategory = ToolCategory.SCAN
                                    currentTab = MainTab.TOOLS
                                },
                                onOpenPdfTools = onOpenPdfTools,
                                onOpenDocument = ::openDocumentWithLockCheck,
                                onToggleSelect = homeViewModel::toggleSelection,
                                onToggleSelectAll = {
                                    homeViewModel.toggleSelectAll(uiState.recentDocuments.map { it.document.id })
                                },
                                onClearSelection = homeViewModel::clearSelection,
                                onSwipeDeleteDocument = { item ->
                                    runWithPinGateIfLocked(listOf(item), item.document.title) {
                                        homeViewModel.scheduleSwipeDelete(item.document.id, item.document.title)
                                    }
                                },
                                onRequestMergeSelected = ::handleMultiSelectMerge,
                                onRequestMoveSelected = ::handleMultiSelectMove,
                                onToggleLockSelected = ::handleMultiSelectLock,
                                onExportSelected = ::handleMultiSelectExport,
                                onRequestDeleteSelected = ::handleMultiSelectDelete,
                                onRequestRenameSelected = ::handleMultiSelectRename,
                                onRequestShareSelected = ::handleMultiSelectShare,
                                onShareDocument = { item ->
                                    runWithPinGateIfLocked(listOf(item), item.document.title) {
                                        toolsViewModel.shareDocumentPdf(item.document.id, item.document.title)
                                    }
                                },
                                onConvertToWord = { item ->
                                    runWithPinGateIfLocked(listOf(item), item.document.title) {
                                        toolsViewModel.exportDirect(item.document.id, ExportFormat.WORD)
                                    }
                                },
                                onViewAllLibrary = { currentTab = MainTab.FILES }
                            )

                            MainTab.FILES -> LibraryTabContent(
                                uiState = uiState,
                                onSearchQueryChange = homeViewModel::onSearchQueryChange,
                                onSelectFilter = homeViewModel::onSelectFilter,
                                onSelectFolder = homeViewModel::onSelectFolder,
                                onSelectSort = homeViewModel::onSelectSort,
                                onToggleViewMode = homeViewModel::toggleFilesViewMode,
                                onImportPdf = { dispatchTool(ScanKaroToolId.IMPORT_FILES) },
                                onImportImages = { dispatchTool(ScanKaroToolId.IMPORT_IMAGES) },
                                onOpenDevicePdfs = { showDevicePdfSheet = true },
                                onRequestCreateFolder = { showCreateFolderDialog = true },
                                onOpenDocument = ::openDocumentWithLockCheck,
                                onToggleSelect = homeViewModel::toggleSelection,
                                onToggleSelectAll = {
                                    homeViewModel.toggleSelectAll(uiState.documents.map { it.document.id })
                                },
                                onClearSelection = homeViewModel::clearSelection,
                                onSwipeDeleteDocument = { item ->
                                    runWithPinGateIfLocked(listOf(item), item.document.title) {
                                        homeViewModel.scheduleSwipeDelete(item.document.id, item.document.title)
                                    }
                                },
                                onRequestMoveSelected = ::handleMultiSelectMove,
                                onRequestDeleteSelected = ::handleMultiSelectDelete,
                                onRequestMergeSelected = ::handleMultiSelectMerge,
                                onExportSelected = ::handleMultiSelectExport,
                                onToggleLockSelected = ::handleMultiSelectLock,
                                onRequestRenameSelected = ::handleMultiSelectRename,
                                onRequestShareSelected = ::handleMultiSelectShare,
                                onLoadMore = homeViewModel::loadMoreDocuments
                            )

                            MainTab.TOOLS -> ToolsTabContent(
                                initialCategory = toolsTargetCategory,
                                isBusy = isToolBusy,
                                onToolSelected = ::dispatchTool
                            )

                            MainTab.ME -> SettingsTabContent(
                                snackbarHostState = snackbarHostState,
                                onOpenMoreSettings = onOpenMoreSettings,
                                onOpenDevicePdfs = { showDevicePdfSheet = true },
                                pendingOrgActivationCode = pendingOrgActivationCode,
                                onConsumeOrgActivationCode = onConsumeOrgActivationCode
                            )
                        }
                    }
                }
            }
        }
    }

    // Tool Document Picker Sheet with Import from File Manager + Device PDFs + Scan Now + In-App Files
    pendingPickerTool?.let { tool ->
        val showScanNow = tool in setOf(
            ScanKaroToolId.EXTRACT_TEXT,
            ScanKaroToolId.TO_WORD,
            ScanKaroToolId.TO_EXCEL,
            ScanKaroToolId.SIGN,
            ScanKaroToolId.RESTORE_PHOTO
        )
        DocumentPickerSheet(
            title = stringResource(R.string.tool_picker_title),
            documents = allDocuments,
            onDismiss = { pendingPickerTool = null },
            onSelectDocument = { doc ->
                pendingPickerTool = null
                executeToolOnDocument(tool, doc)
            },
            onImportFromFiles = {
                pendingPickerTool = null
                pendingImportForTool = tool
                toolsViewModel.beginExternalIntentFlow()
                toolImportPdfLauncher.launch(arrayOf("application/pdf"))
            },
            onBrowseDevicePdfs = {
                pendingPickerTool = null
                pendingImportForTool = tool
                showDevicePdfSheet = true
            },
            onScanNew = if (showScanNow) {
                {
                    pendingPickerTool = null
                    val studioMode = when (tool) {
                        ScanKaroToolId.EXTRACT_TEXT -> ScanStudioMode.EXTRACT_TEXT
                        ScanKaroToolId.TO_WORD -> ScanStudioMode.TO_WORD
                        ScanKaroToolId.TO_EXCEL -> ScanStudioMode.TO_EXCEL
                        ScanKaroToolId.RESTORE_PHOTO -> ScanStudioMode.RESTORE_PHOTO
                        else -> ScanStudioMode.SINGLE
                    }
                    onOpenScanStudio(studioMode)
                }
            } else {
                null
            }
        )
    }

    if (showMergeSheet) {
        MergeDocumentsSheet(
            documents = allDocuments,
            initialSelectedIds = mergePreselectedIds,
            onDismiss = { showMergeSheet = false },
            onImportFromFiles = {
                toolsViewModel.beginExternalIntentFlow()
                mergeImportPdfLauncher.launch(arrayOf("application/pdf"))
            },
            onMergeExternalPdfsLossless = {
                toolsViewModel.beginExternalIntentFlow()
                losslessMergePdfLauncher.launch(arrayOf("application/pdf"))
            },
            onConfirmMerge = { ids, title ->
                val selectedDocs = allDocuments.filter { it.document.id in ids }
                showMergeSheet = false
                runWithPinGateIfLocked(selectedDocs, context.getString(R.string.tool_merge_files)) {
                    toolsViewModel.mergeDocuments(ids, title)
                }
            }
        )
    }

    extractTargetDoc?.let { doc ->
        ExtractPagesSheet(
            document = doc,
            onDismiss = { extractTargetDoc = null },
            onConfirmExtract = { pageIds, title ->
                extractTargetDoc = null
                toolsViewModel.extractPages(doc.document.id, pageIds, title)
            }
        )
    }

    splitTargetDoc?.let { doc ->
        SplitPdfSheet(
            document = doc,
            onDismiss = { splitTargetDoc = null },
            onConfirmSplit = { groups, baseTitle ->
                splitTargetDoc = null
                toolsViewModel.splitDocument(doc.document.id, groups, baseTitle)
            }
        )
    }

    removeTargetDoc?.let { doc ->
        RemovePagesSheet(
            document = doc,
            onDismiss = { removeTargetDoc = null },
            onConfirmRemove = { pageIds ->
                removeTargetDoc = null
                toolsViewModel.removePages(doc.document.id, pageIds)
            }
        )
    }

    rotateTargetDoc?.let { doc ->
        RotatePdfSheet(
            document = doc,
            onDismiss = { rotateTargetDoc = null },
            onConfirmRotate = { pageIds, deg ->
                rotateTargetDoc = null
                toolsViewModel.rotatePages(doc.document.id, pageIds, deg)
            }
        )
    }

    pageNumberTargetDoc?.let { doc ->
        AddPageNumbersSheet(
            document = doc,
            onDismiss = { pageNumberTargetDoc = null },
            onConfirm = { pos, style ->
                pageNumberTargetDoc = null
                toolsViewModel.addPageNumbers(doc.document.id, pos, style)
            }
        )
    }

    if (showDevicePdfSheet) {
        DevicePdfManagerSheet(
            devicePdfs = devicePdfs,
            isScanning = isScanningDevicePdfs,
            onRefreshPdfs = toolsViewModel::refreshDevicePdfs,
            onImportDevicePdf = { item ->
                val targetTool = pendingImportForTool
                pendingImportForTool = null
                showDevicePdfSheet = false
                toolsViewModel.importDevicePdfItem(
                    item = item,
                    targetTool = targetTool,
                    targetFolderId = uiState.selectedFolderId
                )
            },
            onFallbackSystemPicker = {
                showDevicePdfSheet = false
                toolsViewModel.beginExternalIntentFlow()
                val targetTool = pendingImportForTool
                if (targetTool != null) {
                    toolImportPdfLauncher.launch(arrayOf("application/pdf"))
                } else {
                    pdfImportLauncher.launch(arrayOf("application/pdf"))
                }
            },
            onDismiss = {
                pendingImportForTool = null
                showDevicePdfSheet = false
            }
        )
    }

    pdfInfoSummary?.let { info ->
        PdfInfoDialog(
            info = info,
            onDismiss = { pdfInfoSummary = null },
            onOpenDocument = { docId -> onOpenDocument(docId, 0) },
            onPrintDocument = { toolsViewModel.preparePrint(it) }
        )
    }

    compressTargetDoc?.let { doc ->
        CompressDocumentSheet(
            document = doc,
            currentSizeBytes = estimatedDocBytes,
            onDismiss = { compressTargetDoc = null },
            onConfirmCompress = { level ->
                compressTargetDoc = null
                toolsViewModel.compressDocument(doc.document.id, level)
            },
            onConfirmTargetKb = { targetKb ->
                compressTargetDoc = null
                toolsViewModel.compressDocumentToTargetKb(doc.document.id, targetKb)
            }
        )
    }

    protectTargetDoc?.let { doc ->
        ProtectPdfOptionsDialog(
            documentTitle = doc.document.title,
            isCurrentlyAppLocked = doc.document.isLocked,
            onDismiss = { protectTargetDoc = null },
            onToggleAppLock = {
                protectTargetDoc = null
                if (!doc.document.isLocked && !loadedAppSettings.hasPinConfigured) {
                    showPinSetupForLockIds = listOf(doc.document.id)
                } else {
                    toolsViewModel.toggleDocumentLock(doc.document.id, doc.document.isLocked)
                }
            },
            onExportEncryptedPdf = { password, allowCopy ->
                protectTargetDoc = null
                toolsViewModel.protectDocumentAsEncryptedPdf(doc.document.id, password, allowCopy)
            }
        )
    }

    unlockPdfUri?.let { uri ->
        var protectionType by remember(uri) { mutableStateOf<com.example.scanner.PdfProtectionType?>(null) }
        LaunchedEffect(uri) {
            protectionType = toolsViewModel.inspectPdfProtection(uri)
        }
        protectionType?.let { detected ->
            UnlockPdfPasswordDialog(
                protectionType = detected,
                onDismiss = { unlockPdfUri = null },
                onUnlock = { password ->
                    unlockPdfUri = null
                    toolsViewModel.unlockEncryptedPdf(uri, password)
                }
            )
        }
    }

    canvasEditorState?.let { (doc, mode) ->
        PageCanvasEditorDialog(
            document = doc,
            mode = mode,
            onDismiss = { canvasEditorState = null },
            onSaveStrokes = { pageId, strokes ->
                canvasEditorState = null
                toolsViewModel.applyStrokesToPage(doc.document.id, pageId, strokes)
            },
            onSaveMultiPageStrokes = { strokesByPage ->
                canvasEditorState = null
                toolsViewModel.applyStrokesToPages(doc.document.id, strokesByPage)
            },
            onSaveWatermark = { text, opacity, angle, tiled, allPages, pageId ->
                canvasEditorState = null
                toolsViewModel.applyWatermark(doc.document.id, text, opacity, angle, tiled, allPages, pageId)
            },
            onSaveRestorePhoto = { pageId, strength ->
                canvasEditorState = null
                toolsViewModel.applyRestorePhoto(doc.document.id, pageId, strength)
            },
            savedSignatures = savedSignatures,
            onSaveSignatureToLibrary = { strokes -> toolsViewModel.saveSignatureStrokes(strokes) },
            onStampSavedSignature = { pageId, sigFile ->
                canvasEditorState = null
                toolsViewModel.stampSavedSignature(doc.document.id, pageId, sigFile)
            },
            onDeleteSavedSignature = { sigFile -> toolsViewModel.deleteSavedSignature(sigFile) }
        )
    }

    pendingPinAction?.let { (subtitle, action) ->
        val biometricAllowed = loadedAppSettings.biometricUnlockEnabled &&
            BiometricHelper.canAuthenticate(context) &&
            pinLockoutSeconds <= 0L
        val biometricClick: (() -> Unit)? = if (biometricAllowed) {
            {
                val activity = BiometricHelper.findFragmentActivity(context)
                if (activity != null) {
                    BiometricHelper.authenticate(
                        activity = activity,
                        title = context.getString(R.string.pin_unlock_doc_title),
                        subtitle = subtitle,
                        negativeButtonText = context.getString(R.string.biometric_use_pin),
                        onSuccess = {
                            scope.launch {
                                if (toolsViewModel.onBiometricUnlockVerified()) {
                                    pendingPinAction = null
                                    pinDialogError = null
                                    pinLockoutSeconds = 0L
                                    action()
                                } else {
                                    val rem = toolsViewModel.remainingLockoutSeconds()
                                    pinLockoutSeconds = rem
                                    pinDialogError = context.getString(R.string.pin_lockout_error, rem)
                                }
                            }
                        },
                        onError = { err -> pinDialogError = err }
                    )
                }
            }
        } else {
            null
        }
        PinEntryDialog(
            title = stringResource(R.string.pin_unlock_doc_title),
            subtitle = subtitle,
            expectedPinLength = uiState.settings.pinLength,
            allowDismiss = true,
            errorMessage = pinDialogError,
            lockoutRemainingSeconds = pinLockoutSeconds,
            isVerifying = isVerifyingPin,
            onLockoutExpired = {
                pinLockoutSeconds = 0L
                pinDialogError = null
            },
            onBiometricClick = biometricClick,
            onDismiss = {
                pendingPinAction = null
                pinDialogError = null
                pinLockoutSeconds = 0L
            },
            onSubmitPin = { enteredPin ->
                if (isVerifyingPin) return@PinEntryDialog
                scope.launch {
                    isVerifyingPin = true
                    try {
                        when (val outcome = toolsViewModel.verifyPinWithLockout(enteredPin)) {
                            PinVerifyOutcome.Success -> {
                                pendingPinAction = null
                                pinDialogError = null
                                pinLockoutSeconds = 0L
                                action()
                            }
                            is PinVerifyOutcome.Incorrect -> {
                                pinDialogError = context.getString(R.string.pin_wrong_error)
                            }
                            is PinVerifyOutcome.LockedOut -> {
                                pinLockoutSeconds = outcome.remainingSeconds
                                pinDialogError = context.getString(
                                    R.string.pin_lockout_error,
                                    outcome.remainingSeconds
                                )
                            }
                            PinVerifyOutcome.KeystoreCorrupted -> {
                                pinDialogError = context.getString(R.string.security_keystore_corrupted_error)
                            }
                        }
                    } finally {
                        isVerifyingPin = false
                    }
                }
            }
        )
    }

    renameTargetDoc?.let { doc ->
        RenameDocumentDialog(
            currentTitle = doc.document.title,
            onDismiss = { renameTargetDoc = null },
            onSave = { newTitle ->
                renameTargetDoc = null
                homeViewModel.renameDocument(doc.document.id, newTitle)
            }
        )
    }

    showPinSetupForLockIds?.let { targetIds ->
        PinSetupDialog(
            onDismiss = { showPinSetupForLockIds = null },
            onPinCreated = { pin ->
                toolsViewModel.saveNewPin(pin) { ok ->
                    showPinSetupForLockIds = null
                    if (ok) {
                        toolsViewModel.setDocumentsLocked(targetIds, locked = true)
                    }
                }
            }
        )
    }

    if (showQuickActionsSheet) {
        QuickScanActionsSheet(
            allowGalleryImport = loadedAppSettings.allowGalleryImport,
            onDismiss = { showQuickActionsSheet = false },
            onImportPhotos = { dispatchTool(ScanKaroToolId.IMPORT_IMAGES) },
            onStartIdCard = { showIdCardSheet = true },
            onScanBarcode = { dispatchTool(ScanKaroToolId.SCAN_CODE) }
        )
    }

    if (showIdCardSheet) {
        IdCardCaptureSheet(
            onDismiss = { showIdCardSheet = false },
            onCreateIdSheet = { front, back, title ->
                homeViewModel.createIdCardDocument(front, back, title)
            }
        )
    }

    if (showIdPhotoSheet) {
        IdPhotoMakerSheet(
            onDismiss = { showIdPhotoSheet = false },
            onBeginExternalIntent = toolsViewModel::beginExternalIntentFlow,
            onEndExternalIntent = toolsViewModel::endExternalIntentFlow,
            onCreateSheet = { uri, format, title ->
                showIdPhotoSheet = false
                toolsViewModel.createIdPhotoSheet(uri, format, title)
            }
        )
    }

    uiState.barcodeResults?.let { detections ->
        BarcodeResultsBottomSheet(
            detections = detections,
            onDismiss = homeViewModel::dismissBarcodeResults
        )
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onCreate = homeViewModel::createFolder
        )
    }

    if (showMoveSheet) {
        MoveToFolderBottomSheet(
            folders = uiState.folders,
            currentFolderId = uiState.selectedFolderId,
            onDismiss = { showMoveSheet = false },
            onSelectFolder = homeViewModel::moveSelectedDocumentsToFolder,
            onRequestCreateFolder = {
                showMoveSheet = false
                showCreateFolderDialog = true
            }
        )
    }

    if (showDeleteConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.dialog_delete_title),
            message = stringResource(R.string.dialog_delete_message, uiState.selectedDocumentIds.size),
            onDismiss = { showDeleteConfirm = false },
            onConfirm = homeViewModel::deleteSelectedDocuments
        )
    }
}

private fun tabLabelRes(tab: MainTab): Int = when (tab) {
    MainTab.HOME -> R.string.nav_home
    MainTab.FILES -> R.string.nav_files
    MainTab.TOOLS -> R.string.nav_tools
    MainTab.ME -> R.string.nav_me
}

private fun tabIcon(tab: MainTab, selected: Boolean) = when (tab) {
    MainTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    MainTab.FILES -> if (selected) Icons.Filled.Description else Icons.Outlined.Description
    MainTab.TOOLS -> if (selected) Icons.Filled.GridView else Icons.Outlined.GridView
    MainTab.ME -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
}
