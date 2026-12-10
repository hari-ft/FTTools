package com.pdns.switcher.callrec.archive

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object ArchiveMath {
    const val RUN_DAY = 15
    private const val NOTIFICATION_ID_BASE = 7_000_000
    private val nameTime = Regex("""(\d{4})-(\d{2})-(\d{2}) (\d{2})-(\d{2})-(\d{2})\.[^.]+$""")
    private val zipPattern = Regex("""^Call recordings (\d{4})-(\d{2})-01 to (\d{4})-(\d{2})-(\d{2})(?: \(\d+\))?\.zip$""")
    private val isoDate = DateTimeFormatter.ISO_LOCAL_DATE

    fun dueMonth(today: LocalDate): YearMonth? =
        if (today.dayOfMonth >= RUN_DAY) YearMonth.from(today).minusMonths(1) else null

    fun monthToArchive(today: LocalDate, done: Set<YearMonth>): YearMonth? =
        dueMonth(today)?.takeIf { it !in done }

    fun nextRunDate(today: LocalDate, done: Set<YearMonth>): LocalDate {
        val thisMonthRun = today.withDayOfMonth(RUN_DAY)
        val previous = YearMonth.from(today).minusMonths(1)
        return when {
            today.dayOfMonth < RUN_DAY && previous !in done -> thisMonthRun
            today.dayOfMonth < RUN_DAY -> thisMonthRun.plusMonths(1)
            previous in done -> thisMonthRun.plusMonths(1)
            else -> today
        }
    }

    fun monthCoveredByRun(runDate: LocalDate): YearMonth = YearMonth.from(runDate).minusMonths(1)

    fun parseNameTime(fileName: String): LocalDateTime? {
        val m = nameTime.find(fileName) ?: return null
        val (y, mo, d, h, mi, s) = m.destructured
        return runCatching {
            LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt())
        }.getOrNull()
    }

    fun recordingMonth(fileName: String, lastModifiedMillis: Long, zone: ZoneId): YearMonth =
        parseNameTime(fileName)?.let { YearMonth.from(it) }
            ?: YearMonth.from(Instant.ofEpochMilli(lastModifiedMillis).atZone(zone))

    fun isRecordingName(fileName: String): Boolean {
        if (fileName.startsWith(".")) return false
        val lower = fileName.lowercase(Locale.ROOT)
        return !lower.endsWith(".zip") && !lower.endsWith(".part") && lower != "calls.csv"
    }

    fun firstDay(month: YearMonth): LocalDate = month.atDay(1)

    fun lastDay(month: YearMonth): LocalDate = month.atEndOfMonth()

    fun zipName(month: YearMonth): String =
        "Call recordings ${firstDay(month).format(isoDate)} to ${lastDay(month).format(isoDate)}.zip"

    fun partName(month: YearMonth): String = zipName(month) + ".part"

    fun parseZipName(fileName: String): YearMonth? {
        val m = zipPattern.matchEntire(fileName) ?: return null
        val (y, mo, y2, mo2, d2) = m.destructured
        if (y != y2 || mo != mo2) return null
        val month = runCatching { YearMonth.of(y.toInt(), mo.toInt()) }.getOrNull() ?: return null
        return month.takeIf { it.lengthOfMonth() == d2.toInt() }
    }

    fun folderName(month: YearMonth): String =
        "%02d.%02d".format(Locale.ROOT, month.monthValue, month.year % 100)

    fun monthLabel(month: YearMonth): String =
        month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + month.year

    fun monthKey(month: YearMonth): String = month.toString()

    fun parseMonthKey(key: String): YearMonth? = runCatching { YearMonth.parse(key) }.getOrNull()

    fun notificationId(month: YearMonth): Int = NOTIFICATION_ID_BASE + month.year * 100 + month.monthValue

    fun uniqueName(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 1
        while (true) {
            val candidate = "$base ($n)$ext"
            if (!taken(candidate)) return candidate
            n++
        }
    }

    fun pastMonthsWithRecordings(months: Collection<YearMonth>, today: LocalDate): List<YearMonth> {
        val current = YearMonth.from(today)
        return months.filter { it < current }.distinct().sortedDescending()
    }

    fun formatSize(bytes: Long): String {
        val kb = 1024.0
        return when {
            bytes < kb -> "$bytes B"
            bytes < kb * kb -> "%.0f KB".format(Locale.ROOT, bytes / kb)
            bytes < kb * kb * kb -> "%.1f MB".format(Locale.ROOT, bytes / (kb * kb))
            else -> "%.2f GB".format(Locale.ROOT, bytes / (kb * kb * kb))
        }
    }

    fun countLabel(count: Int): String = if (count == 1) "1 recording" else "$count recordings"
}
