package com.example.scanner

/**
 * Pure coordinate-mapping helper for [com.example.ui.tools.PageCanvasEditorDialog].
 * Computes the exact letterboxed/pillarboxed [FittedImageRect] rendered by `ContentScale.Fit`
 * inside a container box so pointer touches and rendered strokes map 1:1 onto the underlying
 * bitmap pixels without aspect-ratio drift.
 */
data class FittedImageRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val isValid: Boolean get() = width > 0f && height > 0f
}

object CanvasCoordinateMath {

    fun computeFittedRect(
        containerWidth: Float,
        containerHeight: Float,
        imageWidth: Int,
        imageHeight: Int
    ): FittedImageRect {
        if (containerWidth <= 0f || containerHeight <= 0f) {
            return FittedImageRect(0f, 0f, 0f, 0f)
        }
        if (imageWidth <= 0 || imageHeight <= 0) {
            return FittedImageRect(0f, 0f, containerWidth, containerHeight)
        }
        val imageAspect = imageWidth.toFloat() / imageHeight.toFloat()
        val containerAspect = containerWidth / containerHeight
        return if (imageAspect > containerAspect) {
            val fittedW = containerWidth
            val fittedH = fittedW / imageAspect
            val top = (containerHeight - fittedH) / 2f
            FittedImageRect(left = 0f, top = top, width = fittedW, height = fittedH)
        } else {
            val fittedH = containerHeight
            val fittedW = fittedH * imageAspect
            val left = (containerWidth - fittedW) / 2f
            FittedImageRect(left = left, top = 0f, width = fittedW, height = fittedH)
        }
    }

    /**
     * Maps a touch offset in container coordinates to normalized `[0f..1f]` coordinates
     * within the actual fitted image area. Returns `null` if container/image rect is empty.
     */
    fun mapTouchToNormalizedImage(
        touchX: Float,
        touchY: Float,
        containerWidth: Float,
        containerHeight: Float,
        imageWidth: Int,
        imageHeight: Int
    ): Pair<Float, Float>? {
        val rect = computeFittedRect(containerWidth, containerHeight, imageWidth, imageHeight)
        if (!rect.isValid) return null
        val nx = ((touchX - rect.left) / rect.width).coerceIn(0f, 1f)
        val ny = ((touchY - rect.top) / rect.height).coerceIn(0f, 1f)
        return nx to ny
    }

    /**
     * Maps normalized `[0f..1f]` image coordinates back to container canvas coordinates
     * for on-screen stroke preview rendering.
     */
    fun mapNormalizedToCanvas(
        nx: Float,
        ny: Float,
        containerWidth: Float,
        containerHeight: Float,
        imageWidth: Int,
        imageHeight: Int
    ): Pair<Float, Float> {
        val rect = computeFittedRect(containerWidth, containerHeight, imageWidth, imageHeight)
        if (!rect.isValid) return 0f to 0f
        val x = rect.left + nx.coerceIn(0f, 1f) * rect.width
        val y = rect.top + ny.coerceIn(0f, 1f) * rect.height
        return x to y
    }
}
