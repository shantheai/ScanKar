package com.example.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.example.R
import com.example.data.model.OcrLanguage
import com.example.data.security.AppPinVerifyResult
import com.example.data.security.BiometricHelper
import com.example.scanner.ShareIntentHelper
import com.example.ui.common.BarcodeResultsBottomSheet
import com.example.ui.common.ConfirmDeleteDialog
import com.example.ui.common.CreateFolderDialog
import com.example.ui.common.ManageTagsDialog
import com.example.ui.common.MoveToFolderBottomSheet
import com.example.ui.common.PinEntryDialog
import com.example.ui.common.RenameDocumentDialog
import com.example.ui.common.localizedLabel
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import com.example.ui.theme.fontFamilyForText
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    onNavigateBack: () -> Unit,
    onScanMorePages: (Long) -> Unit = {},
    viewModel: DocumentViewerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val unlockedDocumentIds by viewModel.unlockedDocumentIds.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val extended = ScanKaroTheme.extendedColors

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showAddMorePagesSheet by remember { mutableStateOf(false) }
    var showReorderSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showTagsDialog by remember { mutableStateOf(false) }
    var showMoveSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showDeletePageConfirm by remember { mutableStateOf<Long?>(null) }
    var showDeleteDocConfirm by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showOverwriteOcrConfirm by remember { mutableStateOf(false) }
    var pinError by remember(viewModel.documentId) { mutableStateOf<String?>(null) }
    var pinLockoutSeconds by remember(viewModel.documentId) { mutableStateOf(0L) }
    var isVerifyingPin by remember(viewModel.documentId) { mutableStateOf(false) }

    val appendPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        viewModel.endExternalIntentFlow()
        if (uris.isNotEmpty()) viewModel.appendPages(uris)
    }

    val details = uiState.documentDetails
    val pages = details?.orderedPages.orEmpty()
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    val currentPageIndex = pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val currentPage = pages.getOrNull(currentPageIndex)
    val isLockedDocUnlocked = viewModel.documentId in unlockedDocumentIds
    val requiresLockGate = details != null &&
        details.document.isLocked &&
        !isLockedDocUnlocked
    val hasUnsavedEdits = (uiState.tableDirty || uiState.textDirty) && !requiresLockGate

    var consumedInitialReorder by remember(viewModel.documentId) { mutableStateOf(false) }
    LaunchedEffect(viewModel.openReorderOnStart, pages.size, requiresLockGate) {
        if (viewModel.openReorderOnStart && !consumedInitialReorder && !requiresLockGate && pages.size > 1) {
            consumedInitialReorder = true
            showReorderSheet = true
        }
    }

    DisposableEffect(details?.document?.isLocked) {
        viewModel.setViewingLockedDocument(details?.document?.isLocked == true)
        onDispose {
            viewModel.setViewingLockedDocument(false)
        }
    }

    val triggerOcrOnCurrentPage: () -> Unit = {
        if (uiState.textDirty || uiState.tableDirty) {
            showOverwriteOcrConfirm = true
        } else {
            viewModel.runOcrOnPage(currentPageIndex)
        }
    }

    val handleBackNavigation: () -> Unit = {
        if (hasUnsavedEdits) {
            showUnsavedDialog = true
        } else {
            onNavigateBack()
        }
    }

    BackHandler(enabled = hasUnsavedEdits) {
        showUnsavedDialog = true
    }

    LaunchedEffect(pages.size) {
        if (pages.isNotEmpty() && pagerState.currentPage >= pages.size) {
            pagerState.scrollToPage((pages.size - 1).coerceAtLeast(0))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                ViewerEvent.DocumentDeleted -> onNavigateBack()

                is ViewerEvent.ExportSaved -> {
                    val savedMsg = context.getString(R.string.export_saved_toast, event.result.fileName)
                    val openLabel = context.getString(R.string.action_open)
                    scope.launch {
                        val action = snackbarHostState.showSnackbar(
                            message = savedMsg,
                            actionLabel = openLabel,
                            duration = SnackbarDuration.Long
                        )
                        if (action == SnackbarResult.ActionPerformed) {
                            viewModel.beginExternalIntentFlow()
                            val opened = ShareIntentHelper.openExportedFile(
                                context = context,
                                uri = event.result.shareUri,
                                mimeType = event.result.mimeType
                            )
                            if (!opened) {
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
                }

                is ViewerEvent.QuickShareReady -> {
                    showExportSheet = false
                    viewModel.beginExternalIntentFlow()
                    val chooserTitle = context.getString(R.string.action_share)
                    if (event.preferWhatsApp) {
                        ShareIntentHelper.shareFileToWhatsAppOrChooser(
                            context = context,
                            uri = event.result.shareUri,
                            mimeType = event.result.mimeType,
                            title = event.result.fileName,
                            chooserTitle = chooserTitle
                        )
                    } else {
                        ShareIntentHelper.shareFileSystemChooser(
                            context = context,
                            uri = event.result.shareUri,
                            mimeType = event.result.mimeType,
                            title = event.result.fileName,
                            chooserTitle = chooserTitle
                        )
                    }
                }

                is ViewerEvent.ShowMessage -> {
                    val msg = when (event.key) {
                        ViewerMessageKey.OCR_SUCCESS -> context.getString(R.string.viewer_ocr_done)
                        ViewerMessageKey.OCR_EMPTY -> context.getString(R.string.viewer_ocr_no_text)
                        ViewerMessageKey.OCR_ERROR -> event.detail.ifBlank { context.getString(R.string.viewer_ocr_failed) }
                        ViewerMessageKey.OCR_CANCELLED -> context.getString(R.string.tool_operation_cancelled)
                        ViewerMessageKey.TABLE_SAVED -> context.getString(R.string.table_saved_toast)
                        ViewerMessageKey.TEXT_SAVED -> context.getString(R.string.text_saved_toast)
                        ViewerMessageKey.PAGE_ROTATED -> context.getString(R.string.viewer_page_rotated)
                        ViewerMessageKey.PAGE_DELETED -> context.getString(R.string.viewer_page_deleted)
                        ViewerMessageKey.PAGES_REORDERED -> context.getString(R.string.viewer_pages_reordered)
                        ViewerMessageKey.PAGES_ADDED -> context.getString(R.string.viewer_pages_added, event.detail)
                        ViewerMessageKey.EXPORT_FAILED -> context.getString(R.string.viewer_export_failed)
                        ViewerMessageKey.SHARE_FAILED -> context.getString(R.string.viewer_share_failed)
                        ViewerMessageKey.NO_BARCODE_FOUND -> context.getString(R.string.barcode_none_found)
                        ViewerMessageKey.BARCODE_SCAN_FAILED -> context.getString(R.string.barcode_scan_failed)
                        ViewerMessageKey.DOCUMENT_RENAMED -> context.getString(R.string.viewer_renamed)
                        ViewerMessageKey.SMART_RENAMED -> context.getString(R.string.viewer_smart_renamed, event.detail)
                        ViewerMessageKey.SMART_RENAME_NO_OCR -> context.getString(R.string.viewer_smart_rename_no_ocr)
                        ViewerMessageKey.TAGS_SAVED -> context.getString(R.string.viewer_tags_saved)
                        ViewerMessageKey.DOCUMENT_MOVED -> context.getString(R.string.home_moved_message)
                    }
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = handleBackNavigation,
                        modifier = Modifier.testTag("viewer_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back)
                        )
                    }
                },
                title = {
                    val titleText = if (requiresLockGate) {
                        stringResource(R.string.badge_locked)
                    } else {
                        details?.document?.title ?: stringResource(R.string.app_name)
                    }
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = fontFamilyForText(titleText)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    if (details != null && !requiresLockGate) {
                        IconButton(
                            onClick = { viewModel.toggleStar() },
                            modifier = Modifier.testTag("viewer_star_button")
                        ) {
                            val starred = details.document.isStarred
                            Icon(
                                imageVector = if (starred) Icons.Default.Star else Icons.Outlined.StarBorder,
                                contentDescription = stringResource(R.string.cd_toggle_star),
                                tint = if (starred) extended.warning else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { showExportSheet = true },
                            modifier = Modifier.testTag("viewer_export_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = stringResource(R.string.export_sheet_title),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.testTag("viewer_overflow_button")
                            ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.cd_more_options)
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_rename)) },
                                leadingIcon = { Icon(Icons.Default.Edit, null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showRenameDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.viewer_smart_rename_action)) },
                                leadingIcon = { Icon(Icons.Default.AutoAwesome, null) },
                                onClick = {
                                    showOverflowMenu = false
                                    viewModel.applySmartRenameFromOcr()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_tags)) },
                                leadingIcon = { Icon(Icons.Default.Label, null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showTagsDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_move)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showMoveSheet = true
                                }
                            )
                            if (uiState.settings.allowGalleryImport) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.viewer_add_pages)) },
                                    leadingIcon = { Icon(Icons.Default.AddPhotoAlternate, null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.beginExternalIntentFlow()
                                        appendPhotoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.action_delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Delete,
                                        null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showDeleteDocConfirm = true
                                }
                            )
                        }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        if (details == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(ScanKaroSpacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Description,
                    contentDescription = null,
                    tint = extended.textMuted,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.height(ScanKaroSpacing.md))
                Text(
                    text = stringResource(R.string.viewer_doc_not_found_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(ScanKaroSpacing.xs))
                Text(
                    text = stringResource(R.string.viewer_doc_not_found_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = extended.textMuted,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(ScanKaroSpacing.lg))
                Button(onClick = onNavigateBack) {
                    Text(stringResource(R.string.cd_navigate_back))
                }
            }
            return@Scaffold
        }

        if (requiresLockGate) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(R.string.pin_unlock_doc_title),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val ocrProgress = uiState.ocrProgress
            if (ocrProgress != null && uiState.isRunningOcr) {
                com.example.ui.common.DocumentOcrProgressBanner(
                    progress = ocrProgress,
                    onCancel = viewModel::cancelOcr
                )
            } else if (uiState.isRunningOcr || uiState.isMutatingPage || uiState.isExporting) {
                val workingDesc = stringResource(R.string.a11y_working)
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = workingDesc
                            liveRegion = LiveRegionMode.Polite
                        }
                )
            }

            // Segmented Studio Mode Switcher: Pages | Table | Text
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScanKaroSpacing.lg, vertical = ScanKaroSpacing.sm)
            ) {
                StudioTab.entries.forEachIndexed { idx, tab ->
                    val labelRes = when (tab) {
                        StudioTab.PAGES -> R.string.studio_tab_pages
                        StudioTab.TABLE -> R.string.studio_tab_table
                        StudioTab.TEXT -> R.string.studio_tab_text
                    }
                    SegmentedButton(
                        selected = uiState.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(idx, StudioTab.entries.size),
                        modifier = Modifier.testTag("studio_tab_${tab.name.lowercase()}")
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            when (uiState.activeTab) {
                StudioTab.PAGES -> {
                    var isVerticalScrollMode by rememberSaveable { mutableStateOf(false) }
                    var isCurrentPageZoomed by remember { mutableStateOf(false) }
                    val verticalListState = rememberLazyListState()

                    LaunchedEffect(pagerState.currentPage) {
                        isCurrentPageZoomed = false
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        // OCR Language selector chips + Paged / Vertical Scroll view toggle
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = ScanKaroSpacing.lg, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item {
                                FilterChip(
                                    selected = isVerticalScrollMode,
                                    onClick = {
                                        isVerticalScrollMode = !isVerticalScrollMode
                                        isCurrentPageZoomed = false
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (isVerticalScrollMode) Icons.Default.ViewAgenda else Icons.Default.ViewCarousel,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            stringResource(
                                                if (isVerticalScrollMode) R.string.viewer_scroll_vertical else R.string.viewer_scroll_paged
                                            )
                                        )
                                    },
                                    modifier = Modifier.testTag("viewer_scroll_mode_toggle")
                                )
                            }
                            items(OcrLanguage.entries.size) { i ->
                                val lang = OcrLanguage.entries[i]
                                FilterChip(
                                    selected = uiState.ocrLanguage == lang,
                                    onClick = { viewModel.selectOcrLanguage(lang) },
                                    label = { Text(lang.localizedLabel()) }
                                )
                            }
                        }

                        // Page Viewer (Zoomable Carousel OR Continuous Vertical Scroll)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = ScanKaroSpacing.lg, vertical = ScanKaroSpacing.sm)
                        ) {
                            if (pages.isNotEmpty()) {
                                if (isVerticalScrollMode) {
                                    LazyColumn(
                                        state = verticalListState,
                                        verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md),
                                        contentPadding = PaddingValues(bottom = 48.dp),
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("viewer_vertical_list")
                                    ) {
                                        itemsIndexed(pages, key = { _, p -> p.id }) { pageIdx, page ->
                                            val pageAspect = if (page.imageWidth > 0 && page.imageHeight > 0) {
                                                (page.imageWidth.toFloat() / page.imageHeight.toFloat()).coerceIn(0.45f, 2.0f)
                                            } else {
                                                0.71f
                                            }
                                            Surface(
                                                shape = MaterialTheme.shapes.medium,
                                                color = MaterialTheme.colorScheme.surface,
                                                border = BorderStroke(1.dp, extended.border),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(pageAspect)
                                            ) {
                                                val request = remember(page.imagePath, page.updatedAt, uiState.imageVersionCounter) {
                                                    val cacheKey = "${page.imagePath}_${page.updatedAt}_${uiState.imageVersionCounter}"
                                                    ImageRequest.Builder(context)
                                                        .data(File(page.imagePath))
                                                        .size(Size(1800, 2400))
                                                        .memoryCacheKey(cacheKey)
                                                        .diskCacheKey(cacheKey)
                                                        .build()
                                                }
                                                ZoomablePageImage(
                                                    model = request,
                                                    imageWidth = page.imageWidth,
                                                    imageHeight = page.imageHeight,
                                                    contentDescription = stringResource(
                                                        R.string.viewer_page_indicator,
                                                        pageIdx + 1,
                                                        pages.size
                                                    ),
                                                    resetKey = page.id,
                                                    onZoomChanged = {}
                                                )
                                            }
                                        }
                                    }

                                    val visibleIdx = verticalListState.firstVisibleItemIndex
                                        .coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                                    Surface(
                                        shape = MaterialTheme.shapes.large,
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                        border = BorderStroke(1.dp, extended.border),
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = ScanKaroSpacing.md)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.viewer_page_indicator,
                                                visibleIdx + 1,
                                                pages.size
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                } else {
                                    HorizontalPager(
                                        state = pagerState,
                                        userScrollEnabled = !isCurrentPageZoomed,
                                        modifier = Modifier.fillMaxSize()
                                    ) { pageIdx ->
                                        val page = pages.getOrNull(pageIdx) ?: return@HorizontalPager
                                        Surface(
                                            shape = MaterialTheme.shapes.medium,
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, extended.border),
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            val request = remember(page.imagePath, page.updatedAt, uiState.imageVersionCounter) {
                                                val cacheKey = "${page.imagePath}_${page.updatedAt}_${uiState.imageVersionCounter}"
                                                ImageRequest.Builder(context)
                                                    .data(File(page.imagePath))
                                                    .size(Size(1800, 2400))
                                                    .memoryCacheKey(cacheKey)
                                                    .diskCacheKey(cacheKey)
                                                    .build()
                                            }
                                            ZoomablePageImage(
                                                model = request,
                                                imageWidth = page.imageWidth,
                                                imageHeight = page.imageHeight,
                                                contentDescription = stringResource(
                                                    R.string.viewer_page_indicator,
                                                    pageIdx + 1,
                                                    pages.size
                                                ),
                                                resetKey = "${page.id}_${pagerState.currentPage}",
                                                onZoomChanged = { zoomed ->
                                                    if (pageIdx == pagerState.currentPage) {
                                                        isCurrentPageZoomed = zoomed
                                                    }
                                                }
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = MaterialTheme.shapes.large,
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                        border = BorderStroke(1.dp, extended.border),
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = ScanKaroSpacing.md)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.viewer_page_indicator,
                                                currentPageIndex + 1,
                                                pages.size
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Prominent Add More Pages CTA directly below the pages
                        FilledTonalButton(
                            onClick = { showAddMorePagesSheet = true },
                            enabled = !uiState.isMutatingPage,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ScanKaroSpacing.lg)
                                .padding(top = 4.dp)
                                .height(48.dp)
                                .testTag("viewer_add_more_pages_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddCircleOutline,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.viewer_add_more_pages))
                        }

                        // Page Action Chips Bar
                        LazyRow(
                            contentPadding = PaddingValues(
                                horizontal = ScanKaroSpacing.lg,
                                vertical = ScanKaroSpacing.sm
                            ),
                            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                        ) {
                            item {
                                AssistChip(
                                    onClick = triggerOcrOnCurrentPage,
                                    enabled = !uiState.isRunningOcr && currentPage != null,
                                    label = { Text(stringResource(R.string.viewer_run_ocr)) },
                                    leadingIcon = { Icon(Icons.Default.TextFields, null, Modifier.size(18.dp)) },
                                    modifier = Modifier.testTag("viewer_run_ocr_chip")
                                )
                            }
                            item {
                                AssistChip(
                                    onClick = { viewModel.scanBarcodesOnPage(currentPageIndex) },
                                    enabled = currentPage != null,
                                    label = { Text(stringResource(R.string.viewer_scan_qr_chip)) },
                                    leadingIcon = { Icon(Icons.Default.QrCodeScanner, null, Modifier.size(18.dp)) },
                                    modifier = Modifier.testTag("viewer_scan_qr_chip")
                                )
                            }
                            item {
                                AssistChip(
                                    onClick = { currentPage?.let { viewModel.rotatePage(it.id) } },
                                    enabled = !uiState.isMutatingPage && currentPage != null,
                                    label = { Text(stringResource(R.string.viewer_rotate)) },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.RotateRight, null, Modifier.size(18.dp))
                                    },
                                    modifier = Modifier.testTag("viewer_rotate_chip")
                                )
                            }
                            if (pages.size > 1) {
                                item {
                                    AssistChip(
                                        onClick = { showReorderSheet = true },
                                        label = { Text(stringResource(R.string.viewer_reorder)) },
                                        leadingIcon = { Icon(Icons.Default.SwapVert, null, Modifier.size(18.dp)) },
                                        modifier = Modifier.testTag("viewer_reorder_chip")
                                    )
                                }
                            }
                            item {
                                AssistChip(
                                    onClick = { currentPage?.let { showDeletePageConfirm = it.id } },
                                    enabled = !uiState.isMutatingPage && currentPage != null,
                                    label = { Text(stringResource(R.string.viewer_delete_page)) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Delete,
                                            null,
                                            Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    modifier = Modifier.testTag("viewer_delete_page_chip")
                                )
                            }
                        }
                    }
                }

                StudioTab.TABLE -> {
                    TableEditorPane(
                        table = uiState.editableTable,
                        hasExtractedText = uiState.editableBlocks.any { it.text.isNotBlank() },
                        isDirty = uiState.tableDirty,
                        canUndo = uiState.canUndoTable,
                        canRedo = uiState.canRedoTable,
                        highlightedColumn = uiState.highlightedColumn,
                        isRunningOcr = uiState.isRunningOcr,
                        onRunOcr = triggerOcrOnCurrentPage,
                        onConvertTextToTable = { viewModel.convertCurrentTextToTable() },
                        onHighlightColumn = { viewModel.highlightColumn(it) },
                        onUpdateHeader = { col, value -> viewModel.updateHeaderCell(col, value) },
                        onUpdateCell = { row, col, value -> viewModel.updateBodyCell(row, col, value) },
                        onAddRow = { viewModel.addTableRow() },
                        onDeleteRow = { viewModel.deleteTableRow(it) },
                        onMergeRowWithNext = { viewModel.mergeRowWithNext(it) },
                        onAddColumn = {
                            viewModel.addTableColumn(context.getString(R.string.table_default_col_prefix))
                        },
                        onDeleteColumn = { viewModel.deleteTableColumn(it) },
                        onMergeColumnWithNext = { viewModel.mergeColumnWithNext(it) },
                        onUndo = { viewModel.undoTableEdit() },
                        onRedo = { viewModel.redoTableEdit() },
                        onSave = { viewModel.saveTableChanges() },
                        onDeleteDocument = { showDeleteDocConfirm = true },
                        modifier = Modifier.weight(1f)
                    )
                }

                StudioTab.TEXT -> {
                    TextEditorPane(
                        blocks = uiState.editableBlocks,
                        isDirty = uiState.textDirty,
                        findQuery = uiState.findInDocumentQuery,
                        isRunningOcr = uiState.isRunningOcr,
                        documentTitle = details.document.title,
                        onRunOcr = triggerOcrOnCurrentPage,
                        onFindQueryChange = { viewModel.updateFindQuery(it) },
                        onUpdateBlock = { id, value -> viewModel.updateBlockText(id, value) },
                        onAddBlock = { viewModel.addTextBlock(pageIndex = currentPageIndex) },
                        onDeleteBlock = { viewModel.deleteTextBlock(it) },
                        onSave = { viewModel.saveTextBlocks() },
                        isLowConfidence = uiState.isLowOcrConfidence,
                        onRetryHindi = {
                            viewModel.retryOcrWithLanguage(OcrLanguage.HINDI, currentPageIndex)
                        },
                        onRetryEnglish = {
                            viewModel.retryOcrWithLanguage(OcrLanguage.ENGLISH, currentPageIndex)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (requiresLockGate) {
        LaunchedEffect(viewModel.documentId, requiresLockGate) {
            pinLockoutSeconds = viewModel.remainingLockoutSeconds()
        }
        val biometricAllowed = uiState.settings.biometricUnlockEnabled &&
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
                                if (viewModel.onBiometricUnlockVerified()) {
                                    pinError = null
                                    pinLockoutSeconds = 0L
                                } else {
                                    val rem = viewModel.remainingLockoutSeconds()
                                    pinLockoutSeconds = rem
                                    pinError = context.getString(R.string.pin_lockout_error, rem)
                                }
                            }
                        },
                        onError = { err -> pinError = err }
                    )
                }
            }
        } else {
            null
        }
        PinEntryDialog(
            title = stringResource(R.string.pin_unlock_doc_title),
            subtitle = stringResource(R.string.pin_unlock_doc_subtitle),
            expectedPinLength = uiState.settings.pinLength,
            errorMessage = pinError,
            lockoutRemainingSeconds = pinLockoutSeconds,
            isVerifying = isVerifyingPin,
            onLockoutExpired = {
                pinLockoutSeconds = 0L
                pinError = null
            },
            onBiometricClick = biometricClick,
            onDismiss = onNavigateBack,
            onSubmitPin = { pin ->
                if (isVerifyingPin) return@PinEntryDialog
                scope.launch {
                    isVerifyingPin = true
                    try {
                        when (val result = viewModel.verifyDocumentPin(pin)) {
                            AppPinVerifyResult.Success -> {
                                pinError = null
                                pinLockoutSeconds = 0L
                                viewModel.markDocumentUnlocked()
                            }

                            is AppPinVerifyResult.Incorrect -> {
                                pinError = context.getString(R.string.pin_wrong_error)
                            }

                            is AppPinVerifyResult.LockedOut -> {
                                pinLockoutSeconds = result.remainingSeconds
                                pinError = context.getString(R.string.pin_lockout_error, result.remainingSeconds)
                            }

                            AppPinVerifyResult.KeystoreCorrupted -> {
                                pinError = context.getString(R.string.security_keystore_corrupted_error)
                            }
                        }
                    } finally {
                        isVerifyingPin = false
                    }
                }
            }
        )
    }

    if (showAddMorePagesSheet && details != null && !requiresLockGate) {
        ModalBottomSheet(
            onDismissRequest = { showAddMorePagesSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.viewer_add_more_pages),
                    style = MaterialTheme.typography.titleLarge
                )
                Button(
                    onClick = {
                        showAddMorePagesSheet = false
                        onScanMorePages(viewModel.documentId)
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("viewer_add_pages_scan_btn")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.viewer_add_pages_scan))
                }
                if (uiState.settings.allowGalleryImport) {
                    OutlinedButton(
                        onClick = {
                            showAddMorePagesSheet = false
                            viewModel.beginExternalIntentFlow()
                            appendPhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("viewer_add_pages_gallery_btn")
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.viewer_add_pages_gallery))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showOverwriteOcrConfirm) {
        AlertDialog(
            onDismissRequest = { showOverwriteOcrConfirm = false },
            title = { Text(stringResource(R.string.viewer_ocr_overwrite_title)) },
            text = { Text(stringResource(R.string.viewer_ocr_overwrite_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOverwriteOcrConfirm = false
                        viewModel.runOcrOnPage(currentPageIndex)
                    }
                ) {
                    Text(stringResource(R.string.viewer_run_ocr))
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverwriteOcrConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text(stringResource(R.string.viewer_unsaved_title)) },
            text = { Text(stringResource(R.string.viewer_unsaved_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnsavedDialog = false
                        viewModel.saveAllPendingEdits { onNavigateBack() }
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showUnsavedDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    TextButton(
                        onClick = {
                            showUnsavedDialog = false
                            onNavigateBack()
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.viewer_action_discard),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        )
    }

    // S5 Export Bottom Sheet
    if (showExportSheet && details != null && !requiresLockGate) {
        ExportBottomSheet(
            suggestedFileName = uiState.suggestedExportName,
            pageCount = pages.size.coerceAtLeast(1),
            hasTable = uiState.editableTable?.isEmpty() == false,
            organizationMode = uiState.settings.organizationModeEnabled,
            isLockedDocument = details.document.isLocked,
            defaultSearchablePdf = uiState.settings.defaultSearchablePdf,
            defaultPdfQuality = uiState.settings.defaultPdfQuality,
            defaultPdfPageSizeMode = uiState.settings.defaultPdfPageSizeMode,
            isExporting = uiState.isExporting,
            exportStatus = uiState.exportSheetStatus,
            onDismiss = {
                viewModel.resetExportSheetStatus()
                showExportSheet = false
            },
            onOpenExported = { result ->
                viewModel.beginExternalIntentFlow()
                val opened = ShareIntentHelper.openExportedFile(
                    context = context,
                    uri = result.shareUri,
                    mimeType = result.mimeType
                )
                if (!opened) {
                    ShareIntentHelper.shareFileSystemChooser(
                        context = context,
                        uri = result.shareUri,
                        mimeType = result.mimeType,
                        title = result.fileName,
                        chooserTitle = context.getString(R.string.action_share)
                    )
                }
            },
            onShareExported = { result ->
                viewModel.beginExternalIntentFlow()
                ShareIntentHelper.shareFileSystemChooser(
                    context = context,
                    uri = result.shareUri,
                    mimeType = result.mimeType,
                    title = result.fileName,
                    chooserTitle = context.getString(R.string.action_share)
                )
            },
            onExport = { fileName, format, searchable, quality, range, password, pageSizeMode, allowCopy ->
                viewModel.exportDocument(fileName, format, searchable, quality, range, password, pageSizeMode, allowCopy)
            },
            onShare = { fileName, format, searchable, quality, range, preferWhatsApp, password, pageSizeMode, allowCopy ->
                viewModel.exportAndShare(fileName, format, searchable, quality, range, preferWhatsApp, password, pageSizeMode, allowCopy)
            }
        )
    }

    // Reorder Pages Sheet
    if (showReorderSheet && pages.size > 1) {
        ReorderPagesBottomSheet(
            pages = pages,
            onDismiss = { showReorderSheet = false },
            onSaveOrder = { orderedIds -> viewModel.reorderPages(orderedIds) }
        )
    }

    // Barcode results sheet
    uiState.barcodeResults?.let { barcodes ->
        BarcodeResultsBottomSheet(
            detections = barcodes,
            onDismiss = { viewModel.dismissBarcodeResults() }
        )
    }

    // Metadata Dialogs
    if (showRenameDialog && details != null) {
        RenameDocumentDialog(
            currentTitle = details.document.title,
            onDismiss = { showRenameDialog = false },
            onSave = { viewModel.renameDocument(it) }
        )
    }

    if (showTagsDialog && details != null) {
        ManageTagsDialog(
            initialTags = details.document.tagList(),
            onDismiss = { showTagsDialog = false },
            onSave = { viewModel.updateTags(it) }
        )
    }

    if (showMoveSheet && details != null) {
        MoveToFolderBottomSheet(
            folders = uiState.folders,
            currentFolderId = details.document.folderId,
            onDismiss = { showMoveSheet = false },
            onSelectFolder = { viewModel.moveDocumentToFolder(it) },
            onRequestCreateFolder = {
                showMoveSheet = false
                showCreateFolderDialog = true
            }
        )
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onCreate = { viewModel.createFolderAndMove(it) }
        )
    }

    showDeletePageConfirm?.let { pageId ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.viewer_delete_page),
            message = if (pages.size <= 1) {
                stringResource(R.string.viewer_delete_last_page_confirm)
            } else {
                stringResource(R.string.viewer_delete_page_confirm)
            },
            onDismiss = { showDeletePageConfirm = null },
            onConfirm = { viewModel.deletePage(pageId) }
        )
    }

    if (showDeleteDocConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.dialog_delete_title),
            message = stringResource(R.string.dialog_delete_message, 1),
            onDismiss = { showDeleteDocConfirm = false },
            onConfirm = { viewModel.deleteEntireDocument() }
        )
    }
}

/**
 * UX-01, NEW-06 & NEW-07: Zoomable document page container supporting 1x..4x pinch-to-zoom,
 * ContentScale.Fit-bounded panning while zoomed, and focal-point double-tap to toggle fit/2.5x
 * magnification without hijacking single-finger pager swipes when at 1x scale.
 */
@Composable
private fun ZoomablePageImage(
    model: ImageRequest,
    imageWidth: Int,
    imageHeight: Int,
    contentDescription: String,
    resetKey: Any,
    onZoomChanged: (Boolean) -> Unit
) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offset by remember(resetKey) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.02f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(resetKey, imageWidth, imageHeight) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val targetScale = 2.5f
                            val fitted = ViewerZoomMath.computeFittedImageSize(
                                containerWidth = containerSize.width.toFloat(),
                                containerHeight = containerSize.height.toFloat(),
                                imageWidth = imageWidth,
                                imageHeight = imageHeight
                            )
                            scale = targetScale
                            offset = ViewerZoomMath.computeDoubleTapOffset(
                                tapOffset = tapOffset,
                                containerWidth = containerSize.width.toFloat(),
                                containerHeight = containerSize.height.toFloat(),
                                fittedSize = fitted,
                                targetScale = targetScale
                            )
                        }
                    }
                )
            }
            .pointerInput(resetKey, imageWidth, imageHeight) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val shouldHandle = pointerCount >= 2 || scale > 1.02f
                        if (shouldHandle) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val fitted = ViewerZoomMath.computeFittedImageSize(
                                containerWidth = containerSize.width.toFloat(),
                                containerHeight = containerSize.height.toFloat(),
                                imageWidth = imageWidth,
                                imageHeight = imageHeight
                            )
                            val bounds = ViewerZoomMath.computePanBounds(
                                containerWidth = containerSize.width.toFloat(),
                                containerHeight = containerSize.height.toFloat(),
                                fittedSize = fitted,
                                scale = newScale
                            )
                            val nextOffset = if (newScale <= 1.02f) {
                                Offset.Zero
                            } else {
                                Offset(
                                    x = (offset.x + panChange.x).coerceIn(-bounds.x, bounds.x),
                                    y = (offset.y + panChange.y).coerceIn(-bounds.y, bounds.y)
                                )
                            }
                            scale = if (newScale < 1.02f) 1f else newScale
                            offset = nextOffset
                            event.changes.forEach { change ->
                                if (change.pressed) {
                                    change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(ScanKaroSpacing.sm)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )
    }
}
