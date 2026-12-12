package com.example.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles memory-safe image downsampling (inSampleSize) and in-place page rotations.
 */
@Singleton
class ImageProcessor @Inject constructor() {

    /**
     * Generates a downsampled JPEG thumbnail without ever decoding the full-resolution scan
     * into memory.
     */
    fun createDownsampledThumbnail(
        sourceImageFile: File,
        targetThumbnailFile: File,
        maxDimensionPx: Int = DEFAULT_THUMBNAIL_MAX_PX
    ): Boolean {
        if (!sourceImageFile.exists()) return false
        val bitmap = decodeSampledBitmap(sourceImageFile, maxDimensionPx, maxDimensionPx) ?: return false
        return try {
            targetThumbnailFile.parentFile?.mkdirs()
            FileOutputStream(targetThumbnailFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_JPEG_QUALITY, out)
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Rotates a JPEG image file clockwise by [degrees] (typically 90) using a safe sampled decode
     * ceiling and atomic file replacement.
     */
    fun rotateImageFile(imageFile: File, degrees: Float = 90f): Boolean {
        if (!imageFile.exists()) return false
        val original = decodeSampledBitmap(imageFile, MAX_EDIT_DIMENSION_PX, MAX_EDIT_DIMENSION_PX)
            ?: return false
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = try {
            Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
        } catch (_: OutOfMemoryError) {
            original.recycle()
            return false
        }
        if (rotated !== original) {
            original.recycle()
        }

        val tempFile = File(imageFile.parentFile, "${imageFile.name}.rot.tmp")
        return try {
            FileOutputStream(tempFile).use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, PAGE_JPEG_QUALITY, out)
            }
            if (imageFile.delete() && tempFile.renameTo(imageFile)) {
                true
            } else {
                tempFile.copyTo(imageFile, overwrite = true)
                tempFile.delete()
                true
            }
        } catch (_: Exception) {
            tempFile.delete()
            false
        } finally {
            rotated.recycle()
        }
    }

    /**
     * Decodes a bitmap from [file] using a power-of-two [BitmapFactory.Options.inSampleSize]
     * so large scanned photos never exhaust memory.
     */
    fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (!file.exists()) return null
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, boundsOptions)
        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            return null
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(
                rawWidth = boundsOptions.outWidth,
                rawHeight = boundsOptions.outHeight,
                reqWidth = reqWidth,
                reqHeight = reqHeight
            )
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
    }

    companion object {
        const val DEFAULT_THUMBNAIL_MAX_PX = 360
        const val MAX_EDIT_DIMENSION_PX = 2400
        const val THUMBNAIL_JPEG_QUALITY = 80
        const val PAGE_JPEG_QUALITY = 92

        fun calculateInSampleSize(
            rawWidth: Int,
            rawHeight: Int,
            reqWidth: Int,
            reqHeight: Int
        ): Int {
            var inSampleSize = 1
            if (rawHeight > reqHeight || rawWidth > reqWidth) {
                val halfHeight = rawHeight / 2
                val halfWidth = rawWidth / 2
                while ((halfHeight / inSampleSize) >= reqHeight &&
                    (halfWidth / inSampleSize) >= reqWidth
                ) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize.coerceAtLeast(1)
        }
    }
}
