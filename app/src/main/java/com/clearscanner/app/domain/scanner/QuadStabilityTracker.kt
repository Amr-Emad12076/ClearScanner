package com.clearscanner.app.domain.scanner

data class QuadStabilityState(
    val smoothedQuad: DocumentQuad?,
    val stableFrameCount: Int,
    val stabilityProgress: Float,
    val shouldAutoCapture: Boolean,
)

/**
 * 4-frame sliding-window corner smoother that eliminates single-frame jitter
 * and gates optional Auto capture on stable consecutive detections.
 */
class QuadStabilityTracker(
    private val windowSize: Int = DEFAULT_WINDOW_SIZE,
    private val maxCornerDrift: Float = DEFAULT_MAX_CORNER_DRIFT,
    private val autoCaptureCooldownMs: Long = DEFAULT_COOLDOWN_MS,
) {
    private val history = ArrayDeque<DocumentQuad>(windowSize)
    private var lastAutoCaptureMs: Long = Long.MIN_VALUE / 2

    fun update(detectedQuad: DocumentQuad?, timestampMs: Long): QuadStabilityState {
        if (detectedQuad == null) {
            history.clear()
            return QuadStabilityState(
                smoothedQuad = null,
                stableFrameCount = 0,
                stabilityProgress = 0f,
                shouldAutoCapture = false,
            )
        }

        val previous = history.lastOrNull()
        if (previous != null && DocumentQuad.maxCornerDelta(previous, detectedQuad) > maxCornerDrift) {
            history.clear()
        }

        if (history.size == windowSize) {
            history.removeFirst()
        }
        history.addLast(detectedQuad)

        val smoothed = averageQuads(history)
        val count = history.size
        val progress = (count.toFloat() / windowSize.toFloat()).coerceIn(0f, 1f)
        val cooldownElapsed = (timestampMs - lastAutoCaptureMs) >= autoCaptureCooldownMs
        val shouldCapture = count >= windowSize && cooldownElapsed

        if (shouldCapture) {
            lastAutoCaptureMs = timestampMs
            history.clear()
        }

        return QuadStabilityState(
            smoothedQuad = smoothed,
            stableFrameCount = count,
            stabilityProgress = progress,
            shouldAutoCapture = shouldCapture,
        )
    }

    fun notifyManualCapture(timestampMs: Long) {
        lastAutoCaptureMs = timestampMs
        history.clear()
    }

    fun reset() {
        history.clear()
        lastAutoCaptureMs = Long.MIN_VALUE / 2
    }

    private fun averageQuads(quads: Collection<DocumentQuad>): DocumentQuad {
        var tlX = 0f
        var tlY = 0f
        var trX = 0f
        var trY = 0f
        var brX = 0f
        var brY = 0f
        var blX = 0f
        var blY = 0f
        val n = quads.size.toFloat()
        for (q in quads) {
            tlX += q.topLeft.x
            tlY += q.topLeft.y
            trX += q.topRight.x
            trY += q.topRight.y
            brX += q.bottomRight.x
            brY += q.bottomRight.y
            blX += q.bottomLeft.x
            blY += q.bottomLeft.y
        }
        return DocumentQuad(
            topLeft = NormalizedPoint(tlX / n, tlY / n),
            topRight = NormalizedPoint(trX / n, trY / n),
            bottomRight = NormalizedPoint(brX / n, brY / n),
            bottomLeft = NormalizedPoint(blX / n, blY / n),
        )
    }

    companion object {
        const val DEFAULT_WINDOW_SIZE = 4
        const val DEFAULT_MAX_CORNER_DRIFT = 0.035f
        const val DEFAULT_COOLDOWN_MS = 1_500L
    }
}
