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

    /**
     * Suppresses whiteboard/projector glare hotspots using highlight roll-off (pulling blown-out
     * low-saturation reflections down instead of boosting brightness) while deepening marker and
     * slide text contrast in horizontal strips.
     */
    fun applyWhiteboardGlareFilter(
        sourceFile: File,
        targetFile: File,
        isSlides: Boolean = false
    ): Boolean {
        if (!sourceFile.exists()) return false
        val src = decodeMutableBitmap(sourceFile) ?: return false
        return try {
            val w = src.width
            val h = src.height
            val stripH = 64
            val buf = IntArray(w * minOf(stripH, h))
            val glareKnee = if (isSlides) 212 else 206
            val contrast = if (isSlides) 1.24f else 1.34f
            val satBoost = if (isSlides) 1.22f else 1.32f

            var y = 0
            while (y < h) {
                val rows = minOf(stripH, h - y)
                val count = w * rows
                src.getPixels(buf, 0, w, 0, y, w, rows)
                for (i in 0 until count) {
                    val px = buf[i]
                    var r = (px shr 16) and 0xFF
                    var g = (px shr 8) and 0xFF
                    var b = px and 0xFF

                    // Local contrast & ink vibrancy boost around mid-point first
                    val cr = ((r - 128f) * contrast + 122f).coerceIn(0f, 255f)
                    val cg = ((g - 128f) * contrast + 122f).coerceIn(0f, 255f)
                    val cb = ((b - 128f) * contrast + 122f).coerceIn(0f, 255f)

                    val gray = 0.299f * cr + 0.587f * cg + 0.114f * cb
                    var nr = (gray + (cr - gray) * satBoost).coerceIn(0f, 255f)
                    var ng = (gray + (cg - gray) * satBoost).coerceIn(0f, 255f)
                    var nb = (gray + (cb - gray) * satBoost).coerceIn(0f, 255f)

                    // Highlight glare roll-off AFTER contrast stretch so specular hotspots stay suppressed
                    val postMax = maxOf(nr, maxOf(ng, nb))
                    val postMin = minOf(nr, minOf(ng, nb))
                    val postChroma = postMax - postMin
                    val postLuma = 0.299f * nr + 0.587f * ng + 0.114f * nb
                    if (postLuma > glareKnee && postChroma < 42f) {
                        val excess = postLuma - glareKnee
                        val compressed = glareKnee + excess * 0.42f
                        val scale = compressed / postLuma.coerceAtLeast(1f)
                        nr = (nr * scale).coerceIn(0f, 255f)
                        ng = (ng * scale).coerceIn(0f, 255f)
                        nb = (nb * scale).coerceIn(0f, 255f)
                    }

                    buf[i] = (0xFF shl 24) or (nr.toInt() shl 16) or (ng.toInt() shl 8) or nb.toInt()
                }
                src.setPixels(buf, 0, w, 0, y, w, rows)
                y += rows
            }
            ImageProcessor.writeBitmapAtomically(src, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            src.recycle()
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
        // QLY-01: Lossless EXIF rotation for orthogonal JPEG turns (zero pixel re-encode)
        if (normalized % 90 == 0 && ImageProcessor.isJpegFile(sourceFile)) {
            return try {
                if (sourceFile.canonicalPath == targetFile.canonicalPath) {
                    imageProcessor.rotateImageLosslessExif(targetFile, normalized)
                } else {
                    targetFile.parentFile?.mkdirs()
                    val temp = File(targetFile.parentFile, "${targetFile.name}.${System.nanoTime()}.tmp")
                    sourceFile.copyTo(temp, overwrite = true)
                    if (imageProcessor.rotateImageLosslessExif(temp, normalized)) {
                        ImageProcessor.replaceFileAtomically(temp, targetFile)
                    } else {
                        temp.delete()
                        false
                    }
                }
            } catch (_: Exception) {
                false
            }
        }
        val src = decodeMutableBitmap(sourceFile) ?: return false
        var rotated: Bitmap? = null
        return try {
            val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
            rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            ImageProcessor.writeBitmapAtomically(rotated, targetFile, quality = 95)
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
