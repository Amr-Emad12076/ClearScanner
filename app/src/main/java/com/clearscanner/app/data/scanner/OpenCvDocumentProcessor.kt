package com.clearscanner.app.data.scanner

import android.graphics.Bitmap
import com.clearscanner.app.domain.scanner.CropEdgeMetrics
import com.clearscanner.app.domain.scanner.DocumentEnhancementMath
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
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Production OpenCV Android document pipeline (4.12.0, 16 KB page-size aligned):
 * - Strict Mat.release() via inline .useMat {} blocks (zero native leaks / OOM).
 * - Non-destructive outer-border detection (large morph close erases tables/text,
 *   35% minimum area & bounding-box guard, border-strip ink & contrast guard,
 *   safe FULL_FRAME fallback for already-framed gallery photos).
 * - Razor-sharp filters:
 *   1. ORIGINAL: clean perspective-corrected image.
 *   2. MAGIC_COLOR: LAB illumination division + levels/gamma LUT + unsharp mask + vivid chroma.
 *   3. SHARP_BW: illumination division + median denoise + vectorized Sauvola thresholding.
 *   4. GRAYSCALE: soft illumination blend + 2%/95% percentile stretch LUT + gentle CLAHE.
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
            val rawQuad = detectQuadFromGray(
                fullGray = gray,
                maxAnalysisEdge = 480,
                strictGalleryMode = false,
            ) ?: return@useMat null
            DocumentQuad.rotateClockwise(rawQuad, rotationDegrees)
        }
    }

    override suspend fun detectQuadFromFile(
        imagePath: String,
        strictGalleryMode: Boolean,
    ): DocumentQuad? = withContext(Dispatchers.Default) {
        if (!initialize()) return@withContext null
        val file = File(imagePath)
        if (!file.exists()) return@withContext null

        val bitmap = BitmapLoader.decodeUprightBitmap(file, maxLongEdge = 1200)
        try {
            Mat().useMat { rgba ->
                Utils.bitmapToMat(bitmap, rgba)
                Mat().useMat { gray ->
                    Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
                    val grayQuad = detectQuadFromGray(
                        fullGray = gray,
                        maxAnalysisEdge = 560,
                        strictGalleryMode = strictGalleryMode,
                    )
                    if (grayQuad != null) return@useMat grayQuad

                    // Fallback for white paper on wooden/beige/colored desks: HSV Saturation channel,
                    // still validated against the original grayscale border ink & contrast guard.
                    Mat().useMat { rgb ->
                        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
                        val hsvChannels = ArrayList<Mat>(3)
                        Mat().useMat { hsv ->
                            Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)
                            try {
                                Core.split(hsv, hsvChannels)
                                detectQuadFromGray(
                                    fullGray = hsvChannels[1],
                                    maxAnalysisEdge = 560,
                                    strictGalleryMode = strictGalleryMode,
                                    safetyReferenceGray = gray,
                                )
                            } finally {
                                hsvChannels.forEach { it.release() }
                            }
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
        highContrast: Boolean,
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
                    applyFilter(rgb, filter, highContrast)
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

    private fun detectQuadFromGray(
        fullGray: Mat,
        maxAnalysisEdge: Int,
        strictGalleryMode: Boolean,
        safetyReferenceGray: Mat? = null,
    ): DocumentQuad? {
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

            val refSmall = Mat()
            try {
                val refSource = safetyReferenceGray ?: fullGray
                if (refSource.cols() == smallW && refSource.rows() == smallH) {
                    refSource.copyTo(refSmall)
                } else {
                    Imgproc.resize(refSource, refSmall, Size(smallW.toDouble(), smallH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
                }

                // Large morphological closing completely erases interior Arabic text, tables,
                // and ornate form borders so edge detection locks ONLY onto the outermost paper edge.
                Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(21.0, 21.0)).useMat { closeKernel ->
                    Mat().useMat { closed ->
                        Imgproc.morphologyEx(small, closed, Imgproc.MORPH_CLOSE, closeKernel)
                        Mat().useMat { blurred ->
                            Imgproc.GaussianBlur(closed, blurred, Size(9.0, 9.0), 0.0)
                            findBestSafeQuadWithCanny(blurred, refSmall, smallW, smallH, strictGalleryMode)
                                ?: findBestSafeQuadWithOtsu(blurred, refSmall, smallW, smallH, strictGalleryMode)
                                ?: findBestSafeQuadWithClaheCanny(blurred, refSmall, smallW, smallH, strictGalleryMode)
                        }
                    }
                }
            } finally {
                refSmall.release()
            }
        }
    }

    private fun findBestSafeQuadWithCanny(
        gray: Mat,
        refGray: Mat,
        width: Int,
        height: Int,
        strictGalleryMode: Boolean,
    ): DocumentQuad? {
        val meanVal = Core.mean(gray).`val`[0]
        val lower = (meanVal * 0.45).coerceIn(25.0, 90.0)
        val upper = (meanVal * 1.15).coerceIn(85.0, 210.0)

        return Mat().useMat { edges ->
            Imgproc.Canny(gray, edges, lower, upper)
            Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)).useMat { dilateKernel ->
                Imgproc.dilate(edges, edges, dilateKernel)
                extractBestSafeQuadFromBinary(edges, refGray, width, height, strictGalleryMode)
            }
        }
    }

    private fun findBestSafeQuadWithOtsu(
        gray: Mat,
        refGray: Mat,
        width: Int,
        height: Int,
        strictGalleryMode: Boolean,
    ): DocumentQuad? {
        return Mat().useMat { binary ->
            Imgproc.threshold(gray, binary, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
            Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(7.0, 7.0)).useMat { kernel ->
                Imgproc.morphologyEx(binary, binary, Imgproc.MORPH_CLOSE, kernel)
                extractBestSafeQuadFromBinary(binary, refGray, width, height, strictGalleryMode)
            }
        }
    }

    private fun findBestSafeQuadWithClaheCanny(
        gray: Mat,
        refGray: Mat,
        width: Int,
        height: Int,
        strictGalleryMode: Boolean,
    ): DocumentQuad? {
        return Mat().useMat { enhanced ->
            val clahe = Imgproc.createCLAHE(2.5, Size(8.0, 8.0))
            clahe.apply(gray, enhanced)
            findBestSafeQuadWithCanny(enhanced, refGray, width, height, strictGalleryMode)
        }
    }

    private fun extractBestSafeQuadFromBinary(
        binary: Mat,
        refGray: Mat,
        width: Int,
        height: Int,
        strictGalleryMode: Boolean,
    ): DocumentQuad? {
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
            val minContourArea = imageArea * DocumentEnhancementMath.MIN_CROP_AREA_FRACTION.toDouble()
            val candidates = contours
                .sortedByDescending { Imgproc.contourArea(it) }
                .take(6)

            var bestQuad: DocumentQuad? = null
            var bestArea = 0f

            for (contour in candidates) {
                val contourArea = Imgproc.contourArea(contour)
                if (contourArea < minContourArea) continue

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
                                if (DocumentQuad.isValid(ordered) &&
                                    passesBorderSafetyGuard(refGray, ordered, strictGalleryMode)
                                ) {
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

    /**
     * Checks narrow strips inside & outside every inset edge of [quad]:
     * - Rejects inner tables/borders cutting across printed dark text gradients.
     * - Rejects white-paper-on-white-paper false inner borders (gallery photos).
     */
    private fun passesBorderSafetyGuard(
        gray: Mat,
        quad: DocumentQuad,
        strictGalleryMode: Boolean,
    ): Boolean {
        val w = gray.cols()
        val h = gray.rows()
        if (w < 40 || h < 40) return false

        val totalBytes = w * h
        val pixels = ByteArray(totalBytes)
        gray.get(0, 0, pixels)

        val gradBytes = ByteArray(totalBytes)
        Mat().useMat { gradX ->
            Mat().useMat { gradY ->
                Mat().useMat { absX ->
                    Mat().useMat { absY ->
                        Mat().useMat { mag ->
                            Imgproc.Sobel(gray, gradX, CvType.CV_16S, 1, 0, 3)
                            Imgproc.Sobel(gray, gradY, CvType.CV_16S, 0, 1, 3)
                            Core.convertScaleAbs(gradX, absX)
                            Core.convertScaleAbs(gradY, absY)
                            Core.addWeighted(absX, 0.5, absY, 0.5, 0.0, mag)
                            mag.get(0, 0, gradBytes)
                        }
                    }
                }
            }
        }

        val cx = (quad.topLeft.x + quad.topRight.x + quad.bottomRight.x + quad.bottomLeft.x) * 0.25f
        val cy = (quad.topLeft.y + quad.topRight.y + quad.bottomRight.y + quad.bottomLeft.y) * 0.25f

        val edges = listOf(
            quad.topLeft to quad.topRight,
            quad.topRight to quad.bottomRight,
            quad.bottomRight to quad.bottomLeft,
            quad.bottomLeft to quad.topLeft,
        )

        var insetEdgeCount = 0
        var maxBorderInkCutDensity = 0f
        var contrastDeltaSum = 0f

        for ((start, end) in edges) {
            val midX = (start.x + end.x) * 0.5f
            val midY = (start.y + end.y) * 0.5f
            val nearImageBorder =
                (start.x < 0.025f && end.x < 0.025f) ||
                    (start.x > 0.975f && end.x > 0.975f) ||
                    (start.y < 0.025f && end.y < 0.025f) ||
                    (start.y > 0.975f && end.y > 0.975f)
            if (nearImageBorder) continue

            insetEdgeCount++
            val dirToCenterX = cx - midX
            val dirToCenterY = cy - midY
            val dirLen = hypot(dirToCenterX, dirToCenterY).coerceAtLeast(1e-4f)
            val normalX = (dirToCenterX / dirLen) * 0.04f
            val normalY = (dirToCenterY / dirLen) * 0.04f

            var insideSum = 0.0
            var outsideSum = 0.0
            var inkCutCount = 0
            var validSamples = 0

            val samples = 24
            for (s in 0 until samples) {
                val t = 0.10f + (0.80f * s / (samples - 1).toFloat())
                val px = start.x + (end.x - start.x) * t
                val py = start.y + (end.y - start.y) * t

                val inX = ((px + normalX) * (w - 1)).roundToInt()
                val inY = ((py + normalY) * (h - 1)).roundToInt()
                val outX = ((px - normalX) * (w - 1)).roundToInt()
                val outY = ((py - normalY) * (h - 1)).roundToInt()

                if (inX in 0 until w && inY in 0 until h && outX in 0 until w && outY in 0 until h) {
                    val inIdx = inY * w + inX
                    val outIdx = outY * w + outX
                    val inLum = pixels[inIdx].toInt() and 0xFF
                    val outLum = pixels[outIdx].toInt() and 0xFF
                    val outGrad = gradBytes[outIdx].toInt() and 0xFF

                    insideSum += inLum
                    outsideSum += outLum
                    // High gradient + dark ink right outside the proposed edge means text/table cut.
                    if (outGrad > 60 && outLum < 155) {
                        inkCutCount++
                    }
                    validSamples++
                }
            }

            if (validSamples > 0) {
                val density = inkCutCount.toFloat() / validSamples.toFloat()
                if (density > maxBorderInkCutDensity) {
                    maxBorderInkCutDensity = density
                }
                contrastDeltaSum += abs((insideSum / validSamples) - (outsideSum / validSamples)).toFloat()
            }
        }

        val meanContrastDelta = if (insetEdgeCount > 0) contrastDeltaSum / insetEdgeCount.toFloat() else 0f
        val metrics = CropEdgeMetrics(
            quadAreaFraction = DocumentQuad.area(quad),
            bboxAreaFraction = DocumentQuad.boundingBoxArea(quad),
            insetEdgeCount = insetEdgeCount,
            maxBorderInkCutDensity = maxBorderInkCutDensity,
            meanInsideOutsideBrightnessDelta = meanContrastDelta,
        )
        return DocumentEnhancementMath.isSafeDocumentCrop(metrics, strictGalleryMode)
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

    private fun applyFilter(rgb: Mat, filter: ScanFilter, highContrast: Boolean): Mat {
        val filteredRgb = when (filter) {
            ScanFilter.ORIGINAL -> rgb.clone()
            ScanFilter.MAGIC_COLOR -> applyMagicColor(rgb, highContrast)
            ScanFilter.SHARP_BW -> applySharpBw(rgb, highContrast)
            ScanFilter.GRAYSCALE -> applyBalancedGrayscale(rgb, highContrast)
        }
        return try {
            val rgbaOut = Mat()
            Imgproc.cvtColor(filteredRgb, rgbaOut, Imgproc.COLOR_RGB2RGBA)
            rgbaOut
        } finally {
            filteredRgb.release()
        }
    }

    /**
     * CamScanner-grade Magic Color:
     * LAB background division -> aggressive levels/gamma LUT (pure white paper, deep black ink)
     * -> crisp unsharp mask on L -> vivid a/b color channels for blue/red stamps & signatures.
     */
    private fun applyMagicColor(rgb: Mat, highContrast: Boolean): Mat {
        val lutBytes = if (highContrast) {
            DocumentEnhancementMath.buildMagicColorLut(
                blackPoint = DocumentEnhancementMath.MAGIC_HIGH_BLACK_POINT,
                whitePoint = DocumentEnhancementMath.MAGIC_HIGH_WHITE_POINT,
                gamma = DocumentEnhancementMath.MAGIC_HIGH_GAMMA,
            )
        } else {
            DocumentEnhancementMath.buildMagicColorLut(
                blackPoint = DocumentEnhancementMath.MAGIC_STANDARD_BLACK_POINT,
                whitePoint = DocumentEnhancementMath.MAGIC_STANDARD_WHITE_POINT,
                gamma = DocumentEnhancementMath.MAGIC_STANDARD_GAMMA,
            )
        }
        val sharpWeight = if (highContrast) 1.55 else 1.45
        val blurWeight = if (highContrast) -0.55 else -0.45

        val channels = ArrayList<Mat>(3)
        return Mat().useMat { lab ->
            Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
            try {
                Core.split(lab, channels)
                val lChannel = channels[0]
                val aChannel = channels[1]
                val bChannel = channels[2]

                normalizeIllumination(lChannel).useMat { normL ->
                    Mat().useMat { stretchedL ->
                        Mat(1, 256, CvType.CV_8UC1).useMat { lutMat ->
                            lutMat.put(0, 0, lutBytes)
                            Core.LUT(normL, lutMat, stretchedL)
                        }
                        Mat().useMat { blurL ->
                            Imgproc.GaussianBlur(stretchedL, blurL, Size(0.0, 0.0), 1.1)
                            Core.addWeighted(stretchedL, sharpWeight, blurL, blurWeight, 0.0, lChannel)
                        }
                    }
                }

                // Keep colored stamps, ink, and seals vivid against clean white paper.
                Core.convertScaleAbs(aChannel, aChannel, 1.18, -128.0 * 0.18)
                Core.convertScaleAbs(bChannel, bChannel, 1.18, -128.0 * 0.18)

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

    /**
     * Vectorized Sauvola local thresholding after illumination division & median denoise.
     * Eliminates background pepper speckling while keeping Arabic cursive strokes & diacritics dark.
     */
    private fun applySharpBw(rgb: Mat, highContrast: Boolean): Mat {
        val windowSize = 31.0
        val k = if (highContrast) 0.18 else 0.22
        val dynamicRangeR = 128.0

        return Mat().useMat { gray ->
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            normalizeIllumination(gray).useMat { norm ->
                Mat().useMat { denoised ->
                    Imgproc.medianBlur(norm, denoised, 3)
                    Mat().useMat { floatImg ->
                        denoised.convertTo(floatImg, CvType.CV_32F)
                        Mat().useMat { localMean ->
                            Imgproc.blur(floatImg, localMean, Size(windowSize, windowSize))
                            Mat().useMat { sqImg ->
                                Core.multiply(floatImg, floatImg, sqImg)
                                Mat().useMat { localMeanSq ->
                                    Imgproc.blur(sqImg, localMeanSq, Size(windowSize, windowSize))
                                    Mat().useMat { meanSquared ->
                                        Core.multiply(localMean, localMean, meanSquared)
                                        Mat().useMat { variance ->
                                            Core.subtract(localMeanSq, meanSquared, variance)
                                            Imgproc.threshold(variance, variance, 0.0, 0.0, Imgproc.THRESH_TOZERO)
                                            Mat().useMat { stdDev ->
                                                Core.sqrt(variance, stdDev)
                                                Mat().useMat { factor ->
                                                    // factor = 1 + k * (stdDev / 128 - 1) = (k/128) * stdDev + (1 - k)
                                                    stdDev.convertTo(factor, CvType.CV_32F, k / dynamicRangeR, 1.0 - k)
                                                    Mat().useMat { thresh ->
                                                        Core.multiply(localMean, factor, thresh)
                                                        Mat().useMat { bw ->
                                                            Core.compare(floatImg, thresh, bw, Core.CMP_GT)
                                                            val outRgb = Mat()
                                                            Imgproc.cvtColor(bw, outRgb, Imgproc.COLOR_GRAY2RGB)
                                                            outRgb
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Deep-contrast Grayscale: illumination blend + percentile black/white levels stretch LUT
     * (2% bottom clipped to black, 5% top clipped to white) + gentle CLAHE + mild sharpening.
     */
    private fun applyBalancedGrayscale(rgb: Mat, highContrast: Boolean): Mat {
        val lowPct = if (highContrast) 0.04f else 0.02f
        val highPct = 0.05f

        return Mat().useMat { gray ->
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            normalizeIllumination(gray).useMat { norm ->
                Mat().useMat { blended ->
                    Core.addWeighted(gray, 0.25, norm, 0.75, 0.0, blended)
                    val totalPixels = blended.cols() * blended.rows()
                    val buf = ByteArray(totalPixels)
                    blended.get(0, 0, buf)
                    val histogram = IntArray(256)
                    for (b in buf) {
                        histogram[b.toInt() and 0xFF]++
                    }
                    val (low, high) = DocumentEnhancementMath.computePercentileBounds(
                        histogram = histogram,
                        totalPixels = totalPixels,
                        lowPercentile = lowPct,
                        highPercentile = highPct,
                    )
                    val stretchLut = DocumentEnhancementMath.buildLinearStretchLut(low, high)

                    Mat().useMat { stretched ->
                        Mat(1, 256, CvType.CV_8UC1).useMat { lutMat ->
                            lutMat.put(0, 0, stretchLut)
                            Core.LUT(blended, lutMat, stretched)
                        }
                        Mat().useMat { clahed ->
                            val clahe = Imgproc.createCLAHE(1.4, Size(8.0, 8.0))
                            clahe.apply(stretched, clahed)
                            Mat().useMat { blur ->
                                Imgproc.GaussianBlur(clahed, blur, Size(0.0, 0.0), 1.0)
                                Mat().useMat { sharpened ->
                                    Core.addWeighted(clahed, 1.25, blur, -0.25, 0.0, sharpened)
                                    val outRgb = Mat()
                                    Imgproc.cvtColor(sharpened, outRgb, Imgproc.COLOR_GRAY2RGB)
                                    outRgb
                                }
                            }
                        }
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
                            Core.add(bgFull, Scalar(1.0), denom)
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
