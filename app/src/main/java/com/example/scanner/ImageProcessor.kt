package com.example.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles memory-safe image downsampling (inSampleSize), EXIF-aware dimension reading & decoding,
 * atomic verified writes, and in-place page rotations.
 */
@Singleton
class ImageProcessor @Inject constructor() {

    fun readExifOrientation(file: File): Int {
        if (!file.exists()) return ExifInterface.ORIENTATION_NORMAL
        return try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    fun createDownsampledThumbnail(
        sourceImageFile: File,
        targetThumbnailFile: File,
        maxDimensionPx: Int = DEFAULT_THUMBNAIL_MAX_PX
    ): Boolean {
        if (!sourceImageFile.exists()) return false
        val bitmap = decodeSampledBitmap(sourceImageFile, maxDimensionPx, maxDimensionPx) ?: return false
        return try {
            writeBitmapAtomically(bitmap, targetThumbnailFile, THUMBNAIL_JPEG_QUALITY)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * QLY-01: Rotates a JPEG file losslessly by updating its EXIF Orientation tag in place
     * (zero pixel re-encode, no compounding JPEG generation loss). Falls back to a high-quality
     * pixel rotation only for non-JPEG images or if EXIF saving fails.
     */
    fun rotateImageLosslessExif(imageFile: File, deltaDegrees: Int = 90): Boolean {
        if (!imageFile.exists() || imageFile.length() <= 0L) return false
        val normalized = ((deltaDegrees % 360) + 360) % 360
        if (normalized == 0) return true
        if (normalized % 90 == 0 && isJpegFile(imageFile)) {
            val exifOk = try {
                val exif = ExifInterface(imageFile.absolutePath)
                val current = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
                val next = composeExifOrientation(current, normalized)
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, next.toString())
                exif.saveAttributes()
                true
            } catch (_: Exception) {
                false
            }
            if (exifOk) return true
        }
        return rotateImageFilePixelFallback(imageFile, normalized.toFloat())
    }

    fun rotateImageFile(imageFile: File, degrees: Float = 90f): Boolean {
        if (!imageFile.exists()) return false
        val rounded = degrees.toInt()
        if (degrees == rounded.toFloat() && rounded % 90 == 0) {
            return rotateImageLosslessExif(imageFile, rounded)
        }
        return rotateImageFilePixelFallback(imageFile, degrees)
    }

    private fun rotateImageFilePixelFallback(imageFile: File, degrees: Float): Boolean {
        if (!imageFile.exists()) return false
        val original = decodeSampledBitmap(
            file = imageFile,
            reqWidth = MAX_EDIT_DIMENSION_PX,
            reqHeight = MAX_EDIT_DIMENSION_PX,
            preferredConfig = Bitmap.Config.ARGB_8888
        ) ?: decodeSampledBitmap(
            file = imageFile,
            reqWidth = FALLBACK_EDIT_DIMENSION_PX,
            reqHeight = FALLBACK_EDIT_DIMENSION_PX,
            preferredConfig = Bitmap.Config.ARGB_8888
        ) ?: return false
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

        return try {
            writeBitmapAtomically(rotated, imageFile, HIGH_QUALITY_JPEG)
        } finally {
            rotated.recycle()
        }
    }

    fun decodeSampledBitmap(
        file: File,
        reqWidth: Int,
        reqHeight: Int,
        preferredConfig: Bitmap.Config = Bitmap.Config.RGB_565
    ): Bitmap? {
        if (!file.exists()) return null
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, boundsOptions)
        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            return null
        }

        val orientation = readExifOrientation(file)
        val swaps = swapsWidthAndHeight(orientation)
        val effectiveReqW = if (swaps) reqHeight else reqWidth
        val effectiveReqH = if (swaps) reqWidth else reqHeight

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(
                rawWidth = boundsOptions.outWidth,
                rawHeight = boundsOptions.outHeight,
                reqWidth = effectiveReqW.coerceAtLeast(1),
                reqHeight = effectiveReqH.coerceAtLeast(1)
            )
            inPreferredConfig = preferredConfig
        }
        val decoded = try {
            BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null

        val exifMatrix = exifOrientationMatrix(orientation) ?: return decoded
        return try {
            val oriented = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                exifMatrix,
                true
            )
            if (oriented !== decoded) {
                decoded.recycle()
            }
            oriented
        } catch (_: OutOfMemoryError) {
            decoded.recycle()
            null
        }
    }

    companion object {
        const val DEFAULT_THUMBNAIL_MAX_PX = 360
        const val MAX_EDIT_DIMENSION_PX = 4800
        const val FALLBACK_EDIT_DIMENSION_PX = 2400
        const val THUMBNAIL_JPEG_QUALITY = 80
        const val PAGE_JPEG_QUALITY = 92

        fun swapsWidthAndHeight(orientation: Int): Boolean = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE -> true
            else -> false
        }

        /**
         * Builds the full EXIF orientation transform matrix including flips and transposes,
         * or returns null when no transform is needed.
         */
        fun exifOrientationMatrix(orientation: Int): Matrix? {
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    matrix.setRotate(180f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.setRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.setRotate(-90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
                else -> return null
            }
            return matrix
        }

        fun calculateInSampleSize(
            rawWidth: Int,
            rawHeight: Int,
            reqWidth: Int,
            reqHeight: Int
        ): Int {
            var inSampleSize = 1
            val safeReqW = reqWidth.coerceAtLeast(1)
            val safeReqH = reqHeight.coerceAtLeast(1)
            if (rawHeight > safeReqH || rawWidth > safeReqW) {
                val halfHeight = rawHeight / 2
                val halfWidth = rawWidth / 2
                while ((halfHeight / inSampleSize) >= safeReqH ||
                    (halfWidth / inSampleSize) >= safeReqW
                ) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize.coerceAtLeast(1)
        }

        private const val HIGH_QUALITY_JPEG = 95

        internal fun isJpegFile(file: File): Boolean {
            if (!file.exists() || file.length() < 3L) return false
            return try {
                java.io.FileInputStream(file).use { input ->
                    val b0 = input.read()
                    val b1 = input.read()
                    b0 == 0xFF && b1 == 0xD8
                }
            } catch (_: Exception) {
                false
            }
        }

        internal fun composeExifOrientation(currentOrientation: Int, deltaDegreesCw: Int): Int {
            val steps = (((deltaDegreesCw % 360) + 360) % 360) / 90
            if (steps == 0) {
                return if (currentOrientation == ExifInterface.ORIENTATION_UNDEFINED) {
                    ExifInterface.ORIENTATION_NORMAL
                } else {
                    currentOrientation
                }
            }
            val normalCycle = intArrayOf(
                ExifInterface.ORIENTATION_NORMAL,
                ExifInterface.ORIENTATION_ROTATE_90,
                ExifInterface.ORIENTATION_ROTATE_180,
                ExifInterface.ORIENTATION_ROTATE_270
            )
            val flippedCycle = intArrayOf(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                ExifInterface.ORIENTATION_TRANSVERSE
            )
            val normalIdx = normalCycle.indexOf(currentOrientation)
            if (normalIdx >= 0) {
                return normalCycle[(normalIdx + steps) % 4]
            }
            val flippedIdx = flippedCycle.indexOf(currentOrientation)
            if (flippedIdx >= 0) {
                return flippedCycle[(flippedIdx + steps) % 4]
            }
            return normalCycle[steps % 4]
        }

        /**
         * Reads EXIF-aware display dimensions (width to height) without decoding pixel buffers.
         */
        fun readImageDimensions(file: File): Pair<Int, Int> {
            if (!file.exists()) return 0 to 0
            return try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val rawW = bounds.outWidth.coerceAtLeast(0)
                val rawH = bounds.outHeight.coerceAtLeast(0)
                if (rawW == 0 || rawH == 0) return 0 to 0
                val orientation = try {
                    ExifInterface(file.absolutePath).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } catch (_: Exception) {
                    ExifInterface.ORIENTATION_NORMAL
                }
                if (swapsWidthAndHeight(orientation)) rawH to rawW else rawW to rawH
            } catch (_: Exception) {
                0 to 0
            }
        }

        /**
         * Compresses [bitmap] to a temporary sibling file, verifies non-empty output, and
         * atomically replaces [targetFile] without pre-deleting the existing file.
         */
        fun writeBitmapAtomically(
            bitmap: Bitmap,
            targetFile: File,
            quality: Int = PAGE_JPEG_QUALITY,
            format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG
        ): Boolean {
            targetFile.parentFile?.mkdirs()
            val tempFile = File(targetFile.parentFile, "${targetFile.name}.${System.nanoTime()}.tmp")
            return try {
                val compressed = FileOutputStream(tempFile).use { out ->
                    val ok = bitmap.compress(format, quality, out)
                    out.flush()
                    ok
                }
                if (!compressed || tempFile.length() <= 0L) {
                    tempFile.delete()
                    return false
                }
                replaceFileAtomically(tempFile, targetFile)
            } catch (_: Exception) {
                tempFile.delete()
                false
            }
        }

        /**
         * Atomically replaces [targetFile] with already-verified [tempFile].
         * Never pre-deletes [targetFile] before [tempFile] is verified non-empty.
         */
        fun replaceFileAtomically(tempFile: File, targetFile: File): Boolean {
            if (!tempFile.exists() || tempFile.length() <= 0L) {
                tempFile.delete()
                return false
            }
            targetFile.parentFile?.mkdirs()
            if (tempFile.renameTo(targetFile)) {
                return true
            }
            // Fallback on filesystems where renameTo does not overwrite existing targets:
            // move existing target to a backup first so we can restore on failure.
            val backup = if (targetFile.exists()) {
                File(targetFile.parentFile, "${targetFile.name}.${System.nanoTime()}.bak")
            } else {
                null
            }
            return try {
                if (backup != null && !targetFile.renameTo(backup)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                    return targetFile.exists() && targetFile.length() > 0L
                }
                if (tempFile.renameTo(targetFile)) {
                    backup?.delete()
                    true
                } else {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                    backup?.delete()
                    targetFile.exists() && targetFile.length() > 0L
                }
            } catch (_: Exception) {
                tempFile.delete()
                if (backup != null && backup.exists()) {
                    if (targetFile.exists()) {
                        targetFile.delete()
                    }
                    backup.renameTo(targetFile)
                }
                false
            }
        }
    }
}
