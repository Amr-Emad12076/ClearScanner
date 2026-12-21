package com.clearscanner.app.domain.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadStabilityTrackerTest {

    private fun baseQuad(offset: Float = 0f): DocumentQuad = DocumentQuad(
        topLeft = NormalizedPoint(0.10f + offset, 0.10f),
        topRight = NormalizedPoint(0.90f, 0.10f),
        bottomRight = NormalizedPoint(0.90f, 0.90f),
        bottomLeft = NormalizedPoint(0.10f, 0.90f),
    )

    @Test
    fun update_smooths4StableFramesAndTriggersAutoCaptureOnFourthFrame() {
        val tracker = QuadStabilityTracker(windowSize = 4, maxCornerDrift = 0.035f, autoCaptureCooldownMs = 1_500L)

        val s1 = tracker.update(baseQuad(0.00f), 1_000L)
        assertEquals(1, s1.stableFrameCount)
        assertFalse(s1.shouldAutoCapture)

        val s2 = tracker.update(baseQuad(0.01f), 1_100L)
        assertEquals(2, s2.stableFrameCount)
        assertFalse(s2.shouldAutoCapture)

        val s3 = tracker.update(baseQuad(0.02f), 1_200L)
        assertEquals(3, s3.stableFrameCount)
        assertFalse(s3.shouldAutoCapture)

        val s4 = tracker.update(baseQuad(0.01f), 1_300L)
        assertEquals(4, s4.stableFrameCount)
        assertEquals(1f, s4.stabilityProgress, 1e-4f)
        assertTrue(s4.shouldAutoCapture)
        assertNotNull(s4.smoothedQuad)
        // Average of (0.10, 0.11, 0.12, 0.11) == 0.11
        assertEquals(0.11f, s4.smoothedQuad!!.topLeft.x, 1e-4f)
    }

    @Test
    fun update_resetsWindowOnLargeJitterOrDropout() {
        val tracker = QuadStabilityTracker(windowSize = 4, maxCornerDrift = 0.035f, autoCaptureCooldownMs = 1_500L)

        tracker.update(baseQuad(0.00f), 1_000L)
        tracker.update(baseQuad(0.01f), 1_100L)
        // Large corner jump exceeds maxCornerDrift (0.035)
        val afterJump = tracker.update(baseQuad(0.20f), 1_200L)
        assertEquals(1, afterJump.stableFrameCount)
        assertFalse(afterJump.shouldAutoCapture)

        // Null frame clears detection cleanly
        val afterNull = tracker.update(null, 1_300L)
        assertNull(afterNull.smoothedQuad)
        assertEquals(0, afterNull.stableFrameCount)
        assertFalse(afterNull.shouldAutoCapture)
    }

    @Test
    fun update_respectsAutoCaptureCooldown() {
        val tracker = QuadStabilityTracker(windowSize = 4, maxCornerDrift = 0.035f, autoCaptureCooldownMs = 1_500L)

        // First auto capture at t = 1_300
        repeat(4) { i ->
            tracker.update(baseQuad(0f), 1_000L + (i * 100L))
        }

        // Next 4 stable frames inside cooldown window (t = 1_800 < 1_300 + 1_500) must NOT capture.
        var lastState = tracker.update(baseQuad(0f), 1_500L)
        for (i in 1..3) {
            lastState = tracker.update(baseQuad(0f), 1_500L + (i * 100L))
        }
        assertFalse(lastState.shouldAutoCapture)

        // After cooldown elapses (t = 3_000 >= 2_800), auto capture fires again.
        val afterCooldown = tracker.update(baseQuad(0f), 3_000L)
        assertTrue(afterCooldown.shouldAutoCapture)
    }
}
