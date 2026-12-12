package com.example.scanner

import android.content.ContentValues
import android.content.Context
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class PdfExportResult(
    val fileName: String,
    val shareUri: Uri,
    val savedToDownloads: Boolean
)

/**
 * Generates multi-page PDFs locally using [android.graphics.pdf.PdfDocument] when pages
 * have been edited (rotated, deleted, reordered), and exports PDFs to Downloads without
 * requiring storage permissions.
 */
@Singleton
class PdfGenerator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageProcessor: ImageProcessor
) {

    /**
     * Rebuilds a clean watermark-free multi-page PDF at [outputPdfFile] from [pageImageFiles].
     */
    fun generatePdfFromImages(
        pageImageFiles: List<File>,
        outputPdfFile: File
    ): Boolean {
        val validPages = pageImageFiles.filter { it.exists() && it.length() > 0L }
        if (validPages.isEmpty()) return false

        val pdfDocument = PdfDocument()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        var addedPages = 0

        try {
            validPages.forEachIndexed { index, pageFile ->
                val bitmap = imageProcessor.decodeSampledBitmap(
                    file = pageFile,
                    reqWidth = PDF_RENDER_MAX_PX,
                    reqHeight = PDF_RENDER_MAX_PX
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

                    page.canvas.drawBitmap(bitmap, null, destRect, paint)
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

    /**
     * Exports [sourcePdfFile] into the public Downloads/ScanKar folder on Android 10+ using
     * zero-permission [MediaStore.Downloads], or into app-private external exports on API 23-28.
     */
    fun exportPdfToDownloads(
        sourcePdfFile: File,
        documentTitle: String
    ): PdfExportResult? {
        if (!sourcePdfFile.exists()) return null
        val sanitizedTitle = sanitizeFileName(documentTitle)
        val fileName = "${sanitizedTitle}_${System.currentTimeMillis() % 100000}.pdf"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ScanKar")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val itemUri = resolver.insert(collection, values)
            if (itemUri != null) {
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(sourcePdfFile).use { input ->
                            input.copyTo(out)
                        }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                    return PdfExportResult(
                        fileName = fileName,
                        shareUri = itemUri,
                        savedToDownloads = true
                    )
                } catch (_: Exception) {
                    resolver.delete(itemUri, null, null)
                }
            }
        }

        // Zero-permission fallback for API 23-28: copy into app-private external exports directory
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val exportsDir = File(baseDir, "exports").apply { mkdirs() }
        val exportedFile = File(exportsDir, fileName)
        return try {
            sourcePdfFile.copyTo(exportedFile, overwrite = true)
            val providerUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                exportedFile
            )
            PdfExportResult(
                fileName = fileName,
                shareUri = providerUri,
                savedToDownloads = false
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        // Standard A4 dimensions at 72 DPI (PDF points)
        private const val A4_WIDTH_PT = 595
        private const val A4_HEIGHT_PT = 842
        private const val PDF_RENDER_MAX_PX = 1800

        fun sanitizeFileName(raw: String): String {
            val cleaned = raw.trim()
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .replace(Regex("\\s+"), "_")
                .take(48)
            return if (cleaned.isBlank()) "ScanKar_Document" else cleaned
        }
    }
}
