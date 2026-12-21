package com.clearscanner.app.ui.home

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.clearscanner.app.domain.model.ScannedDocument
import com.clearscanner.app.domain.util.sanitizeExportFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface ExportPdfResult {
    data class Exported(val fileName: String) : ExportPdfResult
    data class RequiresLegacyPicker(val suggestedFileName: String) : ExportPdfResult
    data object FileMissing : ExportPdfResult
    data object Failed : ExportPdfResult
}

object MediaStorePdfExporter {
    private const val PDF_MIME_TYPE = "application/pdf"
    private const val EXPORT_SUBFOLDER = "ClearScanner"

    suspend fun exportToDownloads(
        context: Context,
        document: ScannedDocument,
    ): ExportPdfResult = withContext(Dispatchers.IO) {
        val sourceFile = File(document.pdfPath)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return@withContext ExportPdfResult.FileMissing
        }

        val exportName = sanitizeExportFileName(document.title)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext ExportPdfResult.RequiresLegacyPicker(exportName)
        }

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, exportName)
            put(MediaStore.MediaColumns.MIME_TYPE, PDF_MIME_TYPE)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                "${Environment.DIRECTORY_DOWNLOADS}/$EXPORT_SUBFOLDER",
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val insertedUri: Uri = resolver.insert(collection, values)
            ?: return@withContext ExportPdfResult.Failed

        try {
            val outputStream = resolver.openOutputStream(insertedUri)
                ?: throw IllegalStateException("Cannot open MediaStore output stream")
            outputStream.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = 16 * 1024)
                    out.flush()
                }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(insertedUri, values, null, null)
            ExportPdfResult.Exported(exportName)
        } catch (_: Throwable) {
            runCatching { resolver.delete(insertedUri, null, null) }
            ExportPdfResult.Failed
        }
    }

    suspend fun copyPdfToUri(
        context: Context,
        document: ScannedDocument,
        destinationUri: Uri,
    ): Boolean = withContext(Dispatchers.IO) {
        val sourceFile = File(document.pdfPath)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext false

        runCatching {
            val outputStream = context.contentResolver.openOutputStream(destinationUri)
                ?: return@runCatching false
            outputStream.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = 16 * 1024)
                    out.flush()
                }
            }
            true
        }.getOrDefault(false)
    }
}
