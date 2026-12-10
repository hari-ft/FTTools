package com.pdns.switcher.notifications

import android.app.Notification
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class NotificationLogService : NotificationListenerService() {
    private var scope = newScope()
    private val labels = ConcurrentHashMap<String, String>()
    private val enabledListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == NotificationHistoryStore.KEY_ENABLED && !NotificationHistoryStore.isEnabled(this)) stopListening()
    }

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (!NotificationHistoryStore.isEnabled(this)) {
            stopListening()
            return
        }
        if (!scope.isActiveScope()) scope = newScope()
        historyPrefs().registerOnSharedPreferenceChangeListener(enabledListener)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!NotificationHistoryStore.isEnabled(this)) {
            stopListening()
            return
        }
        val notification = sbn ?: return
        if (!shouldRecord(notification)) return
        if (!scope.isActiveScope()) scope = newScope()
        scope.launch {
            runCatching {
                val parsed = parse(notification)
                NotificationHistoryStore.record(applicationContext, parsed)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        if (!NotificationHistoryStore.isRecorded(this, notification.packageName)) return
        val key = notification.key
        if (!scope.isActiveScope()) return
        scope.launch { runCatching { NotificationHistoryStore.recordRemoval(applicationContext, key) } }
    }

    override fun onListenerDisconnected() {
        historyPrefs().unregisterOnSharedPreferenceChangeListener(enabledListener)
        scope.cancel()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        historyPrefs().unregisterOnSharedPreferenceChangeListener(enabledListener)
        scope.cancel()
        super.onDestroy()
    }

    private fun historyPrefs(): SharedPreferences =
        applicationContext.getSharedPreferences(NotificationHistoryStore.PREFS_NAME, Context.MODE_PRIVATE)

    private fun stopListening() {
        runCatching { requestUnbind() }
    }

    private fun CoroutineScope.isActiveScope(): Boolean = isActive

    private fun shouldRecord(sbn: StatusBarNotification): Boolean {
        if (!NotificationHistoryStore.isRecorded(this, sbn.packageName)) return false
        if (sbn.packageName == packageName) return false
        val flags = sbn.notification.flags
        val skipFlags = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY
        if (flags and skipFlags != 0) return false
        return !sbn.isOngoing
    }

    private fun appLabel(pkg: String): String = labels.getOrPut(pkg) {
        runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
    }

    private fun parse(sbn: StatusBarNotification): ParsedNotification {
        val notification = sbn.notification
        val extras = notification.extras
        val title = extras.text(Notification.EXTRA_CONVERSATION_TITLE)
            ?: extras.text(Notification.EXTRA_TITLE_BIG)
            ?: extras.text(Notification.EXTRA_TITLE)
            ?: ""
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString() }
            .orEmpty()
        val text = NotificationText.fullText(
            bigText = extras.text(Notification.EXTRA_BIG_TEXT),
            text = extras.text(Notification.EXTRA_TEXT),
            lines = lines,
        )
        val postedAt = sbn.postTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        val cleanTitle = NotificationText.cleanConversationTitle(title)
        val conversation = runCatching { parseConversation(notification, extras, postedAt) }.getOrNull()
            ?: fallbackConversation(sbn.packageName, notification, cleanTitle, text, postedAt)
        return ParsedNotification(
            packageName = sbn.packageName,
            appLabel = appLabel(sbn.packageName),
            key = sbn.key,
            postedAt = postedAt,
            title = cleanTitle,
            text = text,
            conversation = conversation,
            picture = if (conversation == null) runCatching { bigPicture(extras) }.getOrNull() else null,
        )
    }

    private fun fallbackConversation(pkg: String, notification: Notification, title: String, text: String, postedAt: Long): ParsedConversation? {
        if (!AppChoices.isMessagingApp(pkg)) return null
        if (notification.category != Notification.CATEGORY_MESSAGE) return null
        if (title.isBlank() || text.isBlank()) return null
        return ParsedConversation(title, false, listOf(IncomingMessage(title, text, postedAt)))
    }

    private fun parseConversation(notification: Notification, extras: Bundle, postedAt: Long): ParsedConversation? {
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification) }.getOrNull()
        if (style != null) {
            val selfName = style.user.name?.toString()
            val messages = style.messages.mapNotNull { message ->
                val senderName = message.person?.name?.toString()
                val sender = when {
                    message.person == null -> NotificationText.SELF_SENDER
                    senderName.isNullOrBlank() -> NotificationText.SELF_SENDER
                    senderName == selfName && message.person?.key == style.user.key -> NotificationText.SELF_SENDER
                    else -> senderName
                }
                val mime = message.dataMimeType
                val uri = message.dataUri
                val media = if (uri != null && MediaNames.isImage(mime)) MediaRef(uri.toString(), mime!!) else null
                val body = message.text?.toString()?.takeIf(String::isNotBlank)
                    ?: mime?.let(MediaNames::label)
                    ?: return@mapNotNull null
                IncomingMessage(sender, body, message.timestamp.takeIf { it > 0 } ?: postedAt, media)
            }
            val conversationTitle = style.conversationTitle?.toString()?.takeIf(String::isNotBlank)
                ?: extras.text(Notification.EXTRA_CONVERSATION_TITLE)
                ?: extras.text(Notification.EXTRA_TITLE)
                ?: messages.firstOrNull { it.sender != NotificationText.SELF_SENDER }?.sender
                ?: return null
            return ParsedConversation(NotificationText.cleanConversationTitle(conversationTitle), style.isGroupConversation, messages)
        }
        val raw = platformMessages(extras, postedAt) ?: return null
        val conversationTitle = extras.text(Notification.EXTRA_CONVERSATION_TITLE)
            ?: extras.text(Notification.EXTRA_TITLE)
            ?: return null
        return ParsedConversation(
            NotificationText.cleanConversationTitle(conversationTitle),
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false),
            raw,
        )
    }

    private fun platformMessages(extras: Bundle, postedAt: Long): List<IncomingMessage>? {
        val array: Array<Parcelable> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        } ?: return null
        return Notification.MessagingStyle.Message.getMessagesFromBundleArray(array).mapNotNull { message ->
            val mime = message.dataMimeType
            val uri = message.dataUri
            val media = if (uri != null && MediaNames.isImage(mime)) MediaRef(uri.toString(), mime!!) else null
            val body = message.text?.toString()?.takeIf(String::isNotBlank)
                ?: mime?.let(MediaNames::label)
                ?: return@mapNotNull null
            val sender = message.senderPerson?.name?.toString()?.takeIf(String::isNotBlank) ?: NotificationText.SELF_SENDER
            IncomingMessage(sender, body, message.timestamp.takeIf { it > 0 } ?: postedAt, media)
        }.takeIf { it.isNotEmpty() }
    }

    private fun bigPicture(extras: Bundle): Bitmap? {
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelable(Notification.EXTRA_PICTURE) as? Bitmap
        }
        if (bitmap != null) return bitmap
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val icon = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_PICTURE_ICON, Icon::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelable(Notification.EXTRA_PICTURE_ICON) as? Icon
        } ?: return null
        val drawable = icon.loadDrawable(this) ?: return null
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: return null
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: return null
        return drawable.toBitmap(width, height)
    }

    private fun Bundle.text(key: String): String? = getCharSequence(key)?.toString()?.trim()?.takeIf(String::isNotEmpty)
}
