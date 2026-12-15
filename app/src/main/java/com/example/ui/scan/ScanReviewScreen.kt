package com.example.ui.scan

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.scanner.NormalizedQuad
import com.example.scanner.ScanFilterEngine
import com.example.scanner.ScanPageFilter
import com.example.scanner.ScanReviewMath
import kotlinx.coroutines.launch

private val ReviewBackgroundDark = Color(0xFF141618)
private val ReviewToolbarBg = Color(0xFF1B1F23)

private enum class ReviewBottomPanelMode {
    PRIMARY,
    FILTER,
    CROP
}

@Composable
fun ScanReviewScreen(
    pages: List<CapturedReviewPage>,
    initialPageIndex: Int,
    documentTitle: String,
    isSaving: Boolean,
    saveProgress: Pair<Int, Int>? = null,
    filterEngine: ScanFilterEngine,
    snackbarHostState: SnackbarHostState,
    isAppendMode: Boolean = false,
    onNavigateBackToCamera: () -> Unit,
    onAddPage: () -> Unit,
    onRetakePage: (Int) -> Unit,
    onDeletePage: (Int) -> Unit,
    onRotatePageLeft: (Int) -> Unit,
    onUpdatePageFilter: (Int, ScanPageFilter, Float, Float, Boolean) -> Unit,
    onCommitFilterAdjustments: () -> Unit = {},
    onApplyFilterToAll: (ScanPageFilter, Float, Float) -> Unit,
    onUpdatePageCrop: (Int, NormalizedQuad) -> Unit,
    onAutoDetectCrop: suspend (CapturedReviewPage) -> NormalizedQuad,
    onUpdateTitle: (String) -> Unit,
    onConfirmSave: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val safeInitial = initialPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = safeInitial,
        pageCount = { pages.size + 1 } // Final slot is the dashed "Add Page" card
    )

    var bottomMode by remember { mutableStateOf(ReviewBottomPanelMode.PRIMARY) }
    var isComparingOriginal by remember { mutableStateOf(false) }
    var applyFilterToAll by remember { mutableStateOf(false) }
    var showAdjustSliders by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var pendingDeletePageIndex by remember { mutableStateOf<Int?>(null) }
    var draftCropQuad by remember { mutableStateOf(NormalizedQuad.FULL) }

    val currentPagerIndex = pagerState.currentPage
    val isAddPageCard = currentPagerIndex >= pages.size
    val activePage = if (!isAddPageCard && currentPagerIndex in pages.indices) pages[currentPagerIndex] else null

    var lastAppliedInitialIndex by remember { mutableStateOf(safeInitial) }
    LaunchedEffect(initialPageIndex, pages.size) {
        if (pages.isNotEmpty()) {
            val maxValidSlot = pages.size
            if (pagerState.currentPage > maxValidSlot) {
                pagerState.scrollToPage(pages.lastIndex)
            } else if (initialPageIndex != lastAppliedInitialIndex && initialPageIndex in pages.indices) {
                lastAppliedInitialIndex = initialPageIndex
                pagerState.scrollToPage(initialPageIndex)
            }
        }
    }

    // Reset sub-panels cleanly when swiping between pages
    LaunchedEffect(currentPagerIndex) {
        isComparingOriginal = false
        if (isAddPageCard && bottomMode != ReviewBottomPanelMode.PRIMARY) {
            bottomMode = ReviewBottomPanelMode.PRIMARY
            showAdjustSliders = false
        }
    }

    // Gate filter thumbnail generation strictly on Filter panel being visible
    val isFilterPanelOpen = bottomMode == ReviewBottomPanelMode.FILTER
    val filterThumbnails by produceState<Map<ScanPageFilter, Bitmap>>(
        initialValue = emptyMap(),
        key1 = isFilterPanelOpen,
        key2 = activePage?.id,
        key3 = Pair(activePage?.rotationDegrees, activePage?.cropQuad)
    ) {
        val page = activePage
        value = if (isFilterPanelOpen && page != null) {
            filterEngine.renderFilterThumbnails(
                originalFile = page.originalFile,
                rotationDegrees = page.rotationDegrees,
                cropQuad = page.cropQuad,
                thumbSizePx = 180
            )
        } else {
            emptyMap()
        }
    }
    DisposableEffect(filterThumbnails) {
        val currentMap = filterThumbnails
        onDispose {
            currentMap.values.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    // Uncropped rotated bitmap specifically for interactive 4-corner perspective Crop mode
    val cropSourceBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = bottomMode == ReviewBottomPanelMode.CROP,
        key2 = activePage?.id,
        key3 = activePage?.rotationDegrees
    ) {
        val page = activePage
        value = if (bottomMode == ReviewBottomPanelMode.CROP && page != null) {
            filterEngine.renderPreviewBitmap(
                originalFile = page.originalFile,
                rotationDegrees = page.rotationDegrees,
                cropQuad = NormalizedQuad.FULL,
                filter = ScanPageFilter.ORIGINAL,
                brightness = ScanReviewMath.DEFAULT_BRIGHTNESS,
                contrast = ScanReviewMath.DEFAULT_CONTRAST,
                maxEdgePx = 1280
            )
        } else {
            null
        }
    }
    DisposableEffect(cropSourceBitmap) {
        val bmp = cropSourceBitmap
        onDispose {
            if (bmp != null && !bmp.isRecycled) bmp.recycle()
        }
    }

    BackHandler(enabled = !isSaving) {
        if (bottomMode != ReviewBottomPanelMode.PRIMARY) {
            bottomMode = ReviewBottomPanelMode.PRIMARY
            showAdjustSliders = false
        } else {
            onNavigateBackToCamera()
        }
    }

    Scaffold(
        containerColor = ReviewBackgroundDark,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ReviewBackgroundDark)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar: Back arrow + Editable Dashed-Underline Document Title
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (bottomMode != ReviewBottomPanelMode.PRIMARY) {
                                bottomMode = ReviewBottomPanelMode.PRIMARY
                                showAdjustSliders = false
                            } else {
                                onNavigateBackToCamera()
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("review_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isSaving && !isAppendMode) { showRenameDialog = true }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                            .testTag("review_title_btn")
                    ) {
                        Text(
                            text = if (isAppendMode) stringResource(R.string.scan_adding_pages_title) else documentTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!isAppendMode) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth(0.88f)
                                    .height(2.dp)
                            ) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.55f),
                                    start = Offset(0f, 0f),
                                    end = Offset(size.width, 0f),
                                    strokeWidth = 1.2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                                )
                            }
                        }
                    }
                }

                // Center Workspace: Interactive 4-Corner Perspective Crop Canvas OR Swipeable Page Pager
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    val cropBmp = cropSourceBitmap
                    if (bottomMode == ReviewBottomPanelMode.CROP && cropBmp != null && !cropBmp.isRecycled) {
                        // V7-MED-09: Wide aspect bounds so tall receipts never distort
                        val aspect = (cropBmp.width.toFloat() / cropBmp.height.toFloat()).coerceIn(0.22f, 4.0f)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp, vertical = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ReviewCropEditorOverlay(
                                bitmap = cropBmp,
                                cropQuad = draftCropQuad,
                                onCropQuadChange = { draftCropQuad = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(aspect, matchHeightConstraintsFirst = true)
                            )
                        }
                    } else {
                        HorizontalPager(
                            state = pagerState,
                            contentPadding = PaddingValues(horizontal = 36.dp),
                            pageSpacing = 16.dp,
                            userScrollEnabled = bottomMode == ReviewBottomPanelMode.PRIMARY,
                            modifier = Modifier.fillMaxSize()
                        ) { pageIdx ->
                            val page = pages.getOrNull(pageIdx)
                            if (page != null) {
                                val isCurrent = pageIdx == currentPagerIndex
                                ReviewPageCard(
                                    page = page,
                                    filterEngine = filterEngine,
                                    showOriginalCompare = isCurrent && isComparingOriginal,
                                    onToggleCompare = {
                                        if (isCurrent) isComparingOriginal = !isComparingOriginal
                                    },
                                    onDelete = { pendingDeletePageIndex = pageIdx }
                                )
                            } else {
                                AddPageDashedCard(onClick = onAddPage)
                            }
                        }
                    }
                }

                // Page Stepper Row: <  1/N  > (shows "Add Page" on trailing card)
                if (bottomMode == ReviewBottomPanelMode.PRIMARY) {
                    val stepperLabel = if (isAddPageCard) {
                        stringResource(R.string.review_add_page)
                    } else {
                        "${(currentPagerIndex + 1).coerceAtMost(pages.size)}/${pages.size}"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        val canPrev = currentPagerIndex > 0
                        val canNext = currentPagerIndex < pages.size

                        StepperCircleButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            enabled = canPrev,
                            contentDescription = stringResource(R.string.review_prev_page_cd),
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage((currentPagerIndex - 1).coerceAtLeast(0))
                                }
                            },
                            tag = "review_prev_page_btn"
                        )

                        Text(
                            text = stepperLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFFD0D6DC),
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 18.dp)
                        )

                        StepperCircleButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            enabled = canNext,
                            contentDescription = stringResource(R.string.review_next_page_cd),
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage((currentPagerIndex + 1).coerceAtMost(pages.size))
                                }
                            },
                            tag = "review_next_page_btn"
                        )
                    }
                }

                // Bottom Studio Toolbar / Filter Strip / Crop Controls
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ReviewToolbarBg)
                        .navigationBarsPadding()
                ) {
                    val reducedMotion = com.example.ui.theme.ScanKaroTheme.reducedMotion
                    AnimatedContent(
                        targetState = bottomMode,
                        transitionSpec = {
                            if (reducedMotion) {
                                androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                            } else {
                                androidx.compose.animation.fadeIn() togetherWith androidx.compose.animation.fadeOut()
                            }
                        },
                        label = "review_bottom_panel"
                    ) { panel ->
                        when (panel) {
                            ReviewBottomPanelMode.PRIMARY -> {
                                ReviewPrimaryBottomBar(
                                    pageActionsEnabled = activePage != null,
                                    isSaving = isSaving,
                                    onRetake = {
                                        if (activePage != null) onRetakePage(currentPagerIndex)
                                    },
                                    onRotateLeft = {
                                        if (activePage != null) onRotatePageLeft(currentPagerIndex)
                                    },
                                    onOpenFilter = {
                                        if (activePage != null) {
                                            bottomMode = ReviewBottomPanelMode.FILTER
                                        }
                                    },
                                    onOpenCrop = {
                                        if (activePage != null) {
                                            draftCropQuad = activePage.cropQuad
                                            bottomMode = ReviewBottomPanelMode.CROP
                                        }
                                    },
                                    onConfirmSave = onConfirmSave
                                )
                            }

                            ReviewBottomPanelMode.FILTER -> {
                                val page = activePage
                                if (page != null) {
                                    ReviewFilterStudioPanel(
                                        selectedFilter = page.filter,
                                        brightness = page.brightness,
                                        contrast = page.contrast,
                                        applyToAll = applyFilterToAll,
                                        showAdjustSliders = showAdjustSliders,
                                        thumbnails = filterThumbnails,
                                        onSelectFilter = { preset ->
                                            onUpdatePageFilter(
                                                currentPagerIndex,
                                                preset,
                                                page.brightness,
                                                page.contrast,
                                                true
                                            )
                                        },
                                        onToggleAdjustSliders = { showAdjustSliders = !showAdjustSliders },
                                        onBrightnessChange = { newB ->
                                            onUpdatePageFilter(
                                                currentPagerIndex,
                                                page.filter,
                                                newB,
                                                page.contrast,
                                                false
                                            )
                                        },
                                        onContrastChange = { newC ->
                                            onUpdatePageFilter(
                                                currentPagerIndex,
                                                page.filter,
                                                page.brightness,
                                                newC,
                                                false
                                            )
                                        },
                                        onAdjustmentFinished = onCommitFilterAdjustments,
                                        onResetAdjustments = {
                                            onUpdatePageFilter(
                                                currentPagerIndex,
                                                page.filter,
                                                ScanReviewMath.DEFAULT_BRIGHTNESS,
                                                ScanReviewMath.DEFAULT_CONTRAST,
                                                true
                                            )
                                        },
                                        onToggleApplyToAll = { applyFilterToAll = !applyFilterToAll },
                                        onConfirmFilter = {
                                            if (applyFilterToAll) {
                                                onApplyFilterToAll(page.filter, page.brightness, page.contrast)
                                            } else {
                                                onCommitFilterAdjustments()
                                            }
                                            showAdjustSliders = false
                                            bottomMode = ReviewBottomPanelMode.PRIMARY
                                        }
                                    )
                                }
                            }

                            ReviewBottomPanelMode.CROP -> {
                                ReviewCropBottomBar(
                                    onCancel = {
                                        bottomMode = ReviewBottomPanelMode.PRIMARY
                                    },
                                    onAutoDetect = {
                                        val page = activePage ?: return@ReviewCropBottomBar
                                        scope.launch {
                                            draftCropQuad = onAutoDetectCrop(page)
                                        }
                                    },
                                    onReset = {
                                        draftCropQuad = NormalizedQuad.FULL
                                    },
                                    onConfirmCrop = {
                                        if (activePage != null) {
                                            onUpdatePageCrop(currentPagerIndex, draftCropQuad)
                                        }
                                        bottomMode = ReviewBottomPanelMode.PRIMARY
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (isSaving) {
                val progressText = if (saveProgress != null) {
                    stringResource(
                        R.string.studio_saving_page_progress,
                        saveProgress.first,
                        saveProgress.second
                    )
                } else {
                    stringResource(R.string.review_saving_pages)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .semantics {
                            contentDescription = progressText
                            liveRegion = LiveRegionMode.Polite
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        if (saveProgress != null && saveProgress.second > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (saveProgress.first.toFloat() / saveProgress.second.toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .width(220.dp)
                                    .testTag("review_save_progress_bar")
                            )
                        } else {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }

    pendingDeletePageIndex?.let { idx ->
        AlertDialog(
            onDismissRequest = { pendingDeletePageIndex = null },
            title = { Text(stringResource(R.string.review_delete_page_confirm_title)) },
            text = { Text(stringResource(R.string.review_delete_page_confirm_msg, idx + 1)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeletePageIndex = null
                        onDeletePage(idx)
                    },
                    modifier = Modifier.testTag("review_delete_page_confirm_btn")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePageIndex = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showRenameDialog) {
        var titleDraft by remember(documentTitle) { mutableStateOf(documentTitle) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.review_rename_title)) },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.action_rename)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("review_rename_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateTitle(titleDraft)
                        showRenameDialog = false
                    },
                    modifier = Modifier.testTag("review_rename_confirm_btn")
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun ReviewPageCard(
    page: CapturedReviewPage,
    filterEngine: ScanFilterEngine,
    showOriginalCompare: Boolean,
    onToggleCompare: () -> Unit,
    onDelete: () -> Unit
) {
    val teal = MaterialTheme.colorScheme.primary
    // Render base preset bitmap once per geometry/preset change; apply brightness/contrast live on GPU!
    val basePreviewBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = Triple(page.id, page.rotationDegrees, page.cropQuad),
        key2 = if (showOriginalCompare) ScanPageFilter.ORIGINAL else page.filter
    ) {
        value = filterEngine.renderPreviewBitmap(
            originalFile = page.originalFile,
            rotationDegrees = page.rotationDegrees,
            cropQuad = page.cropQuad,
            filter = if (showOriginalCompare) ScanPageFilter.ORIGINAL else page.filter,
            brightness = ScanReviewMath.DEFAULT_BRIGHTNESS,
            contrast = ScanReviewMath.DEFAULT_CONTRAST,
            maxEdgePx = 1280
        )
    }
    DisposableEffect(basePreviewBitmap) {
        val bmp = basePreviewBitmap
        onDispose {
            if (bmp != null && !bmp.isRecycled) bmp.recycle()
        }
    }

    val liveAdjustmentFilter = remember(showOriginalCompare, page.brightness, page.contrast) {
        if (showOriginalCompare ||
            (page.brightness == ScanReviewMath.DEFAULT_BRIGHTNESS &&
                page.contrast == ScanReviewMath.DEFAULT_CONTRAST)
        ) {
            null
        } else {
            val matrixValues = ScanReviewMath.buildAdjustmentColorMatrixValues(
                brightness = page.brightness,
                contrast = page.contrast
            )
            ColorFilter.colorMatrix(ColorMatrix(matrixValues))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (showOriginalCompare) teal else Color(0xFF34383E).copy(alpha = 0.88f),
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onToggleCompare)
                    .testTag("review_compare_pill")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Compare,
                        contentDescription = stringResource(R.string.review_action_compare),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (showOriginalCompare) R.string.filter_preset_original
                            else R.string.review_action_compare
                        ),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF1D2024))
            ) {
                val bmp = basePreviewBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(R.string.review_page_preview_cd),
                        contentScale = ContentScale.Fit,
                        colorFilter = liveAdjustmentFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AsyncImage(
                        model = page.originalFile,
                        contentDescription = stringResource(R.string.review_page_preview_cd),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDelete)
                    .testTag("review_delete_page_btn")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD5D9DF).copy(alpha = 0.86f))
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = Color(0xFF181B1F),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddPageDashedCard(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 22.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1A1D20))
            .clickable(onClick = onClick)
            .testTag("review_add_page_card"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 1.4.dp.toPx()
            val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 12f), 0f)
            drawRect(
                color = Color.White.copy(alpha = 0.45f),
                topLeft = Offset(stroke, stroke),
                size = Size(size.width - stroke * 2, size.height - stroke * 2),
                style = Stroke(width = stroke, pathEffect = dash)
            )

            val bracketLen = 20.dp.toPx()
            val bracketStroke = 2.6.dp.toPx()
            val c = Color.White
            drawLine(c, Offset(0f, 0f), Offset(bracketLen, 0f), bracketStroke)
            drawLine(c, Offset(0f, 0f), Offset(0f, bracketLen), bracketStroke)
            drawLine(c, Offset(size.width, 0f), Offset(size.width - bracketLen, 0f), bracketStroke)
            drawLine(c, Offset(size.width, 0f), Offset(size.width, bracketLen), bracketStroke)
            drawLine(c, Offset(0f, size.height), Offset(bracketLen, size.height), bracketStroke)
            drawLine(c, Offset(0f, size.height), Offset(0f, size.height - bracketLen), bracketStroke)
            drawLine(c, Offset(size.width, size.height), Offset(size.width - bracketLen, size.height), bracketStroke)
            drawLine(c, Offset(size.width, size.height), Offset(size.width, size.height - bracketLen), bracketStroke)
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.AddAPhoto,
                contentDescription = stringResource(R.string.review_add_page),
                tint = Color(0xFF8B929A),
                modifier = Modifier.size(54.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.review_add_page),
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFF9AA2AA),
                fontWeight = FontWeight.Normal
            )
        }
    }
}

@Composable
private fun StepperCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    tag: String
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(if (enabled) Color(0xFF42474E) else Color(0xFF23272C))
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) Color.White else Color(0xFF5A6068),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
