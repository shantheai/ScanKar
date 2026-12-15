package com.example.ui.scan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FilterFrames
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.PresentToAll
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.IdCardSubType
import com.example.data.model.ScanStudioMode
import com.example.scanner.NormalizedQuad

private data class FeatureGridEntry(
    val mode: ScanStudioMode,
    val labelRes: Int,
    val icon: ImageVector
)

private data class FeatureGroupSpec(
    val titleRes: Int,
    val entries: List<FeatureGridEntry>
)

@Composable
fun ModeGuidanceOverlay(
    mode: ScanStudioMode,
    showGrid: Boolean,
    idCardSubType: IdCardSubType,
    capturedIdSideCount: Int,
    onSelectIdCardSubType: (IdCardSubType) -> Unit,
    liveFeedbackText: String? = null,
    liveDetectedQuad: NormalizedQuad? = null,
    liveStabilityProgress: Float = 0f,
    autoCaptureEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val teal = MaterialTheme.colorScheme.primary
    val showLiveQuad = liveDetectedQuad != null &&
        mode != ScanStudioMode.SCAN_CODE &&
        mode != ScanStudioMode.ID_CARDS &&
        mode != ScanStudioMode.BOOK &&
        mode != ScanStudioMode.RESTORE_PHOTO

    Box(modifier = modifier.fillMaxSize()) {
        // Optional 3x3 framing grid
        if (showGrid) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeColor = Color.White.copy(alpha = 0.28f)
                val sw = 1.dp.toPx()
                for (i in 1..2) {
                    val x = size.width * (i / 3f)
                    val y = size.height * (i / 3f)
                    drawLine(strokeColor, Offset(x, 0f), Offset(x, size.height), sw)
                    drawLine(strokeColor, Offset(0f, y), Offset(size.width, y), sw)
                }
            }
        }

        if (showLiveQuad && liveDetectedQuad != null) {
            LiveDocumentQuadOverlay(
                quad = liveDetectedQuad,
                stabilityProgress = if (autoCaptureEnabled) liveStabilityProgress else 0f,
                accentColor = teal
            )
        }

        when (mode) {
            ScanStudioMode.BOOK -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val centerX = size.width / 2f
                    val dash = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                    drawLine(
                        color = teal,
                        start = Offset(centerX, size.height * 0.12f),
                        end = Offset(centerX, size.height * 0.88f),
                        strokeWidth = 3.dp.toPx(),
                        pathEffect = dash
                    )
                }
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_book),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.ID_CARDS -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    GuidanceHintPill(
                        text = if (capturedIdSideCount == 0) {
                            stringResource(R.string.scan_hint_id_front)
                        } else {
                            stringResource(R.string.scan_hint_id_back)
                        }
                    )

                    // Crisp ID card framing box sized to selected sub-type (ID-1 1.586 vs Passport 1.42)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(idCardSubType.aspectRatio)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawRoundRect(
                                color = teal,
                                topLeft = Offset.Zero,
                                size = Size(size.width, size.height),
                                cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                                style = Stroke(width = 2.5.dp.toPx())
                            )
                        }
                    }

                    // Selectable ID type chips: General | Driver License | Passport
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IdTypeChip(
                            label = stringResource(R.string.id_type_general),
                            selected = idCardSubType == IdCardSubType.GENERAL,
                            onClick = { onSelectIdCardSubType(IdCardSubType.GENERAL) }
                        )
                        IdTypeChip(
                            label = stringResource(R.string.id_type_driver_license),
                            selected = idCardSubType == IdCardSubType.DRIVER_LICENSE,
                            onClick = { onSelectIdCardSubType(IdCardSubType.DRIVER_LICENSE) }
                        )
                        IdTypeChip(
                            label = stringResource(R.string.id_type_passport),
                            selected = idCardSubType == IdCardSubType.PASSPORT,
                            onClick = { onSelectIdCardSubType(IdCardSubType.PASSPORT) }
                        )
                    }
                }
            }

            ScanStudioMode.WHITEBOARD -> {
                CornerFrameCanvas(color = teal)
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_whiteboard),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.SLIDES -> {
                CornerFrameCanvas(color = teal)
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_slides),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.QUESTION_SET -> {
                CornerFrameCanvas(color = teal)
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_question_set),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.EXTRACT_TEXT -> {
                CornerFrameCanvas(color = teal)
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_extract_text),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.SCAN_CODE -> {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(230.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRoundRect(
                            color = teal,
                            topLeft = Offset.Zero,
                            size = Size(size.width, size.height),
                            cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                            style = Stroke(width = 3.dp.toPx())
                        )
                    }
                }
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_code),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.TO_WORD -> {
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_to_word),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.TO_EXCEL -> {
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_to_excel),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.RESTORE_PHOTO -> {
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_restore),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.TIMESTAMP -> {
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_timestamp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.MEGA_SCAN -> {
                if (!showLiveQuad) {
                    CornerFrameCanvas(color = teal.copy(alpha = 0.85f))
                }
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_mega_scan),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.BATCH -> {
                if (!showLiveQuad) {
                    CornerFrameCanvas(color = teal.copy(alpha = 0.72f))
                }
                GuidanceHintPill(
                    text = stringResource(R.string.scan_hint_batch),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                )
            }

            ScanStudioMode.SINGLE -> {
                if (!showLiveQuad) {
                    CornerFrameCanvas(color = teal.copy(alpha = 0.72f))
                }
            }
        }

        if (!liveFeedbackText.isNullOrBlank()) {
            GuidanceHintPill(
                text = liveFeedbackText,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
            )
        }
    }
}

@Composable
private fun LiveDocumentQuadOverlay(
    quad: NormalizedQuad,
    stabilityProgress: Float,
    accentColor: Color
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val tl = Offset(quad.tlX * w, quad.tlY * h)
        val tr = Offset(quad.trX * w, quad.trY * h)
        val br = Offset(quad.brX * w, quad.brY * h)
        val bl = Offset(quad.blX * w, quad.blY * h)

        val quadPath = Path().apply {
            moveTo(tl.x, tl.y)
            lineTo(tr.x, tr.y)
            lineTo(br.x, br.y)
            lineTo(bl.x, bl.y)
            close()
        }

        val fillAlpha = 0.14f + (stabilityProgress.coerceIn(0f, 1f) * 0.14f)
        drawPath(path = quadPath, color = accentColor.copy(alpha = fillAlpha))
        drawPath(
            path = quadPath,
            color = accentColor,
            style = Stroke(
                width = 2.8.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        val pinOuter = 6.dp.toPx()
        val pinInner = 3.5.dp.toPx()
        listOf(tl, tr, br, bl).forEach { corner ->
            drawCircle(color = Color.White, radius = pinOuter, center = corner)
            drawCircle(color = accentColor, radius = pinInner, center = corner)
        }

        if (stabilityProgress > 0.05f) {
            val cx = (tl.x + tr.x + br.x + bl.x) * 0.25f
            val cy = (tl.y + tr.y + br.y + bl.y) * 0.25f
            val ringRadius = 22.dp.toPx()
            drawCircle(
                color = Color.Black.copy(alpha = 0.45f),
                radius = ringRadius + 4.dp.toPx(),
                center = Offset(cx, cy)
            )
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = 360f * stabilityProgress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(cx - ringRadius, cy - ringRadius),
                size = Size(ringRadius * 2f, ringRadius * 2f),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun CornerFrameCanvas(color: Color) {
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 68.dp)
    ) {
        val len = 28.dp.toPx()
        val sw = 3.dp.toPx()
        // Top-left
        drawLine(color, Offset(0f, 0f), Offset(len, 0f), sw)
        drawLine(color, Offset(0f, 0f), Offset(0f, len), sw)
        // Top-right
        drawLine(color, Offset(size.width, 0f), Offset(size.width - len, 0f), sw)
        drawLine(color, Offset(size.width, 0f), Offset(size.width, len), sw)
        // Bottom-left
        drawLine(color, Offset(0f, size.height), Offset(len, size.height), sw)
        drawLine(color, Offset(0f, size.height), Offset(0f, size.height - len), sw)
        // Bottom-right
        drawLine(color, Offset(size.width, size.height), Offset(size.width - len, size.height), sw)
        drawLine(color, Offset(size.width, size.height), Offset(size.width, size.height - len), sw)
    }
}

@Composable
private fun GuidanceHintPill(text: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.Black.copy(alpha = 0.62f),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun IdTypeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.58f),
        border = if (!selected) BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)) else null,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
fun AllFeaturesOverlay(
    activeMode: ScanStudioMode,
    onSelectMode: (ScanStudioMode) -> Unit,
    onDismiss: () -> Unit
) {
    val groups = listOf(
        FeatureGroupSpec(
            titleRes = R.string.scan_all_cat_documents,
            entries = listOf(
                FeatureGridEntry(ScanStudioMode.SINGLE, R.string.scan_mode_single, Icons.Default.Description),
                FeatureGridEntry(ScanStudioMode.BATCH, R.string.scan_mode_batch, Icons.Default.FilterNone),
                FeatureGridEntry(ScanStudioMode.MEGA_SCAN, R.string.tool_mega_scan, Icons.Default.BurstMode),
                FeatureGridEntry(ScanStudioMode.ID_CARDS, R.string.tool_id_cards, Icons.Default.Badge),
                FeatureGridEntry(ScanStudioMode.BOOK, R.string.tool_book, Icons.AutoMirrored.Filled.MenuBook),
                FeatureGridEntry(ScanStudioMode.TIMESTAMP, R.string.tool_timestamp, Icons.Default.AccessTime)
            )
        ),
        FeatureGroupSpec(
            titleRes = R.string.scan_all_cat_convert,
            entries = listOf(
                FeatureGridEntry(ScanStudioMode.TO_WORD, R.string.tool_to_word, Icons.Default.Description),
                FeatureGridEntry(ScanStudioMode.TO_EXCEL, R.string.tool_to_excel, Icons.Default.TableChart)
            )
        ),
        FeatureGroupSpec(
            titleRes = R.string.scan_all_cat_doc_tools,
            entries = listOf(
                FeatureGridEntry(ScanStudioMode.QUESTION_SET, R.string.tool_question_set, Icons.Default.Quiz),
                FeatureGridEntry(ScanStudioMode.EXTRACT_TEXT, R.string.tool_extract_text, Icons.Default.TextFields)
            )
        ),
        FeatureGroupSpec(
            titleRes = R.string.scan_all_cat_enhance,
            entries = listOf(
                FeatureGridEntry(ScanStudioMode.RESTORE_PHOTO, R.string.tool_restore_photo, Icons.Default.Restore),
                FeatureGridEntry(ScanStudioMode.SCAN_CODE, R.string.tool_scan_code, Icons.Default.QrCodeScanner)
            )
        ),
        FeatureGroupSpec(
            titleRes = R.string.scan_all_cat_screens,
            entries = listOf(
                FeatureGridEntry(ScanStudioMode.SLIDES, R.string.tool_slides, Icons.Default.FilterFrames),
                FeatureGridEntry(ScanStudioMode.WHITEBOARD, R.string.tool_whiteboard, Icons.Default.PresentToAll)
            )
        )
    )

    Surface(
        color = Color(0xFF0A0C0E),
        modifier = Modifier
            .fillMaxSize()
            .testTag("scan_all_features_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.scan_all_features_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1F2327))
                        .testTag("scan_all_features_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Color.White
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                groups.forEachIndexed { idx, group ->
                    item(key = "feat_group_$idx") {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = stringResource(group.titleRes),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            val rows = group.entries.chunked(4)
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                rows.forEach { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        row.forEach { entry ->
                                            val isSelected = entry.mode == activeMode
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable {
                                                        onSelectMode(entry.mode)
                                                        onDismiss()
                                                    }
                                                    .padding(vertical = 4.dp)
                                                    .testTag("all_feat_${entry.mode.name.lowercase()}")
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(58.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(
                                                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                                            else Color(0xFF1E2226)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = entry.icon,
                                                        contentDescription = stringResource(entry.labelRes),
                                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                                                        modifier = Modifier.size(28.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(
                                                    text = stringResource(entry.labelRes),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFFD0D5DD),
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        repeat(4 - row.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            if (idx < groups.lastIndex) {
                                HorizontalDivider(
                                    color = Color(0xFF23282D),
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
