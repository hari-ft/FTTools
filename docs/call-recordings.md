# Call recordings

An FTTools tool that lists your phone's call recordings by contact, matched to the call log, with a built-in player. It reads the recordings your phone's dialler already makes; it doesn't record calls itself.

## Setting it up (once)

1. Open **Call recordings** from the FTTools home screen.
2. Tap **Allow access** on the "Allow access to all files" card. Android's **All files access** screen opens; turn on **Allow access to manage all files**, then go back.
3. Tap **Allow call log** and allow **Call logs** in the popup. The same popup asks for **Contacts**, which is optional and only used to show names for numbers the call log has no name for.

If you refuse a popup twice, Android stops asking; the card then shows **App settings**, where you can allow it by hand. Each part works without the other: with only file access you see recordings grouped by the name in their file name; with only the call log you see calls without recordings.

## Using it

The opening view shows a search field and your call log grouped by contact, most recent first. Each row shows:

- the contact's name, or the number when it isn't saved,
- the latest call's type (incoming, outgoing, missed or declined) and when it was, such as `2:16 pm`, `Yesterday, 9:00 am`, `3 Mar` or `9 Feb 2019`, and how many calls there were,
- a microphone and a count when there are recordings for that contact.

Type in **Search name or number** to narrow the list; digits match any part of a number, so `98765` finds `+91 98765 43210`.

**Not matched**, at the top, collects recordings that couldn't be tied to a call in the call log, for example recordings older than the call log, or old `REC…` files.

Tap a contact to see its recordings, newest first. The header shows the number and "N calls, M recorded"; calls without a recording are left out. Recordings of this contact that have no call in the log (matched by the name or number in the file name) are listed too, marked **Not in call log**. Each row shows the date and time, whether the call was incoming or outgoing, its length and file size.

- **Tap a recording** to play it. A player opens at the bottom with back 5 s, play/pause, stop, forward 5 s, a seek bar, and elapsed and total time. Tapping the playing recording pauses it; tapping another one switches to it. Only one recording plays at a time.
- **Stop** goes back to the start; the **×** closes the player. Playback pauses when you leave the app and stops when you leave the page.
- **Share** sends the recording to another app, such as WhatsApp or Gmail.

The list refreshes each time you come back to the app, or with **Refresh** at the top.

## Settings

The **⚙ Settings** button at the top of the opening view opens:

- the [Monthly archive](call-recording-archive.md) card: next run, zips with Upload and Delete, and **Archive a month now**;
- **Permissions**: all files access, call log, contacts and notifications, each showing whether it's allowed, with a button to change it;
- **Recordings**: the folder that is read, and how many recordings, matched recordings, calls and contacts were found.

## Where recordings are found

| Place | What's read |
|---|---|
| `Recordings/Record/Call/` | vivo's call recordings, including subfolders (such as the monthly archive's `11.26`) |
| `Recordings/` (top level only) | Older audio files, such as `REC20190209172545.mp3` or `amma.aac` |

Audio files (`m4a`, `mp3`, `aac`, `amr`, `awb`, `wav`, `ogg`, `opus`, `3gp`, `flac`, `wma`) are read; `.zip` archives and other files are skipped.

File names are read like this:

| File name | Name or number | Call answered at |
|---|---|---|
| `Amma 2026-12-10 14-16-33.m4a` | Amma | 10 Dec 2026, 14:16:33 |
| `+919876543210 2026-12-10 14-16-33.m4a` | +919876543210 | 10 Dec 2026, 14:16:33 |
| `REC20190209172545.mp3` | none | 9 Feb 2019, 17:25:45 |
| `amma.aac` | amma | file's date minus its length |

Names can contain spaces, digits, brackets and emoji. The file's date (last changed) is taken as the end of the call, so the length is the time between the two; files whose name has no time have their length read from the file.

## Matching

Each recording is matched to at most one call, and each call to at most one recording:

1. **Time.** The call log time is when the phone started ringing or dialling, usually 10 to 30 seconds before the recording starts. A call can match when it started at most 5 seconds after, or at most 3 minutes before, the time in the file name.
2. **Answered.** Only incoming and outgoing calls with talk time are considered; missed and declined calls never have a recording.
3. **Length or name.** The recording's length must be within 10 seconds, or 15% for long calls, of the call's talk time, or the name in the file name must match the call: the same contact name (ignoring case), or the same number (comparing the last 10 digits, so `+91 98765 43210` and `09876543210` are the same).
4. **Best first.** Every possible pair gets a score: a matching name counts most, then a matching length, then how close the times and lengths are; a name that clearly belongs to someone else counts against. Pairs are taken from the highest score down, skipping recordings and calls already taken.

For example, a call logged at 14:16:06 with 112 seconds of talk time matches `Amma 2026-12-10 14-16-33.m4a` last changed at 14:18:26: it rang 27 seconds before the recording, and the recording is 113 seconds long.

Calls are grouped by number (last 10 digits). A contact's name comes from the call log, then your contacts, then the file name. Recordings without a call join the contact whose name or number is in their file name; a name that isn't in the call log gets its own row.

## Limits

- Only recordings in `Recordings/` are found. Recordings from other dialler apps saved elsewhere aren't listed.
- Phones keep a limited call log, so older recordings often end up in **Not matched** or under the name in their file name.
- If a recording's file date was changed (for example by copying it with a tool that doesn't keep dates), its length can't be worked out from the name, so it matches by name only.
- On Android 10 the tool uses the older storage permission instead of All files access.

## Permissions

| Permission | Why |
|---|---|
| All files access (`MANAGE_EXTERNAL_STORAGE`) | To list and play the recordings in `Recordings/`; Android shows them to no other kind of app permission |
| Call log (`READ_CALL_LOG`) | To match recordings to calls and group them by contact |
| Contacts (`READ_CONTACTS`, optional) | To show names for numbers the call log has no name for |

## Privacy

- The tool only reads. It never changes, moves or deletes a recording, and never changes the call log or contacts.
- Nothing leaves the phone. FTTools has no internet access; recordings are sent somewhere only when you tap **Share** and pick an app.
- Nothing is stored: the list is rebuilt from the files and call log each time. Sharing puts a temporary copy of the one recording in FTTools' cache, which is replaced on the next share and cleared by Android when space is needed.

## How it works

The folder is listed with `java.io.File`, not MediaStore, because MediaStore mislabels these files on vivo phones (wrong type, no duration). `Recordings/Record/Call/` is walked recursively, skipping hidden folders; `Recordings/` is read one level deep. For files whose name has no time, `MediaMetadataRetriever` reads the length.

The call log is read from `CallLog.Calls` (number, cached name, date, duration, type), newest first. When contacts access is allowed, all phone numbers in contacts are read once into a map keyed by the last 10 digits, to name numbers the call log has no cached name for.

Matching sorts the answered calls by time and uses a binary search to find the calls in each recording's time window, so it stays quick with thousands of calls and recordings. All candidate pairs are scored, sorted, and assigned greedily one to one. Loading runs in a ViewModel on a background thread and is repeated on each resume.

The player is a Media3 `ExoPlayer` created when a contact's page opens and released when it closes; the position is read four times a second while a recording is loaded. Sharing copies the file to `cache/shared/callrec/` and shares it through the app's `FileProvider`, because a `FileProvider` can't serve files from shared storage directly.

## Code

| File | Purpose |
|---|---|
| `callrec/RecordingMatcher.kt` | Plain Kotlin: file name parsing, number keys, matching and scoring, grouping by contact, search, length and date labels |
| `callrec/CallRecordingSource.kt` | Permission checks, listing the recording folders, reading the call log and contacts, sharing |
| `callrec/CallRecordingsViewModel.kt` | Loads the call log and recordings in the background |
| `callrec/CallRecordingsScreen.kt` | Tool screen: permission cards, search, contact list, Not matched, contact page with recordings |
| `callrec/CallRecordingsSettings.kt` | Settings page: archive card, permissions and counts |
| `callrec/RecordingPlayer.kt` | ExoPlayer state and the player panel: back 5 s, play/pause, stop, forward 5 s, seek bar |
| `callrec/archive/` | [Monthly archive](call-recording-archive.md) |
| `test/.../callrec/RecordingMatcherTest.kt` | Unit tests for `RecordingMatcher` |
