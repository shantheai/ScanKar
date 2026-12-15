package com.example.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.ScanKarDatabase
import com.example.data.local.dao.DocumentDao
import com.example.data.local.dao.FolderDao
import com.example.data.local.entity.DocumentEntity
import com.example.data.local.entity.PageEntity
import com.example.data.model.CompressionLevel
import com.example.data.model.DocumentType
import com.example.data.model.ExportFormat
import com.example.data.model.IdPhotoFormat
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrLanguage
import com.example.data.model.PageNumberPosition
import com.example.data.model.PageNumberStyle
import com.example.data.model.PdfQuality
import com.example.data.model.TableData
import com.example.data.security.AppLockSessionManager
import com.example.data.storage.FileStorageManager
import com.example.data.storage.StorageMutationLock
import com.example.ocr.OcrEngine
import com.example.ocr.OcrResult
import com.example.ocr.StructureEngine
import com.example.scanner.CompressionStats
import com.example.scanner.ExportFileResult
import com.example.scanner.ImageBatchExportResult
import com.example.scanner.ImageProcessor
import com.example.scanner.NormalizedStroke
import com.example.scanner.PageEditEngine
import com.example.scanner.PdfBoxEngine
import com.example.scanner.PdfGenerator
import com.example.scanner.PdfImageExporter
import com.example.scanner.PdfImportEngine
import com.example.scanner.PdfInfoSummary
import com.example.scanner.PdfToolsEngine
import com.example.scanner.PdfUnlockResult
import com.example.scanner.SmartNameGenerator
import com.example.scanner.TargetSizePdfResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private data class CopiedPagePayload(
    val file: File,
    val extractedText: String = "",
    val ocrBlocksJson: String = ""
)

data class TargetKbExportOutcome(
    val exportResult: ExportFileResult,
    val compressionResult: TargetSizePdfResult
)

/** PERF-01: Per-tier/page progress emitted during target-KB PDF compression. */
data class TargetKbProgress(
    val tierIndex: Int,
    val totalTiers: Int,
    val pagesDone: Int,
    val totalPages: Int
)

/** ENG-02: Per-page progress emitted during document-level OCR. */
data class DocumentOcrProgress(
    val currentPage: Int,
    val totalPages: Int
)

/** ENG-02: Outcome of multi-page document OCR. */
sealed interface DocumentOcrRunResult {
    data class Success(val processedPages: Int, val pagesWithText: Int) : DocumentOcrRunResult
    data object Empty : DocumentOcrRunResult
    data class Error(val message: String) : DocumentOcrRunResult
}

/** DATA-02 & NEW-02: Honest, idempotent result for document page numbering. */
sealed interface PageNumberResult {
    data class Success(val stampedCount: Int) : PageNumberResult
    data object AlreadyNumbered : PageNumberResult
    data class PartialFailure(
        val stampedCount: Int,
        val failedCount: Int,
        val failedPagesOneBased: List<Int>
    ) : PageNumberResult
    data object Failed : PageNumberResult
}

sealed interface UnlockPdfOutcome {
    data class Success(val documentId: Long, val exportedFile: ExportFileResult?, val pageCount: Int) : UnlockPdfOutcome
    data object WrongPassword : UnlockPdfOutcome
    data object NotEncrypted : UnlockPdfOutcome
    data object Failed : UnlockPdfOutcome
}

/** BUG-01 & BUG-02: Detailed PDF import outcome exposing truncation & per-page failure warnings. */
data class PdfImportOutcome(
    val documentId: Long,
    val importedPages: Int,
    val totalSourcePages: Int,
    val truncated: Boolean,
    val failedPagesOneBased: List<Int>
) {
    val hasWarning: Boolean get() = truncated || failedPagesOneBased.isNotEmpty()
}

/**
 * Coordinates all ScanKaro offline Studio Tools (Import PDF, Book Split, Timestamp, ID Photo Sheet,
 * Merge, Extract Pages, Split, Remove Pages, Rotate, Page Numbers, Grayscale, Compress,
 * Target-KB Govt Portal Compress, AES-256 Protect & Unlock PDF, To PPT/Word/Excel/Text,
 * PDF to Images/Long Image, Sign & Saved Signatures, Watermark, Smart Erase, Restore Photo,
 * and Print preparation).
 */
@Singleton
class DocumentToolsRepository @Inject constructor(
    private val database: ScanKarDatabase,
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val documentRepository: DocumentRepository,
    private val fileStorageManager: FileStorageManager,
    private val imageProcessor: ImageProcessor,
    private val pdfGenerator: PdfGenerator,
    private val pdfBoxEngine: PdfBoxEngine,
    private val pdfImportEngine: PdfImportEngine,
    private val pdfImageExporter: PdfImageExporter,
    private val pageEditEngine: PageEditEngine,
    private val pdfToolsEngine: PdfToolsEngine,
    private val ocrEngine: OcrEngine,
    private val structureEngine: StructureEngine,
    private val appLockSessionManager: AppLockSessionManager,
    private val storageMutationLock: StorageMutationLock = StorageMutationLock()
) {
    private fun isAuthorized(doc: DocumentEntity): Boolean {
        return !doc.isLocked || appLockSessionManager.isDocumentUnlocked(doc.id)
    }

    suspend fun importPdfFileDetailed(
        pdfFile: File,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): PdfImportOutcome? = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            try {
                val result = pdfImportEngine.renderPdfFileToPages(pdfFile, docDir)
                if (result.renderedPageFiles.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
                }
                val title = result.displayTitle?.takeIf { it.isNotBlank() }
                    ?: "PDF ${formatTimestampShort(System.currentTimeMillis())}"
                val docId = createDocumentFromPageFiles(
                    docDir = docDir,
                    pageFiles = result.renderedPageFiles,
                    title = title,
                    folderId = targetFolderId,
                    tagsCsv = "PDF",
                    defaultOcrLanguage = defaultOcrLanguage,
                    docType = DocumentType.DOCUMENT
                )
                PdfImportOutcome(
                    documentId = docId,
                    importedPages = result.renderedPageFiles.size,
                    totalSourcePages = result.totalSourcePages.coerceAtLeast(result.renderedPageFiles.size),
                    truncated = result.truncated,
                    failedPagesOneBased = result.failedPagesOneBased
                )
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun importPdfFile(
        pdfFile: File,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = importPdfFileDetailed(pdfFile, defaultOcrLanguage, targetFolderId)?.documentId

    suspend fun importPdfDocumentDetailed(
        pdfUri: Uri,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): PdfImportOutcome? = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            try {
                val result = pdfImportEngine.renderPdfUriToPages(pdfUri, docDir)
                if (result.renderedPageFiles.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
                }
                val title = result.displayTitle?.takeIf { it.isNotBlank() }
                    ?: "PDF ${formatTimestampShort(System.currentTimeMillis())}"
                val docId = createDocumentFromPageFiles(
                    docDir = docDir,
                    pageFiles = result.renderedPageFiles,
                    title = title,
                    folderId = targetFolderId,
                    tagsCsv = "PDF",
                    defaultOcrLanguage = defaultOcrLanguage,
                    docType = DocumentType.DOCUMENT
                )
                PdfImportOutcome(
                    documentId = docId,
                    importedPages = result.renderedPageFiles.size,
                    totalSourcePages = result.totalSourcePages.coerceAtLeast(result.renderedPageFiles.size),
                    truncated = result.truncated,
                    failedPagesOneBased = result.failedPagesOneBased
                )
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun importPdfDocument(
        pdfUri: Uri,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = importPdfDocumentDetailed(pdfUri, defaultOcrLanguage, targetFolderId)?.documentId

    /**
     * ENG-07: Renders a PDF-only scanner payload into temporary images and appends them to [documentId].
     */
    suspend fun appendPdfUriToDocument(
        documentId: Long,
        pdfUri: Uri
    ): Int = withContext(Dispatchers.IO) {
        val tempDir = File(fileStorageManager.createExportTempFile("pdf_append_${System.nanoTime()}").parentFile, "pdf_append_${System.nanoTime()}").apply {
            mkdirs()
        }
        try {
            val rendered = pdfImportEngine.renderPdfUriToPages(pdfUri, tempDir)
            if (rendered.renderedPageFiles.isEmpty()) return@withContext 0
            documentRepository.appendLocalFilesToDocument(
                documentId = documentId,
                sourceFiles = rendered.renderedPageFiles
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            0
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    suspend fun importBookSpreadUris(
        uris: List<Uri>,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext null
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val splitFiles = mutableListOf<File>()
            try {
                uris.forEachIndexed { idx, uri ->
                    val rawFile = File(docDir, "spread_raw_${idx + 1}.jpg")
                    if (fileStorageManager.copyUriToFile(uri, rawFile)) {
                        val leftFile = File(docDir, "book_${idx + 1}_L_${UUID.randomUUID()}.jpg")
                        val rightFile = File(docDir, "book_${idx + 1}_R_${UUID.randomUUID()}.jpg")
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
                    return@withLock null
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
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun importTimestampedUris(
        uris: List<Uri>,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext null
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val stampedFiles = mutableListOf<File>()
            val now = System.currentTimeMillis()
            val stampLabel = SimpleDateFormat("dd MMM yyyy  HH:mm", Locale.getDefault()).format(Date(now))
            try {
                uris.forEachIndexed { idx, uri ->
                    val pageFile = File(docDir, "stamp_${idx + 1}_${System.nanoTime()}.jpg")
                    if (fileStorageManager.copyUriToFile(uri, pageFile)) {
                        pageEditEngine.applyTimestampToPage(pageFile, pageFile, stampLabel)
                        stampedFiles.add(pageFile)
                    }
                    fileStorageManager.deleteTempUri(uri)
                }
                if (stampedFiles.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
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
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun createIdPhotoDocument(
        portraitUri: Uri,
        format: IdPhotoFormat,
        defaultOcrLanguage: OcrLanguage,
        customTitle: String? = null
    ): Long? = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val rawFile = File(docDir, "portrait_raw.jpg")
            val sheetFile = File(docDir, "id_photo_sheet.jpg")
            try {
                val copied = fileStorageManager.copyUriToFile(portraitUri, rawFile)
                fileStorageManager.deleteTempUri(portraitUri)
                if (!copied || !pageEditEngine.createIdPhotoSheet(rawFile, sheetFile, format)) {
                    docDir.deleteRecursively()
                    return@withLock null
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
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun mergeDocuments(
        documentIds: List<Long>,
        mergedTitle: String,
        defaultOcrLanguage: OcrLanguage
    ): Long? = withContext(Dispatchers.IO) {
        if (documentIds.size < 2) return@withContext null
        storageMutationLock.withLock {
            val sourceDetails = documentIds.mapNotNull { documentDao.getDocumentWithDetails(it) }
            if (sourceDetails.size < 2) return@withLock null
            // Fail closed if ANY selected source document is locked and not authorized in this session
            if (sourceDetails.any { !isAuthorized(it.document) }) return@withLock null
            val propagateLock = sourceDetails.any { it.document.isLocked }

            val docDir = fileStorageManager.createDocumentDirectory()
            val copiedPayloads = mutableListOf<CopiedPagePayload>()
            try {
                var counter = 1
                sourceDetails.forEach { details ->
                    details.orderedPages.forEach { page ->
                        val src = File(page.imagePath)
                        if (src.exists()) {
                            val dest = File(docDir, "merged_${counter}_${System.nanoTime()}.jpg")
                            src.copyTo(dest, overwrite = true)
                            copiedPayloads.add(
                                CopiedPagePayload(
                                    file = dest,
                                    extractedText = page.extractedText,
                                    ocrBlocksJson = page.ocrBlocksJson
                                )
                            )
                            counter++
                        }
                    }
                }
                if (copiedPayloads.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
                }
                val safeTitle = mergedTitle.trim().ifBlank { "Merged ${formatTimestampShort(System.currentTimeMillis())}" }
                val newId = createDocumentFromPayloads(
                    docDir = docDir,
                    payloads = copiedPayloads,
                    title = safeTitle,
                    folderId = null,
                    tagsCsv = "Merged",
                    defaultOcrLanguage = defaultOcrLanguage,
                    docType = DocumentType.DOCUMENT,
                    isLocked = propagateLock
                )
                if (propagateLock) {
                    appLockSessionManager.markDocumentUnlocked(newId)
                }
                newId
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun extractPagesToNewDocument(
        sourceDocumentId: Long,
        selectedPageIds: Set<Long>,
        newTitle: String,
        defaultOcrLanguage: OcrLanguage
    ): Long? = withContext(Dispatchers.IO) {
        if (selectedPageIds.isEmpty()) return@withContext null
        storageMutationLock.withLock {
            val source = documentDao.getDocumentWithDetails(sourceDocumentId) ?: return@withLock null
            if (!isAuthorized(source.document)) return@withLock null
            val picked = source.orderedPages.filter { it.id in selectedPageIds }
            if (picked.isEmpty()) return@withLock null

            val docDir = fileStorageManager.createDocumentDirectory()
            val copiedPayloads = mutableListOf<CopiedPagePayload>()
            try {
                picked.forEachIndexed { idx, page ->
                    val src = File(page.imagePath)
                    if (src.exists()) {
                        val dest = File(docDir, "extracted_${idx + 1}_${System.nanoTime()}.jpg")
                        src.copyTo(dest, overwrite = true)
                        copiedPayloads.add(
                            CopiedPagePayload(
                                file = dest,
                                extractedText = page.extractedText,
                                ocrBlocksJson = page.ocrBlocksJson
                            )
                        )
                    }
                }
                if (copiedPayloads.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
                }
                val safeTitle = newTitle.trim().ifBlank { "${source.document.title} (Extracted)" }
                val newId = createDocumentFromPayloads(
                    docDir = docDir,
                    payloads = copiedPayloads,
                    title = safeTitle,
                    folderId = source.document.folderId,
                    tagsCsv = source.document.tagsCsv,
                    defaultOcrLanguage = defaultOcrLanguage,
                    docType = DocumentType.DOCUMENT,
                    isLocked = source.document.isLocked
                )
                if (source.document.isLocked) {
                    appLockSessionManager.markDocumentUnlocked(newId)
                }
                newId
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun estimateDocumentSizeBytes(documentId: Long): Long = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext 0L
        if (!isAuthorized(details.document)) return@withContext 0L
        details.orderedPages.sumOf { page ->
            val f = File(page.imagePath)
            if (f.exists()) f.length() else 0L
        }
    }

    suspend fun compressDocument(
        documentId: Long,
        level: CompressionLevel
    ): CompressionStats? = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock null
            if (!isAuthorized(details.document) || details.orderedPages.isEmpty()) return@withLock null
            var totalBefore = 0L
            var totalAfter = 0L
            val now = System.currentTimeMillis()
            val stagedSwaps = mutableListOf<Pair<File, File>>()
            val updatedPages = mutableListOf<PageEntity>()
            var anyDimsChanged = false

            try {
                details.orderedPages.forEach { page ->
                    val file = File(page.imagePath)
                    if (file.exists()) {
                        val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
                        val stats = pageEditEngine.compressPageJpeg(file, staged, level)
                        if (stats != null && staged.exists()) {
                            totalBefore += stats.beforeBytes
                            totalAfter += stats.afterBytes
                            val (w, h) = ImageProcessor.readImageDimensions(staged)
                            val dimensionsChanged = w != page.imageWidth || h != page.imageHeight
                            if (dimensionsChanged) anyDimsChanged = true
                            stagedSwaps.add(staged to file)
                            updatedPages.add(
                                page.copy(
                                    extractedText = if (dimensionsChanged) "" else page.extractedText,
                                    ocrBlocksJson = if (dimensionsChanged) "" else page.ocrBlocksJson,
                                    imageWidth = w,
                                    imageHeight = h,
                                    updatedAt = now
                                )
                            )
                        } else {
                            staged.delete()
                        }
                    }
                }
                if (updatedPages.isNotEmpty()) {
                    commitStagedPageMutationsLocked(
                        documentId = documentId,
                        stagedSwaps = stagedSwaps,
                        updatedPages = updatedPages,
                        refreshFts = anyDimsChanged
                    )
                }
                CompressionStats(beforeBytes = totalBefore, afterBytes = totalAfter)
            } finally {
                stagedSwaps.forEach { (staged, _) -> if (staged.exists()) runCatching { staged.delete() } }
            }
        }
    }

    /**
     * Binary-search Target-KB PDF compressor tailored for government/exam portals (100 KB, 200 KB,
     * 500 KB, 1 MB, or custom target). Saves the compressed PDF directly to Downloads/ScanKaro.
     *
     * PERF-01: Emits live [TargetKbProgress] updates so the UI shows determinate progress and cancel.
     */
    suspend fun compressDocumentToTargetKb(
        documentId: Long,
        targetKb: Int,
        onProgress: (TargetKbProgress) -> Unit = {}
    ): TargetKbExportOutcome? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorized(details.document)) return@withContext null
        val files = details.orderedPages.map { File(it.imagePath) }.filter { it.exists() }
        if (files.isEmpty()) return@withContext null

        val safeBase = SmartNameGenerator.sanitizeFileName("${details.document.title}_${targetKb}KB")
        val tempPdf = fileStorageManager.createExportTempFile("$safeBase.pdf")
        val ctx = currentCoroutineContext()
        try {
            val result = pdfBoxEngine.compressImagesToTargetKbPdf(
                imageFiles = files,
                outputPdfFile = tempPdf,
                targetKb = targetKb,
                checkCancelled = { ctx.ensureActive() },
                onProgress = { tierIndex, totalTiers, pagesDone, totalPages ->
                    onProgress(
                        TargetKbProgress(
                            tierIndex = tierIndex,
                            totalTiers = totalTiers,
                            pagesDone = pagesDone,
                            totalPages = totalPages
                        )
                    )
                }
            ) ?: return@withContext null
            val saved = pdfGenerator.saveFileToDownloads(tempPdf, "$safeBase.pdf", PdfGenerator.MIME_PDF)
                ?: return@withContext null
            TargetKbExportOutcome(exportResult = saved, compressionResult = result)
        } finally {
            tempPdf.delete()
        }
    }

    /**
     * Exports a password-protected AES-256 PDF for [documentId] to Downloads/ScanKaro.
     */
    suspend fun protectDocumentAsEncryptedPdf(
        documentId: Long,
        password: String,
        allowContentExtraction: Boolean = true
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorized(details.document)) return@withContext null
        documentRepository.exportEncryptedPdf(
            documentId = documentId,
            fileNameBase = details.document.title,
            password = password,
            allowContentExtraction = allowContentExtraction
        )
    }

    /**
     * SEC-04: Inspects an external PDF URI to determine whether it requires a user open password,
     * has owner/permission-only restrictions, or is unencrypted.
     */
    suspend fun inspectPdfProtectionUri(pdfUri: Uri): com.example.scanner.PdfProtectionType =
        withContext(Dispatchers.IO) {
            val srcTemp = fileStorageManager.createExportTempFile("inspect_lock_${System.nanoTime()}.pdf")
            try {
                if (!fileStorageManager.copyUriToFile(pdfUri, srcTemp)) {
                    return@withContext com.example.scanner.PdfProtectionType.USER_PASSWORD
                }
                pdfBoxEngine.inspectPdfProtection(srcTemp)
            } finally {
                srcTemp.delete()
            }
        }

    /**
     * Decrypts a password-protected PDF selected via SAF using [password], exports the unlocked
     * PDF to Downloads/ScanKaro, and imports it into ScanKaro's library.
     */
    suspend fun unlockEncryptedPdfUri(
        pdfUri: Uri,
        password: String,
        defaultOcrLanguage: OcrLanguage
    ): UnlockPdfOutcome = withContext(Dispatchers.IO) {
        val srcTemp = fileStorageManager.createExportTempFile("locked_${System.nanoTime()}.pdf")
        val unlockedTemp = fileStorageManager.createExportTempFile("unlocked_${System.nanoTime()}.pdf")
        try {
            if (!fileStorageManager.copyUriToFile(pdfUri, srcTemp)) {
                return@withContext UnlockPdfOutcome.Failed
            }
            when (val res = pdfBoxEngine.unlockPdf(srcTemp, unlockedTemp, password)) {
                is PdfUnlockResult.WrongPassword -> UnlockPdfOutcome.WrongPassword
                is PdfUnlockResult.NotEncrypted -> UnlockPdfOutcome.NotEncrypted
                is PdfUnlockResult.Failed -> UnlockPdfOutcome.Failed
                is PdfUnlockResult.Unlocked -> {
                    // V7-MED-03: Import to library FIRST so failed imports never leak an orphaned unlocked PDF to Downloads,
                    // and avoid double ".pdf.pdf" suffix.
                    val importedId = importPdfFile(unlockedTemp, defaultOcrLanguage)
                    if (importedId != null) {
                        val safeBase = SmartNameGenerator.sanitizeFileName(
                            "Unlocked_${formatTimestampShort(System.currentTimeMillis())}"
                        ).removeSuffix(".pdf").removeSuffix(".PDF")
                        val exported = pdfGenerator.saveFileToDownloads(
                            unlockedTemp,
                            "$safeBase.pdf",
                            PdfGenerator.MIME_PDF
                        )
                        UnlockPdfOutcome.Success(
                            documentId = importedId,
                            exportedFile = exported,
                            pageCount = res.pageCount
                        )
                    } else {
                        UnlockPdfOutcome.Failed
                    }
                }
            }
        } finally {
            srcTemp.delete()
            unlockedTemp.delete()
        }
    }

    /**
     * Lossless vector merge of external PDF files picked via SAF using PdfBox-Android.
     */
    suspend fun mergeExternalPdfsLossless(
        pdfUris: List<Uri>,
        mergedTitle: String
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        if (pdfUris.size < 2) return@withContext null
        val tempInputs = mutableListOf<File>()
        val safeBase = SmartNameGenerator.sanitizeFileName(mergedTitle.ifBlank { "Merged_Vector" })
        val outTemp = fileStorageManager.createExportTempFile("$safeBase.pdf")
        try {
            pdfUris.forEachIndexed { idx, uri ->
                val f = fileStorageManager.createExportTempFile("merge_in_${idx}_${System.nanoTime()}.pdf")
                if (fileStorageManager.copyUriToFile(uri, f)) {
                    tempInputs.add(f)
                }
            }
            if (tempInputs.size < 2) return@withContext null
            val ok = pdfBoxEngine.mergePdfsLossless(tempInputs, outTemp)
            if (!ok) return@withContext null
            pdfGenerator.saveFileToDownloads(outTemp, "$safeBase.pdf", PdfGenerator.MIME_PDF)
        } finally {
            tempInputs.forEach { it.delete() }
            outTemp.delete()
        }
    }

    /**
     * Lossless vector page extraction/split on an external PDF via PdfBox-Android.
     */
    suspend fun extractExternalPdfPagesLossless(
        pdfUri: Uri,
        oneBasedPages: List<Int>,
        outputTitle: String
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        if (oneBasedPages.isEmpty()) return@withContext null
        val inTemp = fileStorageManager.createExportTempFile("split_in_${System.nanoTime()}.pdf")
        val safeBase = SmartNameGenerator.sanitizeFileName(outputTitle.ifBlank { "Split_Vector" })
        val outTemp = fileStorageManager.createExportTempFile("$safeBase.pdf")
        try {
            if (!fileStorageManager.copyUriToFile(pdfUri, inTemp)) return@withContext null
            val ok = pdfBoxEngine.extractPagesLossless(inTemp, oneBasedPages, outTemp)
            if (!ok) return@withContext null
            pdfGenerator.saveFileToDownloads(outTemp, "$safeBase.pdf", PdfGenerator.MIME_PDF)
        } finally {
            inTemp.delete()
            outTemp.delete()
        }
    }

    /**
     * FAKE-01: Lossless vector rotation of an external PDF via PDFBox page rotation metadata.
     */
    suspend fun rotateExternalPdfLossless(
        pdfUri: Uri,
        degrees: Int,
        outputTitle: String,
        oneBasedPagesToRotate: Set<Int>? = null
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        val inTemp = fileStorageManager.createExportTempFile("rot_in_${UUID.randomUUID()}.pdf")
        val safeBase = SmartNameGenerator.sanitizeFileName(outputTitle.ifBlank { "Rotated_Vector" })
        val outTemp = fileStorageManager.createExportTempFile("$safeBase.pdf")
        try {
            if (!fileStorageManager.copyUriToFile(pdfUri, inTemp)) return@withContext null
            val ok = pdfBoxEngine.rotatePdfLossless(inTemp, degrees, outTemp, oneBasedPagesToRotate)
            if (!ok) return@withContext null
            pdfGenerator.saveFileToDownloads(outTemp, "$safeBase.pdf", PdfGenerator.MIME_PDF)
        } finally {
            inTemp.delete()
            outTemp.delete()
        }
    }

    /**
     * Saves user-drawn signature strokes as a reusable transparent PNG in app-private storage.
     */
    suspend fun saveSignatureStrokes(strokes: List<NormalizedStroke>): File? = withContext(Dispatchers.IO) {
        val dir = fileStorageManager.savedSignaturesDir()
        val target = File(dir, "sig_${System.currentTimeMillis()}.png")
        if (pageEditEngine.renderSignatureToTransparentPng(strokes, target)) target else null
    }

    suspend fun listSavedSignatures(): List<File> = withContext(Dispatchers.IO) {
        fileStorageManager.savedSignaturesDir()
            .listFiles { f -> f.isFile && f.name.endsWith(".png", ignoreCase = true) && f.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    suspend fun deleteSavedSignature(file: File): Boolean = withContext(Dispatchers.IO) {
        if (!fileStorageManager.isConfinedToAppStorage(file)) return@withContext false
        file.delete()
    }

    suspend fun stampSavedSignatureOnPage(
        documentId: Long,
        pageId: Long,
        signatureFile: File,
        centerX: Float = 0.74f,
        centerY: Float = 0.84f,
        widthFraction: Float = 0.34f
    ): Boolean = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val doc = documentDao.getDocumentById(documentId) ?: return@withLock false
            if (!isAuthorized(doc)) return@withLock false
            val page = documentDao.getPageById(pageId) ?: return@withLock false
            val file = File(page.imagePath)
            val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
            try {
                val ok = pageEditEngine.stampTransparentOverlay(
                    sourceFile = file,
                    overlayPngFile = signatureFile,
                    targetFile = staged,
                    centerX = centerX,
                    centerY = centerY,
                    widthFraction = widthFraction
                )
                if (ok && staged.exists()) {
                    val (w, h) = ImageProcessor.readImageDimensions(staged)
                    val dimsChanged = w != page.imageWidth || h != page.imageHeight
                    commitStagedPageMutationsLocked(
                        documentId = documentId,
                        stagedSwaps = listOf(staged to file),
                        updatedPages = listOf(
                            page.copy(
                                extractedText = if (dimsChanged) "" else page.extractedText,
                                ocrBlocksJson = if (dimsChanged) "" else page.ocrBlocksJson,
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = System.currentTimeMillis()
                            )
                        ),
                        refreshFts = dimsChanged
                    )
                }
                ok
            } finally {
                if (staged.exists()) runCatching { staged.delete() }
            }
        }
    }

    suspend fun applyStrokesToPage(
        documentId: Long,
        pageId: Long,
        strokes: List<NormalizedStroke>
    ): Boolean = withContext(Dispatchers.IO) {
        applyStrokesToPages(documentId, mapOf(pageId to strokes))
    }

    suspend fun applyStrokesToPages(
        documentId: Long,
        strokesByPageId: Map<Long, List<NormalizedStroke>>,
        clearOcrOnModifiedPages: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val nonEmpty = strokesByPageId.filterValues { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return@withContext false
        storageMutationLock.withLock {
            val doc = documentDao.getDocumentById(documentId) ?: return@withLock false
            if (!isAuthorized(doc)) return@withLock false
            val now = System.currentTimeMillis()
            val stagedSwaps = mutableListOf<Pair<File, File>>()
            val updatedPages = mutableListOf<PageEntity>()
            var anyRedactedOrErased = false
            var anyOcrCleared = false

            try {
                nonEmpty.forEach { (pageId, strokes) ->
                    val page = documentDao.getPageById(pageId) ?: return@forEach
                    val file = File(page.imagePath)
                    val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
                    if (pageEditEngine.applyStrokesToPage(file, staged, strokes) && staged.exists()) {
                        val (w, h) = ImageProcessor.readImageDimensions(staged)
                        val dimsChanged = w != page.imageWidth || h != page.imageHeight
                        val shouldPurgeOcr = clearOcrOnModifiedPages ||
                            strokes.any { it.smartBackgroundMatch || it.isRedactionOrErase }
                        if (shouldPurgeOcr) anyRedactedOrErased = true
                        if (shouldPurgeOcr || dimsChanged) anyOcrCleared = true
                        stagedSwaps.add(staged to file)
                        updatedPages.add(
                            page.copy(
                                extractedText = if (shouldPurgeOcr || dimsChanged) "" else page.extractedText,
                                ocrBlocksJson = if (shouldPurgeOcr || dimsChanged) "" else page.ocrBlocksJson,
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = now
                            )
                        )
                    } else {
                        staged.delete()
                    }
                }
                if (updatedPages.isNotEmpty()) {
                    commitStagedPageMutationsLocked(
                        documentId = documentId,
                        stagedSwaps = stagedSwaps,
                        updatedPages = updatedPages,
                        refreshFts = anyOcrCleared,
                        clearTableJson = anyRedactedOrErased
                    )
                    true
                } else {
                    false
                }
            } finally {
                stagedSwaps.forEach { (staged, _) -> if (staged.exists()) runCatching { staged.delete() } }
            }
        }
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
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock false
            if (!isAuthorized(details.document)) return@withLock false
            val targets = if (allPages || singlePageId == null) {
                details.orderedPages
            } else {
                details.orderedPages.filter { it.id == singlePageId }
            }
            if (targets.isEmpty()) return@withLock false
            val now = System.currentTimeMillis()
            val stagedSwaps = mutableListOf<Pair<File, File>>()
            val updatedPages = mutableListOf<PageEntity>()
            var anyDimsChanged = false
            try {
                targets.forEach { page ->
                    val file = File(page.imagePath)
                    val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
                    if (pageEditEngine.applyWatermarkToPage(file, staged, watermarkText, opacity, angleDegrees, tiled) && staged.exists()) {
                        val (w, h) = ImageProcessor.readImageDimensions(staged)
                        val dimsChanged = w != page.imageWidth || h != page.imageHeight
                        if (dimsChanged) anyDimsChanged = true
                        stagedSwaps.add(staged to file)
                        updatedPages.add(
                            page.copy(
                                extractedText = if (dimsChanged) "" else page.extractedText,
                                ocrBlocksJson = if (dimsChanged) "" else page.ocrBlocksJson,
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = now
                            )
                        )
                    } else {
                        staged.delete()
                    }
                }
                if (updatedPages.isNotEmpty()) {
                    commitStagedPageMutationsLocked(
                        documentId = documentId,
                        stagedSwaps = stagedSwaps,
                        updatedPages = updatedPages,
                        refreshFts = anyDimsChanged
                    )
                    true
                } else {
                    false
                }
            } finally {
                stagedSwaps.forEach { (staged, _) -> if (staged.exists()) runCatching { staged.delete() } }
            }
        }
    }

    suspend fun applyRestorePhotoToPage(
        documentId: Long,
        pageId: Long,
        strength: Float
    ): Boolean = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val doc = documentDao.getDocumentById(documentId) ?: return@withLock false
            if (!isAuthorized(doc)) return@withLock false
            val page = documentDao.getPageById(pageId) ?: return@withLock false
            val file = File(page.imagePath)
            val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
            try {
                val ok = pageEditEngine.applyRestorePhotoFilter(file, staged, strength)
                if (ok && staged.exists()) {
                    val (w, h) = ImageProcessor.readImageDimensions(staged)
                    val dimsChanged = w != page.imageWidth || h != page.imageHeight
                    commitStagedPageMutationsLocked(
                        documentId = documentId,
                        stagedSwaps = listOf(staged to file),
                        updatedPages = listOf(
                            page.copy(
                                extractedText = if (dimsChanged) "" else page.extractedText,
                                ocrBlocksJson = if (dimsChanged) "" else page.ocrBlocksJson,
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = System.currentTimeMillis()
                            )
                        ),
                        refreshFts = dimsChanged
                    )
                }
                ok
            } finally {
                if (staged.exists()) runCatching { staged.delete() }
            }
        }
    }

    /**
     * ENG-02: Runs document-level OCR across all pages with per-page progress reporting and
     * cooperative coroutine cancellation checks.
     */
    suspend fun runDocumentOcr(
        documentId: Long,
        ocrLanguage: OcrLanguage,
        organizationMode: Boolean,
        onlyMissingPages: Boolean = false,
        onProgress: (DocumentOcrProgress) -> Unit = {}
    ): DocumentOcrRunResult = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId)
            ?: return@withContext DocumentOcrRunResult.Error("Document not found")
        if (!isAuthorized(details.document)) {
            return@withContext DocumentOcrRunResult.Error("Document locked")
        }
        val ordered = details.orderedPages
        if (ordered.isEmpty()) return@withContext DocumentOcrRunResult.Empty

        val perPageBlocks = mutableListOf<List<OcrBlockData>>()
        var pagesWithText = 0
        var lastErrorMessage: String? = null
        val ctx = currentCoroutineContext()

        ordered.forEachIndexed { idx, page ->
            ctx.ensureActive()
            onProgress(DocumentOcrProgress(currentPage = idx + 1, totalPages = ordered.size))
            val shouldRecognize = !onlyMissingPages || page.extractedText.isBlank()
            if (shouldRecognize) {
                when (val ocr = ocrEngine.recognize(page.imagePath, ocrLanguage)) {
                    is OcrResult.Success -> {
                        ctx.ensureActive()
                        documentRepository.savePageOcrText(
                            documentId = documentId,
                            pageId = page.id,
                            extractedText = ocr.text,
                            blocks = ocr.blocks,
                            imageWidth = ocr.imageWidth.takeIf { it > 0 },
                            imageHeight = ocr.imageHeight.takeIf { it > 0 }
                        )
                        if (ocr.text.isNotBlank()) pagesWithText++
                        perPageBlocks.add(ocr.blocks)
                    }
                    OcrResult.Empty -> {
                        perPageBlocks.add(emptyList())
                    }
                    is OcrResult.Error -> {
                        lastErrorMessage = ocr.message
                        perPageBlocks.add(emptyList())
                    }
                }
            } else {
                if (page.extractedText.isNotBlank()) pagesWithText++
                perPageBlocks.add(documentRepository.decodeBlocks(page.ocrBlocksJson))
            }
        }

        ctx.ensureActive()
        val existingTable = documentRepository.decodeTable(details.document.tableJson)
        if (existingTable == null && perPageBlocks.any { it.isNotEmpty() }) {
            val analysis = structureEngine.analyzeMultiPage(perPageBlocks, organizationMode)
            if (analysis.table != null) {
                documentRepository.saveDocumentStructure(
                    documentId = documentId,
                    docType = analysis.documentType,
                    table = analysis.table
                )
            } else if (details.document.parsedDocType() == DocumentType.DOCUMENT && pagesWithText > 0) {
                documentRepository.saveDocumentStructure(
                    documentId = documentId,
                    docType = DocumentType.TEXT,
                    table = null
                )
            }
        }

        when {
            pagesWithText > 0 -> DocumentOcrRunResult.Success(ordered.size, pagesWithText)
            lastErrorMessage != null -> DocumentOcrRunResult.Error(lastErrorMessage)
            else -> DocumentOcrRunResult.Empty
        }
    }

    suspend fun exportDocumentDirect(
        documentId: Long,
        format: ExportFormat,
        ocrLanguage: OcrLanguage,
        organizationMode: Boolean,
        searchablePdf: Boolean = true,
        pdfQuality: PdfQuality = PdfQuality.STANDARD,
        onOcrProgress: (DocumentOcrProgress) -> Unit = {}
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorized(details.document)) return@withContext null

        // Run OCR across ALL pages missing extractedText when converting to Word or Excel,
        // keeping per-page OCR coordinates separate so multi-page tables never collide on Y.
        if (format == ExportFormat.WORD || format == ExportFormat.EXCEL) {
            val ctx = currentCoroutineContext()
            val ordered = details.orderedPages
            val perPageBlocks = mutableListOf<List<OcrBlockData>>()
            ordered.forEachIndexed { idx, page ->
                ctx.ensureActive()
                onOcrProgress(DocumentOcrProgress(currentPage = idx + 1, totalPages = ordered.size))
                if (page.extractedText.isBlank()) {
                    val ocr = ocrEngine.recognize(page.imagePath, ocrLanguage)
                    if (ocr is OcrResult.Success) {
                        ctx.ensureActive()
                        documentRepository.savePageOcrText(
                            documentId = documentId,
                            pageId = page.id,
                            extractedText = ocr.text,
                            blocks = ocr.blocks,
                            imageWidth = ocr.imageWidth.takeIf { it > 0 },
                            imageHeight = ocr.imageHeight.takeIf { it > 0 }
                        )
                        perPageBlocks.add(ocr.blocks)
                    } else {
                        perPageBlocks.add(emptyList())
                    }
                } else {
                    perPageBlocks.add(documentRepository.decodeBlocks(page.ocrBlocksJson))
                }
            }

            ctx.ensureActive()
            // BUG-02: Preserve existing user-edited tableJson rather than overwriting it on export
            val existingTable = documentRepository.decodeTable(details.document.tableJson)
            if (existingTable == null && perPageBlocks.any { it.isNotEmpty() }) {
                val analysis = structureEngine.analyzeMultiPage(perPageBlocks, organizationMode)
                if (analysis.table != null) {
                    documentRepository.saveDocumentStructure(
                        documentId = documentId,
                        docType = analysis.documentType,
                        table = analysis.table
                    )
                }
            }
            // DATA-06 / FAKE-07: Compute single-column fallback table in memory for Excel export
            // without mutating DocumentEntity.tableJson or DocumentType in Room.
            var ephemeralExcelTable: TableData? = null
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
                    ephemeralExcelTable = TableData(headers = listOf("Extracted Content"), rows = rows)
                }
            }
            val latestForExport = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
            val combinedOcrForExport = latestForExport.orderedPages
                .map { it.extractedText.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            val suggestedForExport = SmartNameGenerator.suggestName(
                documentTitle = latestForExport.document.title,
                docType = latestForExport.document.parsedDocType(),
                folderName = latestForExport.folder?.name,
                ocrText = combinedOcrForExport
            )
            return@withContext documentRepository.exportDocument(
                documentId = documentId,
                fileNameBase = suggestedForExport,
                format = format,
                searchablePdf = searchablePdf,
                pdfQuality = pdfQuality,
                overrideTable = ephemeralExcelTable
            )
        }

        val latest = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        val combinedOcr = latest.orderedPages
            .map { it.extractedText.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        val suggested = SmartNameGenerator.suggestName(
            documentTitle = latest.document.title,
            docType = latest.document.parsedDocType(),
            folderName = latest.folder?.name,
            ocrText = combinedOcr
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
        if (!isAuthorized(details.document)) return@withContext null
        val files = details.orderedPages.map { File(it.imagePath) }
        pdfImageExporter.exportPagesAsImages(files, details.document.title)
    }

    suspend fun exportPdfToLongImage(documentId: Long): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorized(details.document)) return@withContext null
        val files = details.orderedPages.map { File(it.imagePath) }
        pdfImageExporter.exportLongImage(files, details.document.title)
    }

    suspend fun preparePdfForPrint(
        documentId: Long,
        quality: PdfQuality = PdfQuality.STANDARD
    ): Pair<File, String>? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorized(details.document)) return@withContext null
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
        storageMutationLock.withLock {
            val source = documentDao.getDocumentWithDetails(sourceDocumentId) ?: return@withLock emptyList()
            if (!isAuthorized(source.document)) return@withLock emptyList()
            val ordered = source.orderedPages
            if (ordered.isEmpty()) return@withLock emptyList()

            val createdIds = mutableListOf<Long>()
            val cleanBase = baseTitle.trim().ifBlank { source.document.title }
            pageGroupsOneBased.forEachIndexed { partIdx, group ->
                val picked = group.mapNotNull { oneBased -> ordered.getOrNull(oneBased - 1) }
                if (picked.isEmpty()) return@forEachIndexed
                val docDir = fileStorageManager.createDocumentDirectory()
                val copiedPayloads = mutableListOf<CopiedPagePayload>()
                try {
                    picked.forEachIndexed { idx, page ->
                        val src = File(page.imagePath)
                        if (src.exists()) {
                            val dest = File(docDir, "split_${partIdx + 1}_${idx + 1}_${System.nanoTime()}.jpg")
                            src.copyTo(dest, overwrite = true)
                            copiedPayloads.add(
                                CopiedPagePayload(
                                    file = dest,
                                    extractedText = page.extractedText,
                                    ocrBlocksJson = page.ocrBlocksJson
                                )
                            )
                        }
                    }
                    if (copiedPayloads.isNotEmpty()) {
                        val newId = createDocumentFromPayloads(
                            docDir = docDir,
                            payloads = copiedPayloads,
                            title = "$cleanBase (Part ${partIdx + 1})",
                            folderId = source.document.folderId,
                            tagsCsv = source.document.tagsCsv,
                            defaultOcrLanguage = defaultOcrLanguage,
                            docType = DocumentType.DOCUMENT,
                            isLocked = source.document.isLocked
                        )
                        if (source.document.isLocked) {
                            appLockSessionManager.markDocumentUnlocked(newId)
                        }
                        createdIds.add(newId)
                    } else {
                        docDir.deleteRecursively()
                    }
                } catch (ce: CancellationException) {
                    docDir.deleteRecursively()
                    throw ce
                } catch (_: Exception) {
                    docDir.deleteRecursively()
                }
            }
            createdIds
        }
    }

    suspend fun removePagesFromDocument(
        documentId: Long,
        pageIdsToRemove: Set<Long>
    ): Boolean = withContext(Dispatchers.IO) {
        if (pageIdsToRemove.isEmpty()) return@withContext false
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock false
            if (!isAuthorized(details.document)) return@withLock false
            val ordered = details.orderedPages
            val remaining = ordered.filter { it.id !in pageIdsToRemove }
            if (remaining.isEmpty() || remaining.size == ordered.size) return@withLock false

            val removedPages = ordered.filter { it.id in pageIdsToRemove }
            val reindexed = remaining.mapIndexed { idx, p -> p.copy(pageOrder = idx) }
            val firstFile = File(reindexed.first().imagePath)
            val now = System.currentTimeMillis()
            val thumbTarget = File(firstFile.parentFile ?: fileStorageManager.documentsRoot(), "thumb_$now.jpg")
            val thumbOk = imageProcessor.createDownsampledThumbnail(firstFile, thumbTarget)

            database.withTransaction {
                removedPages.forEach { removed ->
                    documentDao.deletePageById(removed.id)
                }
                documentDao.updatePages(reindexed)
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
            }
            removedPages.forEach { fileStorageManager.deleteFileQuietly(it.imagePath) }
            if (thumbOk) fileStorageManager.deleteFileQuietly(details.document.thumbnailPath)
            fileStorageManager.deleteFileQuietly(details.document.pdfPath)
            true
        }
    }

    suspend fun rotateDocumentPages(
        documentId: Long,
        selectedPageIds: Set<Long>,
        degrees: Int
    ): Boolean = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock false
            if (!isAuthorized(details.document)) return@withLock false
            val targets = if (selectedPageIds.isEmpty()) {
                details.orderedPages
            } else {
                details.orderedPages.filter { it.id in selectedPageIds }
            }
            if (targets.isEmpty()) return@withLock false
            val now = System.currentTimeMillis()
            val stagedSwaps = mutableListOf<Pair<File, File>>()
            val updatedPages = mutableListOf<PageEntity>()
            try {
                targets.forEach { page ->
                    val file = File(page.imagePath)
                    val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
                    if (pdfToolsEngine.rotateFileByDegrees(file, staged, degrees) && staged.exists()) {
                        val (w, h) = ImageProcessor.readImageDimensions(staged)
                        val normalizedRot = ((page.rotationDegrees + degrees) % 360 + 360) % 360
                        stagedSwaps.add(staged to file)
                        updatedPages.add(
                            page.copy(
                                rotationDegrees = normalizedRot,
                                extractedText = "",
                                ocrBlocksJson = "",
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = now
                            )
                        )
                    } else {
                        staged.delete()
                    }
                }
                if (updatedPages.isNotEmpty()) {
                    commitStagedPageMutationsLocked(
                        documentId = documentId,
                        stagedSwaps = stagedSwaps,
                        updatedPages = updatedPages,
                        refreshFts = true
                    )
                    true
                } else {
                    false
                }
            } finally {
                stagedSwaps.forEach { (staged, _) -> if (staged.exists()) runCatching { staged.delete() } }
            }
        }
    }

    /**
     * DATA-02 & NEW-02: Idempotent, failure-honest page numbering.
     * Refuses to stack duplicate pills when [DocumentEntity.hasPageNumbers] is already set
     * unless [forceRestamp] is explicitly requested, and returns [PageNumberResult.PartialFailure]
     * whenever any page fails to stamp.
     */
    suspend fun applyPageNumbersToDocument(
        documentId: Long,
        position: PageNumberPosition,
        style: PageNumberStyle,
        forceRestamp: Boolean = false
    ): PageNumberResult = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock PageNumberResult.Failed
            if (!isAuthorized(details.document)) return@withLock PageNumberResult.Failed
            if (details.document.hasPageNumbers && !forceRestamp) {
                return@withLock PageNumberResult.AlreadyNumbered
            }
            val ordered = details.orderedPages
            if (ordered.isEmpty()) return@withLock PageNumberResult.Failed
            val now = System.currentTimeMillis()
            val stagedSwaps = mutableListOf<Pair<File, File>>()
            val updatedPages = mutableListOf<PageEntity>()
            val failedPagesOneBased = mutableListOf<Int>()
            var anyDimsChanged = false
            try {
                ordered.forEachIndexed { idx, page ->
                    val file = File(page.imagePath)
                    val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
                    val label = PdfToolsEngine.formatPageNumberLabel(idx + 1, ordered.size, style)
                    if (file.exists() && pdfToolsEngine.applyPageNumberStamp(file, staged, label, position) && staged.exists()) {
                        val (w, h) = ImageProcessor.readImageDimensions(staged)
                        val dimsChanged = w != page.imageWidth || h != page.imageHeight
                        if (dimsChanged) anyDimsChanged = true
                        stagedSwaps.add(staged to file)
                        updatedPages.add(
                            page.copy(
                                extractedText = if (dimsChanged) "" else page.extractedText,
                                ocrBlocksJson = if (dimsChanged) "" else page.ocrBlocksJson,
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = now
                            )
                        )
                    } else {
                        staged.delete()
                        failedPagesOneBased.add(idx + 1)
                    }
                }
                if (updatedPages.isEmpty()) {
                    return@withLock PageNumberResult.Failed
                }
                commitStagedPageMutationsLocked(
                    documentId = documentId,
                    stagedSwaps = stagedSwaps,
                    updatedPages = updatedPages,
                    refreshFts = anyDimsChanged,
                    markHasPageNumbers = failedPagesOneBased.isEmpty()
                )
                if (failedPagesOneBased.isNotEmpty()) {
                    PageNumberResult.PartialFailure(
                        stampedCount = updatedPages.size,
                        failedCount = failedPagesOneBased.size,
                        failedPagesOneBased = failedPagesOneBased.toList()
                    )
                } else {
                    PageNumberResult.Success(stampedCount = updatedPages.size)
                }
            } finally {
                stagedSwaps.forEach { (staged, _) -> if (staged.exists()) runCatching { staged.delete() } }
            }
        }
    }

    suspend fun applyGrayscaleToDocument(documentId: Long): Boolean = withContext(Dispatchers.IO) {
        storageMutationLock.withLock {
            val details = documentDao.getDocumentWithDetails(documentId) ?: return@withLock false
            if (!isAuthorized(details.document) || details.orderedPages.isEmpty()) return@withLock false
            val now = System.currentTimeMillis()
            val stagedSwaps = mutableListOf<Pair<File, File>>()
            val updatedPages = mutableListOf<PageEntity>()
            var anyDimsChanged = false
            try {
                details.orderedPages.forEach { page ->
                    val file = File(page.imagePath)
                    val staged = File(file.parentFile, "${file.name}.staged_${UUID.randomUUID()}.tmp")
                    if (pdfToolsEngine.applyGrayscaleDocumentFilter(file, staged) && staged.exists()) {
                        val (w, h) = ImageProcessor.readImageDimensions(staged)
                        val dimsChanged = w != page.imageWidth || h != page.imageHeight
                        if (dimsChanged) anyDimsChanged = true
                        stagedSwaps.add(staged to file)
                        updatedPages.add(
                            page.copy(
                                extractedText = if (dimsChanged) "" else page.extractedText,
                                ocrBlocksJson = if (dimsChanged) "" else page.ocrBlocksJson,
                                imageWidth = w,
                                imageHeight = h,
                                updatedAt = now
                            )
                        )
                    } else {
                        staged.delete()
                    }
                }
                if (updatedPages.isNotEmpty()) {
                    commitStagedPageMutationsLocked(
                        documentId = documentId,
                        stagedSwaps = stagedSwaps,
                        updatedPages = updatedPages,
                        refreshFts = anyDimsChanged
                    )
                    true
                } else {
                    false
                }
            } finally {
                stagedSwaps.forEach { (staged, _) -> if (staged.exists()) runCatching { staged.delete() } }
            }
        }
    }

    suspend fun exportPdfToText(
        documentId: Long,
        ocrLanguage: OcrLanguage,
        onOcrProgress: (DocumentOcrProgress) -> Unit = {}
    ): ExportFileResult? = withContext(Dispatchers.IO) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return@withContext null
        if (!isAuthorized(details.document)) return@withContext null
        val ctx = currentCoroutineContext()
        val ordered = details.orderedPages
        ordered.forEachIndexed { idx, page ->
            ctx.ensureActive()
            onOcrProgress(DocumentOcrProgress(currentPage = idx + 1, totalPages = ordered.size))
            if (page.extractedText.isBlank()) {
                val ocr = ocrEngine.recognize(page.imagePath, ocrLanguage)
                if (ocr is OcrResult.Success) {
                    ctx.ensureActive()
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
        ctx.ensureActive()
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
        if (!isAuthorized(details.document)) return@withContext null
        val ordered = details.orderedPages
        val totalBytes = ordered.sumOf { p ->
            val f = File(p.imagePath)
            if (f.exists()) f.length() else 0L
        }
        val first = ordered.firstOrNull()
        val (w, h) = if (first != null && first.imageWidth > 0 && first.imageHeight > 0) {
            first.imageWidth to first.imageHeight
        } else if (first != null) {
            ImageProcessor.readImageDimensions(File(first.imagePath))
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
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val processed = mutableListOf<File>()
            try {
                imageFiles.forEachIndexed { idx, src ->
                    val dest = File(docDir, "${if (isSlides) "slide" else "board"}_${idx + 1}_${System.nanoTime()}.jpg")
                    if (pdfToolsEngine.applyWhiteboardGlareFilter(src, dest, isSlides = isSlides)) {
                        processed.add(dest)
                    } else if (src.exists()) {
                        src.copyTo(dest, overwrite = true)
                        processed.add(dest)
                    }
                }
                if (processed.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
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
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        }
    }

    suspend fun importQuestionSetFiles(
        imageFiles: List<File>,
        defaultOcrLanguage: OcrLanguage,
        targetFolderId: Long? = null
    ): Long? = withContext(Dispatchers.IO) {
        if (imageFiles.isEmpty()) return@withContext null
        val docId = storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val copied = mutableListOf<File>()
            try {
                imageFiles.forEachIndexed { idx, src ->
                    val dest = File(docDir, "qset_${idx + 1}_${System.nanoTime()}.jpg")
                    if (src.exists()) {
                        src.copyTo(dest, overwrite = true)
                        copied.add(dest)
                    }
                }
                if (copied.isEmpty()) {
                    docDir.deleteRecursively()
                    return@withLock null
                }
                createDocumentFromPageFiles(
                    docDir = docDir,
                    pageFiles = copied,
                    title = "Question Set ${formatTimestampShort(System.currentTimeMillis())}",
                    folderId = targetFolderId,
                    tagsCsv = "Question Set",
                    defaultOcrLanguage = defaultOcrLanguage,
                    docType = DocumentType.TEXT
                )
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
        } ?: return@withContext null

        // Best-effort post-commit OCR; never deletes committed docDir if OCR fails
        try {
            val details = documentDao.getDocumentWithDetails(docId)
            details?.orderedPages?.forEach { page ->
                currentCoroutineContext().ensureActive()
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
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Keep committed Question Set document intact; user can re-run OCR in Viewer.
        }
        docId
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
        storageMutationLock.withLock {
            val docDir = fileStorageManager.createDocumentDirectory()
            val outFiles = mutableListOf<File>()
            val now = System.currentTimeMillis()
            val stampLabel = SimpleDateFormat("dd MMM yyyy  HH:mm", Locale.getDefault()).format(Date(now))
            try {
                imageFiles.forEachIndexed { idx, src ->
                    if (!src.exists()) return@forEachIndexed
                    if (bookSplit) {
                        val left = File(docDir, "book_${idx + 1}_L_${UUID.randomUUID()}.jpg")
                        val right = File(docDir, "book_${idx + 1}_R_${UUID.randomUUID()}.jpg")
                        if (pageEditEngine.splitBookSpread(src, left, right)) {
                            outFiles.add(left)
                            outFiles.add(right)
                        } else {
                            val copy = File(docDir, "page_${idx + 1}_${UUID.randomUUID()}.jpg")
                            src.copyTo(copy, overwrite = true)
                            outFiles.add(copy)
                        }
                    } else {
                        val dest = File(docDir, "page_${idx + 1}_${UUID.randomUUID()}.jpg")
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
                    return@withLock null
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
            } catch (ce: CancellationException) {
                docDir.deleteRecursively()
                throw ce
            } catch (_: Exception) {
                docDir.deleteRecursively()
                null
            }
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
    ): Long = createDocumentFromPayloads(
        docDir = docDir,
        payloads = pageFiles.map { CopiedPagePayload(file = it) },
        title = title,
        folderId = folderId,
        tagsCsv = tagsCsv,
        defaultOcrLanguage = defaultOcrLanguage,
        docType = docType
    )

    private suspend fun createDocumentFromPayloads(
        docDir: File,
        payloads: List<CopiedPagePayload>,
        title: String,
        folderId: Long?,
        tagsCsv: String,
        defaultOcrLanguage: OcrLanguage,
        docType: DocumentType,
        isLocked: Boolean = false
    ): Long {
        val now = System.currentTimeMillis()
        val thumbFile = File(docDir, "thumb_$now.jpg")
        val thumbOk = imageProcessor.createDownsampledThumbnail(payloads.first().file, thumbFile)
        val dimensions = payloads.map { ImageProcessor.readImageDimensions(it.file) }

        return database.withTransaction {
            val documentId = documentDao.insertDocument(
                DocumentEntity(
                    title = title,
                    folderId = folderId,
                    tagsCsv = tagsCsv,
                    pageCount = payloads.size,
                    thumbnailPath = if (thumbOk) thumbFile.absolutePath else null,
                    pdfPath = null,
                    pdfDirty = true,
                    ocrLanguage = defaultOcrLanguage.storageKey,
                    docType = docType.storageKey,
                    isLocked = isLocked,
                    createdAt = now,
                    updatedAt = now
                )
            )
            val pageEntities = payloads.mapIndexed { idx, payload ->
                val (w, h) = dimensions[idx]
                PageEntity(
                    documentId = documentId,
                    pageOrder = idx,
                    imagePath = payload.file.absolutePath,
                    rotationDegrees = 0,
                    extractedText = payload.extractedText,
                    ocrBlocksJson = payload.ocrBlocksJson,
                    imageWidth = w,
                    imageHeight = h,
                    updatedAt = now
                )
            }
            documentDao.insertPages(pageEntities)
            documentDao.refreshFtsIndex(documentId)
            documentId
        }
    }

    /**
     * DATA-01 & DATA-03: Crash-safe staged commit. Caller MUST already hold [storageMutationLock].
     * Order:
     * 1. Keep staged files on disk and commit Room transaction FIRST (marking pdfDirty = true,
     *    clearing pdfPath, updating page dimensions/OCR/flags, and refreshing FTS if needed).
     * 2. Atomically swap staged files into their canonical paths.
     * 3. Generate and persist the refreshed thumbnail from the committed first page.
     * 4. Delete superseded old thumbnail and cached PDF.
     */
    private suspend fun commitStagedPageMutationsLocked(
        documentId: Long,
        stagedSwaps: List<Pair<File, File>>,
        updatedPages: List<PageEntity>,
        refreshFts: Boolean,
        clearTableJson: Boolean = false,
        markHasPageNumbers: Boolean? = null
    ) {
        val details = documentDao.getDocumentWithDetails(documentId) ?: return
        val now = System.currentTimeMillis()
        val oldThumbPath = details.document.thumbnailPath
        val oldPdfPath = details.document.pdfPath

        // 1. Commit Room metadata & invalidation flags FIRST while staged files remain intact.
        val updatedDocBase = details.document.copy(
            tableJson = if (clearTableJson) null else details.document.tableJson,
            hasPageNumbers = markHasPageNumbers ?: details.document.hasPageNumbers,
            pdfPath = null,
            pdfDirty = true,
            updatedAt = now
        )
        database.withTransaction {
            documentDao.updatePages(updatedPages)
            documentDao.updateDocument(updatedDocBase)
            if (refreshFts) {
                documentDao.refreshFtsIndex(documentId)
            }
        }

        // 2. Atomically swap staged files into place.
        stagedSwaps.forEach { (staged, dest) ->
            if (staged.exists()) {
                ImageProcessor.replaceFileAtomically(staged, dest)
            }
        }

        // 3. Refresh thumbnail from the committed first page and persist thumbnailPath.
        val firstPage = details.orderedPages.firstOrNull()
        val thumbSource = firstPage?.let { File(it.imagePath) }?.takeIf { it.exists() }
        val thumbDir = thumbSource?.parentFile ?: fileStorageManager.documentsRoot()
        val newThumbFile = File(thumbDir, "thumb_$now.jpg")
        val thumbOk = thumbSource != null && imageProcessor.createDownsampledThumbnail(thumbSource, newThumbFile)
        if (thumbOk) {
            documentDao.updateDocument(
                updatedDocBase.copy(
                    thumbnailPath = newThumbFile.absolutePath,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

        // 4. Clean up superseded thumbnail and cached PDF.
        val pagePaths = details.orderedPages.map { it.imagePath }.toSet()
        if (thumbOk && oldThumbPath != null && oldThumbPath != newThumbFile.absolutePath && oldThumbPath !in pagePaths) {
            fileStorageManager.deleteFileQuietly(oldThumbPath)
        }
        fileStorageManager.deleteFileQuietly(oldPdfPath)
    }

    private fun formatTimestampShort(timestamp: Long): String =
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(timestamp))
}
