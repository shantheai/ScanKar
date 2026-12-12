package com.example.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.LibraryFilter
import com.example.data.model.LibrarySort
import com.example.ui.common.extractSearchSnippet
import com.example.ui.common.formatDocumentDate
import com.example.ui.common.localizedBadge
import com.example.ui.common.localizedName
import com.example.ui.home.HomeUiState
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import com.example.ui.theme.fontFamilyForText
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryTabContent(
    uiState: HomeUiState,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (LibraryFilter) -> Unit,
    onSelectFolder: (Long?) -> Unit,
    onSelectSort: (LibrarySort) -> Unit,
    onRequestCreateFolder: () -> Unit,
    onOpenDocument: (Long) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onRequestMoveSelected: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onExportSelected: () -> Unit,
    onToggleStar: (Long, Boolean) -> Unit,
    onSwipeDelete: (Long, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = ScanKaroTheme.extendedColors
    var showSortMenu by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
        ) {
            // Top Header or Selection Contextual Bar
            if (uiState.isSelectionMode) {
                Surface(
                    color = extended.surfaceAlt,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScanKaroSpacing.md, vertical = ScanKaroSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onClearSelection,
                            modifier = Modifier.testTag("library_clear_selection")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_cancel)
                            )
                        }
                        Text(
                            text = stringResource(R.string.home_selected_count, uiState.selectedDocumentIds.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onRequestMoveSelected,
                            modifier = Modifier.testTag("library_move_selected")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                contentDescription = stringResource(R.string.action_move)
                            )
                        }
                        IconButton(
                            onClick = onExportSelected,
                            modifier = Modifier.testTag("library_export_selected")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = stringResource(R.string.viewer_export_pdf)
                            )
                        }
                        IconButton(
                            onClick = onRequestDeleteSelected,
                            modifier = Modifier.testTag("library_delete_selected")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = ScanKaroSpacing.lg,
                            end = ScanKaroSpacing.sm,
                            top = ScanKaroSpacing.md,
                            bottom = ScanKaroSpacing.xs
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.nav_library),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Box {
                        IconButton(
                            onClick = { showSortMenu = true },
                            modifier = Modifier.testTag("library_sort_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = stringResource(R.string.library_sort_cd)
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_sort_recent)) },
                                onClick = {
                                    onSelectSort(LibrarySort.RECENT)
                                    showSortMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_sort_name)) },
                                onClick = {
                                    onSelectSort(LibrarySort.NAME)
                                    showSortMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_sort_pages)) },
                                onClick = {
                                    onSelectSort(LibrarySort.PAGES)
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // Search Bar
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                placeholder = { Text(stringResource(R.string.home_search_hint)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = extended.textMuted
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = stringResource(R.string.cd_clear_search)
                            )
                        }
                    }
                },
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = extended.border
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScanKaroSpacing.lg, vertical = ScanKaroSpacing.xs)
                    .testTag("library_search_input")
            )

            // Type & Recency Filter Chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScanKaroSpacing.lg, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
            ) {
                items(LibraryFilter.entries) { filter ->
                    val labelRes = when (filter) {
                        LibraryFilter.ALL -> R.string.library_filter_all
                        LibraryFilter.TABLES -> R.string.library_filter_tables
                        LibraryFilter.TEXT -> R.string.library_filter_text
                        LibraryFilter.STARRED -> R.string.library_filter_starred
                        LibraryFilter.THIS_WEEK -> R.string.library_filter_week
                    }
                    FilterChip(
                        selected = uiState.activeFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text(stringResource(labelRes)) },
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.testTag("library_filter_${filter.name.lowercase()}")
                    )
                }
            }

            // Folder Chips Row
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScanKaroSpacing.lg, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
            ) {
                item(key = "folder_all") {
                    FilterChip(
                        selected = uiState.selectedFolderId == null,
                        onClick = { onSelectFolder(null) },
                        label = { Text(stringResource(R.string.home_folder_all)) },
                        shape = MaterialTheme.shapes.large
                    )
                }
                items(uiState.folders, key = { it.id }) { folder ->
                    FilterChip(
                        selected = uiState.selectedFolderId == folder.id,
                        onClick = { onSelectFolder(folder.id) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(folder.localizedName()) },
                        shape = MaterialTheme.shapes.large
                    )
                }
                item(key = "folder_new") {
                    AssistChip(
                        onClick = onRequestCreateFolder,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(stringResource(R.string.home_folder_new)) },
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.testTag("library_new_folder_chip")
                    )
                }
            }

            if (uiState.documents.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(ScanKaroSpacing.xl),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (uiState.searchQuery.isNotBlank()) {
                                stringResource(R.string.home_empty_search_title)
                            } else {
                                stringResource(R.string.library_empty_title)
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (uiState.searchQuery.isNotBlank()) {
                                stringResource(R.string.home_empty_search_subtitle)
                            } else {
                                stringResource(R.string.library_empty_subtitle)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = extended.textMuted
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = ScanKaroSpacing.lg,
                        end = ScanKaroSpacing.lg,
                        top = ScanKaroSpacing.sm,
                        bottom = 104.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md),
                    modifier = Modifier.weight(1f)
                ) {
                    items(
                        items = uiState.documents,
                        key = { it.document.id }
                    ) { item ->
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value == SwipeToDismissBoxValue.EndToStart && !uiState.isSelectionMode) {
                                    onSwipeDelete(item.document.id, item.document.title)
                                    true
                                } else {
                                    false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(MaterialTheme.shapes.medium)
                                        .background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(horizontal = ScanKaroSpacing.xl),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.action_delete),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        ) {
                            LibraryDocCard(
                                item = item,
                                searchQuery = uiState.searchQuery,
                                isSelected = item.document.id in uiState.selectedDocumentIds,
                                onClick = {
                                    if (uiState.isSelectionMode) {
                                        onToggleSelect(item.document.id)
                                    } else {
                                        onOpenDocument(item.document.id)
                                    }
                                },
                                onLongClick = { onToggleSelect(item.document.id) },
                                onToggleStar = { onToggleStar(item.document.id, item.document.isStarred) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryDocCard(
    item: DocumentWithDetails,
    searchQuery: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleStar: () -> Unit
) {
    val extended = ScanKaroTheme.extendedColors
    val doc = item.document
    val thumbFile = doc.thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
        ?: item.orderedPages.firstOrNull()?.imagePath?.let { File(it) }?.takeIf { it.exists() }

    val snippet = remember(item.pages, doc.tableJson, searchQuery) {
        if (searchQuery.isBlank()) null
        else {
            val combined = item.orderedPages.joinToString(" ") { it.extractedText } +
                " " + doc.tagsCsv + " " + (doc.tableJson ?: "")
            extractSearchSnippet(combined, searchQuery)
        }
    }

    OutlinedCard(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else extended.border
        ),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) extended.surfaceAlt else MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("library_doc_card_${doc.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ScanKaroSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 58.dp, height = 74.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(extended.surfaceAlt),
                contentAlignment = Alignment.Center
            ) {
                if (thumbFile != null) {
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = doc.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = fontFamilyForText(doc.title)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = extended.surfaceAlt
                    ) {
                        Text(
                            text = doc.parsedDocType().localizedBadge(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    item.folder?.let { folder ->
                        Text(
                            text = folder.localizedName(),
                            style = MaterialTheme.typography.bodySmall,
                            color = extended.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = "${formatDocumentDate(doc.updatedAt)} • ${
                        stringResource(R.string.doc_page_count, doc.pageCount.coerceAtLeast(1))
                    }",
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.textMuted
                )

                if (!snippet.isNullOrBlank()) {
                    Text(
                        text = snippet,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = fontFamilyForText(snippet)
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onToggleStar,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("library_star_${doc.id}")
            ) {
                Icon(
                    imageVector = if (doc.isStarred) Icons.Default.Star else Icons.Outlined.StarBorder,
                    contentDescription = stringResource(R.string.cd_toggle_star),
                    tint = if (doc.isStarred) extended.warning else extended.textMuted
                )
            }
        }
    }
}
