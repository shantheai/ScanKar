package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.AppThemeMode
import com.example.data.model.OcrLanguage
import com.example.data.model.ScannerCleanupMode
import com.example.data.repository.AppSettings
import com.example.ui.common.formatByteSize
import com.example.ui.common.localizedLabel
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import kotlin.math.roundToInt

@Composable
fun SettingsTabContent(
    snackbarHostState: SnackbarHostState,
    viewModel: SettingsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = ScanKaroTheme.extendedColors

    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showOrgUnlockSheet by remember { mutableStateOf(false) }
    var orgCodeError by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsEvent.CacheCleared -> {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.settings_cache_cleared, formatByteSize(event.freedBytes))
                    )
                }

                is SettingsEvent.HistoryCleared -> {
                    snackbarHostState.showSnackbar(
                        context.getString(
                            R.string.settings_history_cleared,
                            event.deletedCount,
                            formatByteSize(event.freedBytes)
                        )
                    )
                }

                is SettingsEvent.OrganizationActivated -> {
                    orgCodeError = false
                    showOrgUnlockSheet = false
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.org_activated_toast, event.orgLabel)
                    )
                }

                SettingsEvent.OrganizationInvalidCode -> {
                    orgCodeError = true
                }

                SettingsEvent.OrganizationDeactivated -> {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.org_deactivated_toast)
                    )
                }
            }
        }
    }

    val settings = uiState.settings

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = ScanKaroSpacing.lg,
                end = ScanKaroSpacing.lg,
                top = ScanKaroSpacing.md,
                bottom = 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.lg),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
        ) {
            item(key = "settings_title") {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // 1. Appearance
            item(key = "appearance") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_appearance)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val labelRes = when (mode) {
                                AppThemeMode.SYSTEM -> R.string.settings_theme_system
                                AppThemeMode.LIGHT -> R.string.settings_theme_light
                                AppThemeMode.DARK -> R.string.settings_theme_dark
                            }
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("settings_theme_${mode.storageKey}")
                            )
                        }
                    }
                }
            }

            // 2. Language
            item(key = "language") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_language)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            val labelRes = when (lang) {
                                AppLanguage.SYSTEM -> R.string.settings_lang_system
                                AppLanguage.ENGLISH -> R.string.settings_lang_english
                                AppLanguage.HINDI -> R.string.settings_lang_hindi
                            }
                            FilterChip(
                                selected = settings.appLanguage == lang,
                                onClick = { viewModel.setAppLanguage(lang) },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("settings_lang_${lang.tag}")
                            )
                        }
                    }
                }
            }

            // 3. Scanning
            item(key = "scanning") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_scanning)) {
                    Text(
                        text = stringResource(R.string.settings_page_limit_label, settings.scanPageLimit),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Slider(
                        value = settings.scanPageLimit.toFloat(),
                        onValueChange = { viewModel.setScanPageLimit(it.roundToInt()) },
                        valueRange = AppSettings.MIN_PAGE_LIMIT.toFloat()..AppSettings.MAX_PAGE_LIMIT.toFloat(),
                        steps = AppSettings.MAX_PAGE_LIMIT - AppSettings.MIN_PAGE_LIMIT - 1,
                        modifier = Modifier.testTag("settings_page_limit_slider")
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(ScanKaroSpacing.sm))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_gallery_import_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.settings_gallery_import_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = extended.textMuted
                            )
                        }
                        Switch(
                            checked = settings.allowGalleryImport,
                            onCheckedChange = { viewModel.setAllowGalleryImport(it) },
                            modifier = Modifier.testTag("settings_gallery_switch")
                        )
                    }

                    Spacer(Modifier.height(ScanKaroSpacing.md))
                    Text(
                        text = stringResource(R.string.settings_cleanup_mode_label),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilterChip(
                            selected = settings.scannerCleanupMode == ScannerCleanupMode.FULL,
                            onClick = { viewModel.setScannerCleanupMode(ScannerCleanupMode.FULL) },
                            label = { Text(stringResource(R.string.settings_cleanup_full)) },
                            modifier = Modifier.testTag("settings_cleanup_full")
                        )
                        FilterChip(
                            selected = settings.scannerCleanupMode == ScannerCleanupMode.BASE_WITH_FILTER,
                            onClick = { viewModel.setScannerCleanupMode(ScannerCleanupMode.BASE_WITH_FILTER) },
                            label = { Text(stringResource(R.string.settings_cleanup_base)) },
                            modifier = Modifier.testTag("settings_cleanup_base")
                        )
                    }
                }
            }

            // 4. OCR
            item(key = "ocr") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_ocr)) {
                    Text(
                        text = stringResource(R.string.settings_default_ocr_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.textMuted
                    )
                    Spacer(Modifier.height(ScanKaroSpacing.sm))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OcrLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.defaultOcrLanguage == lang,
                                onClick = { viewModel.setDefaultOcrLanguage(lang) },
                                label = { Text(lang.localizedLabel()) },
                                modifier = Modifier.testTag("settings_ocr_${lang.storageKey}")
                            )
                        }
                    }
                }
            }

            // 5. Storage (Real Byte Accounting + Clear Cache + Clear All History)
            item(key = "storage") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_storage)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_storage_docs_label, uiState.documentCount),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = formatByteSize(uiState.storageStats.documentsBytes),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_storage_cache_label),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = formatByteSize(uiState.storageStats.cacheBytes),
                            style = MaterialTheme.typography.titleSmall,
                            color = extended.textMuted
                        )
                    }

                    Spacer(Modifier.height(ScanKaroSpacing.md))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.clearCache() },
                            enabled = !uiState.isClearingStorage,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_clear_cache_button")
                        ) {
                            Icon(Icons.Default.CleaningServices, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_clear_cache_cta))
                        }

                        OutlinedButton(
                            onClick = { showClearHistoryDialog = true },
                            enabled = !uiState.isClearingStorage && uiState.documentCount > 0,
                            shape = MaterialTheme.shapes.small,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_clear_history_button")
                        ) {
                            Icon(Icons.Default.DeleteForever, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_clear_history_cta))
                        }
                    }
                }
            }

            // 6. Hidden Organization Mode (S9)
            item(key = "organization") {
                OutlinedCard(
                    border = BorderStroke(1.dp, extended.border),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (settings.organizationModeEnabled) {
                        Column(
                            modifier = Modifier.padding(ScanKaroSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VerifiedUser,
                                    contentDescription = null,
                                    tint = extended.success
                                )
                                Text(
                                    text = settings.organizationLabel.ifBlank {
                                        stringResource(R.string.org_mode_active_title)
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = stringResource(R.string.org_mode_active_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = extended.textMuted
                            )
                            if (settings.organizationSupportContact.isNotBlank()) {
                                Text(
                                    text = stringResource(
                                        R.string.org_support_contact,
                                        settings.organizationSupportContact
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.deactivateOrganizationMode() },
                                shape = MaterialTheme.shapes.small,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.testTag("org_deactivate_button")
                            ) {
                                Text(stringResource(R.string.org_deactivate_cta))
                            }
                        }
                    } else {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.org_activate_row_title)) },
                            supportingContent = { Text(stringResource(R.string.org_activate_row_sub)) },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Default.Business,
                                    contentDescription = null,
                                    tint = extended.textMuted
                                )
                            },
                            modifier = Modifier
                                .clickable {
                                    orgCodeError = false
                                    showOrgUnlockSheet = true
                                }
                                .testTag("settings_org_mode_row")
                        )
                    }
                }
            }

            // 7. About & On-Device Privacy (Single Version Source)
            item(key = "about") {
                SettingsSectionCard(title = stringResource(R.string.settings_section_about)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(Modifier.height(ScanKaroSpacing.sm))
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = extended.success,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.settings_privacy_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = extended.textMuted
                        )
                    }
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text(stringResource(R.string.settings_clear_history_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.settings_clear_history_confirm_body,
                        uiState.documentCount,
                        formatByteSize(uiState.storageStats.documentsBytes)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllHistory()
                        showClearHistoryDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("settings_confirm_clear_history")
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showOrgUnlockSheet) {
        OrganizationUnlockBottomSheet(
            deviceFingerprint = uiState.deviceFingerprint,
            showInvalidError = orgCodeError,
            onDismiss = { showOrgUnlockSheet = false },
            onSubmit = { code -> viewModel.submitOrganizationCode(code) }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val extended = ScanKaroTheme.extendedColors
    OutlinedCard(
        border = BorderStroke(1.dp, extended.border),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ScanKaroSpacing.lg)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(ScanKaroSpacing.md))
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OrganizationUnlockBottomSheet(
    deviceFingerprint: String,
    showInvalidError: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var accessCode by remember { mutableStateOf("") }
    val extended = ScanKaroTheme.extendedColors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
        ) {
            Text(
                text = stringResource(R.string.org_sheet_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.org_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = extended.textMuted
            )
            Text(
                text = stringResource(R.string.org_device_fingerprint, deviceFingerprint),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.org_code_label),
                    style = MaterialTheme.typography.labelMedium
                )
                OutlinedTextField(
                    value = accessCode,
                    onValueChange = { accessCode = it },
                    singleLine = true,
                    isError = showInvalidError,
                    placeholder = { Text(stringResource(R.string.org_code_placeholder)) },
                    supportingText = if (showInvalidError) {
                        { Text(stringResource(R.string.org_code_invalid)) }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("org_code_input")
                )
            }

            Button(
                onClick = { onSubmit(accessCode) },
                enabled = accessCode.trim().length >= 6,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("org_activate_submit")
            ) {
                Text(stringResource(R.string.org_activate_cta))
            }
            Spacer(Modifier.height(ScanKaroSpacing.md))
        }
    }
}
