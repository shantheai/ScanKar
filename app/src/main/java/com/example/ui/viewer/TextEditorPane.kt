package com.example.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.OcrBlockData
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import com.example.ui.theme.fontFamilyForText

@Composable
fun TextEditorPane(
    blocks: List<OcrBlockData>,
    isDirty: Boolean,
    findQuery: String,
    isRunningOcr: Boolean,
    documentTitle: String,
    onRunOcr: () -> Unit,
    onFindQueryChange: (String) -> Unit,
    onUpdateBlock: (String, String) -> Unit,
    onAddBlock: () -> Unit,
    onDeleteBlock: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    isLowConfidence: Boolean = false,
    onRetryHindi: () -> Unit = {},
    onRetryEnglish: () -> Unit = {}
) {
    val extended = ScanKaroTheme.extendedColors
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.toast_copied)
    val shareTitle = stringResource(R.string.action_share)
    var pendingDeleteBlockId by remember { mutableStateOf<String?>(null) }

    val combinedText = remember(blocks) {
        blocks.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }
    val wordCount = remember(combinedText) {
        if (combinedText.isBlank()) 0 else combinedText.split(Regex("\\s+")).size
    }
    val visibleBlocks = remember(blocks, findQuery) {
        val q = findQuery.trim()
        if (q.isEmpty()) blocks else blocks.filter { it.text.contains(q, ignoreCase = true) }
    }

    if (blocks.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(ScanKaroSpacing.xl),
            contentAlignment = Alignment.Center
        ) {
            OutlinedCard(
                border = BorderStroke(1.dp, extended.border),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(ScanKaroSpacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
                ) {
                    Icon(
                        imageVector = Icons.Default.TextFields,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = stringResource(R.string.text_empty_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = stringResource(R.string.text_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = extended.textMuted
                    )
                    Button(
                        onClick = onRunOcr,
                        enabled = !isRunningOcr,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("text_empty_run_ocr")
                    ) {
                        Text(stringResource(R.string.viewer_run_ocr))
                    }
                    OutlinedButton(
                        onClick = onAddBlock,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("text_empty_add_block")
                    ) {
                        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.text_add_block))
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Word count & actions toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ScanKaroSpacing.md, vertical = ScanKaroSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = extended.surfaceAlt
            ) {
                Text(
                    text = stringResource(R.string.text_word_count, wordCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(documentTitle, combinedText))
                        Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("text_copy_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.viewer_ocr_copy)
                    )
                }
                IconButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, documentTitle)
                            putExtra(Intent.EXTRA_TEXT, combinedText)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, shareTitle))
                    },
                    modifier = Modifier.testTag("text_share_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(R.string.action_share)
                    )
                }
                IconButton(
                    onClick = onAddBlock,
                    modifier = Modifier.testTag("text_add_block_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.text_add_block)
                    )
                }
                if (isDirty) {
                    Button(
                        onClick = onSave,
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("text_save_button")
                    ) {
                        Icon(Icons.Default.Save, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }

        if (isLowConfidence && !isRunningOcr) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScanKaroSpacing.md, vertical = ScanKaroSpacing.xs)
                    .testTag("ocr_low_confidence_banner")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(ScanKaroSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.xs)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.xs)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.ocr_low_confidence_banner),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.xs)
                    ) {
                        FilledTonalButton(
                            onClick = onRetryHindi,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("ocr_retry_hindi_btn")
                        ) {
                            Text(stringResource(R.string.ocr_retry_hindi))
                        }
                        OutlinedButton(
                            onClick = onRetryEnglish,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("ocr_retry_english_btn")
                        ) {
                            Text(stringResource(R.string.ocr_retry_english))
                        }
                    }
                }
            }
        }

        // Find within document
        OutlinedTextField(
            value = findQuery,
            onValueChange = onFindQueryChange,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.text_find_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = extended.textMuted) },
            trailingIcon = {
                if (findQuery.isNotEmpty()) {
                    IconButton(onClick = { onFindQueryChange("") }) {
                        Icon(Icons.Default.Clear, stringResource(R.string.cd_clear_search))
                    }
                }
            },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ScanKaroSpacing.md, vertical = ScanKaroSpacing.xs)
                .testTag("text_find_input")
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = ScanKaroSpacing.md,
                end = ScanKaroSpacing.md,
                top = ScanKaroSpacing.xs,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
        ) {
            items(visibleBlocks, key = { it.id }) { block ->
                OutlinedCard(
                    border = BorderStroke(1.dp, extended.border),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(ScanKaroSpacing.sm)
                    ) {
                        OutlinedTextField(
                            value = block.text,
                            onValueChange = { onUpdateBlock(block.id, it) },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = fontFamilyForText(block.text)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("text_block_input_${block.id}")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Block", block.text))
                                    Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.viewer_ocr_copy),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = { pendingDeleteBlockId = block.id }) {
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

    pendingDeleteBlockId?.let { blockId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteBlockId = null },
            title = { Text(stringResource(R.string.text_delete_block_confirm_title)) },
            text = { Text(stringResource(R.string.text_delete_block_confirm_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteBlockId = null
                        onDeleteBlock(blockId)
                    },
                    modifier = Modifier.testTag("text_delete_block_confirm_btn")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteBlockId = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
