package com.pdns.switcher.callrec.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset

class ArchiveMathTest {
    private val nov = YearMonth.of(2026, 11)

    @Test
    fun nothingDueBeforeTheFifteenth() {
        assertNull(ArchiveMath.dueMonth(LocalDate.of(2026, 12, 14)))
        assertNull(ArchiveMath.monthToArchive(LocalDate.of(2026, 12, 1), emptySet()))
    }

    @Test
    fun previousMonthDueFromTheFifteenth() {
        assertEquals(nov, ArchiveMath.dueMonth(LocalDate.of(2026, 12, 15)))
        assertEquals(nov, ArchiveMath.monthToArchive(LocalDate.of(2026, 12, 28), emptySet()))
    }

    @Test
    fun januaryRunCoversDecemberOfPreviousYear() {
        assertEquals(YearMonth.of(2026, 12), ArchiveMath.dueMonth(LocalDate.of(2027, 1, 15)))
    }

    @Test
    fun doneMonthIsNeverDueAgain() {
        assertNull(ArchiveMath.monthToArchive(LocalDate.of(2026, 12, 20), setOf(nov)))
    }

    @Test
    fun nextRunDate() {
        assertEquals(LocalDate.of(2026, 12, 15), ArchiveMath.nextRunDate(LocalDate.of(2026, 12, 10), emptySet()))
        assertEquals(LocalDate.of(2027, 1, 15), ArchiveMath.nextRunDate(LocalDate.of(2026, 12, 10), setOf(nov)))
        assertEquals(LocalDate.of(2026, 12, 20), ArchiveMath.nextRunDate(LocalDate.of(2026, 12, 20), emptySet()))
        assertEquals(LocalDate.of(2027, 1, 15), ArchiveMath.nextRunDate(LocalDate.of(2026, 12, 20), setOf(nov)))
        assertEquals(nov, ArchiveMath.monthCoveredByRun(LocalDate.of(2026, 12, 15)))
    }

    @Test
    fun monthBoundsIncludingLeapFebruary() {
        assertEquals(LocalDate.of(2028, 2, 29), ArchiveMath.lastDay(YearMonth.of(2028, 2)))
        assertEquals(LocalDate.of(2027, 2, 28), ArchiveMath.lastDay(YearMonth.of(2027, 2)))
        assertEquals(LocalDate.of(2026, 11, 30), ArchiveMath.lastDay(nov))
        assertEquals(LocalDate.of(2026, 12, 31), ArchiveMath.lastDay(YearMonth.of(2026, 12)))
    }

    @Test
    fun zipNames() {
        assertEquals("Call recordings 2026-11-01 to 2026-11-30.zip", ArchiveMath.zipName(nov))
        assertEquals("Call recordings 2028-02-01 to 2028-02-29.zip", ArchiveMath.zipName(YearMonth.of(2028, 2)))
        assertEquals(nov, ArchiveMath.parseZipName("Call recordings 2026-11-01 to 2026-11-30.zip"))
        assertNull(ArchiveMath.parseZipName("Call recordings 2026-11-01 to 2026-11-31.zip"))
        assertEquals(nov, ArchiveMath.parseZipName("Call recordings 2026-11-01 to 2026-11-30 (1).zip"))
        assertNull(ArchiveMath.parseZipName("Call recordings 2026-11-01 to 2026-11-30.zip.part"))
    }

    @Test
    fun folderNames() {
        assertEquals("11.26", ArchiveMath.folderName(nov))
        assertEquals("01.27", ArchiveMath.folderName(YearMonth.of(2027, 1)))
        assertEquals("02.05", ArchiveMath.folderName(YearMonth.of(2105, 2)))
    }

    @Test
    fun parsesTimeFromName() {
        assertEquals(
            LocalDateTime.of(2026, 11, 3, 14, 5, 9),
            ArchiveMath.parseNameTime("Amma 2026-11-03 14-05-09.m4a"),
        )
        assertEquals(
            LocalDateTime.of(2026, 11, 30, 23, 59, 59),
            ArchiveMath.parseNameTime("+91 98765 43210 2026-11-30 23-59-59.m4a"),
        )
        assertNull(ArchiveMath.parseNameTime("random.m4a"))
        assertNull(ArchiveMath.parseNameTime("Bad 2026-13-03 14-05-09.m4a"))
    }

    @Test
    fun monthFromNameThenLastModified() {
        val lastModifiedDec = LocalDateTime.of(2026, 12, 1, 0, 0, 5).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(nov, ArchiveMath.recordingMonth("Raj 2026-11-30 23-59-00.m4a", lastModifiedDec, ZoneOffset.UTC))
        assertEquals(YearMonth.of(2026, 12), ArchiveMath.recordingMonth("unnamed.m4a", lastModifiedDec, ZoneOffset.UTC))
    }

    @Test
    fun recordingNameFilter() {
        assertTrue(ArchiveMath.isRecordingName("Raj 2026-11-30 23-59-00.m4a"))
        assertFalse(ArchiveMath.isRecordingName("Call recordings 2026-11-01 to 2026-11-30.zip"))
        assertFalse(ArchiveMath.isRecordingName("Call recordings 2026-11-01 to 2026-11-30.zip.part"))
        assertFalse(ArchiveMath.isRecordingName(".nomedia"))
        assertFalse(ArchiveMath.isRecordingName("calls.csv"))
    }

    @Test
    fun uniqueNameAddsSuffix() {
        val taken = setOf("a.m4a", "a (1).m4a")
        assertEquals("b.m4a", ArchiveMath.uniqueName("b.m4a") { it in taken })
        assertEquals("a (2).m4a", ArchiveMath.uniqueName("a.m4a") { it in taken })
        assertEquals("noext (1)", ArchiveMath.uniqueName("noext") { it == "noext" })
    }

    @Test
    fun pastMonthsOnlyNewestFirst() {
        val months = listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 12), nov, nov)
        assertEquals(listOf(nov, YearMonth.of(2026, 10)), ArchiveMath.pastMonthsWithRecordings(months, LocalDate.of(2026, 12, 10)))
    }

    @Test
    fun labelsAndIds() {
        assertEquals("November 2026", ArchiveMath.monthLabel(nov))
        assertEquals(nov, ArchiveMath.parseMonthKey(ArchiveMath.monthKey(nov)))
        assertTrue(ArchiveMath.notificationId(nov) != ArchiveMath.notificationId(YearMonth.of(2026, 12)))
        assertEquals("1 recording", ArchiveMath.countLabel(1))
        assertEquals("3 recordings", ArchiveMath.countLabel(3))
        assertEquals("1.5 MB", ArchiveMath.formatSize(1_572_864))
        assertEquals("512 B", ArchiveMath.formatSize(512))
    }
}
