package com.example.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.data.model.PageNumberPosition
import com.example.data.model.PageNumberStyle
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class QuestionItem(
    val numberLabel: String,
    val promptText: String
)

data class PdfInfoSummary(
    val documentId: Long,
    val title: String,
    val pageCount: Int,
    val totalBytes: Long,
    val primaryWidthPx: Int,
    val primaryHeightPx: Int,
    val wordCount: Int,
    val isLocked: Boolean,
    val folderName: String?,
    val updatedAt: Long
)

/**
 * Pure-Kotlin + native Android Graphics offline PDF and capture enhancement engine:
 * Split range parsing, page number stamping, grayscale print-ready filtering, whiteboard/slide
 * glare cleanup, batch page rotation, and numbered Question Set extraction.
 */
@Singleton
class PdfToolsEngine @Inject constructor(
    private val imageProcessor: ImageProcessor
) {

    fun applyPageNumberStamp(
        sourceFile: File,
        targetFile: File,
        label: String,
        position: PageNumberPosition
    ): Boolean {
        if (!sourceFile.exists() || label.isBlank()) return false
        val mutable = decodeMutableBitmap(sourceFile) ?: return false
        return try {
            val canvas = Canvas(mutable)
            val w = mutable.width.toFloat()
            val h = mutable.height.toFloat()
            val minDim = minOf(w, h)
            val margin = (minDim * 0.032f).coerceIn(18f, 68f)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(230, 30, 41, 59)
                textSize = (minDim * 0.028f).coerceIn(20f, 48f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val textW = textPaint.measureText(label)
            val fm = textPaint.fontMetrics
            val textH = fm.descent - fm.ascent
            val padH = textPaint.textSize * 0.5f
            val padV = textPaint.textSize * 0.28f
            val pillW = textW + padH * 2
            val pillH = textH + padV * 2

            val left = when (position) {
                PageNumberPosition.BOTTOM_CENTER -> (w - pillW) / 2f
                PageNumberPosition.BOTTOM_RIGHT, PageNumberPosition.TOP_RIGHT -> (w - margin - pillW).coerceAtLeast(margin)
            }
            val top = when (position) {
                PageNumberPosition.TOP_RIGHT -> margin
                PageNumberPosition.BOTTOM_CENTER, PageNumberPosition.BOTTOM_RIGHT -> (h - margin - pillH).coerceAtLeast(margin)
            }

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(215, 248, 250, 252)
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(90, 100, 116, 139)
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            val rect = RectF(left, top, left + pillW, top + pillH)
            val radius = pillH / 2f
            canvas.drawRoundRect(rect, radius, radius, bgPaint)
            canvas.drawRoundRect(rect, radius, radius, borderPaint)
            canvas.drawText(label, left + padH, top + padV - fm.ascent, textPaint)

            ImageProcessor.writeBitmapAtomically(mutable, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            mutable.recycle()
        }
    }

    fun applyGrayscaleDocumentFilter(
        sourceFile: File,
        targetFile: File
    ): Boolean {
        if (!sourceFile.exists()) return false
        val src = decodeMutableBitmap(sourceFile) ?: return false
        var out: Bitmap? = null
        return try {
            out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val grayMatrix = ColorMatrix().apply { setSaturation(0f) }
            val contrast = 1.28f
            val translate = (-0.5f * contrast + 0.5f) * 255f + 12f
            val contrastMatrix = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            grayMatrix.postConcat(contrastMatrix)

            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(grayMatrix)
            }
            canvas.drawBitmap(src, 0f, 0f, paint)
            ImageProcessor.writeBitmapAtomically(out, targetFile, quality = 90)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            src.recycle()
            out?.recycle()
        }
    }

    fun applyWhiteboardGlareFilter(
        sourceFile: File,
        targetFile: File,
        isSlides: Boolean = false
    ): Boolean {
        if (!sourceFile.exists()) return false
        val src = decodeMutableBitmap(sourceFile) ?: return false
        var out: Bitmap? = null
        return try {
            out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val contrast = if (isSlides) 1.22f else 1.32f
            val brightness = if (isSlides) 10f else 18f
            val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
            val matrix = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            val sat = ColorMatrix().apply { setSaturation(if (isSlides) 1.18f else 1.25f) }
            matrix.postConcat(sat)

            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
            canvas.drawBitmap(src, 0f, 0f, paint)
            ImageProcessor.writeBitmapAtomically(out, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            src.recycle()
            out?.recycle()
        }
    }

    fun rotateFileByDegrees(
        sourceFile: File,
        targetFile: File,
        degrees: Int
    ): Boolean {
        if (!sourceFile.exists()) return false
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) {
            return if (sourceFile.canonicalPath == targetFile.canonicalPath) {
                true
            } else {
                try {
                    targetFile.parentFile?.mkdirs()
                    val temp = File(targetFile.parentFile, "${targetFile.name}.${System.nanoTime()}.tmp")
                    sourceFile.copyTo(temp, overwrite = true)
                    ImageProcessor.replaceFileAtomically(temp, targetFile)
                } catch (_: Exception) {
                    false
                }
            }
        }
        val src = decodeMutableBitmap(sourceFile) ?: return false
        var rotated: Bitmap? = null
        return try {
            val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
            rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            ImageProcessor.writeBitmapAtomically(rotated, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            src.recycle()
            if (rotated != null && rotated !== src) rotated.recycle()
        }
    }

    private fun decodeMutableBitmap(file: File): Bitmap? {
        val sampled = imageProcessor.decodeSampledBitmap(
            file = file,
            reqWidth = ImageProcessor.MAX_EDIT_DIMENSION_PX,
            reqHeight = ImageProcessor.MAX_EDIT_DIMENSION_PX,
            preferredConfig = Bitmap.Config.ARGB_8888
        ) ?: return null
        return if (sampled.isMutable && sampled.config == Bitmap.Config.ARGB_8888) {
            sampled
        } else {
            try {
                val copy = sampled.copy(Bitmap.Config.ARGB_8888, true)
                sampled.recycle()
                copy
            } catch (_: OutOfMemoryError) {
                sampled.recycle()
                null
            }
        }
    }

    companion object {
        private val QUESTION_START_REGEX = Regex(
            """^\s*(?:Q\.?\s*(\d+)|Question\s+(\d+)|(\d{1,3})\s*[.)]|\((\d{1,3})\))\s*(.*)$""",
            RegexOption.IGNORE_CASE
        )

        /**
         * Parses range expressions like "1-3, 4-5, 6" into validated 1-based page index groups.
         * Completely out-of-bounds ranges (e.g. "5-8" on a 3-page document) are rejected rather
         * than silently clamped onto the last page.
         */
        fun parseSplitRanges(spec: String, totalPages: Int): List<List<Int>> {
            if (totalPages <= 0 || spec.isBlank()) return emptyList()
            val groups = mutableListOf<List<Int>>()
            val segments = spec.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
            for (seg in segments) {
                if (seg.contains('-')) {
                    val parts = seg.split('-').map { it.trim().toIntOrNull() }
                    if (parts.size == 2 && parts[0] != null && parts[1] != null) {
                        val rawLow = minOf(parts[0]!!, parts[1]!!)
                        val rawHigh = maxOf(parts[0]!!, parts[1]!!)
                        // Reject ranges completely outside 1..totalPages
                        if (rawLow > totalPages || rawHigh < 1) {
                            continue
                        }
                        val start = rawLow.coerceIn(1, totalPages)
                        val end = rawHigh.coerceIn(1, totalPages)
                        groups.add((start..end).toList())
                    }
                } else {
                    val single = seg.toIntOrNull()
                    if (single != null && single in 1..totalPages) {
                        groups.add(listOf(single))
                    }
                }
            }
            return groups
        }

        /**
         * Splits 1..totalPages into fixed-size chunks (e.g., 5 pages with chunkSize 2 -> [1,2], [3,4], [5]).
         */
        fun splitEveryNPages(totalPages: Int, chunkSize: Int): List<List<Int>> {
            if (totalPages <= 0 || chunkSize <= 0) return emptyList()
            return (1..totalPages).chunked(chunkSize)
        }

        fun formatPageNumberLabel(
            pageNumberOneBased: Int,
            totalPages: Int,
            style: PageNumberStyle
        ): String = when (style) {
            PageNumberStyle.SIMPLE -> "$pageNumberOneBased"
            PageNumberStyle.PAGE_PREFIX -> "Page $pageNumberOneBased"
            PageNumberStyle.OF_TOTAL -> "$pageNumberOneBased / $totalPages"
        }

        fun computeRemainingIndices(totalPages: Int, indicesToRemoveOneBased: Set<Int>): List<Int> {
            if (totalPages <= 0) return emptyList()
            return (1..totalPages).filter { it !in indicesToRemoveOneBased }
        }

        /**
         * Extracts numbered questions from raw OCR text for Question Set mode.
         */
        fun extractQuestionItems(rawOcrText: String): List<QuestionItem> {
            if (rawOcrText.isBlank()) return emptyList()
            val lines = rawOcrText.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val items = mutableListOf<QuestionItem>()
            var currentLabel: String? = null
            val currentBody = StringBuilder()

            fun flushCurrent() {
                val label = currentLabel ?: return
                val body = currentBody.toString().trim()
                if (body.isNotEmpty()) {
                    items.add(QuestionItem(numberLabel = label, promptText = body))
                }
                currentLabel = null
                currentBody.clear()
            }

            for (line in lines) {
                val match = QUESTION_START_REGEX.matchEntire(line)
                if (match != null) {
                    flushCurrent()
                    val num = match.groupValues.subList(1, 5).firstOrNull { it.isNotEmpty() } ?: "${items.size + 1}"
                    val rest = match.groupValues[5].trim()
                    currentLabel = "Q$num"
                    if (rest.isNotEmpty()) currentBody.append(rest)
                } else if (currentLabel != null) {
                    if (currentBody.isNotEmpty()) currentBody.append("\n")
                    currentBody.append(line)
                }
            }
            flushCurrent()
            return items
        }

        fun formatQuestionSetMarkdown(items: List<QuestionItem>): String {
            if (items.isEmpty()) return ""
            return items.joinToString("\n\n") { "${it.numberLabel}. ${it.promptText}" }
        }
    }
}
