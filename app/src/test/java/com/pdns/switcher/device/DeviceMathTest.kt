package com.pdns.switcher.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DeviceMathTest {
    @Test
    fun bytesUseDecimalUnits() {
        assertEquals("512 B", DeviceMath.formatBytes(512))
        assertEquals("1.5 KB", DeviceMath.formatBytes(1_500))
        assertEquals("7.8 GB", DeviceMath.formatBytes(7_800_000_000))
        assertEquals("128 GB", DeviceMath.formatBytes(128_000_000_000))
        assertEquals("1.0 TB", DeviceMath.formatBytes(1_000_000_000_000))
        assertEquals("Unknown", DeviceMath.formatBytes(-1))
    }

    @Test
    fun percentUsedIsClamped() {
        assertEquals(0.75f, DeviceMath.percentUsed(100, 25), 0.0001f)
        assertEquals(0f, DeviceMath.percentUsed(0, 0), 0.0001f)
        assertEquals(1f, DeviceMath.percentUsed(100, -5), 0.0001f)
    }

    @Test
    fun frequenciesFromKhz() {
        assertEquals("1.80 GHz", DeviceMath.formatKhz(1_800_000))
        assertEquals("2.40 GHz", DeviceMath.formatKhz(2_400_000))
        assertEquals("650 MHz", DeviceMath.formatKhz(650_000))
        assertEquals("Unknown", DeviceMath.formatKhz(null))
        assertEquals("Unknown", DeviceMath.formatKhz(0))
        assertEquals(1_804_800L, DeviceMath.parseKhz("1804800\n"))
        assertNull(DeviceMath.parseKhz("garbage"))
    }

    @Test
    fun screenInchesFromDpi() {
        val inches = DeviceMath.screenInches(1080, 2400, 400f, 400f)!!
        assertEquals(6.58, inches, 0.01)
        assertEquals("6.6\"", DeviceMath.formatInches(inches))
        assertNull(DeviceMath.screenInches(0, 2400, 400f, 400f))
        assertNull(DeviceMath.screenInches(1080, 2400, 0f, 400f))
    }

    @Test
    fun densityBuckets() {
        assertEquals("mdpi", DeviceMath.densityBucket(160))
        assertEquals("xhdpi", DeviceMath.densityBucket(320))
        assertEquals("xxhdpi", DeviceMath.densityBucket(440))
        assertEquals("xxxhdpi", DeviceMath.densityBucket(560))
    }

    @Test
    fun securityPatchIndianStyle() {
        assertEquals("1 Nov 2026", DeviceMath.formatSecurityPatch("2026-11-01"))
        assertEquals("5 Mar 2025", DeviceMath.formatSecurityPatch("2025-03-05"))
        assertEquals("Unknown", DeviceMath.formatSecurityPatch(null))
        assertEquals("weird", DeviceMath.formatSecurityPatch("weird"))
    }

    @Test
    fun uptimeText() {
        assertEquals("5 m", DeviceMath.formatUptime(5 * 60_000L))
        assertEquals("2 h 3 m", DeviceMath.formatUptime((2 * 60 + 3) * 60_000L))
        assertEquals("1 d 1 h 0 m", DeviceMath.formatUptime(25 * 3_600_000L))
    }

    @Test
    fun wifiBands() {
        assertEquals("2.4 GHz", DeviceMath.wifiBand(2437))
        assertEquals("5 GHz", DeviceMath.wifiBand(5180))
        assertEquals("6 GHz", DeviceMath.wifiBand(5955))
        assertEquals("Unknown", DeviceMath.wifiBand(-1))
    }

    @Test
    fun macAddresses() {
        assertNull(DeviceMath.usableMac("02:00:00:00:00:00"))
        assertNull(DeviceMath.usableMac(null))
        assertNull(DeviceMath.usableMac("nonsense"))
        assertEquals("A4:5E:60:12:34:56", DeviceMath.usableMac("a4:5e:60:12:34:56"))
        assertEquals("DA:01:02:03:04:05", DeviceMath.macFromBytes(byteArrayOf(0xda.toByte(), 1, 2, 3, 4, 5)))
        assertNull(DeviceMath.macFromBytes(byteArrayOf(1, 2)))
        assertTrue(DeviceMath.isRandomisedMac("DA:01:02:03:04:05"))
        assertFalse(DeviceMath.isRandomisedMac("A4:5E:60:12:34:56"))
    }

    @Test
    fun ssidCleaning() {
        assertEquals("Home", DeviceMath.cleanSsid("\"Home\""))
        assertNull(DeviceMath.cleanSsid("<unknown ssid>"))
        assertNull(DeviceMath.cleanSsid(null))
    }

    @Test
    fun decibelsFromRms() {
        assertEquals(DeviceMath.SILENCE_DB, DeviceMath.dbfs(DeviceMath.rms(ShortArray(100))), 0.0)
        val full = ShortArray(100) { if (it % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
        assertEquals(0.0, DeviceMath.dbfs(DeviceMath.rms(full)), 0.01)
        assertEquals(-6.02, DeviceMath.dbfs(0.5), 0.01)
        assertEquals(-20.0, DeviceMath.dbfs(0.1), 0.01)
        assertEquals(0f, DeviceMath.meterFraction(DeviceMath.SILENCE_DB), 0.0001f)
        assertEquals(1f, DeviceMath.meterFraction(0.0), 0.0001f)
    }

    @Test
    fun rmsRespectsCount() {
        val samples = ShortArray(10) { if (it < 5) 16384 else 0 }
        assertEquals(0.5, DeviceMath.rms(samples, 5), 0.001)
        assertEquals(0.0, DeviceMath.rms(samples, 0), 0.0)
    }

    @Test
    fun toneHasRightLengthFadeAndPitch() {
        val tone = DeviceMath.tone(48_000, 1_000.0, 100, amplitude = 0.5, fadeMs = 10)
        assertEquals(4_800, tone.size)
        assertEquals(0, tone[0].toInt())
        assertTrue(abs(tone.last().toInt()) < 200)
        val peak = tone.maxOf { abs(it.toInt()) }
        assertTrue(peak in 16_000..16_384)
        var crossings = 0
        for (i in 1 until tone.size) if (tone[i - 1] < 0 && tone[i] >= 0) crossings++
        assertTrue(crossings in 98..101)
        val rms = DeviceMath.rms(tone.copyOfRange(960, 3840))
        assertEquals(0.5 / Math.sqrt(2.0), rms, 0.01)
    }

    @Test
    fun stereoChannels() {
        val mono = shortArrayOf(1, 2, 3)
        assertEquals(listOf<Short>(1, 0, 2, 0, 3, 0), DeviceMath.stereo(mono, left = true, right = false).toList())
        assertEquals(listOf<Short>(0, 1, 0, 2, 0, 3), DeviceMath.stereo(mono, left = false, right = true).toList())
        assertEquals(listOf<Short>(1, 1, 2, 2, 3, 3), DeviceMath.stereo(mono, left = true, right = true).toList())
    }

    @Test
    fun gridCells() {
        assertEquals(16, DeviceMath.gridRows(1080, 2160, 8))
        assertEquals(0, DeviceMath.gridCell(0f, 0f, 800, 1600, 8, 16))
        assertEquals(127, DeviceMath.gridCell(799f, 1599f, 800, 1600, 8, 16))
        assertEquals(9, DeviceMath.gridCell(150f, 150f, 800, 1600, 8, 16))
        assertNull(DeviceMath.gridCell(-1f, 10f, 800, 1600, 8, 16))
        assertNull(DeviceMath.gridCell(10f, 1600f, 800, 1600, 8, 16))
    }

    @Test
    fun sensorNames() {
        assertEquals("Accelerometer", DeviceMath.sensorTypeName("android.sensor.accelerometer", 1))
        assertEquals("Game rotation vector", DeviceMath.sensorTypeName("android.sensor.game_rotation_vector", 15))
        assertEquals("Type 65538", DeviceMath.sensorTypeName(null, 65538))
    }
}
