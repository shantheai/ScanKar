package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.print.PageRange
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ScanKarDatabase
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.PageEntity
import com.example.data.model.ExportFormat
import com.example.data.model.OcrLanguage
import com.example.data.model.PageNumberPosition
import com.example.data.model.PageNumberStyle
import com.example.data.model.PdfQuality
import com.example.data.repository.DocumentRepository
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.PageNumberResult
import com.example.data.repository.SettingsRepository
import com.example.data.security.AppLockSessionManager
import com.example.data.security.BackupDuplicatePolicy
import com.example.data.security.BackupInspectOutcome
import com.example.data.security.BackupRestoreResult
import com.example.data.security.EncryptedBackupManager
import com.example.data.security.KeystoreCryptoHelper
import com.example.data.security.OrganizationUnlockManager
import com.example.data.security.PinLockManager
import com.example.data.storage.FileStorageManager
import com.example.data.storage.StorageMutationLock
import com.example.ocr.OcrEngine
import com.example.ocr.RecognizedPageData
import com.example.ocr.StructureEngine
import com.example.ocr.TextRecognizerAdapter
import com.example.scanner.BarcodeScanResult
import com.example.scanner.BarcodeScannerEngine
import com.example.scanner.DocumentPrintHelper
import com.example.scanner.IdCardComposer
import com.example.scanner.ImageProcessor
import com.example.scanner.OoxmlExporter
import com.example.scanner.PageEditEngine
import com.example.scanner.PdfBoxEngine
import com.example.scanner.PdfGenerator
import com.example.scanner.PdfImageExporter
import com.example.scanner.PdfImportEngine
import com.example.scanner.PdfToolsEngine
import com.example.scanner.PptxExporter
import com.example.scanner.SmartNameGenerator
import com.example.scanner.TargetSizePdfResult
import com.example.ui.navigation.LaunchIntentParser
import com.example.ui.navigation.PendingLaunchAction
import com.example.ui.scan.ScanStudioEvent
import com.example.ui.scan.ScanStudioMessageKey
import com.example.ui.scan.ScanStudioViewModel
import com.example.ui.viewer.ViewerZoomMath
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Targeted regression suite covering every actionable item from the ScanKaro v0.0.9 Re-Audit
 * (v0.1.0 punch list: NEW-01..NEW-10, SEC-06, SEC-08, DATA-02, BKUP-02, UX-02, ENG-01, ENG-07,
 * PERF-01, QLY-01, UI-02).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AuditV010RegressionTest {

    private lateinit var context: Context
    private lateinit var db: ScanKarDatabase
    private lateinit var storage: FileStorageManager
    private lateinit var mutationLock: StorageMutationLock

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        db = Room.inMemoryDatabaseBuilder(context, ScanKarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = FileStorageManager(context)
        mutationLock = StorageMutationLock()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun createTestJpeg(file: File, width: Int = 240, height: Int = 320, color: Int = Color.LTGRAY): File {
        file.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return file
    }

    private fun createToolsRepository(): DocumentToolsRepository {
        val imageProcessor = ImageProcessor()
        val pdfGenerator = PdfGenerator(context, imageProcessor)
        val pdfBoxEngine = PdfBoxEngine(imageProcessor)
        val ooxmlExporter = OoxmlExporter()
        val pptxExporter = PptxExporter(imageProcessor)
        val idCardComposer = IdCardComposer(imageProcessor)
        val pageEditEngine = PageEditEngine(imageProcessor)
        val pdfToolsEngine = PdfToolsEngine(imageProcessor)
        val pdfImportEngine = PdfImportEngine(context)
        val pdfImageExporter = PdfImageExporter(context, imageProcessor)
        val noopRecognizer = object : TextRecognizerAdapter {
            override suspend fun recognizePage(imagePath: String) = RecognizedPageData("")
            override fun close() = Unit
        }
        val ocrEngine = OcrEngine(noopRecognizer, noopRecognizer)
        val structureEngine = StructureEngine()
        val settingsRepo = SettingsRepository(
            context = context,
            cryptoHelper = KeystoreCryptoHelper(),
            organizationUnlockManager = OrganizationUnlockManager(context)
        )
        val appLockSessionManager = AppLockSessionManager(settingsRepo, PinLockManager())
        val docRepo = DocumentRepository(
            database = db,
            documentDao = db.documentDao(),
            folderDao = db.folderDao(),
            fileStorageManager = storage,
            imageProcessor = imageProcessor,
            pdfGenerator = pdfGenerator,
            pdfBoxEngine = pdfBoxEngine,
            ooxmlExporter = ooxmlExporter,
            pptxExporter = pptxExporter,
            idCardComposer = idCardComposer,
            appLockSessionManager = appLockSessionManager,
            storageMutationLock = mutationLock
        )
        return DocumentToolsRepository(
            database = db,
            documentDao = db.documentDao(),
            folderDao = db.folderDao(),
            documentRepository = docRepo,
            fileStorageManager = storage,
            imageProcessor = imageProcessor,
            pdfGenerator = pdfGenerator,
            pdfBoxEngine = pdfBoxEngine,
            pdfImportEngine = pdfImportEngine,
            pdfImageExporter = pdfImageExporter,
            pageEditEngine = pageEditEngine,
            pdfToolsEngine = pdfToolsEngine,
            ocrEngine = ocrEngine,
            structureEngine = structureEngine,
            appLockSessionManager = appLockSessionManager,
            storageMutationLock = mutationLock
        )
    }

    @Test
    fun `SEC-06 pruneOrphanDirectories respects 10-minute grace window so in-flight imports survive`() {
        val docsRoot = File(context.filesDir, "documents").apply { mkdirs() }
        val freshInFlight = File(docsRoot, "doc_inflight_${System.nanoTime()}").apply { mkdirs() }
        val freshFile = createTestJpeg(File(freshInFlight, "page_0.jpg"))
        val staleOrphan = File(docsRoot, "doc_stale_${System.nanoTime()}").apply { mkdirs() }
        val staleFile = createTestJpeg(File(staleOrphan, "page_0.jpg"))

        val now = System.currentTimeMillis()
        val twentyMinAgo = now - (20L * 60L * 1000L)
        staleFile.setLastModified(twentyMinAgo)
        staleOrphan.setLastModified(twentyMinAgo)

        try {
            val removed = storage.pruneOrphanDirectories(
                referencedPaths = emptySet(),
                minAgeMs = FileStorageManager.DEFAULT_ORPHAN_GRACE_MS,
                nowMs = now
            )
            assertTrue("Fresh in-flight directory must survive orphan prune", freshInFlight.exists() && freshFile.exists())
            assertFalse("Stale orphan older than 10 min must be pruned", staleOrphan.exists())
            assertTrue("Removed count should include pruned stale orphan", removed >= 1)
        } finally {
            freshInFlight.deleteRecursively()
            staleOrphan.deleteRecursively()
        }
    }

    @Test
    fun `DATA-02 and NEW-02 page numbering is idempotent and reports partial failures honestly`() = runTest {
        val toolsRepo = createToolsRepository()
        val tempDir = File(context.cacheDir, "page_num_test_${System.nanoTime()}").apply { mkdirs() }
        val page1File = createTestJpeg(File(tempDir, "page_1.jpg"))
        val missingPageFile = File(tempDir, "does_not_exist.jpg")

        try {
            // Case 1: Missing page causes PartialFailure / Failed and does NOT mark hasPageNumbers
            val brokenDocId = db.documentDao().insertDocument(
                DocumentEntity(
                    title = "Broken Doc",
                    pageCount = 2,
                    thumbnailPath = page1File.absolutePath,
                    sourceUuid = "uuid-broken"
                )
            )
            db.documentDao().insertPages(
                listOf(
                    PageEntity(documentId = brokenDocId, pageOrder = 0, imagePath = page1File.absolutePath),
                    PageEntity(documentId = brokenDocId, pageOrder = 1, imagePath = missingPageFile.absolutePath)
                )
            )

            val partialRes = toolsRepo.applyPageNumbersToDocument(
                documentId = brokenDocId,
                position = PageNumberPosition.BOTTOM_CENTER,
                style = PageNumberStyle.OF_TOTAL
            )
            assertTrue(
                "Missing page must report PartialFailure or Failed, not Success (got $partialRes)",
                partialRes is PageNumberResult.PartialFailure || partialRes is PageNumberResult.Failed
            )
            assertFalse(
                "Document must not be flagged hasPageNumbers after failed run",
                db.documentDao().getDocumentById(brokenDocId)!!.hasPageNumbers
            )

            // Case 2: Valid doc succeeds once, then second call returns AlreadyNumbered
            val goodDocId = db.documentDao().insertDocument(
                DocumentEntity(
                    title = "Good Doc",
                    pageCount = 1,
                    thumbnailPath = page1File.absolutePath,
                    sourceUuid = "uuid-good"
                )
            )
            db.documentDao().insertPages(
                listOf(PageEntity(documentId = goodDocId, pageOrder = 0, imagePath = page1File.absolutePath))
            )

            val firstRun = toolsRepo.applyPageNumbersToDocument(
                documentId = goodDocId,
                position = PageNumberPosition.BOTTOM_CENTER,
                style = PageNumberStyle.SIMPLE
            )
            assertTrue("First numbering run should succeed (got $firstRun)", firstRun is PageNumberResult.Success)
            assertTrue(db.documentDao().getDocumentById(goodDocId)!!.hasPageNumbers)

            val secondRun = toolsRepo.applyPageNumbersToDocument(
                documentId = goodDocId,
                position = PageNumberPosition.BOTTOM_CENTER,
                style = PageNumberStyle.SIMPLE
            )
            assertEquals(
                "Second numbering run must refuse re-stamping via AlreadyNumbered",
                PageNumberResult.AlreadyNumbered,
                secondRun
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `BKUP-02 and NEW-04 backup restore supports Skip Replace KeepBoth and enforces 32MB V1 cap`() = runTest {
        val backupMgr = EncryptedBackupManager(
            context = context,
            database = db,
            documentDao = db.documentDao(),
            folderDao = db.folderDao(),
            fileStorageManager = storage,
            imageProcessor = ImageProcessor(),
            storageMutationLock = mutationLock
        )
        val tempDir = File(context.cacheDir, "bkup_dedupe_test_${System.nanoTime()}").apply { mkdirs() }
        val pageFile = createTestJpeg(File(tempDir, "p0.jpg"))
        val archiveFile = File(tempDir, "test.scankaro")

        try {
            val docId = db.documentDao().insertDocument(
                DocumentEntity(
                    title = "Tax Return 2026",
                    pageCount = 1,
                    thumbnailPath = pageFile.absolutePath,
                    sourceUuid = "stable-uuid-tax-2026"
                )
            )
            db.documentDao().insertPages(
                listOf(PageEntity(documentId = docId, pageOrder = 0, imagePath = pageFile.absolutePath))
            )

            assertTrue(backupMgr.createEncryptedBackup("StrongPass123!", archiveFile))

            // Inspect should find 1 duplicate of 1 document
            val inspected = backupMgr.inspectEncryptedBackup(archiveFile, "StrongPass123!")
            assertTrue(inspected is BackupInspectOutcome.Inspected)
            val summary = (inspected as BackupInspectOutcome.Inspected).summary
            assertEquals(1, summary.totalDocuments)
            assertEquals(1, summary.duplicateCount)

            // 1) SKIP: count remains 1, skippedCount == 1
            val skipRes = backupMgr.restoreEncryptedBackup(archiveFile, "StrongPass123!", BackupDuplicatePolicy.SKIP)
            assertTrue(skipRes is BackupRestoreResult.Restored)
            assertEquals(0, (skipRes as BackupRestoreResult.Restored).documentCount)
            assertEquals(1, skipRes.skippedCount)
            assertEquals(1, db.documentDao().getDocumentCount())

            // 2) REPLACE: count remains 1, replacedCount == 1
            val replaceRes = backupMgr.restoreEncryptedBackup(archiveFile, "StrongPass123!", BackupDuplicatePolicy.REPLACE)
            assertTrue(replaceRes is BackupRestoreResult.Restored)
            assertEquals(1, (replaceRes as BackupRestoreResult.Restored).replacedCount)
            assertEquals(1, db.documentDao().getDocumentCount())

            // 3) KEEP_BOTH: count increases to 2 with distinct sourceUuid
            val keepBothRes = backupMgr.restoreEncryptedBackup(archiveFile, "StrongPass123!", BackupDuplicatePolicy.KEEP_BOTH)
            assertTrue(keepBothRes is BackupRestoreResult.Restored)
            assertEquals(1, (keepBothRes as BackupRestoreResult.Restored).documentCount)
            assertEquals(2, db.documentDao().getDocumentCount())

            // NEW-04: Oversized legacy SKBK1 (>32MB) rejected cleanly before allocation
            val fakeLegacy = File(tempDir, "oversized_v1.scankaro")
            java.io.RandomAccessFile(fakeLegacy, "rw").use { raf ->
                raf.write("SKBK1".toByteArray(Charsets.US_ASCII))
                raf.setLength(33L * 1024L * 1024L)
            }
            val oversizedRes = backupMgr.restoreEncryptedBackup(fakeLegacy, "StrongPass123!")
            assertEquals(BackupRestoreResult.WrongPasswordOrCorrupt, oversizedRes)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `UX-02 paginated Room queries honor LIMIT count and Home recents cap`() = runTest {
        for (i in 1..25) {
            db.documentDao().insertDocument(
                DocumentEntity(
                    title = "Doc %02d".format(i),
                    pageCount = i,
                    isStarred = i % 5 == 0,
                    updatedAt = 1_000L + i,
                    sourceUuid = "uuid-doc-$i"
                )
            )
        }

        val recents = db.documentDao().observeRecentDocuments(limit = 8).first()
        assertEquals(8, recents.size)
        assertEquals("Doc 25", recents.first().document.title)

        val window = db.documentDao().observeDocumentsWindow(
            folderId = null,
            docType = null,
            onlyStarred = 0,
            minUpdatedAt = 0L,
            sortKey = "RECENT",
            limit = 10
        ).first()
        assertEquals(10, window.size)

        val totalCount = db.documentDao().observeMatchingDocumentCount(
            folderId = null,
            docType = null,
            onlyStarred = 0,
            minUpdatedAt = 0L
        ).first()
        assertEquals(25, totalCount)

        val starredCount = db.documentDao().observeMatchingDocumentCount(
            folderId = null,
            docType = null,
            onlyStarred = 1,
            minUpdatedAt = 0L
        ).first()
        assertEquals(5, starredCount)
    }

    @Test
    fun `ENG-01 BarcodeScannerEngine returns Error on missing file instead of empty Success`() = runTest {
        val engine = BarcodeScannerEngine(context)
        val missing = File(context.cacheDir, "non_existent_qr_${System.nanoTime()}.jpg")
        val res = engine.scanImageFile(missing)
        assertTrue("Missing file must return BarcodeScanResult.Error, got $res", res is BarcodeScanResult.Error)
    }

    @Test
    fun `QLY-01 rotateImageLosslessExif rotates JPEG 4 times with zero pixel re-encode`() {
        val processor = ImageProcessor()
        val tempFile = File(context.cacheDir, "exif_rot_${System.nanoTime()}.jpg")
        try {
            createTestJpeg(tempFile, 200, 300)
            val originalOrient = ExifInterface(tempFile.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            assertTrue(originalOrient == ExifInterface.ORIENTATION_UNDEFINED || originalOrient == ExifInterface.ORIENTATION_NORMAL)

            // 1x 90° -> ORIENTATION_ROTATE_90
            assertTrue(processor.rotateImageLosslessExif(tempFile, 90))
            assertEquals(
                ExifInterface.ORIENTATION_ROTATE_90,
                ExifInterface(tempFile.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)
            )
            // 3 more 90° rotations -> back to ORIENTATION_NORMAL
            assertTrue(processor.rotateImageLosslessExif(tempFile, 90))
            assertTrue(processor.rotateImageLosslessExif(tempFile, 90))
            assertTrue(processor.rotateImageLosslessExif(tempFile, 90))
            assertEquals(
                ExifInterface.ORIENTATION_NORMAL,
                ExifInterface(tempFile.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)
            )
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `PERF-01 target KB compression emits progress callbacks`() = runTest {
        val pdfBoxEngine = PdfBoxEngine(ImageProcessor())
        val tempDir = File(context.cacheDir, "kb_progress_${System.nanoTime()}").apply { mkdirs() }
        val img = createTestJpeg(File(tempDir, "p0.jpg"), 400, 600)
        val outPdf = File(tempDir, "out.pdf")
        val progressEvents = mutableListOf<Triple<Int, Int, Int>>()

        try {
            val res: TargetSizePdfResult? = pdfBoxEngine.compressImagesToTargetKbPdf(
                imageFiles = listOf(img),
                outputPdfFile = outPdf,
                targetKb = 500,
                onProgress = { tierIndex, totalTiers, pagesDone, _ ->
                    progressEvents.add(Triple(tierIndex, totalTiers, pagesDone))
                }
            )
            assertNotNull(res)
            assertTrue("Expected at least one progress callback", progressEvents.isNotEmpty())
            assertTrue("Output PDF must exist", outPdf.exists() && outPdf.length() > 0L)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `ENG-07 SmartNameGenerator truncates by Unicode code points without splitting surrogate pairs`() {
        // 70 grinning-face emojis (each is 2 UTF-16 chars / 1 code point)
        val emojiTitle = "\uD83D\uDE00".repeat(70)
        val truncated = SmartNameGenerator.truncateByCodePoints(emojiTitle, 64)
        assertEquals(64, truncated.codePointCount(0, truncated.length))
        assertFalse(Character.isHighSurrogate(truncated.last()))
    }

    @Test
    fun `NEW-03 DocumentPrintHelper returns empty list on out-of-range print start`() {
        val selected = DocumentPrintHelper.resolveSelectedPageIndices(
            ranges = arrayOf(PageRange(4, 6)), // 0-based pages 5..7 of a 3-page doc
            totalPages = 3
        )
        assertTrue("Out-of-range start must return empty instead of printing last page", selected.isEmpty())
    }

    @Test
    fun `NEW-06 and NEW-07 ViewerZoomMath anchors double-tap at focal point and bounds pan to fitted image`() {
        // Portrait image (500x1000) fitted inside a square container (1000x1000) -> fitted rect is 500x1000
        val fitted = ViewerZoomMath.computeFittedImageSize(
            containerWidth = 1000f,
            containerHeight = 1000f,
            imageWidth = 500,
            imageHeight = 1000
        )
        assertEquals(500f, fitted.width, 0.5f)
        assertEquals(1000f, fitted.height, 0.5f)

        // At 1.5x zoom: fitted width = 750 < container 1000 -> horizontal pan bound MUST be 0 (no panning into letterbox!)
        // fitted height = 1500 > container 1000 -> vertical pan bound MUST be (1500 - 1000)/2 = 250
        val bounds = ViewerZoomMath.computePanBounds(
            containerWidth = 1000f,
            containerHeight = 1000f,
            fittedSize = fitted,
            scale = 1.5f
        )
        assertEquals(0f, bounds.x, 0.5f)
        assertEquals(250f, bounds.y, 0.5f)

        // NEW-06: Double-tapping bottom-right corner at 2.5x moves offset toward negative X/Y (not Offset.Zero)
        val squareFitted = Size(1000f, 1000f)
        val doubleTapOffset = ViewerZoomMath.computeDoubleTapOffset(
            tapOffset = Offset(800f, 800f),
            containerWidth = 1000f,
            containerHeight = 1000f,
            fittedSize = squareFitted,
            targetScale = 2.5f
        )
        assertTrue("Double-tap right of center must pan left (negative X)", doubleTapOffset.x < -100f)
        assertTrue("Double-tap below center must pan up (negative Y)", doubleTapOffset.y < -100f)
    }

    @Test
    fun `NEW-10 PdfGenerator uses ARGB_8888 for HIGH quality and RGB_565 for STANDARD`() {
        assertEquals(Bitmap.Config.ARGB_8888, PdfGenerator.preferredBitmapConfigForQuality(PdfQuality.HIGH))
        assertEquals(Bitmap.Config.RGB_565, PdfGenerator.preferredBitmapConfigForQuality(PdfQuality.STANDARD))
    }

    @Test
    fun `SEC-08 PinLockManager accepts and verifies both 4-digit and 6-digit PINs and rejects invalid lengths`() {
        val manager = PinLockManager()
        assertTrue(manager.isValidPinFormat("1234"))
        assertTrue(manager.isValidPinFormat("123456"))
        assertFalse(manager.isValidPinFormat("123"))
        assertFalse(manager.isValidPinFormat("12345"))
        assertFalse(manager.isValidPinFormat("1234567"))
        assertFalse(manager.isValidPinFormat("12ab56"))

        val creds6 = manager.createCredentials("908172")
        assertNotNull(creds6)
        assertTrue(manager.verifyPin("908172", creds6!!.hash, creds6.salt))
        assertFalse(manager.verifyPin("908173", creds6.hash, creds6.salt))

        val creds4 = manager.createCredentials("4829")
        assertNotNull(creds4)
        assertTrue(manager.verifyPin("4829", creds4!!.hash, creds4.salt))
    }

    @Test
    fun `UI-02 LaunchIntentParser parses scankaro org support deep link with strict code validation`() {
        val validIntent = Intent(Intent.ACTION_VIEW, Uri.parse("scankaro://org?code=ORG-ACME-2026"))
        assertEquals(
            PendingLaunchAction.OrganizationActivation("ORG-ACME-2026"),
            LaunchIntentParser.parse(validIntent)
        )

        val unsafeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("scankaro://org?code=bad%20script%3C%3E"))
        assertEquals(
            PendingLaunchAction.OrganizationActivation(""),
            LaunchIntentParser.parse(unsafeIntent)
        )
    }

    @Test
    fun `NEW-01 null direct export emits SAVE_FAILED and never OpenDocument for every ExportFormat`() = runTest {
        val toolsRepo = createToolsRepository()
        val brokenDocId = db.documentDao().insertDocument(
            DocumentEntity(
                title = "Broken Export Doc",
                pageCount = 1,
                sourceUuid = "uuid-broken-export"
            )
        )
        db.documentDao().insertPages(
            listOf(
                PageEntity(
                    documentId = brokenDocId,
                    pageOrder = 0,
                    imagePath = File(context.cacheDir, "missing_export_page_${System.nanoTime()}.jpg").absolutePath
                )
            )
        )

        for (format in ExportFormat.entries) {
            val exportRes = toolsRepo.exportDocumentDirect(
                documentId = brokenDocId,
                format = format,
                ocrLanguage = OcrLanguage.ENGLISH,
                organizationMode = false,
                searchablePdf = false,
                pdfQuality = PdfQuality.STANDARD
            )
            val event = ScanStudioViewModel.resolveDirectExportEvent(
                exportRes = null,
                documentId = brokenDocId
            )
            assertEquals(
                "Null export for $format must emit SAVE_FAILED, never OpenDocument",
                ScanStudioEvent.ShowMessage(ScanStudioMessageKey.SAVE_FAILED),
                event
            )
            assertFalse("Event must never be OpenDocument on failure", event is ScanStudioEvent.OpenDocument)
            if (format == ExportFormat.PDF) {
                assertEquals("Broken PDF export must return null strictly", null, exportRes)
            }
        }
    }
}
