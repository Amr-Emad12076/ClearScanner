package com.clearscanner.app.data.storage

import android.content.Context
import com.clearscanner.app.data.pdf.JpegPdfWriter
import com.clearscanner.app.data.pdf.PdfJpegPage
import com.clearscanner.app.data.scanner.BitmapLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class PersistedScanFiles(
    val pdfPath: String,
    val thumbnailPath: String?,
    val fileSizeBytes: Long,
)

interface ScanFileStorage {
    suspend fun persistGeneratedPdf(
        documentId: String,
        pdfFileName: String,
        pageImagePaths: List<String>,
    ): PersistedScanFiles

    suspend fun deleteScanDirectory(documentId: String)
}

class AndroidScanFileStorage(
    private val context: Context,
) : ScanFileStorage {

    private val scansRoot: File
        get() = File(context.filesDir, SCANS_DIR_NAME)

    override suspend fun persistGeneratedPdf(
        documentId: String,
        pdfFileName: String,
        pageImagePaths: List<String>,
    ): PersistedScanFiles = withContext(Dispatchers.IO) {
        require(pageImagePaths.isNotEmpty()) { "At least one rendered page is required" }

        val documentDir = File(scansRoot, documentId)
        if (!documentDir.exists() && !documentDir.mkdirs()) {
            throw IOException("Failed to create scan directory: ${documentDir.absolutePath}")
        }

        val pdfPages = pageImagePaths.map { path ->
            val file = File(path)
            if (!file.exists() || file.length() <= 0L) {
                throw IOException("Rendered page missing or empty: $path")
            }
            val (widthPx, heightPx) = BitmapLoader.readImageDimensions(file)
            if (widthPx <= 0 || heightPx <= 0) {
                throw IOException("Invalid image dimensions for page: $path")
            }
            PdfJpegPage(
                jpegBytes = file.readBytes(),
                widthPx = widthPx,
                heightPx = heightPx,
            )
        }

        val pdfFile = File(documentDir, pdfFileName)
        val tempPdf = File(documentDir, "$pdfFileName.tmp")
        try {
            tempPdf.outputStream().buffered().use { out ->
                JpegPdfWriter.writePdf(pdfPages, out)
            }
            if (pdfFile.exists()) {
                pdfFile.delete()
            }
            if (!tempPdf.renameTo(pdfFile)) {
                tempPdf.copyTo(pdfFile, overwrite = true)
                tempPdf.delete()
            }
        } catch (e: Throwable) {
            if (tempPdf.exists()) tempPdf.delete()
            throw e
        }

        val pdfSize = pdfFile.length()
        if (pdfSize <= 0L) {
            pdfFile.delete()
            throw IOException("Generated PDF file is empty: ${pdfFile.absolutePath}")
        }

        val thumbnailPath = runCatching {
            val firstPage = File(pageImagePaths.first())
            val thumbFile = File(documentDir, THUMBNAIL_FILE_NAME)
            val thumbBitmap = BitmapLoader.decodeUprightBitmap(firstPage, maxLongEdge = 480)
            try {
                BitmapLoader.writeBitmapAtomically(thumbBitmap, thumbFile, jpegQuality = 80)
                if (thumbFile.length() > 0L) thumbFile.absolutePath else null
            } finally {
                thumbBitmap.recycle()
            }
        }.getOrNull()

        PersistedScanFiles(
            pdfPath = pdfFile.absolutePath,
            thumbnailPath = thumbnailPath,
            fileSizeBytes = pdfSize,
        )
    }

    override suspend fun deleteScanDirectory(documentId: String): Unit = withContext(Dispatchers.IO) {
        val documentDir = File(scansRoot, documentId)
        if (documentDir.exists()) {
            documentDir.deleteRecursively()
        }
    }

    private companion object {
        const val SCANS_DIR_NAME = "scans"
        const val THUMBNAIL_FILE_NAME = "thumbnail.jpg"
    }
}
