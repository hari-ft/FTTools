package com.pdns.switcher.images

import java.io.ByteArrayOutputStream

class NotJpegException(message: String) : IllegalArgumentException(message)

object JpegStrip {
    private const val APP1 = 0xE1
    private const val APP13 = 0xED
    private const val SOS = 0xDA
    private const val EOI = 0xD9

    fun strip(input: ByteArray): ByteArray {
        if (input.size < 4 || byteAt(input, 0) != 0xFF || byteAt(input, 1) != 0xD8) throw NotJpegException("Not a JPEG file")
        val out = ByteArrayOutputStream(input.size)
        out.write(input, 0, 2)
        var i = 2
        var sawScan = false
        while (i < input.size) {
            if (byteAt(input, i) != 0xFF) throw NotJpegException("Broken JPEG marker at byte $i")
            var m = i + 1
            while (m < input.size && byteAt(input, m) == 0xFF) m++
            if (m >= input.size) break
            val marker = byteAt(input, m)
            when {
                marker == EOI -> {
                    if (!sawScan) throw NotJpegException("JPEG has no image data")
                    out.write(0xFF)
                    out.write(EOI)
                    return out.toByteArray()
                }
                marker in 0xD0..0xD7 || marker == 0x01 -> {
                    out.write(0xFF)
                    out.write(marker)
                    i = m + 1
                }
                else -> {
                    if (m + 2 >= input.size) throw NotJpegException("JPEG segment cut short")
                    val length = (byteAt(input, m + 1) shl 8) or byteAt(input, m + 2)
                    if (length < 2) throw NotJpegException("Bad JPEG segment length")
                    val end = m + 1 + length
                    if (end > input.size) throw NotJpegException("JPEG segment runs past the end")
                    if (marker != APP1 && marker != APP13) {
                        out.write(0xFF)
                        out.write(input, m, 1 + length)
                    }
                    i = end
                    if (marker == SOS) {
                        sawScan = true
                        val dataEnd = entropyEnd(input, end)
                        out.write(input, end, dataEnd - end)
                        i = dataEnd
                    }
                }
            }
        }
        if (!sawScan) throw NotJpegException("JPEG has no image data")
        out.write(0xFF)
        out.write(EOI)
        return out.toByteArray()
    }

    private fun entropyEnd(data: ByteArray, start: Int): Int {
        var j = start
        while (j < data.size - 1) {
            if (byteAt(data, j) != 0xFF) {
                j++
                continue
            }
            val next = byteAt(data, j + 1)
            when {
                next == 0x00 || next in 0xD0..0xD7 -> j += 2
                next == 0xFF -> j++
                else -> return j
            }
        }
        return data.size
    }

    private fun byteAt(data: ByteArray, index: Int): Int = data[index].toInt() and 0xFF
}
