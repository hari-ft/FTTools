package com.pdns.switcher.screentime.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.time.LocalDate
import java.time.ZoneId

class UsageCalculator(private val context: Context) {

    private val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    fun compute(from: LocalDate, nowMillis: Long = System.currentTimeMillis()): UsageResult {
        val zone = ZoneId.systemDefault()
        val rangeStart = from.atStartOfDay(zone).toInstant().toEpochMilli()

        val raw = usm.queryEvents(rangeStart - LOOKBACK_MS, nowMillis)
        val events = ArrayList<RawEvent>()
        val e = UsageEvents.Event()
        while (raw.hasNextEvent()) {
            raw.getNextEvent(e)
            if (e.eventType in UsageEngine.RELEVANT_TYPES) {
                events += RawEvent(e.timeStamp, e.eventType, e.packageName, e.className)
            }
        }
        return UsageEngine.compute(events, ignoredPackages(), rangeStart, nowMillis, zone)
    }

    private fun ignoredPackages(): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = context.packageManager
            .queryIntentActivities(home, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }
        return launchers.toSet() + setOf(context.packageName, "com.android.systemui", "android")
    }

    companion object {
        private const val LOOKBACK_MS = 6 * 60 * 60 * 1000L
    }
}
