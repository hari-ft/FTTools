# Battery health

An FTTools tool that shows the battery's level, condition, temperature, charging current and an estimate of how much capacity it has left.

## Using it

Open **Battery health** from the FTTools home screen. The numbers update every 2 seconds while the screen is open.

- **Level card**: charge level, status (Charging, Discharging, Full or Not charging), what it's plugged into, and either the time to full or the current flow.
- **Health**:
  - **Condition** as Android reports it: Good, Overheat, Dead, Over voltage, Cold or Unspecified failure.
  - **Estimated health**: estimated full capacity as a percentage of design capacity.
  - **Estimated full capacity**: the charge left divided by the level, scaled to 100%.
  - **Design capacity**: what the phone says the battery was built to hold.
  - **Charge cycles**: on Android 14 and newer, if the phone reports it.
  - **Temperature** in °C.
- **Charging**: status, plug type (AC, USB, Wireless or Dock), current now and average in mA (**+** going into the battery, **-** coming out), and the time to full charge while charging.
- **Details**: voltage, battery technology (for example Li-ion) and charge left in mAh.

## Limits

- Capacity and health are estimates from what the phone reports. Makers round the charge counter, and some don't report it at all, so treat them as a rough guide. They're most reliable when the level is between about 20% and 90%.
- Design capacity is read from a hidden part of Android that some phones block or leave empty; then it shows **Not available**, and so does estimated health.
- Charge cycles are only available on Android 14 and newer, and only on phones that report them.
- Some phones report current in milliamps instead of microamps, or with the opposite sign. The tool corrects for both (see below); a phone that reports nothing shows **Not reported**.
- Time to full is Android's own guess and only appears while charging.

## Permissions

None.

## How it works

The tool reads the sticky `ACTION_BATTERY_CHANGED` broadcast (level, scale, status, plug type, health, temperature, voltage, technology and, on Android 14 and newer, `EXTRA_CYCLE_COUNT`) and `BatteryManager` properties every 2 seconds while the screen is shown.

- **Current**: `BATTERY_PROPERTY_CURRENT_NOW` and `CURRENT_AVERAGE` are microamps on most phones, milliamps on some. Values of 10,000 or more are treated as microamps and divided by 1000; smaller values are taken as milliamps already, since a phone battery doesn't carry 10 A. The sign comes from the charging status: **+** while charging, **-** while discharging or not charging, and the phone's own sign otherwise. Zero and the "unsupported" value show as Not reported.
- **Charge left**: `BATTERY_PROPERTY_CHARGE_COUNTER` is µAh; values of 20,000 or more are divided by 1000, smaller values are taken as mAh.
- **Estimated full capacity**: charge left ÷ level × 100, only when the level is at least 5%.
- **Design capacity**: `com.android.internal.os.PowerProfile.getBatteryCapacity()` via reflection; any failure, or a value outside 100 to 100,000 mAh, shows Not available.
- **Estimated health**: estimated full capacity ÷ design capacity.
- **Time to full**: `BatteryManager.computeChargeTimeRemaining()`.
- **Voltage**: `EXTRA_VOLTAGE` is millivolts; values under 100 are taken as volts.

## Code

| File | Purpose |
|---|---|
| `battery/Battery.kt` | Reading the battery broadcast and `BatteryManager`, unit normalising, estimates, design capacity, formatting |
| `battery/BatteryHealthScreen.kt` | Tool screen: level card and Health, Charging and Details cards, refreshed every 2 seconds |
| `test/.../battery/BatteryTest.kt` | Unit tests for current, charge, voltage and capacity normalising |
