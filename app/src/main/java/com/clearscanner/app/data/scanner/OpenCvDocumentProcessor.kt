package com.clearscanner.app.data.scanner

import android.graphics.Bitmap
import com.clearscanner.app.domain.scanner.DocumentImageProcessor
import com.clearscanner.app.domain.scanner.DocumentQuad
import com.clearscanner.app.domain.scanner.NormalizedPoint
import com.clearscanner.app.domain.scanner.ScanFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.IOException
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Production OpenCV Android document pipeline (4.12.0, 16 KB page-size aligned):
 * - Strict Mat.release() via inline .useMat {} blocks (zero native leaks / OOM).
 * - Multi-stage edge detection: adaptive Canny -> Otsu -> CLAHE+Canny -> HSV Saturation fallback.
 * - Cached 2-stage processing (warpAndRotateToFile + fast applyFilterToFile).
 * - 4 strictly separate filter pipelines (never global adaptiveThreshold on color docs).
 */
class OpenCvDocumentProcessor : DocumentImageProcessor {

    @Volatile
    private var initialized: Boolean = false

    fun initialize(): Boolean {
        if (initialized) return true
        initialized = runCatching { OpenCVLoader.initLocal() }.getOrDefault(false)
        return initialized
    }

    override fun isAvailable(): Boolean = initialize()

    /**
     * Live preview detector operating directly on CameraX ImageAnalysis Y-plane luma bytes.
     * Explicitly rotates normalized coordinates by [rotationDegrees] (0/90/180/270)
     * so overlays align 1:1 with PreviewView.
     */
    fun detectQuadFromLuma(
        yBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        rotationDegrees: Int,
    ): DocumentQuad? {
        if (!initialize() || width <= 0 || height <= 0) return null

        val lumaBuffer = if (rowStride == width && yBytes.size >= width * height) {
            yBytes
        } else {
            val packed = ByteArray(width * height)
            for (row in 0 until height) {
                val srcOffset = row * rowStride
                val dstOffset = row * width
                if (srcOffset + width <= yBytes.size) {
                    System.arraycopy(yBytes, srcOffset, packed, dstOffset, width)
                }
            }
            packed
        }

        return Mat(height, width, CvType.CV_8UC1).useMat { gray ->
            gray.put(0, 0, lumaBuffer)
            val rawQuad = detectQuadFromGray(gray, maxAnalysisEdge = 480) ?: return@useMat null
            DocumentQuad.rotateClockwise(rawQuad, rotationDegrees)
        }
    }

    override suspend fun detectQuadFromFile(imagePath: String): DocumentQuad? =
        withContext(Dispatchers.Default) {
            if (!initialize()) return@withContext null
            val file = File(imagePath)
            if (!file.exists()) return@withContext null

            val bitmap = BitmapLoader.decodeUprightBitmap(file, maxLongEdge = 1200)
            try {
                Mat().useMat { rgba ->
                    Utils.bitmapToMat(bitmap, rgba)
                    val grayQuad = Mat().useMat { gray ->
                        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
                        detectQuadFromGray(gray, maxAnalysisEdge = 560)
                    }
                    if (grayQuad != null) return@useMat grayQuad

                    // Fallback for white paper on beige/wooden/colored desks: HSV Saturation channel.
                    Mat().useMat { rgb ->
                        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
                        val hsvChannels = ArrayList<Mat>(3)
                        Mat().useMat { hsv ->
                            Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)
                            try {
                                Core.split(hsv, hsvChannels)
                                detectQuadFromGray(hsvChannels[1], maxAnalysisEdge = 560)
                            } finally {
                                hsvChannels.forEach { it.release() }
                            }
                        }
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }

    override suspend fun warpAndRotateToFile(
        originalPath: String,
        quad: DocumentQuad,
        rotationDegrees: Int,
        outputPath: String,
        maxLongEdge: Int,
        jpegQuality: Int,
    ): Pair<Int, Int> = withContext(Dispatchers.Default) {
        if (!initialize()) {
            throw IOException("OpenCV native library is not initialized")
        }

        val sourceFile = File(originalPath)
        val outputFile = File(outputPath)
        val sourceBitmap = BitmapLoader.decodeUprightBitmap(sourceFile, maxLongEdge = 2400)

        try {
            val warpedRgba = Mat().useMat { rgba ->
                Utils.bitmapToMat(sourceBitmap, rgba)
                Mat().useMat { rgb ->
                    Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
                    val warped = warpPerspective(rgb, quad.clamped(), maxLongEdge)
                    val rotated = try {
                        rotateMat(warped, rotationDegrees)
                    } finally {
                        warped.release()
                    }
                    try {
                        val outRgba = Mat()
                        Imgproc.cvtColor(rotated, outRgba, Imgproc.COLOR_RGB2RGBA)
                        outRgba
                    } finally {
                        rotated.release()
                    }
                }
            }

            try {
                val outBitmap = Bitmap.createBitmap(
                    warpedRgba.cols(),
                    warpedRgba.rows(),
                    Bitmap.Config.ARGB_8888,
                )
                try {
                    Utils.matToBitmap(warpedRgba, outBitmap)
                    BitmapLoader.writeBitmapAtomically(outBitmap, outputFile, jpegQuality)
                    outBitmap.width to outBitmap.height
                } finally {
                    outBitmap.recycle()
                }
            } finally {
                warpedRgba.release()
            }
        } finally {
            sourceBitmap.recycle()
        }
    }

    override suspend fun applyFilterToFile(
        warpedPath: String,
        filter: ScanFilter,
        outputPath: String,
        jpegQuality: Int,
    ): Pair<Int, Int> = withContext(Dispatchers.Default) {
        val warpedFile = File(warpedPath)
        val outputFile = File(outputPath)
        if (!warpedFile.exists()) {
            throw IOException("Cached warped page missing: $warpedPath")
        }

        // Fast path: ORIGINAL copies the cached warped JPEG directly without OpenCV round-trip.
        if (filter == ScanFilter.ORIGINAL) {
            return@withContext withContext(Dispatchers.IO) {
                val tempFile = File(outputFile.parentFile, "${outputFile.name}.tmp")
                try {
                    warpedFile.copyTo(tempFile, overwrite = true)
                    if (outputFile.exists()) outputFile.delete()
                    if (!tempFile.renameTo(outputFile)) {
                        tempFile.copyTo(outputFile, overwrite = true)
                        tempFile.delete()
                    }
                } catch (e: Throwable) {
                    if (tempFile.exists()) tempFile.delete()
                    throw e
                }
                BitmapLoader.readImageDimensions(outputFile)
            }
        }

        if (!initialize()) {
            throw IOException("OpenCV native library is not initialized")
        }

        val warpedBitmap = BitmapLoader.decodeUprightBitmap(warpedFile, maxLongEdge = 2200)
        try {
            val filteredRgba = Mat().useMat { rgba ->
                Utils.bitmapToMat(warpedBitmap, rgba)
                Mat().useMat { rgb ->
                    Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
                    applyFilter(rgb, filter)
                }
            }

            try {
                val outBitmap = Bitmap.createBitmap(
                    filteredRgba.cols(),
                    filteredRgba.rows(),
                    Bitmap.Config.ARGB_8888,
                )
                try {
                    Utils.matToBitmap(filteredRgba, outBitmap)
                    BitmapLoader.writeBitmapAtomically(outBitmap, outputFile, jpegQuality)
                    outBitmap.width to outBitmap.height
                } finally {
                    outBitmap.recycle()
                }
            } finally {
                filteredRgba.release()
            }
        } finally {
            warpedBitmap.recycle()
        }
    }

    private fun detectQuadFromGray(fullGray: Mat, maxAnalysisEdge: Int): DocumentQuad? {
        val srcW = fullGray.cols()
        val srcH = fullGray.rows()
        if (srcW <= 0 || srcH <= 0) return null

        val longest = max(srcW, srcH)
        val scale = if (longest > maxAnalysisEdge) maxAnalysisEdge.toDouble() / longest.toDouble() else 1.0
        val smallW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val smallH = (srcH * scale).roundToInt().coerceAtLeast(1)

        return Mat().useMat { small ->
            if (scale < 1.0) {
                Imgproc.resize(fullGray, small, Size(smallW.toDouble(), smallH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            } else {
                fullGray.copyTo(small)
            }

            // Suppress fine text lines inside paper before edge detection.
            Mat().useMat { blurred ->
                Imgproc.GaussianBlur(small, blurred, Size(5.0, 5.0), 0.0)
                Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(7.0, 7.0)).useMat { closeKernel ->
                    Mat().useMat { closed ->
                        Imgproc.morphologyEx(blurred, closed, Imgproc.MORPH_CLOSE, closeKernel)
                        findBestQuadWithCanny(closed, smallW, smallH)
                            ?: findBestQuadWithOtsu(closed, smallW, smallH)
                            ?: findBestQuadWithClaheCanny(closed, smallW, smallH)
                    }
                }
            }
        }
    }

    private fun findBestQuadWithCanny(gray: Mat, width: Int, height: Int): DocumentQuad? {
        val meanVal = Core.mean(gray).`val`[0]
        val lower = (meanVal * 0.45).coerceIn(25.0, 90.0)
        val upper = (meanVal * 1.15).coerceIn(85.0, 210.0)

        return Mat().useMat { edges ->
            Imgproc.Canny(gray, edges, lower, upper)
            Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)).useMat { dilateKernel ->
                Imgproc.dilate(edges, edges, dilateKernel)
                extractBestQuadFromBinary(edges, width, height)
            }
        }
    }

    private fun findBestQuadWithOtsu(gray: Mat, width: Int, height: Int): DocumentQuad? {
        return Mat().useMat { binary ->
            Imgproc.threshold(gray, binary, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
            Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0)).useMat { kernel ->
                Imgproc.morphologyEx(binary, binary, Imgproc.MORPH_CLOSE, kernel)
                extractBestQuadFromBinary(binary, width, height)
            }
        }
    }

    /**
     * Contrast-boosted edge pass for light paper over light/shadowed desks.
     */
    private fun findBestQuadWithClaheCanny(gray: Mat, width: Int, height: Int): DocumentQuad? {
        return Mat().useMat { enhanced ->
            val clahe = Imgproc.createCLAHE(2.5, Size(8.0, 8.0))
            clahe.apply(gray, enhanced)
            findBestQuadWithCanny(enhanced, width, height)
        }
    }

    private fun extractBestQuadFromBinary(binary: Mat, width: Int, height: Int): DocumentQuad? {
        val contours = ArrayList<MatOfPoint>()
        return try {
            Mat().useMat { hierarchy ->
                Imgproc.findContours(
                    binary,
                    contours,
                    hierarchy,
                    Imgproc.RETR_EXTERNAL,
                    Imgproc.CHAIN_APPROX_SIMPLE,
                )
            }

            val imageArea = width.toDouble() * height.toDouble()
            val candidates = contours
                .sortedByDescending { Imgproc.contourArea(it) }
                .take(8)

            var bestQuad: DocumentQuad? = null
            var bestArea = 0f

            for (contour in candidates) {
                val contourArea = Imgproc.contourArea(contour)
                if (contourArea < imageArea * 0.08) continue

                MatOfPoint2f(*contour.toArray()).useMat { curve2f ->
                    val peri = Imgproc.arcLength(curve2f, true)
                    for (epsFactor in doubleArrayOf(0.02, 0.03, 0.04, 0.05)) {
                        val matched = MatOfPoint2f().useMat { approx ->
                            Imgproc.approxPolyDP(curve2f, approx, epsFactor * peri, true)
                            if (approx.rows() == 4) {
                                val normalizedPts = approx.toList().map { pt ->
                                    NormalizedPoint(
                                        x = (pt.x / width.toDouble()).toFloat(),
                                        y = (pt.y / height.toDouble()).toFloat(),
                                    )
                                }
                                val ordered = DocumentQuad.orderCorners(normalizedPts)
                                if (DocumentQuad.isValid(ordered)) {
                                    val area = DocumentQuad.area(ordered)
                                    if (area > bestArea) {
                                        bestArea = area
                                        bestQuad = ordered.clamped()
                                    }
                                    true
                                } else {
                                    false
                                }
                            } else {
                                false
                            }
                        }
                        if (matched) break
                    }
                }
            }
            bestQuad
        } finally {
            contours.forEach { it.release() }
        }
    }

    private fun warpPerspective(rgb: Mat, quad: DocumentQuad, maxLongEdge: Int): Mat {
        val w = rgb.cols().toDouble()
        val h = rgb.rows().toDouble()

        val tl = Point(quad.topLeft.x * w, quad.topLeft.y * h)
        val tr = Point(quad.topRight.x * w, quad.topRight.y * h)
        val br = Point(quad.bottomRight.x * w, quad.bottomRight.y * h)
        val bl = Point(quad.bottomLeft.x * w, quad.bottomLeft.y * h)

        val topWidth = hypot(tr.x - tl.x, tr.y - tl.y)
        val bottomWidth = hypot(br.x - bl.x, br.y - bl.y)
        val leftHeight = hypot(bl.x - tl.x, bl.y - tl.y)
        val rightHeight = hypot(br.x - tr.x, br.y - tr.y)

        var outW = max(topWidth, bottomWidth).coerceAtLeast(100.0)
        var outH = max(leftHeight, rightHeight).coerceAtLeast(100.0)

        val longest = max(outW, outH)
        if (longest > maxLongEdge) {
            val scale = maxLongEdge.toDouble() / longest
            outW *= scale
            outH *= scale
        }

        val targetW = outW.roundToInt().coerceAtLeast(1)
        val targetH = outH.roundToInt().coerceAtLeast(1)

        return MatOfPoint2f(tl, tr, br, bl).useMat { srcPts ->
            MatOfPoint2f(
                Point(0.0, 0.0),
                Point((targetW - 1).toDouble(), 0.0),
                Point((targetW - 1).toDouble(), (targetH - 1).toDouble()),
                Point(0.0, (targetH - 1).toDouble()),
            ).useMat { dstPts ->
                Imgproc.getPerspectiveTransform(srcPts, dstPts).useMat { transform ->
                    val warped = Mat()
                    Imgproc.warpPerspective(
                        rgb,
                        warped,
                        transform,
                        Size(targetW.toDouble(), targetH.toDouble()),
                        Imgproc.INTER_CUBIC,
                    )
                    warped
                }
            }
        }
    }

    private fun rotateMat(src: Mat, degrees: Int): Mat {
        val normalized = ((degrees % 360) + 360) % 360
        val out = Mat()
        when (normalized) {
            90 -> Core.rotate(src, out, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(src, out, Core.ROTATE_180)
            270 -> Core.rotate(src, out, Core.ROTATE_90_COUNTERCLOCKWISE)
            else -> src.copyTo(out)
        }
        return out
    }

    private fun applyFilter(rgb: Mat, filter: ScanFilter): Mat {
        val filteredRgb = when (filter) {
            ScanFilter.ORIGINAL -> rgb.clone()
            ScanFilter.MAGIC_COLOR -> applyMagicColor(rgb)
            ScanFilter.SHARP_BW -> applySharpBw(rgb)
            ScanFilter.GRAYSCALE -> applyBalancedGrayscale(rgb)
        }
        return try {
            val rgbaOut = Mat()
            Imgproc.cvtColor(filteredRgb, rgbaOut, Imgproc.COLOR_RGB2RGBA)
            rgbaOut
        } finally {
            filteredRgb.release()
        }
    }

    private fun applyMagicColor(rgb: Mat): Mat {
        val channels = ArrayList<Mat>(3)
        return Mat().useMat { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            try {
                Core.split(lab, channels)
                val lChannel = channels[0]
                val aChannel = channels[1]
                val bChannel = channels[2]

                normalizeIllumination(lChannel).useMat { normL ->
                    Mat().useMat { blurL ->
                        Imgproc.GaussianBlur(normL, blurL, Size(0.0, 0.0), 1.4)
                        Core.addWeighted(normL, 1.28, blurL, -0.28, 0.0, normL)
                    }
                    Core.convertScaleAbs(normL, lChannel, 1.06, -4.0)
                }

                Core.convertScaleAbs(aChannel, aChannel, 1.12, -128.0 * 0.12)
                Core.convertScaleAbs(bChannel, bChannel, 1.12, -128.0 * 0.12)

                Mat().useMat { mergedLab ->
                    Core.merge(channels, mergedLab)
                    val outRgb = Mat()
                    Imgproc.cvtColor(mergedLab, outRgb, Imgproc.COLOR_Lab2RGB)
                    outRgb
                }
            } finally {
                channels.forEach { it.release() }
            }
        }
    }

    private fun applySharpBw(rgb: Mat): Mat {
        return Mat().useMat { gray ->
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            normalizeIllumination(gray).useMat { norm ->
                Mat().useMat { enhanced ->
                    val clahe = Imgproc.createCLAHE(2.0, Size(8.0, 8.0))
                    clahe.apply(norm, enhanced)
                    val blockSize = (max(gray.cols(), gray.rows()) / 42)
                        .coerceIn(25, 45)
                        .let { if (it % 2 == 0) it + 1 else it }
                    Mat().useMat { bw ->
                        Imgproc.adaptiveThreshold(
                            enhanced,
                            bw,
                            255.0,
                            Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                            Imgproc.THRESH_BINARY,
                            blockSize,
                            12.0,
                        )
                        val outRgb = Mat()
                        Imgproc.cvtColor(bw, outRgb, Imgproc.COLOR_GRAY2RGB)
                        outRgb
                    }
                }
            }
        }
    }

    private fun applyBalancedGrayscale(rgb: Mat): Mat {
        return Mat().useMat { gray ->
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            normalizeIllumination(gray).useMat { norm ->
                Mat().useMat { blended ->
                    Core.addWeighted(gray, 0.35, norm, 0.65, 0.0, blended)
                    Mat().useMat { balanced ->
                        val clahe = Imgproc.createCLAHE(1.6, Size(8.0, 8.0))
                        clahe.apply(blended, balanced)
                        val outRgb = Mat()
                        Imgproc.cvtColor(balanced, outRgb, Imgproc.COLOR_GRAY2RGB)
                        outRgb
                    }
                }
            }
        }
    }

    private fun normalizeIllumination(gray: Mat): Mat {
        val w = gray.cols()
        val h = gray.rows()
        val smallW = (w / 4).coerceAtLeast(32)
        val smallH = (h / 4).coerceAtLeast(32)

        return Mat().useMat { small ->
            Imgproc.resize(gray, small, Size(smallW.toDouble(), smallH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(9.0, 9.0)).useMat { dilateKernel ->
                Mat().useMat { bgSmall ->
                    Imgproc.dilate(small, bgSmall, dilateKernel)
                    Imgproc.GaussianBlur(bgSmall, bgSmall, Size(31.0, 31.0), 0.0)
                    Mat().useMat { bgFull ->
                        Imgproc.resize(bgSmall, bgFull, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
                        Mat().useMat { denom ->
                            Core.addWeighted(bgFull, 1.0, bgFull, 0.0, 1.0, denom)
                            val normalized = Mat()
                            Core.divide(gray, denom, normalized, 255.0)
                            normalized
                        }
                    }
                }
            }
        }
    }
}

private inline fun <M : Mat, R> M.useMat(block: (M) -> R): R {
    return try {
        block(this)
    } finally {
        this.release()
    }
}
