package com.pdns.switcher.notifications

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

data class ParsedConversation(
    val conversation: String,
    val isGroup: Boolean,
    val messages: List<IncomingMessage>,
)

data class ParsedNotification(
    val packageName: String,
    val appLabel: String,
    val key: String,
    val postedAt: Long,
    val title: String,
    val text: String,
    val conversation: ParsedConversation?,
    val picture: Bitmap? = null,
)

object NotificationHistoryStore {
    const val PREFS_NAME = "notification_history"
    const val KEY_RETENTION = "retention_days"
    const val KEY_RECORDED = "recorded_apps"
    const val KEY_ENABLED = "history_enabled"
    private const val KEY_LAST_PRUNE = "last_prune_at"
    private val PRUNE_INTERVAL_MS = TimeUnit.HOURS.toMillis(6)

    private val writeLock = Mutex()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun dao(context: Context): NotificationHistoryDao = NotificationHistoryDatabase.get(context).dao()

    fun retention(context: Context): Retention = Retention.fromDays(prefs(context).getInt(KEY_RETENTION, Retention.Default.days))

    fun setRetention(context: Context, retention: Retention) {
        prefs(context).edit().putInt(KEY_RETENTION, retention.days).remove(KEY_LAST_PRUNE).apply()
    }

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled && hasAccess(context)) {
            runCatching {
                NotificationListenerService.requestRebind(ComponentName(context, NotificationLogService::class.java))
            }
        }
    }

    fun recorded(context: Context): Set<String> = prefs(context).getStringSet(KEY_RECORDED, emptySet()).orEmpty().toSet()

    fun isRecorded(context: Context, packageName: String): Boolean =
        isEnabled(context) && prefs(context).getStringSet(KEY_RECORDED, null)?.contains(packageName) == true

    fun setRecorded(context: Context, packageName: String, record: Boolean) {
        val current = recorded(context)
        val updated = if (record) current + packageName else current - packageName
        prefs(context).edit().putStringSet(KEY_RECORDED, updated).apply()
    }

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun accessIntents(context: Context): List<Intent> {
        val general = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return listOf(general)
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(context, NotificationLogService::class.java).flattenToString(),
        )
        return listOf(detail, general)
    }

    suspend fun record(context: Context, parsed: ParsedNotification) {
        val db = NotificationHistoryDatabase.get(context)
        val now = System.currentTimeMillis()
        writeLock.withLock {
            val conversation = parsed.conversation
            if (conversation != null && conversation.messages.isNotEmpty()) {
                recordMessages(context, db, parsed, conversation, now)
            } else {
                recordPlain(context, db.dao(), parsed)
            }
            if (now - prefs(context).getLong(KEY_LAST_PRUNE, 0L) >= PRUNE_INTERVAL_MS) prune(context, db, now)
        }
    }

    private suspend fun recordMessages(
        context: Context,
        db: NotificationHistoryDatabase,
        parsed: ParsedNotification,
        conversation: ParsedConversation,
        now: Long,
    ) {
        val dao = db.dao()
        val times = conversation.messages.map { it.timestamp }
        val existing = dao.messagesBetween(
            parsed.packageName,
            conversation.conversation,
            times.min() - NotificationText.DELETE_MATCH_WINDOW_MS,
            times.max() + NotificationText.DELETE_MATCH_WINDOW_MS,
        ).map { StoredMessage(it.id, it.sender, it.text, it.timestamp, it.deleted) }
        val plan = NotificationText.planMessages(conversation.messages, existing)
        if (plan.isEmpty) return
        val entities = plan.inserts.map { insert ->
            val media = insert.message.media
            val saved = media?.let { NotificationMedia.copyImage(context, it) }
            MessageEntity(
                packageName = parsed.packageName,
                appLabel = parsed.appLabel,
                conversation = conversation.conversation,
                isGroup = conversation.isGroup,
                sender = insert.message.sender,
                text = insert.message.text,
                timestamp = insert.message.timestamp,
                recordedAt = now,
                deleted = insert.deleted,
                deletedAt = if (insert.deleted) now else null,
                mediaFile = saved,
                mediaMime = if (saved != null) media.mime else null,
            )
        }
        val ids = try {
            db.withTransaction {
                if (plan.markDeleted.isNotEmpty()) dao.markDeleted(plan.markDeleted.toList(), now)
                if (entities.isEmpty()) emptyList() else dao.insertMessages(entities)
            }
        } catch (e: Throwable) {
            NotificationMedia.delete(context, entities.mapNotNull { it.mediaFile })
            throw e
        }
        val unused = entities.filterIndexed { index, entity ->
            entity.mediaFile != null && (ids.getOrNull(index) ?: -1L) < 0
        }
        NotificationMedia.delete(context, unused.mapNotNull { it.mediaFile })
    }

    private suspend fun recordPlain(context: Context, dao: NotificationHistoryDao, parsed: ParsedNotification) {
        if (parsed.title.isBlank() && parsed.text.isBlank() && parsed.picture == null) return
        if (NotificationText.isSummaryLine(parsed.text)) return
        val last = dao.latestForKey(parsed.key)
        if (last != null && last.title == parsed.title && last.text == parsed.text) return
        val saved = parsed.picture?.let { NotificationMedia.saveBitmap(context, it) }
        try {
            dao.insertNotification(
                NotificationEntity(
                    packageName = parsed.packageName,
                    appLabel = parsed.appLabel,
                    notificationKey = parsed.key,
                    title = parsed.title,
                    text = parsed.text,
                    postedAt = parsed.postedAt,
                    mediaFile = saved,
                    mediaMime = if (saved != null) "image/jpeg" else null,
                ),
            )
        } catch (e: Throwable) {
            if (saved != null) NotificationMedia.delete(context, listOf(saved))
            throw e
        }
    }

    suspend fun recordRemoval(context: Context, key: String) {
        writeLock.withLock { dao(context).markRemoved(key, System.currentTimeMillis()) }
    }

    suspend fun pruneNow(context: Context) {
        val db = NotificationHistoryDatabase.get(context)
        writeLock.withLock { prune(context, db, System.currentTimeMillis()) }
    }

    private suspend fun prune(context: Context, db: NotificationHistoryDatabase, now: Long) {
        val dao = db.dao()
        val cutoff = retention(context).cutoff(now)
        if (cutoff != null) {
            val files = dao.mediaBefore(cutoff)
            db.withTransaction {
                dao.pruneMessages(cutoff)
                dao.pruneNotifications(cutoff)
            }
            NotificationMedia.delete(context, files)
        }
        NotificationMedia.deleteOrphans(context, dao.allMedia(), now)
        prefs(context).edit().putLong(KEY_LAST_PRUNE, now).apply()
    }

    suspend fun clearApp(context: Context, packageName: String) {
        val db = NotificationHistoryDatabase.get(context)
        writeLock.withLock {
            val files = db.dao().mediaForApp(packageName)
            db.withTransaction {
                db.dao().clearMessages(packageName)
                db.dao().clearNotifications(packageName)
            }
            NotificationMedia.delete(context, files)
        }
    }

    suspend fun clearAll(context: Context) {
        val db = NotificationHistoryDatabase.get(context)
        writeLock.withLock {
            db.withTransaction {
                db.dao().clearAllMessages()
                db.dao().clearAllNotifications()
            }
            NotificationMedia.deleteAll(context)
        }
    }

    fun searchPattern(query: String): String =
        "%" + query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
}
