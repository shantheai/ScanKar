package com.example.ui.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.foundation.clickable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.R
import com.example.data.model.ExportFormat
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.scanner.ExportFileResult
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import com.example.ui.theme.fontFamilyForText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBottomSheet(
    suggestedFileName: String,
    pageCount: Int,
    hasTable: Boolean,
    organizationMode: Boolean,
    isLockedDocument: Boolean = false,
    defaultSearchablePdf: Boolean = true,
    defaultPdfQuality: PdfQuality = PdfQuality.STANDARD,
    defaultPdfPageSizeMode: PdfPageSizeMode = PdfPageSizeMode.FIT_IMAGE,
    isExporting: Boolean,
    exportStatus: ExportSheetStatus = ExportSheetStatus.Idle,
    onDismiss: () -> Unit,
    onOpenExported: (ExportFileResult) -> Unit = {},
    onShareExported: (ExportFileResult) -> Unit = {},
    onExport: (
        fileName: String,
        format: ExportFormat,
        searchablePdf: Boolean,
        quality: PdfQuality,
        pageRange: IntRange?,
        pdfPassword: String?,
        pdfPageSizeMode: PdfPageSizeMode,
        allowContentExtraction: Boolean
    ) -> Unit,
    onShare: (
        fileName: String,
        format: ExportFormat,
        searchablePdf: Boolean,
        quality: PdfQuality,
        pageRange: IntRange?,
        preferWhatsApp: Boolean,
        pdfPassword: String?,
        pdfPageSizeMode: PdfPageSizeMode,
        allowContentExtraction: Boolean
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val extended = ScanKaroTheme.extendedColors

    // BUG-06: Snapshot suggestedFileName once when sheet opens so background updatedAt ticks never wipe typing.
    var fileName by remember { mutableStateOf(suggestedFileName) }
    var searchablePdf by remember(defaultSearchablePdf) { mutableStateOf(defaultSearchablePdf) }
    var pdfQuality by remember(defaultPdfQuality) { mutableStateOf(defaultPdfQuality) }
    var pdfPageSizeMode by remember(defaultPdfPageSizeMode) { mutableStateOf(defaultPdfPageSizeMode) }
    var showPdfOptions by remember { mutableStateOf(false) }
    var protectWithPassword by remember { mutableStateOf(false) }
    var pdfPassword by remember { mutableStateOf("") }
    var pdfPasswordConfirm by remember { mutableStateOf("") }
    var pdfPasswordVisible by remember { mutableStateOf(false) }
    var allowPdfTextCopy by remember(isLockedDocument) { mutableStateOf(!isLockedDocument) }
    var fromPageText by remember(pageCount) { mutableStateOf("1") }
    var toPageText by remember(pageCount) { mutableStateOf(pageCount.coerceAtLeast(1).toString()) }

    val primaryShareFormat = if (organizationMode && hasTable) ExportFormat.EXCEL else ExportFormat.PDF

    val startPage = fromPageText.toIntOrNull()
    val endPage = toPageText.toIntOrNull()
    val isPageRangeValid = pageCount <= 1 || (
        startPage != null &&
            endPage != null &&
            startPage in 1..pageCount &&
            endPage in startPage..pageCount
        )
    val isPasswordValid = !protectWithPassword || (pdfPassword.length >= 4 && pdfPassword == pdfPasswordConfirm)
    val effectivePdfPassword: String? = if (protectWithPassword && isPasswordValid) pdfPassword else null

    fun parsedPdfPageRange(): IntRange? {
        if (pageCount <= 1 || !isPageRangeValid) return null
        val start = startPage ?: return null
        val end = endPage ?: return null
        return if (start == 1 && end == pageCount) null else start..end
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isExporting) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
        ) {
            Text(
                text = stringResource(R.string.export_sheet_title),
                style = MaterialTheme.typography.titleLarge
            )

            // UX-07: Inline export progress & completion feedback directly inside the sheet
            when (val status = exportStatus) {
                ExportSheetStatus.Exporting -> {
                    val progressLabel = stringResource(R.string.export_in_progress)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = progressLabel
                                liveRegion = LiveRegionMode.Polite
                            }
                            .testTag("export_inline_progress")
                    ) {
                        Row(
                            modifier = Modifier.padding(ScanKaroSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = progressLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                is ExportSheetStatus.Saved -> {
                    val savedText = stringResource(R.string.export_saved_toast, status.result.fileName)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = extended.successContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = savedText
                                liveRegion = LiveRegionMode.Polite
                            }
                            .testTag("export_inline_saved")
                    ) {
                        Column(
                            modifier = Modifier.padding(ScanKaroSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = extended.onSuccessContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = savedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = extended.onSuccessContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)) {
                                OutlinedButton(
                                    onClick = { onOpenExported(status.result) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.OpenInNew, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_open))
                                }
                                OutlinedButton(
                                    onClick = { onShareExported(status.result) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_share))
                                }
                                TextButton(onClick = onDismiss) {
                                    Text(stringResource(R.string.action_done))
                                }
                            }
                        }
                    }
                }

                ExportSheetStatus.Failed -> {
                    val failText = stringResource(R.string.export_failed_toast)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = failText
                                liveRegion = LiveRegionMode.Polite
                            }
                            .testTag("export_inline_failed")
                    ) {
                        Row(
                            modifier = Modifier.padding(ScanKaroSpacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = failText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                ExportSheetStatus.Idle -> Unit
            }

            // Always-visible Hindi-safe label above filename input
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.export_filename_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = fontFamilyForText(fileName)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_filename_input")
                )
            }

            // Excel-first ordering when Organization Mode is enabled and table exists
            if (organizationMode && hasTable) {
                Button(
                    onClick = {
                        onExport(fileName, ExportFormat.EXCEL, false, pdfQuality, null, null, pdfPageSizeMode, true)
                    },
                    enabled = !isExporting && fileName.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("export_excel_primary")
                ) {
                    Icon(Icons.Default.TableChart, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.export_excel_cta))
                }
            }

            // Save PDF primary button (or secondary when Org Mode promotes Excel)
            if (organizationMode && hasTable) {
                OutlinedButton(
                    onClick = {
                        onExport(fileName, ExportFormat.PDF, searchablePdf, pdfQuality, parsedPdfPageRange(), effectivePdfPassword, pdfPageSizeMode, allowPdfTextCopy)
                    },
                    enabled = !isExporting && fileName.isNotBlank() && isPageRangeValid && isPasswordValid,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("export_pdf_button")
                ) {
                    Icon(if (protectWithPassword) Icons.Default.Lock else Icons.Default.PictureAsPdf, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.export_pdf_cta))
                }
            } else {
                Button(
                    onClick = {
                        onExport(fileName, ExportFormat.PDF, searchablePdf, pdfQuality, parsedPdfPageRange(), effectivePdfPassword, pdfPageSizeMode, allowPdfTextCopy)
                    },
                    enabled = !isExporting && fileName.isNotBlank() && isPageRangeValid && isPasswordValid,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("export_pdf_button")
                ) {
                    Icon(if (protectWithPassword) Icons.Default.Lock else Icons.Default.PictureAsPdf, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.export_pdf_cta))
                }
            }

            // Expandable PDF Options (Searchable PDF toggle, Quality, Page Range)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = extended.surfaceAlt,
                border = BorderStroke(1.dp, extended.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(ScanKaroSpacing.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.export_searchable_pdf_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.export_searchable_pdf_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = extended.textMuted
                            )
                        }
                        Switch(
                            checked = searchablePdf,
                            onCheckedChange = { searchablePdf = it },
                            modifier = Modifier.testTag("export_searchable_switch")
                        )
                    }

                    TextButton(
                        onClick = { showPdfOptions = !showPdfOptions },
                        modifier = Modifier.testTag("export_more_pdf_options")
                    ) {
                        Text(stringResource(R.string.export_pdf_options_toggle))
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showPdfOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (showPdfOptions) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.export_quality_label),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            FilterChip(
                                selected = pdfQuality == PdfQuality.STANDARD,
                                onClick = { pdfQuality = PdfQuality.STANDARD },
                                label = { Text(stringResource(R.string.export_quality_standard)) }
                            )
                            FilterChip(
                                selected = pdfQuality == PdfQuality.HIGH,
                                onClick = { pdfQuality = PdfQuality.HIGH },
                                label = { Text(stringResource(R.string.export_quality_high)) }
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.export_page_size_label),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            FilterChip(
                                selected = pdfPageSizeMode == PdfPageSizeMode.FIT_IMAGE,
                                onClick = { pdfPageSizeMode = PdfPageSizeMode.FIT_IMAGE },
                                label = { Text(stringResource(R.string.export_page_size_fit)) },
                                modifier = Modifier.testTag("export_page_size_fit_chip")
                            )
                            FilterChip(
                                selected = pdfPageSizeMode == PdfPageSizeMode.A4,
                                onClick = { pdfPageSizeMode = PdfPageSizeMode.A4 },
                                label = { Text(stringResource(R.string.export_page_size_a4)) },
                                modifier = Modifier.testTag("export_page_size_a4_chip")
                            )
                        }

                        if (pageCount > 1) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.export_page_range_label, pageCount),
                                style = MaterialTheme.typography.labelMedium
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                OutlinedTextField(
                                    value = fromPageText,
                                    onValueChange = { v -> fromPageText = v.filter { it.isDigit() } },
                                    singleLine = true,
                                    isError = !isPageRangeValid,
                                    placeholder = { Text("1") },
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = toPageText,
                                    onValueChange = { v -> toPageText = v.filter { it.isDigit() } },
                                    singleLine = true,
                                    isError = !isPageRangeValid,
                                    placeholder = { Text("$pageCount") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (!isPageRangeValid) {
                                Text(
                                    text = stringResource(R.string.export_page_range_invalid, pageCount),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.export_pdf_password_title),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = stringResource(R.string.export_pdf_password_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.textMuted
                                )
                            }
                            Switch(
                                checked = protectWithPassword,
                                onCheckedChange = {
                                    protectWithPassword = it
                                    if (!it) {
                                        pdfPassword = ""
                                        pdfPasswordConfirm = ""
                                    }
                                },
                                modifier = Modifier.testTag("export_pdf_password_switch")
                            )
                        }
                        if (protectWithPassword) {
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = pdfPassword,
                                onValueChange = { pdfPassword = it },
                                label = { Text(stringResource(R.string.protect_pdf_password_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false
                                ),
                                visualTransformation = if (pdfPasswordVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { pdfPasswordVisible = !pdfPasswordVisible }) {
                                        Icon(
                                            imageVector = if (pdfPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = stringResource(R.string.cd_toggle_password_visibility)
                                        )
                                    }
                                },
                                isError = pdfPassword.isNotEmpty() && pdfPassword.length < 4,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("export_pdf_password_input")
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = pdfPasswordConfirm,
                                onValueChange = { pdfPasswordConfirm = it },
                                label = { Text(stringResource(R.string.protect_pdf_confirm_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false
                                ),
                                visualTransformation = if (pdfPasswordVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                isError = pdfPasswordConfirm.isNotEmpty() && pdfPasswordConfirm != pdfPassword,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("export_pdf_password_confirm_input")
                            )
                            if (!isPasswordValid && (pdfPassword.isNotEmpty() || pdfPasswordConfirm.isNotEmpty())) {
                                Text(
                                    text = stringResource(R.string.protect_pdf_password_error),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { allowPdfTextCopy = !allowPdfTextCopy }
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = allowPdfTextCopy,
                                    onCheckedChange = { allowPdfTextCopy = it },
                                    modifier = Modifier.testTag("export_pdf_allow_copy_checkbox")
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.protect_pdf_allow_text_copy),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // Secondary Excel / Word / TXT buttons (PDF-only toggles do not apply to these formats)
            if (!(organizationMode && hasTable)) {
                OutlinedButton(
                    onClick = {
                        onExport(fileName, ExportFormat.EXCEL, false, pdfQuality, null, null, pdfPageSizeMode, true)
                    },
                    enabled = !isExporting && hasTable && fileName.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("export_excel_button")
                ) {
                    Icon(Icons.Default.TableChart, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (hasTable) {
                            stringResource(R.string.export_excel_cta)
                        } else {
                            stringResource(R.string.export_excel_no_table)
                        }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
            ) {
                OutlinedButton(
                    onClick = {
                        onExport(fileName, ExportFormat.WORD, false, pdfQuality, null, null, pdfPageSizeMode, true)
                    },
                    enabled = !isExporting && fileName.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_word_button")
                ) {
                    Icon(Icons.Default.Description, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_word_cta))
                }
                OutlinedButton(
                    onClick = {
                        onExport(fileName, ExportFormat.TXT, false, pdfQuality, null, null, pdfPageSizeMode, true)
                    },
                    enabled = !isExporting && fileName.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_txt_button")
                ) {
                    Icon(Icons.Default.TextSnippet, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_txt_cta))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // WhatsApp-first share row + System share
            Text(
                text = stringResource(R.string.export_quick_share_label),
                style = MaterialTheme.typography.labelMedium,
                color = extended.textMuted
            )
            val shareRange = if (primaryShareFormat == ExportFormat.PDF) parsedPdfPageRange() else null
            val sharePassword = if (primaryShareFormat == ExportFormat.PDF) effectivePdfPassword else null
            val shareSearchable = primaryShareFormat == ExportFormat.PDF && searchablePdf
            val shareEnabled = !isExporting &&
                fileName.isNotBlank() &&
                (primaryShareFormat != ExportFormat.PDF || (isPageRangeValid && isPasswordValid))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
            ) {
                Button(
                    onClick = {
                        onShare(
                            fileName,
                            primaryShareFormat,
                            shareSearchable,
                            pdfQuality,
                            shareRange,
                            true,
                            sharePassword,
                            pdfPageSizeMode,
                            allowPdfTextCopy
                        )
                    },
                    enabled = shareEnabled,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extended.whatsApp,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1.2f)
                        .height(48.dp)
                        .testTag("export_whatsapp_share")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_share_whatsapp))
                }

                OutlinedButton(
                    onClick = {
                        onShare(
                            fileName,
                            primaryShareFormat,
                            shareSearchable,
                            pdfQuality,
                            shareRange,
                            false,
                            sharePassword,
                            pdfPageSizeMode,
                            allowPdfTextCopy
                        )
                    },
                    enabled = shareEnabled,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_system_share")
                ) {
                    Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_share))
                }
            }

            Spacer(Modifier.height(ScanKaroSpacing.sm))
        }
    }
}
