package com.example.ui.tools

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Portrait
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.CompressionLevel
import com.example.data.model.IdPhotoFormat
import com.example.data.model.TargetPdfSizePreset
import com.example.ui.settings.formatReadableBytes
import com.example.ui.theme.ScanKaroTheme
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentPickerSheet(
    title: String,
    documents: List<DocumentWithDetails>,
    onDismiss: () -> Unit,
    onSelectDocument: (DocumentWithDetails) -> Unit,
    onImportFromFiles: (() -> Unit)? = null,
    onBrowseDevicePdfs: (() -> Unit)? = null,
    onScanNew: (() -> Unit)? = null
) {
    val ext = ScanKaroTheme.extendedColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // Prominent Import from File Manager + optional Scan / Device PDFs actions at top
            if (onImportFromFiles != null || onBrowseDevicePdfs != null || onScanNew != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onImportFromFiles != null) {
                        Button(
                            onClick = onImportFromFiles,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("picker_import_from_files_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.tool_picker_import_from_files))
                        }
                    }

                    if (onBrowseDevicePdfs != null || onScanNew != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onBrowseDevicePdfs != null) {
                                FilledTonalButton(
                                    onClick = onBrowseDevicePdfs,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("picker_device_pdfs_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PictureAsPdf,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.tool_picker_device_pdfs),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (onScanNew != null) {
                                OutlinedButton(
                                    onClick = onScanNew,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("picker_scan_now_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CameraAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.tool_picker_scan_now),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = ext.border.copy(alpha = 0.5f))
            }

            Text(
                text = stringResource(R.string.tool_picker_in_app_section, documents.size),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = ext.textMuted
            )

            if (documents.isEmpty()) {
                Text(
                    text = stringResource(R.string.tool_picker_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ext.textMuted,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(documents, key = { "pick_${it.document.id}" }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ext.surfaceAlt,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectDocument(item) }
                                .testTag("picker_doc_${item.document.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 42.dp, height = 52.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (item.document.isLocked) ext.badgeTealBg else ext.surfacePill
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (item.document.isLocked) {
                                        // Redact thumbnail preview for locked documents
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = stringResource(R.string.badge_locked),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        val thumb = item.document.thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
                                        if (thumb != null) {
                                            AsyncImage(
                                                model = thumb,
                                                contentDescription = item.document.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Description,
                                                contentDescription = null,
                                                tint = ext.textMuted
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.document.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(R.string.page_count_label, item.document.pageCount.coerceAtLeast(1)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ext.textMuted
                                    )
                                }
                                if (item.document.isLocked) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = stringResource(R.string.badge_locked),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergeDocumentsSheet(
    documents: List<DocumentWithDetails>,
    initialSelectedIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onConfirmMerge: (List<Long>, String) -> Unit,
    onImportFromFiles: (() -> Unit)? = null,
    onMergeExternalPdfsLossless: (() -> Unit)? = null,
    isPinConfigured: Boolean = false,
    unlockedDocIds: Set<Long> = emptySet(),
    onRequestUnlockForMerge: ((DocumentWithDetails) -> Unit)? = null
) {
    val ext = ScanKaroTheme.extendedColors
    var selectedOrder by remember { mutableStateOf(initialSelectedIds.toList()) }
    var mergedTitle by remember { mutableStateOf("") }

    // Append newly imported or unlocked document IDs passed in from parent
    LaunchedEffect(initialSelectedIds) {
        val newlyAdded = initialSelectedIds.filter { it !in selectedOrder }
        if (newlyAdded.isNotEmpty()) {
            selectedOrder = selectedOrder + newlyAdded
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_merge_files),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.merge_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted
            )

            if (onMergeExternalPdfsLossless != null) {
                OutlinedButton(
                    onClick = onMergeExternalPdfsLossless,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("merge_external_pdfs_lossless_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.PictureAsPdf,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.merge_external_pdfs_lossless_cta))
                }
            }

            if (onImportFromFiles != null) {
                FilledTonalButton(
                    onClick = onImportFromFiles,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("merge_import_from_files_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.tool_picker_import_from_files))
                }
            }

            OutlinedTextField(
                value = mergedTitle,
                onValueChange = { mergedTitle = it },
                singleLine = true,
                label = { Text(stringResource(R.string.merge_title_hint)) },
                modifier = Modifier.fillMaxWidth()
            )

            if (documents.isEmpty()) {
                Text(
                    text = stringResource(R.string.tool_picker_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ext.textMuted,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(documents, key = { "merge_${it.document.id}" }) { item ->
                        val orderIdx = selectedOrder.indexOf(item.document.id)
                        val checked = orderIdx >= 0
                        val needsPinUnlock = item.document.isLocked &&
                            isPinConfigured &&
                            item.document.id !in unlockedDocIds
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ext.surfaceAlt,
                            border = if (checked) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (checked) {
                                        selectedOrder = selectedOrder - item.document.id
                                    } else if (needsPinUnlock && onRequestUnlockForMerge != null) {
                                        onRequestUnlockForMerge(item)
                                    } else {
                                        selectedOrder = selectedOrder + item.document.id
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (checked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (checked) MaterialTheme.colorScheme.primary else ext.textMuted
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.document.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(R.string.page_count_label, item.document.pageCount.coerceAtLeast(1)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.textMuted
                                    )
                                }
                                if (item.document.isLocked) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = stringResource(R.string.badge_locked),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                if (checked) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${orderIdx + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { onConfirmMerge(selectedOrder, mergedTitle) },
                enabled = selectedOrder.size >= 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("merge_confirm_btn")
            ) {
                Text(stringResource(R.string.merge_confirm_action, selectedOrder.size))
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractPagesSheet(
    document: DocumentWithDetails,
    onDismiss: () -> Unit,
    onConfirmExtract: (Set<Long>, String) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val pages = remember(document.document.id, document.pages) { document.orderedPages }
    var selectedIds by remember(document.document.id) {
        mutableStateOf(pages.firstOrNull()?.let { setOf(it.id) } ?: emptySet())
    }
    val extractedSuffix = stringResource(R.string.tool_extracted_suffix)
    var newTitle by remember(document.document.id, extractedSuffix) {
        mutableStateOf("${document.document.title} $extractedSuffix")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_extract_pdf_pages),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = newTitle,
                onValueChange = { newTitle = it },
                singleLine = true,
                label = { Text(stringResource(R.string.extract_title_hint)) },
                modifier = Modifier.fillMaxWidth()
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(pages, key = { _, p -> "ext_p_${p.id}" }) { idx, page ->
                    val checked = page.id in selectedIds
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            width = if (checked) 2.dp else 1.dp,
                            color = if (checked) MaterialTheme.colorScheme.primary else ext.border
                        ),
                        modifier = Modifier
                            .aspectRatio(0.75f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                selectedIds = if (checked) selectedIds - page.id else selectedIds + page.id
                            }
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AsyncImage(
                                model = File(page.imagePath),
                                contentDescription = stringResource(R.string.page_number_label, idx + 1),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (checked) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.background.copy(alpha = 0.7f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { onConfirmExtract(selectedIds, newTitle) },
                enabled = selectedIds.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("extract_confirm_btn")
            ) {
                Text(stringResource(R.string.extract_confirm_action, selectedIds.size))
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressDocumentSheet(
    document: DocumentWithDetails,
    currentSizeBytes: Long,
    onDismiss: () -> Unit,
    onConfirmCompress: (CompressionLevel) -> Unit,
    onConfirmTargetKb: ((Int) -> Unit)? = null
) {
    val ext = ScanKaroTheme.extendedColors
    var useTargetKbMode by remember(document.document.id) { mutableStateOf(false) }
    var selectedLevel by remember(document.document.id) { mutableStateOf(CompressionLevel.BALANCED) }
    var selectedPreset by remember(document.document.id) { mutableStateOf(TargetPdfSizePreset.KB_200) }
    var customKbText by remember(document.document.id) { mutableStateOf("200") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_compress),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(
                    R.string.compress_current_size,
                    document.document.title,
                    formatReadableBytes(currentSizeBytes)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted
            )

            if (onConfirmTargetKb != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = !useTargetKbMode,
                        onClick = { useTargetKbMode = false },
                        label = { Text(stringResource(R.string.compress_mode_quality)) },
                        modifier = Modifier.testTag("compress_mode_quality_chip")
                    )
                    FilterChip(
                        selected = useTargetKbMode,
                        onClick = { useTargetKbMode = true },
                        label = { Text(stringResource(R.string.compress_mode_target_kb)) },
                        modifier = Modifier.testTag("compress_mode_target_kb_chip")
                    )
                }
            }

            if (!useTargetKbMode || onConfirmTargetKb == null) {
                CompressionLevel.entries.forEach { level ->
                    val labelRes = when (level) {
                        CompressionLevel.HIGH_COMPRESSION -> R.string.compress_level_high
                        CompressionLevel.BALANCED -> R.string.compress_level_balanced
                        CompressionLevel.LIGHT_COMPRESSION -> R.string.compress_level_light
                    }
                    val descRes = when (level) {
                        CompressionLevel.HIGH_COMPRESSION -> R.string.compress_level_high_desc
                        CompressionLevel.BALANCED -> R.string.compress_level_balanced_desc
                        CompressionLevel.LIGHT_COMPRESSION -> R.string.compress_level_light_desc
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.surfaceAlt,
                        border = if (selectedLevel == level) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedLevel = level }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedLevel == level,
                                onClick = { selectedLevel = level }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.textMuted
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = { onConfirmCompress(selectedLevel) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("compress_confirm_btn")
                ) {
                    Text(stringResource(R.string.compress_now_action))
                }
            } else {
                Text(
                    text = stringResource(R.string.compress_target_kb_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TargetPdfSizePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = selectedPreset == preset && customKbText == preset.targetKb.toString(),
                            onClick = {
                                selectedPreset = preset
                                customKbText = preset.targetKb.toString()
                            },
                            label = {
                                Text(
                                    if (preset.targetKb >= 1024) "1 MB" else "${preset.targetKb} KB"
                                )
                            },
                            modifier = Modifier.testTag("compress_preset_${preset.targetKb}kb")
                        )
                    }
                }
                val parsedKb = customKbText.trim().toIntOrNull()
                val validKb = parsedKb != null && parsedKb in 30..10_240
                OutlinedTextField(
                    value = customKbText,
                    onValueChange = { input -> customKbText = input.filter { it.isDigit() }.take(5) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.compress_target_kb_input_label)) },
                    supportingText = { Text(stringResource(R.string.compress_target_kb_input_hint)) },
                    isError = !validKb,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("compress_target_kb_input")
                )
                Button(
                    onClick = { parsedKb?.let { onConfirmTargetKb(it) } },
                    enabled = validKb,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("compress_target_kb_confirm_btn")
                ) {
                    Text(stringResource(R.string.compress_target_kb_cta, parsedKb ?: selectedPreset.targetKb))
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun ProtectPdfOptionsDialog(
    documentTitle: String,
    isCurrentlyAppLocked: Boolean,
    onDismiss: () -> Unit,
    onToggleAppLock: () -> Unit,
    onExportEncryptedPdf: (password: String, allowContentExtraction: Boolean) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    var pdfPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var allowContentExtraction by remember(isCurrentlyAppLocked) { mutableStateOf(!isCurrentlyAppLocked) }
    val passwordValid = pdfPassword.length >= 4 && pdfPassword == confirmPassword

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Text(
                text = stringResource(R.string.protect_pdf_dialog_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = documentTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Option 1: App Vault PIN Lock
                OutlinedButton(
                    onClick = {
                        onToggleAppLock()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("protect_toggle_app_lock_btn")
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (isCurrentlyAppLocked) R.string.protect_remove_vault_lock
                            else R.string.protect_add_vault_lock
                        )
                    )
                }

                HorizontalDivider(color = ext.border.copy(alpha = 0.5f))

                // Option 2: Real AES-256 PDF Encryption for Sharing/Export
                Text(
                    text = stringResource(R.string.protect_aes256_heading),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.protect_aes256_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
                OutlinedTextField(
                    value = pdfPassword,
                    onValueChange = { pdfPassword = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = stringResource(R.string.cd_toggle_password_visibility)
                            )
                        }
                    },
                    isError = pdfPassword.isNotEmpty() && pdfPassword.length < 4,
                    label = { Text(stringResource(R.string.protect_pdf_password_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("protect_pdf_password_input")
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    label = { Text(stringResource(R.string.protect_pdf_confirm_hint)) },
                    isError = confirmPassword.isNotEmpty() && confirmPassword != pdfPassword,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("protect_pdf_confirm_input")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { allowContentExtraction = !allowContentExtraction },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = allowContentExtraction,
                        onCheckedChange = { allowContentExtraction = it },
                        modifier = Modifier.testTag("protect_pdf_allow_copy_checkbox")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.protect_pdf_allow_text_copy),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (!passwordValid && (pdfPassword.isNotEmpty() || confirmPassword.isNotEmpty())) {
                    Text(
                        text = stringResource(R.string.protect_pdf_password_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pw = pdfPassword
                    val allowCopy = allowContentExtraction
                    onDismiss()
                    onExportEncryptedPdf(pw, allowCopy)
                },
                enabled = passwordValid,
                modifier = Modifier.testTag("protect_pdf_encrypt_btn")
            ) {
                Text(stringResource(R.string.protect_pdf_encrypt_cta))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun UnlockPdfPasswordDialog(
    protectionType: com.example.scanner.PdfProtectionType = com.example.scanner.PdfProtectionType.USER_PASSWORD,
    onDismiss: () -> Unit,
    onUnlock: (password: String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    val isPermissionOnly = protectionType == com.example.scanner.PdfProtectionType.PERMISSION_ONLY
    val isUnencrypted = protectionType == com.example.scanner.PdfProtectionType.NONE

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Text(
                text = stringResource(
                    if (isPermissionOnly) R.string.unlock_pdf_remove_restrictions_title
                    else R.string.tool_unlock_pdf
                ),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(
                        when {
                            isPermissionOnly -> R.string.unlock_pdf_permission_only_desc
                            isUnencrypted -> R.string.unlock_pdf_not_encrypted
                            else -> R.string.unlock_pdf_dialog_desc
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = ScanKaroTheme.extendedColors.textMuted
                )
                if (!isPermissionOnly && !isUnencrypted) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_password_visibility)
                                )
                            }
                        },
                        label = { Text(stringResource(R.string.unlock_pdf_password_label)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unlock_pdf_password_input")
                    )
                }
            }
        },
        confirmButton = {
            if (!isUnencrypted) {
                Button(
                    onClick = {
                        val pw = if (isPermissionOnly) "" else password
                        onDismiss()
                        onUnlock(pw)
                    },
                    enabled = isPermissionOnly || password.isNotEmpty(),
                    modifier = Modifier.testTag("unlock_pdf_confirm_btn")
                ) {
                    Text(
                        stringResource(
                            if (isPermissionOnly) R.string.unlock_pdf_remove_restrictions_cta
                            else R.string.unlock_pdf_confirm_cta
                        )
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (isUnencrypted) R.string.action_close else R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdPhotoMakerSheet(
    onDismiss: () -> Unit,
    onBeginExternalIntent: () -> Unit = {},
    onEndExternalIntent: () -> Unit = {},
    onCreateSheet: (Uri, IdPhotoFormat, String?) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var format by remember { mutableStateOf(IdPhotoFormat.PASSPORT_35X45) }
    var customTitle by remember { mutableStateOf("") }

    val portraitPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        onEndExternalIntent()
        if (uri != null) selectedUri = uri
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.tool_id_photo_maker),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.id_photo_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = format == IdPhotoFormat.PASSPORT_35X45,
                    onClick = { format = IdPhotoFormat.PASSPORT_35X45 },
                    label = { Text(stringResource(R.string.id_photo_passport)) }
                )
                FilterChip(
                    selected = format == IdPhotoFormat.STAMP_25X30,
                    onClick = { format = IdPhotoFormat.STAMP_25X30 },
                    label = { Text(stringResource(R.string.id_photo_stamp)) }
                )
            }

            if (selectedUri != null) {
                Box(
                    modifier = Modifier
                        .size(width = 110.dp, height = 140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ext.surfaceAlt)
                        .align(Alignment.CenterHorizontally)
                ) {
                    AsyncImage(
                        model = selectedUri,
                        contentDescription = stringResource(R.string.tool_id_photo_maker),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    onBeginExternalIntent()
                    portraitPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Portrait,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    stringResource(
                        if (selectedUri == null) R.string.id_photo_pick_portrait else R.string.id_photo_change_portrait
                    )
                )
            }

            OutlinedTextField(
                value = customTitle,
                onValueChange = { customTitle = it },
                singleLine = true,
                label = { Text(stringResource(R.string.id_photo_title_hint)) },
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    selectedUri?.let { uri ->
                        onCreateSheet(uri, format, customTitle.takeIf { it.isNotBlank() })
                    }
                },
                enabled = selectedUri != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("id_photo_create_btn")
            ) {
                Text(stringResource(R.string.id_photo_create_action))
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
