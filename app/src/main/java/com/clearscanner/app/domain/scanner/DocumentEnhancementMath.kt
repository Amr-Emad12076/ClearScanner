package com.clearscanner.app.domain.scanner

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin image enhancement curves, histogram percentile math,
 * and non-destructive auto-crop safety guards (zero OpenCV dependency).
 */
object DocumentEnhancementMath {
    const val MIN_CROP_AREA_FRACTION = 0.35f
    const val MIN_CROP_BBOX_AREA_FRACTION = 0.35f

    const val MAGIC_STANDARD_BLACK_POINT = 65
    const val MAGIC_STANDARD_WHITE_POINT = 225
    const val MAGIC_STANDARD_GAMMA = 1.75

    const val MAGIC_HIGH_BLACK_POINT = 85
    const val MAGIC_HIGH_WHITE_POINT = 220
    const val MAGIC_HIGH_GAMMA = 2.05

    /**
     * Builds a 256-entry unsigned byte LUT that clips bright paper background
     * to pure 255 and pulls mid-dark/faded ink strongly toward deep jet black.
     */
    fun buildMagicColorLut(
        blackPoint: Int = MAGIC_STANDARD_BLACK_POINT,
        whitePoint: Int = MAGIC_STANDARD_WHITE_POINT,
        gamma: Double = MAGIC_STANDARD_GAMMA,
    ): ByteArray {
        val bp = blackPoint.coerceIn(0, 253)
        val wp = whitePoint.coerceIn(bp + 1, 255)
        val span = (wp - bp).toDouble()
        val safeGamma = gamma.coerceAtLeast(0.1)

        return ByteArray(256) { value ->
            val mapped = when {
                value <= bp -> 0
                value >= wp -> 255
                else -> {
                    val t = (value - bp).toDouble() / span
                    (t.pow(safeGamma) * 255.0).roundToInt().coerceIn(0, 255)
                }
            }
            mapped.toByte()
        }
    }

    /**
     * Computes black/white clipping bounds from a 256-bin luminance histogram.
     */
    fun computePercentileBounds(
        histogram: IntArray,
        totalPixels: Int,
        lowPercentile: Float = 0.02f,
        highPercentile: Float = 0.05f,
    ): Pair<Int, Int> {
        require(histogram.size == 256) { "Expected 256-bin histogram, got ${histogram.size}" }
        if (totalPixels <= 0) return 0 to 255

        val lowTarget = (totalPixels * lowPercentile.coerceIn(0f, 0.45f)).toInt().coerceAtLeast(1)
        val highTarget = (totalPixels * highPercentile.coerceIn(0f, 0.45f)).toInt().coerceAtLeast(1)

        var cumulative = 0
        var lowBound = 0
        for (i in 0..255) {
            cumulative += histogram[i]
            if (cumulative >= lowTarget) {
                lowBound = i
                break
            }
        }

        cumulative = 0
        var highBound = 255
        for (i in 255 downTo 0) {
            cumulative += histogram[i]
            if (cumulative >= highTarget) {
                highBound = i
                break
            }
        }

        return if (highBound <= lowBound + 8) {
            val safeLow = lowBound.coerceAtMost(246)
            safeLow to (safeLow + 8).coerceAtMost(255)
        } else {
            lowBound to highBound
        }
    }

    /**
     * Linearly stretches [lowBound, highBound] to [0, 255].
     */
    fun buildLinearStretchLut(lowBound: Int, highBound: Int): ByteArray {
        val lo = lowBound.coerceIn(0, 254)
        val hi = highBound.coerceIn(lo + 1, 255)
        val span = (hi - lo).toDouble()

        return ByteArray(256) { value ->
            val mapped = when {
                value <= lo -> 0
                value >= hi -> 255
                else -> (((value - lo).toDouble() / span) * 255.0).roundToInt().coerceIn(0, 255)
            }
            mapped.toByte()
        }
    }

    /**
     * Evaluates whether a candidate document crop is safe to apply automatically
     * without slicing Arabic margins or locking onto inner form tables/borders.
     */
    fun isSafeDocumentCrop(
        metrics: CropEdgeMetrics,
        strictGalleryMode: Boolean = false,
    ): Boolean {
        if (metrics.quadAreaFraction < MIN_CROP_AREA_FRACTION) return false
        if (metrics.bboxAreaFraction < MIN_CROP_BBOX_AREA_FRACTION) return false

        val maxAllowedInkCut = if (strictGalleryMode) 0.14f else 0.18f
        if (metrics.maxBorderInkCutDensity > maxAllowedInkCut) return false

        if (metrics.insetEdgeCount > 0) {
            val minContrastDelta = if (strictGalleryMode) 16f else 10f
            if (metrics.meanInsideOutsideBrightnessDelta < minContrastDelta) return false
        }

        return true
    }
}

data class CropEdgeMetrics(
    val quadAreaFraction: Float,
    val bboxAreaFraction: Float,
    val insetEdgeCount: Int,
    val maxBorderInkCutDensity: Float,
    val meanInsideOutsideBrightnessDelta: Float,
)
