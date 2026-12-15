package com.example.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ScanPageFilter {
    ORIGINAL,
    LIGHTEN,
    ENHANCE,
    NO_SHADOW,
    BW,
    ECO,
    COLOR_POP,
    GRAYSCALE
}

enum class CropHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT
}

data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    fun clamped(): NormalizedCropRect {
        val l = left.coerceIn(0f, 1f - MIN_SPAN)
        val t = top.coerceIn(0f, 1f - MIN_SPAN)
        val r = right.coerceIn(l + MIN_SPAN, 1f)
        val b = bottom.coerceIn(t + MIN_SPAN, 1f)
        return NormalizedCropRect(l, t, r, b)
    }

    fun isFullFrame(): Boolean {
        return left <= 0.005f && top <= 0.005f && right >= 0.995f && bottom >= 0.995f
    }

    fun moveHandle(handle: CropHandle, dx: Float, dy: Float): NormalizedCropRect {
        return when (handle) {
            CropHandle.TOP_LEFT -> NormalizedCropRect(
                left = (left + dx).coerceIn(0f, right - MIN_SPAN),
                top = (top + dy).coerceIn(0f, bottom - MIN_SPAN),
                right = right,
                bottom = bottom
            )
            CropHandle.TOP_RIGHT -> NormalizedCropRect(
                left = left,
                top = (top + dy).coerceIn(0f, bottom - MIN_SPAN),
                right = (right + dx).coerceIn(left + MIN_SPAN, 1f),
                bottom = bottom
            )
            CropHandle.BOTTOM_LEFT -> NormalizedCropRect(
                left = (left + dx).coerceIn(0f, right - MIN_SPAN),
                top = top,
                right = right,
                bottom = (bottom + dy).coerceIn(top + MIN_SPAN, 1f)
            )
            CropHandle.BOTTOM_RIGHT -> NormalizedCropRect(
                left = left,
                top = top,
                right = (right + dx).coerceIn(left + MIN_SPAN, 1f),
                bottom = (bottom + dy).coerceIn(top + MIN_SPAN, 1f)
            )
        }
    }

    companion object {
        const val MIN_SPAN = 0.14f
        val FULL = NormalizedCropRect(0f, 0f, 1f, 1f)
    }
}

object ScanReviewMath {
    const val DEFAULT_BRIGHTNESS = 0f
    const val DEFAULT_CONTRAST = 1f
    const val MIN_BRIGHTNESS = -0.5f
    const val MAX_BRIGHTNESS = 0.5f
    const val MIN_CONTRAST = 0.5f
    const val MAX_CONTRAST = 1.8f

    fun rotateLeftDegrees(currentDegrees: Int): Int {
        return ((currentDegrees - 90) % 360 + 360) % 360
    }

    fun clampBrightness(value: Float): Float = value.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)

    fun clampContrast(value: Float): Float = value.coerceIn(MIN_CONTRAST, MAX_CONTRAST)

    fun formatDefaultScanTitle(
        timestampMillis: Long,
        locale: Locale = Locale.getDefault()
    ): String {
        val formatted = SimpleDateFormat("dd-MM-yyyy HH.mm", locale).format(Date(timestampMillis))
        return "ScanKaro $formatted"
    }

    /**
     * Pure-Kotlin 4x5 color matrix generator for each document filter preset combined with
     * user Brightness (-0.5..+0.5) and Contrast (0.5..1.8) fine-tuning.
     */
    fun buildColorMatrixValues(
        filter: ScanPageFilter,
        brightness: Float = DEFAULT_BRIGHTNESS,
        contrast: Float = DEFAULT_CONTRAST
    ): FloatArray {
        val b = clampBrightness(brightness)
        val c = clampContrast(contrast)

        val baseContrast: Float
        val baseBrightnessOffset: Float
        val saturation: Float

        when (filter) {
            ScanPageFilter.ORIGINAL -> {
                baseContrast = 1.0f
                baseBrightnessOffset = 0f
                saturation = 1.0f
            }
            ScanPageFilter.LIGHTEN -> {
                baseContrast = 1.12f
                baseBrightnessOffset = 34f
                saturation = 0.96f
            }
            ScanPageFilter.ENHANCE -> {
                baseContrast = 1.38f
                baseBrightnessOffset = 14f
                saturation = 1.18f
            }
            ScanPageFilter.NO_SHADOW -> {
                baseContrast = 1.26f
                baseBrightnessOffset = 22f
                saturation = 0.92f
            }
            ScanPageFilter.BW -> {
                baseContrast = 2.15f
                baseBrightnessOffset = 18f
                saturation = 0f
            }
            ScanPageFilter.ECO -> {
                baseContrast = 1.65f
                baseBrightnessOffset = 46f
                saturation = 0f
            }
            ScanPageFilter.COLOR_POP -> {
                baseContrast = 1.32f
                baseBrightnessOffset = 8f
                saturation = 1.48f
            }
            ScanPageFilter.GRAYSCALE -> {
                baseContrast = 1.16f
                baseBrightnessOffset = 6f
                saturation = 0f
            }
        }

        val finalContrast = (baseContrast * c).coerceIn(0.35f, 3.2f)
        val contrastTranslate = 128f * (1f - finalContrast)
        val totalTranslate = contrastTranslate + baseBrightnessOffset + (b * 160f)

        val invSat = 1f - saturation
        val lr = 0.2126f * invSat
        val lg = 0.7152f * invSat
        val lb = 0.0722f * invSat

        val r0 = (lr + saturation) * finalContrast
        val g0 = lg * finalContrast
        val b0 = lb * finalContrast

        val r1 = lr * finalContrast
        val g1 = (lg + saturation) * finalContrast
        val b1 = lb * finalContrast

        val r2 = lr * finalContrast
        val g2 = lg * finalContrast
        val b2 = (lb + saturation) * finalContrast

        return floatArrayOf(
            r0, g0, b0, 0f, totalTranslate,
            r1, g1, b1, 0f, totalTranslate,
            r2, g2, b2, 0f, totalTranslate,
            0f, 0f, 0f, 1f, 0f
        )
    }

    /**
     * Pure brightness/contrast adjustment matrix suitable for real-time GPU preview overlays
     * on top of a base preset bitmap without re-decoding or re-running CPU passes per drag tick.
     */
    fun buildAdjustmentColorMatrixValues(
        brightness: Float,
        contrast: Float
    ): FloatArray {
        val b = clampBrightness(brightness)
        val c = clampContrast(contrast)
        val translate = 128f * (1f - c) + (b * 160f)
        return floatArrayOf(
            c, 0f, 0f, 0f, translate,
            0f, c, 0f, 0f, translate,
            0f, 0f, c, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )
    }
}

@Singleton
class ScanFilterEngine @Inject constructor() {

    suspend fun renderPreviewBitmap(
        originalFile: File,
        rotationDegrees: Int,
        cropRect: NormalizedCropRect,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float,
        maxEdgePx: Int = 1280
    ): Bitmap? = renderPreviewBitmap(
        originalFile = originalFile,
        rotationDegrees = rotationDegrees,
        cropQuad = NormalizedQuad.fromRect(cropRect),
        filter = filter,
        brightness = brightness,
        contrast = contrast,
        maxEdgePx = maxEdgePx
    )

    suspend fun renderPreviewBitmap(
        originalFile: File,
        rotationDegrees: Int,
        cropQuad: NormalizedQuad,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float,
        maxEdgePx: Int = 1280
    ): Bitmap? = withContext(Dispatchers.Default) {
        currentCoroutineContext().ensureActive()
        val base = withContext(Dispatchers.IO) {
            decodeTransformedBitmap(
                file = originalFile,
                userRotationDegrees = rotationDegrees,
                cropQuad = cropQuad,
                maxEdgePx = maxEdgePx
            )
        } ?: return@withContext null

        try {
            currentCoroutineContext().ensureActive()
            val filtered = applyFilterToBitmap(base, filter, brightness, contrast)
            if (filtered !== base) {
                base.recycle()
            }
            filtered
        } catch (ce: CancellationException) {
            base.recycle()
            throw ce
        } catch (_: OutOfMemoryError) {
            base.recycle()
            null
        } catch (_: Exception) {
            base.recycle()
            null
        }
    }

    suspend fun renderFilterThumbnails(
        originalFile: File,
        rotationDegrees: Int,
        cropRect: NormalizedCropRect,
        thumbSizePx: Int = 180
    ): Map<ScanPageFilter, Bitmap> = renderFilterThumbnails(
        originalFile = originalFile,
        rotationDegrees = rotationDegrees,
        cropQuad = NormalizedQuad.fromRect(cropRect),
        thumbSizePx = thumbSizePx
    )

    suspend fun renderFilterThumbnails(
        originalFile: File,
        rotationDegrees: Int,
        cropQuad: NormalizedQuad,
        thumbSizePx: Int = 180
    ): Map<ScanPageFilter, Bitmap> = withContext(Dispatchers.Default) {
        currentCoroutineContext().ensureActive()
        val base = withContext(Dispatchers.IO) {
            decodeTransformedBitmap(
                file = originalFile,
                userRotationDegrees = rotationDegrees,
                cropQuad = cropQuad,
                maxEdgePx = thumbSizePx
            )
        } ?: return@withContext emptyMap()

        val result = linkedMapOf<ScanPageFilter, Bitmap>()
        try {
            ScanPageFilter.entries.forEach { preset ->
                currentCoroutineContext().ensureActive()
                val rendered = if (preset == ScanPageFilter.ORIGINAL) {
                    base.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    applyFilterToBitmap(
                        source = base,
                        filter = preset,
                        brightness = ScanReviewMath.DEFAULT_BRIGHTNESS,
                        contrast = ScanReviewMath.DEFAULT_CONTRAST
                    )
                }
                if (rendered != null) {
                    result[preset] = rendered
                }
            }
            result
        } catch (ce: CancellationException) {
            result.values.forEach { if (!it.isRecycled) it.recycle() }
            throw ce
        } catch (_: OutOfMemoryError) {
            result.values.forEach { if (!it.isRecycled) it.recycle() }
            emptyMap()
        } finally {
            base.recycle()
        }
    }

    suspend fun bakePageToFile(
        originalFile: File,
        outputFile: File,
        rotationDegrees: Int,
        cropRect: NormalizedCropRect,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float,
        maxEdgePx: Int = DEFAULT_BAKE_MAX_EDGE_PX
    ): Boolean = bakePageToFile(
        originalFile = originalFile,
        outputFile = outputFile,
        rotationDegrees = rotationDegrees,
        cropQuad = NormalizedQuad.fromRect(cropRect),
        filter = filter,
        brightness = brightness,
        contrast = contrast,
        maxEdgePx = maxEdgePx
    )

    suspend fun bakePageToFile(
        originalFile: File,
        outputFile: File,
        rotationDegrees: Int,
        cropQuad: NormalizedQuad,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float,
        maxEdgePx: Int = DEFAULT_BAKE_MAX_EDGE_PX
    ): Boolean = withContext(Dispatchers.Default) {
        val rendered = renderPreviewBitmap(
            originalFile = originalFile,
            rotationDegrees = rotationDegrees,
            cropQuad = cropQuad,
            filter = filter,
            brightness = brightness,
            contrast = contrast,
            maxEdgePx = maxEdgePx
        ) ?: return@withContext false

        try {
            currentCoroutineContext().ensureActive()
            withContext(Dispatchers.IO) {
                ImageProcessor.writeBitmapAtomically(rendered, outputFile, quality = 92)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        } finally {
            rendered.recycle()
        }
    }

    /**
     * Warps a 4-corner perspective quadrilateral to a clean upright rectangle resized proportionally
     * to the detected document aspect ratio (with smart A4/Letter/ID proportion snapping).
     */
    fun warpPerspectiveQuad(
        source: Bitmap,
        quad: NormalizedQuad,
        maxEdgePx: Int = DEFAULT_BAKE_MAX_EDGE_PX
    ): Bitmap? {
        val q = quad.clamped()
        if (q.isFullFrame() || !q.isValidConvex()) {
            val longest = max(source.width, source.height)
            return if (longest > maxEdgePx) {
                val scale = maxEdgePx.toFloat() / longest.toFloat()
                val nw = (source.width * scale).roundToInt().coerceAtLeast(1)
                val nh = (source.height * scale).roundToInt().coerceAtLeast(1)
                try {
                    Bitmap.createScaledBitmap(source, nw, nh, true)
                } catch (_: OutOfMemoryError) {
                    null
                }
            } else {
                source
            }
        }

        val sw = source.width.toFloat()
        val sh = source.height.toFloat()
        val targetAspect = q.computeTargetAspectRatio(source.width, source.height)

        // Compute natural pixel span of the quad, bounded by maxEdgePx
        val topW = kotlin.math.hypot((q.trX - q.tlX) * sw, (q.trY - q.tlY) * sh)
        val botW = kotlin.math.hypot((q.brX - q.blX) * sw, (q.brY - q.blY) * sh)
        val leftH = kotlin.math.hypot((q.blX - q.tlX) * sw, (q.blY - q.tlY) * sh)
        val rightH = kotlin.math.hypot((q.brX - q.trX) * sw, (q.brY - q.trY) * sh)
        val naturalLong = max(max(topW, botW), max(leftH, rightH))
            .roundToInt()
            .coerceIn(min(240, maxEdgePx), maxEdgePx)

        val outW: Int
        val outH: Int
        if (targetAspect >= 1f) {
            outW = naturalLong.coerceAtLeast(1)
            outH = (naturalLong / targetAspect).roundToInt().coerceIn(1, maxEdgePx)
        } else {
            outH = naturalLong.coerceAtLeast(1)
            outW = (naturalLong * targetAspect).roundToInt().coerceIn(1, maxEdgePx)
        }

        val srcPts = floatArrayOf(
            q.tlX * sw, q.tlY * sh,
            q.trX * sw, q.trY * sh,
            q.brX * sw, q.brY * sh,
            q.blX * sw, q.blY * sh
        )
        val dstPts = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )
        val polyMatrix = Matrix()
        if (!polyMatrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) {
            return null
        }

        return try {
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(android.graphics.Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(source, polyMatrix, paint)
            out
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun decodeTransformedBitmap(
        file: File,
        userRotationDegrees: Int,
        cropQuad: NormalizedQuad,
        maxEdgePx: Int
    ): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / sampleSize > maxEdgePx * 2) {
            sampleSize *= 2
        }

        val decoded = try {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null

        val orientation = readExifOrientation(file)
        val combinedMatrix = Matrix()
        var needsTransform = false
        ImageProcessor.exifOrientationMatrix(orientation)?.let { exifMatrix ->
            combinedMatrix.postConcat(exifMatrix)
            needsTransform = true
        }
        val normalizedUserRot = ((userRotationDegrees % 360) + 360) % 360
        if (normalizedUserRot != 0) {
            combinedMatrix.postRotate(normalizedUserRot.toFloat())
            needsTransform = true
        }

        val rotated = if (needsTransform) {
            try {
                val r = Bitmap.createBitmap(
                    decoded,
                    0,
                    0,
                    decoded.width,
                    decoded.height,
                    combinedMatrix,
                    true
                )
                if (r !== decoded) decoded.recycle()
                r
            } catch (_: OutOfMemoryError) {
                decoded.recycle()
                return null
            }
        } else {
            decoded
        }

        val clampedQuad = cropQuad.clamped()
        val warped = if (!clampedQuad.isFullFrame() && clampedQuad.isValidConvex()) {
            val w = warpPerspectiveQuad(rotated, clampedQuad, maxEdgePx)
            if (w != null) {
                if (w !== rotated) rotated.recycle()
                w
            } else {
                rotated
            }
        } else {
            rotated
        }

        val longest = max(warped.width, warped.height)
        return if (longest > maxEdgePx) {
            val scale = maxEdgePx.toFloat() / longest.toFloat()
            val nw = (warped.width * scale).roundToInt().coerceAtLeast(1)
            val nh = (warped.height * scale).roundToInt().coerceAtLeast(1)
            try {
                val scaled = Bitmap.createScaledBitmap(warped, nw, nh, true)
                if (scaled !== warped) warped.recycle()
                scaled
            } catch (_: OutOfMemoryError) {
                warped.recycle()
                null
            }
        } else {
            warped
        }
    }

    private fun readExifOrientation(file: File): Int {
        return try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private suspend fun applyFilterToBitmap(
        source: Bitmap,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float
    ): Bitmap {
        val isNoOp = filter == ScanPageFilter.ORIGINAL &&
            kotlin.math.abs(brightness) < 0.005f &&
            kotlin.math.abs(contrast - 1f) < 0.005f
        if (isNoOp) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
                ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also { copy ->
                    Canvas(copy).drawBitmap(source, 0f, 0f, null)
                }
        }

        val matrixValues = ScanReviewMath.buildColorMatrixValues(filter, brightness, contrast)
        // BUG-05: Fuse ColorMatrix directly into the shadow-flattening strip pass so NO_SHADOW
        // never allocates 3 simultaneous full-resolution bitmaps in RAM.
        val out = if (filter == ScanPageFilter.NO_SHADOW) {
            flattenShadowsStriped(source, matrixValues)
        } else {
            Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also { dst ->
                try {
                    val canvas = Canvas(dst)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        colorFilter = ColorMatrixColorFilter(ColorMatrix(matrixValues))
                    }
                    canvas.drawBitmap(source, 0f, 0f, paint)
                } catch (t: Throwable) {
                    dst.recycle()
                    throw t
                }
            }
        }

        if (filter == ScanPageFilter.BW || filter == ScanPageFilter.ECO) {
            try {
                applyMonochromeDocumentPassStriped(out, isEco = filter == ScanPageFilter.ECO)
            } catch (t: Throwable) {
                out.recycle()
                throw t
            }
        }
        return out
    }

    /**
     * BUG-05: Memory-efficient strip-based local illumination flattener with fused ColorMatrix.
     * Keeps only the 1/24-scale tiny background grid (~40 KB) + 1 output bitmap in memory.
     */
    private suspend fun flattenShadowsStriped(source: Bitmap, colorMatrixValues: FloatArray): Bitmap {
        val w = source.width
        val h = source.height
        val bgW = max(12, w / 24)
        val bgH = max(12, h / 24)
        var tiny: Bitmap? = null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m0 = colorMatrixValues[0]; val m1 = colorMatrixValues[1]; val m2 = colorMatrixValues[2]; val m4 = colorMatrixValues[4]
        val m5 = colorMatrixValues[5]; val m6 = colorMatrixValues[6]; val m7 = colorMatrixValues[7]; val m9 = colorMatrixValues[9]
        val m10 = colorMatrixValues[10]; val m11 = colorMatrixValues[11]; val m12 = colorMatrixValues[12]; val m14 = colorMatrixValues[14]
        try {
            tiny = Bitmap.createScaledBitmap(source, bgW, bgH, true)
            val rawTiny = IntArray(bgW * bgH)
            tiny.getPixels(rawTiny, 0, bgW, 0, 0, bgW, bgH)
            tiny.recycle()
            tiny = null
            // Exclude dark ink strokes and page borders from the illumination estimate
            // via 2-pass morphological dilation (local channel max) + 3x3 smoothing.
            val tinyPixels = inpaintBackgroundIlluminationGrid(rawTiny, bgW, bgH)

            val bandMaxH = min(STRIP_HEIGHT, h)
            val srcStrip = IntArray(w * bandMaxH)
            val scaleX = if (w > 1) (bgW - 1).toFloat() / (w - 1).toFloat() else 0f
            val scaleY = if (h > 1) (bgH - 1).toFloat() / (h - 1).toFloat() else 0f

            // Precompute horizontal bilinear weights once for all rows
            val x0Arr = IntArray(w)
            val x1Arr = IntArray(w)
            val fxArr = FloatArray(w)
            for (x in 0 until w) {
                val gx = x * scaleX
                val x0 = gx.toInt().coerceIn(0, bgW - 1)
                x0Arr[x] = x0
                x1Arr[x] = min(x0 + 1, bgW - 1)
                fxArr[x] = gx - x0
            }

            var y = 0
            while (y < h) {
                currentCoroutineContext().ensureActive()
                val stripH = min(STRIP_HEIGHT, h - y)
                source.getPixels(srcStrip, 0, w, 0, y, w, stripH)

                for (row in 0 until stripH) {
                    val gy = (y + row) * scaleY
                    val y0 = gy.toInt().coerceIn(0, bgH - 1)
                    val y1 = min(y0 + 1, bgH - 1)
                    val fy = gy - y0
                    val invFy = 1f - fy
                    val rowOff0 = y0 * bgW
                    val rowOff1 = y1 * bgW
                    val stripRowOff = row * w

                    for (x in 0 until w) {
                        val idx = stripRowOff + x
                        val sp = srcStrip[idx]
                        val sr = (sp shr 16) and 0xFF
                        val sg = (sp shr 8) and 0xFF
                        val sb = sp and 0xFF

                        val x0 = x0Arr[x]
                        val x1 = x1Arr[x]
                        val fx = fxArr[x]
                        val invFx = 1f - fx

                        val w00 = invFx * invFy
                        val w10 = fx * invFy
                        val w01 = invFx * fy
                        val w11 = fx * fy

                        val c00 = tinyPixels[rowOff0 + x0]
                        val c10 = tinyPixels[rowOff0 + x1]
                        val c01 = tinyPixels[rowOff1 + x0]
                        val c11 = tinyPixels[rowOff1 + x1]

                        val br = max(
                            48,
                            (((c00 shr 16) and 0xFF) * w00 +
                                ((c10 shr 16) and 0xFF) * w10 +
                                ((c01 shr 16) and 0xFF) * w01 +
                                ((c11 shr 16) and 0xFF) * w11).toInt()
                        )
                        val bgC = max(
                            48,
                            (((c00 shr 8) and 0xFF) * w00 +
                                ((c10 shr 8) and 0xFF) * w10 +
                                ((c01 shr 8) and 0xFF) * w01 +
                                ((c11 shr 8) and 0xFF) * w11).toInt()
                        )
                        val bb = max(
                            48,
                            ((c00 and 0xFF) * w00 +
                                (c10 and 0xFF) * w10 +
                                (c01 and 0xFF) * w01 +
                                (c11 and 0xFF) * w11).toInt()
                        )

                        val fr = min(255, (sr * 246) / br).toFloat()
                        val fg = min(255, (sg * 246) / bgC).toFloat()
                        val fb = min(255, (sb * 246) / bb).toFloat()

                        val nr = (m0 * fr + m1 * fg + m2 * fb + m4).toInt().coerceIn(0, 255)
                        val ng = (m5 * fr + m6 * fg + m7 * fb + m9).toInt().coerceIn(0, 255)
                        val nb = (m10 * fr + m11 * fg + m12 * fb + m14).toInt().coerceIn(0, 255)
                        srcStrip[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                    }
                }
                out.setPixels(srcStrip, 0, w, 0, y, w, stripH)
                y += stripH
            }
            return out
        } catch (t: Throwable) {
            out.recycle()
            throw t
        } finally {
            tiny?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    /**
     * OCR-02: Sauvola integral-image local adaptive binarization for B&W and Eco modes with
     * automatic global fallback on uniform/blank pages so unevenly lit scans stay crisp without
     * turning shadows into solid black blobs.
     */
    internal suspend fun applyMonochromeDocumentPassStriped(bitmap: Bitmap, isEco: Boolean) {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return

        // Build a memory-bounded luma grid (capped at ADAPTIVE_GRID_MAX_PX) for O(1) integral-image stats.
        val longest = max(w, h)
        val gridScale = if (longest > ADAPTIVE_GRID_MAX_PX) {
            ADAPTIVE_GRID_MAX_PX.toFloat() / longest.toFloat()
        } else {
            1f
        }
        val gw = (w * gridScale).roundToInt().coerceAtLeast(1)
        val gh = (h * gridScale).roundToInt().coerceAtLeast(1)

        val smallBmp = if (gw == w && gh == h) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, gw, gh, true)
        }
        val gridPixels = IntArray(gw * gh)
        try {
            smallBmp.getPixels(gridPixels, 0, gw, 0, 0, gw, gh)
        } finally {
            if (smallBmp !== bitmap && !smallBmp.isRecycled) {
                smallBmp.recycle()
            }
        }

        // Compute 2D integral images for luma and luma^2 (1-based padding for branchless lookups).
        val stride = gw + 1
        val integralSum = LongArray(stride * (gh + 1))
        val integralSq = LongArray(stride * (gh + 1))
        var globalSum = 0L
        var globalSq = 0L

        for (y in 0 until gh) {
            currentCoroutineContext().ensureActive()
            var rowSum = 0L
            var rowSq = 0L
            val srcOff = y * gw
            val dstOff = (y + 1) * stride
            val prevOff = y * stride
            for (x in 0 until gw) {
                val p = gridPixels[srcOff + x]
                val luma = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                rowSum += luma
                rowSq += luma.toLong() * luma.toLong()
                integralSum[dstOff + x + 1] = integralSum[prevOff + x + 1] + rowSum
                integralSq[dstOff + x + 1] = integralSq[prevOff + x + 1] + rowSq
            }
            globalSum += rowSum
            globalSq += rowSq
        }

        val totalGridPixels = (gw.toLong() * gh.toLong()).coerceAtLeast(1L)
        val globalMean = globalSum.toDouble() / totalGridPixels
        val globalVar = (globalSq.toDouble() / totalGridPixels - globalMean * globalMean).coerceAtLeast(0.0)
        val globalStd = kotlin.math.sqrt(globalVar)
        val useGlobalFallback = globalStd < UNIFORM_PAGE_STD_THRESHOLD

        // Precompute local Sauvola threshold surface on the compact (gw x gh) grid.
        val thresholdGrid = FloatArray(gw * gh)
        val windowRadius = max(8, min(gw, gh) / 16)
        val kSauvola = if (isEco) 0.24 else 0.20
        val dynamicRangeR = 128.0

        if (!useGlobalFallback) {
            for (y in 0 until gh) {
                if ((y and 31) == 0) currentCoroutineContext().ensureActive()
                val y0 = max(0, y - windowRadius)
                val y1 = min(gh - 1, y + windowRadius)
                val topRow = y0 * stride
                val botRow = (y1 + 1) * stride
                val outRow = y * gw
                for (x in 0 until gw) {
                    val x0 = max(0, x - windowRadius)
                    val x1 = min(gw - 1, x + windowRadius)
                    val area = ((x1 - x0 + 1) * (y1 - y0 + 1)).toDouble()
                    val sum = (integralSum[botRow + x1 + 1] - integralSum[topRow + x1 + 1] -
                        integralSum[botRow + x0] + integralSum[topRow + x0]).toDouble()
                    val sq = (integralSq[botRow + x1 + 1] - integralSq[topRow + x1 + 1] -
                        integralSq[botRow + x0] + integralSq[topRow + x0]).toDouble()
                    val mean = sum / area
                    val variance = (sq / area - mean * mean).coerceAtLeast(0.0)
                    val stdDev = kotlin.math.sqrt(variance)
                    // Sauvola formula: T = mean * (1 + k * (stdDev / R - 1))
                    // Clamp slightly below mean in low-contrast paper regions so clean paper stays white.
                    val sauvola = mean * (1.0 + kSauvola * (stdDev / dynamicRangeR - 1.0))
                    val safeCeiling = mean - 4.0
                    thresholdGrid[outRow + x] = min(sauvola, safeCeiling).coerceIn(28.0, 232.0).toFloat()
                }
            }
        }

        val bandMaxH = min(STRIP_HEIGHT, h)
        val strip = IntArray(w * bandMaxH)
        val darkFloor = if (isEco) 64 else 12
        val halfTransition = if (isEco) 18f else 14f
        val scaleX = if (w > 1) (gw - 1).toFloat() / (w - 1).toFloat() else 0f
        val scaleY = if (h > 1) (gh - 1).toFloat() / (h - 1).toFloat() else 0f

        val x0Arr = IntArray(w)
        val x1Arr = IntArray(w)
        val fxArr = FloatArray(w)
        for (x in 0 until w) {
            val gx = x * scaleX
            val x0 = gx.toInt().coerceIn(0, gw - 1)
            x0Arr[x] = x0
            x1Arr[x] = min(x0 + 1, gw - 1)
            fxArr[x] = gx - x0
        }

        var y = 0
        while (y < h) {
            currentCoroutineContext().ensureActive()
            val stripH = min(STRIP_HEIGHT, h - y)
            bitmap.getPixels(strip, 0, w, 0, y, w, stripH)
            for (row in 0 until stripH) {
                val gy = (y + row) * scaleY
                val y0 = gy.toInt().coerceIn(0, gh - 1)
                val y1 = min(y0 + 1, gh - 1)
                val fy = gy - y0
                val invFy = 1f - fy
                val rowOff0 = y0 * gw
                val rowOff1 = y1 * gw
                val stripRowOff = row * w

                for (x in 0 until w) {
                    val idx = stripRowOff + x
                    val p = strip[idx]
                    val luma = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                    val mapped = if (useGlobalFallback) {
                        if (isEco) {
                            when {
                                luma > 165 -> 255
                                luma < 52 -> 64
                                else -> (((luma - 52) * 191) / 113 + 64).coerceIn(64, 255)
                            }
                        } else {
                            when {
                                luma > 175 -> 255
                                luma < 72 -> 12
                                else -> (((luma - 72) * 243) / 103 + 12).coerceIn(12, 255)
                            }
                        }
                    } else {
                        val x0 = x0Arr[x]
                        val x1 = x1Arr[x]
                        val fx = fxArr[x]
                        val invFx = 1f - fx
                        val localT = thresholdGrid[rowOff0 + x0] * invFx * invFy +
                            thresholdGrid[rowOff0 + x1] * fx * invFy +
                            thresholdGrid[rowOff1 + x0] * invFx * fy +
                            thresholdGrid[rowOff1 + x1] * fx * fy
                        val lowCut = localT - halfTransition
                        val highCut = localT + halfTransition
                        when {
                            luma >= highCut -> 255
                            luma <= lowCut -> darkFloor
                            else -> {
                                val t = ((luma - lowCut) / (highCut - lowCut)).coerceIn(0f, 1f)
                                (darkFloor + t * (255 - darkFloor)).roundToInt().coerceIn(darkFloor, 255)
                            }
                        }
                    }
                    strip[idx] = (0xFF shl 24) or (mapped shl 16) or (mapped shl 8) or mapped
                }
            }
            bitmap.setPixels(strip, 0, w, 0, y, w, stripH)
            y += stripH
        }
    }

    companion object {
        private const val STRIP_HEIGHT = 64
        const val DEFAULT_BAKE_MAX_EDGE_PX = 4096
        private const val ADAPTIVE_GRID_MAX_PX = 512
        private const val UNIFORM_PAGE_STD_THRESHOLD = 10.0
        private const val OCR_PREPROCESS_MAX_EDGE_PX = 2400
        private const val UNEVEN_ILLUMINATION_DELTA_THRESHOLD = 38f

        /**
         * Morphological closing + smoothing on the tiny background grid so dark ink and borders
         * do not pull down the estimated local paper illumination.
         */
        internal fun inpaintBackgroundIlluminationGrid(
            pixels: IntArray,
            w: Int,
            h: Int
        ): IntArray {
            var current = pixels.copyOf()
            val scratch = IntArray(w * h)
            repeat(2) {
                for (y in 0 until h) {
                    val yMin = max(0, y - 1)
                    val yMax = min(h - 1, y + 1)
                    for (x in 0 until w) {
                        val xMin = max(0, x - 1)
                        val xMax = min(w - 1, x + 1)
                        var maxR = 0
                        var maxG = 0
                        var maxB = 0
                        for (ny in yMin..yMax) {
                            val rowOff = ny * w
                            for (nx in xMin..xMax) {
                                val c = current[rowOff + nx]
                                val r = (c shr 16) and 0xFF
                                val g = (c shr 8) and 0xFF
                                val b = c and 0xFF
                                if (r > maxR) maxR = r
                                if (g > maxG) maxG = g
                                if (b > maxB) maxB = b
                            }
                        }
                        scratch[y * w + x] = (0xFF shl 24) or (maxR shl 16) or (maxG shl 8) or maxB
                    }
                }
                System.arraycopy(scratch, 0, current, 0, current.size)
            }
            for (y in 0 until h) {
                val yMin = max(0, y - 1)
                val yMax = min(h - 1, y + 1)
                for (x in 0 until w) {
                    val xMin = max(0, x - 1)
                    val xMax = min(w - 1, x + 1)
                    var sumR = 0
                    var sumG = 0
                    var sumB = 0
                    var count = 0
                    for (ny in yMin..yMax) {
                        val rowOff = ny * w
                        for (nx in xMin..xMax) {
                            val c = current[rowOff + nx]
                            sumR += (c shr 16) and 0xFF
                            sumG += (c shr 8) and 0xFF
                            sumB += c and 0xFF
                            count++
                        }
                    }
                    val avgR = (sumR / count).coerceIn(0, 255)
                    val avgG = (sumG / count).coerceIn(0, 255)
                    val avgB = (sumB / count).coerceIn(0, 255)
                    scratch[y * w + x] = (0xFF shl 24) or (avgR shl 16) or (avgG shl 8) or avgB
                }
            }
            return scratch
        }

        /**
         * OCR P2: Detects strong phone-shadow / lamp illumination gradients by comparing mean
         * paper luminance across the 4 quadrants of a downsampled copy.
         */
        internal fun isUnevenIllumination(bitmap: Bitmap): Boolean {
            if (bitmap.width < 16 || bitmap.height < 16) return false
            val longest = max(bitmap.width, bitmap.height)
            val probe = if (longest > 256) {
                val scale = 256f / longest.toFloat()
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).roundToInt().coerceAtLeast(16),
                    (bitmap.height * scale).roundToInt().coerceAtLeast(16),
                    true
                )
            } else {
                bitmap
            }
            try {
                val w = probe.width
                val h = probe.height
                val midX = w / 2
                val midY = h / 2
                val pixels = IntArray(w * h)
                probe.getPixels(pixels, 0, w, 0, 0, w, h)
                val sums = LongArray(4)
                val counts = IntArray(4)
                for (y in 0 until h) {
                    val rowOff = y * w
                    val qRow = if (y < midY) 0 else 2
                    for (x in 0 until w) {
                        val p = pixels[rowOff + x]
                        val luma = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                        val q = qRow + if (x < midX) 0 else 1
                        sums[q] += luma
                        counts[q]++
                    }
                }
                var minMean = Float.MAX_VALUE
                var maxMean = Float.MIN_VALUE
                for (q in 0 until 4) {
                    if (counts[q] == 0) continue
                    val mean = sums[q].toFloat() / counts[q].toFloat()
                    if (mean < minMean) minMean = mean
                    if (mean > maxMean) maxMean = mean
                }
                return minMean < Float.MAX_VALUE && (maxMean - minMean) > UNEVEN_ILLUMINATION_DELTA_THRESHOLD
            } finally {
                if (probe !== bitmap && !probe.isRecycled) {
                    probe.recycle()
                }
            }
        }

        /**
         * OCR P2: Runs a gentle flat-field illumination normalization pass (without hard
         * binarization so ML Kit preserves antialiased stroke edges) ONLY when [sourceFile]
         * exhibits uneven lighting across quadrants. Returns true if [outputFile] was written.
         */
        suspend fun preprocessForOcrIfUneven(sourceFile: File, outputFile: File): Boolean =
            withContext(Dispatchers.Default) {
                if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext false
                currentCoroutineContext().ensureActive()
                val source = withContext(Dispatchers.IO) {
                    ImageProcessor().decodeSampledBitmap(
                        file = sourceFile,
                        reqWidth = OCR_PREPROCESS_MAX_EDGE_PX,
                        reqHeight = OCR_PREPROCESS_MAX_EDGE_PX,
                        preferredConfig = Bitmap.Config.ARGB_8888
                    )
                } ?: return@withContext false

                var flattened: Bitmap? = null
                try {
                    if (!isUnevenIllumination(source)) return@withContext false
                    currentCoroutineContext().ensureActive()
                    flattened = flattenIlluminationGentle(source)
                    withContext(Dispatchers.IO) {
                        ImageProcessor.writeBitmapAtomically(flattened, outputFile, quality = 92)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: OutOfMemoryError) {
                    false
                } catch (_: Exception) {
                    false
                } finally {
                    if (!source.isRecycled) source.recycle()
                    flattened?.let { if (!it.isRecycled) it.recycle() }
                }
            }

        private suspend fun flattenIlluminationGentle(source: Bitmap): Bitmap {
            val w = source.width
            val h = source.height
            val bgW = max(12, w / 24)
            val bgH = max(12, h / 24)
            var tiny: Bitmap? = null
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                tiny = Bitmap.createScaledBitmap(source, bgW, bgH, true)
                val rawTiny = IntArray(bgW * bgH)
                tiny.getPixels(rawTiny, 0, bgW, 0, 0, bgW, bgH)
                tiny.recycle()
                tiny = null
                val tinyPixels = inpaintBackgroundIlluminationGrid(rawTiny, bgW, bgH)

                val bandMaxH = min(STRIP_HEIGHT, h)
                val strip = IntArray(w * bandMaxH)
                val scaleX = if (w > 1) (bgW - 1).toFloat() / (w - 1).toFloat() else 0f
                val scaleY = if (h > 1) (bgH - 1).toFloat() / (h - 1).toFloat() else 0f

                val x0Arr = IntArray(w)
                val x1Arr = IntArray(w)
                val fxArr = FloatArray(w)
                for (x in 0 until w) {
                    val gx = x * scaleX
                    val x0 = gx.toInt().coerceIn(0, bgW - 1)
                    x0Arr[x] = x0
                    x1Arr[x] = min(x0 + 1, bgW - 1)
                    fxArr[x] = gx - x0
                }

                var y = 0
                while (y < h) {
                    currentCoroutineContext().ensureActive()
                    val stripH = min(STRIP_HEIGHT, h - y)
                    source.getPixels(strip, 0, w, 0, y, w, stripH)
                    for (row in 0 until stripH) {
                        val gy = (y + row) * scaleY
                        val y0 = gy.toInt().coerceIn(0, bgH - 1)
                        val y1 = min(y0 + 1, bgH - 1)
                        val fy = gy - y0
                        val invFy = 1f - fy
                        val rowOff0 = y0 * bgW
                        val rowOff1 = y1 * bgW
                        val stripRowOff = row * w
                        for (x in 0 until w) {
                            val idx = stripRowOff + x
                            val sp = strip[idx]
                            val sr = (sp shr 16) and 0xFF
                            val sg = (sp shr 8) and 0xFF
                            val sb = sp and 0xFF
                            val x0 = x0Arr[x]
                            val x1 = x1Arr[x]
                            val fx = fxArr[x]
                            val invFx = 1f - fx
                            val w00 = invFx * invFy
                            val w10 = fx * invFy
                            val w01 = invFx * fy
                            val w11 = fx * fy
                            val c00 = tinyPixels[rowOff0 + x0]
                            val c10 = tinyPixels[rowOff0 + x1]
                            val c01 = tinyPixels[rowOff1 + x0]
                            val c11 = tinyPixels[rowOff1 + x1]
                            val br = max(
                                48,
                                (((c00 shr 16) and 0xFF) * w00 +
                                    ((c10 shr 16) and 0xFF) * w10 +
                                    ((c01 shr 16) and 0xFF) * w01 +
                                    ((c11 shr 16) and 0xFF) * w11).toInt()
                            )
                            val bgC = max(
                                48,
                                (((c00 shr 8) and 0xFF) * w00 +
                                    ((c10 shr 8) and 0xFF) * w10 +
                                    ((c01 shr 8) and 0xFF) * w01 +
                                    ((c11 shr 8) and 0xFF) * w11).toInt()
                            )
                            val bb = max(
                                48,
                                ((c00 and 0xFF) * w00 +
                                    (c10 and 0xFF) * w10 +
                                    (c01 and 0xFF) * w01 +
                                    (c11 and 0xFF) * w11).toInt()
                            )
                            val nr = min(255, (sr * 244) / br)
                            val ng = min(255, (sg * 244) / bgC)
                            val nb = min(255, (sb * 244) / bb)
                            strip[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                        }
                    }
                    out.setPixels(strip, 0, w, 0, y, w, stripH)
                    y += stripH
                }
                return out
            } catch (t: Throwable) {
                out.recycle()
                throw t
            } finally {
                tiny?.let { if (!it.isRecycled) it.recycle() }
            }
        }
    }
}
