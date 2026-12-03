package com.pdns.switcher.battery

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ChargeStatus(val label: String) {
    Charging("Charging"),
    Discharging("Discharging"),
    Full("Full"),
    NotCharging("Not charging"),
    Unknown("Unknown"),
}

data class BatterySnapshot(
    val level: Int?,
    val status: ChargeStatus,
    val plug: String?,
    val health: String,
    val temperatureC: Double?,
    val voltageV: Double?,
    val technology: String?,
    val cycleCount: Int?,
    val cycleCountSupported: Boolean,
    val currentNowMa: Int?,
    val currentAverageMa: Int?,
    val chargeMah: Int?,
    val estimatedFullMah: Int?,
    val chargeTimeRemainingMs: Long?,
)

object Battery {
    private const val CYCLE_COUNT_EXTRA = "android.os.extra.CYCLE_COUNT"
    private const val PLUGGED_DOCK = 8

    fun read(ctx: Context): BatterySnapshot {
        val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

        val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val level = when {
            rawLevel >= 0 && scale > 0 -> (rawLevel * 100f / scale).roundToInt()
            else -> bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        }

        val status = statusOf(intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1)
        val plug = plugOf(intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0)
        val health = healthOf(intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1)

        val tempRaw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val temperatureC = if (tempRaw == Int.MIN_VALUE) null else tempRaw / 10.0

        val voltageRaw = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val voltageV = normaliseVoltage(voltageRaw)

        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() }

        val cycleSupported = Build.VERSION.SDK_INT >= 34
        val cycleCount = if (cycleSupported) {
            intent?.getIntExtra(CYCLE_COUNT_EXTRA, -1)?.takeIf { it >= 0 }
        } else {
            null
        }

        val currentNow = bm?.let { normaliseCurrentMa(it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW), status) }
        val currentAvg = bm?.let { normaliseCurrentMa(it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE), status) }
        val chargeMah = bm?.let { normaliseChargeMah(it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)) }
        val estimatedFull = estimateFullMah(chargeMah, level)

        val timeRemaining = if (status == ChargeStatus.Charging && bm != null) {
            runCatching { bm.computeChargeTimeRemaining() }.getOrNull()?.takeIf { it > 0 }
        } else {
            null
        }

        return BatterySnapshot(
            level = level,
            status = status,
            plug = plug,
            health = health,
            temperatureC = temperatureC,
            voltageV = voltageV,
            technology = technology,
            cycleCount = cycleCount,
            cycleCountSupported = cycleSupported,
            currentNowMa = currentNow,
            currentAverageMa = currentAvg,
            chargeMah = chargeMah,
            estimatedFullMah = estimatedFull,
            chargeTimeRemainingMs = timeRemaining,
        )
    }

    fun designCapacityMah(ctx: Context): Int? = try {
        val cls = Class.forName("com.android.internal.os.PowerProfile")
        val profile = cls.getConstructor(Context::class.java).newInstance(ctx)
        val value = cls.getMethod("getBatteryCapacity").invoke(profile) as? Number
        value?.toDouble()?.takeIf { it in 100.0..100_000.0 }?.roundToInt()
    } catch (t: Throwable) {
        null
    }

    fun statusOf(raw: Int): ChargeStatus = when (raw) {
        BatteryManager.BATTERY_STATUS_CHARGING -> ChargeStatus.Charging
        BatteryManager.BATTERY_STATUS_DISCHARGING -> ChargeStatus.Discharging
        BatteryManager.BATTERY_STATUS_FULL -> ChargeStatus.Full
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> ChargeStatus.NotCharging
        else -> ChargeStatus.Unknown
    }

    fun plugOf(raw: Int): String? = when (raw) {
        BatteryManager.BATTERY_PLUGGED_AC -> "AC"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        PLUGGED_DOCK -> "Dock"
        else -> null
    }

    fun healthOf(raw: Int): String = when (raw) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
        BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Unspecified failure"
        else -> "Unknown"
    }

    fun normaliseVoltage(raw: Int): Double? = when {
        raw <= 0 -> null
        raw < 100 -> raw.toDouble()
        else -> raw / 1000.0
    }

    fun normaliseCurrentMa(raw: Int, status: ChargeStatus): Int? {
        if (raw == Int.MIN_VALUE || raw == Int.MAX_VALUE || raw == 0) return null
        val magnitude = abs(raw.toLong())
        val ma = if (magnitude >= 10_000) (magnitude / 1000).toInt() else magnitude.toInt()
        val sign = when (status) {
            ChargeStatus.Charging -> 1
            ChargeStatus.Discharging, ChargeStatus.NotCharging -> -1
            else -> if (raw > 0) 1 else -1
        }
        return sign * ma
    }

    fun normaliseChargeMah(raw: Int): Int? = when {
        raw == Int.MIN_VALUE || raw <= 0 -> null
        raw >= 20_000 -> raw / 1000
        else -> raw
    }

    fun estimateFullMah(chargeMah: Int?, level: Int?): Int? {
        if (chargeMah == null || level == null || level < 5) return null
        return (chargeMah * 100.0 / level).roundToInt()
    }

    fun healthPercent(estimatedFullMah: Int?, designMah: Int?): Int? {
        if (estimatedFullMah == null || designMah == null || designMah <= 0) return null
        return (estimatedFullMah * 100.0 / designMah).roundToInt()
    }

    fun formatCurrent(ma: Int?): String = when {
        ma == null -> "Not reported"
        ma > 0 -> "+$ma mA"
        else -> "$ma mA"
    }

    fun formatDuration(ms: Long): String {
        val totalMinutes = (ms / 60_000).coerceAtLeast(1)
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> "$h h"
            else -> "$h h $m min"
        }
    }

    fun formatTemperature(c: Double?): String = c?.let { String.format(Locale.US, "%.1f °C", it) } ?: "Not reported"

    fun formatVoltage(v: Double?): String = v?.let { String.format(Locale.US, "%.2f V", it) } ?: "Not reported"
}
