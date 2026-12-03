# Screen time

An FTTools tool that tracks how long each app is used, how often it's opened and at what time of day, and keeps that history for months on the phone, well beyond the week Android itself keeps. It's FT-Tracker built into FTTools; the FT-Tracker project stays separate.

Open **Screen time** from the FTTools home screen. The first time, it asks for **Usage access**: find FTTools in the list and turn it on. The back arrow at the top left returns to FTTools.

## What it shows

- **Today**: live screen time, app opens, and every app with its share of the day.
- **Report**: Today, Yesterday, 7 days, 30 days, This month or a custom range, with daily and hourly charts, a share-of-time donut and an app table (time, opens, %).
- **App details**: a month calendar shaded by use (tap a day to open it), session stats (count, average, longest), a split by session length, and every session with its start and end time.
- **Settings**, compact, with dropdowns for every choice:
  - **History:** Keep history (1, 3, 6 (default), 12 or 24 months, or forever) and Skip rarely used apps (hide apps used less than 1, 2 (default), 5 or 10 minutes in a day, or keep all).
  - **Permissions:** one row showing whether everything needed for background saving is allowed. Tap it to see every permission, marked Allowed / Not allowed, with a button to the right system screen.
  - **Storage:** database size, oldest record, days, records and sessions saved.
  - **App log:** log level and log retention dropdowns, then the viewer, share and clear.
- Dates, times and numbers are always Indian style: `16 Nov 2026`, `1:15 pm`, `1,00,000`, weeks starting on Sunday.

## How usage is measured

Android records an event log of apps opening and closing, the screen turning on and off, and the phone locking and unlocking. Screen time reads that log with the Usage Access permission and counts an app's time only while all three hold:

1. the app is on screen,
2. the screen is on,
3. the phone is unlocked.

Leaving Instagram open and locking the phone stops the clock until it is unlocked again.

- **Sessions**: an app opened until it is left or the phone is locked. Returning within 5 seconds (moving between the app's own screens) continues the same session. A session that runs past midnight is split into one part per day; the open is counted on the day it started.
- **Ignored**: home launchers, System UI, `android` and FTTools itself.
- **Today** is computed live from Android's log on every refresh (every 30 seconds while the app is open). **Past days** are read from the database.

## Data and storage

Android keeps its event log for only about 7 days, so the app saves totals into its own SQLite database, `usage.db`:

| Table | Holds |
|---|---|
| `daily_usage` | time and opens per app per day |
| `hourly_usage` | time per app per hour of each day |
| `sessions` | each session's start, end and counted time |

- An **hourly background job** saves the last 7 days, and the tool saves on every refresh while open.
- A **midnight job** (12:00 AM daily) saves the day that just ended, then deletes apps whose total for that day stayed under the "Skip rarely used apps" minimum. During the day those apps are hidden but kept, so an app that later passes the minimum reappears.
- Rows older than the "Keep history" setting are deleted on every save.
- Hidden apps are left out of totals as well as lists, so totals always match what is shown.

### Backup

FTTools has `allowBackup` on. The database and settings are included in the phone's end-to-end encrypted Google backup and in phone-to-phone transfers (Google, vivo EasyShare), so history survives a reinstall or a new phone. The app log and the background-save times are excluded (`res/xml/data_extraction_rules.xml`, `res/xml/backup_rules.xml`). FTTools has no network permission and never sends data anywhere itself.

## Permissions

| Permission | Why | How it is granted |
|---|---|---|
| Usage access | Read the app and lock-screen event log | Settings › Usage access (the tool asks when first opened) |
| Unrestricted battery use | Stop battery saving delaying the background jobs | System prompt from Screen time › Settings › Permissions |
| Background activity | Let the jobs run while the app is closed | App info page |
| Keep running if unused (Android 11+) | Stop Android pausing the app when not opened for a while | System switch from Screen time › Settings › Permissions |
| Auto-start (vivo) | vivo can block background starts | App info page; see below |
| Start after restart | Reschedule the jobs after a reboot | Granted at install |
| See installed apps (Android 11+) | App names and icons | Granted at install |

Android offers no way to read vivo's auto-start switch, and vivo's own screen for it is closed to other apps. The app judges it by its effect instead: it records when the background jobs actually run and shows **Working** if a background save ran in the last 3 hours and the midnight job in the last 26 hours, **Not working** otherwise, or **Waiting** just after install.

## App log

Settings › App log writes one text file per day to the app's private storage (`files/logs`), capped at 5 MB a day.

- **Levels**: Off, Errors only, Warnings and errors, Info (default), Debug.
- **Retention**: 1, 3, 7 (default), 14 or 30 days.
- **Records**: app starts, background saves and their timing or errors, midnight cleanups, deleted records, settings and permission changes, reboot rescheduling, and crashes with the full stack trace.
- **Viewer**: one tab per day, coloured by level, selectable text, Share (through the system share sheet) and Clear.

vivo hides Logcat output from release apps, so these files are the reliable record. Lines look like:

```
16-11-2026 05:50:19.000 pm  INFO   [App] Started: FTTools 1.3.8 on vivo V2511, Android 16 (API 36)
```

## Code

All files are under `app/src/main/java/com/pdns/switcher/screentime/`:

| File or folder | Contents |
|---|---|
| `ScreenTimeTool.kt` | Entry point: Today, Report and Settings tabs, permission and log actions |
| `data/` | Usage engine (unit tested), event log reader, SQLite storage, settings, permissions, app log |
| `tracking/` | Hourly save, midnight cleanup, and rescheduling after reboot |
| `ui/` | Screens, charts, formatting and the view model |

The background jobs are scheduled from `FtToolsApp.kt` when FTTools starts. The usage engine tests are in `app/src/test/java/com/pdns/switcher/screentime/`.
