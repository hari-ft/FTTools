package com.pdns.switcher.screentime.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class RawEvent(val time: Long, val type: Int, val pkg: String, val cls: String? = null)

data class DailyUsage(val date: LocalDate, val pkg: String, val millis: Long, val sessions: Int)

data class HourlyUsage(val date: LocalDate, val hour: Int, val pkg: String, val millis: Long)

data class UsageSession(val date: LocalDate, val pkg: String, val start: Long, val end: Long, val millis: Long)

data class UsageResult(
    val daily: List<DailyUsage>,
    val hourly: List<HourlyUsage>,
    val sessions: List<UsageSession> = emptyList(),
)

object UsageEngine {

    const val ACTIVITY_RESUMED = 1
    const val ACTIVITY_PAUSED = 2
    const val SCREEN_INTERACTIVE = 15
    const val SCREEN_NON_INTERACTIVE = 16
    const val KEYGUARD_SHOWN = 17
    const val KEYGUARD_HIDDEN = 18
    const val ACTIVITY_STOPPED = 23
    const val DEVICE_SHUTDOWN = 26
    const val DEVICE_STARTUP = 27

    val RELEVANT_TYPES = setOf(
        ACTIVITY_RESUMED, ACTIVITY_PAUSED, ACTIVITY_STOPPED, SCREEN_INTERACTIVE, SCREEN_NON_INTERACTIVE,
        KEYGUARD_SHOWN, KEYGUARD_HIDDEN, DEVICE_SHUTDOWN, DEVICE_STARTUP,
    )

    const val SESSION_GAP_MS = 5_000L

    fun compute(
        events: List<RawEvent>,
        ignored: Set<String>,
        rangeStart: Long,
        now: Long,
        zone: ZoneId,
    ): UsageResult {
        val hourly = HashMap<Triple<LocalDate, Int, String>, Long>()
        val sessions = HashMap<Pair<LocalDate, String>, Int>()

        var keyguardShown = events.firstOrNull { it.type == KEYGUARD_SHOWN || it.type == KEYGUARD_HIDDEN }
            ?.let { it.type == KEYGUARD_HIDDEN } ?: false
        var screenOn = events.firstOrNull { it.type == SCREEN_INTERACTIVE || it.type == SCREEN_NON_INTERACTIVE }
            ?.let { it.type == SCREEN_NON_INTERACTIVE } ?: true
        var foregroundPkg: String? = null
        var foregroundActivity: String? = null
        var segmentStart = events.firstOrNull()?.time ?: rangeStart
        var lastActivePkg: String? = null
        var lastActiveEnd = 0L

        class OpenSession(val pkg: String, val start: Long) {
            var end: Long? = null
            val millisByDay = HashMap<LocalDate, Long>()
        }
        val sessionList = ArrayList<UsageSession>()
        var current: OpenSession? = null

        fun dayStart(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()

        fun credit(s: OpenSession, from: Long, to: Long) {
            var a = from
            while (a < to) {
                val day = Instant.ofEpochMilli(a).atZone(zone).toLocalDate()
                val b = minOf(to, dayStart(day.plusDays(1)))
                s.millisByDay.merge(day, b - a, Long::plus)
                a = b
            }
        }

        fun finish(s: OpenSession?) {
            if (s == null) return
            val end = s.end ?: now
            var day = Instant.ofEpochMilli(s.start).atZone(zone).toLocalDate()
            var partStart = s.start
            while (true) {
                val partEnd = minOf(end, dayStart(day.plusDays(1)))
                sessionList += UsageSession(day, s.pkg, partStart, partEnd, s.millisByDay[day] ?: 0L)
                if (partEnd >= end) break
                partStart = partEnd
                day = day.plusDays(1)
            }
        }

        fun activePkg(): String? =
            if (screenOn && !keyguardShown) foregroundPkg?.takeIf { it !in ignored } else null

        fun addTime(pkg: String, start: Long, end: Long) {
            var s = maxOf(start, rangeStart)
            while (s < end) {
                val at = Instant.ofEpochMilli(s).atZone(zone)
                val hourEnd = at.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
                val e = minOf(end, hourEnd)
                hourly.merge(Triple(at.toLocalDate(), at.hour, pkg), e - s, Long::plus)
                s = e
            }
        }

        fun transition(t: Long, change: () -> Unit) {
            val before = activePkg()
            if (before != null && t > segmentStart) {
                addTime(before, segmentStart, t)
                current?.takeIf { it.pkg == before }?.let { credit(it, maxOf(segmentStart, it.start), t) }
            }
            change()
            val after = activePkg()
            if (before != null && before != after) {
                lastActivePkg = before
                lastActiveEnd = t
                current?.takeIf { it.pkg == before }?.end = t
            }
            if (after != null && after != before) {
                val isContinuation = after == lastActivePkg && t - lastActiveEnd < SESSION_GAP_MS
                if (isContinuation) {
                    current?.takeIf { it.pkg == after }?.end = null
                } else {
                    finish(current)

                    current = if (t >= rangeStart) OpenSession(after, t) else null
                    if (t >= rangeStart) {
                        val day = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
                        sessions.merge(day to after, 1, Int::plus)
                    }
                }
            }
            segmentStart = t
        }

        for (e in events) {
            val t = e.time
            when (e.type) {
                ACTIVITY_RESUMED ->
                    transition(t) { foregroundPkg = e.pkg; foregroundActivity = e.cls }

                ACTIVITY_PAUSED, ACTIVITY_STOPPED ->
                    if (e.pkg == foregroundPkg && e.cls == foregroundActivity) {
                        transition(t) { foregroundPkg = null; foregroundActivity = null }
                    }
                SCREEN_INTERACTIVE -> transition(t) { screenOn = true }
                SCREEN_NON_INTERACTIVE -> transition(t) { screenOn = false }
                KEYGUARD_SHOWN -> transition(t) { keyguardShown = true }
                KEYGUARD_HIDDEN -> transition(t) { keyguardShown = false }
                DEVICE_SHUTDOWN, DEVICE_STARTUP ->
                    transition(t) { foregroundPkg = null; foregroundActivity = null; keyguardShown = true }
            }
        }

        transition(now) {}
        finish(current)

        val dailyMillis = HashMap<Pair<LocalDate, String>, Long>()
        hourly.forEach { (k, ms) -> dailyMillis.merge(k.first to k.third, ms, Long::plus) }
        val daily = (dailyMillis.keys + sessions.keys).map { key ->
            DailyUsage(key.first, key.second, dailyMillis[key] ?: 0L, sessions[key] ?: 0)
        }
        return UsageResult(
            daily,
            hourly.map { (k, ms) -> HourlyUsage(k.first, k.second, k.third, ms) },
            sessionList,
        )
    }
}

fun UsageSession.isContinuation(zone: java.time.ZoneId): Boolean =
    start == date.atStartOfDay(zone).toInstant().toEpochMilli()
