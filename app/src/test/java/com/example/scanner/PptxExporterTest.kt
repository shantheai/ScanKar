package com.example.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

class PptxExporterTest {

    private val exporter = PptxExporter(ImageProcessor())

    @Test
    fun `writePptx creates valid OOXML presentation with embedded slides`() {
        val tempDir = Files.createTempDirectory("pptx_test").toFile()
        try {
            val img1 = File(tempDir, "p1.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)) }
            val img2 = File(tempDir, "p2.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 4, 5, 6)) }
            val outPptx = File(tempDir, "deck.pptx")

            val ok = exporter.writePptx(
                documentTitle = "Quarterly & Budget <2026>",
                slides = listOf(
                    PptxSlideInput(img1, widthPx = 1200, heightPx = 1600),
                    PptxSlideInput(img2, widthPx = 1920, heightPx = 1080)
                ),
                outputFile = outPptx
            )

            assertTrue(ok)
            assertTrue(outPptx.exists() && outPptx.length() > 0L)

            ZipFile(outPptx).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.toSet()
                assertTrue("[Content_Types].xml" in names)
                assertTrue("_rels/.rels" in names)
                assertTrue("ppt/presentation.xml" in names)
                assertTrue("ppt/slides/slide1.xml" in names)
                assertTrue("ppt/slides/slide2.xml" in names)
                assertTrue("ppt/media/image1.jpg" in names)
                assertTrue("ppt/media/image2.jpg" in names)

                val slide1Xml = zip.getInputStream(zip.getEntry("ppt/slides/slide1.xml")).bufferedReader().readText()
                assertTrue(slide1Xml.contains("Quarterly &amp; Budget &lt;2026&gt;"))
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `writePptx returns false when slide list is empty`() {
        val out = File.createTempFile("empty_deck", ".pptx")
        try {
            assertFalse(exporter.writePptx("Empty", emptyList(), out))
        } finally {
            out.delete()
        }
    }

    @Test
    fun `fitImageToSlideEmu centers image within 16x9 slide margins`() {
        val portrait = exporter.fitImageToSlideEmu(widthPx = 1000, heightPx = 2000)
        assertTrue(portrait.extY <= PptxExporter.SLIDE_HEIGHT_EMU - PptxExporter.MARGIN_EMU * 2)
        assertTrue(portrait.offX > PptxExporter.MARGIN_EMU)
        assertEquals(PptxExporter.SLIDE_WIDTH_EMU, portrait.offX * 2 + portrait.extX)

        val landscape = exporter.fitImageToSlideEmu(widthPx = 1920, heightPx = 1080)
        assertTrue(landscape.extX <= PptxExporter.SLIDE_WIDTH_EMU - PptxExporter.MARGIN_EMU * 2)
        assertTrue(landscape.extY <= PptxExporter.SLIDE_HEIGHT_EMU - PptxExporter.MARGIN_EMU * 2)
    }
}
