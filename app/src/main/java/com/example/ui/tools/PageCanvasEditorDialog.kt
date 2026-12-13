package com.example.ui.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.PageEditMode
import com.example.scanner.CanvasCoordinateMath
import com.example.scanner.ImageProcessor
import com.example.scanner.NormalizedStroke
import com.example.ui.theme.ScanKaroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PageCanvasEditorDialog(
    document: DocumentWithDetails,
    mode: PageEditMode,
    onDismiss: () -> Unit,
    onSaveStrokes: (pageId: Long, strokes: List<NormalizedStroke>) -> Unit,
    onSaveMultiPageStrokes: ((Map<Long, List<NormalizedStroke>>) -> Unit)? = null,
    onSaveWatermark: (text: String, opacity: Float, angle: Float, tiled: Boolean, allPages: Boolean, pageId: Long) -> Unit,
    onSaveRestorePhoto: (pageId: Long, strength: Float) -> Unit,
    savedSignatures: List<File> = emptyList(),
    onSaveSignatureToLibrary: ((List<NormalizedStroke>) -> Unit)? = null,
    onStampSavedSignature: ((pageId: Long, signatureFile: File) -> Unit)? = null,
    onDeleteSavedSignature: ((File) -> Unit)? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val pages = remember(document) { document.orderedPages }

    LaunchedEffect(pages.isEmpty()) {
        if (pages.isEmpty()) onDismiss()
    }
    if (pages.isEmpty()) return

    var selectedPageIndex by remember(document.document.id) { mutableIntStateOf(0) }
    val safeIndex = selectedPageIndex.coerceIn(0, pages.lastIndex)
    val activePage = pages[safeIndex]
    val ext = ScanKaroTheme.extendedColors

    // Multi-page stroke map + per-page redo stack preserve edits across pages
    val strokesByPage = remember(document.document.id) {
        mutableStateMapOf<Long, List<NormalizedStroke>>()
    }
    val redoByPage = remember(document.document.id) {
        mutableStateMapOf<Long, List<NormalizedStroke>>()
    }
    val activePageStrokes = strokesByPage[activePage.id].orEmpty()
    val activePageRedo = redoByPage[activePage.id].orEmpty()
    val hasAnyPageStrokes = strokesByPage.values.any { it.isNotEmpty() }

    val activePoints = remember(activePage.id) { mutableStateListOf<Pair<Float, Float>>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var pendingStampSignature by remember { mutableStateOf<File?>(null) }

    // Pinch-to-Zoom & Pan state (Roadmap #5)
    var zoomScale by remember(activePage.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(activePage.id) { mutableStateOf(Offset.Zero) }
    var isZoomPanMode by remember(mode) { mutableStateOf(false) }

    // Resolve true EXIF-aware bitmap dimensions off the main thread (V7-HIGH-10)
    val imageDims by produceState(
        initialValue = if (activePage.imageWidth > 0 && activePage.imageHeight > 0) {
            activePage.imageWidth to activePage.imageHeight
        } else {
            1000 to 1400
        },
        key1 = activePage.id,
        key2 = activePage.imagePath,
        key3 = activePage.updatedAt
    ) {
        value = if (activePage.imageWidth > 0 && activePage.imageHeight > 0) {
            activePage.imageWidth to activePage.imageHeight
        } else {
            withContext(Dispatchers.IO) {
                ImageProcessor.readImageDimensions(File(activePage.imagePath))
            }
        }
    }

    // Mode-specific controls
    val signInkColors = remember {
        listOf(Color(0xFF111827), Color(0xFF1D4ED8), Color(0xFFDC2626))
    }
    var selectedInkIndex by remember { mutableIntStateOf(0) }
    var brushFraction by remember(mode) {
        mutableFloatStateOf(
            when (mode) {
                PageEditMode.SIGN -> 0.010f
                PageEditMode.SMART_ERASE, PageEditMode.ERASE_MARKS -> 0.036f
                else -> 0.015f
            }
        )
    }

    // Watermark controls
    val defaultWatermark = stringResource(R.string.editor_watermark_default)
    var watermarkText by remember(defaultWatermark) { mutableStateOf(defaultWatermark) }
    var watermarkOpacity by remember { mutableFloatStateOf(0.30f) }
    var watermarkAngle by remember { mutableFloatStateOf(-32f) }
    var watermarkTiled by remember { mutableStateOf(true) }
    var watermarkAllPages by remember { mutableStateOf(true) }

    // Restore photo controls
    var restoreStrength by remember { mutableFloatStateOf(0.65f) }
    var showOriginalCompare by remember { mutableStateOf(false) }

    val titleRes = when (mode) {
        PageEditMode.SIGN -> R.string.tool_sign
        PageEditMode.WATERMARK -> R.string.tool_add_watermark
        PageEditMode.SMART_ERASE -> R.string.tool_smart_erase
        PageEditMode.ERASE_MARKS -> R.string.tool_erase_marks
        PageEditMode.RESTORE_PHOTO -> R.string.tool_restore_photo
    }

    val isAdaptiveEraseMode = mode == PageEditMode.SMART_ERASE || mode == PageEditMode.ERASE_MARKS

    val activeColor = when (mode) {
        PageEditMode.SIGN -> signInkColors[selectedInkIndex]
        PageEditMode.SMART_ERASE -> Color(0xCCEEF2F6)
        PageEditMode.ERASE_MARKS -> Color(0xCCFAF5EB)
        else -> Color.Transparent
    }

    val restoreColorFilter = remember(mode, restoreStrength, showOriginalCompare) {
        if (mode == PageEditMode.RESTORE_PHOTO && !showOriginalCompare) {
            val s = restoreStrength.coerceIn(0.1f, 1.0f)
            val contrast = 1f + 0.28f * s
            val translate = (-0.5f * contrast + 0.5f) * 255f + 8f * s
            val matrix = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorFilter.colorMatrix(matrix)
        } else {
            null
        }
    }

    val pageImageRequest = remember(activePage.imagePath, activePage.updatedAt) {
        val cacheKey = "${activePage.imagePath}_${activePage.updatedAt}"
        ImageRequest.Builder(context)
            .data(File(activePage.imagePath))
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .build()
    }

    val requestClose: () -> Unit = {
        if (hasAnyPageStrokes) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = requestClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            securePolicy = if (document.document.isLocked) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit
        )
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = requestClose) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_cancel)
                        )
                    }
                    Text(
                        text = stringResource(titleRes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (mode == PageEditMode.SIGN || isAdaptiveEraseMode) {
                        IconButton(
                            onClick = { isZoomPanMode = !isZoomPanMode },
                            modifier = Modifier.testTag("page_editor_zoom_toggle_btn")
                        ) {
                            Icon(
                                imageVector = if (isZoomPanMode) Icons.Default.Draw else Icons.Default.ZoomIn,
                                contentDescription = stringResource(
                                    if (isZoomPanMode) R.string.editor_mode_draw else R.string.editor_mode_zoom
                                ),
                                tint = if (isZoomPanMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = {
                                if (activePageStrokes.isNotEmpty()) {
                                    val popped = activePageStrokes.last()
                                    strokesByPage[activePage.id] = activePageStrokes.dropLast(1)
                                    redoByPage[activePage.id] = activePageRedo + popped
                                }
                            },
                            enabled = activePageStrokes.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = stringResource(R.string.action_undo)
                            )
                        }
                        IconButton(
                            onClick = {
                                if (activePageRedo.isNotEmpty()) {
                                    val restored = activePageRedo.last()
                                    redoByPage[activePage.id] = activePageRedo.dropLast(1)
                                    strokesByPage[activePage.id] = activePageStrokes + restored
                                }
                            },
                            enabled = activePageRedo.isNotEmpty(),
                            modifier = Modifier.testTag("page_editor_redo_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = stringResource(R.string.action_redo)
                            )
                        }
                        IconButton(
                            onClick = {
                                if (activePageStrokes.isNotEmpty()) {
                                    redoByPage[activePage.id] = activePageRedo + activePageStrokes.reversed()
                                    strokesByPage[activePage.id] = emptyList()
                                }
                            },
                            enabled = activePageStrokes.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.action_clear)
                            )
                        }
                    }
                    Button(
                        onClick = {
                            when (mode) {
                                PageEditMode.SIGN, PageEditMode.SMART_ERASE, PageEditMode.ERASE_MARKS -> {
                                    val nonEmpty = strokesByPage.filterValues { it.isNotEmpty() }
                                    if (nonEmpty.isNotEmpty()) {
                                        if (onSaveMultiPageStrokes != null) {
                                            onSaveMultiPageStrokes(nonEmpty)
                                        } else {
                                            val fallbackStrokes = nonEmpty[activePage.id] ?: nonEmpty.values.first()
                                            val fallbackPageId = if (nonEmpty.containsKey(activePage.id)) activePage.id else nonEmpty.keys.first()
                                            onSaveStrokes(fallbackPageId, fallbackStrokes)
                                        }
                                    }
                                }
                                PageEditMode.WATERMARK -> {
                                    if (watermarkText.isNotBlank()) {
                                        onSaveWatermark(
                                            watermarkText.trim(),
                                            watermarkOpacity,
                                            watermarkAngle,
                                            watermarkTiled,
                                            watermarkAllPages,
                                            activePage.id
                                        )
                                    }
                                }
                                PageEditMode.RESTORE_PHOTO -> {
                                    onSaveRestorePhoto(activePage.id, restoreStrength)
                                }
                            }
                        },
                        enabled = when (mode) {
                            PageEditMode.SIGN, PageEditMode.SMART_ERASE, PageEditMode.ERASE_MARKS -> hasAnyPageStrokes
                            PageEditMode.WATERMARK -> watermarkText.isNotBlank()
                            PageEditMode.RESTORE_PHOTO -> true
                        },
                        modifier = Modifier.testTag("page_editor_save_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }

                // Multi-page selector strip with edited indicator dots
                if (pages.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(pages, key = { _, page -> page.id }) { idx, page ->
                            val hasEdits = strokesByPage[page.id].orEmpty().isNotEmpty()
                            FilterChip(
                                selected = idx == safeIndex,
                                onClick = { selectedPageIndex = idx },
                                label = {
                                    val base = stringResource(R.string.viewer_page_number_label, idx + 1)
                                    Text(if (hasEdits) "$base •" else base)
                                },
                                modifier = Modifier.testTag("page_editor_select_page_${idx + 1}")
                            )
                        }
                    }
                }

                // Interactive Page Canvas Area (exact ContentScale.Fit + Zoom/Pan coordinate mapping)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val drawingEnabled = mode == PageEditMode.SIGN || isAdaptiveEraseMode

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clipToBounds()
                            .background(Color(0xFF14181D))
                            .onSizeChanged { canvasSize = it }
                            .then(
                                if (isZoomPanMode || !drawingEnabled) {
                                    Modifier.pointerInput(activePage.id, canvasSize) {
                                        detectTransformGestures { centroid, pan, zoom, _ ->
                                            val prevScale = zoomScale
                                            val nextScale = (prevScale * zoom).coerceIn(1f, 4f)
                                            val scaleFactor = if (prevScale > 0f) nextScale / prevScale else 1f
                                            val cx = canvasSize.width / 2f
                                            val cy = canvasSize.height / 2f
                                            val maxTx = (canvasSize.width * (nextScale - 1f)) / 2f
                                            val maxTy = (canvasSize.height * (nextScale - 1f)) / 2f
                                            val newPanX = (centroid.x - cx) * (1f - scaleFactor) + panOffset.x * scaleFactor + pan.x
                                            val newPanY = (centroid.y - cy) * (1f - scaleFactor) + panOffset.y * scaleFactor + pan.y
                                            zoomScale = nextScale
                                            panOffset = if (nextScale <= 1.01f) {
                                                Offset.Zero
                                            } else {
                                                Offset(
                                                    x = newPanX.coerceIn(-maxTx, maxTx),
                                                    y = newPanY.coerceIn(-maxTy, maxTy)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Modifier.pointerInput(
                                        activePage.id,
                                        mode,
                                        selectedInkIndex,
                                        brushFraction,
                                        canvasSize,
                                        imageDims,
                                        zoomScale,
                                        panOffset
                                    ) {
                                        fun screenToUnscaledCanvas(touch: Offset): Offset {
                                            val cx = canvasSize.width / 2f
                                            val cy = canvasSize.height / 2f
                                            val x = (touch.x - panOffset.x - cx) / zoomScale + cx
                                            val y = (touch.y - panOffset.y - cy) / zoomScale + cy
                                            return Offset(x, y)
                                        }

                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val unscaled = screenToUnscaledCanvas(offset)
                                                val mapped = CanvasCoordinateMath.mapTouchToNormalizedImage(
                                                    touchX = unscaled.x,
                                                    touchY = unscaled.y,
                                                    containerWidth = canvasSize.width.toFloat(),
                                                    containerHeight = canvasSize.height.toFloat(),
                                                    imageWidth = imageDims.first,
                                                    imageHeight = imageDims.second
                                                ) ?: return@detectDragGestures
                                                activePoints.clear()
                                                activePoints.add(mapped)
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val unscaled = screenToUnscaledCanvas(change.position)
                                                val mapped = CanvasCoordinateMath.mapTouchToNormalizedImage(
                                                    touchX = unscaled.x,
                                                    touchY = unscaled.y,
                                                    containerWidth = canvasSize.width.toFloat(),
                                                    containerHeight = canvasSize.height.toFloat(),
                                                    imageWidth = imageDims.first,
                                                    imageHeight = imageDims.second
                                                ) ?: return@detectDragGestures
                                                activePoints.add(mapped)
                                            },
                                            onDragEnd = {
                                                if (activePoints.isNotEmpty()) {
                                                    val newStroke = NormalizedStroke(
                                                        points = activePoints.toList(),
                                                        colorArgb = activeColor.toArgb(),
                                                        widthFraction = brushFraction,
                                                        smartBackgroundMatch = isAdaptiveEraseMode,
                                                        isRedactionOrErase = isAdaptiveEraseMode
                                                    )
                                                    strokesByPage[activePage.id] =
                                                        strokesByPage[activePage.id].orEmpty() + newStroke
                                                    redoByPage[activePage.id] = emptyList()
                                                    activePoints.clear()
                                                }
                                            },
                                            onDragCancel = {
                                                activePoints.clear()
                                            }
                                        )
                                    }
                                }
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panOffset.x
                                    translationY = panOffset.y
                                }
                        ) {
                            AsyncImage(
                                model = pageImageRequest,
                                contentDescription = document.document.title,
                                contentScale = ContentScale.Fit,
                                colorFilter = restoreColorFilter,
                                modifier = Modifier.fillMaxSize()
                            )

                            if (drawingEnabled) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val fittedRect = CanvasCoordinateMath.computeFittedRect(
                                        containerWidth = size.width,
                                        containerHeight = size.height,
                                        imageWidth = imageDims.first,
                                        imageHeight = imageDims.second
                                    )
                                    if (!fittedRect.isValid) return@Canvas
                                    val minDim = minOf(fittedRect.width, fittedRect.height)
                                    val allStrokes = activePageStrokes + if (activePoints.isNotEmpty()) {
                                        listOf(
                                            NormalizedStroke(
                                                points = activePoints.toList(),
                                                colorArgb = activeColor.toArgb(),
                                                widthFraction = brushFraction,
                                                smartBackgroundMatch = isAdaptiveEraseMode,
                                                isRedactionOrErase = isAdaptiveEraseMode
                                            )
                                        )
                                    } else {
                                        emptyList()
                                    }
                                    allStrokes.forEach { stroke ->
                                        val strokePx = (stroke.widthFraction * minDim).coerceIn(3f, 80f)
                                        val drawColor = Color(stroke.colorArgb)
                                        if (stroke.points.size == 1) {
                                            val (nx, ny) = stroke.points.first()
                                            val (cx, cy) = CanvasCoordinateMath.mapNormalizedToCanvas(
                                                nx, ny, size.width, size.height, imageDims.first, imageDims.second
                                            )
                                            drawCircle(
                                                color = drawColor,
                                                radius = strokePx / 2f,
                                                center = Offset(cx, cy)
                                            )
                                        } else if (stroke.points.size > 1) {
                                            val path = Path()
                                            stroke.points.forEachIndexed { idx, (nx, ny) ->
                                                val (x, y) = CanvasCoordinateMath.mapNormalizedToCanvas(
                                                    nx, ny, size.width, size.height, imageDims.first, imageDims.second
                                                )
                                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                            }
                                            drawPath(
                                                path = path,
                                                color = drawColor,
                                                style = Stroke(
                                                    width = strokePx,
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            // Watermark preview strictly clipped to the actual fitted page rect (BUG-07 fix)
                            if (mode == PageEditMode.WATERMARK && watermarkText.isNotBlank() && canvasSize.width > 0 && canvasSize.height > 0) {
                                val fittedRect = remember(canvasSize, imageDims) {
                                    CanvasCoordinateMath.computeFittedRect(
                                        containerWidth = canvasSize.width.toFloat(),
                                        containerHeight = canvasSize.height.toFloat(),
                                        imageWidth = imageDims.first,
                                        imageHeight = imageDims.second
                                    )
                                }
                                if (fittedRect.isValid) {
                                    val fittedW = with(density) { fittedRect.width.toDp() }
                                    val fittedH = with(density) { fittedRect.height.toDp() }
                                    Box(
                                        modifier = Modifier
                                            .offset {
                                                IntOffset(
                                                    fittedRect.left.roundToInt(),
                                                    fittedRect.top.roundToInt()
                                                )
                                            }
                                            .size(width = fittedW, height = fittedH)
                                            .clipToBounds(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (watermarkTiled) {
                                            Column(
                                                modifier = Modifier.fillMaxSize(),
                                                verticalArrangement = Arrangement.SpaceEvenly,
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                repeat(3) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceEvenly
                                                    ) {
                                                        repeat(2) {
                                                            Text(
                                                                text = watermarkText,
                                                                fontSize = 16.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFF3C4858).copy(alpha = watermarkOpacity),
                                                                modifier = Modifier.graphicsLayer { rotationZ = watermarkAngle }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            Text(
                                                text = watermarkText,
                                                fontSize = 24.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF3C4858).copy(alpha = watermarkOpacity),
                                                modifier = Modifier.graphicsLayer { rotationZ = watermarkAngle }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Zoom indicator / reset pill
                        if (zoomScale > 1.05f || isZoomPanMode) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.Black.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ZoomOutMap,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (zoomScale > 1.05f) {
                                            "${String.format(Locale.US, "%.1f", zoomScale)}x • ${stringResource(R.string.editor_reset_zoom)}"
                                        } else {
                                            stringResource(R.string.editor_zoom_pan_hint)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom Tool Controls Panel
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (mode) {
                            PageEditMode.SIGN -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.editor_sign_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ext.textMuted,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (onSaveSignatureToLibrary != null && activePageStrokes.isNotEmpty()) {
                                            TextButton(
                                                onClick = { onSaveSignatureToLibrary(activePageStrokes) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.testTag("save_signature_library_btn")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.BookmarkAdd,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = stringResource(R.string.editor_save_signature_cta),
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            }
                                        }
                                        signInkColors.forEachIndexed { idx, color ->
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(color)
                                                    .border(
                                                        width = if (selectedInkIndex == idx) 2.5.dp else 1.dp,
                                                        color = if (selectedInkIndex == idx) MaterialTheme.colorScheme.primary else ext.border,
                                                        shape = CircleShape
                                                    )
                                                    .clickable { selectedInkIndex = idx }
                                            )
                                        }
                                    }
                                }

                                // Saved Transparent Signatures tray
                                if (savedSignatures.isNotEmpty() && onStampSavedSignature != null) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = stringResource(R.string.editor_saved_signatures_title),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.textMuted
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            items(savedSignatures, key = { it.absolutePath }) { sigFile ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .height(48.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(Color.White)
                                                        .border(1.dp, ext.border, RoundedCornerShape(10.dp))
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .height(48.dp)
                                                            .width(96.dp)
                                                            .clickable {
                                                                if (hasAnyPageStrokes) {
                                                                    pendingStampSignature = sigFile
                                                                } else {
                                                                    onStampSavedSignature(activePage.id, sigFile)
                                                                }
                                                            }
                                                            .testTag("saved_sig_item_${sigFile.name}")
                                                    ) {
                                                        AsyncImage(
                                                            model = sigFile,
                                                            contentDescription = stringResource(R.string.editor_saved_signatures_title),
                                                            contentScale = ContentScale.Fit,
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .padding(4.dp)
                                                        )
                                                    }
                                                    if (onDeleteSavedSignature != null) {
                                                        IconButton(
                                                            onClick = { onDeleteSavedSignature(sigFile) },
                                                            modifier = Modifier
                                                                .size(48.dp)
                                                                .testTag("delete_saved_sig_${sigFile.name}")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.DeleteOutline,
                                                                contentDescription = stringResource(R.string.action_delete),
                                                                tint = MaterialTheme.colorScheme.error,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Slider(
                                    value = brushFraction,
                                    onValueChange = { brushFraction = it },
                                    valueRange = 0.005f..0.025f
                                )
                            }

                            PageEditMode.SMART_ERASE, PageEditMode.ERASE_MARKS -> {
                                Text(
                                    text = stringResource(
                                        if (mode == PageEditMode.SMART_ERASE) R.string.editor_smart_erase_hint
                                        else R.string.editor_erase_marks_hint
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.textMuted
                                )
                                Slider(
                                    value = brushFraction,
                                    onValueChange = { brushFraction = it },
                                    valueRange = 0.015f..0.075f
                                )
                            }

                            PageEditMode.WATERMARK -> {
                                OutlinedTextField(
                                    value = watermarkText,
                                    onValueChange = { watermarkText = it },
                                    singleLine = true,
                                    label = { Text(stringResource(R.string.editor_watermark_text_hint)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                val opacityCd = stringResource(R.string.editor_opacity_label)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = opacityCd,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.textMuted,
                                        modifier = Modifier.width(72.dp)
                                    )
                                    Slider(
                                        value = watermarkOpacity,
                                        onValueChange = { watermarkOpacity = it },
                                        valueRange = 0.12f..0.70f,
                                        modifier = Modifier
                                            .weight(1f)
                                            .semantics { contentDescription = opacityCd }
                                    )
                                }
                                val angleCd = stringResource(R.string.watermark_angle_label)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "$angleCd (${watermarkAngle.roundToInt()}°)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.textMuted,
                                        modifier = Modifier.width(96.dp)
                                    )
                                    Slider(
                                        value = watermarkAngle,
                                        onValueChange = { watermarkAngle = it },
                                        valueRange = -90f..90f,
                                        modifier = Modifier
                                            .weight(1f)
                                            .semantics { contentDescription = angleCd }
                                            .testTag("watermark_angle_slider")
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = watermarkTiled, onCheckedChange = { watermarkTiled = it })
                                        Text(stringResource(R.string.editor_watermark_tiled))
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = watermarkAllPages, onCheckedChange = { watermarkAllPages = it })
                                        Text(stringResource(R.string.editor_watermark_all_pages))
                                    }
                                }
                            }

                            PageEditMode.RESTORE_PHOTO -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.editor_restore_strength),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = stringResource(R.string.editor_compare_original),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ext.textMuted
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Switch(
                                            checked = showOriginalCompare,
                                            onCheckedChange = { showOriginalCompare = it }
                                        )
                                    }
                                }
                                Slider(
                                    value = restoreStrength,
                                    onValueChange = { restoreStrength = it },
                                    valueRange = 0.2f..1.0f
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        onDismiss()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.editor_discard_confirm),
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

    pendingStampSignature?.let { sigFile ->
        AlertDialog(
            onDismissRequest = { pendingStampSignature = null },
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_stamp_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingStampSignature = null
                        onStampSavedSignature?.invoke(activePage.id, sigFile)
                    }
                ) {
                    Text(stringResource(R.string.editor_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingStampSignature = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
