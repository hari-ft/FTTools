package com.pdns.switcher.callrec.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class CallIndexTest {
    private val zone = ZoneOffset.UTC

    private fun millis(d: Int, h: Int, m: Int, s: Int) =
        LocalDateTime.of(2026, 11, d, h, m, s).toInstant(zone).toEpochMilli()

    private fun rec(name: String, lengthSeconds: Long, size: Long = 1000): RecordingInfo {
        val start = CallIndex.startMillis(name, zone)!!
        return RecordingInfo(name, start, start + lengthSeconds * 1000, size)
    }

    @Test
    fun labelFromFileName() {
        assertEquals("Amma", CallIndex.label("Amma 2026-11-03 14-05-09.m4a"))
        assertEquals("+91 98765 43210", CallIndex.label("+91 98765 43210 2026-11-03 14-05-09.m4a"))
        assertEquals("odd", CallIndex.label("odd.m4a"))
    }

    @Test
    fun quoting() {
        assertEquals("plain", CallIndex.quote("plain"))
        assertEquals("\"a,b\"", CallIndex.quote("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", CallIndex.quote("say \"hi\""))
        assertEquals("\"two\nlines\"", CallIndex.quote("two\nlines"))
        assertEquals("", CallIndex.quote(""))
        assertEquals("Ravi 😀", CallIndex.quote("Ravi 😀"))
        assertEquals("a,,\"b,c\"", CallIndex.line(listOf("a", "", "b,c")))
    }

    @Test
    fun durations() {
        assertEquals("0:05", CallIndex.formatDuration(5))
        assertEquals("12:00", CallIndex.formatDuration(720))
        assertEquals("", CallIndex.formatDuration(null))
        assertTrue(CallIndex.durationFits(100, 108))
        assertFalse(CallIndex.durationFits(100, 120))
        assertTrue(CallIndex.durationFits(1000, 1140))
        assertFalse(CallIndex.durationFits(1000, 1200))
        assertTrue(CallIndex.durationFits(5, null))
    }

    @Test
    fun window() {
        val start = millis(3, 14, 5, 9)
        assertTrue(CallIndex.inWindow(start + 5_000, start))
        assertFalse(CallIndex.inWindow(start + 6_000, start))
        assertTrue(CallIndex.inWindow(start - 180_000, start))
        assertFalse(CallIndex.inWindow(start - 181_000, start))
    }

    @Test
    fun matchesByLabelAndIgnoresMissedCalls() {
        val r = rec("Amma 2026-11-03 14-05-20.m4a", 120)
        val missed = CallLogEntry(millis(3, 14, 5, 0), 120, 3, "9876543210", "Amma")
        val other = CallLogEntry(millis(3, 14, 5, 15), 118, 2, "9000000000", "Boss")
        val amma = CallLogEntry(millis(3, 14, 5, 10), 121, 1, "+91 98765 43210", "Amma")
        val m = CallIndex.match(listOf(r), listOf(missed, other, amma))
        assertEquals(amma, m[r.fileName])
    }

    @Test
    fun matchesByLastTenDigits() {
        val r = rec("+91 98765 43210 2026-11-03 14-05-20.m4a", 60)
        val call = CallLogEntry(millis(3, 14, 5, 18), 59, 2, "09876543210", null)
        val stranger = CallLogEntry(millis(3, 14, 5, 19), 60, 2, "01234567890", null)
        assertEquals(call, CallIndex.match(listOf(r), listOf(stranger, call))[r.fileName])
    }

    @Test
    fun oneToOneGreedy() {
        val a = rec("Raj 2026-11-03 10-00-05.m4a", 60)
        val b = rec("Raj 2026-11-03 10-01-30.m4a", 60)
        val c1 = CallLogEntry(millis(3, 10, 0, 0), 60, 1, "9876500000", "Raj")
        val c2 = CallLogEntry(millis(3, 10, 1, 25), 61, 1, "9876500000", "Raj")
        val m = CallIndex.match(listOf(a, b), listOf(c1, c2))
        assertEquals(c1, m[a.fileName])
        assertEquals(c2, m[b.fileName])
    }

    @Test
    fun noMatchOutsideToleranceOrWithoutStart() {
        val r = rec("Amma 2026-11-03 14-05-20.m4a", 300)
        val short = CallLogEntry(millis(3, 14, 5, 15), 30, 1, "1", "Amma")
        assertTrue(CallIndex.match(listOf(r), listOf(short)).isEmpty())
        val unnamed = RecordingInfo("odd.m4a", null, millis(3, 14, 10, 0), 10)
        assertTrue(CallIndex.match(listOf(unnamed), listOf(short)).isEmpty())
    }

    @Test
    fun csvHasBomHeaderOldestFirstAndBlanksWithoutCallLog() {
        val later = rec("Zed, \"Z\" 😀 2026-11-05 09-00-00.m4a", 75, 2048)
        val earlier = rec("Amma 2026-11-01 08-30-00.m4a", 10, 100)
        val csv = CallIndex.buildCsv(listOf(later, earlier), emptyList(), zone)
        assertTrue(csv.startsWith("﻿"))
        val lines = csv.removePrefix("﻿").split("\r\n")
        assertEquals("File,Date,Time,Contact,Number,Direction,Call started,Talk time,Recording length,Size", lines[0])
        assertEquals("Amma 2026-11-01 08-30-00.m4a,2026-11-01,08:30:00,Amma,,,,,0:10,100", lines[1])
        assertEquals(
            "\"Zed, \"\"Z\"\" 😀 2026-11-05 09-00-00.m4a\",2026-11-05,09:00:00,\"Zed, \"\"Z\"\" 😀\",,,,,1:15,2048",
            lines[2],
        )
        assertEquals("", lines[3])
        assertEquals(4, lines.size)
    }

    @Test
    fun csvFillsCallColumnsWhenMatched() {
        val r = rec("Amma 2026-11-03 14-05-20.m4a", 120)
        val call = CallLogEntry(millis(3, 14, 5, 10), 121, 1, "+91 98765 43210", "Amma")
        val row = CallIndex.row(r, call, zone)
        assertEquals(listOf("Amma 2026-11-03 14-05-20.m4a", "2026-11-03", "14:05:20", "Amma", "+91 98765 43210", "Incoming", "14:05:10", "2:01", "2:00", "1000"), row)
        assertNull(CallIndex.match(emptyList(), listOf(call))["x"])
    }
}
