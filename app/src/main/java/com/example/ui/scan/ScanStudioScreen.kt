package com.example.ui.scan

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.util.concurrent.Executors
import kotlin.math.abs
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.IdCardSubType
import com.example.data.model.ScanStudioMode
import com.example.data.model.ScannerCleanupMode
import com.example.scanner.DocumentEdgeDetector
import com.example.scanner.NormalizedQuad
import com.example.scanner.ShareIntentHelper
import com.example.ui.common.BarcodeResultsBottomSheet
import kotlinx.coroutines.launch

private val BatchBadgeCoral = Color(0xFFF26457)

@Composable
fun ScanStudioScreen(
    initialModeName: String = ScanStudioMode.SINGLE.name,
    appendToDocumentId: Long? = null,
    onNavigateBack: () -> Unit,
    onOpenDocument: (Long, Int) -> Unit,
    viewModel: ScanStudioViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(appendToDocumentId) {
        viewModel.setAppendTarget(appendToDocumentId)
    }

    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val reviewPages by viewModel.reviewPages.collectAsStateWithLifecycle()
    val idCardFrontFile by viewModel.idCardFrontFile.collectAsStateWithLifecycle()
    val stage by viewModel.stage.collectAsStateWithLifecycle()
    val documentTitle by viewModel.documentTitle.collectAsStateWithLifecycle()
    val retakePageIndex by viewModel.retakePageIndex.collectAsStateWithLifecycle()
    val preferredReviewIndex by viewModel.preferredReviewIndex.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val saveProgress by viewModel.saveProgress.collectAsStateWithLifecycle()
    val barcodeResults by viewModel.barcodeResults.collectAsStateWithLifecycle()
    val appendTargetId by viewModel.appendToDocumentId.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val hasActiveSession = reviewPages.isNotEmpty() || idCardFrontFile != null
    var liveLightingHint by remember { mutableStateOf<String?>(null) }
    var liveDetectedQuad by remember { mutableStateOf<NormalizedQuad?>(null) }
    var liveStabilityProgress by remember { mutableFloatStateOf(0f) }
    var stableSinceMs by remember { mutableLongStateOf(0L) }
    var lastAutoCaptureMs by remember { mutableLongStateOf(0L) }

    val startMode = remember(initialModeName) {
        ScanStudioMode.entries.firstOrNull { it.name == initialModeName } ?: ScanStudioMode.SINGLE
    }

    var activeMode by rememberSaveable { mutableStateOf(startMode) }
    var idCardSubType by rememberSaveable { mutableStateOf(IdCardSubType.GENERAL) }
    var flashMode by rememberSaveable { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var hasFlashUnit by remember { mutableStateOf(true) }
    var autoEnhance by rememberSaveable { mutableStateOf(true) }
    var autoCaptureEnabled by rememberSaveable { mutableStateOf(true) }
    var hdEnabled by rememberSaveable { mutableStateOf(true) }
    var showGrid by rememberSaveable { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showAllFeatures by remember { mutableStateOf(false) }
    var isTakingPhoto by remember { mutableStateOf(false) }
    var cameraBindError by remember { mutableStateOf(false) }
    var cameraRetryKey by remember { mutableIntStateOf(0) }
    var hasRequestedPermission by rememberSaveable { mutableStateOf(false) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val isPermanentlyDenied = !hasCameraPermission &&
        hasRequestedPermission &&
        activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)

    // Re-check camera permission whenever returning from App Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                hasCameraPermission = granted
                if (granted && cameraBindError) {
                    cameraBindError = false
                    cameraRetryKey++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasRequestedPermission = true
        hasCameraPermission = granted
        if (granted) {
            cameraBindError = false
            cameraRetryKey++
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !hasRequestedPermission) {
            hasRequestedPermission = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        viewModel.endExternalIntentFlow()
        if (uris.isNotEmpty()) viewModel.importGalleryImages(uris)
    }

    val pdfImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.endExternalIntentFlow()
        if (uri != null) viewModel.importPdfUri(uri)
    }

    val mlKitScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.endExternalIntentFlow()
        if (result.resultCode == Activity.RESULT_OK) {
            val payload = viewModel.scannerManager.parseActivityResult(result.data)
            if (payload != null) {
                viewModel.importMlKitPayload(payload)
            }
        }
    }

    val imageCaptureRef = remember { mutableStateOf<ImageCapture?>(null) }
    val modeListState = rememberLazyListState()
    val allModes = remember { ScanStudioMode.entries }

    LaunchedEffect(activeMode) {
        val idx = allModes.indexOf(activeMode).coerceAtLeast(0)
        modeListState.animateScrollToItem((idx - 1).coerceAtLeast(0))
        if (activeMode == ScanStudioMode.MEGA_SCAN) {
            autoCaptureEnabled = true
        }
        if (activeMode != ScanStudioMode.ID_CARDS) {
            viewModel.clearIdCardSession()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ScanStudioEvent.OpenDocument -> onOpenDocument(event.documentId, event.initialTab)
                is ScanStudioEvent.ExportReady -> {
                    viewModel.beginExternalIntentFlow()
                    ShareIntentHelper.openExportedFile(context, event.result.shareUri, event.result.mimeType)
                    onOpenDocument(event.documentId, 0)
                }
                is ScanStudioEvent.ShowMessage -> {
                    val msg = when (event.key) {
                        ScanStudioMessageKey.CAPTURE_FAILED -> context.getString(R.string.scan_capture_failed)
                        ScanStudioMessageKey.NO_BARCODE_FOUND -> context.getString(R.string.barcode_none_found)
                        ScanStudioMessageKey.BARCODE_SCAN_FAILED -> context.getString(R.string.barcode_scan_failed)
                        ScanStudioMessageKey.ID_FRONT_CAPTURED -> context.getString(R.string.scan_id_front_saved_next_back)
                        ScanStudioMessageKey.SAVE_FAILED -> context.getString(R.string.home_scan_failed)
                        ScanStudioMessageKey.PDF_IMPORTED -> context.getString(R.string.tool_pdf_imported_msg)
                        ScanStudioMessageKey.PDF_IMPORT_FAILED -> context.getString(R.string.tool_pdf_import_failed)
                        ScanStudioMessageKey.FILTER_APPLIED_ALL -> context.getString(R.string.review_filter_applied_all_msg)
                        ScanStudioMessageKey.PAGE_LIMIT_REACHED -> context.getString(R.string.scan_page_limit_reached, event.detail)
                        ScanStudioMessageKey.GALLERY_IMPORT_DISABLED -> context.getString(R.string.tool_gallery_import_disabled)
                    }
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            }
        }
    }

    BackHandler(enabled = showAllFeatures) {
        showAllFeatures = false
    }

    BackHandler(enabled = stage == ScanStudioStage.CAMERA && retakePageIndex != null) {
        viewModel.cancelRetake()
    }

    BackHandler(
        enabled = stage == ScanStudioStage.CAMERA &&
            retakePageIndex == null &&
            !showAllFeatures &&
            hasActiveSession
    ) {
        showDiscardConfirm = true
    }

    fun triggerShutterCapture() {
        val capture = imageCaptureRef.value ?: return
        if (isTakingPhoto || isProcessing) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        // Snapshot capture configuration at shutter tap so mode switches can't race capture callbacks
        val capturedMode = activeMode
        val capturedSubType = idCardSubType
        val capturedAutoEnhance = autoEnhance
        val capturedHintQuad = liveDetectedQuad
        isTakingPhoto = true
        liveStabilityProgress = 0f
        stableSinceMs = 0L
        capture.flashMode = if (hasFlashUnit) flashMode else ImageCapture.FLASH_MODE_OFF
        val outputFile = viewModel.createCaptureTempFile()
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outputFile).build()
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    isTakingPhoto = false
                    viewModel.onPhotoCaptured(
                        capturedFile = outputFile,
                        mode = capturedMode,
                        idCardSubType = capturedSubType,
                        autoEnhance = capturedAutoEnhance,
                        hintQuad = capturedHintQuad
                    )
                }

                override fun onError(exception: ImageCaptureException) {
                    isTakingPhoto = false
                    runCatching { outputFile.delete() }
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.scan_capture_failed))
                    }
                }
            }
        )
    }

    fun launchMlKitAutoCrop() {
        if (activity == null) return
        scope.launch {
            try {
                viewModel.beginExternalIntentFlow()
                val sender = viewModel.scannerManager.getStartScanIntentSender(
                    activity = activity,
                    allowGalleryImport = appSettings.allowGalleryImport,
                    pageLimit = appSettings.scanPageLimit,
                    cleanupMode = appSettings.scannerCleanupMode
                )
                mlKitScannerLauncher.launch(IntentSenderRequest.Builder(sender).build())
            } catch (_: Exception) {
                viewModel.cancelExternalIntentFlow()
                snackbarHostState.showSnackbar(context.getString(R.string.scanner_fallback_dialog_message))
            }
        }
    }

    if (stage == ScanStudioStage.REVIEW && reviewPages.isNotEmpty()) {
        ScanReviewScreen(
            pages = reviewPages,
            initialPageIndex = preferredReviewIndex,
            documentTitle = documentTitle,
            isSaving = isProcessing,
            saveProgress = saveProgress,
            filterEngine = viewModel.filterEngine,
            snackbarHostState = snackbarHostState,
            isAppendMode = appendTargetId != null,
            onNavigateBackToCamera = { viewModel.returnToCameraFromReview() },
            onAddPage = { viewModel.returnToCameraToAddPage() },
            onRetakePage = { idx -> viewModel.startRetakePage(idx) },
            onDeletePage = { idx -> viewModel.deleteReviewPage(idx) },
            onRotatePageLeft = { idx -> viewModel.rotatePageLeft(idx) },
            onUpdatePageFilter = { idx, filter, brightness, contrast, persist ->
                viewModel.updatePageFilter(idx, filter, brightness, contrast, persist)
            },
            onCommitFilterAdjustments = { viewModel.commitReviewSessionState() },
            onApplyFilterToAll = { filter, brightness, contrast ->
                viewModel.applyFilterToAllPages(filter, brightness, contrast)
            },
            onUpdatePageCrop = { idx, quad -> viewModel.updatePageCropQuad(idx, quad) },
            onAutoDetectCrop = { page -> viewModel.detectQuadForPage(page) },
            onUpdateTitle = { newTitle -> viewModel.updateDocumentTitle(newTitle) },
            onConfirmSave = { viewModel.saveReviewedDocument(activeMode) }
        )
        return
    }

    val showBatchCapturedBar = retakePageIndex == null &&
        (activeMode == ScanStudioMode.BATCH || activeMode == ScanStudioMode.MEGA_SCAN || activeMode == ScanStudioMode.SINGLE) &&
        reviewPages.isNotEmpty()

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Control Bar: Close | Flash | Auto-Enhance | HD | More
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = {
                            if (retakePageIndex != null) {
                                viewModel.cancelRetake()
                            } else if (hasActiveSession) {
                                showDiscardConfirm = true
                            } else {
                                viewModel.clearSession()
                                onNavigateBack()
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("scan_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = Color.White
                        )
                    }

                    IconButton(
                        onClick = {
                            if (!hasFlashUnit) return@IconButton
                            flashMode = when (flashMode) {
                                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                else -> ImageCapture.FLASH_MODE_AUTO
                            }
                            imageCaptureRef.value?.flashMode = flashMode
                        },
                        enabled = hasFlashUnit,
                        modifier = Modifier
                            .size(48.dp)
                            .alpha(if (hasFlashUnit) 1f else 0.35f)
                            .testTag("scan_flash_btn")
                    ) {
                        Icon(
                            imageVector = when {
                                !hasFlashUnit -> Icons.Default.FlashOff
                                flashMode == ImageCapture.FLASH_MODE_ON -> Icons.Default.FlashOn
                                flashMode == ImageCapture.FLASH_MODE_OFF -> Icons.Default.FlashOff
                                else -> Icons.Default.FlashAuto
                            },
                            contentDescription = stringResource(R.string.scan_cd_flash),
                            tint = if (hasFlashUnit && flashMode == ImageCapture.FLASH_MODE_ON) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White
                            }
                        )
                    }

                    IconButton(
                        onClick = { autoEnhance = !autoEnhance },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("scan_enhance_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = stringResource(R.string.scan_cd_enhance),
                            tint = if (autoEnhance) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.65f)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Transparent,
                        border = BorderStroke(
                            1.5.dp,
                            if (hdEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.65f)
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !isTakingPhoto) { hdEnabled = !hdEnabled }
                            .padding(horizontal = 2.dp)
                            .testTag("scan_hd_toggle")
                    ) {
                        Text(
                            text = stringResource(R.string.scan_hd_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (hdEnabled) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }

                    // Toggle live Auto-Capture lock-on (when quad stabilizes, auto-captures & straightens)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (autoCaptureEnabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                        } else {
                            Color.Transparent
                        },
                        border = BorderStroke(
                            1.dp,
                            if (autoCaptureEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = !isTakingPhoto && !isProcessing) {
                                autoCaptureEnabled = !autoCaptureEnabled
                                if (!autoCaptureEnabled) {
                                    liveStabilityProgress = 0f
                                    stableSinceMs = 0L
                                }
                            }
                            .testTag("scan_auto_edge_btn")
                    ) {
                        Text(
                            text = stringResource(R.string.scan_auto_edge_short),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (autoCaptureEnabled) Color.White else Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scan_more_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreHoriz,
                                contentDescription = stringResource(R.string.action_more),
                                tint = Color.White
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            if (showGrid) R.string.scan_hide_grid else R.string.scan_show_grid
                                        )
                                    )
                                },
                                onClick = {
                                    showGrid = !showGrid
                                    showMoreMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scan_use_auto_crop)) },
                                onClick = {
                                    showMoreMenu = false
                                    launchMlKitAutoCrop()
                                }
                            )
                            if (reviewPages.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.scan_discard_last_page)) },
                                    onClick = {
                                        viewModel.undoLastCaptured()
                                        showMoreMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Live CameraX Preview Area + Mode Overlays
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF101316))
                ) {
                    if (hasCameraPermission && !cameraBindError) {
                        val supportsLiveEdge = activeMode != ScanStudioMode.SCAN_CODE &&
                            activeMode != ScanStudioMode.ID_CARDS &&
                            activeMode != ScanStudioMode.BOOK &&
                            activeMode != ScanStudioMode.RESTORE_PHOTO

                        CameraPreviewSurface(
                            hdEnabled = hdEnabled,
                            flashMode = flashMode,
                            retryKey = cameraRetryKey,
                            edgeDetector = viewModel.edgeDetector,
                            enableLiveEdgeDetection = supportsLiveEdge && !isTakingPhoto && !isProcessing && !showAllFeatures,
                            onImageCaptureReady = { capture, flashAvailable ->
                                imageCaptureRef.value = capture
                                hasFlashUnit = flashAvailable
                            },
                            onCameraDisposed = {
                                imageCaptureRef.value = null
                                liveDetectedQuad = null
                                liveStabilityProgress = 0f
                            },
                            onLightingFeedback = { luma, steady ->
                                liveLightingHint = when {
                                    luma < 52 -> context.getString(R.string.scan_live_hint_low_light)
                                    !steady -> context.getString(R.string.scan_live_hint_hold_steady)
                                    else -> null
                                }
                            },
                            onQuadDetected = { detected ->
                                if (detected == null) {
                                    liveDetectedQuad = null
                                    liveStabilityProgress = 0f
                                    stableSinceMs = 0L
                                } else {
                                    val prev = liveDetectedQuad
                                    val smoothed = if (prev != null && prev.maxCornerDelta(detected) < 0.22f) {
                                        prev.lerp(detected, 0.42f)
                                    } else {
                                        detected
                                    }
                                    val delta = prev?.maxCornerDelta(smoothed) ?: 1f
                                    liveDetectedQuad = smoothed
                                    val now = android.os.SystemClock.elapsedRealtime()
                                    val holdMs = if (activeMode == ScanStudioMode.MEGA_SCAN) 500f else 780f
                                    val cooldownMs = if (activeMode == ScanStudioMode.MEGA_SCAN) 1_000L else 2_000L
                                    if (autoCaptureEnabled && supportsLiveEdge && retakePageIndex == null && !isTakingPhoto && !isProcessing && !showAllFeatures && delta < 0.032f) {
                                        if (stableSinceMs == 0L) stableSinceMs = now
                                        val elapsed = now - stableSinceMs
                                        val progress = (elapsed / holdMs).coerceIn(0f, 1f)
                                        liveStabilityProgress = progress
                                        if (progress >= 1f && (now - lastAutoCaptureMs) >= cooldownMs) {
                                            lastAutoCaptureMs = now
                                            stableSinceMs = 0L
                                            liveStabilityProgress = 0f
                                            triggerShutterCapture()
                                        }
                                    } else {
                                        stableSinceMs = 0L
                                        liveStabilityProgress = 0f
                                    }
                                }
                            },
                            onBindFailed = {
                                imageCaptureRef.value = null
                                cameraBindError = true
                            }
                        )

                        ModeGuidanceOverlay(
                            mode = activeMode,
                            showGrid = showGrid,
                            idCardSubType = idCardSubType,
                            capturedIdSideCount = if (activeMode == ScanStudioMode.ID_CARDS && idCardFrontFile != null) 1 else 0,
                            onSelectIdCardSubType = { idCardSubType = it },
                            liveFeedbackText = when {
                                liveLightingHint != null -> liveLightingHint
                                supportsLiveEdge && liveDetectedQuad != null && autoCaptureEnabled ->
                                    stringResource(R.string.scan_live_hint_hold_auto_capture)
                                else -> null
                            },
                            liveDetectedQuad = liveDetectedQuad,
                            liveStabilityProgress = liveStabilityProgress,
                            autoCaptureEnabled = autoCaptureEnabled
                        )

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Black.copy(alpha = 0.56f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 12.dp, top = 12.dp)
                                .testTag("scan_cleanup_mode_badge")
                        ) {
                            Text(
                                text = stringResource(
                                    if (appSettings.scannerCleanupMode == ScannerCleanupMode.FULL) {
                                        R.string.studio_cleanup_full_badge
                                    } else {
                                        R.string.studio_cleanup_basic_badge
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        if (activeMode == ScanStudioMode.MEGA_SCAN && retakePageIndex == null && appendTargetId == null) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = 12.dp, top = 12.dp)
                                    .testTag("scan_mega_counter_badge")
                            ) {
                                Text(
                                    text = stringResource(R.string.mega_scan_capturing_badge, reviewPages.size),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }

                        if (appendTargetId != null && retakePageIndex == null) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.Black.copy(alpha = 0.68f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.scan_adding_pages_banner),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        if (retakePageIndex != null) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = Color.Black.copy(alpha = 0.72f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.review_retaking_page_banner, (retakePageIndex ?: 0) + 1),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    TextButton(
                                        onClick = { viewModel.cancelRetake() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.action_cancel),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        CameraPermissionOrUnavailableCard(
                            permissionMissing = !hasCameraPermission,
                            permanentlyDenied = isPermanentlyDenied,
                            allowGalleryImport = appSettings.allowGalleryImport,
                            onRequestPermission = {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            onOpenAppSettings = {
                                viewModel.beginExternalIntentFlow()
                                runCatching {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(intent)
                                }
                            },
                            onRetryCamera = {
                                cameraBindError = false
                                cameraRetryKey++
                            },
                            onImportImages = {
                                viewModel.beginExternalIntentFlow()
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onImportFiles = {
                                viewModel.beginExternalIntentFlow()
                                pdfImportLauncher.launch(arrayOf("application/pdf"))
                            }
                        )
                    }

                    if (isProcessing || isTakingPhoto) {
                        val workingCd = stringResource(R.string.a11y_working)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics {
                                    contentDescription = workingCd
                                    liveRegion = LiveRegionMode.Polite
                                }
                            )
                        }
                    }
                }

                // Mode indicator / Swipeable Horizontal Mode Switcher Bar
                if (retakePageIndex == null && !showBatchCapturedBar) {
                    LazyRow(
                        state = modeListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 6.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        itemsIndexed(allModes, key = { _, m -> m.name }) { _, mode ->
                            val selected = mode == activeMode
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isTakingPhoto && !isProcessing) {
                                        if (activeMode != mode) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            activeMode = mode
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("scan_mode_tab_${mode.name.lowercase()}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(scanModeLabelRes(mode)),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color(0xFFB5BDC4)
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (retakePageIndex != null) {
                                stringResource(R.string.review_action_retake)
                            } else {
                                stringResource(scanModeLabelRes(activeMode))
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Bottom Shutter Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (showBatchCapturedBar) {
                        Box(
                            modifier = Modifier.width(86.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            IconButton(
                                onClick = { viewModel.undoLastCaptured() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("scan_batch_undo_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = stringResource(R.string.scan_discard_last_page),
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    } else if (retakePageIndex != null) {
                        Spacer(modifier = Modifier.width(86.dp))
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(86.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isTakingPhoto && !isProcessing) { showAllFeatures = true }
                                .padding(vertical = 6.dp)
                                .testTag("scan_all_features_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Apps,
                                contentDescription = stringResource(R.string.scan_all_features_title),
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.scan_all_features_title),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }

                    // Center slot: Large Shutter Button with Teal outer ring
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .border(4.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            .clickable(enabled = hasCameraPermission && !cameraBindError && !isTakingPhoto && !isProcessing) {
                                triggerShutterCapture()
                            }
                            .padding(7.dp)
                            .testTag("scan_shutter_btn")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }

                    if (showBatchCapturedBar) {
                        Box(
                            modifier = Modifier.width(86.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isProcessing) {
                                        viewModel.openReviewFromCamera()
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("scan_batch_review_thumb_btn")
                            ) {
                                Box(modifier = Modifier.size(54.dp)) {
                                    AsyncImage(
                                        model = reviewPages.last().originalFile,
                                        contentDescription = stringResource(R.string.review_open_cd, reviewPages.size),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(46.dp)
                                            .align(Alignment.BottomStart)
                                            .clip(RoundedCornerShape(6.dp))
                                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .align(Alignment.TopEnd)
                                            .offset(x = 2.dp, y = (-2).dp)
                                            .clip(CircleShape)
                                            .background(BatchBadgeCoral)
                                    ) {
                                        Text(
                                            text = reviewPages.size.toString(),
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.review_open_cd, reviewPages.size),
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    } else if (retakePageIndex != null) {
                        Spacer(modifier = Modifier.width(86.dp))
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (appSettings.allowGalleryImport) {
                                CompactBottomAction(
                                    icon = Icons.Default.Image,
                                    label = stringResource(R.string.scan_import_images_short),
                                    onClick = {
                                        viewModel.beginExternalIntentFlow()
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    tag = "scan_import_images_btn"
                                )
                            }
                            CompactBottomAction(
                                icon = Icons.Default.FileOpen,
                                label = stringResource(R.string.scan_import_files_short),
                                onClick = {
                                    viewModel.beginExternalIntentFlow()
                                    pdfImportLauncher.launch(arrayOf("application/pdf"))
                                },
                                tag = "scan_import_files_btn"
                            )
                        }
                    }
                }
            }

            if (showAllFeatures) {
                AllFeaturesOverlay(
                    activeMode = activeMode,
                    onSelectMode = { selected -> activeMode = selected },
                    onDismiss = { showAllFeatures = false }
                )
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(stringResource(R.string.studio_discard_title)) },
            text = { Text(stringResource(R.string.studio_discard_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        viewModel.clearSession()
                        onNavigateBack()
                    },
                    modifier = Modifier.testTag("studio_discard_confirm_btn")
                ) {
                    Text(
                        text = stringResource(R.string.studio_discard_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    barcodeResults?.let { detections ->
        BarcodeResultsBottomSheet(
            detections = detections,
            onDismiss = viewModel::dismissBarcodeResults
        )
    }
}

@Composable
private fun CameraPreviewSurface(
    hdEnabled: Boolean,
    flashMode: Int,
    retryKey: Int,
    edgeDetector: DocumentEdgeDetector,
    enableLiveEdgeDetection: Boolean,
    onImageCaptureReady: (ImageCapture, Boolean) -> Unit,
    onCameraDisposed: () -> Unit,
    onLightingFeedback: (avgLuma: Int, isSteady: Boolean) -> Unit,
    onQuadDetected: (NormalizedQuad?) -> Unit,
    onBindFailed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestEnableEdge by rememberUpdatedState(enableLiveEdgeDetection)
    val latestOnQuadDetected by rememberUpdatedState(onQuadDetected)
    val latestOnLightingFeedback by rememberUpdatedState(onLightingFeedback)
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, hdEnabled, retryKey) {
        var disposed = false
        var boundProvider: ProcessCameraProvider? = null
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener(
            {
                if (disposed) return@addListener
                // Defer binding via previewView.post so previewView.viewPort has laid-out dimensions
                previewView.post {
                    if (disposed) return@post
                    try {
                        val provider = cameraProviderFuture.get()
                        if (disposed) return@post
                        val selector = when {
                            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                            else -> {
                                onBindFailed()
                                return@post
                            }
                        }
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val capture = ImageCapture.Builder()
                            .setCaptureMode(
                                if (hdEnabled) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                                else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                            )
                            .setFlashMode(flashMode)
                            .build()

                        var lastLumaSampleMs = 0L
                        var lastEdgeSampleMs = 0L
                        var prevMeanLuma = -1
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { ia ->
                                ia.setAnalyzer(analysisExecutor) { image ->
                                    try {
                                        val now = System.currentTimeMillis()
                                        val plane = image.planes.firstOrNull()
                                        if (plane != null) {
                                            if (now - lastLumaSampleMs >= 450L) {
                                                lastLumaSampleMs = now
                                                val buf = plane.buffer.duplicate()
                                                buf.rewind()
                                                val total = buf.remaining()
                                                if (total > 0) {
                                                    val step = (total / 512).coerceAtLeast(1)
                                                    var sum = 0L
                                                    var count = 0
                                                    var idx = 0
                                                    while (idx < total) {
                                                        sum += (buf.get(idx).toInt() and 0xFF)
                                                        count++
                                                        idx += step
                                                    }
                                                    val mean = if (count > 0) (sum / count).toInt() else 128
                                                    val steady = prevMeanLuma < 0 || abs(mean - prevMeanLuma) < 18
                                                    prevMeanLuma = mean
                                                    if (!disposed) {
                                                        mainExecutor.execute {
                                                            if (!disposed) latestOnLightingFeedback(mean, steady)
                                                        }
                                                    }
                                                }
                                            }
                                            if (latestEnableEdge && now - lastEdgeSampleMs >= 110L) {
                                                lastEdgeSampleMs = now
                                                val detected = edgeDetector.detectQuadFromYPlane(
                                                    yBuffer = plane.buffer,
                                                    srcWidth = image.width,
                                                    srcHeight = image.height,
                                                    rowStride = plane.rowStride,
                                                    pixelStride = plane.pixelStride,
                                                    rotationDegrees = image.imageInfo.rotationDegrees
                                                )
                                                if (!disposed) {
                                                    mainExecutor.execute {
                                                        if (!disposed) latestOnQuadDetected(detected)
                                                    }
                                                }
                                            }
                                        }
                                    } finally {
                                        image.close()
                                    }
                                }
                            }

                        provider.unbindAll()
                        val viewPort = previewView.viewPort
                        val camera = if (viewPort != null) {
                            val useCaseGroup = UseCaseGroup.Builder()
                                .setViewPort(viewPort)
                                .addUseCase(preview)
                                .addUseCase(capture)
                                .addUseCase(analysis)
                                .build()
                            provider.bindToLifecycle(lifecycleOwner, selector, useCaseGroup)
                        } else {
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis)
                        }
                        boundProvider = provider
                        val hasFlash = camera.cameraInfo.hasFlashUnit()
                        if (!hasFlash) {
                            capture.flashMode = ImageCapture.FLASH_MODE_OFF
                        }
                        onImageCaptureReady(capture, hasFlash)
                    } catch (_: Exception) {
                        if (!disposed) onBindFailed()
                    }
                }
            },
            mainExecutor
        )

        onDispose {
            disposed = true
            onCameraDisposed()
            runCatching { boundProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun CompactBottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    tag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .testTag(tag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1
        )
    }
}

@Composable
private fun CameraPermissionOrUnavailableCard(
    permissionMissing: Boolean,
    permanentlyDenied: Boolean,
    allowGalleryImport: Boolean,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRetryCamera: () -> Unit,
    onImportImages: () -> Unit,
    onImportFiles: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.CameraAlt,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(
                if (permissionMissing) R.string.scan_camera_permission_title
                else R.string.scan_camera_unavailable_title
            ),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                if (permissionMissing) R.string.scan_camera_permission_desc
                else R.string.scan_camera_unavailable_desc
            ),
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFB5BDC4),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (permissionMissing) {
            if (permanentlyDenied) {
                Button(
                    onClick = onOpenAppSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("scan_open_settings_btn")
                ) {
                    Text(stringResource(R.string.scan_open_app_settings))
                }
            } else {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("scan_grant_camera_btn")
                ) {
                    Text(stringResource(R.string.scan_grant_camera_cta))
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        } else {
            Button(
                onClick = onRetryCamera,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("scan_retry_camera_btn")
            ) {
                Text(stringResource(R.string.scan_retry_camera))
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (allowGalleryImport) {
                OutlinedButton(
                    onClick = onImportImages,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.scan_import_images_short))
                }
            }
            OutlinedButton(
                onClick = onImportFiles,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.scan_import_files_short))
            }
        }
    }
}

private fun scanModeLabelRes(mode: ScanStudioMode): Int = when (mode) {
    ScanStudioMode.TO_WORD -> R.string.tool_to_word
    ScanStudioMode.TO_EXCEL -> R.string.tool_to_excel
    ScanStudioMode.SINGLE -> R.string.scan_mode_single
    ScanStudioMode.BATCH -> R.string.scan_mode_batch
    ScanStudioMode.MEGA_SCAN -> R.string.tool_mega_scan
    ScanStudioMode.ID_CARDS -> R.string.tool_id_cards
    ScanStudioMode.QUESTION_SET -> R.string.tool_question_set
    ScanStudioMode.EXTRACT_TEXT -> R.string.tool_extract_text
    ScanStudioMode.BOOK -> R.string.tool_book
    ScanStudioMode.WHITEBOARD -> R.string.tool_whiteboard
    ScanStudioMode.SLIDES -> R.string.tool_slides
    ScanStudioMode.RESTORE_PHOTO -> R.string.tool_restore_photo
    ScanStudioMode.TIMESTAMP -> R.string.tool_timestamp
    ScanStudioMode.SCAN_CODE -> R.string.tool_scan_code
}
