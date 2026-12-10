# Keep awake

Part of the [Screen timeout](screen-timeout.md) tool: keeps the screen on for a set time, from a Quick Settings tile or from the Screen timeout screen, then puts your normal timeout back.

## Using it

- **In FTTools:** open **Screen timeout**. The **Keep awake** card at the top has a switch and the time to stay awake: **30 min**, **1 hour** (default), **2 hours** or **No limit**. Changing the time while it's on restarts it with the new time.
- **Quick Settings tile:** swipe down twice, tap the pencil (edit) and drag **Keep awake** into your tiles. On Android 13 and newer, **Add tile to Quick Settings** on the card adds it for you. Tap the tile to turn it on with the time chosen in FTTools; it shows "Until 3:15 pm" (or "Until turned off"). Tap again to turn it off early.
- **Removing the tile:** turn off the **Quick Settings tile** switch on the card. The tile disappears from the panel and from the edit screen's list; keep awake still works from the card. Turn the switch back on to bring it back: on Android 13 and newer the phone offers to add it to the panel, on older versions add it again from the edit screen.
- The home screen card for Screen timeout shows "Kept awake until …" while it's on.

When the time is up, or you turn it off, the screen timeout goes back to what it was before. Picking a timeout in the Screen timeout list while it's on ends keep awake and keeps your new choice. If you changed the timeout in the phone's Settings meanwhile, that choice is kept too.

## Permissions

The same **Modify system settings** access as Screen timeout, turned on from the phone. If it's missing, the tile opens FTTools and the tool shows a button to the setting.

## Limits

- It works by raising the screen timeout, so the screen still turns off when you press the power button.
- **No limit** stays on until you turn it off; remember to, or the screen won't turn off by itself.
- The switch back can be a few minutes late when the phone is idle, because Android batches background alarms to save battery.
- If the phone restarts while it's on, the timeout is put back the next time FTTools or its background jobs start.

## How it works

Turning it on saves the current `Settings.System.SCREEN_OFF_TIMEOUT`, sets it to the chosen time (or the largest value for No limit) and, for a set time, schedules an alarm for the end. The alarm, the tile, or the switch restores the saved value if the timeout is still the one keep awake set. The tile is a `TileService` that shows the state and end time. The tile switch enables or disables that component with `PackageManager.setComponentEnabledSetting`; a disabled tile service is dropped from Quick Settings, and tile refreshes are skipped while it is off.

## Code

| File | Purpose |
|---|---|
| `KeepAwake.kt` | Durations, turning on and off, the restore alarm, the Quick Settings tile and the card shown in Screen timeout |
