# Device info

An FTTools tool that shows what's inside the phone (model, Android build, identifiers, memory, storage, CPU, screen and Wi-Fi) and runs quick hardware tests for the screen, touch, speakers, microphone, vibration and sensors.

## Using it

Open **Device info** from the FTTools home screen. It has two tabs, **Info** and **Tests**. The copy button at the top of the Info tab copies everything on it as plain text, ready to paste into a message or a note.

## Info tab

- **Phone**: manufacturer, brand, model, device codename, product, Android version and API level, security patch date (for example **1 Nov 2026**), build number, build fingerprint, kernel version, bootloader, baseband (modem firmware), time since the last restart and the supported CPU instruction sets (ABIs).
- **Battery**: level, status and condition on one line. Everything else is in the **Battery health** tool.
- **Identifiers**: see below.
- **Memory**: total, available and used RAM and the low-memory threshold (when free RAM falls below it, Android starts closing background apps). Updates every 2 seconds.
- **Storage**: total, used and free space on internal storage, with a usage bar, and the same for a memory card if one is inserted.
- **CPU**: chip maker and model (Android 12 and newer), hardware name, number of cores and each core's current and highest speed. Speeds update every 2 seconds. A sleeping core shows **Asleep**; some phones, vivo among them, block these files and show **Blocked by phone**.
- **Screen**: resolution in pixels, the size of the app window, density (dpi and the Android density bucket such as xxhdpi), screen size in inches, current and supported refresh rates, HDR formats and whether it supports wide colour.
- **Wi-Fi**: connected or not, network name, link speed and band (2.4, 5 or 6 GHz).

## Identifiers

Since Android 10, ordinary apps (including FTTools) can't read the phone's permanent identifiers. This protects you from apps tracking the phone. The tool says so plainly and points to where you can find each one.

- **Serial number**: shows **Hidden by Android**. Reading it needs a permission only system apps get. Most phones show it under Settings › About phone › Status. With USB debugging on, **Copy adb command** copies `adb shell getprop ro.serialno`; run it on a computer to print the serial.
- **IMEI**: shows **Hidden by Android**. **Show IMEI** opens the phone's dialer with `*#06#` typed in. Most phones show both IMEIs straight away; if not, press call. Nothing is dialled over the network.
- **Wi-Fi MAC**: Android hides the hardware MAC and gives each Wi-Fi network its own random MAC. When the phone is connected, the tool shows the MAC in use for that connection and marks it **(random)** if it's a randomised one. If Android hides even that, it shows **Hidden by Android**. **Open About phone** opens the system page that shows the device MAC. To see whether a network uses the random MAC, open Wi-Fi settings, tap the network and look under **Privacy**.
- **Android ID**: shown, with a copy button. Since Android 8 every app gets a different Android ID (and it changes after a factory reset), so it identifies FTTools on this phone, not the phone itself.

## Tests tab

Each test has a card with **Start** and **Pass** / **Fail** buttons. You decide whether a test passed by what you saw, heard or felt. The card at the top counts passed, failed and untested. Results are kept while the tool is open and cleared when you leave it.

- **Dead pixels**: fills the whole screen (status and navigation bars hidden) with black, white, red, green, blue and grey in turn. Look for dots that stay the wrong colour. Tap for the next colour; back stops. The bars come back when the test ends.
- **Touch**: a full-screen canvas. Each finger draws its own coloured line, and the top shows how many fingers are touching now and the most at once. **Grid** switches to squares that fill in as you touch them, so you can check every part of the screen; **Clear** starts over and **Done** (or back) returns.
- **Speakers**: plays a 1.5-second 1 kHz beep on the loudspeaker: left only, right only or both channels. Many phones use the earpiece as the second stereo speaker, so hold the phone sideways. **Play on earpiece** sends the beep through the call earpiece; hold the phone to your ear.
- **Microphone**: asks for microphone permission when the test starts. Shows a live level bar in dB (0 dB is the loudest the microphone can take, a quiet room is around -60 dB) and the recent peak. **Record 5 s** records five seconds; **Play back** plays them on the speaker. The clip stays in memory and is gone when you leave. If you deny permission, the test explains why it needs it and offers **App settings**.
- **Vibration**: says whether the phone has a vibration motor and whether it can vary strength (amplitude control), then plays short, long, double and pattern buzzes. On phones with amplitude control the pattern gets stronger with each buzz.
- **Sensors**: lists every sensor with its name, type and vendor. Tap one to see live readings with units: accelerometer, gravity and linear acceleration in m/s², gyroscope in rad/s, magnetometer in µT, light in lx, proximity in cm, pressure in hPa, temperature in °C, humidity in % and the rotation vectors. Other sensors show their raw values. The step counter and step detector show **Needs activity permission**, and heart-rate sensors **Needs body sensors permission**, because Android only gives their readings to apps with those permissions; FTTools doesn't ask for them.

## Permissions

- **Microphone** (`RECORD_AUDIO`): only for the microphone test, asked when you start it.
- **Vibrate**, **Wi-Fi state** and **network state**: normal permissions granted at install, used for the vibration test and the Wi-Fi details.

No location permission is requested, so the Wi-Fi network name shows **Hidden (needs location permission)** on most phones.

## How it works

- **Phone**: `Build` fields, `Build.VERSION.SECURITY_PATCH` (reformatted from `2026-11-01` to `1 Nov 2026`), `System.getProperty("os.version")` for the kernel, `Build.getRadioVersion()` for the baseband and `SystemClock.elapsedRealtime()` for uptime.
- **Identifiers**: `Settings.Secure.ANDROID_ID`. The MAC comes from `NetworkInterface.getByName("wlan0")`, falling back to `WifiManager.connectionInfo.macAddress`; the placeholder `02:00:00:00:00:00` counts as hidden. A MAC whose first byte has the "locally administered" bit (0x02) set is marked random. The IMEI button sends `Intent.ACTION_DIAL` with `tel:` + `Uri.encode("*#06#")`.
- **Memory**: `ActivityManager.getMemoryInfo()` (`totalMem`, `availMem`, `threshold`, `lowMemory`).
- **Storage**: `StatFs` on `Environment.getDataDirectory()`; memory cards are the removable, mounted volumes from `StorageManager.storageVolumes`, measured with `StatFs` on the volume's directory (Android 11 and newer; on Android 10 the card shows as present without sizes). Sizes use 1000-based units, as Android's Settings does.
- **CPU**: `Build.SOC_MANUFACTURER` and `Build.SOC_MODEL` (Android 12+), `Build.HARDWARE`, the core count from `Runtime.availableProcessors()` or `/sys/devices/system/cpu/possible`, and per-core `scaling_cur_freq` and `cpuinfo_max_freq` under `/sys/devices/system/cpu/cpuN/cpufreq/`. Any file that can't be read is skipped.
- **Screen**: the display's current `Mode` gives the physical resolution and supported refresh rates (modes at the same resolution); `WindowManager.currentWindowMetrics` gives the app window. Size in inches is √((width ÷ xdpi)² + (height ÷ ydpi)²). HDR formats come from `Display.hdrCapabilities`, wide colour from `Display.isWideColorGamut`.
- **Wi-Fi**: `ConnectivityManager` network capabilities for connected or not; `WifiManager.connectionInfo` for link speed and frequency, mapped to 2.4 GHz (2400–2500 MHz), 5 GHz (4900–5899) or 6 GHz (5925–7125).
- **Full-screen tests** hide the system bars with `WindowInsetsControllerCompat` on the activity window (bars reappear briefly on a swipe), keep the screen on, and restore both when they end. Touch is read with `awaitPointerEvent`, tracking each pointer separately.
- **Speakers**: the tone is a 1 kHz sine at 48 kHz with a 15 ms fade in and out so it doesn't click, played through a static `AudioTrack`. Left and right are made by silencing one channel of a stereo buffer; the loudspeaker is chosen with `setPreferredDevice(TYPE_BUILTIN_SPEAKER)`. The earpiece test switches the audio mode to `MODE_IN_COMMUNICATION`, selects the earpiece with `AudioManager.setCommunicationDevice` (Android 12+; speakerphone off on Android 10 and 11), plays with voice-call usage, then clears the device and restores the previous mode.
- **Microphone**: `AudioRecord` at 16 kHz mono, read in 50 ms blocks. The level is the RMS of each block in dBFS (20 × log₁₀ RMS, floored at -90 dB). Recording copies 5 seconds of those blocks into memory; playback uses a static `AudioTrack`. The recorder is stopped and released when you leave the test.
- **Vibration**: `VibratorManager.defaultVibrator` on Android 12+, `Vibrator` before that; `VibrationEffect.createOneShot` and `createWaveform`, with amplitudes when `hasAmplitudeControl()` is true. Vibration is cancelled when you leave.
- **Sensors**: `SensorManager.getSensorList(Sensor.TYPE_ALL)`. Only the open sensor has a listener, registered at UI rate and unregistered when it's closed or the test ends. One-shot sensors (such as significant motion) have no live reading.

## Code

| File | Purpose |
|---|---|
| `device/DeviceInfoScreen.kt` | Tool screen: Info and Tests tabs, test list with Pass/Fail and summary, test pages and back handling |
| `device/InfoTab.kt` | Info tab sections, identifiers explanations and buttons, 2-second refresh, Copy all text |
| `device/DeviceInfo.kt` | Reading `Build`, memory, storage, CPU frequencies, display and Wi-Fi |
| `device/DeviceMath.kt` | Pure logic: byte, frequency, date and uptime formatting, screen inches, density bucket, Wi-Fi band, MAC checks, RMS and dB, tone and stereo buffers, touch grid cells |
| `device/DeviceUi.kt` | Shared section card, label/value rows, copy and safe intent helpers |
| `device/ScreenTests.kt` | Immersive mode, dead pixel and touch tests |
| `device/AudioTests.kt` | Speaker, earpiece and microphone tests |
| `device/MotionTests.kt` | Vibration and sensor tests |
| `test/.../device/DeviceMathTest.kt` | Unit tests for formatting, screen size, MAC handling, dB, tone generation and grid cells |
