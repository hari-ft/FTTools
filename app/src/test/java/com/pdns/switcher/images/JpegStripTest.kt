package com.pdns.switcher.images

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class JpegStripTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun segment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return bytes(0xFF, marker, length shr 8, length and 0xFF) + payload
    }

    private val soi = bytes(0xFF, 0xD8)
    private val eoi = bytes(0xFF, 0xD9)
    private val app0 = segment(0xE0, "JFIF\u0000".toByteArray() + bytes(1, 1, 0, 0, 1, 0, 1, 0, 0))
    private val exif = segment(0xE1, "Exif\u0000\u0000".toByteArray() + ByteArray(40) { 7 })
    private val xmp = segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta/>".toByteArray())
    private val icc = segment(0xE2, "ICC_PROFILE\u0000".toByteArray() + ByteArray(20) { 3 })
    private val iptc = segment(0xED, "Photoshop 3.0\u0000".toByteArray() + ByteArray(10) { 5 })
    private val dqt = segment(0xDB, ByteArray(65) { 1 })
    private val sof = segment(0xC0, bytes(8, 0, 16, 0, 16, 1, 1, 0x11, 0))
    private val dht = segment(0xC4, ByteArray(20) { 2 })
    private val sos = segment(0xDA, bytes(1, 1, 0, 0, 0x3F, 0))
    private val scanData = bytes(0x12, 0xFF, 0x00, 0x34, 0xFF, 0xD0, 0x56, 0x78)

    @Test
    fun dropsExifXmpAndIptcButKeepsTheRest() {
        val input = soi + app0 + exif + xmp + icc + iptc + dqt + sof + dht + sos + scanData + eoi
        val expected = soi + app0 + icc + dqt + sof + dht + sos + scanData + eoi
        assertArrayEquals(expected, JpegStrip.strip(input))
    }

    @Test
    fun leavesCleanJpegUnchanged() {
        val input = soi + app0 + icc + dqt + sof + dht + sos + scanData + eoi
        assertArrayEquals(input, JpegStrip.strip(input))
    }

    @Test
    fun handlesProgressiveScans() {
        val secondScan = bytes(0x9A, 0xFF, 0x00, 0xBC)
        val input = soi + exif + dqt + sof + dht + sos + scanData + dht + sos + secondScan + eoi
        val expected = soi + dqt + sof + dht + sos + scanData + dht + sos + secondScan + eoi
        assertArrayEquals(expected, JpegStrip.strip(input))
    }

    @Test
    fun dropsDataAfterEndMarker() {
        val trailer = "MotionPhoto_Data".toByteArray()
        val input = soi + exif + dqt + sof + sos + scanData + eoi + trailer
        assertArrayEquals(soi + dqt + sof + sos + scanData + eoi, JpegStrip.strip(input))
    }

    @Test
    fun skipsFillBytesBeforeMarkers() {
        val input = soi + bytes(0xFF) + exif + bytes(0xFF, 0xFF) + dqt + sof + sos + scanData + eoi
        assertArrayEquals(soi + dqt + sof + sos + scanData + eoi, JpegStrip.strip(input))
    }

    @Test
    fun addsEndMarkerToTruncatedFile() {
        val input = soi + exif + dqt + sof + sos + scanData
        assertArrayEquals(soi + dqt + sof + sos + scanData + eoi, JpegStrip.strip(input))
    }

    @Test(expected = NotJpegException::class)
    fun rejectsPng() {
        JpegStrip.strip(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
    }

    @Test(expected = NotJpegException::class)
    fun rejectsSegmentRunningPastEnd() {
        JpegStrip.strip(soi + bytes(0xFF, 0xE1, 0x10, 0x00, 1, 2, 3))
    }

    @Test(expected = NotJpegException::class)
    fun rejectsJpegWithoutScan() {
        JpegStrip.strip(soi + app0 + dqt + eoi)
    }
}
