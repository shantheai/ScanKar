package com.example.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentEdgeDetectorTest {

    private val detector = DocumentEdgeDetector()

    @Test
    fun `detectQuadFromBitmap finds bright skewed document page on dark patterned background`() {
        val w = 480
        val h = 640
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Dark patterned fabric background (similar to real desk/bedsheet scan)
        canvas.drawColor(Color.rgb(32, 22, 40))
        val patternPaint = Paint().apply {
            color = Color.rgb(75, 38, 62)
            strokeWidth = 6f
        }
        for (i in -h until w step 28) {
            canvas.drawLine(i.toFloat(), 0f, (i + h).toFloat(), h.toFloat(), patternPaint)
        }

        // Bright trapezoidal page with perspective skew
        val expectedTl = Pair(0.16f, 0.14f)
        val expectedTr = Pair(0.84f, 0.18f)
        val expectedBr = Pair(0.88f, 0.86f)
        val expectedBl = Pair(0.12f, 0.82f)

        val pagePath = Path().apply {
            moveTo(expectedTl.first * w, expectedTl.second * h)
            lineTo(expectedTr.first * w, expectedTr.second * h)
            lineTo(expectedBr.first * w, expectedBr.second * h)
            lineTo(expectedBl.first * w, expectedBl.second * h)
            close()
        }
        val pagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(242, 239, 232)
            style = Paint.Style.FILL
        }
        canvas.drawPath(pagePath, pagePaint)

        // Simulated text lines inside the page
        val textPaint = Paint().apply {
            color = Color.rgb(38, 38, 42)
            strokeWidth = 3f
        }
        for (row in 0 until 10) {
            val y = (0.24f + row * 0.052f) * h
            canvas.drawLine(0.22f * w, y, 0.78f * w, y, textPaint)
        }

        val quad = detector.detectQuadFromBitmap(bmp)
        bmp.recycle()

        assertNotNull("Expected document quad to be detected", quad)
        val detected = quad!!
        assertTrue(detected.isValidConvex())
        assertFalse("Should not fall back to FULL frame", detected.isFullFrame())
        assertTrue("Detected area fraction should be meaningful", detected.areaFraction() >= 0.30f)

        // Corners should be close to the drawn page corners (within 8% tolerance)
        assertTrue("TL x=${detected.tlX}", abs(detected.tlX - expectedTl.first) < 0.08f)
        assertTrue("TL y=${detected.tlY}", abs(detected.tlY - expectedTl.second) < 0.08f)
        assertTrue("TR x=${detected.trX}", abs(detected.trX - expectedTr.first) < 0.08f)
        assertTrue("TR y=${detected.trY}", abs(detected.trY - expectedTr.second) < 0.08f)
        assertTrue("BR x=${detected.brX}", abs(detected.brX - expectedBr.first) < 0.08f)
        assertTrue("BR y=${detected.brY}", abs(detected.brY - expectedBr.second) < 0.08f)
        assertTrue("BL x=${detected.blX}", abs(detected.blX - expectedBl.first) < 0.08f)
        assertTrue("BL y=${detected.blY}", abs(detected.blY - expectedBl.second) < 0.08f)
    }

    @Test
    fun `warpPerspectiveQuad straightens skewed page and removes dark surround`() {
        val w = 400
        val h = 560
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(src)
        canvas.drawColor(Color.BLACK)

        val quad = NormalizedQuad(
            tlX = 0.15f, tlY = 0.12f,
            trX = 0.85f, trY = 0.15f,
            brX = 0.88f, brY = 0.88f,
            blX = 0.12f, blY = 0.85f
        )
        val pagePath = Path().apply {
            moveTo(quad.tlX * w, quad.tlY * h)
            lineTo(quad.trX * w, quad.trY * h)
            lineTo(quad.brX * w, quad.brY * h)
            lineTo(quad.blX * w, quad.blY * h)
            close()
        }
        canvas.drawPath(pagePath, Paint().apply { color = Color.WHITE; style = Paint.Style.FILL })

        val filterEngine = ScanFilterEngine()
        val warped = filterEngine.warpPerspectiveQuad(src, quad)
        assertNotNull("Expected warped bitmap to be produced", warped)
        try {
            val out = warped!!
            assertTrue("Warped bitmap should be portrait", out.height > out.width)
            val centerPixel = out.getPixel(out.width / 2, out.height / 2)
            assertTrue("Center pixel should be white paper", Color.red(centerPixel) > 220)
            val nearCorner = out.getPixel(8, 8)
            assertTrue("Warped corner should be inside paper, not black surround", Color.red(nearCorner) > 180)
        } finally {
            if (warped != null && warped !== src) warped.recycle()
            src.recycle()
        }
    }

    @Test
    fun `normalized quad rotatedCcw90 preserves convexity and rotates corners cleanly`() {
        val q = NormalizedQuad(
            tlX = 0.1f, tlY = 0.2f,
            trX = 0.8f, trY = 0.2f,
            brX = 0.8f, brY = 0.9f,
            blX = 0.1f, blY = 0.9f
        )
        val rotated = q.rotatedCcw90()
        assertTrue(rotated.isValidConvex())
        val fourTimes = q.rotatedCcw90().rotatedCcw90().rotatedCcw90().rotatedCcw90()
        assertEquals(q.tlX, fourTimes.tlX, 0.001f)
        assertEquals(q.tlY, fourTimes.tlY, 0.001f)
        assertEquals(q.brX, fourTimes.brX, 0.001f)
        assertEquals(q.brY, fourTimes.brY, 0.001f)
    }
}
