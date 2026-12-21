package com.clearscanner.app.data.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlin.math.max

object BitmapLoader {
    fun readImageDimensions(file: File): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
    }

    fun decodeUprightBitmap(file: File, maxLongEdge: Int = 2400): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Unable to decode image bounds: ${file.absolutePath}")
        }

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxLongEdge)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: throw IOException("Unable to decode image file: ${file.absolutePath}")

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val upright = applyExifOrientation(decoded, orientation)
        val longEdge = max(upright.width, upright.height)
        if (longEdge <= maxLongEdge) {
            return upright
        }

        val scale = maxLongEdge.toFloat() / longEdge.toFloat()
        val targetW = (upright.width * scale).toInt().coerceAtLeast(1)
        val targetH = (upright.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(upright, targetW, targetH, true)
        if (scaled !== upright) {
            upright.recycle()
        }
        return scaled
    }

    fun copyUriToUprightJpeg(
        context: Context,
        sourceUri: Uri,
        destFile: File,
        maxLongEdge: Int = 2400,
        jpegQuality: Int = 92,
    ): Pair<Int, Int> {
        destFile.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Cannot create destination directory: ${parent.absolutePath}")
            }
        }

        val rawTemp = File(destFile.parentFile, "${destFile.name}.raw.tmp")
        try {
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: throw IOException("Cannot open URI stream: $sourceUri")
            input.use { stream ->
                rawTemp.outputStream().use { out ->
                    stream.copyTo(out, bufferSize = 16 * 1024)
                    out.flush()
                }
            }
            if (rawTemp.length() <= 0L) {
                throw IOException("Imported image is empty: $sourceUri")
            }

            val upright = decodeUprightBitmap(rawTemp, maxLongEdge)
            return try {
                writeBitmapAtomically(upright, destFile, jpegQuality)
                upright.width to upright.height
            } finally {
                upright.recycle()
            }
        } finally {
            if (rawTemp.exists()) {
                rawTemp.delete()
            }
        }
    }

    fun normalizeFileToUprightJpeg(
        sourceFile: File,
        destFile: File,
        maxLongEdge: Int = 2400,
        jpegQuality: Int = 92,
    ): Pair<Int, Int> {
        destFile.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Cannot create destination directory: ${parent.absolutePath}")
            }
        }
        val upright = decodeUprightBitmap(sourceFile, maxLongEdge)
        return try {
            writeBitmapAtomically(upright, destFile, jpegQuality)
            upright.width to upright.height
        } finally {
            upright.recycle()
        }
    }

    fun writeBitmapAtomically(bitmap: Bitmap, destFile: File, jpegQuality: Int = 86) {
        val tempFile = File(destFile.parentFile, "${destFile.name}.tmp")
        try {
            tempFile.outputStream().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)) {
                    throw IOException("Failed to encode JPEG: ${destFile.absolutePath}")
                }
                out.flush()
            }
            if (destFile.exists()) {
                destFile.delete()
            }
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Throwable) {
            if (tempFile.exists()) tempFile.delete()
            throw e
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
        var sample = 1
        var longest = max(width, height)
        while ((longest / 2) >= maxLongEdge) {
            sample *= 2
            longest /= 2
        }
        return sample
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) {
            bitmap.recycle()
        }
        return transformed
    }
}
