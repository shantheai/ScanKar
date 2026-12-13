package com.example.ui.tools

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FilterFrames
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Portrait
import androidx.compose.material.icons.filled.PresentToAll
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ScanKaroToolId
import com.example.data.model.ToolCategory
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import kotlinx.coroutines.launch

private data class ToolGridItem(
    val id: ScanKaroToolId,
    val labelRes: Int,
    val icon: ImageVector,
    val bgColor: Color,
    val fgColor: Color
)

private data class ToolSectionSpec(
    val category: ToolCategory,
    val titleRes: Int,
    val tools: List<ToolGridItem>
)

@Composable
fun ToolsTabContent(
    initialCategory: ToolCategory? = null,
    isBusy: Boolean = false,
    onToolSelected: (ScanKaroToolId) -> Unit
) {
    val ext = ScanKaroTheme.extendedColors
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val sections = remember(ext, onSurfaceColor) {
        listOf(
            ToolSectionSpec(
                category = ToolCategory.SCAN,
                titleRes = R.string.tools_cat_scan,
                tools = listOf(
                    ToolGridItem(ScanKaroToolId.ID_CARDS, R.string.tool_id_cards, Icons.Default.Badge, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.EXTRACT_TEXT, R.string.tool_extract_text, Icons.Default.TextFields, ext.badgeTealBg, ext.badgeTealFg),
                    ToolGridItem(ScanKaroToolId.ID_PHOTO_MAKER, R.string.tool_id_photo_maker, Icons.Default.Portrait, ext.badgeCyanBg, ext.badgeCyanFg),
                    ToolGridItem(ScanKaroToolId.BOOK_SPLIT, R.string.tool_book, Icons.AutoMirrored.Filled.MenuBook, ext.badgeTealBg, ext.badgeTealFg),
                    ToolGridItem(ScanKaroToolId.SLIDES, R.string.tool_slides, Icons.Default.FilterFrames, ext.badgeAmberBg, ext.badgeAmberFg),
                    ToolGridItem(ScanKaroToolId.WHITEBOARD, R.string.tool_whiteboard, Icons.Default.PresentToAll, ext.badgeTealBg, ext.badgeTealFg),
                    ToolGridItem(ScanKaroToolId.QUESTION_SET, R.string.tool_question_set, Icons.Default.Quiz, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.TIMESTAMP, R.string.tool_timestamp, Icons.Default.AccessTime, ext.badgeCyanBg, ext.badgeCyanFg),
                    ToolGridItem(ScanKaroToolId.MEGA_SCAN, R.string.tool_mega_scan, Icons.Default.BurstMode, ext.badgeBlueBg, ext.badgeBlueFg)
                )
            ),
            ToolSectionSpec(
                category = ToolCategory.IMPORT,
                titleRes = R.string.tools_cat_import,
                tools = listOf(
                    ToolGridItem(ScanKaroToolId.IMPORT_IMAGES, R.string.tool_import_images, Icons.Default.Image, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.IMPORT_FILES, R.string.tool_import_files, Icons.Default.FileOpen, ext.badgeAmberBg, ext.badgeAmberFg)
                )
            ),
            ToolSectionSpec(
                category = ToolCategory.CONVERT,
                titleRes = R.string.tools_cat_convert,
                tools = listOf(
                    ToolGridItem(ScanKaroToolId.TO_WORD, R.string.tool_to_word, Icons.Default.Description, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.TO_EXCEL, R.string.tool_to_excel, Icons.Default.TableChart, ext.badgeTealBg, ext.badgeTealFg),
                    ToolGridItem(ScanKaroToolId.TO_PPT, R.string.tool_to_ppt, Icons.Default.Slideshow, ext.badgeAmberBg, ext.badgeAmberFg),
                    ToolGridItem(ScanKaroToolId.PDF_TO_IMAGES, R.string.tool_pdf_to_images, Icons.Default.PhotoLibrary, ext.badgeCoralBg, ext.badgeCoralFg),
                    ToolGridItem(ScanKaroToolId.PDF_TO_LONG_IMAGE, R.string.tool_pdf_to_long_image, Icons.Default.ViewStream, ext.badgeCoralBg, ext.badgeCoralFg),
                    ToolGridItem(ScanKaroToolId.IMAGES_TO_PDF, R.string.tool_images_to_pdf, Icons.Default.PictureAsPdf, ext.badgeCoralBg, ext.badgeCoralFg),
                    ToolGridItem(ScanKaroToolId.PDF_TO_TEXT, R.string.tool_pdf_to_text, Icons.Default.TextSnippet, ext.badgeBlueBg, ext.badgeBlueFg)
                )
            ),
            ToolSectionSpec(
                category = ToolCategory.EDIT,
                titleRes = R.string.tools_cat_edit,
                tools = listOf(
                    ToolGridItem(ScanKaroToolId.SIGN, R.string.tool_sign, Icons.Default.Draw, ext.badgeTealBg, ext.badgeTealFg),
                    ToolGridItem(ScanKaroToolId.ADD_WATERMARK, R.string.tool_add_watermark, Icons.Default.BrandingWatermark, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.SMART_ERASE, R.string.tool_smart_erase, Icons.Default.AutoFixHigh, ext.badgeTealBg, ext.badgeTealFg),
                    ToolGridItem(ScanKaroToolId.ERASE_MARKS, R.string.tool_erase_marks, Icons.Default.CleaningServices, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.RESTORE_PHOTO, R.string.tool_restore_photo, Icons.Default.Restore, ext.badgeCoralBg, ext.badgeCoralFg),
                    ToolGridItem(ScanKaroToolId.MERGE_FILES, R.string.tool_merge_files, Icons.Default.CallMerge, ext.badgeCyanBg, ext.badgeCyanFg),
                    ToolGridItem(ScanKaroToolId.SPLIT_PDF, R.string.tool_split_pdf, Icons.Default.CallSplit, ext.badgeAmberBg, ext.badgeAmberFg),
                    ToolGridItem(ScanKaroToolId.EXTRACT_PDF_PAGES, R.string.tool_extract_pdf_pages, Icons.Default.ContentCut, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.REMOVE_PAGES, R.string.tool_remove_pages, Icons.Default.DeleteSweep, ext.badgeCoralBg, ext.badgeCoralFg),
                    ToolGridItem(ScanKaroToolId.REORDER_PAGES, R.string.tool_reorder_pages, Icons.Default.SwapVert, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.ROTATE_PDF, R.string.tool_rotate_pdf, Icons.Default.RotateRight, ext.badgeCyanBg, ext.badgeCyanFg),
                    ToolGridItem(ScanKaroToolId.ADD_PAGE_NUMBERS, R.string.tool_page_numbers, Icons.Default.FormatListNumbered, ext.badgeBlueBg, ext.badgeBlueFg),
                    ToolGridItem(ScanKaroToolId.GRAYSCALE_PDF, R.string.tool_grayscale_pdf, Icons.Default.Contrast, ext.surfacePill, onSurfaceColor),
                    ToolGridItem(ScanKaroToolId.LOCK_DOC, R.string.tool_lock, Icons.Default.Lock, ext.badgeTealBg, ext.badgeTealFg),
                    ToolGridItem(ScanKaroToolId.UNLOCK_PDF, R.string.tool_unlock_pdf, Icons.Default.LockOpen, ext.badgeAmberBg, ext.badgeAmberFg),
                    ToolGridItem(ScanKaroToolId.COMPRESS, R.string.tool_compress, Icons.Default.Compress, ext.badgeBlueBg, ext.badgeBlueFg)
                )
            ),
            ToolSectionSpec(
                category = ToolCategory.UTILITIES,
                titleRes = R.string.tools_cat_utilities,
                tools = listOf(
                    ToolGridItem(ScanKaroToolId.PDF_INFO, R.string.tool_pdf_info, Icons.Default.Info, ext.badgeCyanBg, ext.badgeCyanFg),
                    ToolGridItem(ScanKaroToolId.PRINT, R.string.tool_print, Icons.Default.Print, ext.surfacePill, onSurfaceColor),
                    ToolGridItem(ScanKaroToolId.SCAN_CODE, R.string.tool_scan_code, Icons.Default.QrCodeScanner, ext.badgeTealBg, ext.badgeTealFg)
                )
            )
        )
    }

    LaunchedEffect(initialCategory) {
        if (initialCategory != null) {
            val idx = sections.indexOfFirst { it.category == initialCategory }
            if (idx >= 0) {
                listState.animateScrollToItem(idx)
            }
        }
    }

    val activeSectionIndex by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex.coerceIn(0, sections.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Sticky Category Tabs Row (Scan | Import | Convert | Edit | Utilities)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(top = 10.dp, bottom = 6.dp),
            contentPadding = PaddingValues(horizontal = ScanKaroSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            itemsIndexed(sections) { idx, section ->
                val selected = idx == activeSectionIndex
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            scope.launch {
                                listState.animateScrollToItem(idx)
                            }
                        }
                        .padding(vertical = 6.dp, horizontal = 2.dp)
                        .testTag("tools_tab_${section.category.name.lowercase()}")
                ) {
                    Text(
                        text = stringResource(section.titleRes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else ext.textMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    )
                }
            }
        }

        if (isBusy) {
            val workingCd = stringResource(R.string.a11y_working)
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = workingCd
                        liveRegion = LiveRegionMode.Polite
                    },
                color = MaterialTheme.colorScheme.primary
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = ScanKaroSpacing.lg,
                end = ScanKaroSpacing.lg,
                top = 10.dp,
                bottom = 110.dp
            ),
            verticalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            itemsIndexed(
                items = sections,
                key = { _, sec -> "tools_sec_${sec.category.name}" }
            ) { _, section ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = stringResource(section.titleRes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    val rows = section.tools.chunked(4)
                    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        rows.forEach { rowTools ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                rowTools.forEach { tool ->
                                    ToolCircularTile(
                                        tool = tool,
                                        enabled = !isBusy,
                                        onClick = { onToolSelected(tool.id) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(4 - rowTools.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCircularTile(
    tool: ToolGridItem,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp)
            .testTag("tool_item_${tool.id.name.lowercase()}")
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(tool.bgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = tool.icon,
                contentDescription = null,
                tint = tool.fgColor,
                modifier = Modifier.size(25.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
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
