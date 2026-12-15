package com.example.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.AppLockGracePeriod
import com.example.data.model.AppThemeMode
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.data.security.AppPinVerifyResult
import com.example.data.security.BackupDuplicatePolicy
import com.example.data.security.BiometricHelper
import com.example.data.security.EncryptedBackupManager
import com.example.scanner.ShareIntentHelper
import com.example.ui.common.PinEntryDialog
import com.example.ui.common.PinSetupDialog
import com.example.ui.theme.ScanKaroTheme
import kotlinx.coroutines.launch

private sealed interface PendingSecurityAction {
    data object DisableAppLock : PendingSecurityAction
    data object ChangePin : PendingSecurityAction
    data object RemovePin : PendingSecurityAction
    data object ClearAllHistory : PendingSecurityAction
    data object CreateBackup : PendingSecurityAction
    data object RestoreBackup : PendingSecurityAction
    data class SetBiometric(val enabled: Boolean) : PendingSecurityAction
    data class SetGracePeriod(val period: AppLockGracePeriod) : PendingSecurityAction
    data object DisableScreenshotProtection : PendingSecurityAction
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreSettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = ScanKaroTheme.extendedColors
    val snackbarHostState = remember { SnackbarHostState() }
    val canUseBiometric = remember(context) { BiometricHelper.canAuthenticate(context) }

    BackHandler(onBack = onNavigateBack)

    var showShareExportSheet by remember { mutableStateOf(false) }
    var showSecuritySheet by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }
    var showCreateBackupDialog by remember { mutableStateOf(false) }
    var restoreBackupUri by remember { mutableStateOf<Uri?>(null) }
    var showPinSetupDialog by remember { mutableStateOf(false) }
    var pendingSecurityAction by remember { mutableStateOf<PendingSecurityAction?>(null) }
    var securityPinError by remember { mutableStateOf<String?>(null) }
    var securityLockoutSeconds by remember { mutableLongStateOf(0L) }
    var isVerifyingSecurityPin by remember { mutableStateOf(false) }
    var showFreeUpSpaceSheet by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var showOcrSheet by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showPermissionsSheet by remember { mutableStateOf(false) }
    var pinRemovalBlockedCount by remember { mutableStateOf<Int?>(null) }

    val restoreBackupPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.endExternalIntentFlow()
            restoreBackupUri = uri
        } else {
            viewModel.cancelExternalIntentFlow()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
        viewModel.events.collect { event ->
            when (event) {
                is SettingsEvent.CacheCleared -> scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.settings_cache_cleared_msg, formatReadableBytes(event.freedBytes))
                    )
                }
                is SettingsEvent.HistoryCleared -> scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(
                            R.string.settings_history_cleared_msg,
                            event.deletedCount,
                            formatReadableBytes(event.freedBytes)
                        )
                    )
                }
                is SettingsEvent.OrganizationActivated -> scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.settings_org_activated_msg, event.orgLabel)
                    )
                }
                SettingsEvent.OrganizationInvalidCode -> scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.settings_org_invalid_code))
                }
                SettingsEvent.OrganizationDeactivated -> scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.settings_org_deactivated_msg))
                }
                is SettingsEvent.BackupCreated -> scope.launch {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.backup_created_msg, event.result.fileName),
                        actionLabel = context.getString(R.string.action_share),
                        duration = SnackbarDuration.Long
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        viewModel.beginExternalIntentFlow()
                        ShareIntentHelper.shareFileSystemChooser(
                            context = context,
                            uri = event.result.shareUri,
                            mimeType = event.result.mimeType,
                            title = event.result.fileName,
                            chooserTitle = context.getString(R.string.action_share)
                        )
                    }
                }
                is SettingsEvent.BackupRestored -> scope.launch {
                    val msg = if (event.skippedCount > 0 || event.replacedCount > 0) {
                        context.getString(
                            R.string.backup_restored_with_skips_msg,
                            event.documentCount,
                            event.replacedCount,
                            event.skippedCount
                        )
                    } else {
                        context.getString(R.string.backup_restored_msg, event.documentCount, event.folderCount)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
                SettingsEvent.BackupWrongPassword -> scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.backup_wrong_password_msg))
                }
                SettingsEvent.BackupFailed -> scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.backup_failed_msg))
                }
                is SettingsEvent.PinRemovalBlockedByLockedDocs -> {
                    pinRemovalBlockedCount = event.lockedCount
                }
                SettingsEvent.PinRemoved -> scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.security_pin_removed))
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.me_row_more_settings),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("more_settings_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_navigate_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (uiState.isBackupBusy || uiState.isClearingStorage) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                item(key = "ms_list") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                    ) {
                        MoreSettingsRow(
                            title = stringResource(R.string.more_share_export),
                            trailingText = if (uiState.settings.defaultPdfQuality == PdfQuality.HIGH) {
                                stringResource(R.string.export_quality_high)
                            } else {
                                stringResource(R.string.export_quality_standard)
                            },
                            onClick = { showShareExportSheet = true },
                            modifier = Modifier.testTag("more_row_share_export")
                        )
                        HorizontalDivider(color = ext.border.copy(alpha = 0.45f))

                        MoreSettingsRow(
                            title = stringResource(R.string.more_security),
                            trailingText = if (uiState.settings.hasPinConfigured) {
                                stringResource(R.string.security_pin_on)
                            } else {
                                stringResource(R.string.security_pin_off)
                            },
                            onClick = { showSecuritySheet = true },
                            modifier = Modifier.testTag("more_row_security")
                        )
                        HorizontalDivider(color = ext.border.copy(alpha = 0.45f))

                        MoreSettingsRow(
                            title = stringResource(R.string.more_encrypted_backup),
                            trailingText = ".scankaro",
                            onClick = { showBackupSheet = true },
                            modifier = Modifier.testTag("more_row_encrypted_backup")
                        )
                        HorizontalDivider(color = ext.border.copy(alpha = 0.45f))

                        MoreSettingsRow(
                            title = stringResource(R.string.more_free_up_space),
                            trailingText = formatReadableBytes(uiState.storageStats.totalBytes),
                            onClick = { showFreeUpSpaceSheet = true },
                            modifier = Modifier.testTag("more_row_free_space")
                        )
                        HorizontalDivider(color = ext.border.copy(alpha = 0.45f))

                        MoreSettingsRow(
                            title = stringResource(R.string.tool_extract_text),
                            trailingText = when (uiState.settings.defaultOcrLanguage) {
                                OcrLanguage.AUTO -> stringResource(R.string.ocr_lang_auto)
                                OcrLanguage.ENGLISH -> stringResource(R.string.ocr_lang_english)
                                OcrLanguage.HINDI -> stringResource(R.string.ocr_lang_hindi)
                            },
                            onClick = { showOcrSheet = true },
                            modifier = Modifier.testTag("more_row_extract_text")
                        )
                        HorizontalDivider(color = ext.border.copy(alpha = 0.45f))

                        MoreSettingsRow(
                            title = stringResource(R.string.more_appearance_language),
                            trailingText = when (uiState.settings.themeMode) {
                                AppThemeMode.DARK -> stringResource(R.string.theme_dark)
                                AppThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                AppThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                            },
                            onClick = { showAppearanceSheet = true },
                            modifier = Modifier.testTag("more_row_appearance")
                        )
                        HorizontalDivider(color = ext.border.copy(alpha = 0.45f))

                        MoreSettingsRow(
                            title = stringResource(R.string.more_permission_manager),
                            trailingText = null,
                            onClick = { showPermissionsSheet = true },
                            modifier = Modifier.testTag("more_row_permissions")
                        )
                    }
                }
            }
        }
    }

    if (showShareExportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showShareExportSheet = false },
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
                    text = stringResource(R.string.more_share_export),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.export_searchable_pdf_title),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = stringResource(R.string.export_searchable_pdf_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted
                        )
                    }
                    Switch(
                        checked = uiState.settings.defaultSearchablePdf,
                        onCheckedChange = viewModel::setDefaultSearchablePdf
                    )
                }

                Text(
                    text = stringResource(R.string.export_quality_label),
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.textMuted
                )
                PdfQuality.entries.forEach { quality ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setDefaultPdfQuality(quality) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = uiState.settings.defaultPdfQuality == quality,
                            onClick = { viewModel.setDefaultPdfQuality(quality) }
                        )
                        Text(
                            text = if (quality == PdfQuality.HIGH) {
                                stringResource(R.string.export_quality_high)
                            } else {
                                stringResource(R.string.export_quality_standard)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                HorizontalDivider(color = ext.border.copy(alpha = 0.45f))
                Text(
                    text = stringResource(R.string.export_page_size_label),
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.textMuted
                )
                PdfPageSizeMode.entries.forEach { sizeMode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setDefaultPdfPageSizeMode(sizeMode) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = uiState.settings.defaultPdfPageSizeMode == sizeMode,
                            onClick = { viewModel.setDefaultPdfPageSizeMode(sizeMode) }
                        )
                        Text(
                            text = if (sizeMode == PdfPageSizeMode.FIT_IMAGE) {
                                stringResource(R.string.export_page_size_fit)
                            } else {
                                stringResource(R.string.export_page_size_a4)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showSecuritySheet) {
        ModalBottomSheet(
            onDismissRequest = { showSecuritySheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.more_security),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.security_pin_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )

                // Standalone Screenshot Protection toggle (V7-MED-07)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.security_screenshot_protection_title),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = stringResource(R.string.security_screenshot_protection_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted
                        )
                    }
                    Switch(
                        checked = uiState.settings.screenshotProtectionEnabled || uiState.settings.appLockEnabled,
                        onCheckedChange = { enable ->
                            if (enable) {
                                viewModel.setScreenshotProtectionEnabled(true)
                            } else if (uiState.settings.hasPinConfigured) {
                                securityPinError = null
                                pendingSecurityAction = PendingSecurityAction.DisableScreenshotProtection
                            } else {
                                viewModel.setScreenshotProtectionEnabled(false)
                            }
                        },
                        enabled = !uiState.settings.appLockEnabled,
                        modifier = Modifier.testTag("security_screenshot_switch")
                    )
                }

                if (uiState.settings.hasPinConfigured) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.security_app_lock_title),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = stringResource(R.string.security_app_lock_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.textMuted
                            )
                        }
                        Switch(
                            checked = uiState.settings.appLockEnabled,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    viewModel.setAppLockEnabled(true)
                                } else {
                                    securityPinError = null
                                    pendingSecurityAction = PendingSecurityAction.DisableAppLock
                                }
                            },
                            modifier = Modifier.testTag("security_app_lock_switch")
                        )
                    }

                    if (canUseBiometric) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.security_biometric_title),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = stringResource(R.string.security_biometric_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.textMuted
                                )
                            }
                            Switch(
                                checked = uiState.settings.biometricUnlockEnabled,
                                onCheckedChange = { enable ->
                                    securityPinError = null
                                    pendingSecurityAction = PendingSecurityAction.SetBiometric(enable)
                                },
                                modifier = Modifier.testTag("security_biometric_switch")
                            )
                        }
                    }

                    if (uiState.settings.appLockEnabled) {
                        HorizontalDivider(color = ext.border.copy(alpha = 0.45f))
                        Text(
                            text = stringResource(R.string.security_grace_period_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = ext.textMuted
                        )
                        AppLockGracePeriod.entries.forEach { period ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (uiState.settings.appLockGracePeriod != period) {
                                            securityPinError = null
                                            pendingSecurityAction = PendingSecurityAction.SetGracePeriod(period)
                                        }
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = uiState.settings.appLockGracePeriod == period,
                                    onClick = {
                                        if (uiState.settings.appLockGracePeriod != period) {
                                            securityPinError = null
                                            pendingSecurityAction = PendingSecurityAction.SetGracePeriod(period)
                                        }
                                    }
                                )
                                Text(
                                    text = stringResource(
                                        when (period) {
                                            AppLockGracePeriod.IMMEDIATE -> R.string.grace_period_immediate
                                            AppLockGracePeriod.SECONDS_30 -> R.string.grace_period_30s
                                            AppLockGracePeriod.MINUTE_1 -> R.string.grace_period_1m
                                            AppLockGracePeriod.MINUTES_5 -> R.string.grace_period_5m
                                        }
                                    ),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                showSecuritySheet = false
                                securityPinError = null
                                pendingSecurityAction = PendingSecurityAction.ChangePin
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.security_change_pin))
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val lockedCount = viewModel.getLockedDocumentCountLive()
                                    if (lockedCount > 0) {
                                        showSecuritySheet = false
                                        pinRemovalBlockedCount = lockedCount
                                    } else {
                                        showSecuritySheet = false
                                        securityPinError = null
                                        pendingSecurityAction = PendingSecurityAction.RemovePin
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.security_remove_pin),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            showSecuritySheet = false
                            showPinSetupDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("security_set_pin_btn")
                    ) {
                        Text(stringResource(R.string.security_set_pin))
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showBackupSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBackupSheet = false },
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
                    text = stringResource(R.string.more_encrypted_backup),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.backup_sheet_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
                Button(
                    onClick = {
                        showBackupSheet = false
                        if (uiState.settings.hasPinConfigured) {
                            securityPinError = null
                            pendingSecurityAction = PendingSecurityAction.CreateBackup
                        } else {
                            showCreateBackupDialog = true
                        }
                    },
                    enabled = !uiState.isBackupBusy && uiState.documentCount > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_create_btn")
                ) {
                    Text(stringResource(R.string.backup_create_cta))
                }
                OutlinedButton(
                    onClick = {
                        showBackupSheet = false
                        if (uiState.settings.hasPinConfigured) {
                            securityPinError = null
                            pendingSecurityAction = PendingSecurityAction.RestoreBackup
                        } else {
                            viewModel.beginExternalIntentFlow()
                            restoreBackupPicker.launch(arrayOf("*/*"))
                        }
                    },
                    enabled = !uiState.isBackupBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_restore_btn")
                ) {
                    Text(stringResource(R.string.backup_restore_cta))
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showCreateBackupDialog) {
        var password by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var showPassword by remember { mutableStateOf(false) }
        val tooShort = password.isNotEmpty() && password.length < EncryptedBackupManager.MIN_PASSWORD_LENGTH
        val mismatch = confirm.isNotEmpty() && confirm != password
        val valid = password.length >= EncryptedBackupManager.MIN_PASSWORD_LENGTH && password == confirm
        AlertDialog(
            onDismissRequest = { showCreateBackupDialog = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.backup_create_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.backup_create_dialog_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.backup_password_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_password_visibility)
                                )
                            }
                        },
                        supportingText = if (tooShort) {
                            { Text(stringResource(R.string.backup_password_min_error, EncryptedBackupManager.MIN_PASSWORD_LENGTH)) }
                        } else null,
                        isError = tooShort,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = { Text(stringResource(R.string.backup_confirm_password_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        supportingText = if (mismatch) {
                            { Text(stringResource(R.string.backup_password_mismatch_error)) }
                        } else null,
                        isError = mismatch,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCreateBackupDialog = false
                        viewModel.createEncryptedBackup(password)
                    },
                    enabled = valid
                ) {
                    Text(stringResource(R.string.backup_create_cta))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateBackupDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    restoreBackupUri?.let { uri ->
        var password by remember(uri) { mutableStateOf("") }
        var showPassword by remember(uri) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { restoreBackupUri = null },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.backup_restore_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.backup_restore_dialog_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.backup_password_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_password_visibility)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        restoreBackupUri = null
                        viewModel.restoreEncryptedBackup(uri, password)
                    },
                    enabled = password.isNotBlank()
                ) {
                    Text(stringResource(R.string.backup_restore_cta))
                }
            },
            dismissButton = {
                TextButton(onClick = { restoreBackupUri = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // SEC-03 & BKUP-02: Require PIN setup when restoring locked docs onto a PIN-less device,
    // then let user choose Skip, Replace, or Keep Both when repeat restore detects duplicates.
    uiState.pendingBackupRestore?.let { pending ->
        if (pending.requiresPinSetupForLockedDocs) {
            var showPinCreator by remember(pending.sourceUri) { mutableStateOf(false) }
            if (showPinCreator) {
                PinSetupDialog(
                    onDismiss = {
                        showPinCreator = false
                        viewModel.dismissPendingBackupRestore()
                    },
                    onPinCreated = { pin ->
                        viewModel.confirmPinAndContinueBackupRestore(pin) { ok ->
                            if (ok) {
                                showPinCreator = false
                                scope.launch {
                                    snackbarHostState.showSnackbar(context.getString(R.string.security_pin_saved))
                                }
                            }
                        }
                    }
                )
            } else {
                AlertDialog(
                    onDismissRequest = viewModel::dismissPendingBackupRestore,
                    title = { Text(stringResource(R.string.backup_locked_pin_required_title)) },
                    text = {
                        Text(
                            text = stringResource(
                                R.string.backup_locked_pin_required_msg,
                                pending.summary.lockedDocumentCount
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ext.textMuted
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = { showPinCreator = true },
                            modifier = Modifier.testTag("backup_locked_set_pin_btn")
                        ) {
                            Text(stringResource(R.string.security_set_pin))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = viewModel::dismissPendingBackupRestore) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                )
            }
        } else {
            AlertDialog(
                onDismissRequest = viewModel::dismissPendingBackupRestore,
                title = { Text(stringResource(R.string.backup_conflict_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(
                                R.string.backup_conflict_message,
                                pending.summary.duplicateCount,
                                pending.summary.totalDocuments
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ext.textMuted
                        )
                        Button(
                            onClick = { viewModel.confirmBackupRestore(BackupDuplicatePolicy.SKIP) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_conflict_skip_btn")
                        ) {
                            Text(stringResource(R.string.backup_policy_skip))
                        }
                        OutlinedButton(
                            onClick = { viewModel.confirmBackupRestore(BackupDuplicatePolicy.REPLACE) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_conflict_replace_btn")
                        ) {
                            Text(stringResource(R.string.backup_policy_replace))
                        }
                        OutlinedButton(
                            onClick = { viewModel.confirmBackupRestore(BackupDuplicatePolicy.KEEP_BOTH) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_conflict_keep_both_btn")
                        ) {
                            Text(stringResource(R.string.backup_policy_keep_both))
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = viewModel::dismissPendingBackupRestore) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }
    }

    pendingSecurityAction?.let { action ->
        LaunchedEffect(action) {
            securityLockoutSeconds = viewModel.remainingLockoutSeconds()
        }

        fun executeVerifiedAction() {
            pendingSecurityAction = null
            securityPinError = null
            securityLockoutSeconds = 0L
            when (action) {
                PendingSecurityAction.DisableAppLock -> {
                    viewModel.setAppLockEnabled(false)
                }
                PendingSecurityAction.ChangePin -> {
                    showPinSetupDialog = true
                }
                PendingSecurityAction.RemovePin -> {
                    viewModel.removePin()
                    showSecuritySheet = false
                }
                PendingSecurityAction.ClearAllHistory -> {
                    showClearHistoryConfirm = true
                }
                PendingSecurityAction.CreateBackup -> {
                    showCreateBackupDialog = true
                }
                PendingSecurityAction.RestoreBackup -> {
                    viewModel.beginExternalIntentFlow()
                    restoreBackupPicker.launch(arrayOf("*/*"))
                }
                is PendingSecurityAction.SetBiometric -> {
                    viewModel.setBiometricUnlockEnabled(action.enabled)
                }
                is PendingSecurityAction.SetGracePeriod -> {
                    viewModel.setAppLockGracePeriod(action.period)
                }
                PendingSecurityAction.DisableScreenshotProtection -> {
                    viewModel.setScreenshotProtectionEnabled(false)
                }
            }
        }

        val biometricClick: (() -> Unit)? = if (uiState.settings.biometricUnlockEnabled && canUseBiometric) {
            {
                scope.launch {
                    val remaining = viewModel.remainingLockoutSeconds()
                    if (remaining > 0L) {
                        securityLockoutSeconds = remaining
                        securityPinError = context.getString(R.string.pin_lockout_error, remaining)
                        return@launch
                    }
                    val activity = BiometricHelper.findFragmentActivity(context)
                    if (activity != null) {
                        BiometricHelper.authenticate(
                            activity = activity,
                            title = context.getString(R.string.security_verify_pin_title),
                            subtitle = context.getString(R.string.security_verify_pin_subtitle),
                            negativeButtonText = context.getString(R.string.biometric_use_pin),
                            onSuccess = {
                                scope.launch {
                                    if (viewModel.onBiometricUnlockVerified()) {
                                        executeVerifiedAction()
                                    } else {
                                        val rem = viewModel.remainingLockoutSeconds()
                                        securityLockoutSeconds = rem
                                        securityPinError = context.getString(R.string.pin_lockout_error, rem)
                                    }
                                }
                            },
                            onError = { err -> securityPinError = err }
                        )
                    }
                }
            }
        } else {
            null
        }

        PinEntryDialog(
            title = stringResource(R.string.security_verify_pin_title),
            subtitle = stringResource(R.string.security_verify_pin_subtitle),
            expectedPinLength = uiState.settings.pinLength,
            allowDismiss = true,
            errorMessage = securityPinError,
            lockoutRemainingSeconds = securityLockoutSeconds,
            isVerifying = isVerifyingSecurityPin,
            onLockoutExpired = {
                securityLockoutSeconds = 0L
                securityPinError = null
            },
            onBiometricClick = biometricClick,
            onDismiss = {
                pendingSecurityAction = null
                securityPinError = null
                securityLockoutSeconds = 0L
            },
            onSubmitPin = { enteredPin ->
                if (isVerifyingSecurityPin) return@PinEntryDialog
                scope.launch {
                    isVerifyingSecurityPin = true
                    try {
                        when (val result = viewModel.verifyCurrentPinWithLockout(enteredPin)) {
                            AppPinVerifyResult.Success -> executeVerifiedAction()
                            is AppPinVerifyResult.Incorrect -> {
                                securityLockoutSeconds = 0L
                                securityPinError = context.getString(R.string.pin_wrong_error)
                            }
                            is AppPinVerifyResult.LockedOut -> {
                                securityLockoutSeconds = result.remainingSeconds
                                securityPinError = context.getString(
                                    R.string.pin_lockout_error,
                                    result.remainingSeconds
                                )
                            }
                            AppPinVerifyResult.KeystoreCorrupted -> {
                                securityLockoutSeconds = 0L
                                securityPinError = context.getString(R.string.security_keystore_corrupted_error)
                            }
                        }
                    } finally {
                        isVerifyingSecurityPin = false
                    }
                }
            }
        )
    }

    if (showPinSetupDialog) {
        PinSetupDialog(
            onDismiss = { showPinSetupDialog = false },
            onPinCreated = { pin ->
                viewModel.setPin(pin) { ok ->
                    if (ok) {
                        showPinSetupDialog = false
                        scope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.security_pin_saved))
                        }
                    }
                }
            }
        )
    }

    if (showFreeUpSpaceSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFreeUpSpaceSheet = false },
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
                    text = stringResource(R.string.more_free_up_space),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(
                        R.string.settings_storage_detail,
                        formatReadableBytes(uiState.storageStats.documentsBytes),
                        formatReadableBytes(uiState.storageStats.cacheBytes)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ext.textMuted
                )
                Button(
                    onClick = {
                        viewModel.clearCache()
                        showFreeUpSpaceSheet = false
                    },
                    enabled = !uiState.isClearingStorage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("free_space_clear_cache_btn")
                ) {
                    Text(stringResource(R.string.settings_clear_cache))
                }
                Button(
                    onClick = {
                        showFreeUpSpaceSheet = false
                        // V7-MED-06: Query live locked state before deciding whether PIN is required
                        scope.launch {
                            val hasLocked = viewModel.hasLockedDocumentsLive()
                            if (uiState.settings.hasPinConfigured && (hasLocked || uiState.settings.appLockEnabled)) {
                                securityPinError = null
                                pendingSecurityAction = PendingSecurityAction.ClearAllHistory
                            } else {
                                showClearHistoryConfirm = true
                            }
                        }
                    },
                    enabled = !uiState.isClearingStorage && uiState.documentCount > 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("free_space_clear_history_btn")
                ) {
                    Text(stringResource(R.string.settings_clear_history))
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    pinRemovalBlockedCount?.let { count ->
        AlertDialog(
            onDismissRequest = { pinRemovalBlockedCount = null },
            title = { Text(stringResource(R.string.security_remove_pin_blocked_title)) },
            text = { Text(stringResource(R.string.security_remove_pin_blocked_msg, count)) },
            confirmButton = {
                Button(onClick = { pinRemovalBlockedCount = null }) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        )
    }

    if (showClearHistoryConfirm) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            title = { Text(stringResource(R.string.settings_clear_history_confirm_title)) },
            text = { Text(stringResource(R.string.settings_clear_history_confirm_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryConfirm = false
                        viewModel.clearAllHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_delete_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showOcrSheet) {
        ModalBottomSheet(
            onDismissRequest = { showOcrSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_ocr_language_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                OcrLanguage.entries.forEach { lang ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.setDefaultOcrLanguage(lang)
                                showOcrSheet = false
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = uiState.settings.defaultOcrLanguage == lang,
                            onClick = {
                                viewModel.setDefaultOcrLanguage(lang)
                                showOcrSheet = false
                            }
                        )
                        Text(
                            text = when (lang) {
                                OcrLanguage.AUTO -> stringResource(R.string.ocr_lang_auto)
                                OcrLanguage.ENGLISH -> stringResource(R.string.ocr_lang_english)
                                OcrLanguage.HINDI -> stringResource(R.string.ocr_lang_hindi)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showAppearanceSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAppearanceSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.more_appearance_language),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.settings_theme_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.textMuted
                )
                AppThemeMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setThemeMode(mode) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = uiState.settings.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) }
                        )
                        Text(
                            text = when (mode) {
                                AppThemeMode.DARK -> stringResource(R.string.theme_dark)
                                AppThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                AppThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = stringResource(R.string.settings_app_language_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = ext.textMuted
                )
                AppLanguage.entries.forEach { lang ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setAppLanguage(lang) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = uiState.settings.appLanguage == lang,
                            onClick = { viewModel.setAppLanguage(lang) }
                        )
                        Text(
                            text = when (lang) {
                                AppLanguage.SYSTEM -> stringResource(R.string.language_system)
                                AppLanguage.ENGLISH -> stringResource(R.string.language_english)
                                AppLanguage.HINDI -> stringResource(R.string.language_hindi)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showPermissionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPermissionsSheet = false },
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
                    text = stringResource(R.string.more_permission_manager),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.permissions_privacy_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ext.textMuted
                )
                Button(
                    onClick = {
                        showPermissionsSheet = false
                        viewModel.beginExternalIntentFlow()
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        context.startActivity(intent)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.permissions_open_app_info))
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun MoreSettingsRow(
    title: String,
    trailingText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = ScanKaroTheme.extendedColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = ext.textMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}
