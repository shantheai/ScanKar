package com.example.ocr

import com.example.data.model.DocumentType
import com.example.data.model.OcrBlockData
import com.example.data.model.TableData
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class StructureAnalysisResult(
    val documentType: DocumentType,
    val table: TableData?,
    val blocks: List<OcrBlockData>
)

/**
 * Pure Kotlin geometric layout analyzer that converts OCR bounding boxes into structured
 * rows and columns for Table-to-Excel workflows.
 *
 * Guarantees:
 * - Zero fabricated or synthetic rows.
 * - Deterministic X-column clustering and Y-row grouping.
 * - Optional Organization Mode feeder-sheet header hints.
 */
@Singleton
class StructureEngine @Inject constructor() {

    fun analyze(
        blocks: List<OcrBlockData>,
        organizationMode: Boolean = false
    ): StructureAnalysisResult {
        val cleanBlocks = blocks.filter { it.text.isNotBlank() }
        if (cleanBlocks.isEmpty()) {
            return StructureAnalysisResult(
                documentType = DocumentType.DOCUMENT,
                table = null,
                blocks = emptyList()
            )
        }

        val boxedBlocks = cleanBlocks.filter { it.box != null }
        if (boxedBlocks.size < 4) {
            return StructureAnalysisResult(
                documentType = DocumentType.TEXT,
                table = null,
                blocks = cleanBlocks
            )
        }

        // Step 1: Group OCR blocks into horizontal visual rows using Y-center proximity.
        val rows = clusterIntoRows(boxedBlocks)
        if (rows.size < 2) {
            return StructureAnalysisResult(
                documentType = DocumentType.TEXT,
                table = null,
                blocks = cleanBlocks
            )
        }

        val multiCellRows = rows.filter { it.size >= 2 }
        val multiCellRatio = multiCellRows.size.toFloat() / rows.size.toFloat()
        val isTable = (multiCellRows.size >= 2 && multiCellRatio >= 0.45f) || multiCellRows.size >= 3

        if (!isTable) {
            return StructureAnalysisResult(
                documentType = DocumentType.TEXT,
                table = null,
                blocks = cleanBlocks
            )
        }

        // Step 2: Cluster X positions across multi-cell rows to establish column anchors.
        val columnAnchors = clusterColumnAnchors(multiCellRows)
        if (columnAnchors.size < 2) {
            return StructureAnalysisResult(
                documentType = DocumentType.TEXT,
                table = null,
                blocks = cleanBlocks
            )
        }

        // Step 3: Map each row's items into the nearest column slot.
        val gridRows = mutableListOf<List<String>>()
        rows.forEach { rowItems ->
            // Skip isolated single-line page headers/titles only if there are already >= 2 multi-cell rows
            // unless it sits between table rows; keep it as a first-column row if within table body.
            val cells = MutableList(columnAnchors.size) { "" }
            rowItems.sortedBy { it.box!!.left }.forEach { item ->
                val anchorIdx = nearestAnchorIndex(item.box!!.left.toFloat(), columnAnchors)
                cells[anchorIdx] = if (cells[anchorIdx].isBlank()) {
                    item.text.trim()
                } else {
                    "${cells[anchorIdx]} ${item.text.trim()}"
                }
            }
            if (cells.any { it.isNotBlank() }) {
                gridRows.add(cells)
            }
        }

        // Trim completely empty columns
        val activeColumns = (0 until columnAnchors.size).filter { colIdx ->
            gridRows.any { row -> row.getOrElse(colIdx) { "" }.isNotBlank() }
        }
        if (activeColumns.size < 2 || gridRows.size < 2) {
            return StructureAnalysisResult(
                documentType = DocumentType.TEXT,
                table = null,
                blocks = cleanBlocks
            )
        }

        val compactRows = gridRows.map { row -> activeColumns.map { idx -> row[idx] } }

        // Step 4: Detect header row vs pure data rows.
        val firstRow = compactRows.first()
        val looksLikeHeader = isLikelyHeaderRow(firstRow, compactRows.drop(1))

        val rawHeaders: List<String>
        val dataRows: List<List<String>>
        if (looksLikeHeader) {
            rawHeaders = firstRow.mapIndexed { idx, cell -> cell.ifBlank { "Col ${idx + 1}" } }
            dataRows = compactRows.drop(1)
        } else {
            rawHeaders = List(activeColumns.size) { idx -> "Col ${idx + 1}" }
            dataRows = compactRows
        }

        // Optional Organization Mode feeder-sheet template detection
        val templateName = if (organizationMode && matchesFeederSheet(rawHeaders, dataRows)) {
            "Feeder Log Sheet"
        } else {
            null
        }

        val normalizedHeaders = if (templateName != null) {
            normalizeFeederHeaders(rawHeaders)
        } else {
            rawHeaders
        }

        val tableData = TableData(
            headers = normalizedHeaders,
            rows = dataRows,
            titleHint = if (templateName != null) "Feeder_Log" else null,
            templateUsed = templateName
        ).normalized()

        return StructureAnalysisResult(
            documentType = DocumentType.TABLE,
            table = tableData,
            blocks = cleanBlocks
        )
    }

    /**
     * Analyzes each page in its own coordinate space (preventing Page 2 Y-coordinates from
     * colliding with Page 1 rows), then merges detected tables in page order while deduplicating
     * repeated page headers.
     */
    fun analyzeMultiPage(
        pagesBlocks: List<List<OcrBlockData>>,
        organizationMode: Boolean = false
    ): StructureAnalysisResult {
        val nonEmptyPages = pagesBlocks.filter { it.isNotEmpty() }
        if (nonEmptyPages.isEmpty()) {
            return StructureAnalysisResult(DocumentType.DOCUMENT, null, emptyList())
        }
        if (nonEmptyPages.size == 1) {
            return analyze(nonEmptyPages.first(), organizationMode)
        }

        val perPageResults = nonEmptyPages.map { analyze(it, organizationMode) }
        val pageTables = perPageResults.mapNotNull { it.table }
        val allCleanBlocks = perPageResults.flatMap { it.blocks }

        if (pageTables.isEmpty()) {
            val docType = if (allCleanBlocks.isNotEmpty()) DocumentType.TEXT else DocumentType.DOCUMENT
            return StructureAnalysisResult(docType, null, allCleanBlocks)
        }

        val primary = pageTables.first()
        val maxCols = pageTables.maxOf { it.headers.size }.coerceAtLeast(primary.headers.size)
        val mergedHeaders = (0 until maxCols).map { idx ->
            primary.headers.getOrElse(idx) { "Col ${idx + 1}" }
        }
        val normalizedPrimaryHeaderKey = mergedHeaders.map { it.trim().lowercase() }

        val mergedRows = mutableListOf<List<String>>()
        pageTables.forEachIndexed { pageIdx, table ->
            if (pageIdx > 0) {
                val pageHeaderKey = (0 until maxCols).map { idx ->
                    table.headers.getOrElse(idx) { "" }.trim().lowercase()
                }
                val isGenericColHeader = table.headers.all { it.startsWith("Col ") }
                val matchesPrimaryHeader = pageHeaderKey == normalizedPrimaryHeaderKey
                // If page 2+ has real non-matching data that was classified as a header row, keep it as a data row
                if (!matchesPrimaryHeader && !isGenericColHeader &&
                    !isLikelyHeaderRow(table.headers, table.rows)
                ) {
                    mergedRows.add((0 until maxCols).map { idx -> table.headers.getOrElse(idx) { "" } })
                }
            }
            table.rows.forEach { row ->
                val padded = (0 until maxCols).map { idx -> row.getOrElse(idx) { "" } }
                val rowKey = padded.map { it.trim().lowercase() }
                // Skip repeated header row in body
                if (pageIdx > 0 && rowKey == normalizedPrimaryHeaderKey) return@forEach
                mergedRows.add(padded)
            }
        }

        val mergedTable = TableData(
            headers = mergedHeaders,
            rows = mergedRows,
            titleHint = pageTables.firstNotNullOfOrNull { it.titleHint },
            templateUsed = pageTables.firstNotNullOfOrNull { it.templateUsed }
        ).normalized()

        return StructureAnalysisResult(
            documentType = DocumentType.TABLE,
            table = mergedTable,
            blocks = allCleanBlocks
        )
    }

    /**
     * Converts existing plain text lines (e.g. tab/pipe/multi-space separated) into an editable table
     * when the user explicitly taps "Convert to Table".
     */
    fun buildTableFromPlainText(text: String): TableData? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val splitRows = lines.map { line ->
            val parts = when {
                line.contains('\t') -> line.split('\t')
                line.contains('|') -> line.split('|')
                line.contains("  ") -> line.split(Regex("\\s{2,}"))
                else -> listOf(line)
            }.map { it.trim() }.filter { it.isNotEmpty() }
            parts.ifEmpty { listOf(line) }
        }
        val maxCols = (splitRows.maxOfOrNull { it.size } ?: 1).coerceAtLeast(2)
        val headers = (0 until maxCols).map { idx ->
            if (splitRows.size >= 2) splitRows.first().getOrElse(idx) { "Col ${idx + 1}" }
            else "Col ${idx + 1}"
        }
        val body = if (splitRows.size >= 2) {
            splitRows.drop(1).map { row -> (0 until maxCols).map { i -> row.getOrElse(i) { "" } } }
        } else {
            splitRows.map { row -> (0 until maxCols).map { i -> row.getOrElse(i) { "" } } }
        }
        return TableData(headers = headers, rows = body).normalized()
    }

    private fun clusterIntoRows(blocks: List<OcrBlockData>): List<List<OcrBlockData>> {
        val sortedByY = blocks.sortedWith(
            compareBy<OcrBlockData> { it.box!!.centerY }.thenBy { it.box!!.left }
        )
        val heights = sortedByY.map { it.box!!.height }.sorted()
        val medianHeight = heights[heights.size / 2].coerceAtLeast(10)
        val yTolerance = (medianHeight * 0.65f).coerceAtLeast(10f)

        val rows = mutableListOf<MutableList<OcrBlockData>>()
        sortedByY.forEach { block ->
            val box = block.box!!
            val matchingRow = rows.lastOrNull { row ->
                val avgY = row.map { it.box!!.centerY }.average().toFloat()
                abs(box.centerY - avgY) <= yTolerance
            }
            if (matchingRow != null) {
                matchingRow.add(block)
            } else {
                rows.add(mutableListOf(block))
            }
        }
        return rows.map { row -> row.sortedBy { it.box!!.left } }
    }

    private fun clusterColumnAnchors(multiCellRows: List<List<OcrBlockData>>): List<Float> {
        val allLefts = multiCellRows.flatten().map { it.box!!.left.toFloat() }.sorted()
        if (allLefts.isEmpty()) return emptyList()

        val allWidths = multiCellRows.flatten().map { it.box!!.width }
        val medianWidth = allWidths.sorted()[allWidths.size / 2].coerceAtLeast(16)
        val xTolerance = (medianWidth * 0.55f).coerceIn(22f, 95f)

        val clusters = mutableListOf<MutableList<Float>>()
        allLefts.forEach { x ->
            val existing = clusters.lastOrNull { cluster ->
                val center = cluster.average().toFloat()
                abs(x - center) <= xTolerance
            }
            if (existing != null) {
                existing.add(x)
            } else {
                clusters.add(mutableListOf(x))
            }
        }
        return clusters.map { it.average().toFloat() }
    }

    private fun nearestAnchorIndex(x: Float, anchors: List<Float>): Int {
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        anchors.forEachIndexed { idx, anchor ->
            val d = abs(x - anchor)
            if (d < bestDist) {
                bestDist = d
                bestIdx = idx
            }
        }
        return bestIdx
    }

    private fun isLikelyHeaderRow(firstRow: List<String>, remainingRows: List<List<String>>): Boolean {
        if (remainingRows.isEmpty()) return false
        // OCR-01: A single-cell title row (only 1 non-blank cell across >= 2 columns)
        // is a document/section title, not a multi-column table header.
        if (firstRow.size >= 2 && firstRow.count { it.isNotBlank() } < 2) return false
        val firstRowLower = firstRow.map { it.lowercase() }
        val keywordMatches = firstRowLower.count { cell ->
            HEADER_KEYWORDS.any { kw -> cell.contains(kw) }
        }
        if (keywordMatches >= 2) return true

        val firstNumericRatio = numericCellRatio(firstRow)
        val bodyNumericRatio = remainingRows.map { numericCellRatio(it) }.average().toFloat()
        return firstNumericRatio < 0.35f && bodyNumericRatio >= 0.35f
    }

    private fun numericCellRatio(row: List<String>): Float {
        val nonBlank = row.filter { it.isNotBlank() }
        if (nonBlank.isEmpty()) return 0f
        val numericCount = nonBlank.count { cell ->
            val cleaned = cell.replace(Regex("[,₹$%\\s\\-:.]"), "")
            cleaned.isNotEmpty() && cleaned.all { it.isDigit() }
        }
        return numericCount.toFloat() / nonBlank.size.toFloat()
    }

    private fun matchesFeederSheet(headers: List<String>, rows: List<List<String>>): Boolean {
        val combined = (headers + rows.take(2).flatten()).joinToString(" ").lowercase()
        val hits = FEEDER_KEYWORDS.count { kw -> combined.contains(kw) }
        return hits >= 2
    }

    private fun normalizeFeederHeaders(headers: List<String>): List<String> {
        return headers.map { raw ->
            val low = raw.trim().lowercase()
            when {
                low.contains("feeder") -> "Feeder"
                low.contains("time") || low.contains("hr") -> "Time"
                low.contains("volt") || low == "kv" -> "Voltage (kV)"
                low.contains("amp") || low.contains("curr") -> "Current (A)"
                low == "mw" || low.contains("load") -> "Load (MW)"
                low.contains("trip") || low.contains("outage") -> "Tripping"
                low.contains("remark") -> "Remarks"
                else -> raw
            }
        }
    }

    companion object {
        private val HEADER_KEYWORDS = listOf(
            "date", "time", "item", "desc", "name", "qty", "quantity", "rate", "price",
            "amount", "total", "sr", "s.no", "sl", "unit", "feeder", "load", "voltage",
            "current", "mw", "kv", "remarks", "status", "bill", "tax", "gst",
            "दिनांक", "नाम", "मात्रा", "दर", "राशि", "कुल", "विवरण"
        )

        private val FEEDER_KEYWORDS = listOf(
            "feeder", "substation", "kv", "mw", "amp", "voltage", "tripping", "outage", "load", "bus"
        )
    }
}
