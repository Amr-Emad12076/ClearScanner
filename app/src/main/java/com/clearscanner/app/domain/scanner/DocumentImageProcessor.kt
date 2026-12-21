package com.clearscanner.app.domain.scanner

interface DocumentImageProcessor {
    fun isAvailable(): Boolean

    suspend fun detectQuadFromFile(
        imagePath: String,
        strictGalleryMode: Boolean = false,
    ): DocumentQuad?

    /**
     * Warps perspective and applies rotation once into a cached intermediate JPEG
     * so switching filters afterwards is instant without re-warping.
     */
    suspend fun warpAndRotateToFile(
        originalPath: String,
        quad: DocumentQuad,
        rotationDegrees: Int,
        outputPath: String,
        maxLongEdge: Int = 2000,
        jpegQuality: Int = 92,
    ): Pair<Int, Int>

    /**
     * Applies one of the 4 strictly separate filter pipelines directly to a cached warped JPEG.
     */
    suspend fun applyFilterToFile(
        warpedPath: String,
        filter: ScanFilter,
        highContrast: Boolean = false,
        outputPath: String,
        jpegQuality: Int = 84,
    ): Pair<Int, Int>
}
