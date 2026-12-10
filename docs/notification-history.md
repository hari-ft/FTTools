# Notification history

An FTTools tool that keeps a copy of the notifications from the apps you choose, so you can read them later. For WhatsApp, Telegram, Signal, SMS and other messaging apps it saves each message with its sender and time, grouped by chat like WhatsApp itself, and it keeps messages the sender later deleted for everyone.

Nothing is recorded until you turn an app on. Every other app is ignored the moment its notification arrives.

## Setting it up (once)

1. Open **Notification history** from the FTTools home screen and tap **Open notification access**.
2. Android's notification access screen opens. Turn on **FTTools notification history** and tap **Allow**.
3. Back in the tool, tap **Choose apps** on the **Choose apps to record** card and turn on the apps you want, for example WhatsApp. WhatsApp and WhatsApp Business are suggested at the top of the list.
4. On vivo phones, also allow **Auto-start** for FTTools (i Manager › App manager › Auto-start) and don't restrict its battery use. Otherwise Android may stop the recorder in the background. Other phones with aggressive battery savers need the same.

The tool checks access each time you come back to it. Until access is on, it shows the setup card.

## Using it

- The main screen shows a card with **Recording** (the apps that are on) and **Keep history** (the current retention, for example "30 days"). Tap either row to change it.
- Below it is every app that has history or is being recorded, with its icon, number of saved items and the latest time. WhatsApp is always at the top.
- **Search** looks through all saved text: messages, senders, chat names, notification titles and text. Tap a message result to open its chat, or a notification result to open its app.
- **Messaging apps** (WhatsApp, WhatsApp Business, Telegram, Signal, Messages, Instagram, Messenger, or any app whose notifications are chat-style) open as a chat list: one row per chat with its name, a group marker, the last message ("Sender: text" in groups), the time of the last message, the number of saved messages and a red badge with the number of deleted messages. The most recent chat is at the top. Notifications from the same app that aren't chat messages are under **Other notifications** at the end of the list.
- Tap a chat to read it like a chat: oldest at the top, newest at the bottom (it opens scrolled to the bottom), your own messages on the right, others on the left, sender names in groups, a date line for each day (Today, Yesterday, then the date) and the time on every message. Messages the sender deleted show a red **Deleted** tag next to the original text.
- **Other apps** open as a plain list, newest first.
- A saved picture shows as a thumbnail in the bubble or notification. Tap it to see it full screen (pinch to zoom, double-tap to zoom in or out) and to **Share** it.
- **Long-press** a message or notification to copy its text. On Android 13 and newer the copy is marked sensitive, so the clipboard preview hides it.
- Back steps out one level: chat or Other notifications › app › main screen › home.
- Times are shown Indian style, for example `16 Nov 2026, 1:15 pm`.

### Turning it off

Notification history has a master switch, **Record notifications**, which is on by default. Turn it off from **⋮ › Turn history off** or the switch at the top of **⋮ › Settings**.

- A confirmation asks first, with an optional **Also delete everything already saved** tick box. Without the tick, what's already saved stays and can still be read and searched.
- While it's off nothing is recorded from any app, even the ones turned on in **Apps to record**. The listener asks Android to unbind it (`requestUnbind`) and ignores anything that still arrives.
- The main screen shows a **Notification history is off** card with a switch to turn it back on (also **⋮ › Turn history on**).
- Your chosen apps and the Keep history setting are kept, so turning it back on carries on exactly as before. Turning it on asks Android to reconnect the listener (`requestRebind`); notification access in Android settings is not changed either way.

### Menu and settings

- **⋮ › Apps to record**: every installed app that has a launcher icon, plus any app that already has history. Each has a switch. There's a search box. Apps that are on are listed first, then the rest alphabetically, with WhatsApp and WhatsApp Business suggested first. Turning an app off keeps what's already saved until you clear it.
- **⋮ › Keep history**: 1 day, 7 days, 30 days (default), 90 days, 6 months, 1 year or Forever. Changing it deletes older items (and their saved pictures) straight away. After that, pruning runs automatically, at most every six hours, when something new is recorded.
- **⋮ › Turn history off** / **Turn history on**: the master switch described above.
- **⋮ › Settings**: the master switch, the same two settings, notification access status with a button to the Android setting, the vivo hint, and **Clear all history**.
- **⋮ › Clear all history** on the main screen, after a confirmation.
- Inside an app, **⋮ › Stop recording this app** (or **Record this app**) and **⋮ › Clear this app's history**.

## What isn't recorded

- Anything at all while notification history is turned off.
- Any app you haven't turned on in **Apps to record**. This is checked first, before the notification is read at all.
- FTTools's own notifications.
- Ongoing notifications (music players, downloads, navigation, "Checking for new messages") and foreground-service notifications.
- Group summaries and summary lines such as "5 new messages" or "3 messages from 2 chats".

## Full text and pictures

- The full text is saved: for chat-style notifications each message's own text, for others the longest of the expanded text (`EXTRA_BIG_TEXT`), the inbox lines and the short text, so a preview cut off with "…" is not what's kept when the full version is in the notification.
- **Pictures are saved only when the notification itself carries them**, best effort:
  - a chat message with an attached image (MessagingStyle data URI with an image type) is copied, if the sending app lets FTTools read it;
  - a "big picture" notification has its picture saved as a JPEG.
- **WhatsApp usually sends only the label "📷 Photo" without the image**, or an image FTTools isn't allowed to open. In that case only the label is kept, as before. Videos, voice notes, documents and stickers are never saved, only their label.
- Pictures are stored in the app's private folder `files/notification_media/` and are deleted together with their message or notification, when history is pruned or cleared.

## Limits

- **Only notifications received after access is granted, from apps that were turned on at the time**, are recorded. Nothing earlier can be recovered.
- **If WhatsApp shows only "2 new messages"**, for example when a chat is muted, notification previews are off, or the phone is locked with content hidden, the individual text isn't in the notification and can't be saved.
- A deleted message is only recovered if its notification arrived before it was deleted. If the chat was open on the phone, WhatsApp doesn't post a notification at all.
- Messages you read on WhatsApp Web or another device may never notify this phone.
- Edits to a message are saved as a new message, not as a change.
- Messaging apps that don't use chat-style notifications are grouped by the notification title, which is usually the chat or sender name.
- If the recorder is stopped by the phone's battery saver, notifications that arrive in the meantime are missed. See the vivo note above.
- Notifications are other people's messages. Use the history for your own reference only.

## Privacy

Everything stays on the phone. FTTools has no internet permission and sends nothing anywhere. Notifications can contain OTPs and bank alerts, so:

- Only the apps you turn on are recorded.
- The history is kept in the app's private database, `notifications.db`, the pictures in `files/notification_media/`, and the settings in the SharedPreferences file `notification_history.xml` (keys `history_enabled`, `recorded_apps` and `retention_days`). All are meant to be excluded from Android's cloud backup and device transfer.
- Copied text is marked sensitive on Android 13 and newer. A picture leaves the phone only if you share it yourself.
- **Clear all history** or uninstalling FTTools removes everything.
- Turning notification history off, or turning off notification access in Android settings, stops all recording straight away.

## Permissions

Notification access (the "notification listener" special permission), granted by you in Android settings as above. The app list uses the existing package visibility permission. Nothing else.

## How it works

`NotificationLogService` is a `NotificationListenerService`. While the `history_enabled` setting is off it calls `requestUnbind()` (on connect, on any posted notification, and as soon as the setting changes, through a SharedPreferences listener) and records nothing; turning it on calls `NotificationListenerService.requestRebind`. Otherwise, for each posted notification it first checks the package against the `recorded_apps` allow list and returns at once if it isn't there. It then skips FTTools itself, ongoing, foreground-service and group-summary notifications. The rest is parsed on a background coroutine: the title (`EXTRA_CONVERSATION_TITLE`, `EXTRA_TITLE_BIG`, `EXTRA_TITLE`) and the full text. For messaging notifications it reads each message with `NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification` (falling back to `Notification.MessagingStyle.Message.getMessagesFromBundleArray` on `EXTRA_MESSAGES`): sender, text, timestamp and any image data URI, plus the chat name and whether it's a group. Known messaging apps that post plain `CATEGORY_MESSAGE` notifications are stored as a chat named after the title. Messages with no sender, or from the phone's own user, are saved as "You". For other notifications `EXTRA_PICTURE` (or `EXTRA_PICTURE_ICON` on Android 12 and newer) is kept for saving. The coroutine scope is cancelled when the listener disconnects.

WhatsApp posts the chat again with all unread messages every time a new one arrives, so messages are stored one by one and de-duplicated on app + chat + sender + text + timestamp, both in code and with a unique index in the database. Images are copied only for messages that are actually new; a copy whose row turns out to be a duplicate is deleted. Summary lines are dropped. When a message changes to "This message was deleted", the tool finds the saved message from the same sender in the same chat with the same timestamp (or the closest one within a minute), keeps its text and marks it deleted. If the original was never seen, the placeholder is saved once, marked deleted.

Notifications that aren't messages are saved as single entries; a re-post with the same title and text for the same notification key is ignored, and the time it was dismissed is noted. Pruning deletes rows older than the retention and their picture files, then removes any picture file no row refers to. Data is stored with Room in `notifications.db` (schema version 2; older versions are dropped and recreated) and the screen reads it through Room `Flow`s, so it updates live. Pictures are shared through the app's `FileProvider` (`<package>.fileprovider`).

## Code

| File | Purpose |
|---|---|
| `notifications/NotificationLogService.kt` | Notification listener: allow-list check, filtering, reading title, full text, MessagingStyle messages and pictures |
| `notifications/NotificationText.kt` | Retention options, app list ordering, messaging app list, media names, full text choice, summary and "deleted" line detection, de-duplication and deletion matching, Indian-style time formats |
| `notifications/NotificationData.kt` | Room entities, DAO and the `notifications.db` database |
| `notifications/NotificationMedia.kt` | Copying and saving pictures to `files/notification_media/`, deleting them, decoding thumbnails, sharing |
| `notifications/NotificationHistoryStore.kt` | Settings (`history_enabled`, `recorded_apps`, `retention_days`), recording, pruning, clearing, notification access check and intents |
| `notifications/NotificationHistoryScreen.kt` | Tool screen and navigation: master switch, off card and turn-off dialog, access and choose-apps cards, overview, app list, search, chat list, chat view, other notifications, apps to record, settings |
| `notifications/NotificationHistoryViews.kt` | Shared pieces: rows, chat bubbles, notification cards, thumbnails, full-screen image viewer, retention dialog |
| `test/.../notifications/NotificationTextTest.kt` | Unit tests for parsing, de-duplication, deletion, retention, app ordering, media names and time formats |
