# FTTools

A set of quick Android utilities in one app: phone settings that are buried several screens deep, WhatsApp helpers, photo and video tools, and phone information, all on the phone with no account.

- Requires Android 10 (API 29) or newer.
- FTTools has no internet permission and never sends anything anywhere.
- Package ID `com.pdns.switcher`, current version in `app/build.gradle.kts`.

## Tools

Open a tool from the FTTools home screen. Each tool's help page covers how to use it, its limits and what it changes.

### Phone settings

| Tool | What it does |
|---|---|
| [Private DNS](docs/private-dns.md) | Switch between saved Private DNS providers, or turn Private DNS off, with one slider per provider; reorder, add and edit providers |
| [Screen timeout](docs/screen-timeout.md) | Set the screen timeout from the phone's own list or custom times, and [keep the screen awake](docs/keep-awake.md) for 30 min, 1 h, 2 h or no limit from the tool or a Quick Settings tile you can remove |

### WhatsApp

| Tool | What it does |
|---|---|
| [WhatsApp Chat](docs/whatsapp-chat.md) | Open a chat with any number without saving it; the history shows contact names and can save a number to contacts |
| [Status saver](docs/status-saver.md) | Browse statuses you've viewed, with swipe and pinch-to-zoom; save, repost, share, or split long videos |
| [Notification history](docs/notification-history.md) | Record notifications from the apps you choose: full messages as WhatsApp-style chats, messages deleted for everyone, and images when the notification carries them; one switch turns it all off |

### Photos, videos and documents

| Tool | What it does |
|---|---|
| [QR scanner](docs/qr-scanner.md) | Scan QR codes and barcodes with safe actions for links, UPI, Wi-Fi and contacts; history of scanned and created codes, and Create QR |
| [Image resize](docs/image-resize.md) | Resize photos by percentage, width and height (keep, preset or free aspect ratio, crop or fit with drag-to-align), longest side or file size, with an output preview; remove location and camera details |
| [Images to PDF](docs/images-to-pdf.md) | Combine photos into a PDF with page size, margin, quality, resolution and grayscale choices, an estimated size and a page preview |
| [Video splitter](docs/video-splitter.md) | Cut a video into pieces short enough for WhatsApp status (90 s) or Instagram stories (60 s), in original quality, or separate its sound and picture; play, share and save each part, with optional history |

### Phone information

| Tool | What it does |
|---|---|
| [Screen time](docs/screen-time.md) | Track app usage, opens and time of day, with daily and hourly reports and months of history |
| [App manager](docs/app-manager.md) | Every app's version, install date, source, storage, permissions and debug flag; open it, jump to its settings, clear cache, disable or uninstall |
| [Battery health](docs/battery-health.md) | Health, temperature, charging current, charge cycles and estimated capacity, updated live |
| [Device info](docs/device-info.md) | Model, Android version and security patch, RAM, storage, CPU, screen and identifiers, plus tests for dead pixels, touch, speakers, microphone, vibration and sensors |
| [Storage cleanup](docs/storage-cleanup.md) | Find the largest files and duplicate or similar photos across the phone, review them and delete; photos and videos go to the 30-day trash |
| [Call recordings](docs/call-recordings.md) | The phone's call recordings matched to the call log and grouped by contact, with search, a built-in player and sharing, plus a [monthly archive](docs/call-recording-archive.md) |

## Permissions

FTTools only asks for a permission when you open the tool that needs it.

| Permission | Used by | How it's granted |
|---|---|---|
| `WRITE_SECURE_SETTINGS` | Private DNS | Once per phone from a computer, see [step 3](#3-grant-the-permission-once-per-phone) |
| Modify system settings | Screen timeout, Keep awake | A switch in Settings; the tool opens it |
| Usage access | Screen time, App manager storage sizes | A switch in Settings; the tool opens it |
| Notification access | Notification history | A switch in Settings; the tool opens it |
| Folder access to WhatsApp statuses | Status saver | Android's folder picker, once |
| Camera | QR scanner (optional; gallery scanning works without it) | Popup |
| Contacts | WhatsApp Chat and Call recordings names (optional) | Popup |
| Call log | Call recordings | Popup |
| Notifications | Call recordings monthly archive upload reminder | Popup |
| Photo location | Image resize, to show which photos contain a location | Popup |
| Microphone | Device info microphone test | Popup |
| All files access | Storage cleanup, Call recordings | A switch in Settings; the tool opens it |
| Unrestricted battery, Auto-start (vivo) | Screen time background saving | Screen time › Settings › Permissions |
| See installed apps, uninstall request, start after reboot | App manager, Screen time | Granted at install |

Nothing needs the computer grant except Private DNS.

## Privacy and backups

- Everything stays on the phone. FTTools doesn't use the internet.
- Screen time history and settings are included in the phone's encrypted Google backup, so they survive a reinstall or a new phone.
- Call recordings are only read and played on the phone. The monthly archive zips and moves them inside the phone's `Recordings/Record/Call` folder; uploading happens only when you tap **Upload** and pick the OneDrive app.
- Notification history (database, settings and saved images), split and separated video parts and the screen time app log are **excluded** from backups and phone-to-phone transfer, because notifications can contain OTPs and private messages.

## Setup

### 1. Build

Requires JDK 17+ and the Android SDK (compileSdk 37). The build uses Gradle 9.9, AGP 9.5 and Kotlin 2.3; release builds are shrunk with R8.

```sh
./gradlew assembleDebug assembleRelease
```

Each APK is copied into a `build` folder at the project root. Each folder keeps only the three newest versions; older APKs are deleted after every build.

| Build | File | Signed with |
|---|---|---|
| Debug | `build/debug/FTTools-<version>-debug.apk` | `keys/debug.keystore` |
| Release | `build/release/FTTools-<version>-release.apk` | `keys/release.jks` |

### Tests

```sh
./gradlew testDebugUnitTest
```

Unit tests cover the logic that runs without a phone: the QR parsers and link safety checks, the screen time usage engine, video splitting plans, notification parsing and de-duplication, battery value normalising, image size maths and JPEG metadata stripping, PDF page layout, and call recording name parsing and matching.

### Versioning

The version is set by `appVersion` in `app/build.gradle.kts` and follows `major.minor.patch`:

- Major is 1–99, minor and patch are 1–9. There are no zeros, so the lowest version is `1.1.1`.
- Every release bumps the patch. After patch 9 it rolls to the next minor (`1.3.9` → `1.4.1`); after minor 9 it rolls to the next major (`1.9.9` → `2.1.1`).
- Once a release of a version has been built, any later change gets a new version before the next release build.
- `versionCode` is worked out from the version as `major*100 + minor*10 + patch` (`1.4.2` → `142`), so it always increases and new APKs install as updates. The build fails if the version is outside these ranges.

### Signing keys

Both keys live in a `keys` folder at the project root, which Git ignores:

```
keys/
├── debug.keystore        Debug key (alias androiddebugkey, password android)
├── release.jks           Release key (alias pdns-release)
└── keystore.properties   Release key path, alias and passwords
```

`keystore.properties` format:

```properties
storeFile=release.jks
storePassword=<password>
keyAlias=pdns-release
keyPassword=<password>
```

Back up the `keys` folder outside this PC. If `release.jks` or its password is lost, the installed app can never be updated; it has to be uninstalled, which loses its data and the Private DNS grant.

### 2. Install

```sh
adb install -r build/release/FTTools-<version>-release.apk
```

Use the release APK on your phone. The debug and release APKs are signed with different keys, so one can't be installed over the other without uninstalling.

### 3. Grant the permission (once per phone)

Only Private DNS needs this. Protected settings such as Private DNS can only be changed by an app that holds `WRITE_SECURE_SETTINGS`, which can't be granted from the phone itself. With USB debugging on, run:

```sh
adb shell pm grant com.pdns.switcher android.permission.WRITE_SECURE_SETTINGS
```

Then close and reopen the app. Without the permission, the home screen and Private DNS show a red "One-time setup needed" card with this command and a copy button.

The package ID is still `com.pdns.switcher` from when the app only switched Private DNS. Keeping it lets installed copies update in place and keep their grant.

If several phones are connected, pick one with `adb -s <serial>`; `adb devices -l` lists serials and models.

#### Connecting the phone

- **USB:** turn on Settings → Developer options → **USB debugging**, connect the cable, unlock the phone and tap **Allow** on the "Allow USB debugging?" prompt. On vivo and some other phones, also turn on **USB debugging (Security settings)** if it's there, or the grant can fail with a security error.
- **Wireless (Android 11+, same Wi-Fi):** turn on Developer options → **Wireless debugging**, tap **Pair device with pairing code**, then run:

  ```sh
  adb pair <ip>:<pairing-port>
  adb connect <ip>:<port>
  ```

#### When the grant is lost

The grant **survives app updates**. It is lost only when:

- the app is **uninstalled**, or
- an APK **signed with a different key** is installed, for example switching from the debug build to the release build, which forces an uninstall.

To avoid granting again:

- Always install new versions over the existing app; don't uninstall first.
- Keep using the same build type and key on a given phone.
- Bump the version for every release, see [Versioning](#versioning).

The grant applies to the main profile only. A copy of the app in Dual Apps, a clone space or a work profile needs its own grant.

#### Why the app can't ask for this permission itself

Android sorts permissions into levels:

| Level | Examples | How an app gets it |
|---|---|---|
| Normal | Internet, vibrate | Automatically at install |
| Dangerous | SMS, camera, location | A popup asking the user |
| Special access | Modify system settings, usage access, notification access | A switch in Settings |
| Signature / privileged | `WRITE_SECURE_SETTINGS` | No popup or switch; only system apps or an adb grant |

Protected settings are in the last level on purpose. For example, an app that can change DNS can route all web traffic through a server it controls.

Ways to avoid a PC that aren't built yet:

- **Shizuku:** a free app, started on the phone with Wireless debugging, that could let FTTools grant itself. It needs restarting after each reboot, but only for the grant itself.
- **Root:** the app could grant itself on a rooted phone.

## Project layout

```
app/src/main/java/com/pdns/switcher/
├── MainActivity.kt          Navigation between tools, shared videos and images, home screen summaries
├── FtToolsApp.kt            App start: screen time background jobs, keep awake restore
├── HomeScreen.kt            Home screen: header and tool grid
├── Design.kt                Tool list (names, icons) and shared UI: scaffold, badges, status and grant cards
├── Theme.kt                 Colours, shapes, type and each tool's accent gradient
├── Grants.kt                Permission checks and the adb grant command
├── PrivateDns.kt            Private DNS: reads/writes system settings, validates hostnames
├── DnsStore.kt              Private DNS: saved provider list and defaults
├── PrivateDnsScreens.kt     Private DNS: tool screen, provider management, edit dialog
├── ScreenTimeout.kt         Screen timeout: reads/writes the setting, the phone's options, custom values
├── ScreenTimeoutScreen.kt   Screen timeout: tool screen, custom value dialog
├── KeepAwake.kt             Keep awake (in Screen timeout): durations, restore alarm, Quick Settings tile
├── WhatsAppChat.kt          WhatsApp Chat: number handling, opening WhatsApp, history, contacts
├── StatusSaver.kt           Status saver: folder access, listing, thumbnails, saving, sharing
├── StatusSaverScreen.kt     Status saver: grid, selection, swipe and zoom preview
├── VideoSplitter.kt         Video splitter: plans the pieces, cuts or re-encodes, separates audio and video, saves to the gallery
├── VideoSplitterScreen.kt   Video splitter: tool screen, piece length, progress and sharing
├── SplitHistory.kt          Video splitter: kept results, play, share, save, history settings
├── apps/                    App manager
├── battery/                 Battery health
├── callrec/                 Call recordings: folder listing, call log matching, contact list, player, monthly archive
├── device/                  Device info and hardware tests
├── images/                  Image resize and privacy clean
├── notifications/           Notification history: listener service, database, media, screens
├── pdf/                     Images to PDF
├── qr/                      QR scanner, copied from the FTQR project
├── screentime/              Screen time, copied from the FT-Tracker project
└── storage/                 Storage cleanup: scan, large files, duplicate photos, delete
app/src/test/java/com/pdns/switcher/   Unit tests, by tool
docs/                                  One help page per tool
```

The QR scanner and Screen time started as the separate FTQR and FT-Tracker apps. Their code now lives here, so FTTools replaces both on the phone.

## Adding a tool

A new tool usually needs:

1. A helper that does the work, like `VideoSplitter.kt`. For a settings tool, read and write the setting through `Settings.Global`, `Settings.Secure` or `Settings.System`, like `PrivateDns.kt`: protected settings use the existing `WRITE_SECURE_SETTINGS` grant, and `Settings.System` values can use the in-app "Modify system settings" permission (see `Grants.kt`).
2. A screen built on `ToolScaffold`, in its own file or package.
3. An entry in the `Tool` enum in `Design.kt` (name and icon) with an accent in `ToolAccent` in `Theme.kt`.
4. A `Screen` entry, its route and its home screen summary in `MainActivity.kt`.
5. Unit tests for any logic that can run without a phone.
6. A help page in `docs/`, linked from the [Tools](#tools) tables above.

Code has no comments; explanations go in the help pages and this README.
