package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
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
import com.example.data.model.AppThemeMode
import com.example.data.model.ScanKaroToolId
import com.example.ui.common.formatRelativeDocumentTime
import com.example.ui.library.FilesSelectionBar
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTabContent(
    uiState: HomeUiState,
    isToolBusy: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onToolSelected: (ScanKaroToolId) -> Unit,
    onOpenAllTools: () -> Unit,
    onOpenPdfTools: () -> Unit,
    onOpenDocument: (DocumentWithDetails) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onToggleSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onSwipeDeleteDocument: (DocumentWithDetails) -> Unit,
    onRequestRenameSelected: () -> Unit,
    onRequestShareSelected: () -> Unit,
    onRequestMergeSelected: () -> Unit,
    onRequestMoveSelected: () -> Unit,
    onToggleLockSelected: () -> Unit,
    onExportSelected: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onShareDocument: (DocumentWithDetails) -> Unit,
    onConvertToWord: (DocumentWithDetails) -> Unit,
    onViewAllLibrary: () -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val isDark = when (uiState.settings.themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val allRecentsSelected = uiState.recentDocuments.isNotEmpty() &&
        uiState.recentDocuments.all { it.document.id in uiState.selectedDocumentIds }

    val quickRow1 = remember(ext) {
        listOf(
            HomeQuickTool(
                labelRes = R.string.tool_smart_scan,
                icon = Icons.Default.DocumentScanner,
                bgColor = ext.badgeTealBg,
                fgColor = ext.badgeTealFg,
                testTag = "home_tool_smart_scan",
                action = { onToolSelected(ScanKaroToolId.SMART_SCAN) }
            ),
            HomeQuickTool(
                labelRes = R.string.tool_pdf_tools,
                icon = Icons.Default.PictureAsPdf,
                bgColor = ext.badgeCoralBg,
                fgColor = ext.badgeCoralFg,
                testTag = "home_tool_pdf_tools",
                action = onOpenPdfTools
            ),
            HomeQuickTool(
                labelRes = R.string.tool_import_images,
                icon = Icons.Default.Image,
                bgColor = ext.badgeBlueBg,
                fgColor = ext.badgeBlueFg,
                testTag = "home_tool_import_images",
                action = { onToolSelected(ScanKaroToolId.IMPORT_IMAGES) }
            ),
            HomeQuickTool(
                labelRes = R.string.tool_import_files,
                icon = Icons.Default.FileOpen,
                bgColor = ext.badgeAmberBg,
                fgColor = ext.badgeAmberFg,
                testTag = "home_tool_import_files",
                action = { onToolSelected(ScanKaroToolId.IMPORT_FILES) }
            )
        )
    }

    val quickRow2 = remember(ext) {
        listOf(
            HomeQuickTool(
                labelRes = R.string.tool_id_cards,
                icon = Icons.Default.Badge,
                bgColor = ext.badgeBlueBg,
                fgColor = ext.badgeBlueFg,
                testTag = "home_tool_id_cards",
                action = { onToolSelected(ScanKaroToolId.ID_CARDS) }
            ),
            HomeQuickTool(
                labelRes = R.string.tool_extract_text,
                icon = Icons.Default.TextFields,
                bgColor = ext.badgeTealBg,
                fgColor = ext.badgeTealFg,
                testTag = "home_tool_extract_text",
                action = { onToolSelected(ScanKaroToolId.EXTRACT_TEXT) }
            ),
            HomeQuickTool(
                labelRes = R.string.tool_to_excel,
                icon = Icons.Default.TableChart,
                bgColor = ext.badgeCyanBg,
                fgColor = ext.badgeCyanFg,
                testTag = "home_tool_to_excel",
                action = { onToolSelected(ScanKaroToolId.TO_EXCEL) }
            ),
            HomeQuickTool(
                labelRes = R.string.tool_all,
                icon = Icons.Default.Apps,
                bgColor = ext.surfacePill,
                fgColor = ext.textMuted,
                testTag = "home_tool_all",
                action = onOpenAllTools
            )
        )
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
        // Top Search Bar + Theme Toggle (or Selection Action Bar when selecting from Home)
        item(key = "home_top_bar") {
            if (uiState.isSelectionMode) {
                FilesSelectionBar(
                    selectedCount = uiState.selectedDocumentIds.size,
                    allSelected = allRecentsSelected,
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
                    CompactSearchPill(
                        query = uiState.homeSearchQuery,
                        onQueryChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.search_short_hint),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_search_bar")
                    )

                    IconButton(
                        onClick = { onToggleTheme(isDark) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("home_theme_toggle")
                    ) {
                        Icon(
                            imageVector = if (isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = stringResource(R.string.cd_toggle_theme),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (uiState.isImportingScan || uiState.isScanningBarcode || isToolBusy) {
            item(key = "home_busy_indicator") {
                val workingCd = stringResource(R.string.a11y_working)
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .semantics {
                            contentDescription = workingCd
                            liveRegion = LiveRegionMode.Polite
                        },
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // 2x4 Circular Quick Tools Grid
        item(key = "home_quick_tools") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                QuickToolsRow(items = quickRow1)
                QuickToolsRow(items = quickRow2)
            }
        }

        // Recents Section Header
        item(key = "home_recents_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.home_recents_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onViewAllLibrary)
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .testTag("home_view_all_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_view_all),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.textMuted
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = ext.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (uiState.recentDocuments.isEmpty()) {
            item(key = "home_empty") {
                HomeEmptyCard(
                    onStartScan = { onToolSelected(ScanKaroToolId.SMART_SCAN) },
                    onImportPdf = { onToolSelected(ScanKaroToolId.IMPORT_FILES) }
                )
            }
        } else {
            itemsIndexed(
                items = uiState.recentDocuments,
                key = { _, item -> "home_doc_${item.document.id}" }
            ) { index, item ->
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
                    RecentDocumentCard(
                        item = item,
                        verifiedThumbnailPath = uiState.verifiedThumbnails[item.document.id],
                        showInlineActions = index == 0 && !uiState.isSelectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (uiState.isSelectionMode) onToggleSelect(item.document.id)
                            else onOpenDocument(item)
                        },
                        onToggleSelect = { onToggleSelect(item.document.id) },
                        onShare = { onShareDocument(item) },
                        onToWord = { onConvertToWord(item) },
                        onView = { onOpenDocument(item) }
                    )
                }
            }
        }
    }
}

private data class HomeQuickTool(
    val labelRes: Int,
    val icon: ImageVector,
    val bgColor: Color,
    val fgColor: Color,
    val testTag: String,
    val action: () -> Unit
)

@Composable
private fun QuickToolsRow(items: List<HomeQuickTool>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        items.forEach { tool ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = tool.action)
                    .padding(vertical = 4.dp, horizontal = 2.dp)
                    .testTag(tool.testTag)
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(tool.bgColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = null,
                        tint = tool.fgColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.height(7.dp))
                Text(
                    text = stringResource(tool.labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CompactSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val ext = ScanKaroTheme.extendedColors
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = ext.surfacePill,
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = ext.textMuted,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_clear_search),
                        tint = ext.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentDocumentCard(
    item: DocumentWithDetails,
    verifiedThumbnailPath: String?,
    showInlineActions: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onShare: () -> Unit,
    onToWord: () -> Unit,
    onView: () -> Unit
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
            .testTag("home_doc_card_${doc.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 58.dp, height = 74.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (doc.isLocked) ext.badgeTealBg else ext.surfaceAlt),
                    contentAlignment = Alignment.Center
                ) {
                    if (doc.isLocked) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = stringResource(R.string.cd_locked_document),
                            tint = ext.badgeTealFg,
                            modifier = Modifier.size(26.dp)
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
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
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
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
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
                        if (doc.isLocked) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.badge_locked),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                val homeSelectedStateLabel = stringResource(
                    if (isSelected) R.string.a11y_selected else R.string.a11y_not_selected
                )
                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            role = Role.Checkbox
                            stateDescription = homeSelectedStateLabel
                        }
                        .testTag("home_doc_select_${doc.id}")
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = stringResource(R.string.cd_select_document),
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else ext.textMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            if (showInlineActions) {
                HorizontalDivider(
                    color = ext.border.copy(alpha = 0.6f),
                    thickness = 0.75.dp,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    InlineDocActionButton(
                        icon = Icons.Default.Share,
                        label = stringResource(R.string.action_share),
                        onClick = onShare,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_latest_share")
                    )
                    InlineDocActionButton(
                        icon = Icons.Default.Description,
                        label = stringResource(R.string.tool_to_word),
                        onClick = onToWord,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_latest_to_word")
                    )
                    InlineDocActionButton(
                        icon = Icons.Default.Visibility,
                        label = stringResource(R.string.action_view),
                        onClick = onView,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_latest_view")
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineDocActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = ScanKaroTheme.extendedColors
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ext.textMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HomeEmptyCard(
    onStartScan: () -> Unit,
    onImportPdf: () -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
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
            Text(
                text = stringResource(R.string.home_empty_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.home_empty_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = ext.textMuted,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onStartScan)
                        .testTag("home_empty_scan_btn")
                ) {
                    Text(
                        text = stringResource(R.string.tool_smart_scan),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ext.surfacePill,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onImportPdf)
                        .testTag("home_empty_import_pdf_btn")
                ) {
                    Text(
                        text = stringResource(R.string.tool_import_files),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
