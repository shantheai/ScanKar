package com.example.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ScanKarDatabase
import com.example.data.repository.DocumentRepository
import com.example.data.repository.SettingsRepository
import com.example.data.security.AppLockSessionManager
import com.example.data.security.BackupRestoreResult
import com.example.data.security.EncryptedBackupManager
import com.example.data.security.KeystoreCryptoHelper
import com.example.data.security.OrganizationUnlockManager
import com.example.data.security.PinLockManager
import com.example.data.storage.FileStorageManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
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
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfBoxAndBackupTest {

    private lateinit var context: Context
    private lateinit var workDir: File
    private lateinit var imageProcessor: ImageProcessor
    private lateinit var pdfBoxEngine: PdfBoxEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        workDir = File(context.cacheDir, "pdfbox_backup_test_${System.nanoTime()}").apply { mkdirs() }
        imageProcessor = ImageProcessor()
        pdfBoxEngine = PdfBoxEngine(imageProcessor)
    }

    @After
    fun tearDown() {
        workDir.deleteRecursively()
    }

    private fun createBlankPdf(name: String, pageCount: Int): File {
        val file = File(workDir, name)
        PDDocument().use { doc ->
            repeat(pageCount) {
                doc.addPage(PDPage(PDRectangle.A4))
            }
            doc.save(file)
        }
        return file
    }

    private fun createSampleJpeg(name: String, width: Int = 800, height: Int = 1100): File {
        val file = File(workDir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.DKGRAY
            strokeWidth = 6f
        }
        for (y in 80 until height step 70) {
            canvas.drawLine(60f, y.toFloat(), (width - 60).toFloat(), y.toFloat(), paint)
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun `lossless merge, extract, and rotate preserve PDF structure and page counts`() {
        val pdfA = createBlankPdf("a.pdf", 2)
        val pdfB = createBlankPdf("b.pdf", 3)
        val merged = File(workDir, "merged.pdf")

        assertTrue(pdfBoxEngine.mergePdfsLossless(listOf(pdfA, pdfB), merged))
        PDDocument.load(merged).use { doc ->
            assertEquals(5, doc.numberOfPages)
        }

        val extracted = File(workDir, "extracted.pdf")
        assertTrue(pdfBoxEngine.extractPagesLossless(merged, listOf(1, 3, 5), extracted))
        PDDocument.load(extracted).use { doc ->
            assertEquals(3, doc.numberOfPages)
        }

        val rotated = File(workDir, "rotated.pdf")
        assertTrue(pdfBoxEngine.rotatePdfLossless(extracted, 90, rotated, setOf(2)))
        PDDocument.load(rotated).use { doc ->
            assertEquals(0, doc.getPage(0).rotation)
            assertEquals(90, doc.getPage(1).rotation)
            assertEquals(0, doc.getPage(2).rotation)
        }
    }

    @Test
    fun `AES-256 encryptPdfAes256 and unlockPdf enforce real PDF passwords`() {
        val plain = createBlankPdf("plain.pdf", 2)
        val encrypted = File(workDir, "encrypted.pdf")
        val unlocked = File(workDir, "unlocked.pdf")

        assertFalse(pdfBoxEngine.isPdfEncrypted(plain))
        assertEquals(PdfUnlockResult.NotEncrypted, pdfBoxEngine.unlockPdf(plain, unlocked, "secret"))

        assertTrue(pdfBoxEngine.encryptPdfAes256(plain, encrypted, userPassword = "ScanKaro2026"))
        assertTrue(pdfBoxEngine.isPdfEncrypted(encrypted))

        assertEquals(
            PdfUnlockResult.WrongPassword,
            pdfBoxEngine.unlockPdf(encrypted, unlocked, "WrongPass")
        )

        val unlockRes = pdfBoxEngine.unlockPdf(encrypted, unlocked, "ScanKaro2026")
        assertTrue(unlockRes is PdfUnlockResult.Unlocked)
        assertEquals(2, (unlockRes as PdfUnlockResult.Unlocked).pageCount)
        assertFalse(pdfBoxEngine.isPdfEncrypted(unlocked))
    }

    @Test
    fun `binary search target-KB compressor fits PDF under target byte budget`() {
        val img1 = createSampleJpeg("page1.jpg")
        val img2 = createSampleJpeg("page2.jpg")
        val outPdf = File(workDir, "portal_100kb.pdf")

        val result = pdfBoxEngine.compressImagesToTargetKbPdf(
            imageFiles = listOf(img1, img2),
            outputPdfFile = outPdf,
            targetKb = 100
        )

        assertNotNull(result)
        assertTrue(outPdf.exists())
        assertTrue(result!!.finalBytes <= 100L * 1024L)
        assertTrue(result.metTarget)
        PDDocument.load(outPdf).use { doc ->
            assertEquals(2, doc.numberOfPages)
        }
    }

    @Test
    fun `encrypted scankaro backup round-trips documents folders and rejects wrong password`() = runTest {
        val dbSource = Room.inMemoryDatabaseBuilder(context, ScanKarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbTarget = Room.inMemoryDatabaseBuilder(context, ScanKarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val fileStorage = FileStorageManager(context)
            val pdfGen = PdfGenerator(context, imageProcessor)
            val settingsRepo = SettingsRepository(
                context = context,
                cryptoHelper = KeystoreCryptoHelper(),
                organizationUnlockManager = OrganizationUnlockManager(context)
            )
            val lockSession = AppLockSessionManager(settingsRepo, PinLockManager())
            val sourceRepo = DocumentRepository(
                database = dbSource,
                documentDao = dbSource.documentDao(),
                folderDao = dbSource.folderDao(),
                fileStorageManager = fileStorage,
                imageProcessor = imageProcessor,
                pdfGenerator = pdfGen,
                pdfBoxEngine = pdfBoxEngine,
                ooxmlExporter = OoxmlExporter(),
                pptxExporter = PptxExporter(imageProcessor),
                idCardComposer = IdCardComposer(imageProcessor),
                appLockSessionManager = lockSession
            )
            sourceRepo.ensurePresetFoldersSeeded()
            val pageImg = createSampleJpeg("backup_page.jpg", 400, 500)
            sourceRepo.createDocumentFromLocalFiles(
                title = "UPSC Admit Card",
                pageImagePaths = listOf(pageImg.absolutePath),
                tags = listOf("Exam", "2026"),
                initialPageTexts = listOf("Union Public Service Commission Roll 99441")
            )

            val sourceBackupMgr = EncryptedBackupManager(
                context = context,
                database = dbSource,
                documentDao = dbSource.documentDao(),
                folderDao = dbSource.folderDao(),
                fileStorageManager = fileStorage,
                imageProcessor = imageProcessor
            )
            val archiveFile = File(workDir, "vault_backup.scankaro")
            assertFalse(sourceBackupMgr.createEncryptedBackup("short7", archiveFile))
            assertTrue(sourceBackupMgr.createEncryptedBackup("StrongPass99", archiveFile))
            assertTrue(archiveFile.exists() && archiveFile.length() > 64L)

            val targetBackupMgr = EncryptedBackupManager(
                context = context,
                database = dbTarget,
                documentDao = dbTarget.documentDao(),
                folderDao = dbTarget.folderDao(),
                fileStorageManager = fileStorage,
                imageProcessor = imageProcessor
            )
            val wrongRes = targetBackupMgr.restoreEncryptedBackup(archiveFile, "WrongPass99")
            assertEquals(BackupRestoreResult.WrongPasswordOrCorrupt, wrongRes)

            val okRes = targetBackupMgr.restoreEncryptedBackup(archiveFile, "StrongPass99")
            assertTrue(okRes is BackupRestoreResult.Restored)
            val restored = okRes as BackupRestoreResult.Restored
            assertEquals(1, restored.documentCount)
            assertEquals(4, restored.folderCount)

            val restoredDocs = dbTarget.documentDao().observeAllDocuments().first()
            assertEquals(1, restoredDocs.size)
            assertEquals("UPSC Admit Card", restoredDocs.first().document.title)
            assertTrue(restoredDocs.first().orderedPages.first().extractedText.contains("99441"))
        } finally {
            dbSource.close()
            dbTarget.close()
        }
    }
}
