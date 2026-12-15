package com.example.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.model.ScannerCleanupMode
import com.example.data.repository.AppSettings
import com.example.data.storage.DevicePdfManager
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import java.util.Locale
import kotlin.math.roundToInt

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTabContent(
    snackbarHostState: SnackbarHostState,
    onOpenMoreSettings: () -> Unit,
    onOpenDevicePdfs: () -> Unit,
    pendingOrgActivationCode: String? = null,
    onConsumeOrgActivationCode: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val ext = ScanKaroTheme.extendedColors
    val scopedStorageRestricted = remember { DevicePdfManager.isScopedStorageRestricted() }
    var hasFileAccess by remember { mutableStateOf(DevicePdfManager.hasAllFilesAccess(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasFileAccess = DevicePdfManager.hasAllFilesAccess(context)
        viewModel.refreshStorageStats()
    }

    var showScanSheet by remember { mutableStateOf(false) }
    var showManageDocsSheet by remember { mutableStateOf(false) }
    var showHelpSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showOrgCodeDialog by remember { mutableStateOf(false) }
    var orgCodeDraft by remember { mutableStateOf("") }

    LaunchedEffect(pendingOrgActivationCode) {
        if (pendingOrgActivationCode != null) {
            orgCodeDraft = pendingOrgActivationCode
            showOrgCodeDialog = true
            onConsumeOrgActivationCode()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
        viewModel.events.collect { event ->
            val msg = when (event) {
                is SettingsEvent.CacheCleared ->
                    context.getString(R.string.settings_cache_cleared_msg, formatReadableBytes(event.freedBytes))
                is SettingsEvent.HistoryCleared ->
                    context.getString(R.string.settings_history_cleared_msg, event.deletedCount, formatReadableBytes(event.freedBytes))
                is SettingsEvent.OrganizationActivated ->
                    context.getString(R.string.settings_org_activated_msg, event.orgLabel)
                SettingsEvent.OrganizationInvalidCode ->
                    context.getString(R.string.settings_org_invalid_code)
                SettingsEvent.OrganizationDeactivated ->
                    context.getString(R.string.settings_org_deactivated_msg)
                is SettingsEvent.BackupCreated ->
                    context.getString(R.string.backup_created_msg, event.result.fileName)
                is SettingsEvent.BackupRestored ->
                    if (event.skippedCount > 0 || event.replacedCount > 0) {
                        context.getString(
                            R.string.backup_restored_with_skips_msg,
                            event.documentCount,
                            event.replacedCount,
                            event.skippedCount
                        )
                    } else {
                        context.getString(R.string.backup_restored_msg, event.documentCount, event.folderCount)
                    }
                SettingsEvent.BackupWrongPassword ->
                    context.getString(R.string.backup_wrong_password_msg)
                SettingsEvent.BackupFailed ->
                    context.getString(R.string.backup_failed_msg)
                is SettingsEvent.PinRemovalBlockedByLockedDocs ->
                    context.getString(R.string.security_remove_pin_blocked_msg, event.lockedCount)
                SettingsEvent.PinRemoved ->
                    context.getString(R.string.security_pin_removed)
            }
            scope.launch { snackbarHostState.showSnackbar(msg) }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = ScanKaroSpacing.lg,
            end = ScanKaroSpacing.lg,
            top = ScanKaroSpacing.lg,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Offline Studio Profile Header (clean, zero cloud/VIP banners)
        item(key = "me_header") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(ext.badgeTealBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = null,
                            tint = ext.badgeTealFg,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(
                                R.string.me_offline_summary,
                                uiState.documentCount,
                                formatReadableBytes(uiState.storageStats.totalBytes)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted
                        )
                    }
                    if (uiState.settings.hasPinConfigured) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(ext.badgeTealBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = stringResource(R.string.cd_pin_active),
                                tint = ext.badgeTealFg,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Group Card 1: Scan | Manage Documents | More Settings
        item(key = "me_primary_group") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MeGroupRow(
                        icon = Icons.Default.DocumentScanner,
                        title = stringResource(R.string.me_row_scan),
                        subtitle = stringResource(R.string.me_row_scan_sub, uiState.settings.scanPageLimit),
                        onClick = { showScanSheet = true },
                        modifier = Modifier.testTag("me_row_scan")
                    )
                    HorizontalDivider(
                        color = ext.border.copy(alpha = 0.5f),
                        modifier = Modifier.padding(start = 56.dp, end = 16.dp)
                    )
                    MeGroupRow(
                        icon = Icons.Default.FolderOpen,
                        title = stringResource(R.string.me_row_manage_docs),
                        subtitle = formatReadableBytes(uiState.storageStats.documentsBytes),
                        onClick = { showManageDocsSheet = true },
                        modifier = Modifier.testTag("me_row_manage_docs")
                    )
                    HorizontalDivider(
                        color = ext.border.copy(alpha = 0.5f),
                        modifier = Modifier.padding(start = 56.dp, end = 16.dp)
                    )
                    MeGroupRow(
                        icon = Icons.Default.Security,
                        title = stringResource(R.string.settings_file_access_row),
                        subtitle = stringResource(
                            when {
                                scopedStorageRestricted -> R.string.file_access_status_scoped_storage
                                hasFileAccess -> R.string.file_access_status_granted
                                else -> R.string.file_access_status_not_granted
                            }
                        ),
                        onClick = onOpenDevicePdfs,
                        modifier = Modifier.testTag("me_row_file_access")
                    )
                    HorizontalDivider(
                        color = ext.border.copy(alpha = 0.5f),
                        modifier = Modifier.padding(start = 56.dp, end = 16.dp)
                    )
                    MeGroupRow(
                        icon = Icons.Default.Tune,
                        title = stringResource(R.string.me_row_more_settings),
                        subtitle = null,
                        onClick = onOpenMoreSettings,
                        modifier = Modifier.testTag("me_row_more_settings")
                    )
                }
            }
        }

        // Group Card 2: Recommend | Help | About & Organization
        item(key = "me_secondary_group") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MeGroupRow(
                        icon = Icons.Default.Share,
                        title = stringResource(R.string.me_row_recommend),
                        subtitle = null,
                        onClick = {
                            viewModel.beginExternalIntentFlow()
                            val shareText = context.getString(R.string.me_recommend_share_text)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(
                                Intent.createChooser(intent, context.getString(R.string.me_row_recommend))
                            )
                        },
                        modifier = Modifier.testTag("me_row_recommend")
                    )
                    HorizontalDivider(
                        color = ext.border.copy(alpha = 0.5f),
                        modifier = Modifier.padding(start = 56.dp, end = 16.dp)
                    )
                    MeGroupRow(
                        icon = Icons.AutoMirrored.Filled.HelpOutline,
                        title = stringResource(R.string.me_row_help),
                        subtitle = null,
                        onClick = { showHelpSheet = true },
                        modifier = Modifier.testTag("me_row_help")
                    )
                    HorizontalDivider(
                        color = ext.border.copy(alpha = 0.5f),
                        modifier = Modifier.padding(start = 56.dp, end = 16.dp)
                    )
                    MeGroupRow(
                        icon = Icons.Default.Info,
                        title = stringResource(R.string.me_row_about),
                        subtitle = "v${BuildConfig.VERSION_NAME}",
                        onClick = { showAboutSheet = true },
                        modifier = Modifier.testTag("me_row_about")
                    )
                }
            }
        }

        if (uiState.settings.organizationModeEnabled) {
            item(key = "me_org_active_card") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ext.badgeTealBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = ext.badgeTealFg,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = uiState.settings.organizationLabel.ifBlank {
                                    stringResource(R.string.settings_org_active_title)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_org_active_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.textMuted
                            )
                            if (uiState.settings.organizationSupportContact.isNotBlank()) {
                                Text(
                                    text = stringResource(
                                        R.string.settings_org_support_label,
                                        uiState.settings.organizationSupportContact
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.badgeTealFg,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .testTag("settings_org_support_contact")
                                )
                            }
                        }
                        TextButton(onClick = { viewModel.deactivateOrganizationMode() }) {
                            Text(stringResource(R.string.action_disable))
                        }
                    }
                }
            }
        }
    }

    if (showScanSheet) {
        ModalBottomSheet(
            onDismissRequest = { showScanSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = stringResource(R.string.me_row_scan),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_page_limit_title),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "${uiState.settings.scanPageLimit}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val pageLimitSliderCd = stringResource(R.string.a11y_page_limit_slider)
                    val pageLimitState = "${uiState.settings.scanPageLimit}"
                    Slider(
                        value = uiState.settings.scanPageLimit.toFloat(),
                        onValueChange = { viewModel.setScanPageLimit(it.roundToInt()) },
                        valueRange = AppSettings.MIN_PAGE_LIMIT.toFloat()..AppSettings.MAX_PAGE_LIMIT.toFloat(),
                        steps = AppSettings.MAX_PAGE_LIMIT - AppSettings.MIN_PAGE_LIMIT - 1,
                        modifier = Modifier.semantics {
                            contentDescription = pageLimitSliderCd
                            stateDescription = pageLimitState
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_allow_gallery_title),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_allow_gallery_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted
                        )
                    }
                    Switch(
                        checked = uiState.settings.allowGalleryImport,
                        onCheckedChange = viewModel::setAllowGalleryImport
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_cleanup_mode_title),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.settings_cleanup_full_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted
                        )
                    }
                    Switch(
                        checked = uiState.settings.scannerCleanupMode == ScannerCleanupMode.FULL,
                        onCheckedChange = { full ->
                            viewModel.setScannerCleanupMode(
                                if (full) ScannerCleanupMode.FULL else ScannerCleanupMode.BASE_WITH_FILTER
                            )
                        }
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showManageDocsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showManageDocsSheet = false },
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
                    text = stringResource(R.string.me_row_manage_docs),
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.clearCache()
                            showManageDocsSheet = false
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_clear_cache))
                    }
                    TextButton(
                        onClick = {
                            showManageDocsSheet = false
                            onOpenMoreSettings()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.me_row_more_settings))
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showHelpSheet) {
        ModalBottomSheet(
            onDismissRequest = { showHelpSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.me_row_help),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.help_tip_1),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.help_tip_2),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.help_tip_3),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.help_tip_4),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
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
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.about_offline_guarantee),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ext.textMuted
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ext.surfacePill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_version_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_version_label),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // UI-02: Explicit Organization Activation row with copyable 8-char device code (no hidden 7-tap gate).
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ext.surfacePill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_about_org_row")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_org_activation_row),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = uiState.deviceFingerprint,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(uiState.deviceFingerprint))
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.settings_org_device_code_copied)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("settings_copy_device_code_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.action_copy),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                showAboutSheet = false
                                showOrgCodeDialog = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_enter_org_code_btn")
                        ) {
                            Text(stringResource(R.string.settings_org_dialog_title))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    if (showOrgCodeDialog) {
        AlertDialog(
            onDismissRequest = { showOrgCodeDialog = false },
            title = { Text(stringResource(R.string.settings_org_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_org_dialog_subtitle, uiState.deviceFingerprint),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                    OutlinedTextField(
                        value = orgCodeDraft,
                        onValueChange = { orgCodeDraft = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.settings_org_code_hint)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_org_code_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.submitOrganizationCode(orgCodeDraft)
                        orgCodeDraft = ""
                        showOrgCodeDialog = false
                    },
                    enabled = orgCodeDraft.isNotBlank()
                ) {
                    Text(stringResource(R.string.action_activate))
                }
            },
            dismissButton = {
                TextButton(onClick = { showOrgCodeDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun MeGroupRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = ScanKaroTheme.extendedColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ext.textMuted,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted,
                modifier = Modifier.padding(end = 6.dp)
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

fun formatReadableBytes(bytes: Long): String = com.example.ui.common.formatByteSize(bytes)
