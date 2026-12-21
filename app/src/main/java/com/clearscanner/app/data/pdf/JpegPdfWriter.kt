package com.clearscanner.app.data.pdf

import java.io.OutputStream
import java.util.Locale

data class PdfJpegPage(
    val jpegBytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PdfJpegPage) return false
        return widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            jpegBytes.contentEquals(other.jpegBytes)
    }

    override fun hashCode(): Int {
        var result = jpegBytes.contentHashCode()
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        return result
    }
}

/**
 * Pure-Kotlin PDF 1.4 writer embedding JPEG pages directly using /DCTDecode.
 * Tracks exact written byte counts with ISO-8859-1 encoding so xref offsets
 * are always byte-accurate (never derived from String.length).
 */
object JpegPdfWriter {
    private const val PORTRAIT_WIDTH_PT = 595.0
    private const val LANDSCAPE_WIDTH_PT = 842.0
    private val BINARY_COMMENT_BYTES = byteArrayOf(
        '%'.code.toByte(),
        0xE2.toByte(),
        0xE3.toByte(),
        0xCF.toByte(),
        0xD3.toByte(),
        '\n'.code.toByte(),
    )

    fun writePdf(pages: List<PdfJpegPage>, output: OutputStream) {
        require(pages.isNotEmpty()) { "Cannot create PDF with zero pages" }

        val writer = CountingByteWriter(output)
        val totalObjects = 2 + (pages.size * 3)
        val offsets = LongArray(totalObjects + 1)

        // PDF header + binary marker comment
        writer.writeAscii("%PDF-1.4\n")
        writer.writeBytes(BINARY_COMMENT_BYTES)

        // Object 1: Catalog
        offsets[1] = writer.bytesWritten
        writer.writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        // Object 2: Pages tree
        val kidsRefs = pages.indices.joinToString(" ") { idx -> "${3 + (idx * 3)} 0 R" }
        offsets[2] = writer.bytesWritten
        writer.writeAscii("2 0 obj\n<< /Type /Pages /Kids [ $kidsRefs ] /Count ${pages.size} >>\nendobj\n")

        // Per-page objects: Page dict, Image XObject (/DCTDecode), Content stream
        pages.forEachIndexed { idx, page ->
            require(page.jpegBytes.isNotEmpty()) { "Page $idx JPEG data is empty" }
            require(page.widthPx > 0 && page.heightPx > 0) { "Page $idx dimensions must be positive" }

            val pageObjId = 3 + (idx * 3)
            val imageObjId = pageObjId + 1
            val contentObjId = pageObjId + 2

            val isLandscape = page.widthPx > page.heightPx
            val pageWidthPt = if (isLandscape) LANDSCAPE_WIDTH_PT else PORTRAIT_WIDTH_PT
            val pageHeightPt = pageWidthPt * (page.heightPx.toDouble() / page.widthPx.toDouble())
            val wStr = String.format(Locale.US, "%.2f", pageWidthPt)
            val hStr = String.format(Locale.US, "%.2f", pageHeightPt)

            val contentBytes = "q\n$wStr 0 0 $hStr 0 0 cm\n/Im0 Do\nQ\n".toByteArray(Charsets.ISO_8859_1)

            offsets[pageObjId] = writer.bytesWritten
            writer.writeAscii(
                "$pageObjId 0 obj\n" +
                    "<< /Type /Page /Parent 2 0 R " +
                    "/MediaBox [0 0 $wStr $hStr] " +
                    "/Resources << /XObject << /Im0 $imageObjId 0 R >> >> " +
                    "/Contents $contentObjId 0 R >>\n" +
                    "endobj\n",
            )

            offsets[imageObjId] = writer.bytesWritten
            writer.writeAscii(
                "$imageObjId 0 obj\n" +
                    "<< /Type /XObject /Subtype /Image " +
                    "/Width ${page.widthPx} /Height ${page.heightPx} " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                    "/Filter /DCTDecode /Length ${page.jpegBytes.size} >>\n" +
                    "stream\n",
            )
            writer.writeBytes(page.jpegBytes)
            writer.writeAscii("\nendstream\nendobj\n")

            offsets[contentObjId] = writer.bytesWritten
            writer.writeAscii(
                "$contentObjId 0 obj\n" +
                    "<< /Length ${contentBytes.size} >>\n" +
                    "stream\n",
            )
            writer.writeBytes(contentBytes)
            writer.writeAscii("endstream\nendobj\n")
        }

        // Exact cross-reference table
        val xrefOffset = writer.bytesWritten
        writer.writeAscii("xref\n0 ${totalObjects + 1}\n")
        writer.writeAscii("0000000000 65535 f \n")
        for (objId in 1..totalObjects) {
            writer.writeAscii(String.format(Locale.US, "%010d 00000 n \n", offsets[objId]))
        }

        writer.writeAscii(
            "trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R >>\n" +
                "startxref\n$xrefOffset\n%%EOF\n",
        )
        output.flush()
    }

    private class CountingByteWriter(private val target: OutputStream) {
        var bytesWritten: Long = 0L
            private set

        fun writeAscii(text: String) {
            writeBytes(text.toByteArray(Charsets.ISO_8859_1))
        }

        fun writeBytes(bytes: ByteArray) {
            target.write(bytes)
            bytesWritten += bytes.size.toLong()
        }
    }
}
