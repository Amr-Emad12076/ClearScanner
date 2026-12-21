package com.clearscanner.app.domain.scanner

import org.junit.Assert.assertEquals
import org.junit.Test

class CoordinateMapperTest {

    @Test
    fun fitCoordinateMapper_centersImageAndRoundTripsAccurately() {
        // 1000x2000 portrait image inside 1000x1000 square container -> drawn rect is (250, 0, 500x1000)
        val mapper = FitCoordinateMapper(
            imageWidth = 1000f,
            imageHeight = 2000f,
            containerWidth = 1000f,
            containerHeight = 1000f,
        )
        assertEquals(250f, mapper.contentRect.left, 1e-3f)
        assertEquals(0f, mapper.contentRect.top, 1e-3f)
        assertEquals(500f, mapper.contentRect.width, 1e-3f)
        assertEquals(1000f, mapper.contentRect.height, 1e-3f)

        val original = NormalizedPoint(0.25f, 0.75f)
        val viewPt = mapper.normalizedToView(original)
        assertEquals(375f, viewPt.x, 1e-3f)
        assertEquals(750f, viewPt.y, 1e-3f)

        val roundTripped = mapper.viewToNormalized(viewPt)
        assertEquals(original.x, roundTripped.x, 1e-4f)
        assertEquals(original.y, roundTripped.y, 1e-4f)
    }

    @Test
    fun fitCoordinateMapper_clampsOutOfBoundsTouchCoordinates() {
        val mapper = FitCoordinateMapper(
            imageWidth = 1000f,
            imageHeight = 2000f,
            containerWidth = 1000f,
            containerHeight = 1000f,
        )
        val clamped = mapper.viewToNormalized(ViewPoint(x = -50f, y = 1200f))
        assertEquals(0f, clamped.x, 1e-4f)
        assertEquals(1f, clamped.y, 1e-4f)
    }

    @Test
    fun fillCenterCoordinateMapper_handlesAspectRatioCropForCameraPreview() {
        // 3:4 upright camera stream (1080x1440) inside tall 9:20 phone preview (1080x2400)
        // scale = max(1.0, 1.6667) = 1.6667 -> drawn 1800x2400 centered with left = -360
        val mapper = FillCenterCoordinateMapper(
            uprightImageWidth = 1080f,
            uprightImageHeight = 1440f,
            containerWidth = 1080f,
            containerHeight = 2400f,
        )
        assertEquals(-360f, mapper.contentRect.left, 0.1f)
        assertEquals(0f, mapper.contentRect.top, 0.1f)
        assertEquals(1800f, mapper.contentRect.width, 0.1f)
        assertEquals(2400f, mapper.contentRect.height, 0.1f)

        val center = mapper.normalizedToView(NormalizedPoint(0.5f, 0.5f))
        assertEquals(540f, center.x, 0.1f)
        assertEquals(1200f, center.y, 0.1f)
    }
}
