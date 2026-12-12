package com.example.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.common.ConfirmDeleteDialog
import com.example.ui.common.CreateFolderDialog
import com.example.ui.common.ManageTagsDialog
import com.example.ui.common.MoveToFolderBottomSheet
import com.example.ui.common.RenameDocumentDialog
import com.example.ui.common.localizedName
import com.example.ui.home.findActivity
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    onNavigateBack: () -> Unit,
    viewModel: DocumentViewerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val details = uiState.documentDetails
    val pages = details?.orderedPages.orEmpty()
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })

    var showMoreMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showTagsDialog by remember { mutableStateOf(false) }
    var showMoveSheet by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showDeleteDocDialog by remember { mutableStateOf(false) }
    var showDeletePageDialog by remember { mutableStateOf(false) }
    var showOcrSheet by remember { mutableStateOf(false) }
    var showReorderSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }

    val shareActionLabel = stringResource(R.string.action_share)
    val exportFailedMsg = stringResource(R.string.viewer_pdf_export_failed)
    val shareFailedMsg = stringResource(R.string.viewer_share_failed)
    val rotateFailedMsg = stringResource(R.string.viewer_rotate_failed)
    val copiedMsg = stringResource(R.string.ocr_copied)

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                DocumentViewerEvent.DocumentDeleted -> onNavigateBack()
                is DocumentViewerEvent.PdfExported -> {
                    val message = if (event.result.savedToDownloads) {
                        context.getString(R.string.viewer_pdf_exported_downloads, event.result.fileName)
                    } else {
                        context.getString(R.string.viewer_pdf_exported_private, event.result.fileName)
                    }
                    val snackbarResult = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = shareActionLabel,
                        duration = SnackbarDuration.Long
                    )
                    if (snackbarResult == SnackbarResult.ActionPerformed) {
                        launchShareIntent(
                            context = context,
                            uri = event.result.shareUri,
                            mimeType = "application/pdf",
                            title = event.result.fileName
                        )
                    }
                }

                DocumentViewerEvent.PdfExportFailed -> {
                    snackbarHostState.showSnackbar(exportFailedMsg)
                }

                is DocumentViewerEvent.ShareFile -> {
                    launchShareIntent(
                        context = context,
                        uri = event.uri,
                        mimeType = event.mimeType,
                        title = event.title
                    )
                }

                DocumentViewerEvent.ShareFailed -> {
                    snackbarHostState.showSnackbar(shareFailedMsg)
                }

                DocumentViewerEvent.RotateFailed -> {
                    snackbarHostState.showSnackbar(rotateFailedMsg)
                }
            }
        }
    }

    val currentPageIndex = pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val currentPage = pages.getOrNull(currentPageIndex)

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("viewer_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.viewer_back_cd)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = details?.document?.title ?: "",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (pages.isNotEmpty()) {
                            val folderLabel = details?.folder?.localizedName()
                            val pageText = stringResource(
                                R.string.viewer_page_indicator,
                                currentPageIndex + 1,
                                pages.size
                            )
                            Text(
                                text = if (folderLabel != null) "$folderLabel • $pageText" else pageText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showRenameDialog = true },
                        modifier = Modifier.testTag("viewer_rename_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.viewer_action_rename)
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.testTag("viewer_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.viewer_more_options_cd)
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.viewer_action_rename)) },
                                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    showRenameDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.viewer_action_tags)) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showTagsDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.viewer_action_move)) },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.DriveFileMove,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showMoveSheet = true
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.viewer_action_delete_doc),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteForever,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showDeleteDocDialog = true
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            ViewerActionButton(
                                icon = Icons.AutoMirrored.Filled.RotateRight,
                                label = stringResource(R.string.viewer_action_rotate),
                                enabled = currentPage != null && !uiState.isProcessing,
                                testTag = "viewer_action_rotate",
                                onClick = { currentPage?.let { viewModel.rotatePage(it.id) } }
                            )
                        }
                        item {
                            ViewerActionButton(
                                icon = Icons.Default.SwapVert,
                                label = stringResource(R.string.viewer_action_reorder),
                                enabled = pages.size > 1 && !uiState.isProcessing,
                                testTag = "viewer_action_reorder",
                                onClick = { showReorderSheet = true }
                            )
                        }
                        item {
                            ViewerActionButton(
                                icon = Icons.Default.DocumentScanner,
                                label = stringResource(R.string.viewer_action_ocr),
                                highlighted = true,
                                enabled = currentPage != null && !uiState.isProcessing,
                                testTag = "viewer_action_ocr",
                                onClick = {
                                    showOcrSheet = true
                                    viewModel.openOcrForPage(currentPageIndex)
                                }
                            )
                        }
                        item {
                            ViewerActionButton(
                                icon = Icons.Default.Download,
                                label = stringResource(R.string.viewer_action_export_pdf),
                                enabled = pages.isNotEmpty() && !uiState.isProcessing,
                                testTag = "viewer_action_export_pdf",
                                onClick = { viewModel.exportPdf(activity) }
                            )
                        }
                        item {
                            ViewerActionButton(
                                icon = Icons.Default.Share,
                                label = stringResource(R.string.viewer_action_share),
                                enabled = pages.isNotEmpty() && !uiState.isProcessing,
                                testTag = "viewer_action_share",
                                onClick = { showShareSheet = true }
                            )
                        }
                        item {
                            ViewerActionButton(
                                icon = Icons.Default.DeleteOutline,
                                label = stringResource(R.string.viewer_action_delete_page),
                                destructive = true,
                                enabled = currentPage != null && !uiState.isProcessing,
                                testTag = "viewer_action_delete_page",
                                onClick = { showDeletePageDialog = true }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isProcessing) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            // Optional tag ribbon
            val tags = details?.document?.tagList().orEmpty()
            if (tags.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(tags) { tag ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.clickable { showTagsDialog = true }
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Paged image carousel
            if (pages.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    HorizontalPager(
                        state = pagerState,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                        pageSpacing = 14.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("viewer_page_carousel")
                    ) { pageIdx ->
                        val page = pages[pageIdx]
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = 4.dp,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(File(page.imagePath))
                                    .memoryCacheKey("${page.imagePath}_${page.updatedAt}_${uiState.imageCacheVersion}")
                                    .diskCacheKey("${page.imagePath}_${page.updatedAt}_${uiState.imageCacheVersion}")
                                    .crossfade(true)
                                    .build(),
                                contentDescription = stringResource(
                                    R.string.viewer_page_image_cd,
                                    pageIdx + 1
                                ),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp)
                            )
                        }
                    }

                    // Page indicator pill
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.viewer_page_indicator,
                                currentPageIndex + 1,
                                pages.size
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }

    if (showRenameDialog && details != null) {
        RenameDocumentDialog(
            currentTitle = details.document.title,
            onDismiss = { showRenameDialog = false },
            onSave = viewModel::renameDocument
        )
    }

    if (showTagsDialog && details != null) {
        ManageTagsDialog(
            initialTags = details.document.tagList(),
            onDismiss = { showTagsDialog = false },
            onSave = viewModel::updateTags
        )
    }

    if (showMoveSheet && details != null) {
        MoveToFolderBottomSheet(
            folders = uiState.folders,
            currentFolderId = details.document.folderId,
            onDismiss = { showMoveSheet = false },
            onSelectFolder = viewModel::moveToFolder,
            onRequestCreateFolder = {
                showMoveSheet = false
                showCreateFolderDialog = true
            }
        )
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onCreate = viewModel::createFolderAndMove
        )
    }

    if (showDeleteDocDialog) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.dialog_delete_doc_title),
            message = stringResource(R.string.dialog_delete_docs_message),
            onDismiss = { showDeleteDocDialog = false },
            onConfirm = viewModel::deleteDocument
        )
    }

    if (showDeletePageDialog && currentPage != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.dialog_delete_page_title),
            message = stringResource(R.string.dialog_delete_page_message),
            onDismiss = { showDeletePageDialog = false },
            onConfirm = { viewModel.deletePage(currentPage.id) }
        )
    }

    if (showOcrSheet) {
        val docTitle = details?.document?.title ?: "ScanKar"
        OcrResultBottomSheet(
            ocrState = uiState.ocrOverlayState,
            selectedLanguage = uiState.selectedOcrLanguage,
            onSelectLanguage = { lang ->
                viewModel.setOcrLanguage(lang)
                viewModel.openOcrForPage(currentPageIndex, forceRefresh = true)
            },
            onReExtract = {
                viewModel.openOcrForPage(currentPageIndex, forceRefresh = true)
            },
            onCopyText = { text ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(docTitle, text))
                scope.launch { snackbarHostState.showSnackbar(copiedMsg) }
            },
            onShareText = { text ->
                val subject = context.getString(R.string.ocr_share_subject, docTitle)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                context.startActivity(Intent.createChooser(shareIntent, shareActionLabel))
            },
            onDismiss = {
                showOcrSheet = false
                viewModel.resetOcrOverlay()
            }
        )
    }

    if (showReorderSheet && pages.isNotEmpty()) {
        ReorderPagesBottomSheet(
            pages = pages,
            imageCacheVersion = uiState.imageCacheVersion,
            onSaveOrder = viewModel::reorderPages,
            onDismiss = { showReorderSheet = false }
        )
    }

    if (showShareSheet) {
        ShareOptionsBottomSheet(
            onSharePdf = viewModel::sharePdf,
            onShareCurrentPage = { viewModel.sharePageImage(currentPageIndex) },
            onDismiss = { showShareSheet = false }
        )
    }
}

@Composable
private fun ViewerActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    testTag: String,
    highlighted: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
        destructive -> MaterialTheme.colorScheme.error
        highlighted -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurface
    }

    val containerColor = when {
        highlighted && enabled -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.surface
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .width(64.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun launchShareIntent(
    context: Context,
    uri: Uri,
    mimeType: String,
    title: String
) {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(shareIntent, context.getString(R.string.action_share))
    )
}
