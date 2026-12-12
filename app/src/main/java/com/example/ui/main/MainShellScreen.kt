package com.example.ui.main

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.scanner.PlayServicesStatus
import com.example.scanner.ShareIntentHelper
import com.example.ui.common.BarcodeResultsBottomSheet
import com.example.ui.common.ConfirmDeleteDialog
import com.example.ui.common.CreateFolderDialog
import com.example.ui.common.IdCardCaptureSheet
import com.example.ui.common.MoveToFolderBottomSheet
import com.example.ui.common.QuickScanActionsSheet
import com.example.ui.home.HomeEvent
import com.example.ui.home.HomeMessageKey
import com.example.ui.home.HomeTabContent
import com.example.ui.home.HomeViewModel
import com.example.ui.library.LibraryTabContent
import com.example.ui.onboarding.OnboardingScreen
import com.example.ui.settings.SettingsTabContent
import kotlinx.coroutines.launch

enum class MainTab {
    HOME,
    LIBRARY,
    SETTINGS
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainShellScreen(
    onOpenDocument: (Long) -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    if (!uiState.settings.hasCompletedOnboarding) {
        OnboardingScreen(
            currentLanguage = uiState.settings.appLanguage,
            onSelectLanguage = { homeViewModel.setAppLanguage(it) },
            onComplete = { homeViewModel.completeOnboarding() }
        )
        return
    }

    var currentTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    var isLaunchingScanner by remember { mutableStateOf(false) }
    var showQuickActionsSheet by remember { mutableStateOf(false) }
    var showIdCardSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showMoveSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var scannerFallbackMessage by remember { mutableStateOf<String?>(null) }
    var playServicesErrorCode by remember { mutableStateOf<Int?>(null) }

    BackHandler(enabled = uiState.isSelectionMode || currentTab != MainTab.HOME) {
        if (uiState.isSelectionMode) {
            homeViewModel.clearSelection()
        } else {
            currentTab = MainTab.HOME
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            homeViewModel.importGalleryUris(uris)
        }
    }

    val barcodePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            homeViewModel.scanBarcodeFromUri(uri)
        }
    }

    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        isLaunchingScanner = false
        if (result.resultCode == Activity.RESULT_OK) {
            val payload = homeViewModel.scannerManager.parseActivityResult(result.data)
            if (payload != null) {
                homeViewModel.importScannedPayload(payload)
            } else {
                scannerFallbackMessage = context.getString(R.string.scanner_fallback_dialog_message)
            }
        }
    }

    fun launchDocumentScanner() {
        if (isLaunchingScanner || activity == null) return
        when (val psStatus = homeViewModel.checkPlayServices()) {
            PlayServicesStatus.Available -> {
                if (!homeViewModel.hasSufficientRamForScanner()) {
                    scannerFallbackMessage = context.getString(R.string.scanner_low_ram_message)
                    return
                }
                isLaunchingScanner = true
                scope.launch {
                    try {
                        val intentSender = homeViewModel.scannerManager.getStartScanIntentSender(
                            activity = activity,
                            allowGalleryImport = uiState.settings.allowGalleryImport,
                            pageLimit = uiState.settings.scanPageLimit,
                            cleanupMode = uiState.settings.scannerCleanupMode
                        )
                        scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                    } catch (_: Exception) {
                        isLaunchingScanner = false
                        scannerFallbackMessage = context.getString(R.string.scanner_fallback_dialog_message)
                    }
                }
            }

            is PlayServicesStatus.Unavailable -> {
                if (psStatus.isUserResolvable) {
                    playServicesErrorCode = psStatus.errorCode
                } else {
                    scannerFallbackMessage = context.getString(R.string.scanner_play_services_unavailable)
                }
            }
        }
    }

    fun launchGalleryImport() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    fun launchBarcodeScan() {
        barcodePhotoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    LaunchedEffect(Unit) {
        homeViewModel.events.collect { event ->
            when (event) {
                is HomeEvent.OpenDocument -> onOpenDocument(event.documentId)

                is HomeEvent.ShowUndoDelete -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.library_deleted_undo_msg, event.title),
                        actionLabel = context.getString(R.string.action_undo),
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        homeViewModel.undoSwipeDelete(event.documentId)
                    }
                }

                is HomeEvent.ExportReady -> {
                    val res = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.export_saved_toast, event.result.fileName),
                        actionLabel = context.getString(R.string.action_open),
                        duration = SnackbarDuration.Long
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        ShareIntentHelper.openExportedFile(context, event.result.shareUri, event.result.mimeType)
                    }
                }

                is HomeEvent.ShowMessage -> {
                    val msg = when (event.messageKey) {
                        HomeMessageKey.SCAN_IMPORTED -> context.getString(R.string.home_scan_saved)
                        HomeMessageKey.ID_CARD_CREATED -> context.getString(R.string.id_card_created_toast)
                        HomeMessageKey.SCAN_FAILED -> context.getString(R.string.home_scan_failed)
                        HomeMessageKey.DOCUMENTS_DELETED -> context.getString(R.string.home_deleted_message)
                        HomeMessageKey.DOCUMENTS_MOVED -> context.getString(R.string.home_moved_message)
                        HomeMessageKey.FOLDER_CREATED -> context.getString(R.string.home_folder_created, event.detail)
                        HomeMessageKey.NO_BARCODE_FOUND -> context.getString(R.string.barcode_none_found)
                        HomeMessageKey.EXPORT_FAILED -> context.getString(R.string.viewer_export_failed)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 720.dp
        val fabCd = stringResource(R.string.cd_scan_fab)

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(tabLabelRes(tab))) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (currentTab != MainTab.SETTINGS) {
                    // 60dp Camera FAB: Tap = New Scan, Long-press = Quick Actions Sheet
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shadowElevation = 6.dp,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .semantics {
                                contentDescription = fabCd
                                role = Role.Button
                            }
                            .combinedClickable(
                                onClick = { launchDocumentScanner() },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showQuickActionsSheet = true
                                }
                            )
                            .testTag("main_camera_fab")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(tabLabelRes(tab))) },
                                modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        MainTab.HOME -> HomeTabContent(
                            uiState = uiState,
                            onSearchQueryChange = homeViewModel::onSearchQueryChange,
                            onToggleTheme = homeViewModel::toggleLightDarkTheme,
                            onStartScan = { launchDocumentScanner() },
                            onImportPhotos = { launchGalleryImport() },
                            onOpenIdCard = { showIdCardSheet = true },
                            onScanBarcode = { launchBarcodeScan() },
                            onOpenDocument = onOpenDocument,
                            onToggleStar = homeViewModel::toggleStar,
                            onViewAllLibrary = { currentTab = MainTab.LIBRARY }
                        )

                        MainTab.LIBRARY -> LibraryTabContent(
                            uiState = uiState,
                            onSearchQueryChange = homeViewModel::onSearchQueryChange,
                            onSelectFilter = homeViewModel::onSelectFilter,
                            onSelectFolder = homeViewModel::onSelectFolder,
                            onSelectSort = homeViewModel::onSelectSort,
                            onRequestCreateFolder = { showCreateFolderDialog = true },
                            onOpenDocument = onOpenDocument,
                            onToggleSelect = homeViewModel::toggleSelection,
                            onClearSelection = homeViewModel::clearSelection,
                            onRequestMoveSelected = { showMoveSheet = true },
                            onRequestDeleteSelected = { showDeleteConfirm = true },
                            onExportSelected = homeViewModel::exportSelectedDocumentPdf,
                            onToggleStar = homeViewModel::toggleStar,
                            onSwipeDelete = homeViewModel::scheduleSwipeDelete
                        )

                        MainTab.SETTINGS -> SettingsTabContent(
                            snackbarHostState = snackbarHostState
                        )
                    }
                }
            }
        }
    }

    // FAB Long-Press Quick Actions Sheet
    if (showQuickActionsSheet) {
        QuickScanActionsSheet(
            allowGalleryImport = uiState.settings.allowGalleryImport,
            onDismiss = { showQuickActionsSheet = false },
            onImportPhotos = { launchGalleryImport() },
            onStartIdCard = { showIdCardSheet = true },
            onScanBarcode = { launchBarcodeScan() }
        )
    }

    // ID Card Two-Side Guided Sheet
    if (showIdCardSheet) {
        IdCardCaptureSheet(
            onDismiss = { showIdCardSheet = false },
            onCreateIdSheet = { front, back, title ->
                homeViewModel.createIdCardDocument(front, back, title)
            }
        )
    }

    // Barcode Results Sheet
    uiState.barcodeResults?.let { detections ->
        BarcodeResultsBottomSheet(
            detections = detections,
            onDismiss = homeViewModel::dismissBarcodeResults
        )
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onCreate = homeViewModel::createFolder
        )
    }

    if (showMoveSheet) {
        MoveToFolderBottomSheet(
            folders = uiState.folders,
            currentFolderId = uiState.selectedFolderId,
            onDismiss = { showMoveSheet = false },
            onSelectFolder = homeViewModel::moveSelectedDocumentsToFolder,
            onRequestCreateFolder = {
                showMoveSheet = false
                showCreateFolderDialog = true
            }
        )
    }

    if (showDeleteConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.dialog_delete_title),
            message = stringResource(R.string.dialog_delete_message, uiState.selectedDocumentIds.size),
            onDismiss = { showDeleteConfirm = false },
            onConfirm = homeViewModel::deleteSelectedDocuments
        )
    }

    scannerFallbackMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { scannerFallbackMessage = null },
            title = { Text(stringResource(R.string.scanner_fallback_dialog_title)) },
            text = { Text(msg) },
            confirmButton = {
                Button(
                    onClick = {
                        scannerFallbackMessage = null
                        launchGalleryImport()
                    }
                ) {
                    Text(stringResource(R.string.action_import_photos))
                }
            },
            dismissButton = {
                TextButton(onClick = { scannerFallbackMessage = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    playServicesErrorCode?.let { errorCode ->
        AlertDialog(
            onDismissRequest = { playServicesErrorCode = null },
            title = { Text(stringResource(R.string.scanner_play_services_title)) },
            text = { Text(stringResource(R.string.scanner_play_services_unavailable)) },
            confirmButton = {
                Button(
                    onClick = {
                        playServicesErrorCode = null
                        activity?.let { homeViewModel.scannerManager.showPlayServicesResolution(it, errorCode) }
                    }
                ) {
                    Text(stringResource(R.string.action_update_play_services))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        playServicesErrorCode = null
                        launchGalleryImport()
                    }
                ) {
                    Text(stringResource(R.string.action_import_photos))
                }
            }
        )
    }
}

private fun tabLabelRes(tab: MainTab): Int = when (tab) {
    MainTab.HOME -> R.string.nav_home
    MainTab.LIBRARY -> R.string.nav_library
    MainTab.SETTINGS -> R.string.nav_settings
}

private fun tabIcon(tab: MainTab, selected: Boolean) = when (tab) {
    MainTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    MainTab.LIBRARY -> if (selected) Icons.Filled.FolderCopy else Icons.Outlined.FolderCopy
    MainTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
}
