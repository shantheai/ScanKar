package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ScanKarDatabase
import com.example.data.model.OcrLanguage
import com.example.data.storage.FileStorageManager
import com.example.scanner.IdCardComposer
import com.example.scanner.ImageProcessor
import com.example.scanner.OoxmlExporter
import com.example.scanner.PdfGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocumentRepositoryTest {

    private lateinit var context: Context
    private lateinit var database: ScanKarDatabase
    private lateinit var repository: DocumentRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, ScanKarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val imageProcessor = ImageProcessor()
        val fileStorageManager = FileStorageManager(context)
        val pdfGenerator = PdfGenerator(context, imageProcessor)
        val ooxmlExporter = OoxmlExporter()
        val idCardComposer = IdCardComposer(imageProcessor)
        val pdfBoxEngine = com.example.scanner.PdfBoxEngine(imageProcessor)
        repository = DocumentRepository(
            database = database,
            documentDao = database.documentDao(),
            folderDao = database.folderDao(),
            fileStorageManager = fileStorageManager,
            imageProcessor = imageProcessor,
            pdfGenerator = pdfGenerator,
            pdfBoxEngine = pdfBoxEngine,
            ooxmlExporter = ooxmlExporter,
            pptxExporter = com.example.scanner.PptxExporter(),
            idCardComposer = idCardComposer
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `ensurePresetFoldersSeeded creates four default folders once`() = runTest {
        repository.ensurePresetFoldersSeeded()
        repository.ensurePresetFoldersSeeded()

        val folders = repository.observeFolders().first()
        assertEquals(4, folders.size)
        assertEquals(listOf("IDs", "Bills", "Notes", "Receipts"), folders.map { it.name })
    }

    @Test
    fun `fts search matches english and hindi ocr text as well as title and tags`() = runTest {
        val doc1 = repository.createDocumentFromLocalFiles(
            title = "Electricity Bill Oct",
            pageImagePaths = listOf("/tmp/p1.jpg"),
            tags = listOf("BESCOM", "Paid"),
            initialPageTexts = listOf("Consumer Number 88421 Total Rs 1450")
        )
        val doc2 = repository.createDocumentFromLocalFiles(
            title = "आधार कार्ड",
            pageImagePaths = listOf("/tmp/p2.jpg"),
            tags = listOf("KYC"),
            ocrLanguage = OcrLanguage.HINDI,
            initialPageTexts = listOf("भारत सरकार पहचान पत्र रमेश")
        )

        val ocrEnglishMatch = repository.observeDocuments("88421", null).first()
        assertEquals(listOf(doc1), ocrEnglishMatch.map { it.document.id })

        val tagMatch = repository.observeDocuments("BESCOM", null).first()
        assertEquals(listOf(doc1), tagMatch.map { it.document.id })

        val hindiMatch = repository.observeDocuments("रमेश", null).first()
        assertEquals(listOf(doc2), hindiMatch.map { it.document.id })

        val specialCharQuery = repository.observeDocuments("\"Electricity\" (Bill) -*:^%", null).first()
        assertEquals(listOf(doc1), specialCharQuery.map { it.document.id })
    }

    @Test
    fun `fts excludes documentId from numeric searches and hides locked document OCR text and tags`() = runTest {
        val docId = repository.createDocumentFromLocalFiles(
            title = "Confidential Tax Return",
            pageImagePaths = listOf("/tmp/tax.jpg"),
            tags = listOf("SecretPanTag"),
            initialPageTexts = listOf("SecretSalaryTokenXYZ")
        )

        // Searching by numeric documentId alone should NOT match because documentId is UNINDEXED
        val numericIdMatch = repository.observeDocuments(docId.toString(), null).first()
        assertTrue(numericIdMatch.isEmpty())

        // While unlocked, OCR text and tags are searchable
        assertEquals(
            listOf(docId),
            repository.observeDocuments("SecretSalaryTokenXYZ", null).first().map { it.document.id }
        )
        assertEquals(
            listOf(docId),
            repository.observeDocuments("SecretPanTag", null).first().map { it.document.id }
        )

        // Lock the document -> OCR text and tags must immediately disappear from FTS index
        repository.setDocumentLocked(docId, true)
        assertTrue(repository.observeDocuments("SecretSalaryTokenXYZ", null).first().isEmpty())
        assertTrue(repository.observeDocuments("SecretPanTag", null).first().isEmpty())

        // Unlock the document -> OCR text and tags become searchable again immediately
        repository.setDocumentLocked(docId, false)
        assertEquals(
            listOf(docId),
            repository.observeDocuments("SecretSalaryTokenXYZ", null).first().map { it.document.id }
        )
    }

    @Test
    fun `reorderPages and deletePage update page order and invalidate pdf`() = runTest {
        val tempDir = File(context.cacheDir, "repo_test_${System.currentTimeMillis()}").apply { mkdirs() }
        val p1 = File(tempDir, "p1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val p2 = File(tempDir, "p2.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val pdf = File(tempDir, "doc.pdf").apply { writeBytes(byteArrayOf(9, 9)) }

        val docId = repository.createDocumentFromLocalFiles(
            title = "Class Notes",
            pageImagePaths = listOf(p1.absolutePath, p2.absolutePath),
            pdfPath = pdf.absolutePath
        )

        val initial = repository.observeDocument(docId).first()!!
        val originalIds = initial.orderedPages.map { it.id }

        repository.reorderPages(docId, originalIds.reversed())
        val afterReorder = repository.observeDocument(docId).first()!!
        assertEquals(originalIds.reversed(), afterReorder.orderedPages.map { it.id })
        assertTrue(afterReorder.document.pdfDirty)
        assertNull(afterReorder.document.pdfPath)

        val deletedEntireDoc = repository.deletePage(docId, afterReorder.orderedPages.first().id)
        assertEquals(false, deletedEntireDoc)
        val afterDelete = repository.observeDocument(docId).first()!!
        assertEquals(1, afterDelete.document.pageCount)

        val deletedAll = repository.deletePage(docId, afterDelete.orderedPages.first().id)
        assertEquals(true, deletedAll)
        assertNull(repository.observeDocument(docId).first())

        tempDir.deleteRecursively()
    }
}
