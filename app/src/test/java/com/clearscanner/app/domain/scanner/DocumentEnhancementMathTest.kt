package com.clearscanner.app.domain.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentEnhancementMathTest {

    @Test
    fun buildMagicColorLut_clipsBackgroundWhiteAndPullsFadedInkDark() {
        val lut = DocumentEnhancementMath.buildMagicColorLut(
            blackPoint = DocumentEnhancementMath.MAGIC_STANDARD_BLACK_POINT,
            whitePoint = DocumentEnhancementMath.MAGIC_STANDARD_WHITE_POINT,
            gamma = DocumentEnhancementMath.MAGIC_STANDARD_GAMMA,
        )
        assertEquals(256, lut.size)

        fun map(v: Int) = lut[v].toInt() and 0xFF

        // Dark ink <= 65 clips to pure 0 (deep black).
        assertEquals(0, map(0))
        assertEquals(0, map(65))
        // Bright paper >= 225 clips to pure 255 (pure white).
        assertEquals(255, map(225))
        assertEquals(255, map(255))
        // Faded photocopy gray text (L=140) is pulled strongly dark (< 90).
        assertTrue("Expected faded text 140 < 90, got ${map(140)}", map(140) < 90)
        // Normal dark gray text (L=110) is pulled near jet black (< 40).
        assertTrue("Expected ink 110 < 40, got ${map(110)}", map(110) < 40)

        // Strictly non-decreasing monotonicity.
        for (i in 1..255) {
            assertTrue("LUT not monotonic at $i", map(i) >= map(i - 1))
        }
    }

    @Test
    fun buildMagicColorLut_highContrastPullsMidtonesDarkerThanStandard() {
        val std = DocumentEnhancementMath.buildMagicColorLut(
            blackPoint = DocumentEnhancementMath.MAGIC_STANDARD_BLACK_POINT,
            whitePoint = DocumentEnhancementMath.MAGIC_STANDARD_WHITE_POINT,
            gamma = DocumentEnhancementMath.MAGIC_STANDARD_GAMMA,
        )
        val hi = DocumentEnhancementMath.buildMagicColorLut(
            blackPoint = DocumentEnhancementMath.MAGIC_HIGH_BLACK_POINT,
            whitePoint = DocumentEnhancementMath.MAGIC_HIGH_WHITE_POINT,
            gamma = DocumentEnhancementMath.MAGIC_HIGH_GAMMA,
        )
        val std145 = std[145].toInt() and 0xFF
        val hi145 = hi[145].toInt() and 0xFF
        assertTrue("Expected high-contrast 145 ($hi145) < standard ($std145)", hi145 < std145)
    }

    @Test
    fun computePercentileBoundsAndStretchLut_clipsBottom2AndTop5Percent() {
        val hist = IntArray(256)
        hist[40] = 20   // 2%
        hist[100] = 930 // 93%
        hist[210] = 50  // 5%

        val (lo, hi) = DocumentEnhancementMath.computePercentileBounds(
            histogram = hist,
            totalPixels = 1000,
            lowPercentile = 0.02f,
            highPercentile = 0.05f,
        )
        assertEquals(40, lo)
        assertEquals(210, hi)

        val stretch = DocumentEnhancementMath.buildLinearStretchLut(lo, hi)
        assertEquals(0, stretch[40].toInt() and 0xFF)
        assertEquals(255, stretch[210].toInt() and 0xFF)
        val mid = stretch[125].toInt() and 0xFF
        assertTrue("Expected mid near 128, got $mid", mid in 120..136)
    }

    @Test
    fun isSafeDocumentCrop_rejectsSmallOrTextCuttingOrFlatInnerCrops() {
        val goodOuterCrop = CropEdgeMetrics(
            quadAreaFraction = 0.62f,
            bboxAreaFraction = 0.68f,
            insetEdgeCount = 4,
            maxBorderInkCutDensity = 0.04f,
            meanInsideOutsideBrightnessDelta = 42f,
        )
        assertTrue(DocumentEnhancementMath.isSafeDocumentCrop(goodOuterCrop, strictGalleryMode = false))
        assertTrue(DocumentEnhancementMath.isSafeDocumentCrop(goodOuterCrop, strictGalleryMode = true))

        // Inner table < 35% area
        assertFalse(
            DocumentEnhancementMath.isSafeDocumentCrop(
                goodOuterCrop.copy(quadAreaFraction = 0.28f),
                strictGalleryMode = false,
            ),
        )
        // Narrow bounding box < 35%
        assertFalse(
            DocumentEnhancementMath.isSafeDocumentCrop(
                goodOuterCrop.copy(bboxAreaFraction = 0.30f),
                strictGalleryMode = false,
            ),
        )
        // Edge slices through Arabic text/table lines
        assertFalse(
            DocumentEnhancementMath.isSafeDocumentCrop(
                goodOuterCrop.copy(maxBorderInkCutDensity = 0.25f),
                strictGalleryMode = false,
            ),
        )
        // Flat white-on-white inner ornate border on gallery form
        assertFalse(
            DocumentEnhancementMath.isSafeDocumentCrop(
                goodOuterCrop.copy(meanInsideOutsideBrightnessDelta = 8f),
                strictGalleryMode = true,
            ),
        )
    }
}
