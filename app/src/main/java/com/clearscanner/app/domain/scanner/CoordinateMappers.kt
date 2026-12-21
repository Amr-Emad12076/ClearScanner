package com.clearscanner.app.domain.scanner

import kotlin.math.max
import kotlin.math.min

data class ViewRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

data class ViewPoint(
    val x: Float,
    val y: Float,
)

/**
 * Exact 1:1 coordinate mapper matching Compose ContentScale.Fit.
 * Maps between normalized image coordinates [0..1] and view pixel coordinates.
 */
class FitCoordinateMapper(
    imageWidth: Float,
    imageHeight: Float,
    containerWidth: Float,
    containerHeight: Float,
) {
    val contentRect: ViewRect = run {
        if (imageWidth <= 0f || imageHeight <= 0f || containerWidth <= 0f || containerHeight <= 0f) {
            ViewRect(0f, 0f, 0f, 0f)
        } else {
            val scale = min(containerWidth / imageWidth, containerHeight / imageHeight)
            val drawnWidth = imageWidth * scale
            val drawnHeight = imageHeight * scale
            ViewRect(
                left = (containerWidth - drawnWidth) * 0.5f,
                top = (containerHeight - drawnHeight) * 0.5f,
                width = drawnWidth,
                height = drawnHeight,
            )
        }
    }

    fun normalizedToView(point: NormalizedPoint): ViewPoint = ViewPoint(
        x = contentRect.left + (point.x * contentRect.width),
        y = contentRect.top + (point.y * contentRect.height),
    )

    fun viewToNormalized(point: ViewPoint): NormalizedPoint {
        if (contentRect.width <= 0f || contentRect.height <= 0f) {
            return NormalizedPoint(0f, 0f)
        }
        val nx = ((point.x - contentRect.left) / contentRect.width).coerceIn(0f, 1f)
        val ny = ((point.y - contentRect.top) / contentRect.height).coerceIn(0f, 1f)
        return NormalizedPoint(nx, ny)
    }
}

/**
 * Exact coordinate mapper matching CameraX PreviewView.ScaleType.FILL_CENTER.
 * Accounts for center-cropping when sensor and screen aspect ratios differ.
 */
class FillCenterCoordinateMapper(
    uprightImageWidth: Float,
    uprightImageHeight: Float,
    containerWidth: Float,
    containerHeight: Float,
) {
    val contentRect: ViewRect = run {
        if (uprightImageWidth <= 0f || uprightImageHeight <= 0f || containerWidth <= 0f || containerHeight <= 0f) {
            ViewRect(0f, 0f, 0f, 0f)
        } else {
            val scale = max(containerWidth / uprightImageWidth, containerHeight / uprightImageHeight)
            val drawnWidth = uprightImageWidth * scale
            val drawnHeight = uprightImageHeight * scale
            ViewRect(
                left = (containerWidth - drawnWidth) * 0.5f,
                top = (containerHeight - drawnHeight) * 0.5f,
                width = drawnWidth,
                height = drawnHeight,
            )
        }
    }

    fun normalizedToView(point: NormalizedPoint): ViewPoint = ViewPoint(
        x = contentRect.left + (point.x * contentRect.width),
        y = contentRect.top + (point.y * contentRect.height),
    )
}
