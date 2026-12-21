package com.clearscanner.app.domain.scanner

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

data class NormalizedPoint(
    val x: Float,
    val y: Float,
) {
    fun clamped(): NormalizedPoint = NormalizedPoint(
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f),
    )
}

data class DocumentQuad(
    val topLeft: NormalizedPoint,
    val topRight: NormalizedPoint,
    val bottomRight: NormalizedPoint,
    val bottomLeft: NormalizedPoint,
) {
    fun asList(): List<NormalizedPoint> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun clamped(): DocumentQuad = DocumentQuad(
        topLeft = topLeft.clamped(),
        topRight = topRight.clamped(),
        bottomRight = bottomRight.clamped(),
        bottomLeft = bottomLeft.clamped(),
    )

    companion object {
        val FULL_FRAME = DocumentQuad(
            topLeft = NormalizedPoint(0f, 0f),
            topRight = NormalizedPoint(1f, 0f),
            bottomRight = NormalizedPoint(1f, 1f),
            bottomLeft = NormalizedPoint(0f, 1f),
        )

        /**
         * Deterministically orders 4 arbitrary corners as top-left, top-right,
         * bottom-right, bottom-left using coordinate sums and differences.
         */
        fun orderCorners(points: List<NormalizedPoint>): DocumentQuad {
            require(points.size == 4) { "Expected exactly 4 corners, got ${points.size}" }

            // Sort by centroid angle if sum/diff indices collide (e.g., diamond shapes).
            val remaining = points.toMutableList()
            val topLeft = remaining.minBy { it.x + it.y }
            remaining.remove(topLeft)
            val bottomRight = remaining.maxBy { it.x + it.y }
            remaining.remove(bottomRight)
            val topRight = remaining.minBy { it.y - it.x }
            remaining.remove(topRight)
            val bottomLeft = remaining.single()

            return DocumentQuad(
                topLeft = topLeft,
                topRight = topRight,
                bottomRight = bottomRight,
                bottomLeft = bottomLeft,
            )
        }

        fun area(quad: DocumentQuad): Float {
            val pts = quad.asList()
            var sum = 0f
            for (i in pts.indices) {
                val curr = pts[i]
                val next = pts[(i + 1) % pts.size]
                sum += (curr.x * next.y) - (next.x * curr.y)
            }
            return abs(sum) * 0.5f
        }

        fun isConvex(quad: DocumentQuad): Boolean {
            val pts = quad.asList()
            var sign = 0
            for (i in pts.indices) {
                val p0 = pts[i]
                val p1 = pts[(i + 1) % 4]
                val p2 = pts[(i + 2) % 4]
                val cross = ((p1.x - p0.x) * (p2.y - p1.y)) - ((p1.y - p0.y) * (p2.x - p1.x))
                if (abs(cross) < 1e-6f) return false
                val currentSign = if (cross > 0f) 1 else -1
                if (sign == 0) {
                    sign = currentSign
                } else if (sign != currentSign) {
                    return false
                }
            }
            return true
        }

        fun hasReasonableAngles(
            quad: DocumentQuad,
            minAngleDeg: Float = 45f,
            maxAngleDeg: Float = 135f,
        ): Boolean {
            val pts = quad.asList()
            for (i in pts.indices) {
                val prev = pts[(i + 3) % 4]
                val curr = pts[i]
                val next = pts[(i + 1) % 4]
                val v1x = prev.x - curr.x
                val v1y = prev.y - curr.y
                val v2x = next.x - curr.x
                val v2y = next.y - curr.y
                val denom = hypot(v1x, v1y) * hypot(v2x, v2y)
                if (denom < 1e-6f) return false
                val cosTheta = (((v1x * v2x) + (v1y * v2y)) / denom).coerceIn(-1f, 1f)
                val angleDeg = Math.toDegrees(acos(cosTheta.toDouble())).toFloat()
                if (angleDeg < minAngleDeg || angleDeg > maxAngleDeg) return false
            }
            return true
        }

        fun boundingBoxArea(quad: DocumentQuad): Float {
            val pts = quad.asList()
            val minX = pts.minOf { it.x }
            val maxX = pts.maxOf { it.x }
            val minY = pts.minOf { it.y }
            val maxY = pts.maxOf { it.y }
            return ((maxX - minX).coerceAtLeast(0f)) * ((maxY - minY).coerceAtLeast(0f))
        }

        fun isValid(
            quad: DocumentQuad,
            minArea: Float = DocumentEnhancementMath.MIN_CROP_AREA_FRACTION,
            maxArea: Float = 0.98f,
        ): Boolean {
            val pts = quad.asList()
            if (pts.any { !it.x.isFinite() || !it.y.isFinite() || it.x < -0.02f || it.x > 1.02f || it.y < -0.02f || it.y > 1.02f }) {
                return false
            }
            val quadArea = area(quad)
            val bboxArea = boundingBoxArea(quad)
            return quadArea in minArea..maxArea &&
                bboxArea >= DocumentEnhancementMath.MIN_CROP_BBOX_AREA_FRACTION &&
                isConvex(quad) &&
                hasReasonableAngles(quad)
        }

        /**
         * Rotates normalized coordinates clockwise by 0/90/180/270 degrees
         * (matching Android sensor imageProxy.imageInfo.rotationDegrees).
         */
        fun rotateClockwise(quad: DocumentQuad, degrees: Int): DocumentQuad {
            val normalizedDegrees = ((degrees % 360) + 360) % 360
            if (normalizedDegrees == 0) return quad
            val rotated = quad.asList().map { pt ->
                when (normalizedDegrees) {
                    90 -> NormalizedPoint(x = 1f - pt.y, y = pt.x)
                    180 -> NormalizedPoint(x = 1f - pt.x, y = 1f - pt.y)
                    270 -> NormalizedPoint(x = pt.y, y = 1f - pt.x)
                    else -> pt
                }
            }
            return orderCorners(rotated)
        }

        fun maxCornerDelta(a: DocumentQuad, b: DocumentQuad): Float {
            val listA = a.asList()
            val listB = b.asList()
            var maxDist = 0f
            for (i in 0 until 4) {
                val dist = hypot(listA[i].x - listB[i].x, listA[i].y - listB[i].y)
                if (dist > maxDist) maxDist = dist
            }
            return maxDist
        }
    }
}
