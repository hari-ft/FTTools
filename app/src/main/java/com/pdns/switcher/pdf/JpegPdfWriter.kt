package com.pdns.switcher.pdf

import java.io.Closeable
import java.io.OutputStream
import java.util.Locale

class JpegPdfWriter(private val target: OutputStream, private val creator: String = "FTTools") : Closeable {
    private var position = 0L
    private val offsets = mutableMapOf<Int, Long>()
    private val pageIds = mutableListOf<Int>()
    private var nextId = FIRST_FREE_ID
    private var finished = false

    val pageCount: Int get() = pageIds.size

    init {
        write("%PDF-1.4\n")
        write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
    }

    fun addPage(jpeg: ByteArray, pixelWidth: Int, pixelHeight: Int, layout: PageLayout) {
        check(!finished) { "PDF already finished" }
        require(pixelWidth > 0 && pixelHeight > 0) { "Empty image" }
        val imageId = nextId++
        val contentId = nextId++
        val pageId = nextId++

        beginObject(imageId)
        write("<< /Type /XObject /Subtype /Image /Width $pixelWidth /Height $pixelHeight /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
        write(jpeg)
        write("\nendstream\n")
        endObject()

        val bottom = layout.pageHeight - layout.top - layout.height
        val content = "q ${num(layout.width)} 0 0 ${num(layout.height)} ${num(layout.left)} ${num(bottom)} cm /Im0 Do Q\n".toByteArray(Charsets.ISO_8859_1)
        beginObject(contentId)
        write("<< /Length ${content.size} >>\nstream\n")
        write(content)
        write("endstream\n")
        endObject()

        beginObject(pageId)
        write(
            "<< /Type /Page /Parent $PAGES_ID 0 R /MediaBox [0 0 ${layout.pageWidth} ${layout.pageHeight}] " +
                "/Resources << /XObject << /Im0 $imageId 0 R >> >> /Contents $contentId 0 R >>\n",
        )
        endObject()
        pageIds += pageId
    }

    fun finish() {
        if (finished) return
        check(pageIds.isNotEmpty()) { "Add at least one image" }
        finished = true

        beginObject(PAGES_ID)
        write("<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>\n")
        endObject()

        beginObject(CATALOG_ID)
        write("<< /Type /Catalog /Pages $PAGES_ID 0 R >>\n")
        endObject()

        val infoId = nextId++
        beginObject(infoId)
        write("<< /Creator (${escape(creator)}) /Producer (${escape(creator)}) >>\n")
        endObject()

        val size = nextId
        val xrefAt = position
        val xref = StringBuilder()
        xref.append("xref\n0 ").append(size).append('\n')
        xref.append("0000000000 65535 f \n")
        for (id in 1 until size) {
            val offset = offsets[id] ?: 0L
            xref.append(String.format(Locale.ROOT, "%010d 00000 n \n", offset))
        }
        xref.append("trailer\n<< /Size ").append(size).append(" /Root ").append(CATALOG_ID).append(" 0 R /Info ").append(infoId).append(" 0 R >>\n")
        xref.append("startxref\n").append(xrefAt).append("\n%%EOF\n")
        write(xref.toString())
        target.flush()
    }

    override fun close() {
        target.close()
    }

    private fun beginObject(id: Int) {
        offsets[id] = position
        write("$id 0 obj\n")
    }

    private fun endObject() {
        write("endobj\n")
    }

    private fun write(text: String) {
        write(text.toByteArray(Charsets.ISO_8859_1))
    }

    private fun write(bytes: ByteArray) {
        target.write(bytes)
        position += bytes.size
    }

    private fun num(value: Float): String = String.format(Locale.ROOT, "%.2f", value)

    private fun escape(text: String): String =
        text.filter { it.code in 32..126 }.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")

    private companion object {
        const val CATALOG_ID = 1
        const val PAGES_ID = 2
        const val FIRST_FREE_ID = 3
    }
}
