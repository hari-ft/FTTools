package com.pdns.switcher.screentime.data

import android.content.Context
import androidx.core.content.edit

object BackgroundHealth {

    const val HOURLY_GRACE_MS = 3 * 60 * 60 * 1000L

    const val MIDNIGHT_GRACE_MS = 26 * 60 * 60 * 1000L

    private const val KEY_SINCE = "watching_since"
    private const val KEY_LAST_SAVE = "last_background_save"
    private const val KEY_LAST_MIDNIGHT = "last_midnight_cleanup"

    private fun prefs(context: Context) = context.getSharedPreferences("background_health", Context.MODE_PRIVATE)

    fun startWatching(context: Context) {
        val p = prefs(context)
        if (!p.contains(KEY_SINCE)) p.edit { putLong(KEY_SINCE, System.currentTimeMillis()) }
    }

    fun recordSave(context: Context, midnight: Boolean = false) {
        val now = System.currentTimeMillis()
        prefs(context).edit {
            putLong(KEY_LAST_SAVE, now)
            if (midnight) putLong(KEY_LAST_MIDNIGHT, now)
        }
    }

    fun watchingSince(context: Context): Long = prefs(context).getLong(KEY_SINCE, System.currentTimeMillis())

    fun lastSave(context: Context): Long? = prefs(context).getLong(KEY_LAST_SAVE, 0L).takeIf { it > 0 }

    fun lastMidnight(context: Context): Long? = prefs(context).getLong(KEY_LAST_MIDNIGHT, 0L).takeIf { it > 0 }
}
