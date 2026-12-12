package com.example.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ScanFilterEngineTest {

    @Test
    fun rotateLeftDegrees_cyclesCleanlyCounterClockwise() {
        assertEquals(270, ScanReviewMath.rotateLeftDegrees(0))
        assertEquals(180, ScanReviewMath.rotateLeftDegrees(270))
        assertEquals(90, ScanReviewMath.rotateLeftDegrees(180))
        assertEquals(0, ScanReviewMath.rotateLeftDegrees(90))
    }

    @Test
    fun formatDefaultScanTitle_usesScanKaroBrandingAndTimestamp() {
        val title = ScanReviewMath.formatDefaultScanTitle(1765545900000L, Locale.US)
        assertTrue(title.startsWith("ScanKaro "))
        assertTrue(title.matches(Regex("""ScanKaro \d{2}-\d{2}-\d{4} \d{2}\.\d{2}""")))
    }

    @Test
    fun normalizedCropRect_clampsInvertedAndOversizedBounds() {
        val clamped = NormalizedCropRect(left = -0.3f, top = 0.95f, right = 0.05f, bottom = 0.2f).clamped()
        assertEquals(0f, clamped.left, 0.001f)
        assertTrue(clamped.right - clamped.left >= NormalizedCropRect.MIN_SPAN - 0.001f)
        assertTrue(clamped.bottom - clamped.top >= NormalizedCropRect.MIN_SPAN - 0.001f)
        assertTrue(clamped.right <= 1f)
        assertTrue(clamped.bottom <= 1f)
    }

    @Test
    fun normalizedCropRect_moveHandleRespectsMinimumSpan() {
        val moved = NormalizedCropRect.FULL
            .moveHandle(CropHandle.TOP_LEFT, dx = 0.95f, dy = 0.95f)
        assertTrue(moved.right - moved.left >= NormalizedCropRect.MIN_SPAN - 0.001f)
        assertTrue(moved.bottom - moved.top >= NormalizedCropRect.MIN_SPAN - 0.001f)
        assertFalse(moved.isFullFrame())

        val expandedBack = moved
            .moveHandle(CropHandle.TOP_LEFT, dx = -2f, dy = -2f)
        assertTrue(expandedBack.isFullFrame())
    }

    @Test
    fun buildColorMatrixValues_producesIdentityForOriginalAndDistinctPresets() {
        val original = ScanReviewMath.buildColorMatrixValues(
            filter = ScanPageFilter.ORIGINAL,
            brightness = 0f,
            contrast = 1f
        )
        assertEquals(20, original.size)
        assertEquals(1f, original[0], 0.001f)
        assertEquals(0f, original[4], 0.001f)
        assertEquals(1f, original[6], 0.001f)
        assertEquals(1f, original[12], 0.001f)

        // Monochrome presets should have identical RGB channel weights across R, G, B rows
        listOf(ScanPageFilter.BW, ScanPageFilter.ECO, ScanPageFilter.GRAYSCALE).forEach { mono ->
            val m = ScanReviewMath.buildColorMatrixValues(mono)
            assertEquals(20, m.size)
            assertEquals(m[0], m[5], 0.001f)
            assertEquals(m[1], m[6], 0.001f)
            assertEquals(m[2], m[7], 0.001f)
        }

        // Positive brightness increases translation offset
        val brighter = ScanReviewMath.buildColorMatrixValues(
            filter = ScanPageFilter.ENHANCE,
            brightness = 0.35f,
            contrast = 1.1f
        )
        val neutral = ScanReviewMath.buildColorMatrixValues(
            filter = ScanPageFilter.ENHANCE,
            brightness = 0f,
            contrast = 1.1f
        )
        assertTrue(brighter[4] > neutral[4])
    }
}
