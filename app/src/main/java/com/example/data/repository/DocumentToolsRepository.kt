package com.example.data.repository

import android.net.Uri
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.PageEntity
import com.example.data.model.CompressionLevel
import com.example.data.model.DocumentType
import com.example.data.model.ExportFormat
import com.example.data.model.IdPhotoFormat
import com.example.data.model.OcrLanguage
import com.example.data.model.PdfQuality
import com.example.data.model.TableData
import com.example.data.storage.FileStorageManager
import com.example.ocr.OcrEngine
import com.example.ocr.OcrResult
import com.example.ocr.StructureEngine
import com.example.scanner.CompressionStats
import com.example.scanner.ExportFileResult
import com.example.scanner.ImageBatchExportResult
import com.example.scanner.ImageProcessor
import com.example.scanner.NormalizedStroke
import com.example.scanner.PageEditEngine
import com.example.scanner.PdfImageExporter
import com.example.scanner.PdfImportEngine
import com.example.scanner.SmartNameGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates all ScanKaro offline Studio Tools (Import PDF, Book Split, Timestamp, ID Photo Sheet,
 * Merge, Extract Pages, Compress, To PPT/Word/Excel, PDF to Images/Long Image, Sign, Watermark,
 * Smart Erase, Restore Photo, and Print preparation).
 */
@Singleton
class DocumentToolsRepository @Inject constructor(
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val documentRepository: DocumentRepository,
    private val fileStorageManager: FileStorageManager,
    private val imageProcessor: ImageProcessor,
    private val pdfImportEngine: PdfImportEngine,
    private val pdfImageExporter: PdfImageExporter,
    private val pageEditEngine: PageEditEngine,
    private val ocrEngine: OcrEngine,
    private val structureEngine: StructureEngine
) {

    suspend fun importPdfDocument(
        pdfUri: Uri,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        val docDir = fileStorageManager.createDocumentDirectory()
        try {
            val result = pdfImportEngine.renderPdfUriToPages(pdfUri, docDir)
            if (result.renderedPageFiles.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            val title = result.displayTitle?.takeIf { it.isNotBlank() }
                ?: "PDF ${formatTimestampShort(System.currentTimeMillis())}"
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = result.renderedPageFiles,
                title = title,
                folderId = targetFolderId,
                tagsCsv = "PDF",
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.DOCUMENT
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun importBookSpreadUris(
        uris: List<Uri>,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext null
        val docDir = fileStorageManager.createDocumentDirectory()
        val splitFiles = mutableListOf<File>()
        try {
            uris.forEachIndexed { idx, uri ->
                val rawFile = File(docDir, "spread_raw_${idx + 1}.jpg")
                if (fileStorageManager.copyUriToFile(uri, rawFile)) {
                    val leftFile = File(docDir, "book_${idx + 1}_L_${System.currentTimeMillis()}.jpg")
                    val rightFile = File(docDir, "book_${idx + 1}_R_${System.currentTimeMillis()}.jpg")
                    if (pageEditEngine.splitBookSpread(rawFile, leftFile, rightFile)) {
                        splitFiles.add(leftFile)
                        splitFiles.add(rightFile)
                        rawFile.delete()
                    } else {
                        splitFiles.add(rawFile)
                    }
                }
                fileStorageManager.deleteTempUri(uri)
            }
            if (splitFiles.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = splitFiles,
                title = "Book ${formatTimestampShort(System.currentTimeMillis())}",
                folderId = targetFolderId,
                tagsCsv = "Book",
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.DOCUMENT
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun importTimestampedUris(
        uris: List<Uri>,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext null
        val docDir = fileStorageManager.createDocumentDirectory()
        val stampedFiles = mutableListOf<File>()
        val now = System.currentTimeMillis()
        val stampLabel = SimpleDateFormat("dd MMM yyyy  HH:mm", Locale.getDefault()).format(Date(now))
        try {
            uris.forEachIndexed { idx, uri ->
                val pageFile = File(docDir, "stamp_${idx + 1}_$now.jpg")
                if (fileStorageManager.copyUriToFile(uri, pageFile)) {
                    pageEditEngine.applyTimestampToPage(pageFile, pageFile, stampLabel)
                    stampedFiles.add(pageFile)
                }
                fileStorageManager.deleteTempUri(uri)
            }
            if (stampedFiles.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = stampedFiles,
                title = "Stamped ${formatTimestampShort(now)}",
                folderId = targetFolderId,
                tagsCsv = "Timestamp",
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.DOCUMENT
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun createIdPhotoDocument(
        portraitUri: Uri,
        format: IdPhotoFormat,
        defaultOcrLanguage: OcrLanguage,
        customTitle: String? = null
    ): Long? = withContext(Dispatchers.IO) {
        val docDir = fileStorageManager.createDocumentDirectory()
        val rawFile = File(docDir, "portrait_raw.jpg")
        val sheetFile = File(docDir, "id_photo_sheet.jpg")
        try {
            val copied = fileStorageManager.copyUriToFile(portraitUri, rawFile)
            fileStorageManager.deleteTempUri(portraitUri)
            if (!copied || !pageEditEngine.createIdPhotoSheet(rawFile, sheetFile, format)) {
                docDir.deleteRecursively()
                return@withContext null
            }
            rawFile.delete()
            val idsFolderId = folderDao.getAllFoldersSnapshot()
                .firstOrNull { it.name.equals("IDs", ignoreCase = true) }?.id
            val label = if (format == IdPhotoFormat.PASSPORT_35X45) "Passport Photo Sheet" else "Stamp Photo Sheet"
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = listOf(sheetFile),
                title = customTitle?.takeIf { it.isNotBlank() } ?: "$label ${formatTimestampShort(System.currentTimeMillis())}",
                folderId = idsFolderId,
                tagsCsv = "ID Photo",
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.ID_CARD
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun mergeDocuments(
        documentIds: List<Long>,
        mergedTitle: String,
        defaultOcrLanguage: OcrLanguage
    ): Long? = withContext(Dispatchers.IO) {
        if (documentIds.size < 2) return@withContext null
        val docDir = fileStorageManager.createDocumentDirectory()
        val copiedFiles = mutableListOf<File>()
        try {
            var counter = 1
            documentIds.forEach { docId ->
                val details = documentDao.getDocumentWithDetails(docId) ?: return@forEach
                details.orderedPages.forEach { page ->
                    val src = File(page.imagePath)
                    if (src.exists()) {
                        val dest = File(docDir, "merged_${counter}_${System.currentTimeMillis()}.jpg")
                        src.copyTo(dest, overwrite = true)
                        copiedFiles.add(dest)
                        counter++
                    }
                }
            }
            if (copiedFiles.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            val safeTitle = mergedTitle.trim().ifBlank { "Merged ${formatTimestampShort(System.currentTimeMillis())}" }
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = copiedFiles,
                title = safeTitle,
                folderId = null,
                tagsCsv = "Merged",
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.DOCUMENT
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun extractPagesToNewDocument(
        sourceDocumentId: Long,
        selectedPageIds: Set<Long>,
        newTitle: String,
        defaultOcrLanguage: OcrLanguage
    ): Long? = withContext(Dispatchers.IO) {
        if (selectedPageIds.isEmpty()) return@withContext null
        val source = documentDao.getDocumentWithDetails(sourceDocumentId) ?: return@withContext null
        val picked = source.orderedPages.filter { it.id in selectedPageIds }
        if (picked.isEmpty()) return@withContext null

        val docDir = fileStorageManager.createDocumentDirectory()
        val copiedFiles = mutableListOf<File>()
        try {
            picked.forEachIndexed { idx, page ->
                val src = File(page.imagePath)
                if (src.exists()) {
                    val dest = File(docDir, "extracted_${idx + 1}_${System.currentTimeMillis()}.jpg")
                    src.copyTo(dest, overwrite = true)
                    copiedFiles.add(dest)
                }
            }
            if (copiedFiles.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            val safeTitle = newTitle.trim().ifBlank { "${source.document.title} (Extracted)" }
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = copiedFiles,
                title = safeTitle,
                folderId = source.document.folderId,
                tagsCsv = source.document.tagsCsv,
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.DOCUMENT
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun estimateDocumentSizeBytes(documentId: Long): Long = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext 0L
        details.orderedPages.sumOf { page ->
            val f = File(page.imagePath)
            if (f.exists()) f.length() else 0L
        }
    }

    suspend fun compressDocument(
        documentId: Long,
        level: CompressionLevel
    ): CompressionStats? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (details.orderedPages.isEmpty()) return@withContext null
        var totalBefore = 0L
        var totalAfter = 0L
        val now = System.currentTimeMillis()

        details.orderedPages.forEach { page ->
            val file = File(page.imagePath)
            if (file.exists()) {
                val stats = pageEditEngine.compressPageJpeg(file, file, level)
                if (stats != null) {
                    totalBefore += stats.beforeBytes
                    totalAfter += stats.afterBytes
                    val (w, h) = imageProcessor.readImageDimensions(file)
                    documentDao.updatePage(page.copy(imageWidth = w, imageHeight = h, updatedAt = now))
                }
            }
        }
        refreshThumbnailAndMarkPdfDirty(documentId)
        CompressionStats(beforeBytes = totalBefore, afterBytes = totalAfter)
    }

    suspend fun applyStrokesToPage(
        documentId: Long,
        pageId: Long,
        strokes: List<NormalizedStroke>
    ): Boolean = withContext(Dispatchers.IO) {
        val page = documentDao.getPageById(pageId) ?: return@withContext false
        val file = File(page.imagePath)
        val ok = pageEditEngine.applyStrokesToPage(file, file, strokes)
        if (ok) {
            documentDao.updatePage(page.copy(updatedAt = System.currentTimeMillis()))
            refreshThumbnailAndMarkPdfDirty(documentId)
        }
        ok
    }

    suspend fun applyWatermarkToDocument(
        documentId: Long,
        watermarkText: String,
        opacity: Float,
        angleDegrees: Float,
        tiled: Boolean,
        allPages: Boolean,
        singlePageId: Long?
    ): Boolean = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext false
        val targets = if (allPages || singlePageId == null) {
            details.orderedPages
        } else {
            details.orderedPages.filter { it.id == singlePageId }
        }
        if (targets.isEmpty()) return@withContext false
        var appliedAny = false
        val now = System.currentTimeMillis()
        targets.forEach { page ->
            val file = File(page.imagePath)
            if (pageEditEngine.applyWatermarkToPage(file, file, watermarkText, opacity, angleDegrees, tiled)) {
                appliedAny = true
                documentDao.updatePage(page.copy(updatedAt = now))
            }
        }
        if (appliedAny) refreshThumbnailAndMarkPdfDirty(documentId)
        appliedAny
    }

    suspend fun applyRestorePhotoToPage(
        documentId: Long,
        pageId: Long,
        strength: Float
    ): Boolean = withContext(Dispatchers.IO) {
        val page = documentDao.getPageById(pageId) ?: return@withContext false
        val file = File(page.imagePath)
        val ok = pageEditEngine.applyRestorePhotoFilter(file, file, strength)
        if (ok) {
            documentDao.updatePage(page.copy(updatedAt = System.currentTimeMillis()))
            refreshThumbnailAndMarkPdfDirty(documentId)
        }
        ok
    }

    suspend fun exportDocumentDirect(
        documentId: Long,
        format: ExportFormat,
        ocrLanguage: OcrLanguage,
        organizationMode: Boolean,
        searchablePdf: Boolean = true,
        pdfQuality: PdfQuality = PdfQuality.STANDARD
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null

        // Ensure OCR/Table exists when converting directly to Word or Excel from Home/Tools
        if (format == ExportFormat.WORD || format == ExportFormat.EXCEL) {
            val firstPage = details.orderedPages.firstOrNull()
            if (firstPage != null && firstPage.extractedText.isBlank()) {
                val ocr = ocrEngine.recognize(firstPage.imagePath, ocrLanguage)
                if (ocr is OcrResult.Success) {
                    documentRepository.savePageOcrText(
                        documentId = documentId,
                        pageId = firstPage.id,
                        extractedText = ocr.text,
                        blocks = ocr.blocks,
                        imageWidth = ocr.imageWidth.takeIf { it > 0 },
                        imageHeight = ocr.imageHeight.takeIf { it > 0 }
                    )
                    val analysis = structureEngine.analyze(ocr.blocks, organizationMode)
                    documentRepository.saveDocumentStructure(
                        documentId = documentId,
                        docType = analysis.documentType,
                        table = analysis.table
                    )
                }
            }
            if (format == ExportFormat.EXCEL) {
                val refreshed = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
                if (documentRepository.decodeTable(refreshed.document.tableJson) == null) {
                    val fallbackLines = refreshed.orderedPages
                        .flatMap { it.extractedText.lines() }
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    val rows = if (fallbackLines.isNotEmpty()) {
                        fallbackLines.map { listOf(it) }
                    } else {
                        listOf(listOf(refreshed.document.title))
                    }
                    documentRepository.saveDocumentStructure(
                        documentId = documentId,
                        docType = DocumentType.TABLE,
                        table = TableData(headers = listOf("Extracted Content"), rows = rows)
                    )
                }
            }
        }

        val latest = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val suggested = SmartNameGenerator.suggestName(
            documentTitle = latest.document.title,
            docType = latest.document.parsedDocType(),
            folderName = latest.folder?.name
        )
        documentRepository.exportDocument(
            documentId = documentId,
            fileNameBase = suggested,
            format = format,
            searchablePdf = searchablePdf,
            pdfQuality = pdfQuality
        )
    }

    suspend fun exportPdfToImages(documentId: Long): ImageBatchExportResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val files = details.orderedPages.map { File(it.imagePath) }
        pdfImageExporter.exportPagesAsImages(files, details.document.title)
    }

    suspend fun exportPdfToLongImage(documentId: Long): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val files = details.orderedPages.map { File(it.imagePath) }
        pdfImageExporter.exportLongImage(files, details.document.title)
    }

    suspend fun preparePdfForPrint(
        documentId: Long,
        quality: PdfQuality = PdfQuality.STANDARD
    ): Pair<File, String>? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val pdfFile = documentRepository.ensureUpToDatePdf(
            documentId = documentId,
            searchable = false,
            quality = quality
        ) ?: return@withContext null
        pdfFile to details.document.title
    }

    private suspend fun createDocumentFromPageFiles(
        docDir: File,
        pageFiles: List<File>,
        title: String,
        folderId: Long?,
        tagsCsv: String,
        defaultOcrLanguage: OcrLanguage,
        docType: DocumentType
    ): Long {
        val thumbFile = File(docDir, "thumb.jpg")
        val thumbOk = imageProcessor.createDownsampledThumbnail(pageFiles.first(), thumbFile)
        val now = System.currentTimeMillis()
        val documentId = documentDao.insertDocument(
            DocumentEntity(
                title = title,
                folderId = folderId,
                tagsCsv = tagsCsv,
                pageCount = pageFiles.size,
                thumbnailPath = if (thumbOk) thumbFile.absolutePath else null,
                pdfPath = null,
                pdfDirty = true,
                ocrLanguage = defaultOcrLanguage.storageKey,
                docType = docType.storageKey,
                createdAt = now,
                updatedAt = now
            )
        )
        val pageEntities = pageFiles.mapIndexed { idx, file ->
            val (w, h) = imageProcessor.readImageDimensions(file)
            PageEntity(
                documentId = documentId,
                pageOrder = idx,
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
        return documentId
    }

    private suspend fun refreshThumbnailAndMarkPdfDirty(documentId: Long) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return
        val firstPage = details.orderedPages.firstOrNull() ?: return
        val firstFile = File(firstPage.imagePath)
        val thumbFile = details.document.thumbnailPath?.let { File(it) }
            ?: File(firstFile.parentFile ?: fileStorageManager.documentsRoot(), "thumb.jpg")
        val thumbOk = imageProcessor.createDownsampledThumbnail(firstFile, thumbFile)
        documentDao.updateDocument(
            details.document.copy(
                thumbnailPath = if (thumbOk) thumbFile.absolutePath else details.document.thumbnailPath,
                pdfDirty = true,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun formatTimestampShort(timestamp: Long): String =
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(timestamp))
}
