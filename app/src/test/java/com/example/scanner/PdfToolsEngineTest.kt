package com.example.scanner

import com.example.data.model.PageNumberStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfToolsEngineTest {

    @Test
    fun parseSplitRanges_validatesAndClampsGroups() {
        val groups = PdfToolsEngine.parseSplitRanges("1-2, 4, 5-9", totalPages = 6)
        assertEquals(listOf(listOf(1, 2), listOf(4), listOf(5, 6)), groups)
    }

    @Test
    fun parseSplitRanges_handlesReversedRangesAndInvalidTokens() {
        val groups = PdfToolsEngine.parseSplitRanges("3-1, abc, 10", totalPages = 4)
        assertEquals(listOf(listOf(1, 2, 3)), groups)
    }

    @Test
    fun parseSplitRanges_ignoresCompletelyOutOfRangeBounds() {
        val groups = PdfToolsEngine.parseSplitRanges("5-8", totalPages = 3)
        assertTrue(groups.isEmpty())
    }

    @Test
    fun splitEveryNPages_chunksEvenlyWithRemainder() {
        val chunks = PdfToolsEngine.splitEveryNPages(totalPages = 5, chunkSize = 2)
        assertEquals(listOf(listOf(1, 2), listOf(3, 4), listOf(5)), chunks)
    }

    @Test
    fun formatPageNumberLabel_formatsAllStyles() {
        assertEquals("2", PdfToolsEngine.formatPageNumberLabel(2, 5, PageNumberStyle.SIMPLE))
        assertEquals("Page 2", PdfToolsEngine.formatPageNumberLabel(2, 5, PageNumberStyle.PAGE_PREFIX))
        assertEquals("2 / 5", PdfToolsEngine.formatPageNumberLabel(2, 5, PageNumberStyle.OF_TOTAL))
    }

    @Test
    fun computeRemainingIndices_filtersRemovedPages() {
        val remaining = PdfToolsEngine.computeRemainingIndices(5, setOf(2, 4))
        assertEquals(listOf(1, 3, 5), remaining)
    }

    @Test
    fun extractQuestionItems_groupsNumberedQuestionsAcrossFormats() {
        val ocr = """
            Exam Practice Sheet
            1. What is the capital of India?
            a) Mumbai  b) New Delhi
            Q2. Explain Newton's second law.
            Question 3 Define photosynthesis.
            (4) Solve 2x + 4 = 10
        """.trimIndent()

        val items = PdfToolsEngine.extractQuestionItems(ocr)
        assertEquals(4, items.size)
        assertEquals("Q1", items[0].numberLabel)
        assertTrue(items[0].promptText.contains("New Delhi"))
        assertEquals("Q2", items[1].numberLabel)
        assertEquals("Q3", items[2].numberLabel)
        assertEquals("Q4", items[3].numberLabel)

        val formatted = PdfToolsEngine.formatQuestionSetMarkdown(items)
        assertTrue(formatted.contains("Q1. What is the capital of India?"))
        assertTrue(formatted.contains("Q4. Solve 2x + 4 = 10"))
    }
}
