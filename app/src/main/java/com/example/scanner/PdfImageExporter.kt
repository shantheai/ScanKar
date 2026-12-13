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
    val savedToGallery: Boolean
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
        val validFiles = pageFiles.filter { it.exists() && it.length() > 0L }
        if (validFiles.isEmpty()) return null
        val base = SmartNameGenerator.sanitizeFileName(documentTitle)

        var firstUri: Uri? = null
        var firstName = ""
        var savedGallery = false
        var exportedCount = 0

        validFiles.forEachIndexed { idx, file ->
            val fileName = "${base}_p${idx + 1}.jpg"
            val result = saveJpegToPictures(file, fileName)
            if (result != null) {
                exportedCount++
                if (firstUri == null) {
                    firstUri = result.first
                    firstName = fileName
                    savedGallery = result.second
                }
            }
        }

        val uri = firstUri ?: return null
        return ImageBatchExportResult(
            exportedCount = exportedCount,
            primaryShareUri = uri,
            primaryFileName = firstName,
            savedToGallery = savedGallery
        )
    }

    fun exportLongImage(
        pageFiles: List<File>,
        documentTitle: String
    ): ExportFileResult? {
        val validFiles = pageFiles.filter { it.exists() && it.length() > 0L }
        if (validFiles.isEmpty()) return null

        val targetWidth = LONG_IMAGE_WIDTH_PX
        val pageHeights = mutableListOf<Int>()
        validFiles.forEach { file ->
            val (w, h) = imageProcessor.readImageDimensions(file)
            val safeW = w.coerceAtLeast(1)
            val safeH = h.coerceAtLeast(1)
            val scaledH = ((safeH.toLong() * targetWidth) / safeW).toInt().coerceAtLeast(120)
            pageHeights.add(scaledH)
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
        val rawHeightsSum = pageHeights.sum().coerceAtLeast(1).toDouble()
        val finalHeights = if (scaleDown < 1f) {
            pageHeights.map { h ->
                ((h.toDouble() / rawHeightsSum) * availableForPages).toInt().coerceAtLeast(1)
            }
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
        val (uri, inGallery) = saved ?: return null
        return ExportFileResult(
            fileName = fileName,
            mimeType = "image/jpeg",
            shareUri = uri,
            savedToDownloads = inGallery
        )
    }

    private fun saveJpegToPictures(sourceFile: File, displayName: String): Pair<Uri, Boolean>? {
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
                    return uri to true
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
            providerUri to false
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val LONG_IMAGE_WIDTH_PX = 1080
        private const val MAX_LONG_IMAGE_HEIGHT_PX = 12000
    }
}
