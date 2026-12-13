package com.example.data.model

import kotlinx.serialization.Serializable

@Serializable
data class OcrBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

@Serializable
data class OcrWordData(
    val text: String,
    val box: OcrBox
)

/**
 * Represents one OCR text element/line with real bounding box coordinates.
 * [confidence] is populated only when ML Kit returns a genuine score (Latin);
 * it stays null for scripts where ML Kit does not emit confidence (e.g. Devanagari).
 */
@Serializable
data class OcrBlockData(
    val id: String,
    val text: String,
    val box: OcrBox? = null,
    val confidence: Float? = null,
    val pageIndex: Int = 0,
    val words: List<OcrWordData> = emptyList()
)

@Serializable
data class TableData(
    val headers: List<String>,
    val rows: List<List<String>>,
    val titleHint: String? = null,
    val templateUsed: String? = null
) {
    val columnCount: Int
        get() = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)

    val rowCount: Int
        get() = rows.size

    fun isEmpty(): Boolean = headers.all { it.isBlank() } && rows.all { row -> row.all { it.isBlank() } }

    fun normalized(): TableData {
        val cols = columnCount.coerceAtLeast(1)
        val normHeaders = (0 until cols).map { i -> headers.getOrElse(i) { "Col ${i + 1}" } }
        val normRows = rows.map { row -> (0 until cols).map { i -> row.getOrElse(i) { "" } } }
        return copy(headers = normHeaders, rows = normRows)
    }

    fun toPlainSearchText(): String {
        val sb = StringBuilder()
        if (headers.isNotEmpty()) {
            sb.append(headers.joinToString(" | "))
            sb.append('\n')
        }
        rows.forEach { row ->
            sb.append(row.joinToString(" | "))
            sb.append('\n')
        }
        return sb.toString().trim()
    }

    fun toTabSeparatedText(): String {
        val lines = mutableListOf<String>()
        if (headers.any { it.isNotBlank() }) {
            lines.add(headers.joinToString("\t"))
        }
        rows.forEach { row ->
            lines.add(row.joinToString("\t"))
        }
        return lines.joinToString("\n")
    }
}

enum class BarcodeKind {
    URL,
    UPI,
    PHONE,
    EMAIL,
    TEXT
}

data class BarcodeDetection(
    val rawValue: String,
    val displayValue: String,
    val formatLabel: String,
    val kind: BarcodeKind
)
