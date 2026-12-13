package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.print.PageRange
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrBox
import com.example.data.model.OcrWordData
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.data.model.TableData
import com.example.data.storage.FileStorageManager
import com.example.ocr.StructureEngine
import com.example.scanner.DocumentPrintHelper
import com.example.scanner.ImageProcessor
import com.example.scanner.OoxmlExporter
import com.example.scanner.PdfBuildOptions
import com.example.scanner.PdfGenerator
import com.example.scanner.PdfImageExporter
import com.example.scanner.PdfImportEngine
import com.example.scanner.PdfPageInput
import com.example.scanner.ScanFilterEngine
import com.example.ui.navigation.LaunchIntentParser
import com.example.ui.navigation.PendingLaunchAction
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SprintAuditRegressionTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
    }

    @Test
    fun `SEC-02 deleteTempUri deletes cache file URIs only and never deletes content or outside URIs`() {
        val storage = FileStorageManager(context)
        val insideCache = File(context.cacheDir, "mlkit_temp_${System.nanoTime()}.jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val outsideCache = File(context.filesDir, "user_doc_${System.nanoTime()}.jpg").apply {
            writeBytes(byteArrayOf(4, 5, 6))
        }
        try {
            // File inside cacheDir -> deleted
            storage.deleteTempUri(Uri.fromFile(insideCache))
            assertFalse(insideCache.exists())

            // File outside cacheDir -> untouched
            storage.deleteTempUri(Uri.fromFile(outsideCache))
            assertTrue(outsideCache.exists())

            // Content URI (e.g., user gallery MediaStore URI) -> strictly no-op without throwing
            val galleryUri = Uri.parse("content://media/external/images/media/12345")
            storage.deleteTempUri(galleryUri)
        } finally {
            insideCache.delete()
            outsideCache.delete()
        }
    }

    @Test
    fun `PDF-01 PDF-02 PDF-04 PERF-02 searchable PDF draws words over bitmap fails on corrupt page and respects FIT_IMAGE vs A4`() {
        val tempDir = File(context.cacheDir, "pdf_gen_test_${System.nanoTime()}").apply { mkdirs() }
        val wideImg = File(tempDir, "wide_receipt.jpg")
        val corruptImg = File(tempDir, "corrupt.jpg").apply { writeBytes(byteArrayOf(0, 1, 2, 3, 4)) }
        val failPdf = File(tempDir, "fail.pdf")

        try {
            val bmp = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(Color.WHITE)
            FileOutputStream(wideImg).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }

            // PERF-02: FIT_IMAGE preserves exact 2:1 aspect ratio with zero letterbox bars; A4 adds letterbox padding
            val fitGeom = PdfGenerator.computePageGeometry(800, 400, PdfPageSizeMode.FIT_IMAGE)
            assertEquals(842, fitGeom.pageWidth)
            assertEquals(421, fitGeom.pageHeight)
            assertEquals(0, fitGeom.destRect.left)
            assertEquals(0, fitGeom.destRect.top)
            assertEquals(842, fitGeom.destRect.width())
            assertEquals(421, fitGeom.destRect.height())

            val a4Geom = PdfGenerator.computePageGeometry(800, 400, PdfPageSizeMode.A4)
            assertEquals(842, a4Geom.pageWidth)
            assertEquals(595, a4Geom.pageHeight)
            assertTrue("A4 letterboxes non-A4 aspect vertically", a4Geom.destRect.top > 50)

            // PDF-01 & PDF-04: Verify bitmap is painted FIRST, then invisible per-word runs ON TOP
            val drawLog = mutableListOf<String>()
            val drawnAlphas = mutableListOf<Int>()
            val recordingCanvas = object : Canvas() {
                override fun drawBitmap(
                    bitmap: Bitmap,
                    src: android.graphics.Rect?,
                    dst: android.graphics.Rect,
                    paint: Paint?
                ) {
                    drawLog.add("BITMAP")
                }

                override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                    drawLog.add("TEXT:$text")
                    drawnAlphas.add(Color.alpha(paint.color))
                }
            }

            val generator = PdfGenerator(context, ImageProcessor())
            val block = OcrBlockData(
                id = "b1",
                text = "Invoice रसीद 123",
                box = OcrBox(40, 60, 420, 110),
                words = listOf(
                    OcrWordData("Invoice", OcrBox(40, 60, 180, 110)),
                    OcrWordData("रसीद", OcrBox(190, 60, 310, 110)),
                    OcrWordData("123", OcrBox(320, 60, 420, 110))
                )
            )
            generator.renderPageOntoCanvas(
                canvas = recordingCanvas,
                bitmap = bmp,
                pageInput = PdfPageInput(wideImg, listOf(block), 800, 400),
                geometry = fitGeom,
                searchable = true
            )
            assertEquals(listOf("BITMAP", "TEXT:Invoice", "TEXT:रसीद", "TEXT:123"), drawLog)
            assertTrue("Searchable text runs must use near-zero alpha (1) so Skia retains glyphs", drawnAlphas.all { it in 1..3 })
            bmp.recycle()

            // PDF-02: corrupt/undecodable page must NOT be silently skipped; generator must return false
            val okCorrupt = generator.generatePdfFromPages(
                pages = listOf(
                    PdfPageInput(wideImg, emptyList(), 800, 400),
                    PdfPageInput(corruptImg, emptyList(), 800, 400)
                ),
                outputPdfFile = failPdf,
                options = PdfBuildOptions(searchable = false, quality = PdfQuality.STANDARD)
            )
            assertFalse(okCorrupt)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `OCR-02 adaptive Sauvola binarization preserves ink and white paper across uneven lighting`() = runTest {
        val w = 240
        val h = 160
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()

        // Left half: bright daylight paper (luma ~235); Right half: heavy shadow paper (luma ~115)
        paint.color = Color.rgb(235, 235, 235)
        canvas.drawRect(0f, 0f, w / 2f, h.toFloat(), paint)
        paint.color = Color.rgb(115, 115, 115)
        canvas.drawRect(w / 2f, 0f, w.toFloat(), h.toFloat(), paint)

        // Draw crisp dark ink bars in both bright and shadowed halves
        paint.color = Color.rgb(30, 30, 30)
        canvas.drawRect(25f, 70f, 95f, 84f, paint)
        paint.color = Color.rgb(25, 25, 25)
        canvas.drawRect(145f, 70f, 215f, 84f, paint)

        val engine = ScanFilterEngine()
        engine.applyMonochromeDocumentPassStriped(bmp, isEco = false)

        // Bright paper stays bright white, shadowed paper ALSO stays bright white (no black blob!)
        assertTrue("Bright paper should stay white", Color.red(bmp.getPixel(50, 20)) > 200)
        assertTrue("Shadowed paper should stay white (no black blob)", Color.red(bmp.getPixel(180, 20)) > 200)
        // Ink strokes in both bright and shadowed halves stay dark
        assertTrue("Ink in bright half should stay dark", Color.red(bmp.getPixel(60, 77)) < 80)
        assertTrue("Ink in shadow half should stay dark", Color.red(bmp.getPixel(180, 77)) < 80)

        bmp.recycle()
    }

    @Test
    fun `PRINT-01 writeSelectedPagesToStream honors requested PageRange subset`() {
        val tempPdf = File.createTempFile("print_subset_", ".pdf")
        try {
            PDDocument().use { doc ->
                repeat(4) { doc.addPage(PDPage(PDRectangle.A4)) }
                doc.save(tempPdf)
            }
            assertEquals(4, DocumentPrintHelper.readPdfPageCount(tempPdf))

            val out = ByteArrayOutputStream()
            val written = DocumentPrintHelper.writeSelectedPagesToStream(
                pdfFile = tempPdf,
                ranges = arrayOf(PageRange(1, 2)),
                output = out
            )
            assertNotNull(written)
            assertEquals(1, written!!.size)
            assertEquals(1, written[0].start)
            assertEquals(2, written[0].end)

            PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { subset ->
                assertEquals(2, subset.numberOfPages)
            }
        } finally {
            tempPdf.delete()
        }
    }

    @Test
    fun `ENG-03 allocateScaledHeights sums strictly to budget with zero tail cropping`() {
        val heights = listOf(3101, 2987, 3053, 3119, 2999, 3077, 3111)
        val budget = 11904
        val allocated = PdfImageExporter.allocateScaledHeights(heights, budget)
        assertEquals(heights.size, allocated.size)
        assertEquals(budget, allocated.sum())
        assertTrue(allocated.all { it >= 1 })
    }

    @Test
    fun `ENG-05 stripPdfExtension removes mixed-case pdf suffixes`() {
        assertEquals("Invoice", PdfImportEngine.stripPdfExtension("Invoice.Pdf"))
        assertEquals("REPORT", PdfImportEngine.stripPdfExtension("REPORT.PDF"))
        assertEquals("notes.v1", PdfImportEngine.stripPdfExtension("notes.v1.pdf"))
        assertEquals("plain_file", PdfImportEngine.stripPdfExtension("plain_file"))
    }

    @Test
    fun `DOC-01 writeDocx emits tblGrid tcW and docProps metadata parts`() {
        val outFile = File.createTempFile("docx_audit_", ".docx")
        try {
            val exporter = OoxmlExporter()
            val ok = exporter.writeDocx(
                title = "Quarterly Summary",
                paragraphs = listOf("Overview paragraph"),
                table = TableData(
                    headers = listOf("Month", "Revenue"),
                    rows = listOf(listOf("Jan", "12000"))
                ),
                outputFile = outFile
            )
            assertTrue(ok)
            ZipFile(outFile).use { zip ->
                val names = zip.entries().toList().map { it.name }.toSet()
                assertTrue("docProps/core.xml" in names)
                assertTrue("docProps/app.xml" in names)
                val docXml = zip.getInputStream(zip.getEntry("word/document.xml"))
                    .bufferedReader(Charsets.UTF_8).readText()
                assertTrue(docXml.contains("<w:tblGrid>"))
                assertTrue(docXml.contains("<w:gridCol "))
                assertTrue(docXml.contains("<w:tcW "))
            }
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun `OCR-01 StructureEngine does not consume a single-cell document title row as table headers`() {
        val engine = StructureEngine()
        val blocks = listOf(
            // Single-cell centered document title at top
            OcrBlockData("t1", "ACME MONTHLY BILL", OcrBox(50, 40, 300, 70)),
            // Multi-column numeric rows below
            OcrBlockData("r1c1", "Item A", OcrBox(50, 120, 170, 150)),
            OcrBlockData("r1c2", "2", OcrBox(320, 120, 360, 150)),
            OcrBlockData("r1c3", "450", OcrBox(540, 120, 620, 150)),
            OcrBlockData("r2c1", "Item B", OcrBox(50, 180, 170, 210)),
            OcrBlockData("r2c2", "3", OcrBox(320, 180, 360, 210)),
            OcrBlockData("r2c3", "600", OcrBox(540, 180, 620, 210))
        )

        val result = engine.analyze(blocks)
        val table = result.table
        assertNotNull(table)
        // Because the first row has only 1 non-blank cell across 3 columns, it must NOT be used as header
        assertEquals(listOf("Col 1", "Col 2", "Col 3"), table!!.headers)
        assertEquals(3, table.rowCount)
    }

    @Test
    fun `LaunchIntentParser parses widget shortcuts share intents and scankaro deep links`() {
        assertEquals(
            PendingLaunchAction.QuickScan,
            LaunchIntentParser.parse(Intent(LaunchIntentParser.ACTION_QUICK_SCAN))
        )
        assertEquals(
            PendingLaunchAction.ScanIdCard,
            LaunchIntentParser.parse(Intent(LaunchIntentParser.ACTION_SCAN_ID))
        )
        assertEquals(
            PendingLaunchAction.ImportToPdf,
            LaunchIntentParser.parse(Intent(LaunchIntentParser.ACTION_IMPORT_TO_PDF))
        )

        val imgUri = Uri.parse("content://gallery/photo/1")
        val sendImg = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, imgUri)
        }
        assertEquals(PendingLaunchAction.SharedImages(listOf(imgUri)), LaunchIntentParser.parse(sendImg))

        val pdfUri = Uri.parse("content://downloads/doc.pdf")
        val sendPdf = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, pdfUri)
        }
        assertEquals(PendingLaunchAction.SharedPdf(pdfUri), LaunchIntentParser.parse(sendPdf))

        val imgUri2 = Uri.parse("content://gallery/photo/2")
        val sendMulti = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(imgUri, imgUri2))
        }
        assertEquals(
            PendingLaunchAction.SharedImages(listOf(imgUri, imgUri2)),
            LaunchIntentParser.parse(sendMulti)
        )

        val deepLink = Intent(Intent.ACTION_VIEW, Uri.parse("scankaro://doc/42"))
        assertEquals(PendingLaunchAction.OpenDocument(42L), LaunchIntentParser.parse(deepLink))

        val invalidDeepLink = Intent(Intent.ACTION_VIEW, Uri.parse("scankaro://doc/notanumber"))
        assertNull(LaunchIntentParser.parse(invalidDeepLink))
    }
}
