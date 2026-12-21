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
    fun areaAndValidation_acceptValidDocumentQuad() {
        val quad = DocumentQuad(
            topLeft = NormalizedPoint(0.15f, 0.10f),
            topRight = NormalizedPoint(0.85f, 0.12f),
            bottomRight = NormalizedPoint(0.88f, 0.90f),
            bottomLeft = NormalizedPoint(0.12f, 0.88f),
        )
        assertTrue(DocumentQuad.isConvex(quad))
        assertTrue(DocumentQuad.area(quad) in 0.50f..0.65f)
        assertTrue(DocumentQuad.isValid(quad))
    }

    @Test
    fun isValid_rejectsTinyQuadAndConcaveQuad() {
        val tiny = DocumentQuad(
            topLeft = NormalizedPoint(0.40f, 0.40f),
            topRight = NormalizedPoint(0.50f, 0.40f),
            bottomRight = NormalizedPoint(0.50f, 0.50f),
            bottomLeft = NormalizedPoint(0.40f, 0.50f),
        )
        assertFalse(DocumentQuad.isValid(tiny))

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
        // Original TL (0.1, 0.2) -> (0.8, 0.1) which becomes topRight
        assertEquals(0.8f, rotated90.topRight.x, 1e-4f)
        assertEquals(0.1f, rotated90.topRight.y, 1e-4f)
        // Original BL (0.1, 0.9) -> (0.1, 0.1) which becomes topLeft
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
