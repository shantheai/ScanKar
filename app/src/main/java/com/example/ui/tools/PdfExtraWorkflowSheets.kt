package com.example.ui.tools

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.PageNumberPosition
import com.example.data.model.PageNumberStyle
import com.example.scanner.PdfInfoSummary
import com.example.scanner.PdfToolsEngine
import com.example.ui.settings.formatReadableBytes
import com.example.ui.theme.ScanKaroTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitPdfSheet(
    document: DocumentWithDetails,
    onDismiss: () -> Unit,
    onConfirmSplit: (groupsOneBased: List<List<Int>>, baseTitle: String) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val docId = document.document.id
    val totalPages = document.orderedPages.size.coerceAtLeast(1)
    var splitByChunk by remember(docId) { mutableStateOf(true) }
    var chunkSize by remember(docId) { mutableIntStateOf(if (totalPages > 2) 2 else 1) }
    var rangeSpec by remember(docId, totalPages) {
        mutableStateOf(
            if (totalPages >= 2) "1-${totalPages / 2}, ${totalPages / 2 + 1}-$totalPages" else "1"
        )
    }

    val computedGroups = remember(splitByChunk, chunkSize, rangeSpec, totalPages) {
        if (splitByChunk) {
            PdfToolsEngine.splitEveryNPages(totalPages, chunkSize)
        } else {
            PdfToolsEngine.parseSplitRanges(rangeSpec, totalPages)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_split_pdf),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.pdf_split_subtitle, document.document.title, totalPages),
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = splitByChunk,
                    onClick = { splitByChunk = true },
                    label = { Text(stringResource(R.string.pdf_split_mode_fixed)) },
                    modifier = Modifier.testTag("split_mode_fixed")
                )
                FilterChip(
                    selected = !splitByChunk,
                    onClick = { splitByChunk = false },
                    label = { Text(stringResource(R.string.pdf_split_mode_range)) },
                    modifier = Modifier.testTag("split_mode_range")
                )
            }

            if (splitByChunk) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ext.surfaceAlt,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.pdf_split_pages_per_part),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (chunkSize > 1) chunkSize-- },
                                enabled = chunkSize > 1
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = null)
                            }
                            Text(
                                text = chunkSize.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = { if (chunkSize < totalPages) chunkSize++ },
                                enabled = chunkSize < totalPages
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                            }
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = rangeSpec,
                    onValueChange = { rangeSpec = it },
                    label = { Text(stringResource(R.string.pdf_split_range_label)) },
                    supportingText = { Text(stringResource(R.string.pdf_split_range_hint, totalPages)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("split_range_input")
                )
            }

            Text(
                text = if (computedGroups.isNotEmpty()) {
                    stringResource(R.string.pdf_split_preview_count, computedGroups.size)
                } else {
                    stringResource(R.string.pdf_split_invalid_range)
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (computedGroups.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )

            Button(
                onClick = { onConfirmSplit(computedGroups, document.document.title) },
                enabled = computedGroups.isNotEmpty() && totalPages >= 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("split_confirm_btn")
            ) {
                Text(stringResource(R.string.pdf_split_confirm_cta))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemovePagesSheet(
    document: DocumentWithDetails,
    onDismiss: () -> Unit,
    onConfirmRemove: (Set<Long>) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val docId = document.document.id
    val pages = remember(docId, document.pages) { document.orderedPages }
    var selectedToRemove by remember(docId) { mutableStateOf<Set<Long>>(emptySet()) }
    val canConfirm = selectedToRemove.isNotEmpty() && selectedToRemove.size < pages.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_remove_pages),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.pdf_remove_pages_hint),
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(pages, key = { _, p -> p.id }) { index, page ->
                    val marked = page.id in selectedToRemove
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.surfaceAlt,
                        border = if (marked) BorderStroke(1.5.dp, MaterialTheme.colorScheme.error) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                selectedToRemove = if (marked) {
                                    selectedToRemove - page.id
                                } else {
                                    selectedToRemove + page.id
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = File(page.imagePath),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 44.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.page_number_label, index + 1),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (marked) Icons.Default.DeleteOutline else Icons.Outlined.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (marked) MaterialTheme.colorScheme.error else ext.textMuted
                            )
                        }
                    }
                }
            }

            Button(
                onClick = { onConfirmRemove(selectedToRemove) },
                enabled = canConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("remove_pages_confirm_btn")
            ) {
                Text(stringResource(R.string.pdf_remove_pages_cta, selectedToRemove.size))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RotatePdfSheet(
    document: DocumentWithDetails,
    onDismiss: () -> Unit,
    onConfirmRotate: (selectedPageIds: Set<Long>, degrees: Int) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val docId = document.document.id
    val pages = remember(docId, document.pages) { document.orderedPages }
    var degrees by remember(docId) { mutableIntStateOf(90) }
    var applyAll by remember(docId) { mutableStateOf(true) }
    var selectedIds by remember(docId) { mutableStateOf<Set<Long>>(emptySet()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_rotate_pdf),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(90, 180, 270).forEach { deg ->
                    FilterChip(
                        selected = degrees == deg,
                        onClick = { degrees = deg },
                        leadingIcon = {
                            Icon(Icons.Default.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("${deg}°") },
                        modifier = Modifier.testTag("rotate_deg_$deg")
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = applyAll,
                    onClick = { applyAll = true },
                    label = { Text(stringResource(R.string.pdf_rotate_all_pages, pages.size)) }
                )
                FilterChip(
                    selected = !applyAll,
                    onClick = { applyAll = false },
                    label = { Text(stringResource(R.string.pdf_rotate_pick_pages)) }
                )
            }

            if (!applyAll) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(pages, key = { _, p -> p.id }) { idx, page ->
                        val picked = page.id in selectedIds
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ext.surfaceAlt,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedIds = if (picked) selectedIds - page.id else selectedIds + page.id
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.page_number_label, idx + 1),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (picked) Icons.Default.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (picked) MaterialTheme.colorScheme.primary else ext.textMuted
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    onConfirmRotate(if (applyAll) emptySet() else selectedIds, degrees)
                },
                enabled = applyAll || selectedIds.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("rotate_confirm_btn")
            ) {
                Text(stringResource(R.string.pdf_rotate_confirm_cta, degrees))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPageNumbersSheet(
    document: DocumentWithDetails,
    onDismiss: () -> Unit,
    onConfirm: (PageNumberPosition, PageNumberStyle) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val docId = document.document.id
    var position by remember(docId) { mutableStateOf(PageNumberPosition.BOTTOM_CENTER) }
    var style by remember(docId) { mutableStateOf(PageNumberStyle.OF_TOTAL) }
    val previewLabel = PdfToolsEngine.formatPageNumberLabel(1, document.orderedPages.size.coerceAtLeast(1), style)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_page_numbers),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = stringResource(R.string.pdf_numbers_position_label),
                style = MaterialTheme.typography.labelLarge,
                color = ext.textMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = position == PageNumberPosition.BOTTOM_CENTER,
                    onClick = { position = PageNumberPosition.BOTTOM_CENTER },
                    label = { Text(stringResource(R.string.pdf_pos_bottom_center)) }
                )
                FilterChip(
                    selected = position == PageNumberPosition.BOTTOM_RIGHT,
                    onClick = { position = PageNumberPosition.BOTTOM_RIGHT },
                    label = { Text(stringResource(R.string.pdf_pos_bottom_right)) }
                )
                FilterChip(
                    selected = position == PageNumberPosition.TOP_RIGHT,
                    onClick = { position = PageNumberPosition.TOP_RIGHT },
                    label = { Text(stringResource(R.string.pdf_pos_top_right)) }
                )
            }

            Text(
                text = stringResource(R.string.pdf_numbers_style_label),
                style = MaterialTheme.typography.labelLarge,
                color = ext.textMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = style == PageNumberStyle.SIMPLE,
                    onClick = { style = PageNumberStyle.SIMPLE },
                    label = { Text("1") }
                )
                FilterChip(
                    selected = style == PageNumberStyle.PAGE_PREFIX,
                    onClick = { style = PageNumberStyle.PAGE_PREFIX },
                    label = { Text(stringResource(R.string.page_number_label, 1)) }
                )
                FilterChip(
                    selected = style == PageNumberStyle.OF_TOTAL,
                    onClick = { style = PageNumberStyle.OF_TOTAL },
                    label = { Text("1 / ${document.orderedPages.size.coerceAtLeast(1)}") }
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ext.surfaceAlt,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.pdf_numbers_preview),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = previewLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Button(
                onClick = { onConfirm(position, style) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("page_numbers_confirm_btn")
            ) {
                Text(stringResource(R.string.pdf_numbers_confirm_cta))
            }
        }
    }
}

@Composable
fun PdfInfoDialog(
    info: PdfInfoSummary,
    onDismiss: () -> Unit,
    onOpenDocument: (Long) -> Unit,
    onPrintDocument: (Long) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val formattedDate = remember(info.updatedAt) {
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(info.updatedAt))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.tool_pdf_info),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = info.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                HorizontalDivider(color = ext.border.copy(alpha = 0.5f))
                InfoKeyValueRow(stringResource(R.string.pdf_info_pages), info.pageCount.toString())
                InfoKeyValueRow(stringResource(R.string.pdf_info_size), formatReadableBytes(info.totalBytes))
                if (info.primaryWidthPx > 0 && info.primaryHeightPx > 0) {
                    InfoKeyValueRow(
                        stringResource(R.string.pdf_info_resolution),
                        "${info.primaryWidthPx} × ${info.primaryHeightPx} px"
                    )
                }
                InfoKeyValueRow(stringResource(R.string.pdf_info_words), info.wordCount.toString())
                InfoKeyValueRow(
                    stringResource(R.string.pdf_info_protection),
                    stringResource(if (info.isLocked) R.string.badge_locked else R.string.pdf_info_unlocked)
                )
                InfoKeyValueRow(stringResource(R.string.pdf_info_updated), formattedDate)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onOpenDocument(info.documentId)
                }
            ) {
                Text(stringResource(R.string.action_open))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onPrintDocument(info.documentId)
                }
            ) {
                Text(stringResource(R.string.tool_print))
            }
        }
    )
}

@Composable
private fun InfoKeyValueRow(label: String, value: String) {
    val ext = ScanKaroTheme.extendedColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = ext.textMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
