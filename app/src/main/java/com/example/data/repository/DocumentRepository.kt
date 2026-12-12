package com.example.data.repository

import android.net.Uri
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.PageEntity
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.OcrLanguage
import com.example.data.storage.FileStorageManager
import com.example.scanner.ImageProcessor
import com.example.scanner.PdfExportResult
import com.example.scanner.PdfGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DocumentRepository @Inject constructor(
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val fileStorageManager: FileStorageManager,
    private val imageProcessor: ImageProcessor,
    private val pdfGenerator: PdfGenerator
) {

    fun observeFolders(): Flow<List<FolderEntity>> = folderDao.observeAllFolders()

    fun observeDocuments(query: String, folderId: Long?): Flow<List<DocumentWithDetails>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return if (folderId == null) {
                documentDao.observeAllDocuments()
            } else {
                documentDao.observeDocumentsByFolder(folderId)
            }
        }
        val likeQuery = "%$trimmed%"
        val ftsQuery = buildSafeFtsQuery(trimmed)
        return if (ftsQuery.isNotEmpty()) {
            documentDao.searchDocumentsWithFts(
                ftsQuery = ftsQuery,
                likeQuery = likeQuery,
                folderId = folderId
            )
        } else {
            documentDao.searchDocumentsLikeOnly(
                likeQuery = likeQuery,
                folderId = folderId
            )
        }
    }

    fun observeDocument(documentId: Long): Flow<DocumentWithDetails?> =
        documentDao.observeDocumentById(documentId)

    suspend fun ensurePresetFoldersSeeded() = withContext(Dispatchers.IO) {
        if (folderDao.count() == 0) {
            folderDao.insertAll(FolderEntity.defaultPresets())
        }
    }

    suspend fun createFolder(name: String): Long? = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext null
        val id = folderDao.insert(FolderEntity(name = trimmed))
        if (id == -1L) null else id
    }

    suspend fun deleteCustomFolder(folderId: Long) = withContext(Dispatchers.IO) {
        folderDao.deleteCustomFolder(folderId)
    }

    /**
     * Imports page JPEGs and optional ML Kit PDF from scanner temp URIs into app-private storage,
     * creates a downsampled thumbnail, inserts Room + FTS records, and deletes temp URIs.
     */
    suspend fun importScanResult(
        pageUris: List<Uri>,
        pdfUri: Uri?,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null,
        customTitle: String? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (pageUris.isEmpty()) return@withContext null

        val docDir = fileStorageManager.createDocumentDirectory()
        val copiedPageFiles = mutableListOf<File>()

        try {
            pageUris.forEachIndexed { index, uri ->
                val pageFile = File(docDir, "page_${index + 1}_${System.currentTimeMillis()}.jpg")
                if (fileStorageManager.copyUriToFile(uri, pageFile)) {
                    copiedPageFiles.add(pageFile)
                }
                fileStorageManager.deleteTempUri(uri)
            }

            if (copiedPageFiles.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }

            val pdfFile = File(docDir, "document.pdf")
            var hasValidPdf = false
            if (pdfUri != null) {
                hasValidPdf = fileStorageManager.copyUriToFile(pdfUri, pdfFile)
                fileStorageManager.deleteTempUri(pdfUri)
            }

            val thumbFile = File(docDir, "thumb.jpg")
            val thumbCreated = imageProcessor.createDownsampledThumbnail(
                sourceImageFile = copiedPageFiles.first(),
                targetThumbnailFile = thumbFile
            )

            val now = System.currentTimeMillis()
            val title = customTitle?.takeIf { it.isNotBlank() } ?: defaultDocumentTitle(now)

            val documentId = documentDao.insertDocument(
                DocumentEntity(
                    title = title,
                    folderId = targetFolderId,
                    tagsCsv = "",
                    pageCount = copiedPageFiles.size,
                    thumbnailPath = if (thumbCreated) thumbFile.absolutePath else null,
                    pdfPath = if (hasValidPdf) pdfFile.absolutePath else null,
                    pdfDirty = !hasValidPdf,
                    ocrLanguage = defaultOcrLanguage.storageKey,
                    createdAt = now,
                    updatedAt = now
                )
            )

            val pageEntities = copiedPageFiles.mapIndexed { index, file ->
                PageEntity(
                    documentId = documentId,
                    pageOrder = index,
                    imagePath = file.absolutePath,
                    rotationDegrees = 0,
                    extractedText = "",
                    updatedAt = now
                )
            }
            documentDao.insertPages(pageEntities)
            documentDao.refreshFtsIndex(documentId)
            documentId
        } catch (e: Exception) {
            docDir.deleteRecursively()
            throw e
        }
    }

    /**
     * Direct local insertion helper used by tests and programmatic flows where image files
     * already exist on disk.
     */
    suspend fun createDocumentFromLocalFiles(
        title: String,
        pageImagePaths: List<String>,
        folderId: Long? = null,
        tags: List<String> = emptyList(),
        ocrLanguage: OcrLanguage = OcrLanguage.ENGLISH,
        initialPageTexts: List<String> = emptyList(),
        thumbnailPath: String? = null,
        pdfPath: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val normalizedTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
        val documentId = documentDao.insertDocument(
            DocumentEntity(
                title = title.trim(),
                folderId = folderId,
                tagsCsv = normalizedTags,
                pageCount = pageImagePaths.size,
                thumbnailPath = thumbnailPath,
                pdfPath = pdfPath,
                pdfDirty = pdfPath == null,
                ocrLanguage = ocrLanguage.storageKey,
                createdAt = now,
                updatedAt = now
            )
        )
        val pages = pageImagePaths.mapIndexed { index, path ->
            PageEntity(
                documentId = documentId,
                pageOrder = index,
                imagePath = path,
                extractedText = initialPageTexts.getOrElse(index) { "" },
                updatedAt = now
            )
        }
        documentDao.insertPages(pages)
        documentDao.refreshFtsIndex(documentId)
        documentId
    }

    suspend fun renameDocument(documentId: Long, newTitle: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return@withContext false
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext false
        documentDao.updateDocument(
            doc.copy(title = trimmed, updatedAt = System.currentTimeMillis())
        )
        documentDao.refreshFtsIndex(documentId)
        true
    }

    suspend fun updateDocumentTags(documentId: Long, tags: List<String>) = withContext(Dispatchers.IO) {
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext
        val csv = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
        documentDao.updateDocument(
            doc.copy(tagsCsv = csv, updatedAt = System.currentTimeMillis())
        )
        documentDao.refreshFtsIndex(documentId)
    }

    suspend fun updateDocumentOcrLanguage(documentId: Long, language: OcrLanguage) =
        withContext(Dispatchers.IO) {
            val doc = documentDao.getDocumentById(documentId) ?: return@withContext
            documentDao.updateDocument(
                doc.copy(ocrLanguage = language.storageKey, updatedAt = System.currentTimeMillis())
            )
        }

    suspend fun moveDocumentsToFolder(documentIds: List<Long>, folderId: Long?) =
        withContext(Dispatchers.IO) {
            if (documentIds.isEmpty()) return@withContext
            documentDao.moveDocumentsToFolder(
                documentIds = documentIds,
                folderId = folderId,
                updatedAt = System.currentTimeMillis()
            )
        }

    suspend fun deleteDocuments(documentIds: List<Long>) = withContext(Dispatchers.IO) {
        if (documentIds.isEmpty()) return@withContext
        val pathsToDelete = mutableListOf<String?>()
        documentIds.forEach { id ->
            val details = documentDao.getDocumentWithDetails(id)
            if (details != null) {
                pathsToDelete.add(details.document.thumbnailPath)
                pathsToDelete.add(details.document.pdfPath)
                details.pages.forEach { pathsToDelete.add(it.imagePath) }
            }
        }
        documentDao.deleteFtsForDocuments(documentIds)
        documentDao.deleteDocumentsByIds(documentIds)
        fileStorageManager.deleteDocumentFiles(pathsToDelete)
    }

    /**
     * Rotates a page JPEG 90° clockwise, refreshes the thumbnail if it's the cover page,
     * and marks the ML Kit PDF dirty so the next export/share regenerates it locally.
     */
    suspend fun rotatePage(documentId: Long, pageId: Long): Boolean = withContext(Dispatchers.IO) {
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext false
        val page = documentDao.getPageById(pageId) ?: return@withContext false
        val pageFile = File(page.imagePath)

        val rotated = imageProcessor.rotateImageFile(pageFile, 90f)
        if (!rotated) return@withContext false

        val now = System.currentTimeMillis()
        documentDao.updatePage(
            page.copy(
                rotationDegrees = (page.rotationDegrees + 90) % 360,
                updatedAt = now
            )
        )

        var updatedThumbPath = doc.thumbnailPath
        if (page.pageOrder == 0) {
            val thumbTarget = File(pageFile.parentFile ?: fileStorageManager.createDocumentDirectory(), "thumb_$now.jpg")
            if (imageProcessor.createDownsampledThumbnail(pageFile, thumbTarget)) {
                fileStorageManager.deleteFileQuietly(doc.thumbnailPath)
                updatedThumbPath = thumbTarget.absolutePath
            }
        }

        // Invalidate previous ML Kit PDF because page orientation changed
        fileStorageManager.deleteFileQuietly(doc.pdfPath)
        documentDao.updateDocument(
            doc.copy(
                thumbnailPath = updatedThumbPath,
                pdfPath = null,
                pdfDirty = true,
                updatedAt = now
            )
        )
        true
    }

    /**
     * Deletes a single page. Returns true if the entire document was deleted because it was the last page.
     */
    suspend fun deletePage(documentId: Long, pageId: Long): Boolean = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext false
        val ordered = details.orderedPages
        val target = ordered.firstOrNull { it.id == pageId } ?: return@withContext false

        if (ordered.size <= 1) {
            deleteDocuments(listOf(documentId))
            return@withContext true
        }

        documentDao.deletePageById(pageId)
        fileStorageManager.deleteFileQuietly(target.imagePath)

        val remaining = ordered.filter { it.id != pageId }
            .mapIndexed { idx, p -> p.copy(pageOrder = idx) }
        documentDao.updatePages(remaining)

        val now = System.currentTimeMillis()
        var updatedThumbPath = details.document.thumbnailPath
        if (target.pageOrder == 0 && remaining.isNotEmpty()) {
            val firstFile = File(remaining.first().imagePath)
            val thumbTarget = File(firstFile.parentFile ?: fileStorageManager.createDocumentDirectory(), "thumb_$now.jpg")
            if (imageProcessor.createDownsampledThumbnail(firstFile, thumbTarget)) {
                fileStorageManager.deleteFileQuietly(details.document.thumbnailPath)
                updatedThumbPath = thumbTarget.absolutePath
            }
        }

        fileStorageManager.deleteFileQuietly(details.document.pdfPath)
        documentDao.updateDocument(
            details.document.copy(
                pageCount = remaining.size,
                thumbnailPath = updatedThumbPath,
                pdfPath = null,
                pdfDirty = true,
                updatedAt = now
            )
        )
        documentDao.refreshFtsIndex(documentId)
        false
    }

    /**
     * Reorders pages according to [orderedPageIds], refreshes cover thumbnail if page 0 changed,
     * and marks PDF dirty for local regeneration.
     */
    suspend fun reorderPages(documentId: Long, orderedPageIds: List<Long>) =
        withContext(Dispatchers.IO) {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext
            val existingById = details.pages.associateBy { it.id }
            val reordered = orderedPageIds.mapIndexedNotNull { index, id ->
                existingById[id]?.copy(pageOrder = index)
            }
            if (reordered.size != details.pages.size) return@withContext

            val previousFirstId = details.orderedPages.firstOrNull()?.id
            val newFirstPage = reordered.firstOrNull()
            documentDao.updatePages(reordered)

            val now = System.currentTimeMillis()
            var updatedThumbPath = details.document.thumbnailPath
            if (newFirstPage != null && newFirstPage.id != previousFirstId) {
                val firstFile = File(newFirstPage.imagePath)
                val thumbTarget = File(firstFile.parentFile ?: fileStorageManager.createDocumentDirectory(), "thumb_$now.jpg")
                if (imageProcessor.createDownsampledThumbnail(firstFile, thumbTarget)) {
                    fileStorageManager.deleteFileQuietly(details.document.thumbnailPath)
                    updatedThumbPath = thumbTarget.absolutePath
                }
            }

            fileStorageManager.deleteFileQuietly(details.document.pdfPath)
            documentDao.updateDocument(
                details.document.copy(
                    thumbnailPath = updatedThumbPath,
                    pdfPath = null,
                    pdfDirty = true,
                    updatedAt = now
                )
            )
            documentDao.refreshFtsIndex(documentId)
        }

    suspend fun savePageOcrText(documentId: Long, pageId: Long, extractedText: String) =
        withContext(Dispatchers.IO) {
            val page = documentDao.getPageById(pageId) ?: return@withContext
            val now = System.currentTimeMillis()
            documentDao.updatePage(
                page.copy(extractedText = extractedText, updatedAt = now)
            )
            documentDao.refreshFtsIndex(documentId)
        }

    /**
     * Guarantees an up-to-date local PDF file exists for [documentId].
     * If pages were edited (pdfDirty = true) or the PDF is missing, regenerates it locally using
     * [android.graphics.pdf.PdfDocument].
     */
    suspend fun ensureUpToDatePdf(documentId: Long): File? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val existingPdf = details.document.pdfPath?.let { File(it) }
        if (!details.document.pdfDirty && existingPdf != null && existingPdf.exists() && existingPdf.length() > 0L) {
            return@withContext existingPdf
        }

        val pageFiles = details.orderedPages.map { File(it.imagePath) }
        if (pageFiles.isEmpty()) return@withContext null

        val targetDir = pageFiles.first().parentFile ?: fileStorageManager.createDocumentDirectory()
        val rebuiltPdf = File(targetDir, "document_rebuilt.pdf")
        val success = pdfGenerator.generatePdfFromImages(pageFiles, rebuiltPdf)
        if (!success) return@withContext null

        documentDao.updateDocument(
            details.document.copy(
                pdfPath = rebuiltPdf.absolutePath,
                pdfDirty = false,
                updatedAt = System.currentTimeMillis()
            )
        )
        rebuiltPdf
    }

    suspend fun exportPdfToDownloads(documentId: Long): PdfExportResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val pdfFile = ensureUpToDatePdf(documentId) ?: return@withContext null
        pdfGenerator.exportPdfToDownloads(pdfFile, details.document.title)
    }

    suspend fun getShareablePdfUri(documentId: Long): Uri? = withContext(Dispatchers.IO) {
        val pdfFile = ensureUpToDatePdf(documentId) ?: return@withContext null
        fileStorageManager.getFileProviderUri(pdfFile)
    }

    fun getShareableImageUri(imagePath: String): Uri? {
        val file = File(imagePath)
        if (!file.exists()) return null
        return fileStorageManager.getFileProviderUri(file)
    }

    companion object {
        internal fun buildSafeFtsQuery(rawQuery: String): String {
            val tokens = rawQuery
                .split(Regex("\\s+"))
                .map { token ->
                    token.filter { ch ->
                        ch.isLetterOrDigit() || ch in '\u0900'..'\u097F'
                    }
                }
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return ""
            return tokens.joinToString(separator = " ") { "$it*" }
        }

        private fun defaultDocumentTitle(timestamp: Long): String {
            val formatter = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
            return "Scan ${formatter.format(Date(timestamp))}"
        }
    }
}
