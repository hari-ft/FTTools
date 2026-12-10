package com.pdns.switcher.callrec

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

enum class CallType {
    Incoming, Outgoing, Missed, Rejected, Other;

    val answered: Boolean get() = this == Incoming || this == Outgoing
}

data class CallEntry(
    val id: Long,
    val number: String,
    val name: String?,
    val date: Long,
    val durationSec: Long,
    val type: CallType,
)

data class RecordingFile(
    val path: String,
    val fileName: String,
    val size: Long,
    val lastModified: Long,
    val metadataLengthMs: Long? = null,
)

data class CallRecording(
    val path: String,
    val fileName: String,
    val size: Long,
    val label: String?,
    val start: Long,
    val end: Long?,
    val lengthMs: Long?,
    val call: CallEntry? = null,
)

data class ContactGroup(
    val key: String,
    val title: String,
    val number: String?,
    val calls: List<CallEntry>,
    val recordings: List<CallRecording>,
) {
    val latest: Long get() = max(calls.firstOrNull()?.date ?: 0L, recordings.firstOrNull()?.start ?: 0L)
    val latestType: CallType? get() = calls.firstOrNull()?.type
    val recordedCalls: Int get() = recordings.count { it.call != null }
}

data class CallRecLibrary(
    val groups: List<ContactGroup>,
    val unmatched: List<CallRecording>,
    val recordingCount: Int,
    val callCount: Int,
)

object RecordingMatcher {
    const val EARLY_MS = 5_000L
    const val LATE_MS = 180_000L
    const val MIN_SLACK_MS = 10_000L
    const val SLACK_PERCENT = 15
    const val MAX_LENGTH_MS = 6 * 3_600_000L
    private const val TYPICAL_RING_MS = 15_000L
    const val UNMATCHED_KEY = "unmatched"

    private val dashedStamp = Regex("""^(.*?)[\s_-]*(\d{4}-\d{2}-\d{2})[ _](\d{2}-\d{2}-\d{2})(?:\s*\(\d+\))?$""")
    private val compactStamp = Regex("""(\d{8})[_-]?(\d{6})""")
    private val dashedFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss", Locale.ROOT)
    private val compactFormat = DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)
    private val genericLabels = setOf("rec", "record", "recording", "call", "callrecord", "callrecording", "voice")

    fun baseName(fileName: String): String = fileName.substringBeforeLast('.', fileName)

    private fun parseStamp(text: String, format: DateTimeFormatter, zone: ZoneId): Long? = try {
        LocalDateTime.parse(text, format).atZone(zone).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        null
    }

    fun hasTimestamp(fileName: String, zone: ZoneId = ZoneId.systemDefault()): Boolean = stampOf(baseName(fileName), zone) != null

    private fun stampOf(base: String, zone: ZoneId): Pair<String?, Long>? {
        dashedStamp.matchEntire(base)?.let { m ->
            val start = parseStamp("${m.groupValues[2]} ${m.groupValues[3]}", dashedFormat, zone)
            if (start != null) return cleanLabel(m.groupValues[1]) to start
        }
        compactStamp.find(base)?.let { m ->
            val start = parseStamp(m.groupValues[1] + m.groupValues[2], compactFormat, zone)
            if (start != null) return cleanLabel(base.removeRange(m.range)) to start
        }
        return null
    }

    private fun cleanLabel(raw: String): String? {
        val trimmed = raw.trim { it.isWhitespace() || it == '_' || it == '-' }
        if (trimmed.isEmpty()) return null
        val plain = trimmed.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        return trimmed.takeUnless { plain.isNotEmpty() && plain in genericLabels }
    }

    fun parse(file: RecordingFile, zone: ZoneId = ZoneId.systemDefault()): CallRecording {
        val base = baseName(file.fileName)
        val stamp = stampOf(base, zone)
        if (stamp == null) {
            val length = file.metadataLengthMs?.takeIf { it > 0 }
            return CallRecording(
                path = file.path,
                fileName = file.fileName,
                size = file.size,
                label = cleanLabel(base),
                start = file.lastModified - (length ?: 0L),
                end = file.lastModified,
                lengthMs = length,
            )
        }
        val (label, start) = stamp
        val end = file.lastModified.takeIf { it >= start && it - start <= MAX_LENGTH_MS }
        return CallRecording(
            path = file.path,
            fileName = file.fileName,
            size = file.size,
            label = label,
            start = start,
            end = end,
            lengthMs = file.metadataLengthMs?.takeIf { it > 0 } ?: end?.minus(start),
        )
    }

    fun digitsKey(number: String?): String {
        val digits = number.orEmpty().filter { it in '0'..'9' }
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun isNumberLike(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        val digits = label.count { it in '0'..'9' }
        return digits >= 3 && label.all { it in '0'..'9' || it in "+ -()" }
    }

    fun sameName(a: String?, b: String?): Boolean =
        !a.isNullOrBlank() && !b.isNullOrBlank() && a.trim().equals(b.trim(), ignoreCase = true)

    fun labelMatches(label: String?, call: CallEntry): Boolean = when {
        label.isNullOrBlank() -> false
        isNumberLike(label) -> digitsKey(label).let { it.isNotEmpty() && it == digitsKey(call.number) }
        else -> sameName(label, call.name)
    }

    private fun labelConflicts(label: String?, call: CallEntry): Boolean = when {
        label.isNullOrBlank() -> false
        isNumberLike(label) -> digitsKey(call.number).isNotEmpty() && digitsKey(label) != digitsKey(call.number)
        else -> !call.name.isNullOrBlank() && !sameName(label, call.name)
    }

    fun lengthFits(lengthMs: Long?, call: CallEntry): Boolean {
        if (lengthMs == null) return false
        val talkMs = call.durationSec * 1000
        return abs(lengthMs - talkMs) <= max(MIN_SLACK_MS, talkMs * SLACK_PERCENT / 100)
    }

    fun inWindow(start: Long, callDate: Long): Boolean = callDate <= start + EARLY_MS && start <= callDate + LATE_MS

    fun score(recording: CallRecording, call: CallEntry): Double? {
        if (!call.type.answered || call.durationSec <= 0) return null
        if (!inWindow(recording.start, call.date)) return null
        val label = labelMatches(recording.label, call)
        val fits = lengthFits(recording.lengthMs, call)
        if (!label && !fits) return null
        var score = 0.0
        if (label) score += 1000
        if (fits) score += 500
        if (labelConflicts(recording.label, call)) score -= 300
        score -= abs(recording.start - call.date - TYPICAL_RING_MS) / 1000.0 / 10
        recording.lengthMs?.let { score -= abs(it - call.durationSec * 1000) / 1000.0 }
        return score
    }

    fun match(recordings: List<CallRecording>, calls: List<CallEntry>): List<CallRecording> {
        val sorted = calls.filter { it.type.answered && it.durationSec > 0 }.sortedBy { it.date }
        val dates = LongArray(sorted.size) { sorted[it].date }
        val candidates = ArrayList<Triple<Double, Int, Int>>()
        recordings.forEachIndexed { r, rec ->
            var i = lowerBound(dates, rec.start - LATE_MS)
            while (i < sorted.size && sorted[i].date <= rec.start + EARLY_MS) {
                score(rec, sorted[i])?.let { candidates += Triple(it, r, i) }
                i++
            }
        }
        candidates.sortWith(compareByDescending<Triple<Double, Int, Int>> { it.first }.thenBy { it.second }.thenBy { it.third })
        val callFor = arrayOfNulls<CallEntry>(recordings.size)
        val usedCalls = BooleanArray(sorted.size)
        for ((_, r, c) in candidates) {
            if (callFor[r] != null || usedCalls[c]) continue
            callFor[r] = sorted[c]
            usedCalls[c] = true
        }
        return recordings.mapIndexed { i, rec -> rec.copy(call = callFor[i]) }
    }

    private fun lowerBound(values: LongArray, target: Long): Int {
        var lo = 0
        var hi = values.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (values[mid] < target) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun callKey(call: CallEntry): String {
        val digits = digitsKey(call.number)
        if (digits.isNotEmpty()) return "n:$digits"
        return "p:" + (call.name?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: "private")
    }

    fun build(calls: List<CallEntry>, files: List<CallRecording>): CallRecLibrary {
        val recordings = match(files, calls)
        val sortedCalls = calls.sortedByDescending { it.date }
        val callsByKey = LinkedHashMap<String, MutableList<CallEntry>>()
        sortedCalls.forEach { callsByKey.getOrPut(callKey(it)) { mutableListOf() } += it }
        val keyByName = HashMap<String, String>()
        callsByKey.forEach { (key, list) ->
            list.mapNotNull { it.name?.trim()?.lowercase(Locale.ROOT)?.takeIf { n -> n.isNotEmpty() } }.distinct().forEach { keyByName.putIfAbsent(it, key) }
        }
        val recsByKey = LinkedHashMap<String, MutableList<CallRecording>>()
        recordings.forEach { rec ->
            val key = rec.call?.let(::callKey) ?: labelKey(rec.label, keyByName) ?: return@forEach
            recsByKey.getOrPut(key) { mutableListOf() } += rec
        }
        val keys = LinkedHashSet<String>().apply {
            addAll(callsByKey.keys)
            addAll(recsByKey.keys)
        }
        val groups = keys.map { key ->
            val groupCalls = callsByKey[key].orEmpty()
            val groupRecs = recsByKey[key].orEmpty().sortedByDescending { it.start }
            ContactGroup(
                key = key,
                title = titleFor(key, groupCalls, groupRecs),
                number = groupCalls.firstOrNull { it.number.isNotBlank() }?.number
                    ?: groupRecs.firstOrNull { isNumberLike(it.label) }?.label,
                calls = groupCalls,
                recordings = groupRecs,
            )
        }.sortedByDescending { it.latest }
        val unmatched = recordings.filter { it.call == null }.sortedByDescending { it.start }
        return CallRecLibrary(groups, unmatched, recordings.size, calls.size)
    }

    private fun labelKey(label: String?, keyByName: Map<String, String>): String? {
        if (label.isNullOrBlank()) return null
        if (isNumberLike(label)) return digitsKey(label).takeIf { it.isNotEmpty() }?.let { "n:$it" }
        val lower = label.trim().lowercase(Locale.ROOT)
        return keyByName[lower] ?: "l:$lower"
    }

    private fun titleFor(key: String, calls: List<CallEntry>, recordings: List<CallRecording>): String =
        calls.firstOrNull { !it.name.isNullOrBlank() }?.name?.trim()
            ?: recordings.firstOrNull { !it.label.isNullOrBlank() && !isNumberLike(it.label) }?.label
            ?: calls.firstOrNull { it.number.isNotBlank() }?.number
            ?: recordings.firstOrNull { !it.label.isNullOrBlank() }?.label
            ?: if (key.startsWith("p:")) "Private number" else key.substringAfter(':')

    fun matchesQuery(group: ContactGroup, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        if (group.title.contains(q, ignoreCase = true)) return true
        val digits = q.filter { it in '0'..'9' }
        if (digits.isEmpty() || digits.length != q.count { it.isLetterOrDigit() }) return false
        return group.calls.any { it.number.filter { c -> c in '0'..'9' }.contains(digits) } ||
            group.number?.filter { it in '0'..'9' }?.contains(digits) == true
    }

    fun lengthLabel(ms: Long): String {
        val total = (ms + 500) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
    }

    private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val dayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val fullFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    private fun lowerAmPm(text: String) = text.replace("AM", "am").replace("PM", "pm")

    fun whenLabel(millis: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day = at.toLocalDate()
        return lowerAmPm(
            when {
                day == today -> at.format(timeFormat)
                day == today.minusDays(1) -> "Yesterday, " + at.format(timeFormat)
                day.year == today.year -> at.format(dayFormat)
                else -> at.format(fullFormat)
            }
        )
    }

    fun dateTimeLabel(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(millis).atZone(zone)
        return lowerAmPm(at.format(fullFormat) + ", " + at.format(timeFormat))
    }
}
