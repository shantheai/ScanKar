package com.example.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.example.ui.common.localizedName
import com.example.ui.home.CompactSearchPill
import com.example.ui.home.HomeUiState
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    onClearSelection: () -> Unit,
    onRequestMoveSelected: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onRequestMergeSelected: () -> Unit,
    onExportSelected: () -> Unit,
    onToggleLockSelected: () -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    var showFolderMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    val selectedFolderLabel = remember(uiState.selectedFolderId, uiState.activeFilter, uiState.folders) {
        when {
            uiState.selectedFolderId != null -> uiState.folders.firstOrNull { it.id == uiState.selectedFolderId }?.name
            uiState.activeFilter == LibraryFilter.STARRED -> null
            uiState.activeFilter == LibraryFilter.TABLES -> null
            else -> null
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
        else -> stringResource(R.string.filter_all)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = ScanKaroSpacing.lg,
            end = ScanKaroSpacing.lg,
            top = ScanKaroSpacing.md,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
    ) {
        // Top Bar: Offline Shield + Search Pill (or Selection Action Bar)
        item(key = "files_top_bar") {
            if (uiState.isSelectionMode) {
                FilesSelectionBar(
                    selectedCount = uiState.selectedDocumentIds.size,
                    onClear = onClearSelection,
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
        item(key = "files_action_cards") {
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
        item(key = "files_device_pdfs_banner") {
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
        item(key = "files_filter_header") {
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
                            text = "$headerScopeTitle (${uiState.documents.size})",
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
                        onClick = {
                            if (uiState.isSelectionMode) {
                                onClearSelection()
                            } else {
                                uiState.documents.firstOrNull()?.let { onToggleSelect(it.document.id) }
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("files_multiselect_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckBox,
                            contentDescription = stringResource(R.string.cd_multiselect_toggle),
                            tint = if (uiState.isSelectionMode) MaterialTheme.colorScheme.primary else ext.textMuted
                        )
                    }
                }
            }
        }

        // Document List or Grid
        if (uiState.documents.isEmpty()) {
            item(key = "files_empty") {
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
        } else if (uiState.settings.filesViewMode == FilesViewMode.GRID) {
            val chunked = uiState.documents.chunked(2)
            items(
                items = chunked,
                key = { row -> "grid_row_${row.first().document.id}" }
            ) { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { item ->
                        val isSelected = item.document.id in uiState.selectedDocumentIds
                        FileGridCard(
                            item = item,
                            isSelected = isSelected,
                            onClick = {
                                if (uiState.isSelectionMode) onToggleSelect(item.document.id)
                                else onOpenDocument(item)
                            },
                            onToggleSelect = { onToggleSelect(item.document.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            items(
                items = uiState.documents,
                key = { item -> "file_row_${item.document.id}" }
            ) { item ->
                val isSelected = item.document.id in uiState.selectedDocumentIds
                FileListCard(
                    item = item,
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
private fun FilesSelectionBar(
    selectedCount: Int,
    onClear: () -> Unit,
    onMerge: () -> Unit,
    onMove: () -> Unit,
    onLock: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClear, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = stringResource(R.string.files_selected_count, selectedCount),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            if (selectedCount >= 2) {
                IconButton(
                    onClick = onMerge,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("files_sel_merge")
                ) {
                    Icon(
                        imageVector = Icons.Default.CallMerge,
                        contentDescription = stringResource(R.string.tool_merge_files),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            IconButton(
                onClick = onMove,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("files_sel_move")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                    contentDescription = stringResource(R.string.action_move),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            IconButton(
                onClick = onLock,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("files_sel_lock")
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(R.string.tool_lock),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            IconButton(
                onClick = onExport,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("files_sel_export")
            ) {
                Icon(
                    imageVector = Icons.Default.PictureAsPdf,
                    contentDescription = stringResource(R.string.action_export),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("files_sel_delete")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun FileListCard(
    item: DocumentWithDetails,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val doc = item.document
    val formattedDate = remember(doc.updatedAt) {
        SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.getDefault()).format(Date(doc.updatedAt))
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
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
                    .background(ext.surfaceAlt),
                contentAlignment = Alignment.Center
            ) {
                val thumb = doc.thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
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
                if (doc.isLocked) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = stringResource(R.string.cd_locked_document),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(11.dp)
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
                        text = doc.pageCount.coerceAtLeast(1).toString(),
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

            IconButton(
                onClick = onToggleSelect,
                modifier = Modifier.size(48.dp)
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

@Composable
private fun FileGridCard(
    item: DocumentWithDetails,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = ScanKaroTheme.extendedColors
    val doc = item.document
    val formattedDate = remember(doc.updatedAt) {
        SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(doc.updatedAt))
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("files_doc_grid_${doc.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.82f)
                    .background(ext.surfaceAlt),
                contentAlignment = Alignment.Center
            ) {
                val thumb = doc.thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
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

                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(40.dp)
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = stringResource(R.string.cd_select_document),
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White
                    )
                }

                if (doc.isLocked) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = stringResource(R.string.cd_locked_document),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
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
                    text = "$formattedDate • ${doc.pageCount.coerceAtLeast(1)}p",
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted
                )
            }
        }
    }
}
