package com.pdns.switcher.callrec.archive

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

data class RecordingInfo(
    val fileName: String,
    val startMillis: Long?,
    val lastModifiedMillis: Long,
    val sizeBytes: Long,
) {
    val lengthSeconds: Long?
        get() = startMillis?.let { (lastModifiedMillis - it) / 1000 }?.takeIf { it >= 0 }
}

data class CallLogEntry(
    val dateMillis: Long,
    val durationSeconds: Long,
    val type: Int,
    val number: String,
    val cachedName: String?,
)

object CallIndex {
    const val FILE_NAME = "calls.csv"
    const val TYPE_INCOMING = 1
    const val TYPE_OUTGOING = 2
    private const val BOM = "﻿"
    private const val EARLY_MS = 5_000L
    private const val LATE_MS = 180_000L
    private const val LABEL_MISS_COST = 1_000_000L
    private val labelPattern = Regex("""^(.*?)\s*\d{4}-\d{2}-\d{2} \d{2}-\d{2}-\d{2}\.[^.]+$""")
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

    val HEADER = listOf(
        "File", "Date", "Time", "Contact", "Number", "Direction",
        "Call started", "Talk time", "Recording length", "Size",
    )

    fun label(fileName: String): String =
        labelPattern.matchEntire(fileName)?.groupValues?.get(1)?.trim()
            ?: fileName.substringBeforeLast('.', fileName).trim()

    fun startMillis(fileName: String, zone: ZoneId): Long? =
        ArchiveMath.parseNameTime(fileName)?.atZone(zone)?.toInstant()?.toEpochMilli()

    fun lastDigits(text: String, count: Int = 10): String = text.filter(Char::isDigit).takeLast(count)

    fun labelMatches(label: String, call: CallLogEntry): Boolean {
        val name = call.cachedName?.trim().orEmpty()
        if (name.isNotEmpty() && name.equals(label.trim(), ignoreCase = true)) return true
        val labelDigits = lastDigits(label)
        return labelDigits.length >= 7 && labelDigits == lastDigits(call.number)
    }

    fun durationFits(talkSeconds: Long, recordingSeconds: Long?): Boolean {
        if (recordingSeconds == null) return true
        val tolerance = max(10.0, recordingSeconds * 0.15)
        return abs(talkSeconds - recordingSeconds) <= tolerance
    }

    fun inWindow(callDateMillis: Long, recordingStartMillis: Long): Boolean =
        callDateMillis <= recordingStartMillis + EARLY_MS && recordingStartMillis <= callDateMillis + LATE_MS

    fun match(recordings: List<RecordingInfo>, calls: List<CallLogEntry>): Map<String, CallLogEntry> {
        data class Candidate(val rec: Int, val call: Int, val cost: Long)
        val pairs = mutableListOf<Candidate>()
        recordings.forEachIndexed { ri, rec ->
            val start = rec.startMillis ?: return@forEachIndexed
            val length = rec.lengthSeconds
            val label = label(rec.fileName)
            calls.forEachIndexed { ci, call ->
                if (call.type != TYPE_INCOMING && call.type != TYPE_OUTGOING) return@forEachIndexed
                if (!inWindow(call.dateMillis, start)) return@forEachIndexed
                if (!durationFits(call.durationSeconds, length)) return@forEachIndexed
                val labelCost = if (labelMatches(label, call)) 0L else LABEL_MISS_COST
                val timeCost = abs(start - call.dateMillis) / 1000
                val durationCost = length?.let { abs(call.durationSeconds - it) } ?: 0L
                pairs += Candidate(ri, ci, labelCost + timeCost + durationCost)
            }
        }
        pairs.sortWith(compareBy<Candidate> { it.cost }.thenBy { it.rec }.thenBy { it.call })
        val usedRecs = HashSet<Int>()
        val usedCalls = HashSet<Int>()
        val result = LinkedHashMap<String, CallLogEntry>()
        pairs.forEach { p ->
            if (p.rec in usedRecs || p.call in usedCalls) return@forEach
            usedRecs += p.rec
            usedCalls += p.call
            result[recordings[p.rec].fileName] = calls[p.call]
        }
        return result
    }

    fun formatDuration(seconds: Long?): String {
        if (seconds == null || seconds < 0) return ""
        return "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
    }

    fun direction(type: Int): String = when (type) {
        TYPE_INCOMING -> "Incoming"
        TYPE_OUTGOING -> "Outgoing"
        else -> ""
    }

    fun row(rec: RecordingInfo, call: CallLogEntry?, zone: ZoneId): List<String> {
        val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(rec.startMillis ?: rec.lastModifiedMillis), zone)
        return listOf(
            rec.fileName,
            start.format(dateFormat),
            start.format(timeFormat),
            label(rec.fileName),
            call?.number.orEmpty(),
            call?.let { direction(it.type) }.orEmpty(),
            call?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.dateMillis), zone).format(timeFormat) }.orEmpty(),
            call?.let { formatDuration(it.durationSeconds) }.orEmpty(),
            formatDuration(rec.lengthSeconds),
            rec.sizeBytes.toString(),
        )
    }

    fun quote(field: String): String =
        if (field.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) "\"" + field.replace("\"", "\"\"") + "\""
        else field

    fun line(fields: List<String>): String = fields.joinToString(",") { quote(it) }

    fun sortOldestFirst(recordings: List<RecordingInfo>): List<RecordingInfo> =
        recordings.sortedWith(compareBy<RecordingInfo> { it.startMillis ?: it.lastModifiedMillis }.thenBy { it.fileName })

    fun buildCsv(recordings: List<RecordingInfo>, calls: List<CallLogEntry>, zone: ZoneId): String {
        val matches = match(recordings, calls)
        val sb = StringBuilder(BOM)
        sb.append(line(HEADER)).append("\r\n")
        sortOldestFirst(recordings).forEach { rec ->
            sb.append(line(row(rec, matches[rec.fileName], zone))).append("\r\n")
        }
        return sb.toString()
    }
}
