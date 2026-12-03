package com.pdns.switcher.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class NotificationTextTest {
    private val asha1 = IncomingMessage("Asha", "Hi", 1_000L)
    private val asha2 = IncomingMessage("Asha", "📷 Photo", 2_000L)

    @Test
    fun summaryLinesAreRecognised() {
        assertTrue(NotificationText.isSummaryLine("5 new messages"))
        assertTrue(NotificationText.isSummaryLine("1 new message"))
        assertTrue(NotificationText.isSummaryLine("3 messages from 2 chats"))
        assertTrue(NotificationText.isSummaryLine("12 new messages from 4 chats"))
        assertTrue(NotificationText.isSummaryLine("Checking for new messages"))
        assertFalse(NotificationText.isSummaryLine("I have 5 new messages for you"))
        assertFalse(NotificationText.isSummaryLine("📷 Photo"))
        assertFalse(NotificationText.isSummaryLine("2 missed voice calls"))
    }

    @Test
    fun deletedPlaceholdersAreRecognised() {
        assertTrue(NotificationText.isDeletedPlaceholder("This message was deleted"))
        assertTrue(NotificationText.isDeletedPlaceholder("🚫 This message was deleted."))
        assertTrue(NotificationText.isDeletedPlaceholder("You deleted this message"))
        assertFalse(NotificationText.isDeletedPlaceholder("Was this message deleted?"))
    }

    @Test
    fun conversationTitleDropsMessageCount() {
        assertEquals("Family", NotificationText.cleanConversationTitle("Family (3 messages)"))
        assertEquals("Family", NotificationText.cleanConversationTitle("Family"))
    }

    @Test
    fun repostedMessagesAreNotDuplicated() {
        val existing = listOf(StoredMessage(1, "Asha", "Hi", 1_000L, deleted = false))
        val plan = NotificationText.planMessages(listOf(asha1, asha2), existing)
        assertEquals(listOf(PlannedInsert(asha2, deleted = false)), plan.inserts)
        assertTrue(plan.markDeleted.isEmpty())
    }

    @Test
    fun duplicatesWithinOneNotificationAreDropped() {
        val plan = NotificationText.planMessages(listOf(asha1, asha1), emptyList())
        assertEquals(1, plan.inserts.size)
    }

    @Test
    fun summaryAndBlankMessagesAreSkipped() {
        val plan = NotificationText.planMessages(
            listOf(IncomingMessage("Asha", "4 new messages", 1L), IncomingMessage("Asha", "  ", 2L)),
            emptyList(),
        )
        assertTrue(plan.isEmpty)
    }

    @Test
    fun deletionFlagsOriginalAndKeepsText() {
        val existing = listOf(StoredMessage(7, "Asha", "Secret", 5_000L, deleted = false))
        val plan = NotificationText.planMessages(listOf(IncomingMessage("Asha", "This message was deleted", 5_000L)), existing)
        assertEquals(setOf(7L), plan.markDeleted)
        assertTrue(plan.inserts.isEmpty())
    }

    @Test
    fun deletionMatchesNearbyTimestampFromSameSender() {
        val existing = listOf(
            StoredMessage(1, "Ravi", "Other", 5_000L, deleted = false),
            StoredMessage(2, "Asha", "Far", 5_000L - 120_000L, deleted = false),
            StoredMessage(3, "Asha", "Near", 5_000L - 20_000L, deleted = false),
        )
        val plan = NotificationText.planMessages(listOf(IncomingMessage("Asha", "This message was deleted", 5_000L)), existing)
        assertEquals(setOf(3L), plan.markDeleted)
    }

    @Test
    fun alreadyDeletedOriginalIsLeftAlone() {
        val existing = listOf(StoredMessage(7, "Asha", "Secret", 5_000L, deleted = true))
        val plan = NotificationText.planMessages(listOf(IncomingMessage("Asha", "This message was deleted", 5_000L)), existing)
        assertTrue(plan.isEmpty)
    }

    @Test
    fun deletionWithoutOriginalIsKeptOnceAsDeleted() {
        val placeholder = IncomingMessage("Asha", "This message was deleted", 9_000L)
        val first = NotificationText.planMessages(listOf(placeholder), emptyList())
        assertEquals(listOf(PlannedInsert(placeholder, deleted = true)), first.inserts)
        val again = NotificationText.planMessages(
            listOf(placeholder),
            listOf(StoredMessage(4, "Asha", "This message was deleted", 9_000L, deleted = true)),
        )
        assertTrue(again.isEmpty)
    }

    @Test
    fun originalAndDeletionInSameBatchKeepsOriginalFlagged() {
        val original = IncomingMessage("Asha", "Secret", 9_000L)
        val plan = NotificationText.planMessages(listOf(original, IncomingMessage("Asha", "This message was deleted", 9_000L)), emptyList())
        assertEquals(listOf(PlannedInsert(original, deleted = true)), plan.inserts)
    }

    @Test
    fun timesUseIndianStyle() {
        val zone = ZoneId.of("Asia/Kolkata")
        val millis = LocalDateTime.of(2026, 11, 16, 13, 15).atZone(zone).toInstant().toEpochMilli()
        assertEquals("16 Nov 2026, 1:15 pm", HistoryTime.full(millis, zone))
        assertEquals("1:15 pm", HistoryTime.time(millis, zone))
        assertEquals("16 Nov 2026", HistoryTime.day(millis, zone))
        val morning = LocalDateTime.of(2026, 1, 5, 9, 5).atZone(zone).toInstant().toEpochMilli()
        assertEquals("5 Jan 2026, 9:05 am", HistoryTime.full(morning, zone))
    }

    @Test
    fun mediaDoesNotBreakDeduplication() {
        val withMedia = IncomingMessage("Asha", "📷 Photo", 2_000L, MediaRef("content://x/1", "image/jpeg"))
        val existing = listOf(StoredMessage(1, "Asha", "📷 Photo", 2_000L, deleted = false))
        assertTrue(NotificationText.planMessages(listOf(withMedia), existing).isEmpty)
        val plan = NotificationText.planMessages(listOf(withMedia, asha2), emptyList())
        assertEquals(listOf(PlannedInsert(withMedia, deleted = false)), plan.inserts)
    }

    @Test
    fun fullTextPrefersLongestSource() {
        assertEquals("Full long text here", NotificationText.fullText("Full long text here", "Full long…", emptyList()))
        assertEquals(listOf("Line one", "Line two").joinToString("\n"), NotificationText.fullText(null, "2 new emails", listOf("Line one", " ", "Line two")))
        assertEquals("Only text", NotificationText.fullText(null, "Only text", emptyList()))
        assertEquals("", NotificationText.fullText(" ", null, emptyList()))
    }

    @Test
    fun retentionOptionsAndCutoff() {
        assertEquals(
            listOf("1 day", "7 days", "30 days", "90 days", "6 months", "1 year", "Forever"),
            Retention.entries.map { it.label },
        )
        assertEquals(Retention.Month, Retention.Default)
        assertEquals(Retention.Month, Retention.fromDays(12345))
        assertEquals(Retention.Year, Retention.fromDays(365))
        val now = 10L * 86_400_000L
        assertEquals(now - 86_400_000L, Retention.Day.cutoff(now))
        assertEquals(now - 7L * 86_400_000L, Retention.Week.cutoff(now))
        assertEquals(null, Retention.Forever.cutoff(now))
    }

    @Test
    fun appChoicesPutRecordedFirstThenWhatsAppThenAlphabetical() {
        val apps = listOf(
            AppChoice("com.b", "beta"),
            AppChoice("com.whatsapp.w4b", "WA Business"),
            AppChoice("com.a", "Alpha"),
            AppChoice("com.whatsapp", "WhatsApp"),
            AppChoice("com.z", "Zed"),
            AppChoice("com.a", "Alpha"),
        )
        val arranged = AppChoices.arrange(apps, recorded = setOf("com.z", "com.b"), query = "")
        assertEquals(listOf("com.b", "com.z", "com.whatsapp", "com.whatsapp.w4b", "com.a"), arranged.map { it.packageName })
        val recordedWhatsApp = AppChoices.arrange(apps, recorded = setOf("com.whatsapp"), query = "")
        assertEquals(listOf("com.whatsapp", "com.whatsapp.w4b", "com.a", "com.b", "com.z"), recordedWhatsApp.map { it.packageName })
        assertEquals(listOf("com.a"), AppChoices.arrange(apps, emptySet(), " alp ").map { it.packageName })
        assertEquals(listOf("com.whatsapp", "com.whatsapp.w4b"), AppChoices.arrange(apps, emptySet(), "whatsapp").map { it.packageName })
    }

    @Test
    fun messagingAppsAreKnown() {
        assertTrue(AppChoices.isMessagingApp("com.whatsapp"))
        assertTrue(AppChoices.isMessagingApp("org.telegram.messenger"))
        assertTrue(AppChoices.isMessagingApp("com.google.android.apps.messaging"))
        assertFalse(AppChoices.isMessagingApp("com.android.chrome"))
    }

    @Test
    fun mediaNames() {
        assertEquals("jpg", MediaNames.extension("image/jpeg"))
        assertEquals("png", MediaNames.extension("IMAGE/PNG"))
        assertEquals("img", MediaNames.extension("image/x-unknown"))
        assertTrue(MediaNames.isImage("image/webp"))
        assertFalse(MediaNames.isImage("video/mp4"))
        assertFalse(MediaNames.isImage(null))
        assertEquals("📷 Photo", MediaNames.label("image/jpeg"))
        assertEquals("🎥 Video", MediaNames.label("video/mp4"))
        assertEquals("📎 Attachment", MediaNames.label("application/pdf"))
    }

    @Test
    fun listAndDayLabels() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = LocalDateTime.of(2026, 11, 16, 18, 0).atZone(zone).toInstant().toEpochMilli()
        val today = LocalDateTime.of(2026, 11, 16, 13, 15).atZone(zone).toInstant().toEpochMilli()
        val yesterday = LocalDateTime.of(2026, 11, 15, 23, 59).atZone(zone).toInstant().toEpochMilli()
        val earlier = LocalDateTime.of(2026, 3, 2, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val lastYear = LocalDateTime.of(2025, 12, 31, 9, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals("1:15 pm", HistoryTime.listTime(today, now, zone))
        assertEquals("Yesterday", HistoryTime.listTime(yesterday, now, zone))
        assertEquals("2 Mar", HistoryTime.listTime(earlier, now, zone))
        assertEquals("31 Dec 2025", HistoryTime.listTime(lastYear, now, zone))
        assertEquals("Today", HistoryTime.dayLabel(today, now, zone))
        assertEquals("Yesterday", HistoryTime.dayLabel(yesterday, now, zone))
        assertEquals("2 Mar 2026", HistoryTime.dayLabel(earlier, now, zone))
    }
}
