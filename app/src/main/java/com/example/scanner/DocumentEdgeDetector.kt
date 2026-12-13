package com.example.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Normalized 4-corner perspective quadrilateral in [0f, 1f] image space.
 * Corner ordering is strictly clockwise in screen/image coordinates (Y downward):
 * Top-Left -> Top-Right -> Bottom-Right -> Bottom-Left.
 */
@Serializable
data class NormalizedQuad(
    val tlX: Float = 0f,
    val tlY: Float = 0f,
    val trX: Float = 1f,
    val trY: Float = 0f,
    val brX: Float = 1f,
    val brY: Float = 1f,
    val blX: Float = 0f,
    val blY: Float = 1f
) {
    fun clamped(): NormalizedQuad = NormalizedQuad(
        tlX = tlX.coerceIn(0f, 1f),
        tlY = tlY.coerceIn(0f, 1f),
        trX = trX.coerceIn(0f, 1f),
        trY = trY.coerceIn(0f, 1f),
        brX = brX.coerceIn(0f, 1f),
        brY = brY.coerceIn(0f, 1f),
        blX = blX.coerceIn(0f, 1f),
        blY = blY.coerceIn(0f, 1f)
    )

    fun isFullFrame(): Boolean {
        return tlX <= 0.008f && tlY <= 0.008f &&
            trX >= 0.992f && trY <= 0.008f &&
            brX >= 0.992f && brY >= 0.992f &&
            blX <= 0.008f && blY >= 0.992f
    }

    fun areaFraction(): Float {
        val twiceArea = (tlX * trY - trX * tlY) +
            (trX * brY - brX * trY) +
            (brX * blY - blX * brY) +
            (blX * tlY - tlX * blY)
        return abs(twiceArea) * 0.5f
    }

    fun isValidConvex(): Boolean {
        val c1 = cross(tlX, tlY, trX, trY, brX, brY)
        val c2 = cross(trX, trY, brX, brY, blX, blY)
        val c3 = cross(brX, brY, blX, blY, tlX, tlY)
        val c4 = cross(blX, blY, tlX, tlY, trX, trY)
        // In screen coords (Y downward), clockwise quad has all positive cross products
        if (c1 <= 1e-4f || c2 <= 1e-4f || c3 <= 1e-4f || c4 <= 1e-4f) return false

        val topLen = hypot(trX - tlX, trY - tlY)
        val rightLen = hypot(brX - trX, brY - trY)
        val bottomLen = hypot(brX - blX, brY - blY)
        val leftLen = hypot(blX - tlX, blY - tlY)
        if (min(min(topLen, bottomLen), min(leftLen, rightLen)) < MIN_EDGE_SPAN) return false

        return areaFraction() >= MIN_AREA_FRACTION
    }

    fun moveHandle(handle: CropHandle, dx: Float, dy: Float): NormalizedQuad {
        val candidate = when (handle) {
            CropHandle.TOP_LEFT -> copy(
                tlX = (tlX + dx).coerceIn(0f, 1f),
                tlY = (tlY + dy).coerceIn(0f, 1f)
            )
            CropHandle.TOP_RIGHT -> copy(
                trX = (trX + dx).coerceIn(0f, 1f),
                trY = (trY + dy).coerceIn(0f, 1f)
            )
            CropHandle.BOTTOM_RIGHT -> copy(
                brX = (brX + dx).coerceIn(0f, 1f),
                brY = (brY + dy).coerceIn(0f, 1f)
            )
            CropHandle.BOTTOM_LEFT -> copy(
                blX = (blX + dx).coerceIn(0f, 1f),
                blY = (blY + dy).coerceIn(0f, 1f)
            )
        }
        return if (candidate.isValidConvex()) candidate else this
    }

    fun lerp(target: NormalizedQuad, alpha: Float): NormalizedQuad {
        val a = alpha.coerceIn(0f, 1f)
        val inv = 1f - a
        return NormalizedQuad(
            tlX = tlX * inv + target.tlX * a,
            tlY = tlY * inv + target.tlY * a,
            trX = trX * inv + target.trX * a,
            trY = trY * inv + target.trY * a,
            brX = brX * inv + target.brX * a,
            brY = brY * inv + target.brY * a,
            blX = blX * inv + target.blX * a,
            blY = blY * inv + target.blY * a
        )
    }

    fun maxCornerDelta(other: NormalizedQuad): Float {
        val d0 = hypot(tlX - other.tlX, tlY - other.tlY)
        val d1 = hypot(trX - other.trX, trY - other.trY)
        val d2 = hypot(brX - other.brX, brY - other.brY)
        val d3 = hypot(blX - other.blX, blY - other.blY)
        return max(max(d0, d1), max(d2, d3))
    }

    /**
     * Rotates the normalized quadrilateral 90 degrees counter-clockwise so user rotation
     * in Review preserves the exact detected/adjusted page boundary.
     */
    fun rotatedCcw90(): NormalizedQuad {
        // Mapping (x, y) -> (y, 1 - x):
        // Old TR becomes new TL, old BR becomes new TR, old BL becomes new BR, old TL becomes new BL
        return NormalizedQuad(
            tlX = trY,
            tlY = 1f - trX,
            trX = brY,
            trY = 1f - brX,
            brX = blY,
            brY = 1f - blX,
            blX = tlY,
            blY = 1f - tlX
        ).clamped()
    }

    fun toBoundingRect(): NormalizedCropRect = NormalizedCropRect(
        left = min(tlX, blX),
        top = min(tlY, trY),
        right = max(trX, brX),
        bottom = max(blY, brY)
    ).clamped()

    /**
     * Computes the unwarped output aspect ratio (width / height) from source image dimensions,
     * applying subtle standard-paper snapping (A4, US Letter, ID-1) while preserving extreme
     * aspect ratios like tall receipts without distortion.
     */
    fun computeTargetAspectRatio(srcW: Int, srcH: Int): Float {
        val w = srcW.coerceAtLeast(1).toFloat()
        val h = srcH.coerceAtLeast(1).toFloat()
        val topW = hypot((trX - tlX) * w, (trY - tlY) * h)
        val bottomW = hypot((brX - blX) * w, (brY - blY) * h)
        val leftH = hypot((blX - tlX) * w, (blY - tlY) * h)
        val rightH = hypot((brX - trX) * w, (brY - trY) * h)

        val estW = 0.65f * ((topW + bottomW) * 0.5f) + 0.35f * max(topW, bottomW)
        val estH = 0.65f * ((leftH + rightH) * 0.5f) + 0.35f * max(leftH, rightH)
        if (estH < 1f) return (w / h).coerceIn(0.22f, 4.0f)

        val rawRatio = (estW / estH).coerceIn(0.22f, 4.0f)
        val standardRatios = floatArrayOf(
            0.7071f, // A4 portrait (210/297)
            1.4142f, // A4 landscape
            0.7727f, // US Letter portrait (8.5/11)
            1.2941f, // US Letter landscape
            1.5860f  // ISO ID-1 card
        )
        for (std in standardRatios) {
            if (abs(rawRatio - std) / std <= 0.065f) {
                return std
            }
        }
        return rawRatio
    }

    companion object {
        const val MIN_EDGE_SPAN = 0.08f
        const val MIN_AREA_FRACTION = 0.04f
        val FULL = NormalizedQuad(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

        fun fromRect(rect: NormalizedCropRect): NormalizedQuad {
            val c = rect.clamped()
            return NormalizedQuad(
                tlX = c.left,
                tlY = c.top,
                trX = c.right,
                trY = c.top,
                brX = c.right,
                brY = c.bottom,
                blX = c.left,
                blY = c.bottom
            )
        }

        private fun cross(
            ax: Float, ay: Float,
            bx: Float, by: Float,
            cx: Float, cy: Float
        ): Float = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
    }
}

/**
 * Fast, pure-Kotlin on-device document page boundary detector.
 * Works both on live CameraX YUV Y-planes (~6-10ms/frame at ~160px working resolution)
 * and on captured/imported color Bitmaps (using combined luminance + low-saturation paper cues
 * to separate bright/cream pages cleanly from patterned bedsheets, tables, and dark carpets).
 */
@Singleton
class DocumentEdgeDetector @Inject constructor() {

    private data class PointI(val x: Int, val y: Int)

    /**
     * Live CameraX ImageAnalysis detector operating directly on the Y (luma) plane buffer
     * without allocating any Bitmap or RGB buffer.
     *
     * @param yBuffer Y plane ByteBuffer from ImageProxy.planes[0]
     * @param srcWidth ImageProxy.width
     * @param srcHeight ImageProxy.height
     * @param rowStride ImageProxy.planes[0].rowStride
     * @param pixelStride ImageProxy.planes[0].pixelStride
     * @param rotationDegrees ImageProxy.imageInfo.rotationDegrees (0, 90, 180, 270)
     */
    fun detectQuadFromYPlane(
        yBuffer: ByteBuffer,
        srcWidth: Int,
        srcHeight: Int,
        rowStride: Int,
        pixelStride: Int,
        rotationDegrees: Int
    ): NormalizedQuad? {
        if (srcWidth < 32 || srcHeight < 32) return null
        val rot = ((rotationDegrees % 360) + 360) % 360
        val uprightW = if (rot == 90 || rot == 270) srcHeight else srcWidth
        val uprightH = if (rot == 90 || rot == 270) srcWidth else srcHeight

        val scale = TARGET_LONG_EDGE.toFloat() / max(uprightW, uprightH).toFloat()
        val w = (uprightW * scale).toInt().coerceIn(48, TARGET_LONG_EDGE)
        val h = (uprightH * scale).toInt().coerceIn(48, TARGET_LONG_EDGE)
        val buf = yBuffer.duplicate()
        val limit = buf.limit()
        val luma = IntArray(w * h)

        for (oy in 0 until h) {
            val uy = ((oy + 0.5f) * uprightH / h).toInt().coerceIn(0, uprightH - 1)
            val rowOff = oy * w
            for (ox in 0 until w) {
                val ux = ((ox + 0.5f) * uprightW / w).toInt().coerceIn(0, uprightW - 1)
                val sx: Int
                val sy: Int
                when (rot) {
                    90 -> {
                        sx = uy
                        sy = srcHeight - 1 - ux
                    }
                    180 -> {
                        sx = srcWidth - 1 - ux
                        sy = srcHeight - 1 - uy
                    }
                    270 -> {
                        sx = srcWidth - 1 - uy
                        sy = ux
                    }
                    else -> {
                        sx = ux
                        sy = uy
                    }
                }
                val idx = sy * rowStride + sx * pixelStride
                luma[rowOff + ox] = if (idx in 0 until limit) (buf.get(idx).toInt() and 0xFF) else 0
            }
        }
        return detectQuadFromFeatureMap(luma = luma, paperScore = luma, w = w, h = h)
    }

    /**
     * Detects the document quadrilateral from an image file on disk (handling EXIF + user rotation).
     */
    fun detectQuadFromFile(file: File, userRotationDegrees: Int = 0): NormalizedQuad? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / sampleSize > TARGET_LONG_EDGE * 2) {
            sampleSize *= 2
        }

        val decoded = try {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null

        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val combined = Matrix()
        var needsTransform = false
        ImageProcessor.exifOrientationMatrix(orientation)?.let {
            combined.postConcat(it)
            needsTransform = true
        }
        val normRot = ((userRotationDegrees % 360) + 360) % 360
        if (normRot != 0) {
            combined.postRotate(normRot.toFloat())
            needsTransform = true
        }

        val oriented = if (needsTransform) {
            try {
                val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, combined, true)
                if (r !== decoded) decoded.recycle()
                r
            } catch (_: OutOfMemoryError) {
                decoded.recycle()
                return null
            }
        } else {
            decoded
        }

        return try {
            detectQuadFromBitmap(oriented)
        } finally {
            if (!oriented.isRecycled) oriented.recycle()
        }
    }

    /**
     * Detects the document quadrilateral from an upright ARGB Bitmap using both luminance
     * and color-neutrality (low saturation) cues.
     */
    fun detectQuadFromBitmap(bitmap: Bitmap): NormalizedQuad? {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 32 || bh < 32) return null

        val scale = TARGET_LONG_EDGE.toFloat() / max(bw, bh).toFloat()
        val w = (bw * scale).toInt().coerceIn(48, TARGET_LONG_EDGE)
        val h = (bh * scale).toInt().coerceIn(48, TARGET_LONG_EDGE)

        val scaled = if (bw != w || bh != h) {
            try {
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } catch (_: OutOfMemoryError) {
                return null
            }
        } else {
            bitmap
        }

        val pixels = IntArray(w * h)
        try {
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }

        val luma = IntArray(w * h)
        val paperScore = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val y = (77 * r + 150 * g + 29 * b) shr 8
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val sat = maxC - minC
            luma[i] = y
            // Paper is bright and low-saturation; patterned fabrics / wood desks have higher chroma
            paperScore[i] = (y - (sat * 65) / 100).coerceIn(0, 255)
        }
        return detectQuadFromFeatureMap(luma = luma, paperScore = paperScore, w = w, h = h)
    }

    private fun detectQuadFromFeatureMap(
        luma: IntArray,
        paperScore: IntArray,
        w: Int,
        h: Int
    ): NormalizedQuad? {
        val smoothedScore = boxBlur3x3(paperScore, w, h)
        val smoothedLuma = if (paperScore === luma) smoothedScore else boxBlur3x3(luma, w, h)

        // 1. Primary segmentation: paper-score threshold combining Otsu + border-background model
        val borderStats = computeBorderStats(smoothedScore, w, h)
        val otsu = computeOtsuThreshold(smoothedScore)
        val primaryThresh = max(
            otsu,
            (borderStats.median + max(18, borderStats.iqr / 2 + 12)).coerceAtMost(215)
        ).coerceIn(45, 225)

        val primaryMask = BooleanArray(w * h) { idx -> smoothedScore[idx] >= primaryThresh }
        val primaryQuad = extractBestQuadFromMask(primaryMask, w, h)
        if (primaryQuad != null) return primaryQuad

        // 2. Secondary threshold: pure Otsu on paperScore (helps when page touches 1-2 borders)
        if (abs(otsu - primaryThresh) >= 10) {
            val otsuMask = BooleanArray(w * h) { idx -> smoothedScore[idx] >= otsu.coerceIn(45, 220) }
            val otsuQuad = extractBestQuadFromMask(otsuMask, w, h)
            if (otsuQuad != null) return otsuQuad
        }

        // 3. Fallback for dark document on bright desk (inverted contrast)
        val invThresh = (borderStats.median - max(24, borderStats.iqr + 16)).coerceAtLeast(30)
        if (borderStats.median > 165 && invThresh > 35) {
            val darkMask = BooleanArray(w * h) { idx -> smoothedLuma[idx] <= invThresh }
            val darkQuad = extractBestQuadFromMask(darkMask, w, h)
            if (darkQuad != null) return darkQuad
        }

        // 4. Fallback gradient-edge hull for white-on-light-desk scans with shadow border
        return detectFromGradientEnvelope(smoothedLuma, w, h)
    }

    private data class BorderStats(val median: Int, val iqr: Int)

    private fun computeBorderStats(values: IntArray, w: Int, h: Int): BorderStats {
        val hist = IntArray(256)
        val bx = max(2, w / 14)
        val by = max(2, h / 14)
        var total = 0
        for (y in 0 until h) {
            val rowOff = y * w
            val isVertBorder = y < by || y >= h - by
            if (isVertBorder) {
                for (x in 0 until w) {
                    hist[values[rowOff + x].coerceIn(0, 255)]++
                    total++
                }
            } else {
                for (x in 0 until bx) {
                    hist[values[rowOff + x].coerceIn(0, 255)]++
                    total++
                }
                for (x in (w - bx) until w) {
                    hist[values[rowOff + x].coerceIn(0, 255)]++
                    total++
                }
            }
        }
        if (total == 0) return BorderStats(128, 32)
        val q1Target = total / 4
        val medTarget = total / 2
        val q3Target = (total * 3) / 4
        var acc = 0
        var q1 = 0
        var med = 128
        var q3 = 255
        var gotQ1 = false
        var gotMed = false
        for (v in 0..255) {
            acc += hist[v]
            if (!gotQ1 && acc >= q1Target) {
                q1 = v
                gotQ1 = true
            }
            if (!gotMed && acc >= medTarget) {
                med = v
                gotMed = true
            }
            if (acc >= q3Target) {
                q3 = v
                break
            }
        }
        return BorderStats(med, (q3 - q1).coerceAtLeast(8))
    }

    private fun computeOtsuThreshold(values: IntArray): Int {
        val hist = IntArray(256)
        for (v in values) hist[v.coerceIn(0, 255)]++
        val total = values.size.toDouble()
        if (total <= 0.0) return 128

        var sum = 0.0
        for (i in 0..255) sum += i * hist[i].toDouble()

        var sumB = 0.0
        var wB = 0.0
        var maxVar = -1.0
        var threshold = 128

        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += t * hist[t].toDouble()
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val diff = mB - mF
            val between = wB * wF * diff * diff
            if (between > maxVar) {
                maxVar = between
                threshold = t
            }
        }
        return threshold
    }

    private fun boxBlur3x3(src: IntArray, w: Int, h: Int): IntArray {
        val temp = IntArray(w * h)
        val out = IntArray(w * h)
        // Horizontal 3-tap
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                temp[row + x] = (src[row + xm] + src[row + x] + src[row + xp]) / 3
            }
        }
        // Vertical 3-tap
        for (y in 0 until h) {
            val ym = max(0, y - 1) * w
            val y0 = y * w
            val yp = min(h - 1, y + 1) * w
            for (x in 0 until w) {
                out[y0 + x] = (temp[ym + x] + temp[y0 + x] + temp[yp + x]) / 3
            }
        }
        return out
    }

    private fun morphDilate3x3(src: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            val yMin = max(0, y - 1)
            val yMax = min(h - 1, y + 1)
            for (x in 0 until w) {
                val xMin = max(0, x - 1)
                val xMax = min(w - 1, x + 1)
                var hit = false
                outer@ for (ny in yMin..yMax) {
                    val row = ny * w
                    for (nx in xMin..xMax) {
                        if (src[row + nx]) {
                            hit = true
                            break@outer
                        }
                    }
                }
                out[y * w + x] = hit
            }
        }
        return out
    }

    private fun morphErode3x3(src: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            val yMin = max(0, y - 1)
            val yMax = min(h - 1, y + 1)
            for (x in 0 until w) {
                val xMin = max(0, x - 1)
                val xMax = min(w - 1, x + 1)
                var all = true
                outer@ for (ny in yMin..yMax) {
                    val row = ny * w
                    for (nx in xMin..xMax) {
                        if (!src[row + nx]) {
                            all = false
                            break@outer
                        }
                    }
                }
                out[y * w + x] = all
            }
        }
        return out
    }

    private fun extractBestQuadFromMask(rawMask: BooleanArray, w: Int, h: Int): NormalizedQuad? {
        // Morphological close (fill internal text/diagrams) then open (strip small fabric highlights)
        val closed = morphErode3x3(morphDilate3x3(rawMask, w, h), w, h)
        val cleaned = morphDilate3x3(morphErode3x3(closed, w, h), w, h)

        val totalPixels = (w * h).toFloat()
        val labels = IntArray(w * h)
        val queue = IntArray(w * h)
        var currentLabel = 0

        var bestLabel = 0
        var bestScore = -1f
        var bestArea = 0

        for (startIdx in cleaned.indices) {
            if (!cleaned[startIdx] || labels[startIdx] != 0) continue
            currentLabel++
            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            labels[startIdx] = currentLabel

            var area = 0
            var minX = w
            var maxX = 0
            var minY = h
            var maxY = 0
            var sumX = 0L
            var sumY = 0L

            while (head < tail) {
                val idx = queue[head++]
                val cy = idx / w
                val cx = idx - cy * w
                area++
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                sumX += cx
                sumY += cy

                if (cx > 0) {
                    val n = idx - 1
                    if (cleaned[n] && labels[n] == 0) {
                        labels[n] = currentLabel
                        queue[tail++] = n
                    }
                }
                if (cx + 1 < w) {
                    val n = idx + 1
                    if (cleaned[n] && labels[n] == 0) {
                        labels[n] = currentLabel
                        queue[tail++] = n
                    }
                }
                if (cy > 0) {
                    val n = idx - w
                    if (cleaned[n] && labels[n] == 0) {
                        labels[n] = currentLabel
                        queue[tail++] = n
                    }
                }
                if (cy + 1 < h) {
                    val n = idx + w
                    if (cleaned[n] && labels[n] == 0) {
                        labels[n] = currentLabel
                        queue[tail++] = n
                    }
                }
            }

            val areaFrac = area / totalPixels
            if (areaFrac < 0.11f || areaFrac > 0.96f) continue
            val bboxW = (maxX - minX + 1).coerceAtLeast(1)
            val bboxH = (maxY - minY + 1).coerceAtLeast(1)
            val rectangularity = area.toFloat() / (bboxW * bboxH).toFloat()
            if (rectangularity < 0.45f) continue

            val centroidX = (sumX.toFloat() / area) / w
            val centroidY = (sumY.toFloat() / area) / h
            val centerDist = hypot(centroidX - 0.5f, centroidY - 0.5f)
            val centralityWeight = (1.25f - centerDist).coerceIn(0.4f, 1.25f)
            val score = areaFrac * rectangularity * centralityWeight
            if (score > bestScore) {
                bestScore = score
                bestLabel = currentLabel
                bestArea = area
            }
        }

        if (bestLabel == 0 || bestArea < 40) return null

        val boundary = ArrayList<PointI>(512)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val idx = row + x
                if (labels[idx] != bestLabel) continue
                val isEdge = x == 0 || x == w - 1 || y == 0 || y == h - 1 ||
                    labels[idx - 1] != bestLabel ||
                    labels[idx + 1] != bestLabel ||
                    labels[idx - w] != bestLabel ||
                    labels[idx + w] != bestLabel
                if (isEdge) boundary.add(PointI(x, y))
            }
        }
        return fitQuadFromBoundaryPoints(boundary, w, h, bestArea.toFloat())
    }

    private fun detectFromGradientEnvelope(luma: IntArray, w: Int, h: Int): NormalizedQuad? {
        val grad = IntArray(w * h)
        var maxG = 1
        for (y in 1 until h - 1) {
            val rPrev = (y - 1) * w
            val rCurr = y * w
            val rNext = (y + 1) * w
            for (x in 1 until w - 1) {
                val gx = -luma[rPrev + x - 1] + luma[rPrev + x + 1] -
                    2 * luma[rCurr + x - 1] + 2 * luma[rCurr + x + 1] -
                    luma[rNext + x - 1] + luma[rNext + x + 1]
                val gy = -luma[rPrev + x - 1] - 2 * luma[rPrev + x] - luma[rPrev + x + 1] +
                    luma[rNext + x - 1] + 2 * luma[rNext + x] + luma[rNext + x + 1]
                val mag = (abs(gx) + abs(gy)) shr 2
                grad[rCurr + x] = mag
                if (mag > maxG) maxG = mag
            }
        }
        if (maxG < 28) return null

        val edgeThresh = max(24, (maxG * 0.28f).toInt())
        val strongPoints = ArrayList<PointI>(1024)
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                if (grad[row + x] >= edgeThresh) {
                    strongPoints.add(PointI(x, y))
                }
            }
        }
        if (strongPoints.size < 40) return null
        return fitQuadFromBoundaryPoints(strongPoints, w, h, expectedComponentArea = -1f)
    }

    private fun fitQuadFromBoundaryPoints(
        points: List<PointI>,
        w: Int,
        h: Int,
        expectedComponentArea: Float
    ): NormalizedQuad? {
        if (points.size < 12) return null
        val hull = computeConvexHull(points)
        if (hull.size < 4) return null

        val hullArea = polygonArea(hull)
        val totalArea = (w * h).toFloat()
        if (hullArea / totalArea < 0.11f || hullArea / totalArea > 0.97f) return null
        if (expectedComponentArea > 0f && (expectedComponentArea / hullArea) < 0.58f) return null

        // Initialize 4 corners via extreme projections on the convex hull
        var i0 = 0
        var i1 = 0
        var i2 = 0
        var i3 = 0
        var minSum = Int.MAX_VALUE
        var maxSum = Int.MIN_VALUE
        var minDiff = Int.MAX_VALUE
        var maxDiff = Int.MIN_VALUE

        for (i in hull.indices) {
            val p = hull[i]
            val sum = p.x + p.y
            val diff = p.x - p.y
            if (sum < minSum) {
                minSum = sum
                i0 = i
            }
            if (diff > maxDiff) {
                maxDiff = diff
                i1 = i
            }
            if (sum > maxSum) {
                maxSum = sum
                i2 = i
            }
            if (diff < minDiff) {
                minDiff = diff
                i3 = i
            }
        }

        // Greedy max-area inscribed quadrilateral refinement over convex hull vertices (2 passes)
        val corners = intArrayOf(i0, i1, i2, i3)
        repeat(2) {
            for (slot in 0 until 4) {
                var bestIdx = corners[slot]
                var bestArea = quadArea(
                    hull[corners[0]],
                    hull[corners[1]],
                    hull[corners[2]],
                    hull[corners[3]]
                )
                for (cand in hull.indices) {
                    if (cand == corners[0] || cand == corners[1] || cand == corners[2] || cand == corners[3]) continue
                    val old = corners[slot]
                    corners[slot] = cand
                    val area = quadArea(
                        hull[corners[0]],
                        hull[corners[1]],
                        hull[corners[2]],
                        hull[corners[3]]
                    )
                    if (area > bestArea) {
                        bestArea = area
                        bestIdx = cand
                    }
                    corners[slot] = old
                }
                corners[slot] = bestIdx
            }
        }

        val ordered = orderCornersClockwise(
            listOf(hull[corners[0]], hull[corners[1]], hull[corners[2]], hull[corners[3]])
        )
        val fittedArea = quadArea(ordered[0], ordered[1], ordered[2], ordered[3])
        if (hullArea <= 1f || (fittedArea / hullArea) < 0.72f) return null

        val invW = 1f / (w - 1).coerceAtLeast(1).toFloat()
        val invH = 1f / (h - 1).coerceAtLeast(1).toFloat()
        val quad = NormalizedQuad(
            tlX = (ordered[0].x * invW).coerceIn(0f, 1f),
            tlY = (ordered[0].y * invH).coerceIn(0f, 1f),
            trX = (ordered[1].x * invW).coerceIn(0f, 1f),
            trY = (ordered[1].y * invH).coerceIn(0f, 1f),
            brX = (ordered[2].x * invW).coerceIn(0f, 1f),
            brY = (ordered[2].y * invH).coerceIn(0f, 1f),
            blX = (ordered[3].x * invW).coerceIn(0f, 1f),
            blY = (ordered[3].y * invH).coerceIn(0f, 1f)
        ).clamped()

        if (!quad.isValidConvex()) return null
        val frac = quad.areaFraction()
        if (frac < 0.11f || frac > 0.96f) return null
        return quad
    }

    /**
     * Andrew's monotone chain 2D convex hull in O(N log N).
     */
    private fun computeConvexHull(points: List<PointI>): List<PointI> {
        val sorted = points.sortedWith(compareBy<PointI> { it.x }.thenBy { it.y })
        val lower = ArrayList<PointI>(64)
        for (p in sorted) {
            while (lower.size >= 2 && crossI(lower[lower.size - 2], lower[lower.size - 1], p) <= 0L) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<PointI>(64)
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && crossI(upper[upper.size - 2], upper[upper.size - 1], p) <= 0L) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        if (lower.isNotEmpty()) lower.removeAt(lower.size - 1)
        if (upper.isNotEmpty()) upper.removeAt(upper.size - 1)
        lower.addAll(upper)
        return lower
    }

    private fun orderCornersClockwise(pts: List<PointI>): List<PointI> {
        // Sort by polar angle around centroid (clockwise in Y-down image space = increasing atan2)
        val cx = pts.map { it.x }.average()
        val cy = pts.map { it.y }.average()
        val cyclic = pts.sortedBy { kotlin.math.atan2(it.y - cy, it.x - cx) }
        // Rotate cyclic list so index 0 is Top-Left (minimum x + y)
        var tlIdx = 0
        var bestSum = Int.MAX_VALUE
        for (i in cyclic.indices) {
            val s = cyclic[i].x + cyclic[i].y
            if (s < bestSum) {
                bestSum = s
                tlIdx = i
            }
        }
        return List(4) { offset -> cyclic[(tlIdx + offset) % 4] }
    }

    private fun crossI(o: PointI, a: PointI, b: PointI): Long {
        return (a.x - o.x).toLong() * (b.y - o.y).toLong() -
            (a.y - o.y).toLong() * (b.x - o.x).toLong()
    }

    private fun polygonArea(poly: List<PointI>): Float {
        if (poly.size < 3) return 0f
        var sum = 0L
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            sum += a.x.toLong() * b.y.toLong() - b.x.toLong() * a.y.toLong()
        }
        return abs(sum) * 0.5f
    }

    private fun quadArea(p0: PointI, p1: PointI, p2: PointI, p3: PointI): Float {
        val sum = (p0.x.toLong() * p1.y.toLong() - p1.x.toLong() * p0.y.toLong()) +
            (p1.x.toLong() * p2.y.toLong() - p2.x.toLong() * p1.y.toLong()) +
            (p2.x.toLong() * p3.y.toLong() - p3.x.toLong() * p2.y.toLong()) +
            (p3.x.toLong() * p0.y.toLong() - p0.x.toLong() * p3.y.toLong())
        return abs(sum) * 0.5f
    }

    companion object {
        private const val TARGET_LONG_EDGE = 160
    }
}
