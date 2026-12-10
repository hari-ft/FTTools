package com.pdns.switcher.callrec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RecordingMatcherTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toInstant().toEpochMilli()

    private fun file(name: String, modified: Long, size: Long = 1000, length: Long? = null) =
        RecordingFile("/sdcard/Recordings/Record/Call/$name", name, size, modified, length)

    private fun call(id: Long, number: String, name: String?, date: Long, seconds: Long, type: CallType = CallType.Incoming) =
        CallEntry(id, number, name, date, seconds, type)

    @Test
    fun parsesContactNameAndStart() {
        val rec = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        assertEquals("Amma", rec.label)
        assertEquals(at(2026, 12, 10, 14, 16, 33), rec.start)
        assertEquals(113_000L, rec.lengthMs)
    }

    @Test
    fun parsesNumberLabelAndNamesWithSpacesBracketsAndEmoji() {
        val number = RecordingMatcher.parse(file("+919876543210 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 17, 0)), zone)
        assertEquals("+919876543210", number.label)
        val fancy = RecordingMatcher.parse(file("Ravi (Office) 2 😀 2026-01-02 09-05-07.m4a", at(2026, 1, 2, 9, 6, 0)), zone)
        assertEquals("Ravi (Office) 2 😀", fancy.label)
        assertEquals(at(2026, 1, 2, 9, 5, 7), fancy.start)
    }

    @Test
    fun parsesRecPrefixWithoutLabel() {
        val rec = RecordingMatcher.parse(file("REC20190209172545.mp3", at(2019, 2, 9, 17, 30, 0)), zone)
        assertNull(rec.label)
        assertEquals(at(2019, 2, 9, 17, 25, 45), rec.start)
    }

    @Test
    fun fileWithoutTimeUsesModifiedTimeAndMetadataLength() {
        val modified = at(2020, 5, 1, 10, 0, 0)
        val rec = RecordingMatcher.parse(file("amma.aac", modified, length = 60_000L), zone)
        assertEquals("amma", rec.label)
        assertEquals(modified - 60_000L, rec.start)
        assertEquals(60_000L, rec.lengthMs)
        assertFalse(RecordingMatcher.hasTimestamp("amma.aac", zone))
        assertTrue(RecordingMatcher.hasTimestamp("Amma 2026-12-10 14-16-33.m4a", zone))
    }

    @Test
    fun implausibleModifiedTimeGivesNoLength() {
        val rec = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-33.m4a", at(2026, 12, 20, 0, 0, 0)), zone)
        assertNull(rec.end)
        assertNull(rec.lengthMs)
    }

    @Test
    fun digitsKeyKeepsLastTenDigits() {
        assertEquals("9876543210", RecordingMatcher.digitsKey("+91 98765-43210"))
        assertEquals("9876543210", RecordingMatcher.digitsKey("09876543210"))
        assertEquals("12345", RecordingMatcher.digitsKey("12345"))
        assertEquals("", RecordingMatcher.digitsKey(null))
    }

    @Test
    fun matchesTheVerifiedVivoExample() {
        val rec = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        val c = call(1, "+919876543210", "Amma", at(2026, 12, 10, 14, 16, 6), 112)
        val result = RecordingMatcher.match(listOf(rec), listOf(c))
        assertSame(c, result.single().call)
    }

    @Test
    fun matchesByNumberLabelWhenNameIsMissing() {
        val rec = RecordingMatcher.parse(file("+919876543210 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        val c = call(1, "9876543210", null, at(2026, 12, 10, 14, 16, 20), 112, CallType.Outgoing)
        assertSame(c, RecordingMatcher.match(listOf(rec), listOf(c)).single().call)
    }

    @Test
    fun rejectsCallsOutsideTheWindowOrUnanswered() {
        val rec = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        val tooEarly = call(1, "1", "Amma", at(2026, 12, 10, 14, 10, 0), 112)
        val tooLate = call(2, "1", "Amma", at(2026, 12, 10, 14, 16, 40), 112)
        val missed = call(3, "1", "Amma", at(2026, 12, 10, 14, 16, 10), 0, CallType.Missed)
        assertNull(RecordingMatcher.match(listOf(rec), listOf(tooEarly, tooLate, missed)).single().call)
    }

    @Test
    fun lengthAloneMatchesWhenLabelIsUnknown() {
        val rec = RecordingMatcher.parse(file("REC20261210141633.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        val c = call(1, "5550001111", "Someone", at(2026, 12, 10, 14, 16, 6), 110)
        assertSame(c, RecordingMatcher.match(listOf(rec), listOf(c)).single().call)
        val wrongLength = call(2, "5550001111", "Someone", at(2026, 12, 10, 14, 16, 6), 30)
        assertNull(RecordingMatcher.match(listOf(rec), listOf(wrongLength)).single().call)
    }

    @Test
    fun lengthSlackIsTenSecondsOrFifteenPercent() {
        val c = call(1, "1", null, 0, 50)
        assertTrue(RecordingMatcher.lengthFits(60_000L, c))
        assertFalse(RecordingMatcher.lengthFits(61_000L, c))
        assertFalse(RecordingMatcher.lengthFits(null, c))
        val long = call(2, "1", null, 0, 1000)
        assertTrue(RecordingMatcher.lengthFits(1_150_000L, long))
        assertFalse(RecordingMatcher.lengthFits(1_151_000L, long))
    }

    @Test
    fun assignsOneToOneByBestScore() {
        val callA = call(1, "1111111111", "Amma", at(2026, 12, 10, 14, 16, 6), 112)
        val callB = call(2, "2222222222", "Appa", at(2026, 12, 10, 14, 16, 20), 115)
        val recA = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        val recB = RecordingMatcher.parse(file("Appa 2026-12-10 14-16-35.m4a", at(2026, 12, 10, 14, 18, 30)), zone)
        val result = RecordingMatcher.match(listOf(recA, recB), listOf(callA, callB)).associate { it.label to it.call }
        assertSame(callA, result["Amma"])
        assertSame(callB, result["Appa"])
    }

    @Test
    fun aCallGetsAtMostOneRecording() {
        val c = call(1, "1111111111", "Amma", at(2026, 12, 10, 14, 16, 6), 112)
        val first = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        val second = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-34.m4a", at(2026, 12, 10, 14, 17, 0)), zone)
        val result = RecordingMatcher.match(listOf(first, second), listOf(c))
        assertSame(c, result[0].call)
        assertNull(result[1].call)
    }

    @Test
    fun buildGroupsByNumberAndAttachesUnmatchedByLabel() {
        val c1 = call(1, "+91 98765 43210", "Amma", at(2026, 12, 10, 14, 16, 6), 112)
        val c2 = call(2, "09876543210", null, at(2026, 12, 9, 9, 0, 0), 0, CallType.Missed)
        val c3 = call(3, "5550001111", null, at(2026, 12, 8, 9, 0, 0), 30, CallType.Outgoing)
        val matched = RecordingMatcher.parse(file("Amma 2026-12-10 14-16-33.m4a", at(2026, 12, 10, 14, 18, 26)), zone)
        val oldByName = RecordingMatcher.parse(file("Amma 2020-01-01 10-00-00.m4a", at(2020, 1, 1, 10, 1, 0)), zone)
        val stranger = RecordingMatcher.parse(file("Friend 2021-01-01 10-00-00.m4a", at(2021, 1, 1, 10, 1, 0)), zone)
        val anonymous = RecordingMatcher.parse(file("REC20190209172545.mp3", at(2019, 2, 9, 17, 30, 0)), zone)
        val lib = RecordingMatcher.build(listOf(c1, c2, c3), listOf(matched, oldByName, stranger, anonymous))

        val amma = lib.groups.first { it.key == "n:9876543210" }
        assertEquals("Amma", amma.title)
        assertEquals(2, amma.calls.size)
        assertEquals(listOf(matched.path, oldByName.path), amma.recordings.map { it.path })
        assertEquals(1, amma.recordedCalls)
        assertEquals(CallType.Incoming, amma.latestType)

        val friend = lib.groups.first { it.key == "l:friend" }
        assertEquals("Friend", friend.title)
        assertTrue(friend.calls.isEmpty())

        assertEquals("5550001111", lib.groups.first { it.key == "n:5550001111" }.title)
        assertEquals(3, lib.unmatched.size)
        assertEquals(4, lib.recordingCount)
        assertEquals(3, lib.callCount)
        assertEquals("n:9876543210", lib.groups.first().key)
    }

    @Test
    fun searchMatchesNameOrDigits() {
        val group = ContactGroup("n:9876543210", "Amma", "+919876543210", listOf(call(1, "+919876543210", "Amma", 0, 10)), emptyList())
        assertTrue(RecordingMatcher.matchesQuery(group, "amm"))
        assertTrue(RecordingMatcher.matchesQuery(group, "98765"))
        assertTrue(RecordingMatcher.matchesQuery(group, "+91 98765"))
        assertTrue(RecordingMatcher.matchesQuery(group, " "))
        assertFalse(RecordingMatcher.matchesQuery(group, "12345"))
        assertFalse(RecordingMatcher.matchesQuery(group, "appa"))
    }

    @Test
    fun lengthAndDateLabels() {
        assertEquals("0:07", RecordingMatcher.lengthLabel(7_000))
        assertEquals("1:52", RecordingMatcher.lengthLabel(112_000))
        assertEquals("1:02:03", RecordingMatcher.lengthLabel(3_723_000))
        val now = at(2026, 12, 10, 18, 0, 0)
        assertEquals("2:16 pm", RecordingMatcher.whenLabel(at(2026, 12, 10, 14, 16, 33), now, zone))
        assertEquals("Yesterday, 9:00 am", RecordingMatcher.whenLabel(at(2026, 12, 9, 9, 0, 0), now, zone))
        assertEquals("3 Mar", RecordingMatcher.whenLabel(at(2026, 3, 3, 9, 0, 0), now, zone))
        assertEquals("9 Feb 2019", RecordingMatcher.whenLabel(at(2019, 2, 9, 9, 0, 0), now, zone))
        assertEquals("10 Dec 2026, 2:16 pm", RecordingMatcher.dateTimeLabel(at(2026, 12, 10, 14, 16, 33), zone))
    }
}
