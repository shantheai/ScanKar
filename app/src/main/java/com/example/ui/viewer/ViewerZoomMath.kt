package com.example.ui.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * NEW-06 & NEW-07: Pure geometry helpers for DocumentViewer zoom/pan calculations.
 * Ensures double-tap zoom anchors at the user's tap focal point and pan offsets stay bounded
 * strictly to the ContentScale.Fit rendered image rectangle rather than the outer container.
 */
object ViewerZoomMath {

    /**
     * Computes the actual rendered image size inside [containerWidth] x [containerHeight] under
     * ContentScale.Fit. Falls back to the container size when intrinsic image dimensions are unknown.
     */
    fun computeFittedImageSize(
        containerWidth: Float,
        containerHeight: Float,
        imageWidth: Int,
        imageHeight: Int
    ): Size {
        if (containerWidth <= 0f || containerHeight <= 0f) return Size.Zero
        if (imageWidth <= 0 || imageHeight <= 0) return Size(containerWidth, containerHeight)
        val imageAspect = imageWidth.toFloat() / imageHeight.toFloat()
        val containerAspect = containerWidth / containerHeight
        return if (imageAspect > containerAspect) {
            val fittedW = containerWidth
            val fittedH = (containerWidth / imageAspect).coerceAtMost(containerHeight)
            Size(fittedW, fittedH)
        } else {
            val fittedH = containerHeight
            val fittedW = (containerHeight * imageAspect).coerceAtMost(containerWidth)
            Size(fittedW, fittedH)
        }
    }

    /**
     * NEW-07: Computes maximum allowable horizontal and vertical pan offsets so a scaled
     * ContentScale.Fit image can never be dragged past its own edges into empty letterbox space.
     */
    fun computePanBounds(
        containerWidth: Float,
        containerHeight: Float,
        fittedSize: Size,
        scale: Float
    ): Offset {
        if (scale <= 1f || containerWidth <= 0f || containerHeight <= 0f) return Offset.Zero
        val maxX = ((fittedSize.width * scale - containerWidth) / 2f).coerceAtLeast(0f)
        val maxY = ((fittedSize.height * scale - containerHeight) / 2f).coerceAtLeast(0f)
        return Offset(maxX, maxY)
    }

    /**
     * NEW-06: Computes the clamped pan offset that keeps [tapOffset] visually stationary when
     * zooming from 1x to [targetScale] around the container center.
     */
    fun computeDoubleTapOffset(
        tapOffset: Offset,
        containerWidth: Float,
        containerHeight: Float,
        fittedSize: Size,
        targetScale: Float
    ): Offset {
        if (targetScale <= 1f || containerWidth <= 0f || containerHeight <= 0f) return Offset.Zero
        val centerX = containerWidth / 2f
        val centerY = containerHeight / 2f
        val rawX = (centerX - tapOffset.x) * (targetScale - 1f)
        val rawY = (centerY - tapOffset.y) * (targetScale - 1f)
        val bounds = computePanBounds(containerWidth, containerHeight, fittedSize, targetScale)
        return Offset(
            x = rawX.coerceIn(-bounds.x, bounds.x),
            y = rawY.coerceIn(-bounds.y, bounds.y)
        )
    }
}
