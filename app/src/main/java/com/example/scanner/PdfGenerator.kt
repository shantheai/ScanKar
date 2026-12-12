package com.example.scanner

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.model.OcrBlockData
import com.example.data.model.PdfQuality
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class PdfPageInput(
    val imageFile: File,
    val ocrBlocks: List<OcrBlockData> = emptyList(),
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0
)

data class PdfBuildOptions(
    val searchable: Boolean = true,
    val quality: PdfQuality = PdfQuality.STANDARD
)

data class ExportFileResult(
    val fileName: String,
    val mimeType: String,
    val shareUri: Uri,
    val savedToDownloads: Boolean
)

/**
 * Backward-compatible alias for PDF-specific exports.
 */
typealias PdfExportResult = ExportFileResult

/**
 * Generates watermark-free multi-page PDFs locally via [android.graphics.pdf.PdfDocument],
 * optionally drawing a transparent searchable OCR text layer mapped to page bounding boxes,
 * and saves exported files directly to Downloads/ScanKaro without requiring storage permissions.
 */
@Singleton
class PdfGenerator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageProcessor: ImageProcessor
) {

    fun generatePdfFromImages(
        pageImageFiles: List<File>,
        outputPdfFile: File
    ): Boolean {
        return generatePdfFromPages(
            pages = pageImageFiles.map { PdfPageInput(imageFile = it) },
            outputPdfFile = outputPdfFile,
            options = PdfBuildOptions(searchable = false, quality = PdfQuality.STANDARD)
        )
    }

    /**
     * Generates a watermark-free PDF from [pages], optionally embedding an invisible selectable/
     * searchable OCR text layer aligned to each block's bounding box.
     */
    fun generatePdfFromPages(
        pages: List<PdfPageInput>,
        outputPdfFile: File,
        options: PdfBuildOptions = PdfBuildOptions()
    ): Boolean {
        val validPages = pages.filter { it.imageFile.exists() && it.imageFile.length() > 0L }
        if (validPages.isEmpty()) return false

        val pdfDocument = PdfDocument()
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val invisibleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            alpha = 0
        }
        val maxPx = (PDF_RENDER_MAX_PX * options.quality.scaleFactor).toInt()
        var addedPages = 0

        try {
            validPages.forEachIndexed { index, pageInput ->
                val bitmap = imageProcessor.decodeSampledBitmap(
                    file = pageInput.imageFile,
                    reqWidth = maxPx,
                    reqHeight = maxPx
                ) ?: return@forEachIndexed

                try {
                    val isLandscape = bitmap.width > bitmap.height
                    val pageWidth = if (isLandscape) A4_HEIGHT_PT else A4_WIDTH_PT
                    val pageHeight = if (isLandscape) A4_WIDTH_PT else A4_HEIGHT_PT

                    val pageInfo = PdfDocument.PageInfo.Builder(
                        pageWidth,
                        pageHeight,
                        index + 1
                    ).create()
                    val page = pdfDocument.startPage(pageInfo)

                    val scale = minOf(
                        pageWidth.toFloat() / bitmap.width.toFloat(),
                        pageHeight.toFloat() / bitmap.height.toFloat()
                    )
                    val drawWidth = (bitmap.width * scale).toInt()
                    val drawHeight = (bitmap.height * scale).toInt()
                    val left = (pageWidth - drawWidth) / 2
                    val top = (pageHeight - drawHeight) / 2
                    val destRect = Rect(left, top, left + drawWidth, top + drawHeight)

                    // Draw invisible searchable OCR text layer mapped to original image coordinates
                    if (options.searchable && pageInput.ocrBlocks.isNotEmpty()) {
                        val refW = (if (pageInput.sourceWidth > 0) pageInput.sourceWidth else bitmap.width).toFloat()
                        val refH = (if (pageInput.sourceHeight > 0) pageInput.sourceHeight else bitmap.height).toFloat()
                        val scaleX = drawWidth.toFloat() / refW.coerceAtLeast(1f)
                        val scaleY = drawHeight.toFloat() / refH.coerceAtLeast(1f)

                        pageInput.ocrBlocks.forEach { block ->
                            val cleanText = block.text.trim()
                            if (cleanText.isNotEmpty()) {
                                val box = block.box
                                if (box != null) {
                                    val x = left + box.left * scaleX
                                    val y = top + box.bottom * scaleY
                                    val targetH = (box.height * scaleY).coerceIn(6f, 28f)
                                    invisibleTextPaint.textSize = targetH
                                    page.canvas.drawText(cleanText, x, y, invisibleTextPaint)
                                } else {
                                    invisibleTextPaint.textSize = 10f
                                    page.canvas.drawText(cleanText, left + 12f, top + 20f, invisibleTextPaint)
                                }
                            }
                        }
                    }

                    page.canvas.drawBitmap(bitmap, null, destRect, bitmapPaint)
                    pdfDocument.finishPage(page)
                    addedPages++
                } finally {
                    bitmap.recycle()
                }
            }

            if (addedPages == 0) return false

            outputPdfFile.parentFile?.mkdirs()
            val tempPdf = File(outputPdfFile.parentFile, "${outputPdfFile.name}.tmp")
            FileOutputStream(tempPdf).use { out ->
                pdfDocument.writeTo(out)
            }
            if (outputPdfFile.exists()) {
                outputPdfFile.delete()
            }
            if (!tempPdf.renameTo(outputPdfFile)) {
                tempPdf.copyTo(outputPdfFile, overwrite = true)
                tempPdf.delete()
            }
            return true
        } catch (_: Exception) {
            return false
        } finally {
            pdfDocument.close()
        }
    }

    fun exportPdfToDownloads(
        sourcePdfFile: File,
        documentTitle: String
    ): ExportFileResult? {
        val base = SmartNameGenerator.sanitizeFileName(documentTitle)
        val fileName = if (base.endsWith(".pdf", ignoreCase = true)) base else "$base.pdf"
        return saveFileToDownloads(
            sourceFile = sourcePdfFile,
            displayName = fileName,
            mimeType = MIME_PDF
        )
    }

    /**
     * Saves any exported file (PDF, XLSX, DOCX, TXT) into public Downloads/ScanKaro on Android 10+
     * via zero-permission [MediaStore.Downloads], or app-private exports with FileProvider on API 23-28.
     */
    fun saveFileToDownloads(
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): ExportFileResult? {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return null
        val safeName = SmartNameGenerator.sanitizeFileNameWithExtension(displayName)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ScanKaro")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val itemUri = resolver.insert(collection, values)
            if (itemUri != null) {
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                    return ExportFileResult(
                        fileName = safeName,
                        mimeType = mimeType,
                        shareUri = itemUri,
                        savedToDownloads = true
                    )
                } catch (_: Exception) {
                    resolver.delete(itemUri, null, null)
                }
            }
        }

        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val exportsDir = File(baseDir, "exports").apply { mkdirs() }
        val exportedFile = File(exportsDir, safeName)
        return try {
            sourceFile.copyTo(exportedFile, overwrite = true)
            val providerUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                exportedFile
            )
            ExportFileResult(
                fileName = safeName,
                mimeType = mimeType,
                shareUri = providerUri,
                savedToDownloads = false
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MIME_PDF = "application/pdf"
        const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val MIME_TXT = "text/plain"

        private const val A4_WIDTH_PT = 595
        private const val A4_HEIGHT_PT = 842
        private const val PDF_RENDER_MAX_PX = 1800

        fun sanitizeFileName(raw: String): String = SmartNameGenerator.sanitizeFileName(raw)
    }
}
