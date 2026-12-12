package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ScanKarDatabase
import com.example.data.model.OcrLanguage
import com.example.data.storage.FileStorageManager
import com.example.scanner.ImageProcessor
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
        repository = DocumentRepository(
            documentDao = database.documentDao(),
            folderDao = database.folderDao(),
            fileStorageManager = fileStorageManager,
            imageProcessor = imageProcessor,
            pdfGenerator = pdfGenerator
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
    }

    @Test
    fun `moveDocumentsToFolder updates folder assignment and filters correctly`() = runTest {
        repository.ensurePresetFoldersSeeded()
        val billsFolder = repository.observeFolders().first().first { it.name == "Bills" }
        val customFolderId = repository.createFolder("Tax 2026")!!

        val docId = repository.createDocumentFromLocalFiles(
            title = "Broadband Invoice",
            pageImagePaths = listOf("/tmp/inv.jpg"),
            folderId = billsFolder.id
        )

        assertEquals(1, repository.observeDocuments("", billsFolder.id).first().size)

        repository.moveDocumentsToFolder(listOf(docId), customFolderId)

        assertEquals(0, repository.observeDocuments("", billsFolder.id).first().size)
        assertEquals(1, repository.observeDocuments("", customFolderId).first().size)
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

        // Reorder pages in reverse
        repository.reorderPages(docId, originalIds.reversed())
        val afterReorder = repository.observeDocument(docId).first()!!
        assertEquals(originalIds.reversed(), afterReorder.orderedPages.map { it.id })
        assertTrue(afterReorder.document.pdfDirty)
        assertNull(afterReorder.document.pdfPath)

        // Delete first page
        val deletedEntireDoc = repository.deletePage(docId, afterReorder.orderedPages.first().id)
        assertEquals(false, deletedEntireDoc)
        val afterDelete = repository.observeDocument(docId).first()!!
        assertEquals(1, afterDelete.document.pageCount)
        assertEquals(1, afterDelete.orderedPages.size)

        // Delete final page -> deletes document
        val deletedAll = repository.deletePage(docId, afterDelete.orderedPages.first().id)
        assertEquals(true, deletedAll)
        assertNull(repository.observeDocument(docId).first())

        tempDir.deleteRecursively()
    }
}
