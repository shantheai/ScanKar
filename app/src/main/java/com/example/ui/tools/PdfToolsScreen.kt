package com.example.ui.tools

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.security.BiometricHelper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.ExportFormat
import com.example.data.model.PageEditMode
import com.example.data.model.ScanKaroToolId
import com.example.scanner.DocumentPrintHelper
import com.example.scanner.PdfInfoSummary
import com.example.scanner.ShareIntentHelper
import com.example.ui.common.PinEntryDialog
import com.example.ui.common.PinSetupDialog
import com.example.ui.files.DevicePdfManagerSheet
import com.example.ui.home.HomeViewModel
import com.example.ui.settings.formatReadableBytes
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import kotlinx.coroutines.launch

private data class PdfToolTileSpec(
    val id: ScanKaroToolId,
    val labelRes: Int,
    val icon: ImageVector,
    val bgColor: Color,
    val fgColor: Color
)

private fun toolSupportsQuickScan(tool: ScanKaroToolId): Boolean = when (tool) {
    ScanKaroToolId.TO_WORD,
    ScanKaroToolId.TO_EXCEL,
    ScanKaroToolId.TO_PPT,
    ScanKaroToolId.PDF_TO_TEXT,
    ScanKaroToolId.SIGN,
    ScanKaroToolId.ADD_WATERMARK,
    ScanKaroToolId.COMPRESS,
    ScanKaroToolId.PRINT -> true
    else -> false
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfToolsScreen(
    onNavigateBack: () -> Unit,
    onOpenDocument: (Long, Int) -> Unit,
    onOpenDocumentReorder: (Long) -> Unit = { onOpenDocument(it, 0) },
    onOpenScanStudio: () -> Unit = {},
    toolsViewModel: ToolsViewModel = hiltViewModel(),
    homeViewModel: HomeViewModel = hiltViewModel()
) {
    val ext = ScanKaroTheme.extendedColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val homeState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val allDocuments by toolsViewModel.allDocuments.collectAsStateWithLifecycle()
    val isBusy by toolsViewModel.isBusy.collectAsStateWithLifecycle()
    val operationProgress by toolsViewModel.operationProgress.collectAsStateWithLifecycle()
    val estimatedDocBytes by toolsViewModel.estimatedDocBytes.collectAsStateWithLifecycle()
    val devicePdfs by toolsViewModel.devicePdfs.collectAsStateWithLifecycle()
    val isScanningDevicePdfs by toolsViewModel.isScanningDevicePdfs.collectAsStateWithLifecycle()
    val savedSignatures by toolsViewModel.savedSignatures.collectAsStateWithLifecycle()

    var showDevicePdfSheet by remember { mutableStateOf(false) }
    var devicePdfSheetTargetTool by remember { mutableStateOf<ScanKaroToolId?>(null) }
    var pendingPickerTool by remember { mutableStateOf<ScanKaroToolId?>(null) }
    var pendingFileManagerTool by remember { mutableStateOf<ScanKaroToolId?>(null) }
    var pendingFileManagerForMerge by remember { mutableStateOf(false) }

    var showMergeSheet by remember { mutableStateOf(false) }
    var mergeSelectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var unlockedMergeDocIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    var extractTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var splitTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var removeTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var rotateTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var pageNumberTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var compressTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var protectTargetDoc by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var pendingUnlockPdfUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var canvasEditorState by remember { mutableStateOf<Pair<DocumentWithDetails, PageEditMode>?>(null) }
    var showPinSetupForLock by remember { mutableStateOf<DocumentWithDetails?>(null) }
    var pendingLockedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pinDialogError by remember { mutableStateOf<String?>(null) }
    var pinLockoutSeconds by remember { mutableStateOf(0L) }
    var isVerifyingPin by remember { mutableStateOf(false) }
    var pdfInfoSummary by remember { mutableStateOf<PdfInfoSummary?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                unlockedMergeDocIds = emptySet()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val pdfImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        toolsViewModel.endExternalIntentFlow()
        val forMerge = pendingFileManagerForMerge
        val tool = pendingFileManagerTool
        pendingFileManagerForMerge = false
        pendingFileManagerTool = null
        if (uri != null) {
            when {
                forMerge -> toolsViewModel.importPdfForMerge(uri)
                tool == ScanKaroToolId.UNLOCK_PDF -> pendingUnlockPdfUri = uri
                tool != null -> toolsViewModel.importPdfForTool(uri, tool)
                else -> toolsViewModel.importPdf(uri)
            }
        }
    }

    val imagesToPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        toolsViewModel.endExternalIntentFlow()
        if (uris.isNotEmpty()) toolsViewModel.importImagesAsPdf(uris)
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

    fun executeOnDocumentUnlocked(tool: ScanKaroToolId, item: DocumentWithDetails) {
        val docId = item.document.id
        when (tool) {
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
            ScanKaroToolId.COMPRESS -> {
                toolsViewModel.loadEstimatedSize(docId)
                compressTargetDoc = item
            }
            ScanKaroToolId.SPLIT_PDF -> splitTargetDoc = item
            ScanKaroToolId.EXTRACT_PDF_PAGES -> extractTargetDoc = item
            ScanKaroToolId.REMOVE_PAGES -> removeTargetDoc = item
            ScanKaroToolId.REORDER_PAGES -> onOpenDocumentReorder(docId)
            ScanKaroToolId.ROTATE_PDF -> rotateTargetDoc = item
            ScanKaroToolId.ADD_PAGE_NUMBERS -> pageNumberTargetDoc = item
            ScanKaroToolId.GRAYSCALE_PDF -> toolsViewModel.applyGrayscalePdf(docId)
            ScanKaroToolId.LOCK_DOC -> protectTargetDoc = item
            ScanKaroToolId.PDF_INFO -> toolsViewModel.loadPdfInfo(docId)
            ScanKaroToolId.PRINT -> toolsViewModel.preparePrint(docId)
            else -> Unit
        }
    }

    fun executeOnDocument(tool: ScanKaroToolId, item: DocumentWithDetails) {
        if (item.document.isLocked && homeState.settings.hasPinConfigured) {
            pinDialogError = null
            scope.launch {
                pinLockoutSeconds = toolsViewModel.remainingLockoutSeconds()
            }
            pendingLockedAction = {
                toolsViewModel.markDocumentUnlocked(item.document.id)
                executeOnDocumentUnlocked(tool, item)
            }
        } else {
            executeOnDocumentUnlocked(tool, item)
        }
    }

    LaunchedEffect(Unit) {
        toolsViewModel.events.collect { event ->
            when (event) {
                is ToolsEvent.OpenDocument -> onOpenDocument(event.documentId, 0)
                is ToolsEvent.ImportedForTool -> executeOnDocument(event.tool, event.document)
                is ToolsEvent.ImportedForMerge -> {
                    mergeSelectedIds = mergeSelectedIds + event.documentId
                    showMergeSheet = true
                }
                is ToolsEvent.ExportReady -> {
                    scope.launch {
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
                }
                is ToolsEvent.TargetKbCompressionDone -> {
                    scope.launch {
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
                }
                is ToolsEvent.ImagesExported -> {
                    scope.launch {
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
                is ToolsEvent.CompressionDone -> {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            context.getString(
                                R.string.compress_done_msg,
                                formatReadableBytes(event.stats.beforeBytes),
                                formatReadableBytes(event.stats.afterBytes),
                                event.stats.savedPercent
                            )
                        )
                    }
                }
                is ToolsEvent.PdfInfoLoaded -> {
                    pdfInfoSummary = event.info
                }
                is ToolsEvent.ShowMessage -> {
                    val msg = when (event.key) {
                        ToolMessageKey.PDF_IMPORTED -> context.getString(R.string.tool_pdf_imported_msg)
                        ToolMessageKey.PDF_IMPORTED_PARTIAL -> context.getString(R.string.tool_pdf_imported_partial_msg, event.detail)
                        ToolMessageKey.PDF_IMPORT_FAILED -> context.getString(R.string.tool_pdf_import_failed)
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
                        ToolMessageKey.WATERMARK_APPLIED -> context.getString(R.string.tool_watermark_applied_msg)
                        ToolMessageKey.DOC_LOCKED -> context.getString(R.string.tool_doc_locked_msg)
                        ToolMessageKey.DOC_UNLOCKED -> context.getString(R.string.tool_doc_unlocked_msg)
                        ToolMessageKey.PDF_UNLOCKED -> context.getString(R.string.unlock_pdf_success_msg)
                        ToolMessageKey.PDF_WRONG_PASSWORD -> context.getString(R.string.unlock_pdf_wrong_password)
                        ToolMessageKey.PDF_NOT_ENCRYPTED -> context.getString(R.string.unlock_pdf_not_encrypted)
                        ToolMessageKey.SIGNATURE_SAVED -> context.getString(R.string.editor_signature_saved_msg)
                        ToolMessageKey.GALLERY_IMPORT_DISABLED -> context.getString(R.string.gallery_import_disabled_msg)
                        ToolMessageKey.PIN_REQUIRED_FIRST -> context.getString(R.string.tool_pin_required_msg)
                        ToolMessageKey.OPERATION_CANCELLED -> context.getString(R.string.tool_operation_cancelled)
                        else -> context.getString(R.string.tool_operation_failed)
                    }
                    scope.launch {
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            }
        }
    }

    fun onTileTapped(tool: ScanKaroToolId) {
        if (isBusy) return
        when (tool) {
            ScanKaroToolId.IMAGES_TO_PDF -> {
                if (!homeState.settings.allowGalleryImport) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.gallery_import_disabled_msg))
                    }
                    return
                }
                toolsViewModel.beginExternalIntentFlow()
                imagesToPdfPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
            ScanKaroToolId.IMPORT_FILES -> {
                pendingFileManagerTool = null
                pendingFileManagerForMerge = false
                toolsViewModel.beginExternalIntentFlow()
                pdfImportLauncher.launch(arrayOf("application/pdf"))
            }
            ScanKaroToolId.UNLOCK_PDF -> {
                pendingFileManagerTool = ScanKaroToolId.UNLOCK_PDF
                pendingFileManagerForMerge = false
                toolsViewModel.beginExternalIntentFlow()
                pdfImportLauncher.launch(arrayOf("application/pdf"))
            }
            ScanKaroToolId.MERGE_FILES -> {
                mergeSelectedIds = emptySet()
                showMergeSheet = true
            }
            else -> pendingPickerTool = tool
        }
    }

    val convertTools = remember(ext) {
        listOf(
            PdfToolTileSpec(ScanKaroToolId.TO_WORD, R.string.tool_to_word, Icons.Default.Description, ext.badgeBlueBg, ext.badgeBlueFg),
            PdfToolTileSpec(ScanKaroToolId.TO_EXCEL, R.string.tool_to_excel, Icons.Default.TableChart, ext.badgeTealBg, ext.badgeTealFg),
            PdfToolTileSpec(ScanKaroToolId.TO_PPT, R.string.tool_to_ppt, Icons.Default.Slideshow, ext.badgeCoralBg, ext.badgeCoralFg),
            PdfToolTileSpec(ScanKaroToolId.PDF_TO_IMAGES, R.string.tool_pdf_to_images, Icons.Default.PhotoLibrary, ext.badgeTealBg, ext.badgeTealFg),
            PdfToolTileSpec(ScanKaroToolId.PDF_TO_LONG_IMAGE, R.string.tool_pdf_to_long_image, Icons.Default.ViewStream, ext.badgeCyanBg, ext.badgeCyanFg),
            PdfToolTileSpec(ScanKaroToolId.IMAGES_TO_PDF, R.string.tool_images_to_pdf, Icons.Default.PictureAsPdf, ext.badgeCoralBg, ext.badgeCoralFg),
            PdfToolTileSpec(ScanKaroToolId.PDF_TO_TEXT, R.string.tool_pdf_to_text, Icons.Default.TextSnippet, ext.badgeBlueBg, ext.badgeBlueFg)
        )
    }

    val editTools = remember(ext) {
        listOf(
            PdfToolTileSpec(ScanKaroToolId.SIGN, R.string.tool_sign, Icons.Default.Draw, ext.badgeTealBg, ext.badgeTealFg),
            PdfToolTileSpec(ScanKaroToolId.ADD_WATERMARK, R.string.tool_add_watermark, Icons.Default.BrandingWatermark, ext.badgeBlueBg, ext.badgeBlueFg),
            PdfToolTileSpec(ScanKaroToolId.COMPRESS, R.string.tool_pdf_compress, Icons.Default.Compress, ext.badgeTealBg, ext.badgeTealFg),
            PdfToolTileSpec(ScanKaroToolId.MERGE_FILES, R.string.tool_merge_files, Icons.Default.CallMerge, ext.badgeCyanBg, ext.badgeCyanFg),
            PdfToolTileSpec(ScanKaroToolId.EXTRACT_PDF_PAGES, R.string.tool_pdf_extract, Icons.Default.ContentCut, ext.badgeBlueBg, ext.badgeBlueFg),
            PdfToolTileSpec(ScanKaroToolId.REORDER_PAGES, R.string.tool_reorder_pages, Icons.Default.SwapVert, ext.badgeBlueBg, ext.badgeBlueFg),
            PdfToolTileSpec(ScanKaroToolId.LOCK_DOC, R.string.tool_protect_pdf, Icons.Default.Lock, ext.badgeTealBg, ext.badgeTealFg),
            PdfToolTileSpec(ScanKaroToolId.UNLOCK_PDF, R.string.tool_unlock_pdf, Icons.Default.LockOpen, ext.badgeAmberBg, ext.badgeAmberFg),
            PdfToolTileSpec(ScanKaroToolId.SPLIT_PDF, R.string.tool_split_pdf, Icons.Default.CallSplit, ext.badgeAmberBg, ext.badgeAmberFg),
            PdfToolTileSpec(ScanKaroToolId.REMOVE_PAGES, R.string.tool_remove_pages, Icons.Default.DeleteSweep, ext.badgeCoralBg, ext.badgeCoralFg),
            PdfToolTileSpec(ScanKaroToolId.ROTATE_PDF, R.string.tool_rotate_pdf, Icons.Default.RotateRight, ext.badgeCyanBg, ext.badgeCyanFg),
            PdfToolTileSpec(ScanKaroToolId.ADD_PAGE_NUMBERS, R.string.tool_page_numbers, Icons.Default.FormatListNumbered, ext.badgeBlueBg, ext.badgeBlueFg),
            PdfToolTileSpec(ScanKaroToolId.GRAYSCALE_PDF, R.string.tool_grayscale_pdf, Icons.Default.Contrast, ext.surfacePill, ext.textMuted)
        )
    }

    val utilityTools = remember(ext) {
        listOf(
            PdfToolTileSpec(ScanKaroToolId.PDF_INFO, R.string.tool_pdf_info, Icons.Default.Info, ext.badgeCyanBg, ext.badgeCyanFg),
            PdfToolTileSpec(ScanKaroToolId.PRINT, R.string.tool_print, Icons.Default.Print, ext.surfacePill, ext.textMuted),
            PdfToolTileSpec(ScanKaroToolId.IMPORT_FILES, R.string.tool_import_files, Icons.Default.FileOpen, ext.badgeAmberBg, ext.badgeAmberFg)
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.tool_pdf_tools),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pdf_tools_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            com.example.ui.common.ToolOperationProgressBanner(
                progress = operationProgress,
                isBusy = isBusy,
                onCancel = toolsViewModel::cancelActiveOperation
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = ScanKaroSpacing.lg,
                    end = ScanKaroSpacing.lg,
                    top = 8.dp,
                    bottom = 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item(key = "pdf_convert_section") {
                    PdfToolSectionGrid(
                        title = stringResource(R.string.tools_cat_convert),
                        tools = convertTools,
                        enabled = !isBusy,
                        onTileClick = ::onTileTapped
                    )
                }

                item(key = "pdf_edit_section") {
                    PdfToolSectionGrid(
                        title = stringResource(R.string.tools_cat_edit),
                        tools = editTools,
                        enabled = !isBusy,
                        onTileClick = ::onTileTapped
                    )
                }

                item(key = "pdf_utilities_section") {
                    PdfToolSectionGrid(
                        title = stringResource(R.string.pdf_tools_cat_manage),
                        tools = utilityTools,
                        enabled = !isBusy,
                        onTileClick = ::onTileTapped
                    )
                }

                item(key = "pdf_external_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                devicePdfSheetTargetTool = null
                                showDevicePdfSheet = true
                            }
                            .testTag("pdf_manage_other_apps_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.pdf_manage_other_apps_banner),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDevicePdfSheet) {
        val activeTargetTool = devicePdfSheetTargetTool
        DevicePdfManagerSheet(
            devicePdfs = devicePdfs,
            isScanning = isScanningDevicePdfs,
            onRefreshPdfs = toolsViewModel::refreshDevicePdfs,
            onImportDevicePdf = { item ->
                showDevicePdfSheet = false
                devicePdfSheetTargetTool = null
                toolsViewModel.importDevicePdfItem(item = item, targetTool = activeTargetTool)
            },
            onFallbackSystemPicker = {
                showDevicePdfSheet = false
                pendingFileManagerTool = activeTargetTool
                pendingFileManagerForMerge = false
                devicePdfSheetTargetTool = null
                toolsViewModel.beginExternalIntentFlow()
                pdfImportLauncher.launch(arrayOf("application/pdf"))
            },
            onDismiss = {
                devicePdfSheetTargetTool = null
                showDevicePdfSheet = false
            }
        )
    }

    pendingPickerTool?.let { tool ->
        DocumentPickerSheet(
            title = stringResource(R.string.tool_picker_title),
            documents = allDocuments,
            onDismiss = { pendingPickerTool = null },
            onSelectDocument = { doc ->
                pendingPickerTool = null
                executeOnDocument(tool, doc)
            },
            onImportFromFiles = {
                pendingPickerTool = null
                pendingFileManagerTool = tool
                pendingFileManagerForMerge = false
                toolsViewModel.beginExternalIntentFlow()
                pdfImportLauncher.launch(arrayOf("application/pdf"))
            },
            onBrowseDevicePdfs = {
                pendingPickerTool = null
                devicePdfSheetTargetTool = tool
                showDevicePdfSheet = true
            },
            onScanNew = if (toolSupportsQuickScan(tool)) {
                {
                    pendingPickerTool = null
                    onOpenScanStudio()
                }
            } else {
                null
            }
        )
    }

    if (showMergeSheet) {
        MergeDocumentsSheet(
            documents = allDocuments,
            initialSelectedIds = mergeSelectedIds,
            onDismiss = {
                showMergeSheet = false
                unlockedMergeDocIds = emptySet()
            },
            onConfirmMerge = { ids, title ->
                showMergeSheet = false
                mergeSelectedIds = emptySet()
                unlockedMergeDocIds = emptySet()
                toolsViewModel.mergeDocuments(ids, title)
            },
            onImportFromFiles = {
                pendingFileManagerForMerge = true
                pendingFileManagerTool = null
                toolsViewModel.beginExternalIntentFlow()
                pdfImportLauncher.launch(arrayOf("application/pdf"))
            },
            onMergeExternalPdfsLossless = {
                toolsViewModel.beginExternalIntentFlow()
                losslessMergePdfLauncher.launch(arrayOf("application/pdf"))
            },
            isPinConfigured = homeState.settings.hasPinConfigured,
            unlockedDocIds = unlockedMergeDocIds,
            onRequestUnlockForMerge = { lockedDoc ->
                pinDialogError = null
                scope.launch {
                    pinLockoutSeconds = toolsViewModel.remainingLockoutSeconds()
                }
                pendingLockedAction = {
                    toolsViewModel.markDocumentUnlocked(lockedDoc.document.id)
                    unlockedMergeDocIds = unlockedMergeDocIds + lockedDoc.document.id
                    mergeSelectedIds = mergeSelectedIds + lockedDoc.document.id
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
                if (!doc.document.isLocked && !homeState.settings.hasPinConfigured) {
                    showPinSetupForLock = doc
                } else {
                    toolsViewModel.toggleDocumentLock(doc.document.id, doc.document.isLocked)
                }
            },
            onExportEncryptedPdf = { password, allowCopy ->
                toolsViewModel.protectDocumentAsEncryptedPdf(doc.document.id, password, allowCopy)
            }
        )
    }

    pendingUnlockPdfUri?.let { uri ->
        var protectionType by remember(uri) { mutableStateOf<com.example.scanner.PdfProtectionType?>(null) }
        LaunchedEffect(uri) {
            protectionType = toolsViewModel.inspectPdfProtection(uri)
        }
        protectionType?.let { detected ->
            UnlockPdfPasswordDialog(
                protectionType = detected,
                onDismiss = { pendingUnlockPdfUri = null },
                onUnlock = { password ->
                    pendingUnlockPdfUri = null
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

    showPinSetupForLock?.let { targetDoc ->
        PinSetupDialog(
            onDismiss = { showPinSetupForLock = null },
            onPinCreated = { pin ->
                toolsViewModel.saveNewPin(pin) { ok ->
                    showPinSetupForLock = null
                    if (ok) {
                        toolsViewModel.toggleDocumentLock(targetDoc.document.id, false)
                    }
                }
            }
        )
    }

    pendingLockedAction?.let { action ->
        val biometricAllowed = homeState.settings.biometricUnlockEnabled &&
            BiometricHelper.canAuthenticate(context) &&
            pinLockoutSeconds <= 0L
        val biometricClick: (() -> Unit)? = if (biometricAllowed) {
            {
                val activity = BiometricHelper.findFragmentActivity(context)
                if (activity != null) {
                    BiometricHelper.authenticate(
                        activity = activity,
                        title = context.getString(R.string.pin_unlock_doc_title),
                        subtitle = context.getString(R.string.pin_unlock_doc_subtitle),
                        negativeButtonText = context.getString(R.string.biometric_use_pin),
                        onSuccess = {
                            scope.launch {
                                if (toolsViewModel.onBiometricUnlockVerified()) {
                                    pinDialogError = null
                                    pinLockoutSeconds = 0L
                                    val toRun = pendingLockedAction
                                    pendingLockedAction = null
                                    toRun?.invoke()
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
            subtitle = stringResource(R.string.pin_unlock_doc_subtitle),
            expectedPinLength = homeState.settings.pinLength,
            errorMessage = pinDialogError,
            lockoutRemainingSeconds = pinLockoutSeconds,
            isVerifying = isVerifyingPin,
            onLockoutExpired = {
                pinLockoutSeconds = 0L
                pinDialogError = null
            },
            onBiometricClick = biometricClick,
            onDismiss = {
                pendingLockedAction = null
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
                                pinDialogError = null
                                pinLockoutSeconds = 0L
                                val toRun = pendingLockedAction
                                pendingLockedAction = null
                                toRun?.invoke()
                            }
                            is PinVerifyOutcome.Incorrect -> {
                                pinDialogError = context.getString(R.string.pin_incorrect_error)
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

    pdfInfoSummary?.let { info ->
        PdfInfoDialog(
            info = info,
            onDismiss = { pdfInfoSummary = null },
            onOpenDocument = { docId -> onOpenDocument(docId, 0) },
            onPrintDocument = { toolsViewModel.preparePrint(it) }
        )
    }
}

@Composable
private fun PdfToolSectionGrid(
    title: String,
    tools: List<PdfToolTileSpec>,
    enabled: Boolean = true,
    onTileClick: (ScanKaroToolId) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )

        val rows = tools.chunked(4)
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    rowItems.forEach { tile ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .alpha(if (enabled) 1f else 0.5f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = enabled) { onTileClick(tile.id) }
                                .padding(vertical = 4.dp, horizontal = 2.dp)
                                .testTag("pdf_tool_${tile.id.name.lowercase()}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(tile.bgColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = tile.icon,
                                    contentDescription = null,
                                    tint = tile.fgColor,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(tile.labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    repeat(4 - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
