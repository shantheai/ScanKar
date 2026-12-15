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
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

data class PdfImportResult(
    val displayTitle: String?,
    val renderedPageFiles: List<File>,
    val totalSourcePages: Int = renderedPageFiles.size,
    val truncated: Boolean = false,
    val failedPagesOneBased: List<Int> = emptyList()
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
        val displayTitle = stripPdfExtension(pdfFile.name)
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
        val displayTitle = queryDisplayName(pdfUri)?.let { stripPdfExtension(it) }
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
        val failedPagesOneBased = mutableListOf<Int>()
        var totalSourcePages = 0
        var truncated = false

        pfd.use { descriptor ->
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (_: Exception) {
                return PdfImportResult(displayTitle, emptyList())
            }

            renderer.use { pdf ->
                totalSourcePages = pdf.pageCount.coerceAtLeast(0)
                val limit = maxPages.coerceAtLeast(1)
                val count = totalSourcePages.coerceAtMost(limit)
                truncated = totalSourcePages > count
                for (index in 0 until count) {
                    val oneBased = index + 1
                    val page = try {
                        pdf.openPage(index)
                    } catch (_: Exception) {
                        failedPagesOneBased.add(oneBased)
                        continue
                    }
                    try {
                        val (targetW, targetH) = computeRenderSize(page.width, page.height)
                        val bitmap = try {
                            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        } catch (_: OutOfMemoryError) {
                            null
                        }
                        if (bitmap == null) {
                            failedPagesOneBased.add(oneBased)
                            continue
                        }

                        try {
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val outFile = File(targetDir, "pdf_page_${oneBased}_${UUID.randomUUID()}.jpg")
                            val saved = ImageProcessor.writeBitmapAtomically(
                                bitmap = bitmap,
                                targetFile = outFile,
                                quality = IMPORT_JPEG_QUALITY
                            )
                            if (saved && outFile.exists() && outFile.length() > 0L) {
                                renderedFiles.add(outFile)
                            } else {
                                outFile.delete()
                                failedPagesOneBased.add(oneBased)
                            }
                        } catch (_: OutOfMemoryError) {
                            failedPagesOneBased.add(oneBased)
                        } catch (_: Exception) {
                            failedPagesOneBased.add(oneBased)
                        } finally {
                            bitmap.recycle()
                        }
                    } finally {
                        page.close()
                    }
                }
            }
        }
        return PdfImportResult(
            displayTitle = displayTitle,
            renderedPageFiles = renderedFiles,
            totalSourcePages = totalSourcePages,
            truncated = truncated,
            failedPagesOneBased = failedPagesOneBased
        )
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
        // BUG-01: Support up to 100 pages per imported PDF with explicit truncation warning.
        const val MAX_IMPORT_PAGES = 100
        private const val MAX_RENDER_DIM_PX = 1800
        private const val IMPORT_JPEG_QUALITY = 90
        private val PDF_EXTENSION_REGEX = Regex("(?i)\\.pdf$")

        internal fun stripPdfExtension(name: String): String =
            name.trim().replace(PDF_EXTENSION_REGEX, "")

        /**
         * BUG-19: Scales oversized PDF pages proportionally so the longest edge never exceeds
         * [MAX_RENDER_DIM_PX] without upscaling small pages above 1.0x or distorting aspect ratios.
         */
        internal fun computeRenderSize(pageWidth: Int, pageHeight: Int): Pair<Int, Int> {
            val srcW = pageWidth.coerceAtLeast(1)
            val srcH = pageHeight.coerceAtLeast(1)
            val scale = minOf(
                MAX_RENDER_DIM_PX.toFloat() / maxOf(srcW, srcH).toFloat(),
                1.0f
            )
            val targetW = (srcW * scale).roundToInt().coerceIn(1, MAX_RENDER_DIM_PX)
            val targetH = (srcH * scale).roundToInt().coerceIn(1, MAX_RENDER_DIM_PX)
            return targetW to targetH
        }
    }
}
