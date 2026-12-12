package com.example.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.example.data.model.CompressionLevel
import com.example.data.model.IdPhotoFormat
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class NormalizedStroke(
    val points: List<Pair<Float, Float>>, // 0f..1f relative to image width/height
    val colorArgb: Int,
    val widthFraction: Float, // stroke width as fraction of min(w, h)
    val smartBackgroundMatch: Boolean = false
)

data class CompressionStats(
    val beforeBytes: Long,
    val afterBytes: Long
) {
    val savedBytes: Long get() = (beforeBytes - afterBytes).coerceAtLeast(0L)
    val savedPercent: Int
        get() = if (beforeBytes > 0L) {
            ((savedBytes * 100L) / beforeBytes).toInt().coerceIn(0, 99)
        } else {
            0
        }
}

/**
 * Pure Android Bitmap & Canvas processing engine powering offline page editing:
 * Sign, Add Watermark, Smart Erase, Erase Marks, Restore Photo, Book Split,
 * Timestamp burn-in, ID Photo Sheet composer, and JPEG Compression.
 */
@Singleton
class PageEditEngine @Inject constructor(
    private val imageProcessor: ImageProcessor
) {

    fun applyStrokesToPage(
        sourceFile: File,
        targetFile: File,
        strokes: List<NormalizedStroke>
    ): Boolean {
        if (!sourceFile.exists() || strokes.isEmpty()) return false
        val mutable = decodeMutableBitmap(sourceFile) ?: return false
        return try {
            val canvas = Canvas(mutable)
            val w = mutable.width.toFloat()
            val h = mutable.height.toFloat()
            val minDim = minOf(w, h)

            strokes.forEach { stroke ->
                if (stroke.points.isEmpty()) return@forEach
                val resolvedColor = if (stroke.smartBackgroundMatch) {
                    sampleLocalPaperColor(mutable, stroke.points.first())
                } else {
                    stroke.colorArgb
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = resolvedColor
                    style = Paint.Style.STROKE
                    strokeWidth = (stroke.widthFraction * minDim).coerceIn(4f, 120f)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }

                if (stroke.points.size == 1) {
                    val (nx, ny) = stroke.points.first()
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(nx * w, ny * h, paint.strokeWidth / 2f, paint)
                } else {
                    val path = Path()
                    stroke.points.forEachIndexed { idx, (nx, ny) ->
                        val px = nx * w
                        val py = ny * h
                        if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    canvas.drawPath(path, paint)
                }
            }
            saveBitmapAtomically(mutable, targetFile, quality = 92)
        } finally {
            mutable.recycle()
        }
    }

    fun applyWatermarkToPage(
        sourceFile: File,
        targetFile: File,
        watermarkText: String,
        opacity: Float = 0.28f,
        angleDegrees: Float = -32f,
        tiled: Boolean = true
    ): Boolean {
        val cleanText = watermarkText.trim()
        if (!sourceFile.exists() || cleanText.isEmpty()) return false
        val mutable = decodeMutableBitmap(sourceFile) ?: return false
        return try {
            val canvas = Canvas(mutable)
            val w = mutable.width.toFloat()
            val h = mutable.height.toFloat()
            val alphaInt = (opacity.coerceIn(0.08f, 0.85f) * 255).toInt()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(alphaInt, 60, 72, 88)
                textSize = (minOf(w, h) * if (tiled) 0.055f else 0.085f).coerceIn(24f, 140f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }

            if (tiled) {
                val stepX = maxOf(paint.measureText(cleanText) * 1.55f, w / 3f)
                val stepY = maxOf(paint.textSize * 4.2f, h / 4f)
                var y = -h * 0.2f
                while (y < h * 1.25f) {
                    var x = -w * 0.2f
                    while (x < w * 1.25f) {
                        canvas.save()
                        canvas.rotate(angleDegrees, x, y)
                        canvas.drawText(cleanText, x, y, paint)
                        canvas.restore()
                        x += stepX
                    }
                    y += stepY
                }
            } else {
                canvas.save()
                canvas.rotate(angleDegrees, w / 2f, h / 2f)
                canvas.drawText(cleanText, w / 2f, h / 2f, paint)
                canvas.restore()
            }
            saveBitmapAtomically(mutable, targetFile, quality = 92)
        } finally {
            mutable.recycle()
        }
    }

    fun applyRestorePhotoFilter(
        sourceFile: File,
        targetFile: File,
        strength: Float = 0.65f
    ): Boolean {
        if (!sourceFile.exists()) return false
        val src = decodeMutableBitmap(sourceFile) ?: return false
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        return try {
            val s = strength.coerceIn(0.1f, 1.0f)
            val contrast = 1f + 0.28f * s
            val translate = (-0.5f * contrast + 0.5f) * 255f + 8f * s
            val contrastMatrix = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            val saturationMatrix = ColorMatrix().apply {
                setSaturation(1f + 0.18f * s)
            }
            contrastMatrix.postConcat(saturationMatrix)

            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(contrastMatrix)
            }
            canvas.drawBitmap(src, 0f, 0f, paint)
            saveBitmapAtomically(out, targetFile, quality = 93)
        } finally {
            src.recycle()
            out.recycle()
        }
    }

    fun applyTimestampToPage(
        sourceFile: File,
        targetFile: File,
        timestampText: String
    ): Boolean {
        if (!sourceFile.exists() || timestampText.isBlank()) return false
        val mutable = decodeMutableBitmap(sourceFile) ?: return false
        return try {
            val canvas = Canvas(mutable)
            val w = mutable.width.toFloat()
            val h = mutable.height.toFloat()
            val margin = (minOf(w, h) * 0.03f).coerceIn(16f, 64f)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = (minOf(w, h) * 0.032f).coerceIn(22f, 54f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val textWidth = textPaint.measureText(timestampText)
            val fm = textPaint.fontMetrics
            val textHeight = fm.descent - fm.ascent
            val padH = textPaint.textSize * 0.55f
            val padV = textPaint.textSize * 0.35f

            val rectRight = w - margin
            val rectBottom = h - margin
            val rectLeft = (rectRight - textWidth - padH * 2).coerceAtLeast(margin)
            val rectTop = (rectBottom - textHeight - padV * 2).coerceAtLeast(margin)

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(185, 20, 22, 25)
            }
            val corner = textPaint.textSize * 0.35f
            canvas.drawRoundRect(RectF(rectLeft, rectTop, rectRight, rectBottom), corner, corner, bgPaint)
            canvas.drawText(timestampText, rectLeft + padH, rectTop + padV - fm.ascent, textPaint)

            saveBitmapAtomically(mutable, targetFile, quality = 92)
        } finally {
            mutable.recycle()
        }
    }

    fun splitBookSpread(
        sourceFile: File,
        leftOutFile: File,
        rightOutFile: File
    ): Boolean {
        if (!sourceFile.exists()) return false
        val full = decodeMutableBitmap(sourceFile) ?: return false
        return try {
            val halfW = (full.width / 2).coerceAtLeast(1)
            val rightW = (full.width - halfW).coerceAtLeast(1)
            val leftBmp = Bitmap.createBitmap(full, 0, 0, halfW, full.height)
            val rightBmp = Bitmap.createBitmap(full, halfW, 0, rightW, full.height)
            try {
                val okLeft = saveBitmapAtomically(leftBmp, leftOutFile, quality = 92)
                val okRight = saveBitmapAtomically(rightBmp, rightOutFile, quality = 92)
                okLeft && okRight
            } finally {
                leftBmp.recycle()
                rightBmp.recycle()
            }
        } finally {
            full.recycle()
        }
    }

    fun createIdPhotoSheet(
        sourceFile: File,
        targetFile: File,
        format: IdPhotoFormat
    ): Boolean {
        if (!sourceFile.exists()) return false
        val raw = decodeMutableBitmap(sourceFile) ?: return false
        val targetAspect = format.aspectWidth / format.aspectHeight
        val cropped = centerCropToAspect(raw, targetAspect)
        raw.recycle()

        // Print-ready A4 landscape/portrait sheet (1654 x 2339 @ 200dpi scaled cleanly to 1240 x 1754)
        val sheetW = 1240
        val sheetH = 1754
        val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(sheet)
            canvas.drawColor(Color.WHITE)

            val outerMargin = 64
            val gap = 28
            val cols = format.columns
            val rows = format.rows
            val cellW = (sheetW - outerMargin * 2 - gap * (cols - 1)) / cols
            val cellH = (cellW / targetAspect).toInt().coerceAtMost((sheetH - outerMargin * 2 - gap * (rows - 1)) / rows)
            val adjustedCellW = (cellH * targetAspect).toInt()
            val gridW = adjustedCellW * cols + gap * (cols - 1)
            val startX = (sheetW - gridW) / 2
            val startY = outerMargin + 40

            val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(110, 148, 163, 184)
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val left = startX + c * (adjustedCellW + gap)
                    val top = startY + r * (cellH + gap)
                    val rect = Rect(left, top, left + adjustedCellW, top + cellH)
                    canvas.drawBitmap(cropped, null, rect, photoPaint)
                    canvas.drawRect(rect, borderPaint)
                }
            }
            saveBitmapAtomically(sheet, targetFile, quality = 94)
        } finally {
            cropped.recycle()
            sheet.recycle()
        }
    }

    fun compressPageJpeg(
        sourceFile: File,
        targetFile: File,
        level: CompressionLevel
    ): CompressionStats? {
        if (!sourceFile.exists()) return null
        val beforeBytes = sourceFile.length()
        val decoded = imageProcessor.decodeSampledBitmap(
            file = sourceFile,
            reqWidth = level.maxDimensionPx,
            reqHeight = level.maxDimensionPx
        ) ?: return null
        return try {
            val saved = saveBitmapAtomically(decoded, targetFile, quality = level.jpegQuality)
            if (!saved) null else CompressionStats(beforeBytes = beforeBytes, afterBytes = targetFile.length())
        } finally {
            decoded.recycle()
        }
    }

    private fun sampleLocalPaperColor(bitmap: Bitmap, normPoint: Pair<Float, Float>): Int {
        val cx = (normPoint.first * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val cy = (normPoint.second * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val offsets = listOf(-24, -12, 12, 24)
        var bestLuma = -1.0
        var bestColor = Color.WHITE
        for (dx in offsets) {
            for (dy in offsets) {
                val x = (cx + dx).coerceIn(0, bitmap.width - 1)
                val y = (cy + dy).coerceIn(0, bitmap.height - 1)
                val px = bitmap.getPixel(x, y)
                val luma = 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                if (luma > bestLuma) {
                    bestLuma = luma
                    bestColor = px
                }
            }
        }
        return if (bestLuma > 135.0) bestColor else Color.WHITE
    }

    private fun centerCropToAspect(src: Bitmap, targetAspect: Float): Bitmap {
        val srcAspect = src.width.toFloat() / src.height.toFloat().coerceAtLeast(1f)
        val cropW: Int
        val cropH: Int
        if (srcAspect > targetAspect) {
            cropH = src.height
            cropW = (src.height * targetAspect).toInt().coerceIn(1, src.width)
        } else {
            cropW = src.width
            cropH = (src.width / targetAspect).toInt().coerceIn(1, src.height)
        }
        val x = ((src.width - cropW) / 2).coerceAtLeast(0)
        // Slight upward bias for portraits so head/eyes stay well-framed
        val y = ((src.height - cropH) / 3).coerceIn(0, (src.height - cropH).coerceAtLeast(0))
        return Bitmap.createBitmap(src, x, y, cropW, cropH)
    }

    private fun decodeMutableBitmap(file: File): Bitmap? {
        val sampled = imageProcessor.decodeSampledBitmap(
            file = file,
            reqWidth = ImageProcessor.MAX_EDIT_DIMENSION_PX,
            reqHeight = ImageProcessor.MAX_EDIT_DIMENSION_PX
        ) ?: return null
        return if (sampled.isMutable && sampled.config == Bitmap.Config.ARGB_8888) {
            sampled
        } else {
            val copy = sampled.copy(Bitmap.Config.ARGB_8888, true)
            sampled.recycle()
            copy
        }
    }

    private fun saveBitmapAtomically(bitmap: Bitmap, targetFile: File, quality: Int): Boolean {
        targetFile.parentFile?.mkdirs()
        val temp = File(targetFile.parentFile, "${targetFile.name}.edit.tmp")
        return try {
            FileOutputStream(temp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            if (targetFile.exists()) targetFile.delete()
            if (temp.renameTo(targetFile)) {
                true
            } else {
                temp.copyTo(targetFile, overwrite = true)
                temp.delete()
                true
            }
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    companion object {
        fun calculateBookSplitWidths(fullWidth: Int): Pair<Int, Int> {
            val left = (fullWidth / 2).coerceAtLeast(1)
            val right = (fullWidth - left).coerceAtLeast(1)
            return left to right
        }

        fun calculateCompressionSavingsPercent(beforeBytes: Long, afterBytes: Long): Int {
            if (beforeBytes <= 0L) return 0
            val saved = (beforeBytes - afterBytes).coerceAtLeast(0L)
            return ((saved * 100L) / beforeBytes).toInt().coerceIn(0, 99)
        }
    }
}
