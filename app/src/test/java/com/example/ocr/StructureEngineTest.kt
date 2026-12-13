package com.example.ocr

import com.example.data.model.DocumentType
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StructureEngineTest {

    private val engine = StructureEngine()

    @Test
    fun `empty blocks return DOCUMENT with null table and zero fabricated rows`() {
        val result = engine.analyze(emptyList())
        assertEquals(DocumentType.DOCUMENT, result.documentType)
        assertNull(result.table)
        assertEquals(0, result.blocks.size)
    }

    @Test
    fun `single column prose lines classify as TEXT`() {
        val blocks = listOf(
            OcrBlockData("1", "Dear Customer, thank you for your payment.", OcrBox(40, 100, 720, 130)),
            OcrBlockData("2", "Your subscription remains active until next month.", OcrBox(42, 150, 740, 180)),
            OcrBlockData("3", "Please keep this receipt for your personal records.", OcrBox(40, 200, 710, 230)),
            OcrBlockData("4", "Contact support if you have any questions.", OcrBox(41, 250, 680, 280))
        )

        val result = engine.analyze(blocks)
        assertEquals(DocumentType.TEXT, result.documentType)
        assertNull(result.table)
    }

    @Test
    fun `aligned multi column bill boxes reconstruct TABLE with headers`() {
        val blocks = listOf(
            // Header row (y ~ 100)
            OcrBlockData("h1", "Item", OcrBox(50, 95, 160, 125)),
            OcrBlockData("h2", "Qty", OcrBox(320, 95, 390, 125)),
            OcrBlockData("h3", "Amount", OcrBox(540, 95, 670, 125)),
            // Row 1 (y ~ 160)
            OcrBlockData("r1c1", "Rice 5kg", OcrBox(52, 155, 200, 185)),
            OcrBlockData("r1c2", "2", OcrBox(325, 155, 360, 185)),
            OcrBlockData("r1c3", "640", OcrBox(545, 155, 620, 185)),
            // Row 2 (y ~ 220)
            OcrBlockData("r2c1", "Mustard Oil", OcrBox(48, 215, 220, 245)),
            OcrBlockData("r2c2", "1", OcrBox(322, 215, 355, 245)),
            OcrBlockData("r2c3", "185", OcrBox(542, 215, 615, 245))
        )

        val result = engine.analyze(blocks)
        assertEquals(DocumentType.TABLE, result.documentType)
        val table = result.table
        assertNotNull(table)
        assertEquals(listOf("Item", "Qty", "Amount"), table!!.headers)
        assertEquals(2, table.rowCount)
        assertEquals(listOf("Rice 5kg", "2", "640"), table.rows[0])
        assertEquals(listOf("Mustard Oil", "1", "185"), table.rows[1])
    }

    @Test
    fun `organization mode applies feeder log sheet template hints`() {
        val blocks = listOf(
            OcrBlockData("h1", "Time", OcrBox(40, 80, 120, 110)),
            OcrBlockData("h2", "Feeder", OcrBox(220, 80, 340, 110)),
            OcrBlockData("h3", "kV", OcrBox(460, 80, 520, 110)),
            OcrBlockData("h4", "MW", OcrBox(640, 80, 710, 110)),
            OcrBlockData("r1c1", "08:00", OcrBox(42, 140, 130, 170)),
            OcrBlockData("r1c2", "Town-1", OcrBox(222, 140, 350, 170)),
            OcrBlockData("r1c3", "11.2", OcrBox(462, 140, 530, 170)),
            OcrBlockData("r1c4", "4.8", OcrBox(642, 140, 705, 170)),
            OcrBlockData("r2c1", "09:00", OcrBox(40, 200, 130, 230)),
            OcrBlockData("r2c2", "Town-1", OcrBox(220, 200, 350, 230)),
            OcrBlockData("r2c3", "11.1", OcrBox(460, 200, 530, 230)),
            OcrBlockData("r2c4", "5.1", OcrBox(640, 200, 705, 230))
        )

        val result = engine.analyze(blocks, organizationMode = true)
        assertEquals(DocumentType.TABLE, result.documentType)
        assertEquals("Feeder Log Sheet", result.table?.templateUsed)
        assertEquals(listOf("Time", "Feeder", "Voltage (kV)", "Load (MW)"), result.table?.headers)
    }

    @Test
    fun `analyzeMultiPage merges rows across multiple pages without dropping page 2 rows`() {
        val page1 = listOf(
            OcrBlockData("h1", "Item", OcrBox(50, 95, 160, 125)),
            OcrBlockData("h2", "Qty", OcrBox(320, 95, 390, 125)),
            OcrBlockData("h3", "Amount", OcrBox(540, 95, 670, 125)),
            OcrBlockData("r1c1", "Wheat 10kg", OcrBox(52, 155, 200, 185)),
            OcrBlockData("r1c2", "1", OcrBox(325, 155, 360, 185)),
            OcrBlockData("r1c3", "420", OcrBox(545, 155, 620, 185))
        )
        val page2 = listOf(
            OcrBlockData("p2h1", "Item", OcrBox(50, 95, 160, 125)),
            OcrBlockData("p2h2", "Qty", OcrBox(320, 95, 390, 125)),
            OcrBlockData("p2h3", "Amount", OcrBox(540, 95, 670, 125)),
            OcrBlockData("r2c1", "Sugar 2kg", OcrBox(48, 155, 220, 185)),
            OcrBlockData("r2c2", "2", OcrBox(322, 155, 355, 185)),
            OcrBlockData("r2c3", "96", OcrBox(542, 155, 615, 185))
        )

        val result = engine.analyzeMultiPage(listOf(page1, page2))
        assertEquals(DocumentType.TABLE, result.documentType)
        val table = result.table
        assertNotNull(table)
        assertEquals(2, table!!.rowCount)
        assertEquals("Wheat 10kg", table.rows[0][0])
        assertEquals("Sugar 2kg", table.rows[1][0])
    }
}
