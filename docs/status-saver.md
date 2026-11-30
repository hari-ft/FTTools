# Status saver

An FTTools tool that saves photos and videos from WhatsApp statuses you've viewed.

## Setting it up (once)

1. Open **Status saver** from the FTTools home screen and tap **Allow access**.
2. Android's folder screen opens on WhatsApp's statuses folder. Tap **Use this folder**, then **Allow**.

FTTools keeps this access after restarts and updates. If you picked a different folder, the tool says so; the right one is Android › media › com.whatsapp › WhatsApp › Media › .Statuses. If it's missing, open a status in WhatsApp first.

## Using it

- **Photos** and **Videos** tabs list the statuses you've viewed, newest first. The list refreshes when you come back to the app; the refresh button reloads it straight away.
- Tap a status to see it full screen; videos play with controls. Swipe left or right to move to the next or previous status in the same tab; a counter at the top shows where you are. On photos, pinch to zoom (up to 5×), drag to move around, and double-tap to zoom in or back out; zoom back out to swipe again. From there:
  - **Save** copies it to the gallery.
  - **Repost** opens WhatsApp with it, ready to post to **My status** or send to a chat.
  - **Share** sends it to any app.
  - **Split** (videos) opens it in the [Video splitter](video-splitter.md), for videos longer than a status allows.
- **Long-press** to select several statuses, tap more to add them, then save or share them together. Back clears the selection.
- Saved statuses show a tick, so you can see what you've already saved.

Saving is only when you tap; nothing is saved automatically.

## Where saved statuses go

| Type | Gallery folder |
|---|---|
| Photos | `Pictures/FTTools/Status` |
| Videos | `Movies/FTTools/Status` |

## Limits

- Only statuses you've opened in WhatsApp appear. WhatsApp doesn't download the others, and it deletes statuses after about 24 hours.
- Only normal WhatsApp is supported, not WhatsApp Business.
- **Profile photos (DP) can't be saved.** WhatsApp keeps them in its private `Android/data` folder, which Android 11 and newer don't let other apps read.
- If WhatsApp moves its statuses folder in an update, the tool needs updating.
- Statuses are other people's photos and videos. Save or repost them only with the poster's OK.

## Permissions

None. Access to the statuses folder is the one-time folder grant above, and saving to the gallery needs no permission on Android 10 and newer.

## How it works

The folder grant is a Storage Access Framework tree permission on `Android/media/com.whatsapp/WhatsApp/Media/.Statuses`, kept with `takePersistableUriPermission`. The tool lists the folder's images and videos through `DocumentsContract`, makes thumbnails with `ImageDecoder` and `MediaMetadataRetriever`, plays videos with Media3 ExoPlayer, and saves copies through `MediaStore`. The names of saved statuses are kept in the app's SharedPreferences.

## Code

| File | Purpose |
|---|---|
| `StatusSaver.kt` | Folder access, listing, thumbnails, saving, share and repost intents |
| `StatusSaverScreen.kt` | Tool screen: access card, Photos and Videos grid, selection, full-screen preview |
