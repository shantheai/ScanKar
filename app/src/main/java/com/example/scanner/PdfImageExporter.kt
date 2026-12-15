package com.example.scanner

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

data class ImageBatchExportResult(
    val exportedCount: Int,
    val primaryShareUri: Uri,
    val primaryFileName: String,
    val savedToGallery: Boolean,
    val totalCount: Int = exportedCount,
    val failedCount: Int = (totalCount - exportedCount).coerceAtLeast(0)
)

/**
 * Exports document pages as individual JPEGs (PDF to Images) or stitched vertically
 * into one continuous image (PDF to Long Image) into Pictures/ScanKaro with zero permissions.
 */
@Singleton
class PdfImageExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageProcessor: ImageProcessor
) {

    fun exportPagesAsImages(
        pageFiles: List<File>,
        documentTitle: String
    ): ImageBatchExportResult? {
        if (pageFiles.isEmpty()) return null
        val totalRequested = pageFiles.size
        val base = SmartNameGenerator.sanitizeFileName(documentTitle)

        var firstUri: Uri? = null
        var firstName = ""
        var savedGallery = false
        var exportedCount = 0

        pageFiles.forEachIndexed { idx, file ->
            if (!file.exists() || file.length() <= 0L) return@forEachIndexed
            val fileName = "${base}_p${idx + 1}.jpg"
            val result = saveJpegToPictures(file, fileName)
            if (result != null) {
                exportedCount++
                if (firstUri == null) {
                    firstUri = result.first
                    firstName = result.second
                    savedGallery = result.third
                }
            }
        }

        val uri = firstUri ?: return null
        return ImageBatchExportResult(
            exportedCount = exportedCount,
            primaryShareUri = uri,
            primaryFileName = firstName,
            savedToGallery = savedGallery,
            totalCount = totalRequested,
            failedCount = (totalRequested - exportedCount).coerceAtLeast(0)
        )
    }

    fun exportLongImage(
        pageFiles: List<File>,
        documentTitle: String
    ): ExportFileResult? {
        val validFiles = pageFiles.filter { it.exists() && it.length() > 0L }
        if (validFiles.isEmpty()) return null

        val dimensions = validFiles.map { file ->
            val (w, h) = ImageProcessor.readImageDimensions(file)
            w.coerceAtLeast(1) to h.coerceAtLeast(1)
        }
        val maxPageWidth = dimensions.maxOf { it.first }
        val targetWidth = maxPageWidth.coerceIn(MIN_LONG_IMAGE_WIDTH_PX, MAX_LONG_IMAGE_WIDTH_PX)
        val pageHeights = dimensions.map { (safeW, safeH) ->
            ((safeH.toLong() * targetWidth) / safeW).toInt().coerceAtLeast(120)
        }

        val gapPx = 16
        val gapCount = (validFiles.size - 1).coerceAtLeast(0)
        val rawTotalHeight = pageHeights.sum().toLong() + gapPx.toLong() * gapCount
        val scaleDown = if (rawTotalHeight > MAX_LONG_IMAGE_HEIGHT_PX) {
            MAX_LONG_IMAGE_HEIGHT_PX.toFloat() / rawTotalHeight.toFloat()
        } else {
            1f
        }
        val finalWidth = (targetWidth * scaleDown).roundToInt().coerceAtLeast(320)
        val finalGap = if (gapCount > 0) (gapPx * scaleDown).roundToInt().coerceAtLeast(2) else 0
        val availableForPages = (MAX_LONG_IMAGE_HEIGHT_PX - finalGap * gapCount).coerceAtLeast(validFiles.size)
        val finalHeights = if (scaleDown < 1f) {
            allocateScaledHeights(pageHeights, availableForPages)
        } else {
            pageHeights
        }
        val finalTotalHeight = (finalHeights.sum() + finalGap * gapCount).coerceAtLeast(1)

        val stitched = try {
            Bitmap.createBitmap(finalWidth, finalTotalHeight, Bitmap.Config.RGB_565)
        } catch (_: OutOfMemoryError) {
            return null
        }

        val tempFile = File(context.cacheDir, "long_${System.nanoTime()}.jpg")
        try {
            val canvas = Canvas(stitched)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            var currentTop = 0

            validFiles.forEachIndexed { idx, file ->
                val targetH = finalHeights[idx]
                val bottom = (currentTop + targetH).coerceAtMost(finalTotalHeight)
                if (bottom > currentTop) {
                    val decoded = imageProcessor.decodeSampledBitmap(file, finalWidth, targetH)
                    if (decoded != null) {
                        try {
                            val dest = Rect(0, currentTop, finalWidth, bottom)
                            canvas.drawBitmap(decoded, null, dest, paint)
                        } finally {
                            decoded.recycle()
                        }
                    }
                }
                currentTop = bottom + finalGap
            }

            if (!ImageProcessor.writeBitmapAtomically(stitched, tempFile, quality = 88)) {
                tempFile.delete()
                return null
            }
        } catch (_: Exception) {
            tempFile.delete()
            return null
        } finally {
            stitched.recycle()
        }

        val base = SmartNameGenerator.sanitizeFileName(documentTitle)
        val fileName = "${base}_Long.jpg"
        val saved = saveJpegToPictures(tempFile, fileName)
        tempFile.delete()
        val (uri, actualName, inGallery) = saved ?: return null
        return ExportFileResult(
            fileName = actualName,
            mimeType = "image/jpeg",
            shareUri = uri,
            savedToDownloads = inGallery
        )
    }

    private fun saveJpegToPictures(sourceFile: File, displayName: String): Triple<Uri, String, Boolean>? {
        val safeName = SmartNameGenerator.sanitizeFileNameWithExtension(displayName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ScanKaro")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                try {
                    val outStream = resolver.openOutputStream(uri)
                        ?: throw IOException("Unable to open MediaStore Images output stream")
                    outStream.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                        out.flush()
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    val actualName = try {
                        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                            ?.use { c -> if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null }
                    } catch (_: Exception) {
                        null
                    } ?: safeName
                    return Triple(uri, actualName, true)
                } catch (_: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }

        val outDir = File(context.cacheDir, "exports/images").apply { mkdirs() }
        val outFile = File(outDir, safeName)
        return try {
            sourceFile.copyTo(outFile, overwrite = true)
            val providerUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            Triple(providerUri, safeName, false)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val MIN_LONG_IMAGE_WIDTH_PX = 720
        private const val MAX_LONG_IMAGE_WIDTH_PX = 2160
        private const val MAX_LONG_IMAGE_HEIGHT_PX = 12000

        /**
         * Allocates proportional heights summing exactly to [availableTotalHeight] so rounding
         * drift never crops the final stitched page.
         */
        internal fun allocateScaledHeights(
            pageHeights: List<Int>,
            availableTotalHeight: Int
        ): List<Int> {
            if (pageHeights.isEmpty()) return emptyList()
            val safeBudget = availableTotalHeight.coerceAtLeast(pageHeights.size)
            val rawSum = pageHeights.sum().coerceAtLeast(1).toDouble()
            val result = MutableList(pageHeights.size) { 1 }
            var used = 0
            for (i in 0 until pageHeights.lastIndex) {
                val remainingPages = pageHeights.size - i - 1
                val maxAllowed = (safeBudget - used - remainingPages).coerceAtLeast(1)
                val allocated = ((pageHeights[i].toDouble() / rawSum) * safeBudget)
                    .roundToInt()
                    .coerceIn(1, maxAllowed)
                result[i] = allocated
                used += allocated
            }
            result[pageHeights.lastIndex] = (safeBudget - used).coerceAtLeast(1)
            return result
        }
    }
}
