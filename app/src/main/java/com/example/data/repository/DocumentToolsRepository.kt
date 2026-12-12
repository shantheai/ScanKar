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
import com.example.data.model.PageNumberPosition
import com.example.data.model.PageNumberStyle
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
import com.example.scanner.PdfInfoSummary
import com.example.scanner.PdfToolsEngine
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
    private val pdfToolsEngine: PdfToolsEngine,
    private val ocrEngine: OcrEngine,
    private val structureEngine: StructureEngine
) {

    suspend fun importPdfFile(
        pdfFile: File,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        val docDir = fileStorageManager.createDocumentDirectory()
        try {
            val result = pdfImportEngine.renderPdfFileToPages(pdfFile, docDir)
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

    suspend fun splitDocumentByGroups(
        sourceDocumentId: Long,
        pageGroupsOneBased: List<List<Int>>,
        baseTitle: String,
        defaultOcrLanguage: OcrLanguage
    ): List<Long> = withContext(Dispatchers.IO) {
        if (pageGroupsOneBased.isEmpty()) return@withContext emptyList()
        val source = documentDao.getDocumentWithDetails(sourceDocumentId) ?: return@withContext emptyList()
        val ordered = source.orderedPages
        if (ordered.isEmpty()) return@withContext emptyList()

        val createdIds = mutableListOf<Long>()
        val cleanBase = baseTitle.trim().ifBlank { source.document.title }
        pageGroupsOneBased.forEachIndexed { partIdx, group ->
            val picked = group.mapNotNull { oneBased -> ordered.getOrNull(oneBased - 1) }
            if (picked.isEmpty()) return@forEachIndexed
            val docDir = fileStorageManager.createDocumentDirectory()
            val copiedFiles = mutableListOf<File>()
            try {
                picked.forEachIndexed { idx, page ->
                    val src = File(page.imagePath)
                    if (src.exists()) {
                        val dest = File(docDir, "split_${partIdx + 1}_${idx + 1}_${System.currentTimeMillis()}.jpg")
                        src.copyTo(dest, overwrite = true)
                        copiedFiles.add(dest)
                    }
                }
                if (copiedFiles.isNotEmpty()) {
                    val newId = createDocumentFromPageFiles(
                        docDir = docDir,
                        pageFiles = copiedFiles,
                        title = "$cleanBase (Part ${partIdx + 1})",
                        folderId = source.document.folderId,
                        tagsCsv = source.document.tagsCsv,
                        defaultOcrLanguage = defaultOcrLanguage,
                        docType = DocumentType.DOCUMENT
                    )
                    createdIds.add(newId)
                } else {
                    docDir.deleteRecursively()
                }
            } catch (_: Exception) {
                docDir.deleteRecursively()
            }
        }
        createdIds
    }

    suspend fun removePagesFromDocument(
        documentId: Long,
        pageIdsToRemove: Set<Long>
    ): Boolean = withContext(Dispatchers.IO) {
        if (pageIdsToRemove.isEmpty()) return@withContext false
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext false
        val ordered = details.orderedPages
        val remaining = ordered.filter { it.id !in pageIdsToRemove }
        if (remaining.isEmpty() || remaining.size == ordered.size) return@withContext false

        ordered.filter { it.id in pageIdsToRemove }.forEach { removed ->
            documentDao.deletePageById(removed.id)
            fileStorageManager.deleteFileQuietly(removed.imagePath)
        }
        val reindexed = remaining.mapIndexed { idx, p -> p.copy(pageOrder = idx) }
        documentDao.updatePages(reindexed)
        val firstFile = File(reindexed.first().imagePath)
        val now = System.currentTimeMillis()
        val thumbTarget = File(firstFile.parentFile ?: fileStorageManager.documentsRoot(), "thumb_$now.jpg")
        val thumbOk = imageProcessor.createDownsampledThumbnail(firstFile, thumbTarget)
        if (thumbOk) fileStorageManager.deleteFileQuietly(details.document.thumbnailPath)
        fileStorageManager.deleteFileQuietly(details.document.pdfPath)
        documentDao.updateDocument(
            details.document.copy(
                pageCount = reindexed.size,
                thumbnailPath = if (thumbOk) thumbTarget.absolutePath else details.document.thumbnailPath,
                pdfPath = null,
                pdfDirty = true,
                updatedAt = now
            )
        )
        documentDao.refreshFtsIndex(documentId)
        true
    }

    suspend fun rotateDocumentPages(
        documentId: Long,
        selectedPageIds: Set<Long>,
        degrees: Int
    ): Boolean = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext false
        val targets = if (selectedPageIds.isEmpty()) {
            details.orderedPages
        } else {
            details.orderedPages.filter { it.id in selectedPageIds }
        }
        if (targets.isEmpty()) return@withContext false
        val now = System.currentTimeMillis()
        var rotatedAny = false
        targets.forEach { page ->
            val file = File(page.imagePath)
            if (pdfToolsEngine.rotateFileByDegrees(file, file, degrees)) {
                rotatedAny = true
                val (w, h) = imageProcessor.readImageDimensions(file)
                documentDao.updatePage(
                    page.copy(
                        rotationDegrees = (page.rotationDegrees + degrees) % 360,
                        imageWidth = w,
                        imageHeight = h,
                        updatedAt = now
                    )
                )
            }
        }
        if (rotatedAny) refreshThumbnailAndMarkPdfDirty(documentId)
        rotatedAny
    }

    suspend fun applyPageNumbersToDocument(
        documentId: Long,
        position: PageNumberPosition,
        style: PageNumberStyle
    ): Boolean = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext false
        val ordered = details.orderedPages
        if (ordered.isEmpty()) return@withContext false
        val now = System.currentTimeMillis()
        var stampedAny = false
        ordered.forEachIndexed { idx, page ->
            val file = File(page.imagePath)
            val label = PdfToolsEngine.formatPageNumberLabel(idx + 1, ordered.size, style)
            if (pdfToolsEngine.applyPageNumberStamp(file, file, label, position)) {
                stampedAny = true
                documentDao.updatePage(page.copy(updatedAt = now))
            }
        }
        if (stampedAny) refreshThumbnailAndMarkPdfDirty(documentId)
        stampedAny
    }

    suspend fun applyGrayscaleToDocument(documentId: Long): Boolean = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext false
        if (details.orderedPages.isEmpty()) return@withContext false
        val now = System.currentTimeMillis()
        var changed = false
        details.orderedPages.forEach { page ->
            val file = File(page.imagePath)
            if (pdfToolsEngine.applyGrayscaleDocumentFilter(file, file)) {
                changed = true
                documentDao.updatePage(page.copy(updatedAt = now))
            }
        }
        if (changed) refreshThumbnailAndMarkPdfDirty(documentId)
        changed
    }

    suspend fun exportPdfToText(
        documentId: Long,
        ocrLanguage: OcrLanguage
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        details.orderedPages.forEach { page ->
            if (page.extractedText.isBlank()) {
                val ocr = ocrEngine.recognize(page.imagePath, ocrLanguage)
                if (ocr is OcrResult.Success) {
                    documentRepository.savePageOcrText(
                        documentId = documentId,
                        pageId = page.id,
                        extractedText = ocr.text,
                        blocks = ocr.blocks,
                        imageWidth = ocr.imageWidth.takeIf { it > 0 },
                        imageHeight = ocr.imageHeight.takeIf { it > 0 }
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
            format = ExportFormat.TXT
        )
    }

    suspend fun getPdfInfoSummary(documentId: Long): PdfInfoSummary? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val ordered = details.orderedPages
        val totalBytes = ordered.sumOf { p ->
            val f = File(p.imagePath)
            if (f.exists()) f.length() else 0L
        }
        val first = ordered.firstOrNull()
        val (w, h) = if (first != null && first.imageWidth > 0 && first.imageHeight > 0) {
            first.imageWidth to first.imageHeight
        } else if (first != null) {
            imageProcessor.readImageDimensions(File(first.imagePath))
        } else {
            0 to 0
        }
        val words = ordered.sumOf { p ->
            p.extractedText.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
        }
        PdfInfoSummary(
            documentId = details.document.id,
            title = details.document.title,
            pageCount = ordered.size.coerceAtLeast(details.document.pageCount),
            totalBytes = totalBytes,
            primaryWidthPx = w,
            primaryHeightPx = h,
            wordCount = words,
            isLocked = details.document.isLocked,
            folderName = details.folder?.name,
            updatedAt = details.document.updatedAt
        )
    }

    suspend fun importWhiteboardOrSlidesFiles(
        imageFiles: List<File>,
        isSlides: Boolean,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (imageFiles.isEmpty()) return@withContext null
        val docDir = fileStorageManager.createDocumentDirectory()
        val processed = mutableListOf<File>()
        try {
            imageFiles.forEachIndexed { idx, src ->
                val dest = File(docDir, "${if (isSlides) "slide" else "board"}_${idx + 1}_${System.currentTimeMillis()}.jpg")
                if (pdfToolsEngine.applyWhiteboardGlareFilter(src, dest, isSlides = isSlides)) {
                    processed.add(dest)
                } else if (src.exists()) {
                    src.copyTo(dest, overwrite = true)
                    processed.add(dest)
                }
            }
            if (processed.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            val prefix = if (isSlides) "Slides" else "Whiteboard"
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = processed,
                title = "$prefix ${formatTimestampShort(System.currentTimeMillis())}",
                folderId = targetFolderId,
                tagsCsv = prefix,
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.DOCUMENT
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun importQuestionSetFiles(
        imageFiles: List<File>,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (imageFiles.isEmpty()) return@withContext null
        val docDir = fileStorageManager.createDocumentDirectory()
        val copied = mutableListOf<File>()
        try {
            imageFiles.forEachIndexed { idx, src ->
                val dest = File(docDir, "qset_${idx + 1}_${System.currentTimeMillis()}.jpg")
                if (src.exists()) {
                    src.copyTo(dest, overwrite = true)
                    copied.add(dest)
                }
            }
            if (copied.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            val docId = createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = copied,
                title = "Question Set ${formatTimestampShort(System.currentTimeMillis())}",
                folderId = targetFolderId,
                tagsCsv = "Question Set",
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.TEXT
            )
            // Extract & group numbered questions on-device immediately
            val details = documentDao.getDocumentWithDetails(docId)
            details?.orderedPages?.forEach { page ->
                val ocr = ocrEngine.recognize(page.imagePath, defaultOcrLanguage)
                if (ocr is OcrResult.Success) {
                    val grouped = PdfToolsEngine.extractQuestionItems(ocr.text)
                    val formatted = if (grouped.isNotEmpty()) {
                        PdfToolsEngine.formatQuestionSetMarkdown(grouped)
                    } else {
                        ocr.text
                    }
                    documentRepository.savePageOcrText(
                        documentId = docId,
                        pageId = page.id,
                        extractedText = formatted,
                        blocks = ocr.blocks,
                        imageWidth = ocr.imageWidth.takeIf { it > 0 },
                        imageHeight = ocr.imageHeight.takeIf { it > 0 }
                    )
                }
            }
            docId
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
    }

    suspend fun importLocalFilesAsDocument(
        imageFiles: List<File>,
        titlePrefix: String,
        tagsCsv: String,
        defaultOcrLanguage: OcrLanguage,
        autoEnhance: Boolean = false,
        bookSplit: Boolean = false,
        timestamp: Boolean = false,
        restorePhoto: Boolean = false,
        targetFolderId: Long? = null,
        customTitle: String? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (imageFiles.isEmpty()) return@withContext null
        val docDir = fileStorageManager.createDocumentDirectory()
        val outFiles = mutableListOf<File>()
        val now = System.currentTimeMillis()
        val stampLabel = SimpleDateFormat("dd MMM yyyy  HH:mm", Locale.getDefault()).format(Date(now))
        try {
            imageFiles.forEachIndexed { idx, src ->
                if (!src.exists()) return@forEachIndexed
                if (bookSplit) {
                    val left = File(docDir, "book_${idx + 1}_L_$now.jpg")
                    val right = File(docDir, "book_${idx + 1}_R_$now.jpg")
                    if (pageEditEngine.splitBookSpread(src, left, right)) {
                        outFiles.add(left)
                        outFiles.add(right)
                    } else {
                        val copy = File(docDir, "page_${idx + 1}_$now.jpg")
                        src.copyTo(copy, overwrite = true)
                        outFiles.add(copy)
                    }
                } else {
                    val dest = File(docDir, "page_${idx + 1}_$now.jpg")
                    src.copyTo(dest, overwrite = true)
                    if (restorePhoto) {
                        pageEditEngine.applyRestorePhotoFilter(dest, dest, strength = 0.72f)
                    } else if (autoEnhance) {
                        pageEditEngine.applyRestorePhotoFilter(dest, dest, strength = 0.45f)
                    }
                    if (timestamp) {
                        pageEditEngine.applyTimestampToPage(dest, dest, stampLabel)
                    }
                    outFiles.add(dest)
                }
            }
            if (outFiles.isEmpty()) {
                docDir.deleteRecursively()
                return@withContext null
            }
            val resolvedTitle = customTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: "$titlePrefix ${formatTimestampShort(now)}"
            createDocumentFromPageFiles(
                docDir = docDir,
                pageFiles = outFiles,
                title = resolvedTitle,
                folderId = targetFolderId,
                tagsCsv = tagsCsv,
                defaultOcrLanguage = defaultOcrLanguage,
                docType = DocumentType.DOCUMENT
            )
        } catch (_: Exception) {
            docDir.deleteRecursively()
            null
        }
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
