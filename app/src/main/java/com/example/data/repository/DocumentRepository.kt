package com.example.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.ScanKarDatabase
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import com.example.data.local.dao.FtsQuerySanitizer
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.PageEntity
import com.example.data.local.model.DocumentWithDetails
import com.example.data.model.DocumentType
import com.example.data.model.ExportFormat
import com.example.data.model.IdCardSubType
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.data.model.TableData
import com.example.data.security.AppLockSessionManager
import com.example.data.storage.FileStorageManager
import com.example.data.storage.StorageMutationLock
import com.example.data.storage.StorageStats
import com.example.scanner.ExportFileResult
import com.example.scanner.IdCardComposer
import com.example.scanner.ImageProcessor
import com.example.scanner.OoxmlExporter
import com.example.scanner.PdfBoxEngine
import com.example.scanner.PdfBuildOptions
import com.example.scanner.PdfGenerator
import com.example.scanner.PdfPageInput
import com.example.scanner.PptxExporter
import com.example.scanner.SmartNameGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ClearHistoryResult(
    val deletedDocumentCount: Int,
    val freedBytes: Long
)

enum class DeletePageResult {
    PAGE_DELETED,
    DOCUMENT_DELETED,
    FAILED
}

@Singleton
class DocumentRepository @Inject constructor(
    private val database: ScanKarDatabase,
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val fileStorageManager: FileStorageManager,
    private val imageProcessor: ImageProcessor,
    private val pdfGenerator: PdfGenerator,
    private val pdfBoxEngine: PdfBoxEngine,
    private val ooxmlExporter: OoxmlExporter,
    private val pptxExporter: PptxExporter,
    private val idCardComposer: IdCardComposer,
    private val appLockSessionManager: AppLockSessionManager,
    private val storageMutationLock: StorageMutationLock = StorageMutationLock()
) {
    private val json = Json { ignoreUnknownKeys = true }

    internal fun isAuthorizedForDocument(doc: DocumentEntity): Boolean {
        return !doc.isLocked || appLockSessionManager.isDocumentUnlocked(doc.id)
    }

    fun observeFolders(): Flow<List<FolderEntity>> = folderDao.observeAllFolders()

    fun observeRecentDocuments(limit: Int = 8): Flow<List<DocumentWithDetails>> =
        documentDao.observeRecentDocuments(limit.coerceAtLeast(1))

    fun observeDocumentsWindow(
        query: String,
        folderId: Long?,
        docType: String? = null,
        onlyStarred: Boolean = false,
        minUpdatedAt: Long = 0L,
        sortKey: String = "RECENT",
        limit: Int = 40
    ): Flow<List<DocumentWithDetails>> {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val ftsQuery = FtsQuerySanitizer.buildFtsPrefixQuery(trimmed)
            return if (ftsQuery != null) {
                documentDao.searchDocumentsWithFts(
                    ftsQuery = ftsQuery,
                    folderId = folderId
                )
            } else {
                documentDao.searchDocumentsLikeOnly(
                    likeQuery = FtsQuerySanitizer.buildEscapedLikeQuery(trimmed),
                    folderId = folderId
                )
            }
        }
        return documentDao.observeDocumentsWindow(
            folderId = folderId,
            docType = docType,
            onlyStarred = if (onlyStarred) 1 else 0,
            minUpdatedAt = minUpdatedAt,
            sortKey = sortKey,
            limit = limit.coerceAtLeast(1)
        )
    }

    fun observeMatchingDocumentCount(
        folderId: Long?,
        docType: String? = null,
        onlyStarred: Boolean = false,
        minUpdatedAt: Long = 0L
    ): Flow<Int> = documentDao.observeMatchingDocumentCount(
        folderId = folderId,
        docType = docType,
        onlyStarred = if (onlyStarred) 1 else 0,
        minUpdatedAt = minUpdatedAt
    )

    fun observeDocuments(query: String, folderId: Long?): Flow<List<DocumentWithDetails>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return if (folderId == null) {
                documentDao.observeAllDocuments()
            } else {
                documentDao.observeDocumentsByFolder(folderId)
            }
        }
        val ftsQuery = FtsQuerySanitizer.buildFtsPrefixQuery(trimmed)
        return if (ftsQuery != null) {
            documentDao.searchDocumentsWithFts(
                ftsQuery = ftsQuery,
                folderId = folderId
            )
        } else {
            documentDao.searchDocumentsLikeOnly(
                likeQuery = FtsQuerySanitizer.buildEscapedLikeQuery(trimmed),
                folderId = folderId
            )
        }
    }

    fun observeDocument(documentId: Long): Flow<DocumentWithDetails?> =
        documentDao.observeDocumentById(documentId)

    suspend fun getDocumentSnapshot(documentId: Long): DocumentWithDetails? = withContext(Dispatchers.IO) {
        documentDao.getDocumentWithDetails(documentId)
    }

    suspend fun getDocumentCount(): Int = withContext(Dispatchers.IO) {
        documentDao.getDocumentCount()
    }

    suspend fun hasLockedDocuments(): Boolean = withContext(Dispatchers.IO) {
        documentDao.getLockedDocumentCount() > 0
    }

    suspend fun getLockedDocumentCount(): Int = withContext(Dispatchers.IO) {
        documentDao.getLockedDocumentCount()
    }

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

    suspend fun importScanResult(
        pageUris: List<Uri>,
        pdfUri: Uri?,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null,
        customTitle: String? = null,
        docType: DocumentType = DocumentType.DOCUMENT
    ): Long? = withContext(Dispatchers.IO) {
        if (pageUris.isEmpty()) return@withContext null

        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val copiedPageFiles = mutableListOf<File>()

            try {
                pageUris.forEachIndexed { index, uri ->
                    val pageFile = File(docDir, "page_${index + 1}_${System.nanoTime()}.jpg")
                    if (fileStorageManager.copyUriToFile(uri, pageFile)) {
                        copiedPageFiles.add(pageFile)
                    }
                    fileStorageManager.deleteTempUri(uri)
                }

                if (copiedPageFiles.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
                }

                val pdfFile = File(docDir, "document.pdf")
                var hasValidPdf = false
                if (pdfUri != null) {
                    hasValidPdf = fileStorageManager.copyUriToFile(pdfUri, pdfFile)
                    fileStorageManager.deleteTempUri(pdfUri)
                }

                val now = System.currentTimeMillis()
                val thumbFile = File(docDir, "thumb_$now.jpg")
                val thumbCreated = imageProcessor.createDownsampledThumbnail(
                    sourceImageFile = copiedPageFiles.first(),
                    targetThumbnailFile = thumbFile
                )

                val title = customTitle?.takeIf { it.isNotBlank() } ?: defaultDocumentTitle(now)
                val dimensions = copiedPageFiles.map { ImageProcessor.readImageDimensions(it) }

                database.withTransaction {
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
                            docType = docType.storageKey,
                            createdAt = now,
                            updatedAt = now
                        )
                    )

                    val pageEntities = copiedPageFiles.mapIndexed { index, file ->
                        val (w, h) = dimensions[index]
                        PageEntity(
                            documentId = documentId,
                            pageOrder = index,
                            imagePath = file.absolutePath,
                            rotationDegrees = 0,
                            extractedText = "",
                            imageWidth = w,
                            imageHeight = h,
                            updatedAt = now
                        )
                    }
                    documentDao.insertPages(pageEntities)
                    documentDao.refreshFtsIndex(documentId)
                    documentId
                }
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (e: Exception) {
                docDir.deleteRecursively()
                throw e
            }
        }
    }

    /**
     * Composes a front and back ID card image onto a clean print-ready A4 page and stores it
     * inside the preset IDs folder (if present) as a [DocumentType.ID_CARD] document.
     */
    suspend fun createIdCardDocument(
        frontUri: Uri,
        backUri: Uri,
        defaultOcrLanguage: OcrLanguage,
        customTitle: String? = null,
        subType: IdCardSubType = IdCardSubType.GENERAL
    ): Long? = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val frontRaw = File(docDir, "id_front_raw.jpg")
            val backRaw = File(docDir, "id_back_raw.jpg")
            val composed = File(docDir, "id_card_sheet.jpg")

            try {
                val frontOk = fileStorageManager.copyUriToFile(frontUri, frontRaw)
                val backOk = fileStorageManager.copyUriToFile(backUri, backRaw)
                fileStorageManager.deleteTempUri(frontUri)
                fileStorageManager.deleteTempUri(backUri)

                if (!frontOk || !backOk) {
                    docDir.deleteRecursively()
                    return@withLock null
                }

                val composedOk = idCardComposer.composeTwoSideIdSheet(
                    frontImageFile = frontRaw,
                    backImageFile = backRaw,
                    outputFile = composed,
                    aspectRatio = subType.aspectRatio
                )
                frontRaw.delete()
                backRaw.delete()

                if (!composedOk) {
                    docDir.deleteRecursively()
                    return@withLock null
                }

                val now = System.currentTimeMillis()
                val thumbFile = File(docDir, "thumb_$now.jpg")
                val thumbOk = imageProcessor.createDownsampledThumbnail(composed, thumbFile)
                val (w, h) = ImageProcessor.readImageDimensions(composed)

                val idsFolderId = folderDao.getAllFoldersSnapshot()
                    .firstOrNull { it.name.equals("IDs", ignoreCase = true) }?.id

                val title = customTitle?.takeIf { it.isNotBlank() }
                    ?: SmartNameGenerator.suggestName(null, DocumentType.ID_CARD, "IDs", now)

                database.withTransaction {
                    val documentId = documentDao.insertDocument(
                        DocumentEntity(
                            title = title,
                            folderId = idsFolderId,
                            tagsCsv = "ID Card",
                            pageCount = 1,
                            thumbnailPath = if (thumbOk) thumbFile.absolutePath else null,
                            pdfPath = null,
                            pdfDirty = true,
                            ocrLanguage = defaultOcrLanguage.storageKey,
                            docType = DocumentType.ID_CARD.storageKey,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    documentDao.insertPages(
                        listOf(
                            PageEntity(
                                documentId = documentId,
                                pageOrder = 0,
                                imagePath = composed.absolutePath,
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = now
                            )
                        )
                    )
                    documentDao.refreshFtsIndex(documentId)
                    documentId
                }
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (e: Exception) {
                docDir.deleteRecursively()
                throw e
            }
        }
    }

    suspend fun appendPagesToDocument(
        documentId: Long,
        pageUris: List<Uri>
    ): Int = withContext(Dispatchers.IO) {
        if (pageUris.isEmpty()) return@withContext 0
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock 0
            if (!isAuthorizedForDocument(details.document)) return@withLock 0
            val existingPages = details.orderedPages
            val docDir = existingPages.firstOrNull()?.let { File(it.imagePath).parentFile }
                ?: fileStorageManager.createDocumentDirectory()

            val now = System.currentTimeMillis()
            val startOrder = existingPages.size
            val newPages = mutableListOf<PageEntity>()

            pageUris.forEachIndexed { idx, uri ->
                val pageFile = File(docDir, "page_${startOrder + idx + 1}_${System.nanoTime()}.jpg")
                if (fileStorageManager.copyUriToFile(uri, pageFile)) {
                    val (w, h) = ImageProcessor.readImageDimensions(pageFile)
                    newPages.add(
                        PageEntity(
                            documentId = documentId,
                            pageOrder = startOrder + newPages.size,
                            imagePath = pageFile.absolutePath,
                            imageWidth = w,
                            imageHeight = h,
                            updatedAt = now
                        )
                    )
                }
                fileStorageManager.deleteTempUri(uri)
            }

            if (newPages.isEmpty()) return@withLock 0

            database.withTransaction {
                documentDao.insertPages(newPages)
                documentDao.updateDocument(
                    details.document.copy(
                        pageCount = existingPages.size + newPages.size,
                        pdfPath = null,
                        pdfDirty = true,
                        updatedAt = now
                    )
                )
                documentDao.refreshFtsIndex(documentId)
            }
            fileStorageManager.deleteFileQuietly(details.document.pdfPath)
            newPages.size
        }
    }

    /**
     * Appends finalized local JPEG files (e.g. from CameraX Scan Studio append mode) directly
     * to an existing document.
     */
    suspend fun appendLocalFilesToDocument(
        documentId: Long,
        sourceFiles: List<File>
    ): Int = withContext(Dispatchers.IO) {
        val valid = sourceFiles.filter { it.exists() && it.length() > 0L }
        if (valid.isEmpty()) return@withContext 0
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock 0
            if (!isAuthorizedForDocument(details.document)) return@withLock 0
            val existingPages = details.orderedPages
            val docDir = existingPages.firstOrNull()?.let { File(it.imagePath).parentFile }
                ?: fileStorageManager.createDocumentDirectory()

            val now = System.currentTimeMillis()
            val startOrder = existingPages.size
            val newPages = mutableListOf<PageEntity>()

            valid.forEachIndexed { idx, src ->
                val dest = File(docDir, "page_${startOrder + idx + 1}_${System.nanoTime()}.jpg")
                val copied = runCatching { src.copyTo(dest, overwrite = true); true }.getOrDefault(false)
                if (copied && dest.exists() && dest.length() > 0L) {
                    val (w, h) = ImageProcessor.readImageDimensions(dest)
                    newPages.add(
                        PageEntity(
                            documentId = documentId,
                            pageOrder = startOrder + newPages.size,
                            imagePath = dest.absolutePath,
                            imageWidth = w,
                            imageHeight = h,
                            updatedAt = now
                        )
                    )
                }
            }

            if (newPages.isEmpty()) return@withLock 0

            database.withTransaction {
                documentDao.insertPages(newPages)
                documentDao.updateDocument(
                    details.document.copy(
                        pageCount = existingPages.size + newPages.size,
                        pdfPath = null,
                        pdfDirty = true,
                        updatedAt = now
                    )
                )
                documentDao.refreshFtsIndex(documentId)
            }
            fileStorageManager.deleteFileQuietly(details.document.pdfPath)
            newPages.size
        }
    }

    suspend fun createDocumentFromLocalFiles(
        title: String,
        pageImagePaths: List<String>,
        folderId: Long? = null,
        tags: List<String> = emptyList(),
        ocrLanguage: OcrLanguage = OcrLanguage.AUTO,
        initialPageTexts: List<String> = emptyList(),
        thumbnailPath: String? = null,
        pdfPath: String? = null,
        docType: DocumentType = DocumentType.DOCUMENT
    ): Long = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val now = System.currentTimeMillis()
            val normalizedTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
            database.withTransaction {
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
                        docType = docType.storageKey,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                val pages = pageImagePaths.mapIndexed { index, path ->
                    val (w, h) = ImageProcessor.readImageDimensions(File(path))
                    PageEntity(
                        documentId = documentId,
                        pageOrder = index,
                        imagePath = path,
                        extractedText = initialPageTexts.getOrElse(index) { "" },
                        imageWidth = w,
                        imageHeight = h,
                        updatedAt = now
                    )
                }
                documentDao.insertPages(pages)
                documentDao.refreshFtsIndex(documentId)
                documentId
            }
        }
    }

    suspend fun toggleStar(documentId: Long, starred: Boolean) = withContext(Dispatchers.IO) {
        documentDao.setDocumentStarred(documentId, starred, System.currentTimeMillis())
    }

    suspend fun renameDocument(documentId: Long, newTitle: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return@withContext false
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext false
        if (!isAuthorizedForDocument(doc)) return@withContext false
        database.withTransaction {
            documentDao.updateDocument(
                doc.copy(title = trimmed, updatedAt = System.currentTimeMillis())
            )
            documentDao.refreshFtsIndex(documentId)
        }
        true
    }

    suspend fun updateDocumentTags(documentId: Long, tags: List<String>) = withContext(Dispatchers.IO) {
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext
        if (!isAuthorizedForDocument(doc)) return@withContext
        val csv = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")
        database.withTransaction {
            documentDao.updateDocument(
                doc.copy(tagsCsv = csv, updatedAt = System.currentTimeMillis())
            )
            documentDao.refreshFtsIndex(documentId)
        }
    }

    suspend fun updateDocumentOcrLanguage(documentId: Long, language: OcrLanguage) =
        withContext(Dispatchers.IO) {
            val doc = documentDao.getDocumentById(documentId) ?: return@withContext
            if (!isAuthorizedForDocument(doc)) return@withContext
            documentDao.updateDocument(
                doc.copy(ocrLanguage = language.storageKey, updatedAt = System.currentTimeMillis())
            )
        }

    suspend fun moveDocumentsToFolder(documentIds: List<Long>, folderId: Long?) =
        withContext(Dispatchers.IO) {
            if (documentIds.isEmpty()) return@withContext
            val authorizedIds = documentIds.filter { id ->
                val doc = documentDao.getDocumentById(id)
                doc != null && isAuthorizedForDocument(doc)
            }
            if (authorizedIds.isEmpty()) return@withContext
            documentDao.moveDocumentsToFolder(
                documentIds = authorizedIds,
                folderId = folderId,
                updatedAt = System.currentTimeMillis()
            )
        }

    suspend fun deleteDocuments(documentIds: List<Long>) = withContext(Dispatchers.IO) {
        if (documentIds.isEmpty()) return@withContext
        storageMutationLock.withLock {
            deleteDocumentsUnlocked(documentIds)
        }
    }

    private suspend fun deleteDocumentsUnlocked(documentIds: List<Long>) {
        val authorizedIds = mutableListOf<Long>()
        val pathsToDelete = mutableListOf<String?>()
        documentIds.forEach { id ->
            val details = documentDao.getDocumentWithDetails(id)
            if (details != null && isAuthorizedForDocument(details.document)) {
                authorizedIds.add(id)
                pathsToDelete.add(details.document.thumbnailPath)
                pathsToDelete.add(details.document.pdfPath)
                details.pages.forEach { pathsToDelete.add(it.imagePath) }
            }
        }
        if (authorizedIds.isEmpty()) return
        database.withTransaction {
            documentDao.deleteDocumentsAndFts(authorizedIds)
        }
        authorizedIds.forEach { appLockSessionManager.revokeDocumentUnlock(it) }
        fileStorageManager.deleteDocumentFiles(pathsToDelete)
        pruneOrphansUnlocked()
    }

    suspend fun clearAllHistory(): ClearHistoryResult = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val count = documentDao.getDocumentCount()
            database.withTransaction {
                documentDao.deleteAllFts()
                documentDao.deleteAllDocuments()
            }
            appLockSessionManager.clearAllDocumentUnlocks()
            val freed = fileStorageManager.clearAllDocumentFiles()
            ClearHistoryResult(deletedDocumentCount = count, freedBytes = freed)
        }
    }

    suspend fun computeStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        fileStorageManager.computeStorageStats()
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        fileStorageManager.clearCache()
    }

    suspend fun rotatePage(documentId: Long, pageId: Long): Boolean = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val doc = documentDao.getDocumentById(documentId) ?: return@withLock false
            if (!isAuthorizedForDocument(doc)) return@withLock false
            val page = documentDao.getPageById(pageId) ?: return@withLock false
            val pageFile = File(page.imagePath)

            // QLY-01: Lossless EXIF rotation on JPEGs avoids compounding generation loss
            val rotated = imageProcessor.rotateImageLosslessExif(pageFile, 90)
            if (!rotated) return@withLock false

            val (w, h) = ImageProcessor.readImageDimensions(pageFile)
            val now = System.currentTimeMillis()
            var updatedThumbPath = doc.thumbnailPath
            if (page.pageOrder == 0) {
                val thumbTarget = File(pageFile.parentFile ?: fileStorageManager.createDocumentDirectory(), "thumb_$now.jpg")
                if (imageProcessor.createDownsampledThumbnail(pageFile, thumbTarget)) {
                    fileStorageManager.deleteFileQuietly(doc.thumbnailPath)
                    updatedThumbPath = thumbTarget.absolutePath
                }
            }

            val normalizedRot = ((page.rotationDegrees + 90) % 360 + 360) % 360
            database.withTransaction {
                documentDao.updatePage(
                    page.copy(
                        rotationDegrees = normalizedRot,
                        ocrBlocksJson = "",
                        imageWidth = w,
                        imageHeight = h,
                        updatedAt = now
                    )
                )
                documentDao.updateDocument(
                    doc.copy(
                        thumbnailPath = updatedThumbPath,
                        pdfPath = null,
                        pdfDirty = true,
                        updatedAt = now
                    )
                )
            }
            fileStorageManager.deleteFileQuietly(doc.pdfPath)
            true
        }
    }

    suspend fun deletePage(documentId: Long, pageId: Long): DeletePageResult = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock DeletePageResult.FAILED
            if (!isAuthorizedForDocument(details.document)) return@withLock DeletePageResult.FAILED
            val ordered = details.orderedPages
            val target = ordered.firstOrNull { it.id == pageId } ?: return@withLock DeletePageResult.FAILED

            if (ordered.size <= 1) {
                deleteDocumentsUnlocked(listOf(documentId))
                return@withLock DeletePageResult.DOCUMENT_DELETED
            }

            val remaining = ordered.filter { it.id != pageId }
                .mapIndexed { idx, p -> p.copy(pageOrder = idx) }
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

            database.withTransaction {
                documentDao.deletePageById(pageId)
                documentDao.updatePages(remaining)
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
            }
            fileStorageManager.deleteFileQuietly(target.imagePath)
            fileStorageManager.deleteFileQuietly(details.document.pdfPath)
            DeletePageResult.PAGE_DELETED
        }
    }

    suspend fun reorderPages(documentId: Long, orderedPageIds: List<Long>) =
        withContext(Dispatchers.IO) {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext
            if (!isAuthorizedForDocument(details.document)) return@withContext
            val existingById = details.pages.associateBy { it.id }
            // Strict permutation validation: exact count and exact unique ID set
            if (orderedPageIds.size != existingById.size || orderedPageIds.toSet() != existingById.keys) {
                return@withContext
            }
            val reordered = orderedPageIds.mapIndexed { index, id ->
                existingById.getValue(id).copy(pageOrder = index)
            }

            val previousFirstId = details.orderedPages.firstOrNull()?.id
            val newFirstPage = reordered.firstOrNull()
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

            database.withTransaction {
                documentDao.updatePages(reordered)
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
            fileStorageManager.deleteFileQuietly(details.document.pdfPath)
        }

    suspend fun savePageOcrText(
        documentId: Long,
        pageId: Long,
        extractedText: String,
        blocks: List<OcrBlockData>? = null,
        imageWidth: Int? = null,
        imageHeight: Int? = null
    ) = withContext(Dispatchers.IO) {
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext
        if (!isAuthorizedForDocument(doc)) return@withContext
        val page = documentDao.getPageById(pageId) ?: return@withContext
        val now = System.currentTimeMillis()
        val encodedBlocks = blocks?.let { json.encodeToString(it) } ?: page.ocrBlocksJson
        val previousPdfPath = doc.pdfPath
        database.withTransaction {
            documentDao.updatePage(
                page.copy(
                    extractedText = extractedText,
                    ocrBlocksJson = encodedBlocks,
                    imageWidth = imageWidth ?: page.imageWidth,
                    imageHeight = imageHeight ?: page.imageHeight,
                    updatedAt = now
                )
            )
            // PDF-05: OCR edits invalidate any previously cached searchable PDF
            documentDao.updateDocument(
                doc.copy(
                    pdfPath = null,
                    pdfDirty = true,
                    updatedAt = now
                )
            )
            documentDao.refreshFtsIndex(documentId)
        }
        fileStorageManager.deleteFileQuietly(previousPdfPath)
    }

    suspend fun saveDocumentStructure(
        documentId: Long,
        docType: DocumentType,
        table: TableData?
    ) = withContext(Dispatchers.IO) {
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext
        if (!isAuthorizedForDocument(doc)) return@withContext
        val encodedTable = table?.let { json.encodeToString(it) }
        database.withTransaction {
            documentDao.updateDocument(
                doc.copy(
                    docType = docType.storageKey,
                    tableJson = encodedTable,
                    updatedAt = System.currentTimeMillis()
                )
            )
            documentDao.refreshFtsIndex(documentId)
        }
    }

    fun decodeTable(tableJson: String?): TableData? {
        if (tableJson.isNullOrBlank()) return null
        return try {
            json.decodeFromString<TableData>(tableJson)
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBlocks(ocrBlocksJson: String): List<OcrBlockData> {
        if (ocrBlocksJson.isBlank()) return emptyList()
        return try {
            json.decodeFromString<List<OcrBlockData>>(ocrBlocksJson)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun ensureUpToDatePdf(
        documentId: Long,
        searchable: Boolean = true,
        quality: PdfQuality = PdfQuality.STANDARD,
        pageSizeMode: PdfPageSizeMode = PdfPageSizeMode.FIT_IMAGE
    ): File? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorizedForDocument(details.document)) return@withContext null
        val orderedPages = details.orderedPages
        if (orderedPages.isEmpty()) return@withContext null

        val signature = buildPdfCacheSignature(
            orderedPages = orderedPages,
            ocrLanguage = details.document.ocrLanguage,
            searchable = searchable,
            quality = quality,
            pageSizeMode = pageSizeMode
        )
        val targetFileName = "doc_$signature.pdf"
        val existingPdf = details.document.pdfPath?.let { File(it) }
        if (!details.document.pdfDirty &&
            existingPdf != null &&
            existingPdf.name == targetFileName &&
            existingPdf.exists() &&
            existingPdf.length() > 0L
        ) {
            return@withContext existingPdf
        }

        val pageInputs = orderedPages.map { page ->
            PdfPageInput(
                imageFile = File(page.imagePath),
                ocrBlocks = decodeBlocks(page.ocrBlocksJson),
                sourceWidth = page.imageWidth,
                sourceHeight = page.imageHeight
            )
        }

        val targetDir = pageInputs.first().imageFile.parentFile ?: fileStorageManager.createDocumentDirectory()
        val rebuiltPdf = File(targetDir, targetFileName)
        val success = pdfGenerator.generatePdfFromPages(
            pages = pageInputs,
            outputPdfFile = rebuiltPdf,
            options = PdfBuildOptions(
                searchable = searchable,
                quality = quality,
                pageSizeMode = pageSizeMode
            )
        )
        if (!success) return@withContext null

        // Clean up any stale prior PDF filename when switching options or regenerating
        val previousPath = details.document.pdfPath
        if (previousPath != null && previousPath != rebuiltPdf.absolutePath) {
            fileStorageManager.deleteFileQuietly(previousPath)
        }

        documentDao.updateDocument(
            details.document.copy(
                pdfPath = rebuiltPdf.absolutePath,
                pdfDirty = false,
                updatedAt = System.currentTimeMillis()
            )
        )
        rebuiltPdf
    }

    private fun buildPdfCacheSignature(
        orderedPages: List<PageEntity>,
        ocrLanguage: String,
        searchable: Boolean,
        quality: PdfQuality,
        pageSizeMode: PdfPageSizeMode
    ): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update("${searchable}|${quality.storageKey}|${pageSizeMode.storageKey}|$ocrLanguage|".toByteArray())
        orderedPages.forEach { p ->
            val f = File(p.imagePath)
            digest.update("${p.id}:${p.updatedAt}:${f.length()}:${p.ocrBlocksJson.hashCode()};".toByteArray())
        }
        return digest.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    suspend fun exportDocument(
        documentId: Long,
        fileNameBase: String,
        format: ExportFormat,
        searchablePdf: Boolean = true,
        pdfQuality: PdfQuality = PdfQuality.STANDARD,
        pdfPageSizeMode: PdfPageSizeMode = PdfPageSizeMode.FIT_IMAGE,
        pageRange: IntRange? = null
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorizedForDocument(details.document)) return@withContext null
        val safeBase = SmartNameGenerator.sanitizeFileName(fileNameBase)
        val table = decodeTable(details.document.tableJson)
        val orderedPages = details.orderedPages

        when (format) {
            ExportFormat.PDF -> {
                val isFullRange = pageRange == null ||
                    (pageRange.first <= 1 && pageRange.last >= orderedPages.size)
                if (isFullRange) {
                    val cachedPdf = ensureUpToDatePdf(
                        documentId = documentId,
                        searchable = searchablePdf,
                        quality = pdfQuality,
                        pageSizeMode = pdfPageSizeMode
                    ) ?: return@withContext null
                    return@withContext pdfGenerator.saveFileToDownloads(cachedPdf, "$safeBase.pdf", PdfGenerator.MIME_PDF)
                }

                val selectedPages = orderedPages.filterIndexed { idx, _ -> (idx + 1) in pageRange }
                    .ifEmpty { orderedPages }

                val tempPdf = fileStorageManager.createExportTempFile("$safeBase.pdf")
                try {
                    val inputs = selectedPages.map { page ->
                        PdfPageInput(
                            imageFile = File(page.imagePath),
                            ocrBlocks = decodeBlocks(page.ocrBlocksJson),
                            sourceWidth = page.imageWidth,
                            sourceHeight = page.imageHeight
                        )
                    }
                    val ok = pdfGenerator.generatePdfFromPages(
                        pages = inputs,
                        outputPdfFile = tempPdf,
                        options = PdfBuildOptions(
                            searchable = searchablePdf,
                            quality = pdfQuality,
                            pageSizeMode = pdfPageSizeMode
                        )
                    )
                    if (!ok) return@withContext null
                    pdfGenerator.saveFileToDownloads(tempPdf, "$safeBase.pdf", PdfGenerator.MIME_PDF)
                } finally {
                    tempPdf.delete()
                }
            }

            ExportFormat.EXCEL -> {
                val resolvedTable = table ?: return@withContext null
                val tempXlsx = fileStorageManager.createExportTempFile("$safeBase.xlsx")
                try {
                    val meta = buildMap {
                        put("Pages", orderedPages.size.toString())
                        details.folder?.name?.let { put("Folder", it) }
                    }
                    val ok = ooxmlExporter.writeXlsx(resolvedTable, details.document.title, meta, tempXlsx)
                    if (!ok) return@withContext null
                    pdfGenerator.saveFileToDownloads(tempXlsx, "$safeBase.xlsx", PdfGenerator.MIME_XLSX)
                } finally {
                    tempXlsx.delete()
                }
            }

            ExportFormat.WORD -> {
                val paragraphs = orderedPages.flatMap { page ->
                    val blocks = decodeBlocks(page.ocrBlocksJson)
                    if (blocks.isNotEmpty()) blocks.map { it.text }
                    else page.extractedText.lines().filter { it.isNotBlank() }
                }
                val tempDocx = fileStorageManager.createExportTempFile("$safeBase.docx")
                try {
                    val ok = ooxmlExporter.writeDocx(details.document.title, paragraphs, table, tempDocx)
                    if (!ok) return@withContext null
                    pdfGenerator.saveFileToDownloads(tempDocx, "$safeBase.docx", PdfGenerator.MIME_DOCX)
                } finally {
                    tempDocx.delete()
                }
            }

            ExportFormat.PPTX -> {
                val slides = orderedPages.map { page ->
                    val file = File(page.imagePath)
                    val (w, h) = if (page.imageWidth > 0 && page.imageHeight > 0) {
                        page.imageWidth to page.imageHeight
                    } else {
                        ImageProcessor.readImageDimensions(file)
                    }
                    com.example.scanner.PptxSlideInput(
                        imageFile = file,
                        widthPx = w,
                        heightPx = h,
                        caption = page.extractedText.take(120)
                    )
                }
                val tempPptx = fileStorageManager.createExportTempFile("$safeBase.pptx")
                try {
                    val ok = pptxExporter.writePptx(details.document.title, slides, tempPptx)
                    if (!ok) return@withContext null
                    pdfGenerator.saveFileToDownloads(tempPptx, "$safeBase.pptx", PptxExporter.MIME_PPTX)
                } finally {
                    tempPptx.delete()
                }
            }

            ExportFormat.TXT -> {
                val combinedText = orderedPages.map { it.extractedText.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n\n")
                val tempTxt = fileStorageManager.createExportTempFile("$safeBase.txt")
                try {
                    val ok = ooxmlExporter.writeTxt(details.document.title, combinedText, table, tempTxt)
                    if (!ok) return@withContext null
                    pdfGenerator.saveFileToDownloads(tempTxt, "$safeBase.txt", PdfGenerator.MIME_TXT)
                } finally {
                    tempTxt.delete()
                }
            }
        }
    }

    suspend fun setDocumentLocked(documentId: Long, locked: Boolean) = withContext(Dispatchers.IO) {
        val doc = documentDao.getDocumentById(documentId) ?: return@withContext
        // Unlocking a locked document requires prior PIN authorization in the active session
        if (!locked && doc.isLocked && !appLockSessionManager.isDocumentUnlocked(documentId)) {
            return@withContext
        }
        database.withTransaction {
            documentDao.setDocumentLocked(documentId, locked, System.currentTimeMillis())
            // Refresh FTS index immediately so locked OCR text/tags are purged from search
            // and restored when unlocked.
            documentDao.refreshFtsIndex(documentId)
        }
        if (locked) {
            // Immediately revoke active unlock state when locking a document (V7-CRIT-02 / V7-HIGH-03)
            appLockSessionManager.revokeDocumentUnlock(documentId)
        }
    }

    suspend fun suggestSmartNameFromOcr(documentId: Long): String? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorizedForDocument(details.document)) return@withContext null
        val combinedOcr = details.orderedPages
            .map { it.extractedText.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        if (combinedOcr.isBlank()) return@withContext null
        SmartNameGenerator.suggestNameFromOcr(
            ocrText = combinedOcr,
            docType = details.document.parsedDocType(),
            timestampMillis = details.document.updatedAt
        )
    }

    suspend fun exportEncryptedPdf(
        documentId: Long,
        fileNameBase: String,
        password: String,
        searchablePdf: Boolean = true,
        pdfQuality: PdfQuality = PdfQuality.STANDARD,
        pdfPageSizeMode: PdfPageSizeMode = PdfPageSizeMode.FIT_IMAGE,
        pageRange: IntRange? = null
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        if (password.isBlank()) return@withContext null
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorizedForDocument(details.document)) return@withContext null
        val safeBase = SmartNameGenerator.sanitizeFileName(fileNameBase)
        val orderedPages = details.orderedPages
        val selectedPages = if (pageRange != null) {
            orderedPages.filterIndexed { idx, _ -> (idx + 1) in pageRange }
        } else {
            orderedPages
        }.ifEmpty { orderedPages }

        val rawTemp = fileStorageManager.createExportTempFile("${safeBase}_raw_${System.nanoTime()}.pdf")
        val encTemp = fileStorageManager.createExportTempFile("${safeBase}_protected.pdf")
        try {
            val inputs = selectedPages.map { page ->
                PdfPageInput(
                    imageFile = File(page.imagePath),
                    ocrBlocks = decodeBlocks(page.ocrBlocksJson),
                    sourceWidth = page.imageWidth,
                    sourceHeight = page.imageHeight
                )
            }
            val built = pdfGenerator.generatePdfFromPages(
                pages = inputs,
                outputPdfFile = rawTemp,
                options = PdfBuildOptions(
                    searchable = searchablePdf,
                    quality = pdfQuality,
                    pageSizeMode = pdfPageSizeMode
                )
            )
            if (!built) return@withContext null
            val encrypted = pdfBoxEngine.encryptPdfAes256(
                inputFile = rawTemp,
                outputFile = encTemp,
                userPassword = password
            )
            if (!encrypted) return@withContext null
            pdfGenerator.saveFileToDownloads(encTemp, "${safeBase}_protected.pdf", PdfGenerator.MIME_PDF)
        } finally {
            rawTemp.delete()
            encTemp.delete()
        }
    }

    suspend fun exportPdfToDownloads(documentId: Long): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorizedForDocument(details.document)) return@withContext null
        val combinedOcr = details.orderedPages
            .map { it.extractedText.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        val suggested = SmartNameGenerator.suggestName(
            documentTitle = details.document.title,
            docType = details.document.parsedDocType(),
            folderName = details.folder?.name,
            ocrText = combinedOcr
        )
        exportDocument(
            documentId = documentId,
            fileNameBase = suggested,
            format = ExportFormat.PDF,
            searchablePdf = true
        )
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

    suspend fun pruneOrphans(
        minAgeMs: Long = FileStorageManager.DEFAULT_ORPHAN_GRACE_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            pruneOrphansUnlocked(minAgeMs = minAgeMs, nowMs = nowMs)
        }
    }

    private suspend fun pruneOrphansUnlocked(
        minAgeMs: Long = FileStorageManager.DEFAULT_ORPHAN_GRACE_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val remaining = documentDao.getAllDocumentsSnapshot()
        val referenced = mutableSetOf<String>()
        remaining.forEach { d ->
            d.document.thumbnailPath?.let { referenced.add(it) }
            d.document.pdfPath?.let { referenced.add(it) }
            d.pages.forEach { referenced.add(it.imagePath) }
        }
        return fileStorageManager.pruneOrphanDirectories(
            referencedPaths = referenced,
            minAgeMs = minAgeMs,
            nowMs = nowMs
        )
    }

    companion object {
        internal fun buildSafeFtsQuery(rawQuery: String): String =
            FtsQuerySanitizer.buildFtsPrefixQuery(rawQuery).orEmpty()

        private fun defaultDocumentTitle(timestamp: Long): String {
            val formatter = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
            return "Scan ${formatter.format(Date(timestamp))}"
        }
    }
}
