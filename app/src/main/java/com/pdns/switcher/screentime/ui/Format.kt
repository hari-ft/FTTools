package com.pdns.switcher.screentime.ui

import android.icu.text.NumberFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

val IndianLocale: Locale = Locale("en", "IN")

fun indianPattern(pattern: String): DateTimeFormatter = DateTimeFormatter.ofPattern(pattern, IndianLocale)

private val CountFormat = NumberFormat.getIntegerInstance(IndianLocale)

fun formatCount(n: Number): String = synchronized(CountFormat) { CountFormat.format(n) }

private val HourFmt = indianPattern("h a")

fun hourLabel(hour: Int): String = LocalTime.of(hour, 0).format(HourFmt)

fun roundedPercents(values: List<Long>): List<Int> {
    val total = values.sum()
    if (total <= 0) return values.map { 0 }
    val exact = values.map { it * 100.0 / total }
    val result = exact.map { it.toInt() }.toMutableList()
    var left = 100 - result.sum()
    for (i in exact.indices.sortedByDescending { exact[it] - result[it] }) {
        if (left == 0) break
        result[i]++
        left--
    }
    return result
}

fun formatDuration(millis: Long): String {
    val totalMin = millis / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        m > 0 -> "${m}m"
        millis >= 1_000 -> "${millis / 1_000}s"
        else -> "0m"
    }
}

fun formatSessionDuration(millis: Long): String {
    val totalSec = millis / 1_000
    val h = totalSec / 3_600
    val m = (totalSec % 3_600) / 60
    val s = totalSec % 60
    return when {
        h > 0 -> if (m > 0) "${h}h ${m}m" else "${h}h"
        m > 0 -> if (s > 0) "${m}m ${s}s" else "${m}m"
        s > 0 -> "${s}s"
        else -> "<1s"
    }
}
