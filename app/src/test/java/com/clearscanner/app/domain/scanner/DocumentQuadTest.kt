package com.clearscanner.app.domain.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentQuadTest {

    @Test
    fun orderCorners_ordersShuffledPointsDeterministically() {
        val tl = NormalizedPoint(0.10f, 0.12f)
        val tr = NormalizedPoint(0.88f, 0.15f)
        val br = NormalizedPoint(0.92f, 0.90f)
        val bl = NormalizedPoint(0.08f, 0.85f)

        val ordered = DocumentQuad.orderCorners(listOf(br, bl, tr, tl))
        assertEquals(tl, ordered.topLeft)
        assertEquals(tr, ordered.topRight)
        assertEquals(br, ordered.bottomRight)
        assertEquals(bl, ordered.bottomLeft)
    }

    @Test
    fun areaAndValidation_acceptValidOuterDocumentQuad() {
        val quad = DocumentQuad(
            topLeft = NormalizedPoint(0.15f, 0.10f),
            topRight = NormalizedPoint(0.85f, 0.12f),
            bottomRight = NormalizedPoint(0.88f, 0.90f),
            bottomLeft = NormalizedPoint(0.12f, 0.88f),
        )
        assertTrue(DocumentQuad.isConvex(quad))
        assertTrue(DocumentQuad.area(quad) in 0.50f..0.65f)
        assertTrue(DocumentQuad.boundingBoxArea(quad) > 0.55f)
        assertTrue(DocumentQuad.isValid(quad))
    }

    @Test
    fun isValid_rejectsInnerTableUnder35PercentAndConcaveQuad() {
        // 0.45 * 0.45 = 0.2025 (< 0.35 minimum crop threshold)
        val innerTable = DocumentQuad(
            topLeft = NormalizedPoint(0.25f, 0.25f),
            topRight = NormalizedPoint(0.70f, 0.25f),
            bottomRight = NormalizedPoint(0.70f, 0.70f),
            bottomLeft = NormalizedPoint(0.25f, 0.70f),
        )
        assertFalse(DocumentQuad.isValid(innerTable))

        val concave = DocumentQuad(
            topLeft = NormalizedPoint(0.1f, 0.1f),
            topRight = NormalizedPoint(0.9f, 0.1f),
            bottomRight = NormalizedPoint(0.4f, 0.4f),
            bottomLeft = NormalizedPoint(0.1f, 0.9f),
        )
        assertFalse(DocumentQuad.isConvex(concave))
        assertFalse(DocumentQuad.isValid(concave))
    }

    @Test
    fun rotateClockwise_maps90DegreesAccurately() {
        val quad = DocumentQuad(
            topLeft = NormalizedPoint(0.1f, 0.2f),
            topRight = NormalizedPoint(0.8f, 0.2f),
            bottomRight = NormalizedPoint(0.8f, 0.9f),
            bottomLeft = NormalizedPoint(0.1f, 0.9f),
        )
        val rotated90 = DocumentQuad.rotateClockwise(quad, 90)
        assertEquals(0.8f, rotated90.topRight.x, 1e-4f)
        assertEquals(0.1f, rotated90.topRight.y, 1e-4f)
        assertEquals(0.1f, rotated90.topLeft.x, 1e-4f)
        assertEquals(0.1f, rotated90.topLeft.y, 1e-4f)
    }

    @Test
    fun maxCornerDelta_computesEuclideanDistance() {
        val a = DocumentQuad.FULL_FRAME
        val b = a.copy(topLeft = NormalizedPoint(0.03f, 0.04f))
        assertEquals(0.05f, DocumentQuad.maxCornerDelta(a, b), 1e-4f)
    }
}
