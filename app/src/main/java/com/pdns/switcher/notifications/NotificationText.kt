package com.pdns.switcher.notifications

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class MediaRef(val uri: String, val mime: String)

data class IncomingMessage(val sender: String, val text: String, val timestamp: Long, val media: MediaRef? = null) {
    fun sameAs(other: IncomingMessage): Boolean = sender == other.sender && text == other.text && timestamp == other.timestamp
}

data class StoredMessage(val id: Long, val sender: String, val text: String, val timestamp: Long, val deleted: Boolean)

data class PlannedInsert(val message: IncomingMessage, val deleted: Boolean)

data class MessagePlan(val inserts: List<PlannedInsert>, val markDeleted: Set<Long>) {
    val isEmpty: Boolean get() = inserts.isEmpty() && markDeleted.isEmpty()
}

enum class Retention(val days: Int, val label: String) {
    Day(1, "1 day"),
    Week(7, "7 days"),
    Month(30, "30 days"),
    Quarter(90, "90 days"),
    HalfYear(183, "6 months"),
    Year(365, "1 year"),
    Forever(0, "Forever"),
    ;

    fun cutoff(now: Long): Long? = if (days <= 0) null else now - TimeUnit.DAYS.toMillis(days.toLong())

    companion object {
        val Default = Month

        fun fromDays(days: Int): Retention = entries.firstOrNull { it.days == days } ?: Default
    }
}

data class AppChoice(val packageName: String, val label: String)

object AppChoices {
    val whatsApp = listOf("com.whatsapp", "com.whatsapp.w4b")

    val messagingPackages = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.android.messaging",
        "com.instagram.android",
        "com.facebook.orca",
        "com.facebook.mlite",
    )

    fun isMessagingApp(packageName: String): Boolean = packageName in messagingPackages

    fun suggestionRank(packageName: String): Int = whatsApp.indexOf(packageName).let { if (it < 0) Int.MAX_VALUE else it }

    fun arrange(choices: List<AppChoice>, recorded: Set<String>, query: String): List<AppChoice> {
        val needle = query.trim().lowercase(Locale.ROOT)
        val filtered = choices
            .distinctBy { it.packageName }
            .filter {
                needle.isEmpty() ||
                    it.label.lowercase(Locale.ROOT).contains(needle) ||
                    it.packageName.lowercase(Locale.ROOT).contains(needle)
            }
        val byLabel = compareBy<AppChoice> { it.label.lowercase(Locale.ROOT) }.thenBy { it.packageName }
        val on = filtered.filter { it.packageName in recorded }.sortedWith(byLabel)
        val off = filtered.filter { it.packageName !in recorded }
            .sortedWith(compareBy<AppChoice> { suggestionRank(it.packageName) }.then(byLabel))
        return on + off
    }
}

object MediaNames {
    fun isImage(mime: String?): Boolean = mime?.lowercase(Locale.ROOT)?.startsWith("image/") == true

    fun extension(mime: String): String = when (mime.lowercase(Locale.ROOT).substringBefore(';').trim()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/bmp" -> "bmp"
        else -> "img"
    }

    fun label(mime: String): String {
        val lower = mime.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("image/") -> "📷 Photo"
            lower.startsWith("video/") -> "🎥 Video"
            lower.startsWith("audio/") -> "🎤 Audio"
            else -> "📎 Attachment"
        }
    }
}

object NotificationText {
    const val DELETE_MATCH_WINDOW_MS = 60_000L
    const val SELF_SENDER = "You"

    private val summaryPatterns = listOf(
        Regex("""^\d+ (new |unread )?messages?( from \d+ (chats?|conversations?))?$"""),
        Regex("""^\d+ (new |unread )?messages? in \d+ (chats?|conversations?)$"""),
        Regex("""^checking for new messages$"""),
    )

    private val deletedPlaceholders = setOf(
        "this message was deleted",
        "you deleted this message",
        "this message was deleted by admin",
        "message deleted",
        "this message was removed",
    )

    private val countSuffix = Regex("""\s*\(\d+ (new |unread )?messages?\)\s*$""", RegexOption.IGNORE_CASE)

    private fun normalize(text: String): String =
        text.trim()
            .trimStart { !it.isLetterOrDigit() }
            .trimEnd { !it.isLetterOrDigit() }
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)

    fun isSummaryLine(text: String): Boolean {
        val n = normalize(text)
        return n.isNotEmpty() && summaryPatterns.any { it.matches(n) }
    }

    fun isDeletedPlaceholder(text: String): Boolean = normalize(text) in deletedPlaceholders

    fun cleanConversationTitle(title: String): String = title.replace(countSuffix, "").trim()

    fun fullText(bigText: String?, text: String?, lines: List<String>): String {
        val joined = lines.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        return listOf(bigText, joined, text)
            .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
            .maxByOrNull { it.length }
            .orEmpty()
    }

    fun planMessages(incoming: List<IncomingMessage>, existing: List<StoredMessage>): MessagePlan {
        val inserts = mutableListOf<PlannedInsert>()
        val markDeleted = mutableSetOf<Long>()
        for (message in incoming) {
            if (message.text.isBlank() || isSummaryLine(message.text)) continue
            if (isDeletedPlaceholder(message.text)) {
                val original = findOriginal(message, existing)
                if (original != null) {
                    if (!original.deleted) markDeleted += original.id
                    continue
                }
                val pendingOriginal = inserts.indexOfFirst {
                    !it.deleted && it.message.sender == message.sender && it.message.timestamp == message.timestamp
                }
                if (pendingOriginal >= 0) {
                    inserts[pendingOriginal] = inserts[pendingOriginal].copy(deleted = true)
                    continue
                }
                val alreadyKept = existing.any { it.sender == message.sender && it.timestamp == message.timestamp && isDeletedPlaceholder(it.text) } ||
                    inserts.any { it.message.sameAs(message) }
                if (!alreadyKept) inserts += PlannedInsert(message, deleted = true)
            } else {
                val known = existing.any { it.sender == message.sender && it.text == message.text && it.timestamp == message.timestamp } ||
                    inserts.any { it.message.sameAs(message) }
                if (!known) inserts += PlannedInsert(message, deleted = false)
            }
        }
        return MessagePlan(inserts, markDeleted)
    }

    private fun findOriginal(placeholder: IncomingMessage, existing: List<StoredMessage>): StoredMessage? {
        val candidates = existing.filter { it.sender == placeholder.sender && !isDeletedPlaceholder(it.text) }
        candidates.firstOrNull { it.timestamp == placeholder.timestamp }?.let { return it }
        return candidates
            .filter { abs(it.timestamp - placeholder.timestamp) <= DELETE_MATCH_WINDOW_MS }
            .minByOrNull { abs(it.timestamp - placeholder.timestamp) }
    }
}

object HistoryTime {
    private val full = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
    private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val day = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val dayNoYear = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    private fun format(formatter: DateTimeFormatter, millis: Long, zone: ZoneId): String =
        formatter.format(Instant.ofEpochMilli(millis).atZone(zone))
            .replace("AM", "am")
            .replace("PM", "pm")

    fun full(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String = format(full, millis, zone)

    fun time(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String = format(clock, millis, zone)

    fun day(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String = format(day, millis, zone)

    private fun daysAgo(millis: Long, now: Long, zone: ZoneId): Long {
        val then = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return today.toEpochDay() - then.toEpochDay()
    }

    fun listTime(millis: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val ago = daysAgo(millis, now, zone)
        val sameYear = Instant.ofEpochMilli(millis).atZone(zone).year == Instant.ofEpochMilli(now).atZone(zone).year
        return when {
            ago == 0L -> time(millis, zone)
            ago == 1L -> "Yesterday"
            sameYear -> format(dayNoYear, millis, zone)
            else -> day(millis, zone)
        }
    }

    fun dayLabel(millis: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
        when (daysAgo(millis, now, zone)) {
            0L -> "Today"
            1L -> "Yesterday"
            else -> day(millis, zone)
        }
}
