package com.pdns.switcher.device

import java.util.Locale
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object DeviceMath {
    const val HIDDEN_MAC = "02:00:00:00:00:00"
    const val SILENCE_DB = -90.0

    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "Unknown"
        if (bytes < 1000) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1000 && unit < units.lastIndex) {
            value /= 1000
            unit++
        }
        val text = if (value >= 100) String.format(Locale.US, "%.0f", value) else String.format(Locale.US, "%.1f", value)
        return "$text ${units[unit]}"
    }

    fun percentUsed(total: Long, free: Long): Float =
        if (total <= 0) 0f else ((total - free).coerceIn(0, total).toDouble() / total).toFloat()

    fun formatKhz(khz: Long?): String = when {
        khz == null || khz <= 0 -> "Unknown"
        khz >= 1_000_000 -> String.format(Locale.US, "%.2f GHz", khz / 1_000_000.0)
        else -> "${(khz / 1000.0).roundToInt()} MHz"
    }

    fun parseKhz(text: String?): Long? = text?.trim()?.toLongOrNull()?.takeIf { it > 0 }

    fun screenInches(widthPx: Int, heightPx: Int, xdpi: Float, ydpi: Float): Double? {
        if (widthPx <= 0 || heightPx <= 0 || xdpi <= 0f || ydpi <= 0f) return null
        val w = widthPx / xdpi.toDouble()
        val h = heightPx / ydpi.toDouble()
        return sqrt(w * w + h * h)
    }

    fun formatInches(inches: Double?): String =
        inches?.let { String.format(Locale.US, "%.1f\"", it) } ?: "Unknown"

    fun densityBucket(dpi: Int): String = when {
        dpi <= 120 -> "ldpi"
        dpi <= 160 -> "mdpi"
        dpi <= 213 -> "tvdpi"
        dpi <= 240 -> "hdpi"
        dpi <= 320 -> "xhdpi"
        dpi <= 480 -> "xxhdpi"
        else -> "xxxhdpi"
    }

    fun formatSecurityPatch(raw: String?): String {
        val parts = raw?.trim()?.split("-") ?: return "Unknown"
        if (parts.size != 3) return raw.ifBlank { "Unknown" }
        val year = parts[0].toIntOrNull()
        val month = parts[1].toIntOrNull()
        val day = parts[2].toIntOrNull()
        if (year == null || month == null || day == null || month !in 1..12 || day !in 1..31) return raw
        return "$day ${months[month - 1]} $year"
    }

    fun formatUptime(ms: Long): String {
        val totalMinutes = (ms / 60_000).coerceAtLeast(0)
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes / 60) % 24
        val minutes = totalMinutes % 60
        return when {
            days > 0 -> "$days d $hours h $minutes m"
            hours > 0 -> "$hours h $minutes m"
            else -> "$minutes m"
        }
    }

    fun wifiBand(frequencyMhz: Int): String = when (frequencyMhz) {
        in 2400..2500 -> "2.4 GHz"
        in 4900..5899 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        else -> if (frequencyMhz > 0) "$frequencyMhz MHz" else "Unknown"
    }

    fun usableMac(mac: String?): String? {
        val m = mac?.trim()?.lowercase(Locale.US) ?: return null
        if (m.isEmpty() || m == HIDDEN_MAC || m == "00:00:00:00:00:00") return null
        return if (Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$").matches(m)) m.uppercase(Locale.US) else null
    }

    fun macFromBytes(bytes: ByteArray?): String? =
        if (bytes == null || bytes.size != 6) null
        else usableMac(bytes.joinToString(":") { String.format(Locale.US, "%02x", it.toInt() and 0xff) })

    fun isRandomisedMac(mac: String): Boolean {
        val first = mac.take(2).toIntOrNull(16) ?: return false
        return first and 0x02 != 0
    }

    fun cleanSsid(raw: String?): String? {
        val s = raw?.trim()?.removePrefix("\"")?.removeSuffix("\"") ?: return null
        return if (s.isEmpty() || s == "<unknown ssid>") null else s
    }

    fun rms(samples: ShortArray, count: Int = samples.size): Double {
        val n = count.coerceAtMost(samples.size)
        if (n <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until n) {
            val v = samples[i] / 32768.0
            sum += v * v
        }
        return sqrt(sum / n)
    }

    fun dbfs(rms: Double): Double =
        if (rms <= 0.0) SILENCE_DB else (20 * log10(rms)).coerceIn(SILENCE_DB, 0.0)

    fun meterFraction(db: Double): Float = ((db - SILENCE_DB) / -SILENCE_DB).toFloat().coerceIn(0f, 1f)

    fun tone(sampleRate: Int, frequencyHz: Double, durationMs: Int, amplitude: Double = 0.6, fadeMs: Int = 15): ShortArray {
        val count = (sampleRate.toLong() * durationMs / 1000).toInt().coerceAtLeast(0)
        val fade = (sampleRate.toLong() * fadeMs / 1000).toInt().coerceAtMost(count / 2)
        val out = ShortArray(count)
        val amp = amplitude.coerceIn(0.0, 1.0) * Short.MAX_VALUE
        for (i in 0 until count) {
            val envelope = when {
                fade > 0 && i < fade -> i.toDouble() / fade
                fade > 0 && i >= count - fade -> (count - 1 - i).toDouble() / fade
                else -> 1.0
            }
            out[i] = (sin(2 * PI * frequencyHz * i / sampleRate) * amp * envelope).roundToInt().toShort()
        }
        return out
    }

    fun stereo(mono: ShortArray, left: Boolean, right: Boolean): ShortArray {
        val out = ShortArray(mono.size * 2)
        for (i in mono.indices) {
            out[2 * i] = if (left) mono[i] else 0
            out[2 * i + 1] = if (right) mono[i] else 0
        }
        return out
    }

    fun gridCell(x: Float, y: Float, width: Int, height: Int, columns: Int, rows: Int): Int? {
        if (width <= 0 || height <= 0 || x < 0 || y < 0 || x >= width || y >= height) return null
        val c = (x / width * columns).toInt().coerceIn(0, columns - 1)
        val r = (y / height * rows).toInt().coerceIn(0, rows - 1)
        return r * columns + c
    }

    fun gridRows(width: Int, height: Int, columns: Int): Int =
        if (width <= 0 || height <= 0) columns else (columns * height.toDouble() / width).roundToInt().coerceAtLeast(1)

    fun sensorTypeName(stringType: String?, fallbackType: Int): String {
        val tail = stringType?.substringAfterLast('.')?.takeIf { it.isNotBlank() } ?: return "Type $fallbackType"
        return tail.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}
