package com.example.ui.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.PageEditMode
import com.example.scanner.CanvasCoordinateMath
import com.example.scanner.ImageProcessor
import com.example.scanner.NormalizedStroke
import com.example.ui.theme.ScanKaroTheme
import java.io.File

@Composable
fun PageCanvasEditorDialog(
    document: DocumentWithDetails,
    mode: PageEditMode,
    onDismiss: () -> Unit,
    onSaveStrokes: (pageId: Long, strokes: List<NormalizedStroke>) -> Unit,
    onSaveWatermark: (text: String, opacity: Float, angle: Float, tiled: Boolean, allPages: Boolean, pageId: Long) -> Unit,
    onSaveRestorePhoto: (pageId: Long, strength: Float) -> Unit
) {
    val context = LocalContext.current
    val pages = remember(document) { document.orderedPages }

    LaunchedEffect(pages.isEmpty()) {
        if (pages.isEmpty()) onDismiss()
    }
    if (pages.isEmpty()) return

    var selectedPageIndex by remember(document.document.id) { mutableIntStateOf(0) }
    val safeIndex = selectedPageIndex.coerceIn(0, pages.lastIndex)
    val activePage = pages[safeIndex]
    val ext = ScanKaroTheme.extendedColors

    val completedStrokes = remember(activePage.id) { mutableStateListOf<NormalizedStroke>() }
    var activePoints by remember(activePage.id) { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Resolve true EXIF-aware bitmap dimensions so strokes map 1:1 with ContentScale.Fit pixels
    val imageDims = remember(activePage.id, activePage.imagePath, activePage.updatedAt, activePage.imageWidth, activePage.imageHeight) {
        if (activePage.imageWidth > 0 && activePage.imageHeight > 0) {
            activePage.imageWidth to activePage.imageHeight
        } else {
            ImageProcessor.readImageDimensions(File(activePage.imagePath))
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

    val activeColor = when (mode) {
        PageEditMode.SIGN -> signInkColors[selectedInkIndex]
        PageEditMode.SMART_ERASE -> Color(0xFFF3F4F6)
        PageEditMode.ERASE_MARKS -> Color.White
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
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
                    IconButton(onClick = onDismiss) {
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
                    if (mode == PageEditMode.SIGN || mode == PageEditMode.SMART_ERASE || mode == PageEditMode.ERASE_MARKS) {
                        IconButton(
                            onClick = {
                                if (completedStrokes.isNotEmpty()) {
                                    completedStrokes.removeAt(completedStrokes.lastIndex)
                                }
                            },
                            enabled = completedStrokes.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = stringResource(R.string.action_undo)
                            )
                        }
                        IconButton(
                            onClick = { completedStrokes.clear() },
                            enabled = completedStrokes.isNotEmpty()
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
                                    if (completedStrokes.isNotEmpty()) {
                                        onSaveStrokes(activePage.id, completedStrokes.toList())
                                    }
                                }
                                PageEditMode.WATERMARK -> {
                                    if (watermarkText.isNotBlank()) {
                                        onSaveWatermark(
                                            watermarkText.trim(),
                                            watermarkOpacity,
                                            -32f,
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
                            PageEditMode.SIGN, PageEditMode.SMART_ERASE, PageEditMode.ERASE_MARKS -> completedStrokes.isNotEmpty()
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

                // Multi-page selector strip when document has more than 1 page
                if (pages.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(pages, key = { _, page -> page.id }) { idx, _ ->
                            FilterChip(
                                selected = idx == safeIndex,
                                onClick = { selectedPageIndex = idx },
                                label = { Text(stringResource(R.string.viewer_page_number_label, idx + 1)) },
                                modifier = Modifier.testTag("page_editor_select_page_${idx + 1}")
                            )
                        }
                    }
                }

                // Interactive Page Canvas Area (exact ContentScale.Fit coordinate mapping)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val drawingEnabled = mode == PageEditMode.SIGN ||
                        mode == PageEditMode.SMART_ERASE ||
                        mode == PageEditMode.ERASE_MARKS

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF14181D))
                            .onSizeChanged { canvasSize = it }
                            .then(
                                if (drawingEnabled) {
                                    Modifier.pointerInput(
                                        activePage.id,
                                        mode,
                                        selectedInkIndex,
                                        brushFraction,
                                        canvasSize,
                                        imageDims
                                    ) {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val mapped = CanvasCoordinateMath.mapTouchToNormalizedImage(
                                                    touchX = offset.x,
                                                    touchY = offset.y,
                                                    containerWidth = canvasSize.width.toFloat(),
                                                    containerHeight = canvasSize.height.toFloat(),
                                                    imageWidth = imageDims.first,
                                                    imageHeight = imageDims.second
                                                ) ?: return@detectDragGestures
                                                activePoints = listOf(mapped)
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val mapped = CanvasCoordinateMath.mapTouchToNormalizedImage(
                                                    touchX = change.position.x,
                                                    touchY = change.position.y,
                                                    containerWidth = canvasSize.width.toFloat(),
                                                    containerHeight = canvasSize.height.toFloat(),
                                                    imageWidth = imageDims.first,
                                                    imageHeight = imageDims.second
                                                ) ?: return@detectDragGestures
                                                activePoints = activePoints + mapped
                                            },
                                            onDragEnd = {
                                                if (activePoints.isNotEmpty()) {
                                                    completedStrokes.add(
                                                        NormalizedStroke(
                                                            points = activePoints,
                                                            colorArgb = activeColor.toArgb(),
                                                            widthFraction = brushFraction,
                                                            smartBackgroundMatch = mode == PageEditMode.SMART_ERASE
                                                        )
                                                    )
                                                    activePoints = emptyList()
                                                }
                                            },
                                            onDragCancel = {
                                                activePoints = emptyList()
                                            }
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )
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
                                val allStrokes = completedStrokes.toList() + if (activePoints.isNotEmpty()) {
                                    listOf(
                                        NormalizedStroke(
                                            points = activePoints,
                                            colorArgb = activeColor.toArgb(),
                                            widthFraction = brushFraction,
                                            smartBackgroundMatch = mode == PageEditMode.SMART_ERASE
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

                        if (mode == PageEditMode.WATERMARK && watermarkText.isNotBlank()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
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
                                                        fontSize = 18.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFF3C4858).copy(alpha = watermarkOpacity),
                                                        modifier = Modifier.graphicsLayer { rotationZ = -32f }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Text(
                                        text = watermarkText,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF3C4858).copy(alpha = watermarkOpacity),
                                        modifier = Modifier.graphicsLayer { rotationZ = -32f }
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
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                        color = ext.textMuted
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        signInkColors.forEachIndexed { idx, color ->
                                            Box(
                                                modifier = Modifier
                                                    .size(30.dp)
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.editor_opacity_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.textMuted,
                                        modifier = Modifier.width(72.dp)
                                    )
                                    Slider(
                                        value = watermarkOpacity,
                                        onValueChange = { watermarkOpacity = it },
                                        valueRange = 0.12f..0.70f,
                                        modifier = Modifier.weight(1f)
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
}
