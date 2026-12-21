package com.clearscanner.app.data.storage

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

data class PersistedScanFiles(
    val pdfPath: String,
    val thumbnailPath: String?,
    val fileSizeBytes: Long,
)

interface ScanFileStorage {
    suspend fun persistScan(
        documentId: String,
        pdfSourceUri: String,
        thumbnailSourceUri: String?,
        pdfFileName: String,
    ): PersistedScanFiles

    suspend fun deleteScanDirectory(documentId: String)
}

class AndroidScanFileStorage(
    private val context: Context,
) : ScanFileStorage {

    private val scansRoot: File
        get() = File(context.filesDir, SCANS_DIR_NAME)

    override suspend fun persistScan(
        documentId: String,
        pdfSourceUri: String,
        thumbnailSourceUri: String?,
        pdfFileName: String,
    ): PersistedScanFiles = withContext(Dispatchers.IO) {
        val documentDir = File(scansRoot, documentId)
        if (!documentDir.exists() && !documentDir.mkdirs()) {
            throw IOException("Failed to create scan directory: ${documentDir.absolutePath}")
        }

        val pdfFile = File(documentDir, pdfFileName)
        copyUriToFileAtomically(Uri.parse(pdfSourceUri), pdfFile)
        val pdfSize = pdfFile.length()
        if (pdfSize <= 0L) {
            pdfFile.delete()
            throw IOException("Persisted PDF file is empty: ${pdfFile.absolutePath}")
        }

        val thumbnailPath = thumbnailSourceUri?.let { thumbUri ->
            runCatching {
                val thumbFile = File(documentDir, THUMBNAIL_FILE_NAME)
                copyUriToFileAtomically(Uri.parse(thumbUri), thumbFile)
                if (thumbFile.length() > 0L) thumbFile.absolutePath else null
            }.getOrNull()
        }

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

    private fun copyUriToFileAtomically(sourceUri: Uri, targetFile: File) {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            val inputStream: InputStream = context.contentResolver.openInputStream(sourceUri)
                ?: throw IOException("Unable to open input stream for URI: $sourceUri")
            inputStream.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = COPY_BUFFER_SIZE)
                    output.flush()
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Throwable) {
            if (tempFile.exists()) {
                tempFile.delete()
            }
            throw e
        }
    }

    private companion object {
        const val SCANS_DIR_NAME = "scans"
        const val THUMBNAIL_FILE_NAME = "thumbnail.jpg"
        const val COPY_BUFFER_SIZE = 16 * 1024
    }
}
