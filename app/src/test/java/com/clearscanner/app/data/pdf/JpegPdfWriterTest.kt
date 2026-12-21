package com.clearscanner.app.data.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class JpegPdfWriterTest {

    @Test
    fun writePdf_singlePageGeneratesValidPdfWithExactXrefOffsets() {
        val fakeJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
            0xFF.toByte(), 0xD9.toByte(),
        )
        val out = ByteArrayOutputStream()
        JpegPdfWriter.writePdf(
            pages = listOf(PdfJpegPage(fakeJpeg, widthPx = 1200, heightPx = 1600)),
            output = out,
        )
        val bytes = out.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)

        assertTrue(text.startsWith("%PDF-1.4\n"))
        assertTrue(text.contains("/Count 1"))
        assertTrue(text.contains("/Filter /DCTDecode"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        verifyExactXrefOffsets(bytes, text, expectedObjects = 5)
    }

    @Test
    fun writePdf_multiPageCalculatesExactByteOffsetsForEveryObject() {
        // Include arbitrary high bytes (> 0x7F) to prove offsets are byte-counted, not UTF-16 String.length.
        val jpeg1 = ByteArray(128) { idx -> (idx * 7).toByte() }
        val jpeg2 = ByteArray(256) { idx -> (0xFF - idx).toByte() }
        val jpeg3 = ByteArray(64) { idx -> (0x80 + idx).toByte() }

        val out = ByteArrayOutputStream()
        JpegPdfWriter.writePdf(
            pages = listOf(
                PdfJpegPage(jpeg1, widthPx = 1000, heightPx = 1400),
                PdfJpegPage(jpeg2, widthPx = 1600, heightPx = 1000), // landscape
                PdfJpegPage(jpeg3, widthPx = 800, heightPx = 1200),
            ),
            output = out,
        )
        val bytes = out.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)

        assertTrue(text.contains("/Count 3"))
        verifyExactXrefOffsets(bytes, text, expectedObjects = 2 + (3 * 3))
    }

    private fun verifyExactXrefOffsets(bytes: ByteArray, text: String, expectedObjects: Int) {
        val startXrefMarker = "startxref\n"
        val startXrefIdx = text.lastIndexOf(startXrefMarker)
        assertTrue("startxref marker missing", startXrefIdx >= 0)
        val xrefOffset = text.substring(startXrefIdx + startXrefMarker.length)
            .lineSequence()
            .first()
            .trim()
            .toInt()

        val xrefHeader = String(bytes, xrefOffset, 5, Charsets.ISO_8859_1)
        assertEquals("xref\n", xrefHeader)

        val xrefLines = String(bytes, xrefOffset, bytes.size - xrefOffset, Charsets.ISO_8859_1)
            .lines()
        assertEquals("xref", xrefLines[0])
        assertEquals("0 ${expectedObjects + 1}", xrefLines[1])
        assertEquals("0000000000 65535 f ", xrefLines[2])

        for (objId in 1..expectedObjects) {
            val entry = xrefLines[2 + objId]
            val offset = entry.substring(0, 10).toInt()
            val expectedObjPrefix = "$objId 0 obj\n"
            val actual = String(bytes, offset, expectedObjPrefix.length, Charsets.ISO_8859_1)
            assertEquals("Xref offset mismatch for object $objId", expectedObjPrefix, actual)
        }
    }
}
