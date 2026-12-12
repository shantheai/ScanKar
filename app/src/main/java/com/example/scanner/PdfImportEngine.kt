package com.example.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class PdfImportResult(
    val displayTitle: String?,
    val renderedPageFiles: List<File>
)

/**
 * Renders user-selected PDF files locally using Android's native [PdfRenderer] into crisp JPEG pages.
 * Uses Storage Access Framework URIs so zero storage permissions are needed.
 */
@Singleton
class PdfImportEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun renderPdfFileToPages(
        pdfFile: File,
        targetDir: File,
        maxPages: Int = MAX_IMPORT_PAGES
    ): PdfImportResult {
        targetDir.mkdirs()
        val displayTitle = pdfFile.name.removeSuffix(".pdf").removeSuffix(".PDF")
        if (!pdfFile.exists() || !pdfFile.canRead()) {
            return PdfImportResult(displayTitle, emptyList())
        }
        val pfd = try {
            android.os.ParcelFileDescriptor.open(pdfFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (_: Exception) {
            null
        } ?: return PdfImportResult(displayTitle, emptyList())
        return renderFromDescriptor(pfd, displayTitle, targetDir, maxPages)
    }

    fun renderPdfUriToPages(
        pdfUri: Uri,
        targetDir: File,
        maxPages: Int = MAX_IMPORT_PAGES
    ): PdfImportResult {
        targetDir.mkdirs()
        val displayTitle = queryDisplayName(pdfUri)?.removeSuffix(".pdf")?.removeSuffix(".PDF")
        val pfd = try {
            context.contentResolver.openFileDescriptor(pdfUri, "r")
        } catch (_: Exception) {
            null
        } ?: return PdfImportResult(displayTitle, emptyList())
        return renderFromDescriptor(pfd, displayTitle, targetDir, maxPages)
    }

    private fun renderFromDescriptor(
        pfd: android.os.ParcelFileDescriptor,
        displayTitle: String?,
        targetDir: File,
        maxPages: Int
    ): PdfImportResult {
        val renderedFiles = mutableListOf<File>()
        pfd.use { descriptor ->
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (_: Exception) {
                return PdfImportResult(displayTitle, emptyList())
            }

            renderer.use { pdf ->
                val count = pdf.pageCount.coerceAtMost(maxPages.coerceAtLeast(1))
                for (index in 0 until count) {
                    val page = pdf.openPage(index)
                    try {
                        val srcW = page.width.coerceAtLeast(1)
                        val srcH = page.height.coerceAtLeast(1)
                        val scale = minOf(
                            MAX_RENDER_DIM_PX.toFloat() / maxOf(srcW, srcH).toFloat(),
                            2.2f
                        ).coerceAtLeast(1.0f)
                        val targetW = (srcW * scale).toInt().coerceIn(300, MAX_RENDER_DIM_PX)
                        val targetH = (srcH * scale).toInt().coerceIn(300, MAX_RENDER_DIM_PX)

                        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        try {
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val outFile = File(targetDir, "pdf_page_${index + 1}_${System.currentTimeMillis()}.jpg")
                            FileOutputStream(outFile).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, IMPORT_JPEG_QUALITY, out)
                            }
                            renderedFiles.add(outFile)
                        } finally {
                            bitmap.recycle()
                        }
                    } finally {
                        page.close()
                    }
                }
            }
        }
        return PdfImportResult(displayTitle = displayTitle, renderedPageFiles = renderedFiles)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_IMPORT_PAGES = 30
        private const val MAX_RENDER_DIM_PX = 1800
        private const val IMPORT_JPEG_QUALITY = 90
    }
}
