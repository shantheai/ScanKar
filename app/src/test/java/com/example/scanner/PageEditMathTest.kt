package com.example.scanner

import org.junit.Assert.assertEquals
import org.junit.Test

class PageEditMathTest {

    @Test
    fun `compression savings percent computes accurately and clamps bounds`() {
        assertEquals(50, PageEditEngine.calculateCompressionSavingsPercent(1000L, 500L))
        assertEquals(0, PageEditEngine.calculateCompressionSavingsPercent(1000L, 1200L))
        assertEquals(0, PageEditEngine.calculateCompressionSavingsPercent(0L, 0L))
        assertEquals(99, PageEditEngine.calculateCompressionSavingsPercent(10_000L, 10L))
    }
}
