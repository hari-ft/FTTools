# Call recording archive

Part of the Call recordings tool. Once a month, last month's call recordings are packed into one zip so you can upload them to OneDrive. A notification reminds you until the zip is deleted.

## What it does

1. Picks the recordings in `Recordings/Record/Call/` (only the files directly in that folder) that belong to the month. The month comes from the date in the file name (`<contact or number> yyyy-MM-dd HH-mm-ss.m4a`, the call start). If a name has no date, the file's modified date is used.
2. Writes them unchanged into `Call recordings 2026-11-01 to 2026-11-30.zip` in the same Call folder. No re-encoding, no compression (m4a is already compressed) and no password. Each file keeps its own date inside the zip.
3. Adds `calls.csv` as the first file in the zip: one row per recording, oldest first (see below).
4. Reads the whole zip back and checks it: the number of files, their names, sizes and checksums, `calls.csv` included.
5. Only after the check passes, moves the month's recordings into a folder named `MM.yy` inside the Call folder, for example `11.26` for November 2026. If a file with the same name is already there, both are kept and the moved one gets a ` (1)` suffix.
6. Posts the upload notification.

If there are no recordings for the month, nothing is created and the month counts as done.

## calls.csv

A spreadsheet index that opens in Excel (UTF-8 with BOM, standard CSV quoting, so commas, quotes and emoji in names are safe).

| Column | Where it comes from |
|---|---|
| File | The recording's file name |
| Date, Time | Recording start, from the file name |
| Contact | The name or number at the start of the file name |
| Number | Call log |
| Direction | Call log: Incoming or Outgoing |
| Call started | Call log: time the call began |
| Talk time | Call log: call duration (m:ss) |
| Recording length | Modified time minus start time (m:ss) |
| Size | File size in bytes |

The call log columns are filled only when FTTools has **Call log** access; otherwise they are left blank. A recording is matched to an answered call that started at most 3 minutes before and 5 seconds after the recording, whose talk time is within about 10 seconds or 15% of the recording length. If several calls fit, the one whose saved name or last 10 digits match the file name wins; each call is used for one recording only.

## When it runs

A background job runs once a day. It only acts from the 15th of a month onward and archives the previous month (on 15 December it does 1 to 30 November; February gets 28 or 29 days). If the phone is off on the 15th, or Android delays the job, it catches up on the next run that month. Each month is archived only once.

Older months can be archived from the card: **Archive a month now** lists past months that still have recordings in the Call folder. It runs the same steps with a progress bar.

## Where files go

| Item | Location |
|---|---|
| Recordings (before) | `Recordings/Record/Call/` |
| Zip | `Recordings/Record/Call/Call recordings 2026-11-01 to 2026-11-30.zip` |
| Recordings (after) | `Recordings/Record/Call/11.26/` |

While the zip is being written it is named `....zip.part`; it gets its final name only after it has been checked.

## Uploading to OneDrive

Tap **Upload** on the notification or the upload button on the card. If the OneDrive app is installed, the zip goes straight to it and you choose the OneDrive folder there; otherwise Android's share sheet opens. FTTools has no internet access: the OneDrive app does the uploading.

## The notification

"November 2026 call recordings are ready to upload", with the number of recordings and the zip size, and one **Upload** button. Tapping the notification opens FTTools. It stays until the zip is deleted: every daily run, and every time the card is shown, re-posts notifications for zips that still exist (Android 14 and newer let you swipe it away; it comes back the next day) and removes those whose zip is gone. Notifications use their own channel, **Call recording archive**.

## Deleting after upload

Use the delete button next to the zip on the card. The dialog asks "Delete <zip name>?" and, if the month folder exists, offers **Also delete the 11.26 folder (N recordings)**, unchecked by default. Deleting the zip clears its notification. Nothing is ever deleted automatically.

## Safety

- The zip is fully read back and checked before any recording is touched.
- The archive step never deletes recordings: they are moved with a rename; if a rename is not possible they are copied, the copy is checked, and only then the original is removed.
- If anything fails, the half-written zip is removed and the recordings stay where they were.
- Only one archive runs at a time.

## Permissions

- **All files access** to read and move the recordings. Without it the job does nothing.
- **Notifications** (Android 13 and newer) for the upload reminder. The card asks for it.
- **Call log** (optional) to fill in calls.csv. The card asks for it.
- No internet permission.

## Code

| File | Purpose |
|---|---|
| `callrec/archive/ArchiveMath.kt` | Pure date and month maths, file name parsing, zip and folder names |
| `callrec/archive/CallIndex.kt` | Pure calls.csv building and call log matching |
| `callrec/archive/CallArchiver.kt` | Selecting files, writing and checking the zip, moving recordings, done months, deleting |
| `callrec/archive/CallArchiveNotifier.kt` | Notification channel, upload intent, re-posting and clearing notifications |
| `callrec/archive/CallArchiveWorker.kt` | Daily WorkManager job, scheduled from `FtToolsApp` |
| `callrec/archive/CallArchiveCard.kt` | The card on the Call recordings settings page |
| `res/xml/file_paths.xml` | `call_recordings` path so the zip can be shared |
