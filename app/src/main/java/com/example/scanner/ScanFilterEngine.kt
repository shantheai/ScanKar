package com.example.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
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
        val normalized = ((currentDegrees - 90) % 360 + 360) % 360
        return normalized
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

        // Saturation matrix (Rec. 709 luma weights)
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
    ): Bitmap? = withContext(Dispatchers.IO) {
        val base = decodeTransformedBitmap(
            file = originalFile,
            userRotationDegrees = rotationDegrees,
            cropRect = cropRect,
            maxEdgePx = maxEdgePx
        ) ?: return@withContext null

        val filtered = applyFilterToBitmap(base, filter, brightness, contrast)
        if (filtered !== base) {
            base.recycle()
        }
        filtered
    }

    suspend fun renderFilterThumbnails(
        originalFile: File,
        rotationDegrees: Int,
        cropRect: NormalizedCropRect,
        thumbSizePx: Int = 180
    ): Map<ScanPageFilter, Bitmap> = withContext(Dispatchers.IO) {
        val base = decodeTransformedBitmap(
            file = originalFile,
            userRotationDegrees = rotationDegrees,
            cropRect = cropRect,
            maxEdgePx = thumbSizePx
        ) ?: return@withContext emptyMap()

        val result = linkedMapOf<ScanPageFilter, Bitmap>()
        ScanPageFilter.entries.forEach { preset ->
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
            result[preset] = rendered
        }
        base.recycle()
        result
    }

    suspend fun bakePageToFile(
        originalFile: File,
        outputFile: File,
        rotationDegrees: Int,
        cropRect: NormalizedCropRect,
        filter: ScanPageFilter,
        brightness: Float,
        contrast: Float,
        maxEdgePx: Int = 2400
    ): Boolean = withContext(Dispatchers.IO) {
        val rendered = renderPreviewBitmap(
            originalFile = originalFile,
            rotationDegrees = rotationDegrees,
            cropRect = cropRect,
            filter = filter,
            brightness = brightness,
            contrast = contrast,
            maxEdgePx = maxEdgePx
        ) ?: return@withContext false

        try {
            outputFile.parentFile?.mkdirs()
            val tmp = File(outputFile.parentFile, "${outputFile.name}.tmp")
            FileOutputStream(tmp).use { out ->
                rendered.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            if (outputFile.exists()) outputFile.delete()
            tmp.renameTo(outputFile)
        } catch (_: Exception) {
            false
        } finally {
            rendered.recycle()
        }
    }

    private fun decodeTransformedBitmap(
        file: File,
        userRotationDegrees: Int,
        cropRect: NormalizedCropRect,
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

        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: return null

        val exifRotation = readExifRotationDegrees(file)
        val totalRotation = ((exifRotation + userRotationDegrees) % 360 + 360) % 360

        val rotated = if (totalRotation != 0) {
            val matrix = Matrix().apply { postRotate(totalRotation.toFloat()) }
            val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (r !== decoded) decoded.recycle()
            r
        } else {
            decoded
        }

        val clampedCrop = cropRect.clamped()
        val cropped = if (!clampedCrop.isFullFrame()) {
            val x = (clampedCrop.left * rotated.width).roundToInt().coerceIn(0, rotated.width - 1)
            val y = (clampedCrop.top * rotated.height).roundToInt().coerceIn(0, rotated.height - 1)
            val w = ((clampedCrop.right - clampedCrop.left) * rotated.width)
                .roundToInt()
                .coerceIn(1, rotated.width - x)
            val h = ((clampedCrop.bottom - clampedCrop.top) * rotated.height)
                .roundToInt()
                .coerceIn(1, rotated.height - y)
            val c = Bitmap.createBitmap(rotated, x, y, w, h)
            if (c !== rotated) rotated.recycle()
            c
        } else {
            rotated
        }

        val longest = max(cropped.width, cropped.height)
        return if (longest > maxEdgePx) {
            val scale = maxEdgePx.toFloat() / longest.toFloat()
            val nw = (cropped.width * scale).roundToInt().coerceAtLeast(1)
            val nh = (cropped.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(cropped, nw, nh, true)
            if (scaled !== cropped) cropped.recycle()
            scaled
        } else {
            cropped
        }
    }

    private fun readExifRotationDegrees(file: File): Int {
        return try {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (_: Exception) {
            0
        }
    }

    private fun applyFilterToBitmap(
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
        }

        val working = if (filter == ScanPageFilter.NO_SHADOW) {
            flattenShadows(source)
        } else {
            source
        }

        val matrixValues = ScanReviewMath.buildColorMatrixValues(filter, brightness, contrast)
        val out = Bitmap.createBitmap(working.width, working.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(matrixValues))
        }
        canvas.drawBitmap(working, 0f, 0f, paint)
        if (working !== source) {
            working.recycle()
        }

        if (filter == ScanPageFilter.BW || filter == ScanPageFilter.ECO) {
            applyMonochromeDocumentPass(out, isEco = filter == ScanPageFilter.ECO)
        }
        return out
    }

    /**
     * Estimates smooth local illumination by downsampling heavily and upscaling back,
     * then divides each pixel by its local background so uneven shadows lift cleanly to white.
     */
    private fun flattenShadows(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val bgW = max(12, w / 24)
        val bgH = max(12, h / 24)
        val tiny = Bitmap.createScaledBitmap(source, bgW, bgH, true)
        val bg = Bitmap.createScaledBitmap(tiny, w, h, true)
        tiny.recycle()

        val srcPixels = IntArray(w * h)
        val bgPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        bg.getPixels(bgPixels, 0, w, 0, 0, w, h)
        bg.recycle()

        val outPixels = IntArray(w * h)
        for (i in srcPixels.indices) {
            val sp = srcPixels[i]
            val bp = bgPixels[i]
            val sr = (sp shr 16) and 0xFF
            val sg = (sp shr 8) and 0xFF
            val sb = sp and 0xFF

            val br = max(48, (bp shr 16) and 0xFF)
            val bgC = max(48, (bp shr 8) and 0xFF)
            val bb = max(48, bp and 0xFF)

            val nr = min(255, (sr * 246) / br)
            val ng = min(255, (sg * 246) / bgC)
            val nb = min(255, (sb * 246) / bb)
            outPixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPixels, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Crisp B&W thresholding or ink-saving Eco pass (lifts mid-tones to clean paper white while
     * softening heavy solid black ink regions into readable dark charcoal).
     */
    private fun applyMonochromeDocumentPass(bitmap: Bitmap, isEco: Boolean) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val luma = (p shr 16) and 0xFF
            val mapped = if (isEco) {
                when {
                    luma > 165 -> 255
                    luma < 52 -> 64 // Ink-saving dark charcoal instead of solid black
                    else -> (((luma - 52) * 191) / 113 + 64).coerceIn(64, 255)
                }
            } else {
                when {
                    luma > 175 -> 255
                    luma < 72 -> 12
                    else -> (((luma - 72) * 243) / 103 + 12).coerceIn(12, 255)
                }
            }
            pixels[i] = (0xFF shl 24) or (mapped shl 16) or (mapped shl 8) or mapped
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }
}
