package com.example.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.TableData
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import com.example.ui.theme.fontFamilyForText

private data class CellEditTarget(
    val isHeader: Boolean,
    val rowIndex: Int,
    val colIndex: Int,
    val currentValue: String
)

@Composable
fun TableEditorPane(
    table: TableData?,
    hasExtractedText: Boolean,
    isDirty: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    highlightedColumn: Int?,
    isRunningOcr: Boolean,
    onRunOcr: () -> Unit,
    onConvertTextToTable: () -> Unit,
    onHighlightColumn: (Int?) -> Unit,
    onUpdateHeader: (Int, String) -> Unit,
    onUpdateCell: (Int, Int, String) -> Unit,
    onAddRow: () -> Unit,
    onDeleteRow: (Int) -> Unit,
    onMergeRowWithNext: (Int) -> Unit,
    onAddColumn: () -> Unit,
    onDeleteColumn: (Int) -> Unit,
    onMergeColumnWithNext: (Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onDeleteDocument: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = ScanKaroTheme.extendedColors
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.toast_table_copied)

    var editTarget by remember { mutableStateOf<CellEditTarget?>(null) }
    var selectedRowForAction by remember { mutableStateOf<Int?>(null) }

    if (table == null || table.isEmpty()) {
        // Honest Empty State — zero fabricated demo rows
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
                        imageVector = Icons.Default.TableChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = stringResource(R.string.table_empty_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = stringResource(R.string.table_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = extended.textMuted
                    )
                    Button(
                        onClick = onRunOcr,
                        enabled = !isRunningOcr,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("table_empty_run_ocr")
                    ) {
                        Icon(
                            imageVector = Icons.Default.TextFields,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.table_detect_cta))
                    }
                    if (hasExtractedText) {
                        OutlinedButton(
                            onClick = onConvertTextToTable,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("table_convert_from_text")
                        ) {
                            Text(stringResource(R.string.table_convert_text_cta))
                        }
                    }
                    TextButton(
                        onClick = onDeleteDocument,
                        modifier = Modifier.testTag("table_empty_delete")
                    ) {
                        Text(
                            text = stringResource(R.string.action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
        return
    }

    val normalized = remember(table) { table.normalized() }
    val defaultColPrefix = stringResource(R.string.table_default_col_prefix)
    val horizontalScroll = rememberScrollState()
    val safeSelectedRow = selectedRowForAction?.takeIf { it in 0 until normalized.rowCount }
    if (selectedRowForAction != safeSelectedRow) {
        selectedRowForAction = safeSelectedRow
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Template badge + quick undo/redo/copy/save toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ScanKaroSpacing.md, vertical = ScanKaroSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        R.string.table_dimensions_summary,
                        normalized.rowCount,
                        normalized.columnCount
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = extended.textMuted
                )
                normalized.templateUsed?.let { tpl ->
                    Text(
                        text = tpl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.testTag("table_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.action_undo)
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = canRedo,
                    modifier = Modifier.testTag("table_redo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.action_redo)
                    )
                }
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Table", normalized.toTabSeparatedText()))
                        Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("table_copy_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.viewer_ocr_copy)
                    )
                }
                if (isDirty) {
                    Button(
                        onClick = onSave,
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("table_save_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }

        // Row/Column manipulation chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScanKaroSpacing.md, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
        ) {
            item {
                AssistChip(
                    onClick = onAddRow,
                    label = { Text(stringResource(R.string.table_add_row)) },
                    leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("table_add_row_chip")
                )
            }
            item {
                AssistChip(
                    onClick = onAddColumn,
                    label = { Text(stringResource(R.string.table_add_col)) },
                    leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("table_add_col_chip")
                )
            }
            if (highlightedColumn != null) {
                if (highlightedColumn + 1 < normalized.columnCount) {
                    item {
                        AssistChip(
                            onClick = { onMergeColumnWithNext(highlightedColumn) },
                            label = { Text(stringResource(R.string.table_merge_col)) },
                            leadingIcon = { Icon(Icons.Default.MergeType, null, Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("table_merge_col_chip")
                        )
                    }
                }
                if (normalized.columnCount > 1) {
                    item {
                        AssistChip(
                            onClick = { onDeleteColumn(highlightedColumn) },
                            label = { Text(stringResource(R.string.table_delete_col)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    null,
                                    Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            modifier = Modifier.testTag("table_delete_col_chip")
                        )
                    }
                }
            }
            if (selectedRowForAction != null) {
                val rIdx = selectedRowForAction!!
                if (rIdx + 1 < normalized.rowCount) {
                    item {
                        AssistChip(
                            onClick = {
                                onMergeRowWithNext(rIdx)
                                selectedRowForAction = null
                            },
                            label = { Text(stringResource(R.string.table_merge_row)) },
                            leadingIcon = { Icon(Icons.Default.MergeType, null, Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("table_merge_row_chip")
                        )
                    }
                }
                item {
                    AssistChip(
                        onClick = {
                            onDeleteRow(rIdx)
                            selectedRowForAction = null
                        },
                        label = { Text(stringResource(R.string.table_delete_row)) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.DeleteOutline,
                                null,
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        modifier = Modifier.testTag("table_delete_row_chip")
                    )
                }
            }
        }

        // Scrollable 2D Table Grid
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = ScanKaroSpacing.md, vertical = ScanKaroSpacing.xs),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Header Row
            item(key = "table_header") {
                Row(
                    modifier = Modifier.horizontalScroll(horizontalScroll)
                ) {
                    // Row index corner cell
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(48.dp)
                            .background(extended.surfaceAlt)
                            .border(0.5.dp, extended.border),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "#",
                            style = MaterialTheme.typography.labelMedium,
                            color = extended.textMuted
                        )
                    }

                    normalized.headers.forEachIndexed { colIdx, header ->
                        val isHighlighted = highlightedColumn == colIdx
                        Box(
                            modifier = Modifier
                                .width(136.dp)
                                .height(48.dp)
                                .background(
                                    if (isHighlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    else extended.surfaceAlt
                                )
                                .border(
                                    width = if (isHighlighted) 1.5.dp else 0.5.dp,
                                    color = if (isHighlighted) MaterialTheme.colorScheme.primary else extended.border
                                )
                                .clickable {
                                    if (highlightedColumn == colIdx) {
                                        editTarget = CellEditTarget(true, -1, colIdx, header)
                                    } else {
                                        onHighlightColumn(colIdx)
                                    }
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = header.ifBlank { "$defaultColPrefix ${colIdx + 1}" },
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = fontFamilyForText(header)
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Data Rows
            itemsIndexed(
                items = normalized.rows,
                key = { rowIdx, _ -> "table_row_$rowIdx" }
            ) { rowIdx, row ->
                val isRowSelected = selectedRowForAction == rowIdx
                Row(
                    modifier = Modifier.horizontalScroll(horizontalScroll)
                ) {
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(48.dp)
                            .background(
                                if (isRowSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surface
                            )
                            .border(0.5.dp, extended.border)
                            .clickable {
                                selectedRowForAction = if (isRowSelected) null else rowIdx
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${rowIdx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isRowSelected) MaterialTheme.colorScheme.primary else extended.textMuted
                        )
                    }

                    row.forEachIndexed { colIdx, value ->
                        val isColHighlighted = highlightedColumn == colIdx
                        Box(
                            modifier = Modifier
                                .width(136.dp)
                                .height(48.dp)
                                .background(
                                    when {
                                        isColHighlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                        isRowSelected -> extended.surfaceAlt
                                        rowIdx % 2 == 1 -> MaterialTheme.colorScheme.background
                                        else -> MaterialTheme.colorScheme.surface
                                    }
                                )
                                .border(0.5.dp, extended.border)
                                .clickable {
                                    editTarget = CellEditTarget(false, rowIdx, colIdx, value)
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = fontFamilyForText(value)
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    // Inline Cell Edit Dialog
    editTarget?.let { target ->
        var draft by remember(target) { mutableStateOf(target.currentValue) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = {
                Text(
                    text = if (target.isHeader) {
                        stringResource(R.string.table_edit_header_title, target.colIndex + 1)
                    } else {
                        stringResource(R.string.table_edit_cell_title, target.rowIndex + 1, target.colIndex + 1)
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.table_cell_value_label),
                        style = MaterialTheme.typography.labelMedium
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = false,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = fontFamilyForText(draft)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("table_cell_edit_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (target.isHeader) {
                            onUpdateHeader(target.colIndex, draft)
                        } else {
                            onUpdateCell(target.rowIndex, target.colIndex, draft)
                        }
                        editTarget = null
                    },
                    modifier = Modifier.testTag("table_cell_edit_save")
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
