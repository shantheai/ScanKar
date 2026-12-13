package com.example.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Composes front and back scans of a standard ISO/IEC 7810 ID-1 card (85.6mm x 54mm)
 * onto a clean print-ready A4 sheet with crisp borders and generous margins.
 */
@Singleton
class IdCardComposer @Inject constructor(
    private val imageProcessor: ImageProcessor
) {
    fun composeTwoSideIdSheet(
        frontImageFile: File,
        backImageFile: File,
        outputFile: File,
        aspectRatio: Float = ID_CARD_ASPECT_RATIO
    ): Boolean {
        val frontBitmap = imageProcessor.decodeSampledBitmap(frontImageFile, MAX_SIDE_PX, MAX_SIDE_PX)
            ?: return false
        val backBitmap = imageProcessor.decodeSampledBitmap(backImageFile, MAX_SIDE_PX, MAX_SIDE_PX)
        if (backBitmap == null) {
            frontBitmap.recycle()
            return false
        }

        var sheet: Bitmap? = null
        return try {
            sheet = Bitmap.createBitmap(A4_WIDTH_PX, A4_HEIGHT_PX, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet)
            canvas.drawColor(Color.WHITE)

            // ISO ID-1 (1.586) or ICAO Passport booklet spread (1.42)
            val safeAspect = aspectRatio.coerceIn(1.1f, 2.0f)
            val maxCardHeight = (A4_HEIGHT_PX * 0.36f).toInt()
            val targetWidth = (A4_WIDTH_PX * 0.74f).toInt()
            val rawHeight = (targetWidth / safeAspect).toInt()
            val cardHeight = rawHeight.coerceAtMost(maxCardHeight)
            val cardWidth = (cardHeight * safeAspect).toInt().coerceAtMost(targetWidth)
            val left = (A4_WIDTH_PX - cardWidth) / 2
            val verticalGap = (A4_HEIGHT_PX * 0.06f).toInt()
            val totalBlockHeight = cardHeight * 2 + verticalGap
            val topFront = ((A4_HEIGHT_PX - totalBlockHeight) / 2).coerceAtLeast(80)
            val topBack = topFront + cardHeight + verticalGap

            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.rgb(191, 219, 254)
            }

            drawCardFitted(canvas, frontBitmap, Rect(left, topFront, left + cardWidth, topFront + cardHeight), bitmapPaint, borderPaint)
            drawCardFitted(canvas, backBitmap, Rect(left, topBack, left + cardWidth, topBack + cardHeight), bitmapPaint, borderPaint)

            ImageProcessor.writeBitmapAtomically(sheet, outputFile, quality = 92)
        } catch (_: OutOfMemoryError) {
            false
        } catch (_: Exception) {
            false
        } finally {
            frontBitmap.recycle()
            backBitmap.recycle()
            sheet?.recycle()
        }
    }

    private fun drawCardFitted(
        canvas: Canvas,
        bitmap: Bitmap,
        slot: Rect,
        bitmapPaint: Paint,
        borderPaint: Paint
    ) {
        val scale = minOf(
            slot.width().toFloat() / bitmap.width.toFloat(),
            slot.height().toFloat() / bitmap.height.toFloat()
        )
        val drawW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val drawH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val drawLeft = slot.left + (slot.width() - drawW) / 2
        val drawTop = slot.top + (slot.height() - drawH) / 2
        val dest = Rect(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH)
        canvas.drawBitmap(bitmap, null, dest, bitmapPaint)
        canvas.drawRoundRect(RectF(dest), 12f, 12f, borderPaint)
    }

    companion object {
        // A4 at 150 DPI
        private const val A4_WIDTH_PX = 1240
        private const val A4_HEIGHT_PX = 1754
        private const val MAX_SIDE_PX = 1400
        private const val ID_CARD_ASPECT_RATIO = 85.6f / 54.0f
    }
}
