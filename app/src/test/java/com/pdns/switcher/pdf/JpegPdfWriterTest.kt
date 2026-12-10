package com.pdns.switcher.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class JpegPdfWriterTest {
    private val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x00, 0x7F, 0x80.toByte(), 0xFF.toByte(), 0xD9.toByte())

    private fun build(pages: Int): String {
        val out = ByteArrayOutputStream()
        val layout = PdfLayout.layout(1000, 2000, PageSize.A4, PageMargin.Normal)
        JpegPdfWriter(out).use { writer ->
            repeat(pages) { writer.addPage(fakeJpeg, 1000, 2000, layout) }
            writer.finish()
        }
        return String(out.toByteArray(), Charsets.ISO_8859_1)
    }

    @Test
    fun writesHeaderTrailerAndPageCount() {
        val pdf = build(2)
        assertTrue(pdf.startsWith("%PDF-1.4\n"))
        assertTrue(pdf.endsWith("%%EOF\n"))
        assertTrue(pdf.contains("/Type /Pages /Kids [5 0 R 8 0 R] /Count 2"))
        assertTrue(pdf.contains("/Filter /DCTDecode /Length ${fakeJpeg.size}"))
        assertTrue(pdf.contains("/MediaBox [0 0 595 842]"))
    }

    @Test
    fun embedsJpegBytesUnchanged() {
        val pdf = build(1)
        val jpeg = String(fakeJpeg, Charsets.ISO_8859_1)
        assertTrue(pdf.contains("stream\n$jpeg\nendstream"))
    }

    @Test
    fun placesImageFromTheBottomLeftCorner() {
        val pdf = build(1)
        assertTrue(pdf.contains("q 385.00 0 0 770.00 105.00 36.00 cm /Im0 Do Q"))
    }

    @Test
    fun crossReferenceOffsetsPointAtObjects() {
        val pdf = build(3)
        val startXref = pdf.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(pdf.startsWith("xref\n", startXref))
        val lines = pdf.substring(startXref).lines()
        val size = lines[1].substringAfter("0 ").toInt()
        assertEquals(size, pdf.substringAfter("/Size ").substringBefore(" ").toInt())
        for (id in 1 until size) {
            val entry = lines[2 + id]
            assertEquals(20, entry.length + 1)
            val offset = entry.substring(0, 10).toInt()
            assertTrue("object $id at $offset", pdf.startsWith("$id 0 obj\n", offset))
        }
    }

    @Test(expected = IllegalStateException::class)
    fun refusesAnEmptyDocument() {
        JpegPdfWriter(ByteArrayOutputStream()).finish()
    }
}
