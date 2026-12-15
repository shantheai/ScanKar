package com.example.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.FilesViewMode
import com.example.data.model.LibraryFilter
import com.example.data.model.LibrarySort
import com.example.ui.common.formatRelativeDocumentTime
import com.example.ui.common.localizedName
import com.example.ui.home.CompactSearchPill
import com.example.ui.home.HomeUiState
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryTabContent(
    uiState: HomeUiState,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (LibraryFilter) -> Unit,
    onSelectFolder: (Long?) -> Unit,
    onSelectSort: (LibrarySort) -> Unit,
    onToggleViewMode: () -> Unit,
    onImportPdf: () -> Unit,
    onImportImages: () -> Unit,
    onOpenDevicePdfs: () -> Unit,
    onRequestCreateFolder: () -> Unit,
    onOpenDocument: (DocumentWithDetails) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onToggleSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onSwipeDeleteDocument: (DocumentWithDetails) -> Unit,
    onRequestRenameSelected: () -> Unit,
    onRequestShareSelected: () -> Unit,
    onRequestMoveSelected: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onRequestMergeSelected: () -> Unit,
    onExportSelected: () -> Unit,
    onToggleLockSelected: () -> Unit,
    onLoadMore: () -> Unit = {}
) {
    val ext = ScanKaroTheme.extendedColors
    val isGrid = uiState.settings.filesViewMode == FilesViewMode.GRID
    val gridState = rememberLazyGridState()
    val allVisibleSelected = uiState.documents.isNotEmpty() &&
        uiState.documents.all { it.document.id in uiState.selectedDocumentIds }
    var showFolderMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    LaunchedEffect(gridState, uiState.hasMoreDocuments, uiState.documents.size) {
        if (!uiState.hasMoreDocuments) return@LaunchedEffect
        snapshotFlow {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = info.totalItemsCount
            totalItems > 0 && lastVisible >= totalItems - 6
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                onLoadMore()
            }
    }

    val headerScopeTitle = when {
        uiState.selectedFolderId != null -> {
            val f = uiState.folders.firstOrNull { it.id == uiState.selectedFolderId }
            if (f != null) f.localizedName() else stringResource(R.string.filter_all)
        }
        uiState.activeFilter == LibraryFilter.STARRED -> stringResource(R.string.filter_starred)
        uiState.activeFilter == LibraryFilter.TABLES -> stringResource(R.string.filter_tables)
        uiState.activeFilter == LibraryFilter.TEXT -> stringResource(R.string.filter_text)
        uiState.activeFilter == LibraryFilter.THIS_WEEK -> stringResource(R.string.filter_this_week)
        else -> stringResource(R.string.filter_all)
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(if (isGrid) 2 else 1),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = ScanKaroSpacing.lg,
            end = ScanKaroSpacing.lg,
            top = ScanKaroSpacing.md,
            bottom = 104.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
    ) {
        // Top Bar: Offline Shield + Search Pill (or Selection Action Bar)
        item(key = "files_top_bar", span = { GridItemSpan(maxLineSpan) }) {
            if (uiState.isSelectionMode) {
                FilesSelectionBar(
                    selectedCount = uiState.selectedDocumentIds.size,
                    allSelected = allVisibleSelected,
                    onToggleSelectAll = onToggleSelectAll,
                    onClear = onClearSelection,
                    onRename = onRequestRenameSelected,
                    onShare = onRequestShareSelected,
                    onMerge = onRequestMergeSelected,
                    onMove = onRequestMoveSelected,
                    onLock = onToggleLockSelected,
                    onExport = onExportSelected,
                    onDelete = onRequestDeleteSelected
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ext.badgeTealBg,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = stringResource(R.string.cd_offline_badge),
                                tint = ext.badgeTealFg,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    CompactSearchPill(
                        query = uiState.searchQuery,
                        onQueryChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.search_short_hint),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("files_search_bar")
                    )
                }
            }
        }

        // 3 Equal Quick Action Cards (Import Files | Import Images | Create Folder)
        item(key = "files_action_cards", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilesQuickActionCard(
                    title = stringResource(R.string.tool_import_files),
                    icon = Icons.Default.FileOpen,
                    badgeBg = ext.badgeAmberBg,
                    badgeFg = ext.badgeAmberFg,
                    onClick = onImportPdf,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("files_import_pdf_card")
                )
                FilesQuickActionCard(
                    title = stringResource(R.string.tool_import_images),
                    icon = Icons.Default.Image,
                    badgeBg = ext.badgeBlueBg,
                    badgeFg = ext.badgeBlueFg,
                    onClick = onImportImages,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("files_import_images_card")
                )
                FilesQuickActionCard(
                    title = stringResource(R.string.files_create_folder),
                    icon = Icons.Default.CreateNewFolder,
                    badgeBg = ext.badgeTealBg,
                    badgeFg = ext.badgeTealFg,
                    onClick = onRequestCreateFolder,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("files_create_folder_card")
                )
            }
        }

        // Device PDFs / All Files Access Quick Entry
        item(key = "files_device_pdfs_banner", span = { GridItemSpan(maxLineSpan) }) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenDevicePdfs)
                    .testTag("files_device_pdfs_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(ext.badgeCoralBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = ext.badgeCoralFg,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.device_files_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.device_files_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Filter Dropdown + Sort / Grid-List / Multi-Select Icons
        item(key = "files_filter_header", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showFolderMenu = true }
                            .padding(horizontal = 4.dp, vertical = 8.dp)
                            .testTag("files_folder_dropdown")
                    ) {
                        Text(
                            text = "$headerScopeTitle (${uiState.totalDocumentCount})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = ext.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showFolderMenu,
                        onDismissRequest = { showFolderMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.filter_all)) },
                            onClick = {
                                onSelectFolder(null)
                                onSelectFilter(LibraryFilter.ALL)
                                showFolderMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.filter_starred)) },
                            onClick = {
                                onSelectFolder(null)
                                onSelectFilter(LibraryFilter.STARRED)
                                showFolderMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.filter_tables)) },
                            onClick = {
                                onSelectFolder(null)
                                onSelectFilter(LibraryFilter.TABLES)
                                showFolderMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.filter_text)) },
                            onClick = {
                                onSelectFolder(null)
                                onSelectFilter(LibraryFilter.TEXT)
                                showFolderMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.filter_this_week)) },
                            onClick = {
                                onSelectFolder(null)
                                onSelectFilter(LibraryFilter.THIS_WEEK)
                                showFolderMenu = false
                            }
                        )
                        if (uiState.folders.isNotEmpty()) {
                            HorizontalDivider()
                            uiState.folders.forEach { folder ->
                                DropdownMenuItem(
                                    text = { Text(folder.localizedName()) },
                                    onClick = {
                                        onSelectFilter(LibraryFilter.ALL)
                                        onSelectFolder(folder.id)
                                        showFolderMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(
                            onClick = { showSortMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("files_sort_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = stringResource(R.string.cd_sort_documents),
                                tint = ext.textMuted
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sort_recent)) },
                                onClick = {
                                    onSelectSort(LibrarySort.RECENT)
                                    showSortMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sort_name)) },
                                onClick = {
                                    onSelectSort(LibrarySort.NAME)
                                    showSortMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sort_pages)) },
                                onClick = {
                                    onSelectSort(LibrarySort.PAGES)
                                    showSortMenu = false
                                }
                            )
                        }
                    }

                    IconButton(
                        onClick = onToggleViewMode,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("files_view_mode_toggle")
                    ) {
                        Icon(
                            imageVector = if (uiState.settings.filesViewMode == FilesViewMode.LIST) {
                                Icons.Default.GridView
                            } else {
                                Icons.AutoMirrored.Filled.ViewList
                            },
                            contentDescription = stringResource(R.string.cd_toggle_view_mode),
                            tint = ext.textMuted
                        )
                    }

                    IconButton(
                        onClick = onToggleSelectAll,
                        enabled = uiState.documents.isNotEmpty() || uiState.isSelectionMode,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("files_multiselect_toggle")
                    ) {
                        Icon(
                            imageVector = if (allVisibleSelected) Icons.Default.CheckBox else Icons.Default.SelectAll,
                            contentDescription = stringResource(
                                if (allVisibleSelected) R.string.action_deselect_all else R.string.action_select_all
                            ),
                            tint = if (uiState.isSelectionMode) MaterialTheme.colorScheme.primary else ext.textMuted
                        )
                    }
                }
            }
        }

        // Document List or Grid
        if (uiState.documents.isEmpty()) {
            item(key = "files_empty", span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = ext.textMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = stringResource(R.string.files_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.files_empty_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else if (isGrid) {
            // UI-03: Stable per-item keys inside LazyVerticalGrid so deletes never re-chunk downstream rows.
            items(
                items = uiState.documents,
                key = { item -> "grid_cell_${item.document.id}" }
            ) { item ->
                val isSelected = item.document.id in uiState.selectedDocumentIds
                FileGridCard(
                    item = item,
                    verifiedThumbnailPath = uiState.verifiedThumbnails[item.document.id],
                    isSelected = isSelected,
                    onClick = {
                        if (uiState.isSelectionMode) onToggleSelect(item.document.id)
                        else onOpenDocument(item)
                    },
                    onToggleSelect = { onToggleSelect(item.document.id) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            items(
                items = uiState.documents,
                key = { item -> "file_row_${item.document.id}" }
            ) { item ->
                val isSelected = item.document.id in uiState.selectedDocumentIds
                val currentItem by rememberUpdatedState(item)
                val currentSelectionMode by rememberUpdatedState(uiState.isSelectionMode)
                val currentSwipeDelete by rememberUpdatedState(onSwipeDeleteDocument)
                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        if (value == SwipeToDismissBoxValue.EndToStart && !currentSelectionMode) {
                            currentSwipeDelete(currentItem)
                            !currentItem.document.isLocked
                        } else {
                            false
                        }
                    }
                )
                SwipeToDismissBox(
                    state = dismissState,
                    enableDismissFromStartToEnd = false,
                    enableDismissFromEndToStart = !uiState.isSelectionMode,
                    backgroundContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                ) {
                    FileListCard(
                        item = item,
                        verifiedThumbnailPath = uiState.verifiedThumbnails[item.document.id],
                        isSelected = isSelected,
                        onClick = {
                            if (uiState.isSelectionMode) onToggleSelect(item.document.id)
                            else onOpenDocument(item)
                        },
                        onToggleSelect = { onToggleSelect(item.document.id) }
                    )
                }
            }
        }

        if (uiState.hasMoreDocuments) {
            item(key = "files_load_more", span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OutlinedButton(
                        onClick = onLoadMore,
                        modifier = Modifier.testTag("files_load_more_btn")
                    ) {
                        Text(text = stringResource(R.string.files_load_more))
                    }
                }
            }
        }
    }
}

@Composable
private fun FilesQuickActionCard(
    title: String,
    icon: ImageVector,
    badgeBg: Color,
    badgeFg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun FilesSelectionBar(
    selectedCount: Int,
    allSelected: Boolean = false,
    onToggleSelectAll: (() -> Unit)? = null,
    onClear: () -> Unit,
    onRename: () -> Unit = {},
    onShare: () -> Unit = {},
    onMerge: () -> Unit,
    onMove: () -> Unit,
    onLock: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val contentTint = MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("files_selection_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("files_sel_clear")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = contentTint
                    )
                }
                Text(
                    text = stringResource(R.string.files_selected_count, selectedCount),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentTint,
                    modifier = Modifier.weight(1f)
                )
                if (onToggleSelectAll != null) {
                    IconButton(
                        onClick = onToggleSelectAll,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("files_sel_all")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SelectAll,
                            contentDescription = stringResource(
                                if (allSelected) R.string.action_deselect_all else R.string.action_select_all
                            ),
                            tint = contentTint
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SelectionActionChip(
                    icon = Icons.Default.Delete,
                    label = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDelete,
                    tag = "files_sel_delete"
                )
                if (selectedCount == 1) {
                    SelectionActionChip(
                        icon = Icons.Default.Edit,
                        label = stringResource(R.string.action_rename),
                        tint = contentTint,
                        onClick = onRename,
                        tag = "files_sel_rename"
                    )
                    SelectionActionChip(
                        icon = Icons.Default.Share,
                        label = stringResource(R.string.action_share),
                        tint = contentTint,
                        onClick = onShare,
                        tag = "files_sel_share"
                    )
                }
                SelectionActionChip(
                    icon = Icons.AutoMirrored.Filled.DriveFileMove,
                    label = stringResource(R.string.action_move),
                    tint = contentTint,
                    onClick = onMove,
                    tag = "files_sel_move"
                )
                SelectionActionChip(
                    icon = Icons.Default.Lock,
                    label = stringResource(R.string.tool_lock),
                    tint = contentTint,
                    onClick = onLock,
                    tag = "files_sel_lock"
                )
                if (selectedCount >= 2) {
                    SelectionActionChip(
                        icon = Icons.Default.CallMerge,
                        label = stringResource(R.string.tool_merge_files),
                        tint = contentTint,
                        onClick = onMerge,
                        tag = "files_sel_merge"
                    )
                }
                SelectionActionChip(
                    icon = Icons.Default.PictureAsPdf,
                    label = stringResource(R.string.action_export),
                    tint = contentTint,
                    onClick = onExport,
                    tag = "files_sel_export"
                )
            }
        }
    }
}

@Composable
private fun SelectionActionChip(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    tag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(tag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListCard(
    item: DocumentWithDetails,
    verifiedThumbnailPath: String?,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val haptic = LocalHapticFeedback.current
    val doc = item.document
    val formattedDate = remember(doc.updatedAt) {
        formatRelativeDocumentTime(doc.updatedAt)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleSelect()
                }
            )
            .testTag("files_doc_row_${doc.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 70.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (doc.isLocked) ext.badgeTealBg else ext.surfaceAlt),
                contentAlignment = Alignment.Center
            ) {
                if (doc.isLocked) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = stringResource(R.string.cd_locked_document),
                        tint = ext.badgeTealFg,
                        modifier = Modifier.size(24.dp)
                    )
                } else {
                    val thumb = verifiedThumbnailPath?.let { File(it) }
                    if (thumb != null) {
                        AsyncImage(
                            model = thumb,
                            contentDescription = doc.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = ext.textMuted,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = ext.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = doc.pageCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted
                    )
                    item.folder?.let { folder ->
                        Text(
                            text = "• ${folder.localizedName()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            val selectedStateLabel = stringResource(
                if (isSelected) R.string.a11y_selected else R.string.a11y_not_selected
            )
            IconButton(
                onClick = onToggleSelect,
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        role = Role.Checkbox
                        stateDescription = selectedStateLabel
                    }
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = stringResource(R.string.cd_select_document),
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else ext.textMuted,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridCard(
    item: DocumentWithDetails,
    verifiedThumbnailPath: String?,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = ScanKaroTheme.extendedColors
    val haptic = LocalHapticFeedback.current
    val doc = item.document
    val formattedDate = remember(doc.updatedAt) {
        formatRelativeDocumentTime(doc.updatedAt)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleSelect()
                }
            )
            .testTag("files_doc_grid_${doc.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.82f)
                    .background(if (doc.isLocked) ext.badgeTealBg else ext.surfaceAlt),
                contentAlignment = Alignment.Center
            ) {
                if (doc.isLocked) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = stringResource(R.string.cd_locked_document),
                        tint = ext.badgeTealFg,
                        modifier = Modifier.size(38.dp)
                    )
                } else {
                    val thumb = verifiedThumbnailPath?.let { File(it) }
                    if (thumb != null) {
                        AsyncImage(
                            model = thumb,
                            contentDescription = doc.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = ext.textMuted,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                val gridSelectedStateLabel = stringResource(
                    if (isSelected) R.string.a11y_selected else R.string.a11y_not_selected
                )
                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                        .semantics {
                            role = Role.Checkbox
                            stateDescription = gridSelectedStateLabel
                        }
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = stringResource(R.string.cd_select_document),
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else if (doc.isLocked) ext.badgeTealFg else Color.White
                    )
                }
            }

            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        R.string.files_grid_meta,
                        formattedDate,
                        doc.pageCount
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted
                )
            }
        }
    }
}
