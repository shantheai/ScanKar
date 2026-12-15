package com.example.ui.scan

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.scanner.CropHandle
import com.example.scanner.NormalizedQuad
import com.example.scanner.ScanPageFilter
import com.example.scanner.ScanReviewMath
import kotlin.math.hypot
import kotlin.math.roundToInt

private val ReviewToolbarSurface = Color(0xFF1B1F23)
private val ReviewCardPlaceholder = Color(0xFF252A30)

@Composable
fun ReviewPrimaryBottomBar(
    pageActionsEnabled: Boolean,
    isSaving: Boolean,
    onRetake: () -> Unit,
    onRotateLeft: () -> Unit,
    onOpenFilter: () -> Unit,
    onOpenCrop: () -> Unit,
    onConfirmSave: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ReviewToolbarSurface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        ReviewToolbarItem(
            icon = Icons.Default.CameraAlt,
            label = stringResource(R.string.review_action_retake),
            enabled = pageActionsEnabled && !isSaving,
            onClick = onRetake,
            tag = "review_retake_btn"
        )
        ReviewToolbarItem(
            icon = Icons.AutoMirrored.Filled.RotateLeft,
            label = stringResource(R.string.review_action_left),
            enabled = pageActionsEnabled && !isSaving,
            onClick = onRotateLeft,
            tag = "review_rotate_left_btn"
        )
        ReviewToolbarItem(
            icon = Icons.Default.AutoAwesome,
            label = stringResource(R.string.review_action_filter),
            enabled = pageActionsEnabled && !isSaving,
            onClick = onOpenFilter,
            tag = "review_filter_btn"
        )
        ReviewToolbarItem(
            icon = Icons.Default.Crop,
            label = stringResource(R.string.review_action_crop),
            enabled = pageActionsEnabled && !isSaving,
            onClick = onOpenCrop,
            tag = "review_crop_btn"
        )
        TealConfirmCheckButton(
            enabled = !isSaving,
            onClick = onConfirmSave,
            contentDescription = stringResource(R.string.review_save_document_cd),
            tag = "review_confirm_save_btn"
        )
    }
}

@Composable
private fun ReviewToolbarItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(62.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.34f)
            .padding(vertical = 6.dp)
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
            color = Color(0xFFD9DFE6),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TealConfirmCheckButton(
    enabled: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    tag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
        modifier = modifier
            .width(72.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
fun ReviewFilterStudioPanel(
    selectedFilter: ScanPageFilter,
    brightness: Float,
    contrast: Float,
    applyToAll: Boolean,
    showAdjustSliders: Boolean,
    thumbnails: Map<ScanPageFilter, Bitmap>,
    onSelectFilter: (ScanPageFilter) -> Unit,
    onToggleAdjustSliders: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onAdjustmentFinished: () -> Unit = {},
    onResetAdjustments: () -> Unit,
    onToggleApplyToAll: () -> Unit,
    onConfirmFilter: () -> Unit
) {
    val teal = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ReviewToolbarSurface)
            .padding(top = 10.dp, bottom = 10.dp)
    ) {
        val reducedMotion = com.example.ui.theme.ScanKaroTheme.reducedMotion
        AnimatedVisibility(
            visible = showAdjustSliders,
            enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
            exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF131619))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.review_adjust_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    TextButton(
                        onClick = onResetAdjustments,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.testTag("review_adjust_reset_btn")
                    ) {
                        Text(
                            text = stringResource(R.string.review_action_reset),
                            style = MaterialTheme.typography.labelMedium,
                            color = teal
                        )
                    }
                }

                // Brightness slider
                val brightnessSliderCd = stringResource(R.string.a11y_brightness_slider)
                val brightnessValueLabel = "${(brightness * 100f).roundToInt()}"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.review_slider_brightness),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFBDC5CE),
                        modifier = Modifier.width(74.dp)
                    )
                    Slider(
                        value = brightness,
                        onValueChange = onBrightnessChange,
                        onValueChangeFinished = onAdjustmentFinished,
                        valueRange = ScanReviewMath.MIN_BRIGHTNESS..ScanReviewMath.MAX_BRIGHTNESS,
                        colors = SliderDefaults.colors(
                            thumbColor = teal,
                            activeTrackColor = teal,
                            inactiveTrackColor = Color(0xFF343A42)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = brightnessSliderCd
                                stateDescription = brightnessValueLabel
                            }
                            .testTag("review_brightness_slider")
                    )
                    Text(
                        text = brightnessValueLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.width(34.dp)
                    )
                }

                // Contrast slider
                val contrastSliderCd = stringResource(R.string.a11y_contrast_slider)
                val contrastValueLabel = "${(contrast * 100f).roundToInt()}%"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.review_slider_contrast),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFBDC5CE),
                        modifier = Modifier.width(74.dp)
                    )
                    Slider(
                        value = contrast,
                        onValueChange = onContrastChange,
                        onValueChangeFinished = onAdjustmentFinished,
                        valueRange = ScanReviewMath.MIN_CONTRAST..ScanReviewMath.MAX_CONTRAST,
                        colors = SliderDefaults.colors(
                            thumbColor = teal,
                            activeTrackColor = teal,
                            inactiveTrackColor = Color(0xFF343A42)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = contrastSliderCd
                                stateDescription = contrastValueLabel
                            }
                            .testTag("review_contrast_slider")
                    )
                    Text(
                        text = contrastValueLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.width(34.dp)
                    )
                }
            }
        }

        // Horizontal live-thumbnail Filter strip (matches Screenshot 4)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            items(ScanPageFilter.entries, key = { it.name }) { preset ->
                val isSelected = preset == selectedFilter
                val thumb = thumbnails[preset]
                val label = stringResource(filterPresetLabelRes(preset))

                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .height(82.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ReviewCardPlaceholder)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) teal else Color(0xFF343A42),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable {
                            if (isSelected) {
                                onToggleAdjustSliders()
                            } else {
                                onSelectFilter(preset)
                            }
                        }
                        .testTag("review_filter_preset_${preset.name.lowercase()}")
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
                            contentDescription = label,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Subtle tune badge on selected preset to invite Brightness/Contrast fine-tuning
                    if (isSelected) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(teal.copy(alpha = 0.92f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = stringResource(R.string.review_adjust_title),
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }

                    // Bottom label bar (solid teal when active, translucent dark when inactive)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                if (isSelected) teal else Color.Black.copy(alpha = 0.68f)
                            )
                            .padding(horizontal = 3.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Bottom row: Apply to all pages | Tune shortcut | Teal Confirm Checkmark
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleApplyToAll)
                    .padding(horizontal = 4.dp)
                    .testTag("review_apply_all_toggle")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (applyToAll) teal else Color.Transparent)
                        .border(
                            width = 1.8.dp,
                            color = if (applyToAll) teal else Color(0xFFB5BDC4),
                            shape = CircleShape
                        )
                ) {
                    if (applyToAll) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.review_apply_all_pages),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (showAdjustSliders) teal.copy(alpha = 0.22f) else Color(0xFF282D33),
                    border = BorderStroke(
                        1.dp,
                        if (showAdjustSliders) teal else Color(0xFF394049)
                    ),
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleAdjustSliders)
                        .testTag("review_filter_adjust_toggle")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = stringResource(R.string.review_adjust_title),
                            tint = if (showAdjustSliders) teal else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                TealConfirmCheckButton(
                    enabled = true,
                    onClick = onConfirmFilter,
                    contentDescription = stringResource(R.string.action_done),
                    tag = "review_filter_confirm_btn"
                )
            }
        }
    }
}

@Composable
fun ReviewCropEditorOverlay(
    bitmap: Bitmap,
    cropQuad: NormalizedQuad,
    onCropQuadChange: (NormalizedQuad) -> Unit,
    modifier: Modifier = Modifier
) {
    val teal = MaterialTheme.colorScheme.primary
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var activeHandle by remember { mutableStateOf<CropHandle?>(null) }
    val latestQuad by rememberUpdatedState(cropQuad)
    val latestOnChange by rememberUpdatedState(onCropQuadChange)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.review_action_crop),
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        val density = androidx.compose.ui.platform.LocalDensity.current
        val hitRadiusPx = with(density) { 52.dp.toPx() }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(canvasSize, hitRadiusPx) {
                    detectDragGestures(
                        onDragStart = { start ->
                            if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectDragGestures
                            val w = canvasSize.width.toFloat()
                            val h = canvasSize.height.toFloat()
                            val q = latestQuad
                            val corners = listOf(
                                CropHandle.TOP_LEFT to Offset(q.tlX * w, q.tlY * h),
                                CropHandle.TOP_RIGHT to Offset(q.trX * w, q.trY * h),
                                CropHandle.BOTTOM_RIGHT to Offset(q.brX * w, q.brY * h),
                                CropHandle.BOTTOM_LEFT to Offset(q.blX * w, q.blY * h)
                            )
                            val nearest = corners
                                .map { (handle, pt) -> handle to hypot(start.x - pt.x, start.y - pt.y) }
                                .minByOrNull { it.second }
                            activeHandle = if (nearest != null && nearest.second <= hitRadiusPx) {
                                nearest.first
                            } else {
                                null
                            }
                        },
                        onDragEnd = { activeHandle = null },
                        onDragCancel = { activeHandle = null },
                        onDrag = { change, dragAmount ->
                            val handle = activeHandle ?: return@detectDragGestures
                            change.consume()
                            if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectDragGestures
                            val dx = dragAmount.x / canvasSize.width.toFloat()
                            val dy = dragAmount.y / canvasSize.height.toFloat()
                            latestOnChange(latestQuad.moveHandle(handle, dx, dy))
                        }
                    )
                }
        ) {
            val tl = Offset(cropQuad.tlX * size.width, cropQuad.tlY * size.height)
            val tr = Offset(cropQuad.trX * size.width, cropQuad.trY * size.height)
            val br = Offset(cropQuad.brX * size.width, cropQuad.brY * size.height)
            val bl = Offset(cropQuad.blX * size.width, cropQuad.blY * size.height)

            // Even-Odd exterior scrim dimming everything outside the perspective quadrilateral
            val scrimPath = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(0f, 0f, size.width, size.height))
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }
            drawPath(path = scrimPath, color = Color.Black.copy(alpha = 0.58f))

            // Perspective 3x3 guide grid
            val gridColor = Color.White.copy(alpha = 0.34f)
            val gridStroke = 1.dp.toPx()
            for (i in 1..2) {
                val t = i / 3f
                val topPt = Offset(tl.x + (tr.x - tl.x) * t, tl.y + (tr.y - tl.y) * t)
                val botPt = Offset(bl.x + (br.x - bl.x) * t, bl.y + (br.y - bl.y) * t)
                val leftPt = Offset(tl.x + (bl.x - tl.x) * t, tl.y + (bl.y - tl.y) * t)
                val rightPt = Offset(tr.x + (br.x - tr.x) * t, tr.y + (br.y - tr.y) * t)
                drawLine(gridColor, topPt, botPt, gridStroke)
                drawLine(gridColor, leftPt, rightPt, gridStroke)
            }

            // Quad perimeter outline
            val outlinePath = Path().apply {
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }
            drawPath(
                path = outlinePath,
                color = teal,
                style = Stroke(
                    width = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )

            // Draggable circular corner pins (enlarged highlight on active handle)
            val baseRadius = 11.dp.toPx()
            val corners = listOf(
                CropHandle.TOP_LEFT to tl,
                CropHandle.TOP_RIGHT to tr,
                CropHandle.BOTTOM_RIGHT to br,
                CropHandle.BOTTOM_LEFT to bl
            )
            corners.forEach { (handle, center) ->
                val r = if (handle == activeHandle) baseRadius * 1.28f else baseRadius
                drawCircle(color = Color.White, radius = r, center = center)
                drawCircle(color = teal, radius = r - 3.dp.toPx(), center = center)
            }
        }
    }
}

@Composable
fun ReviewCropBottomBar(
    onCancel: () -> Unit,
    onAutoDetect: () -> Unit,
    onReset: () -> Unit,
    onConfirmCrop: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ReviewToolbarSurface)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        ReviewToolbarItem(
            icon = Icons.Default.Close,
            label = stringResource(R.string.action_cancel),
            enabled = true,
            onClick = onCancel,
            tag = "review_crop_cancel_btn"
        )
        ReviewToolbarItem(
            icon = Icons.Default.AutoAwesome,
            label = stringResource(R.string.review_crop_auto_detect),
            enabled = true,
            onClick = onAutoDetect,
            tag = "review_crop_auto_detect_btn"
        )
        ReviewToolbarItem(
            icon = Icons.Default.Refresh,
            label = stringResource(R.string.review_crop_full_frame),
            enabled = true,
            onClick = onReset,
            tag = "review_crop_reset_btn"
        )
        TealConfirmCheckButton(
            enabled = true,
            onClick = onConfirmCrop,
            contentDescription = stringResource(R.string.action_done),
            tag = "review_crop_confirm_btn"
        )
    }
}

fun filterPresetLabelRes(filter: ScanPageFilter): Int = when (filter) {
    ScanPageFilter.ORIGINAL -> R.string.filter_preset_original
    ScanPageFilter.LIGHTEN -> R.string.filter_preset_lighten
    ScanPageFilter.ENHANCE -> R.string.filter_preset_enhance
    ScanPageFilter.NO_SHADOW -> R.string.filter_preset_no_shadow
    ScanPageFilter.BW -> R.string.filter_preset_bw
    ScanPageFilter.ECO -> R.string.filter_preset_eco
    ScanPageFilter.COLOR_POP -> R.string.filter_preset_color_pop
    ScanPageFilter.GRAYSCALE -> R.string.filter_preset_grayscale
}
