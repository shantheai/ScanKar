package com.example.scanner

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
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
 * optionally drawing a near-transparent searchable OCR text layer (alpha=1 so Skia preserves
 * glyphs in the PDF stream) underneath the page bitmap, and saves exported files directly to
 * Downloads/ScanKaro without requiring storage permissions.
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
     * Generates a watermark-free PDF from [pages], optionally embedding a selectable/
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
        // Alpha = 1 prevents Skia's PDF backend from culling alpha-0 text ops while remaining
        // completely invisible underneath the opaque page bitmap drawn immediately afterward.
        val searchableTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(1, 0, 0, 0)
        }
        val maxPx = (PDF_RENDER_MAX_PX * options.quality.scaleFactor).toInt().coerceAtLeast(600)
        var addedPages = 0

        try {
            validPages.forEachIndexed { index, pageInput ->
                val rawBitmap = imageProcessor.decodeSampledBitmap(
                    file = pageInput.imageFile,
                    reqWidth = maxPx,
                    reqHeight = maxPx
                ) ?: return@forEachIndexed

                val bitmap = preparePageBitmapForQuality(rawBitmap, options.quality)
                if (bitmap !== rawBitmap) {
                    rawBitmap.recycle()
                }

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
                    val drawWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
                    val drawHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)
                    val left = (pageWidth - drawWidth) / 2
                    val top = (pageHeight - drawHeight) / 2
                    val destRect = Rect(left, top, left + drawWidth, top + drawHeight)

                    // Draw searchable OCR text layer BEFORE opaque bitmap so glyphs are retained
                    // in the PDF stream without altering visual output.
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
                                    searchableTextPaint.textSize = targetH
                                    page.canvas.drawText(cleanText, x, y, searchableTextPaint)
                                } else {
                                    searchableTextPaint.textSize = 10f
                                    page.canvas.drawText(cleanText, left + 12f, top + 20f, searchableTextPaint)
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
            val tempPdf = File(outputPdfFile.parentFile, "${outputPdfFile.name}.${System.nanoTime()}.tmp")
            FileOutputStream(tempPdf).use { out ->
                pdfDocument.writeTo(out)
                out.flush()
            }
            if (tempPdf.length() <= 0L) {
                tempPdf.delete()
                return false
            }
            return ImageProcessor.replaceFileAtomically(tempPdf, outputPdfFile)
        } catch (_: OutOfMemoryError) {
            return false
        } catch (_: Exception) {
            return false
        } finally {
            pdfDocument.close()
        }
    }

    /**
     * Re-encodes lower quality tiers through JPEG before PDF embedding so Small/Standard PDFs
     * honor [PdfQuality.jpegQuality] while keeping High quality crisp.
     */
    private fun preparePageBitmapForQuality(source: Bitmap, quality: PdfQuality): Bitmap {
        if (quality == PdfQuality.HIGH) return source
        return try {
            val baos = ByteArrayOutputStream()
            if (!source.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, baos)) {
                return source
            }
            val bytes = baos.toByteArray()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: source
        } catch (_: OutOfMemoryError) {
            source
        } catch (_: Exception) {
            source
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
     * Saves any exported file (PDF, XLSX, DOCX, TXT, PPTX) into public Downloads/ScanKaro on
     * Android 10+ via zero-permission [MediaStore.Downloads], or app-private cache/exports with
     * FileProvider on API 23-28.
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
                    val outStream = resolver.openOutputStream(itemUri)
                        ?: throw IOException("Unable to open MediaStore Downloads output stream")
                    outStream.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                        out.flush()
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
                    runCatching { resolver.delete(itemUri, null, null) }
                }
            }
        }

        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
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
