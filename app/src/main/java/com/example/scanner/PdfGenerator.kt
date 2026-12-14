package com.example.scanner

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.OcrBlockData
import com.example.data.model.OcrBox
import com.example.data.model.PdfPageSizeMode
import com.example.data.model.PdfQuality
import com.example.ocr.OcrEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

data class PdfPageInput(
    val imageFile: File,
    val ocrBlocks: List<OcrBlockData> = emptyList(),
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0
)

data class PdfBuildOptions(
    val searchable: Boolean = true,
    val quality: PdfQuality = PdfQuality.STANDARD,
    val pageSizeMode: PdfPageSizeMode = PdfPageSizeMode.FIT_IMAGE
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
 * painting an invisible per-word searchable OCR text layer (alpha=1 so Skia preserves glyphs
 * and PDF viewers render visible selection highlights cleanly on top of the page image),
 * selecting bundled Noto Sans Devanagari for Hindi/Devanagari runs, and supporting both
 * Fit-to-Image aspect-matched pages (default) and standard A4 pages.
 */
@Singleton
class PdfGenerator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageProcessor: ImageProcessor
) {
    private val devanagariTypeface: Typeface? by lazy {
        runCatching { ResourcesCompat.getFont(context, R.font.noto_sans_devanagari) }.getOrNull()
    }

    private val latinTypeface: Typeface? by lazy {
        runCatching { ResourcesCompat.getFont(context, R.font.inter) }.getOrNull()
    }

    fun generatePdfFromImages(
        pageImageFiles: List<File>,
        outputPdfFile: File
    ): Boolean {
        return generatePdfFromPages(
            pages = pageImageFiles.map { PdfPageInput(imageFile = it) },
            outputPdfFile = outputPdfFile,
            options = PdfBuildOptions(
                searchable = false,
                quality = PdfQuality.STANDARD,
                pageSizeMode = PdfPageSizeMode.FIT_IMAGE
            )
        )
    }

    /**
     * Generates a watermark-free PDF from [pages], optionally embedding a selectable/
     * searchable per-word OCR text layer painted ON TOP of the page image so text highlights
     * remain visible in all PDF readers (PDF-01 / PDF-04).
     * Fails strictly if any input page cannot be decoded (PDF-02).
     */
    fun generatePdfFromPages(
        pages: List<PdfPageInput>,
        outputPdfFile: File,
        options: PdfBuildOptions = PdfBuildOptions()
    ): Boolean {
        if (pages.isEmpty()) return false
        val validPages = pages.filter { it.imageFile.exists() && it.imageFile.length() > 0L }
        if (validPages.size != pages.size) return false

        val pdfDocument = PdfDocument()
        val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        // Alpha = 1 prevents Skia's PDF backend from culling fully transparent (alpha = 0) text
        // runs while keeping glyphs visually invisible on top of the page image and allowing
        // PDF viewers to render selection/search highlights cleanly above the bitmap (PDF-01).
        val searchableTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(1, 0, 0, 0)
        }
        val maxPx = options.quality.maxRenderPx
        val decodeConfig = preferredBitmapConfigForQuality(options.quality)
        var addedPages = 0

        try {
            for (index in validPages.indices) {
                val pageInput = validPages[index]
                val bitmap = imageProcessor.decodeSampledBitmap(
                    file = pageInput.imageFile,
                    reqWidth = maxPx,
                    reqHeight = maxPx,
                    preferredConfig = decodeConfig
                ) ?: return false // PDF-02: never silently drop an undecodable page

                try {
                    val geometry = computePageGeometry(
                        bitmapWidth = bitmap.width,
                        bitmapHeight = bitmap.height,
                        mode = options.pageSizeMode
                    )
                    val pageInfo = PdfDocument.PageInfo.Builder(
                        geometry.pageWidth,
                        geometry.pageHeight,
                        index + 1
                    ).create()
                    val page = pdfDocument.startPage(pageInfo)

                    renderPageOntoCanvas(
                        canvas = page.canvas,
                        bitmap = bitmap,
                        pageInput = pageInput,
                        geometry = geometry,
                        searchable = options.searchable,
                        bitmapPaint = bitmapPaint,
                        searchableTextPaint = searchableTextPaint
                    )

                    pdfDocument.finishPage(page)
                    addedPages++
                } finally {
                    bitmap.recycle()
                }
            }

            // PDF-02: Require every single requested page to have been rendered cleanly
            if (addedPages != validPages.size) return false

            outputPdfFile.parentFile?.mkdirs()
            val tempPdf = File(outputPdfFile.parentFile, "${outputPdfFile.name}.${System.nanoTime()}.tmp")
            return try {
                FileOutputStream(tempPdf).use { out ->
                    pdfDocument.writeTo(out)
                    out.flush()
                }
                if (tempPdf.length() <= 0L) {
                    false
                } else {
                    ImageProcessor.replaceFileAtomically(tempPdf, outputPdfFile)
                }
            } finally {
                if (tempPdf.exists()) {
                    runCatching { tempPdf.delete() }
                }
            }
        } catch (_: OutOfMemoryError) {
            return false
        } catch (_: Exception) {
            return false
        } finally {
            pdfDocument.close()
        }
    }

    internal fun renderPageOntoCanvas(
        canvas: android.graphics.Canvas,
        bitmap: Bitmap,
        pageInput: PdfPageInput,
        geometry: PdfPageGeometry,
        searchable: Boolean,
        bitmapPaint: Paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        searchableTextPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(1, 0, 0, 0) }
    ) {
        val destRect = geometry.destRect
        // 1. Paint opaque page image FIRST.
        canvas.drawBitmap(bitmap, null, destRect, bitmapPaint)

        // 2. Paint invisible per-word OCR text layer ON TOP so selection & search
        // highlights appear visibly above the scanned page image (PDF-01 / PDF-04).
        if (searchable && pageInput.ocrBlocks.isNotEmpty()) {
            val refW = (if (pageInput.sourceWidth > 0) pageInput.sourceWidth else bitmap.width).toFloat()
            val refH = (if (pageInput.sourceHeight > 0) pageInput.sourceHeight else bitmap.height).toFloat()
            val scaleX = destRect.width().toFloat() / refW.coerceAtLeast(1f)
            val scaleY = destRect.height().toFloat() / refH.coerceAtLeast(1f)

            pageInput.ocrBlocks.forEach { block ->
                if (block.words.isNotEmpty()) {
                    block.words.forEach { word ->
                        drawSearchableWordRun(
                            canvas = canvas,
                            text = word.text,
                            box = word.box,
                            destLeft = destRect.left.toFloat(),
                            destTop = destRect.top.toFloat(),
                            scaleX = scaleX,
                            scaleY = scaleY,
                            paint = searchableTextPaint
                        )
                    }
                } else {
                    val cleanText = block.text.trim()
                    if (cleanText.isNotEmpty()) {
                        val box = block.box
                        if (box != null) {
                            drawSearchableWordRun(
                                canvas = canvas,
                                text = cleanText,
                                box = box,
                                destLeft = destRect.left.toFloat(),
                                destTop = destRect.top.toFloat(),
                                scaleX = scaleX,
                                scaleY = scaleY,
                                paint = searchableTextPaint
                            )
                        } else {
                            applyTypefaceForText(cleanText, searchableTextPaint)
                            searchableTextPaint.textScaleX = 1f
                            searchableTextPaint.textSize = 10f
                            canvas.drawText(
                                cleanText,
                                destRect.left + 12f,
                                destRect.top + 20f,
                                searchableTextPaint
                            )
                        }
                    }
                }
            }
        }
    }

    private fun drawSearchableWordRun(
        canvas: android.graphics.Canvas,
        text: String,
        box: OcrBox,
        destLeft: Float,
        destTop: Float,
        scaleX: Float,
        scaleY: Float,
        paint: Paint
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        applyTypefaceForText(clean, paint)
        val x = destLeft + box.left * scaleX
        val targetW = (box.width * scaleX).coerceAtLeast(2f)
        val targetH = (box.height * scaleY).coerceIn(4f, 48f)
        paint.textScaleX = 1f
        paint.textSize = targetH
        val measuredW = paint.measureText(clean)
        if (measuredW > 0.5f) {
            paint.textScaleX = (targetW / measuredW).coerceIn(0.35f, 3.0f)
        }
        val baselineY = destTop + box.bottom * scaleY - paint.fontMetrics.descent.coerceAtLeast(0f) * 0.25f
        canvas.drawText(clean, x, baselineY, paint)
        paint.textScaleX = 1f
    }

    private fun applyTypefaceForText(text: String, paint: Paint) {
        paint.typeface = if (OcrEngine.containsDevanagari(text)) {
            devanagariTypeface ?: Typeface.DEFAULT
        } else {
            latinTypeface ?: Typeface.DEFAULT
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
     * Saves any exported file (PDF, XLSX, DOCX, TXT, PPTX, SCANKARO) into public
     * Downloads/ScanKaro on Android 10+ via zero-permission [MediaStore.Downloads], or
     * app-private cache/exports with FileProvider on API 23-28.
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
        const val MIME_BACKUP = "application/octet-stream"

        private const val A4_WIDTH_PT = 595
        private const val A4_HEIGHT_PT = 842

        internal data class PdfPageGeometry(
            val pageWidth: Int,
            val pageHeight: Int,
            val destRect: Rect
        )

        internal fun computePageGeometry(
            bitmapWidth: Int,
            bitmapHeight: Int,
            mode: PdfPageSizeMode
        ): PdfPageGeometry {
            val safeW = bitmapWidth.coerceAtLeast(1)
            val safeH = bitmapHeight.coerceAtLeast(1)
            val isLandscape = safeW > safeH
            return when (mode) {
                PdfPageSizeMode.FIT_IMAGE -> {
                    // Preserve exact image aspect ratio without white letterbox bars (PERF-02)
                    val aspect = safeW.toFloat() / safeH.toFloat()
                    val pageWidth: Int
                    val pageHeight: Int
                    if (isLandscape) {
                        pageWidth = A4_HEIGHT_PT
                        pageHeight = (A4_HEIGHT_PT / aspect).roundToInt().coerceIn(220, 1400)
                    } else {
                        pageWidth = A4_WIDTH_PT
                        pageHeight = (A4_WIDTH_PT / aspect).roundToInt().coerceIn(220, 1400)
                    }
                    PdfPageGeometry(pageWidth, pageHeight, Rect(0, 0, pageWidth, pageHeight))
                }
                PdfPageSizeMode.A4 -> {
                    val pageWidth = if (isLandscape) A4_HEIGHT_PT else A4_WIDTH_PT
                    val pageHeight = if (isLandscape) A4_WIDTH_PT else A4_HEIGHT_PT
                    val scale = minOf(
                        pageWidth.toFloat() / safeW.toFloat(),
                        pageHeight.toFloat() / safeH.toFloat()
                    )
                    val drawWidth = (safeW * scale).toInt().coerceAtLeast(1)
                    val drawHeight = (safeH * scale).toInt().coerceAtLeast(1)
                    val left = (pageWidth - drawWidth) / 2
                    val top = (pageHeight - drawHeight) / 2
                    PdfPageGeometry(pageWidth, pageHeight, Rect(left, top, left + drawWidth, top + drawHeight))
                }
            }
        }

        internal fun preferredBitmapConfigForQuality(quality: PdfQuality): Bitmap.Config =
            when (quality) {
                PdfQuality.HIGH -> Bitmap.Config.ARGB_8888
                PdfQuality.STANDARD -> Bitmap.Config.RGB_565
            }

        fun sanitizeFileName(raw: String): String = SmartNameGenerator.sanitizeFileName(raw)
    }
}
