package com.example.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.example.data.model.CompressionLevel
import com.example.data.model.IdPhotoFormat
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class NormalizedStroke(
    val points: List<Pair<Float, Float>>, // 0f..1f relative to image width/height
    val colorArgb: Int,
    val widthFraction: Float, // stroke width as fraction of min(w, h)
    val smartBackgroundMatch: Boolean = false,
    val isRedactionOrErase: Boolean = false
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
 * Sign & reusable transparent signatures, Add Watermark, continuous background-blended
 * Smart Erase / Mark Removal, multi-stage Photo Restoration (auto white-balance + bilateral
 * denoising + unsharp mask), spine-shadow-compensated Book Split, Timestamp burn-in,
 * ID Photo Sheet composer, and JPEG Compression.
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
        var eraseReference: Bitmap? = null
        return try {
            val canvas = Canvas(mutable)
            val w = mutable.width.toFloat()
            val h = mutable.height.toFloat()
            val minDim = minOf(w, h)
            val hasSmartErase = strokes.any { it.smartBackgroundMatch && it.points.isNotEmpty() }
            if (hasSmartErase) {
                // Snapshot unmodified pixels once so consecutive erase dabs never smear previous dabs
                eraseReference = mutable.copy(Bitmap.Config.ARGB_8888, false)
            }

            strokes.forEach { stroke ->
                if (stroke.points.isEmpty()) return@forEach
                val strokeW = (stroke.widthFraction * minDim).coerceIn(4f, 120f)
                if (stroke.smartBackgroundMatch) {
                    applyAdaptiveBackgroundEraseStroke(
                        sampleSource = eraseReference ?: mutable,
                        canvas = canvas,
                        points = stroke.points,
                        strokeWidthPx = strokeW
                    )
                } else {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = stroke.colorArgb
                        style = Paint.Style.STROKE
                        strokeWidth = strokeW
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }

                    if (stroke.points.size == 1) {
                        val (nx, ny) = stroke.points.first()
                        paint.style = Paint.Style.FILL
                        canvas.drawCircle(nx * w, ny * h, strokeW / 2f, paint)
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
            }
            ImageProcessor.writeBitmapAtomically(mutable, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            eraseReference?.recycle()
            mutable.recycle()
        }
    }

    /**
     * Renders user-drawn signature strokes onto a tight, transparent PNG suitable for reuse
     * across documents.
     */
    fun renderSignatureToTransparentPng(
        strokes: List<NormalizedStroke>,
        targetPngFile: File,
        canvasWidth: Int = 720,
        canvasHeight: Int = 320
    ): Boolean {
        val valid = strokes.filter { it.points.isNotEmpty() && !it.smartBackgroundMatch }
        if (valid.isEmpty()) return false
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        valid.forEach { s ->
            s.points.forEach { (x, y) ->
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
            }
        }
        val spanX = (maxX - minX).coerceAtLeast(0.05f)
        val spanY = (maxY - minY).coerceAtLeast(0.05f)
        val bmp = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bmp)
            val pad = 28f
            val availW = canvasWidth - pad * 2
            val availH = canvasHeight - pad * 2
            val scale = minOf(availW / spanX, availH / spanY)
            val drawnW = spanX * scale
            val drawnH = spanY * scale
            val offsetX = (canvasWidth - drawnW) / 2f
            val offsetY = (canvasHeight - drawnH) / 2f

            valid.forEach { stroke ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.colorArgb
                    style = Paint.Style.STROKE
                    strokeWidth = (stroke.widthFraction * 680f).coerceIn(4f, 22f)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                if (stroke.points.size == 1) {
                    val (nx, ny) = stroke.points.first()
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(
                        offsetX + (nx - minX) * scale,
                        offsetY + (ny - minY) * scale,
                        paint.strokeWidth / 2f,
                        paint
                    )
                } else {
                    val path = Path()
                    stroke.points.forEachIndexed { idx, (nx, ny) ->
                        val px = offsetX + (nx - minX) * scale
                        val py = offsetY + (ny - minY) * scale
                        if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    canvas.drawPath(path, paint)
                }
            }
            ImageProcessor.writeBitmapAtomically(
                bitmap = bmp,
                targetFile = targetPngFile,
                quality = 100,
                format = Bitmap.CompressFormat.PNG
            )
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Stamps a saved transparent PNG signature onto a page at the given normalized [centerX]/[centerY]
     * and [widthFraction].
     */
    fun stampTransparentOverlay(
        sourceFile: File,
        overlayPngFile: File,
        targetFile: File,
        centerX: Float = 0.74f,
        centerY: Float = 0.84f,
        widthFraction: Float = 0.34f
    ): Boolean {
        if (!sourceFile.exists() || !overlayPngFile.exists()) return false
        val mutable = decodeMutableBitmap(sourceFile) ?: return false
        val overlay = BitmapFactory.decodeFile(overlayPngFile.absolutePath) ?: run {
            mutable.recycle()
            return false
        }
        return try {
            val canvas = Canvas(mutable)
            val targetW = (mutable.width * widthFraction.coerceIn(0.12f, 0.75f))
            val aspect = overlay.height.toFloat() / overlay.width.toFloat().coerceAtLeast(1f)
            val targetH = targetW * aspect
            val left = (centerX * mutable.width - targetW / 2f).coerceIn(0f, (mutable.width - targetW).coerceAtLeast(0f))
            val top = (centerY * mutable.height - targetH / 2f).coerceIn(0f, (mutable.height - targetH).coerceAtLeast(0f))
            val dest = RectF(left, top, left + targetW, top + targetH)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(overlay, null, dest, paint)
            ImageProcessor.writeBitmapAtomically(mutable, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            overlay.recycle()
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
            ImageProcessor.writeBitmapAtomically(mutable, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            mutable.recycle()
        }
    }

    /**
     * Multi-stage offline photo restoration:
     * 1. Percentile white-balance & tonal histogram stretch (corrects faded/yellowed prints).
     * 2. Edge-preserving 3x3 bilateral smoothing (reduces grain/speckle without blurring edges).
     * 3. Unsharp-mask micro-contrast sharpening for crisp detail recovery.
     */
    fun applyRestorePhotoFilter(
        sourceFile: File,
        targetFile: File,
        strength: Float = 0.65f
    ): Boolean {
        if (!sourceFile.exists()) return false
        val src = decodeMutableBitmap(sourceFile) ?: return false
        var out: Bitmap? = null
        return try {
            val w = src.width
            val h = src.height
            val s = strength.coerceIn(0.15f, 1.0f)

            // Stage 1: Compute per-channel 2% / 98% percentiles on a strided sample
            val histR = IntArray(256)
            val histG = IntArray(256)
            val histB = IntArray(256)
            val rowBuf = IntArray(w)
            val stepY = max(1, h / 240)
            val stepX = max(1, w / 240)
            var samples = 0
            var sy = 0
            while (sy < h) {
                src.getPixels(rowBuf, 0, w, 0, sy, w, 1)
                var sx = 0
                while (sx < w) {
                    val px = rowBuf[sx]
                    histR[(px shr 16) and 0xFF]++
                    histG[(px shr 8) and 0xFF]++
                    histB[px and 0xFF]++
                    samples++
                    sx += stepX
                }
                sy += stepY
            }
            val (lowR, highR) = percentileBounds(histR, samples, 0.02f, 0.98f)
            val (lowG, highG) = percentileBounds(histG, samples, 0.02f, 0.98f)
            val (lowB, highB) = percentileBounds(histB, samples, 0.02f, 0.98f)

            val lutR = buildStretchLut(lowR, highR, s)
            val lutG = buildStretchLut(lowG, highG, s)
            val lutB = buildStretchLut(lowB, highB, s)

            // Stage 2 & 3: Strip-based edge-preserving denoise + unsharp mask
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val prevRow = IntArray(w)
            val currRow = IntArray(w)
            val nextRow = IntArray(w)
            val outRow = IntArray(w)
            val sharpAmount = 0.55f * s
            val rangeThreshold = (28 + (18 * s)).toInt()

            for (y in 0 until h) {
                val yPrev = (y - 1).coerceAtLeast(0)
                val yNext = (y + 1).coerceAtMost(h - 1)
                src.getPixels(prevRow, 0, w, 0, yPrev, w, 1)
                src.getPixels(currRow, 0, w, 0, y, w, 1)
                src.getPixels(nextRow, 0, w, 0, yNext, w, 1)

                for (x in 0 until w) {
                    val xm = (x - 1).coerceAtLeast(0)
                    val xp = (x + 1).coerceAtMost(w - 1)

                    val c = currRow[x]
                    val cr = lutR[(c shr 16) and 0xFF]
                    val cg = lutG[(c shr 8) and 0xFF]
                    val cb = lutB[c and 0xFF]

                    // 4-neighbor edge-preserving bilateral average + 4-neighbor blur for unsharp mask
                    val n0 = prevRow[x]
                    val n1 = nextRow[x]
                    val n2 = currRow[xm]
                    val n3 = currRow[xp]

                    var sumR = cr * 2
                    var sumG = cg * 2
                    var sumB = cb * 2
                    var weightSum = 2

                    var blurR = cr
                    var blurG = cg
                    var blurB = cb

                    val rangeLimit = rangeThreshold * 3

                    // Unrolled 4-neighbor bilateral check (zero per-pixel heap allocations!)
                    val n0r = lutR[(n0 shr 16) and 0xFF]
                    val n0g = lutG[(n0 shr 8) and 0xFF]
                    val n0b = lutB[n0 and 0xFF]
                    blurR += n0r; blurG += n0g; blurB += n0b
                    if (abs(n0r - cr) + abs(n0g - cg) + abs(n0b - cb) < rangeLimit) {
                        sumR += n0r; sumG += n0g; sumB += n0b; weightSum++
                    }

                    val n1r = lutR[(n1 shr 16) and 0xFF]
                    val n1g = lutG[(n1 shr 8) and 0xFF]
                    val n1b = lutB[n1 and 0xFF]
                    blurR += n1r; blurG += n1g; blurB += n1b
                    if (abs(n1r - cr) + abs(n1g - cg) + abs(n1b - cb) < rangeLimit) {
                        sumR += n1r; sumG += n1g; sumB += n1b; weightSum++
                    }

                    val n2r = lutR[(n2 shr 16) and 0xFF]
                    val n2g = lutG[(n2 shr 8) and 0xFF]
                    val n2b = lutB[n2 and 0xFF]
                    blurR += n2r; blurG += n2g; blurB += n2b
                    if (abs(n2r - cr) + abs(n2g - cg) + abs(n2b - cb) < rangeLimit) {
                        sumR += n2r; sumG += n2g; sumB += n2b; weightSum++
                    }

                    val n3r = lutR[(n3 shr 16) and 0xFF]
                    val n3g = lutG[(n3 shr 8) and 0xFF]
                    val n3b = lutB[n3 and 0xFF]
                    blurR += n3r; blurG += n3g; blurB += n3b
                    if (abs(n3r - cr) + abs(n3g - cg) + abs(n3b - cb) < rangeLimit) {
                        sumR += n3r; sumG += n3g; sumB += n3b; weightSum++
                    }

                    val denR = sumR / weightSum
                    val denG = sumG / weightSum
                    val denB = sumB / weightSum

                    val avgBlurR = blurR / 5
                    val avgBlurG = blurG / 5
                    val avgBlurB = blurB / 5

                    val finalR = (denR + ((denR - avgBlurR) * sharpAmount).toInt()).coerceIn(0, 255)
                    val finalG = (denG + ((denG - avgBlurG) * sharpAmount).toInt()).coerceIn(0, 255)
                    val finalB = (denB + ((denB - avgBlurB) * sharpAmount).toInt()).coerceIn(0, 255)
                    outRow[x] = (0xFF shl 24) or (finalR shl 16) or (finalG shl 8) or finalB
                }
                out.setPixels(outRow, 0, w, 0, y, w, 1)
            }

            ImageProcessor.writeBitmapAtomically(out, targetFile, quality = 93)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            src.recycle()
            out?.recycle()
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

            ImageProcessor.writeBitmapAtomically(mutable, targetFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            mutable.recycle()
        }
    }

    /**
     * Splits a two-page book spread at the darkest spine valley near the horizontal midpoint
     * and applies smooth spine-gutter shadow compensation along the inner crease of both pages.
     */
    fun splitBookSpread(
        sourceFile: File,
        leftOutFile: File,
        rightOutFile: File
    ): Boolean {
        if (!sourceFile.exists()) return false
        val full = decodeMutableBitmap(sourceFile) ?: return false
        var leftBmp: Bitmap? = null
        var rightBmp: Bitmap? = null
        return try {
            if (full.width < 2 || full.height < 1) return false
            val splitX = findBookSpineSplitX(full)
            val rightW = (full.width - splitX).coerceAtLeast(1)
            leftBmp = Bitmap.createBitmap(full, 0, 0, splitX, full.height)
            rightBmp = Bitmap.createBitmap(full, splitX, 0, rightW, full.height)
            compensateSpineShadow(leftBmp, spineOnRight = true)
            compensateSpineShadow(rightBmp, spineOnRight = false)
            val okLeft = ImageProcessor.writeBitmapAtomically(leftBmp, leftOutFile, quality = 92)
            val okRight = ImageProcessor.writeBitmapAtomically(rightBmp, rightOutFile, quality = 92)
            okLeft && okRight
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            leftBmp?.recycle()
            rightBmp?.recycle()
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
        var cropped: Bitmap? = null
        var sheet: Bitmap? = null
        return try {
            val targetAspect = format.aspectWidth / format.aspectHeight
            cropped = centerCropToAspect(raw, targetAspect)
            raw.recycle()

            val sheetW = 1240
            val sheetH = 1754
            sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet)
            canvas.drawColor(Color.WHITE)

            val outerMargin = 64
            val gap = 28
            val cols = format.columns
            val rows = format.rows
            val cellW = (sheetW - outerMargin * 2 - gap * (cols - 1)) / cols
            val cellH = (cellW / targetAspect).toInt()
                .coerceAtMost((sheetH - outerMargin * 2 - gap * (rows - 1)) / rows)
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
            ImageProcessor.writeBitmapAtomically(sheet, targetFile, quality = 94)
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            if (!raw.isRecycled) raw.recycle()
            cropped?.let { if (!it.isRecycled) it.recycle() }
            sheet?.let { if (!it.isRecycled) it.recycle() }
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
            val saved = ImageProcessor.writeBitmapAtomically(
                bitmap = decoded,
                targetFile = targetFile,
                quality = level.jpegQuality
            )
            if (!saved) null else CompressionStats(beforeBytes = beforeBytes, afterBytes = targetFile.length())
        } finally {
            decoded.recycle()
        }
    }

    /**
     * Continuous local-ring background-blended erase stroke: samples surrounding untouched paper
     * pixels from [sampleSource] outside the brush radius and applies a two-pass feathered dab
     * using median-anchored outlier rejection so erased marks match cream, colored, and dark papers.
     */
    private fun applyAdaptiveBackgroundEraseStroke(
        sampleSource: Bitmap,
        canvas: Canvas,
        points: List<Pair<Float, Float>>,
        strokeWidthPx: Float
    ) {
        val w = sampleSource.width.toFloat()
        val h = sampleSource.height.toFloat()
        val radius = (strokeWidthPx / 2f).coerceAtLeast(3f)
        val stepPx = max(4f, radius * 0.45f)
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        fun dabAt(px: Float, py: Float) {
            val bg = sampleLocalRingPaperColor(
                bitmap = sampleSource,
                cx = px.toInt(),
                cy = py.toInt(),
                ringRadiusPx = (radius * 1.55f).toInt().coerceAtLeast(12)
            )
            // Soft outer feather blends boundary seamlessly into paper texture
            outerPaint.color = Color.argb(128, Color.red(bg), Color.green(bg), Color.blue(bg))
            innerPaint.color = bg
            canvas.drawCircle(px, py, radius * 1.15f, outerPaint)
            canvas.drawCircle(px, py, radius * 0.88f, innerPaint)
        }

        if (points.size == 1) {
            val (nx, ny) = points.first()
            dabAt(nx * w, ny * h)
            return
        }

        for (i in 0 until points.size - 1) {
            val x0 = points[i].first * w
            val y0 = points[i].second * h
            val x1 = points[i + 1].first * w
            val y1 = points[i + 1].second * h
            val dist = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat()
            val steps = max(1, (dist / stepPx).toInt())
            for (s in 0..steps) {
                val t = s.toFloat() / steps.toFloat()
                dabAt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)
            }
        }
    }

    /**
     * Samples 16 pixels in a ring outside [ringRadiusPx] around ([cx], [cy]) and computes a
     * median-luminance-anchored trimmed mean (middle 50% around median) so both dark ink on light
     * paper AND bright highlights on colored/dark paper are rejected cleanly.
     */
    private fun sampleLocalRingPaperColor(
        bitmap: Bitmap,
        cx: Int,
        cy: Int,
        ringRadiusPx: Int
    ): Int {
        val sampleCount = 16
        val lumas = DoubleArray(sampleCount)
        val colors = IntArray(sampleCount)
        val maxW = bitmap.width - 1
        val maxH = bitmap.height - 1

        for (i in 0 until sampleCount) {
            val angle = (2.0 * Math.PI * i) / sampleCount
            val x = (cx + (cos(angle) * ringRadiusPx).toInt()).coerceIn(0, maxW)
            val y = (cy + (sin(angle) * ringRadiusPx).toInt()).coerceIn(0, maxH)
            val px = bitmap.getPixel(x, y)
            colors[i] = px
            lumas[i] = 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
        }

        val sortedIdx = lumas.indices.sortedBy { lumas[it] }
        // Interquartile band (indices 5..12) favors clean background paper while ignoring both dark ink & specular glare
        val bandStart = 5
        val bandEnd = 12
        var rSum = 0
        var gSum = 0
        var bSum = 0
        var count = 0
        for (pos in bandStart..bandEnd) {
            val c = colors[sortedIdx[pos]]
            rSum += Color.red(c)
            gSum += Color.green(c)
            bSum += Color.blue(c)
            count++
        }
        val r = (rSum / count).coerceIn(0, 255)
        val g = (gSum / count).coerceIn(0, 255)
        val b = (bSum / count).coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun findBookSpineSplitX(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        val searchStart = (w * 0.44f).toInt().coerceAtLeast(1)
        val searchEnd = (w * 0.56f).toInt().coerceAtMost(w - 1)
        if (searchEnd <= searchStart) return w / 2

        val stepY = max(1, h / 64)
        var bestX = w / 2
        var lowestLuma = Double.MAX_VALUE
        for (x in searchStart..searchEnd) {
            var sum = 0.0
            var count = 0
            var y = 0
            while (y < h) {
                val px = bitmap.getPixel(x, y)
                sum += 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                count++
                y += stepY
            }
            val avg = if (count > 0) sum / count else 255.0
            if (avg < lowestLuma) {
                lowestLuma = avg
                bestX = x
            }
        }
        return bestX.coerceIn(1, w - 1)
    }

    private fun compensateSpineShadow(page: Bitmap, spineOnRight: Boolean) {
        val w = page.width
        val h = page.height
        val gutterW = (w * 0.12f).toInt().coerceIn(4, w / 3)
        val refX = if (spineOnRight) (w - gutterW - 8).coerceAtLeast(0) else (gutterW + 8).coerceAtMost(w - 1)

        val stepY = max(1, h / 80)
        var refSum = 0.0
        var refCount = 0
        var sy = 0
        while (sy < h) {
            val px = page.getPixel(refX, sy)
            refSum += 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
            refCount++
            sy += stepY
        }
        val refLuma = (if (refCount > 0) refSum / refCount else 220.0).coerceIn(120.0, 245.0)
        val row = IntArray(gutterW)
        val startX = if (spineOnRight) w - gutterW else 0

        for (y in 0 until h) {
            page.getPixels(row, 0, gutterW, startX, y, gutterW, 1)
            for (i in 0 until gutterW) {
                // t = 1.0 at the spine crease, 0.0 at the inner edge of the gutter band
                val t = if (spineOnRight) i.toFloat() / gutterW else (gutterW - 1 - i).toFloat() / gutterW
                val boost = 1f + (0.28f * t * t * (refLuma / 220.0).toFloat())
                val px = row[i]
                val r = (Color.red(px) * boost).toInt().coerceIn(0, 255)
                val g = (Color.green(px) * boost).toInt().coerceIn(0, 255)
                val b = (Color.blue(px) * boost).toInt().coerceIn(0, 255)
                row[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            page.setPixels(row, 0, gutterW, startX, y, gutterW, 1)
        }
    }

    private fun percentileBounds(hist: IntArray, total: Int, lowP: Float, highP: Float): Pair<Int, Int> {
        if (total <= 0) return 0 to 255
        val lowTarget = (total * lowP).toInt()
        val highTarget = (total * highP).toInt()
        var acc = 0
        var low = 0
        var high = 255
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= lowTarget) {
                low = i
                break
            }
        }
        acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= highTarget) {
                high = i
                break
            }
        }
        if (high <= low + 12) return 0 to 255
        return low to high
    }

    private fun buildStretchLut(low: Int, high: Int, strength: Float): IntArray {
        val lut = IntArray(256)
        val span = (high - low).coerceAtLeast(1).toFloat()
        for (v in 0..255) {
            val stretched = (((v - low) / span) * 255f).coerceIn(0f, 255f)
            val blended = v + (stretched - v) * (0.75f * strength)
            lut[v] = blended.toInt().coerceIn(0, 255)
        }
        return lut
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
        val y = ((src.height - cropH) / 3).coerceIn(0, (src.height - cropH).coerceAtLeast(0))
        return Bitmap.createBitmap(src, x, y, cropW, cropH)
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
