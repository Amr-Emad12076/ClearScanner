package com.clearscanner.app.ui.home

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.clearscanner.app.domain.model.ScannedDocument
import java.io.File

sealed interface OpenPdfResult {
    data object Opened : OpenPdfResult
    data object FileMissing : OpenPdfResult
    data object NoViewerInstalled : OpenPdfResult
}

object DocumentIntentHelper {
    private const val PDF_MIME_TYPE = "application/pdf"

    fun openPdf(context: Context, document: ScannedDocument): OpenPdfResult {
        val file = File(document.pdfPath)
        if (!file.exists() || file.length() <= 0L) {
            return OpenPdfResult.FileMissing
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, PDF_MIME_TYPE)
            clipData = ClipData.newRawUri(document.title, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return try {
            context.startActivity(viewIntent)
            OpenPdfResult.Opened
        } catch (_: ActivityNotFoundException) {
            OpenPdfResult.NoViewerInstalled
        }
    }

    fun sharePdf(
        context: Context,
        document: ScannedDocument,
        chooserTitle: String,
    ): Boolean {
        val file = File(document.pdfPath)
        if (!file.exists() || file.length() <= 0L) {
            return false
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = PDF_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, document.title)
            clipData = ClipData.newRawUri(document.title, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooserIntent = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return try {
            context.startActivity(chooserIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
