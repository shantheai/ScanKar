package com.example.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CanvasCoordinateMathTest {

    @Test
    fun `pillarboxed portrait image inside square container maps touches accurately`() {
        val rect = CanvasCoordinateMath.computeFittedRect(
            containerWidth = 1000f,
            containerHeight = 1000f,
            imageWidth = 500,
            imageHeight = 1000
        )
        assertEquals(250f, rect.left, 0.01f)
        assertEquals(0f, rect.top, 0.01f)
        assertEquals(500f, rect.width, 0.01f)
        assertEquals(1000f, rect.height, 0.01f)

        // Touch at exact center of image (500, 500) -> (0.5, 0.5)
        val center = CanvasCoordinateMath.mapTouchToNormalizedImage(500f, 500f, 1000f, 1000f, 500, 1000)
        assertNotNull(center)
        assertEquals(0.5f, center!!.first, 0.001f)
        assertEquals(0.5f, center.second, 0.001f)

        // Touch at left pillarbox edge (250, 100) -> (0.0, 0.1)
        val leftEdge = CanvasCoordinateMath.mapTouchToNormalizedImage(250f, 100f, 1000f, 1000f, 500, 1000)!!
        assertEquals(0f, leftEdge.first, 0.001f)
        assertEquals(0.1f, leftEdge.second, 0.001f)

        // Round-trip back to canvas coordinates
        val canvasPt = CanvasCoordinateMath.mapNormalizedToCanvas(0.25f, 0.75f, 1000f, 1000f, 500, 1000)
        assertEquals(375f, canvasPt.first, 0.01f)
        assertEquals(750f, canvasPt.second, 0.01f)
    }

    @Test
    fun `letterboxed landscape image inside portrait container maps touches accurately`() {
        val rect = CanvasCoordinateMath.computeFittedRect(
            containerWidth = 600f,
            containerHeight = 1000f,
            imageWidth = 1200,
            imageHeight = 600
        )
        assertEquals(0f, rect.left, 0.01f)
        assertEquals(350f, rect.top, 0.01f)
        assertEquals(600f, rect.width, 0.01f)
        assertEquals(300f, rect.height, 0.01f)

        val mapped = CanvasCoordinateMath.mapTouchToNormalizedImage(300f, 500f, 600f, 1000f, 1200, 600)!!
        assertEquals(0.5f, mapped.first, 0.001f)
        assertEquals(0.5f, mapped.second, 0.001f)

        val back = CanvasCoordinateMath.mapNormalizedToCanvas(mapped.first, mapped.second, 600f, 1000f, 1200, 600)
        assertEquals(300f, back.first, 0.01f)
        assertEquals(500f, back.second, 0.01f)
    }

    @Test
    fun `zero-sized container returns null mapping safely`() {
        assertNull(CanvasCoordinateMath.mapTouchToNormalizedImage(10f, 10f, 0f, 0f, 800, 600))
    }
}
