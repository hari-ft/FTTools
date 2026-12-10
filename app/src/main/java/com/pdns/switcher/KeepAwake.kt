package com.pdns.switcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class AwakeDuration(val label: String, val ms: Long?) {
    HalfHour("30 min", 1_800_000L),
    OneHour("1 hour", 3_600_000L),
    TwoHours("2 hours", 7_200_000L),
    NoLimit("No limit", null),
}

object KeepAwake {
    private const val PREFS = "keep_awake"
    private const val KEY_UNTIL = "until"
    private const val KEY_PREVIOUS = "previous_timeout"
    private const val KEY_SET_VALUE = "set_value"
    private const val KEY_DURATION = "duration"
    private const val NO_LIMIT_TIMEOUT = Int.MAX_VALUE
    private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.forLanguageTag("en-IN"))

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun duration(ctx: Context): AwakeDuration =
        AwakeDuration.entries.firstOrNull { it.name == prefs(ctx).getString(KEY_DURATION, null) } ?: AwakeDuration.OneHour

    fun setDuration(ctx: Context, duration: AwakeDuration) {
        prefs(ctx).edit().putString(KEY_DURATION, duration.name).apply()
        notifyChanged(ctx)
    }

    fun until(ctx: Context): Long = prefs(ctx).getLong(KEY_UNTIL, 0L)

    fun isOn(ctx: Context): Boolean = until(ctx) > System.currentTimeMillis()

    fun statusLabel(ctx: Context): String =
        if (until(ctx) == Long.MAX_VALUE) "until turned off"
        else "until " + Instant.ofEpochMilli(until(ctx)).atZone(ZoneId.systemDefault()).format(timeFormat).lowercase(Locale.ROOT)

    fun turnOn(ctx: Context): Boolean {
        if (!Grants.canWriteSystemSettings(ctx)) return false
        val p = prefs(ctx)
        val chosen = duration(ctx)
        val setValue = chosen.ms?.toInt() ?: NO_LIMIT_TIMEOUT
        val previous = if (p.contains(KEY_PREVIOUS)) p.getInt(KEY_PREVIOUS, 30_000) else ScreenTimeout.read(ctx) ?: 30_000
        if (!ScreenTimeout.write(ctx, setValue)) return false
        val until = chosen.ms?.let { System.currentTimeMillis() + it } ?: Long.MAX_VALUE
        p.edit().putLong(KEY_UNTIL, until).putInt(KEY_PREVIOUS, previous).putInt(KEY_SET_VALUE, setValue).apply()
        alarms(ctx).cancel(expiryIntent(ctx))
        if (chosen.ms != null) alarms(ctx).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, expiryIntent(ctx))
        notifyChanged(ctx)
        return true
    }

    fun turnOff(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains(KEY_PREVIOUS)) {
            val previous = p.getInt(KEY_PREVIOUS, 30_000)
            val setValue = p.getInt(KEY_SET_VALUE, -1)
            if (ScreenTimeout.read(ctx) == setValue) ScreenTimeout.write(ctx, previous)
        }
        forget(ctx)
    }

    fun forget(ctx: Context) {
        prefs(ctx).edit().remove(KEY_UNTIL).remove(KEY_PREVIOUS).remove(KEY_SET_VALUE).apply()
        alarms(ctx).cancel(expiryIntent(ctx))
        notifyChanged(ctx)
    }

    fun restoreIfExpired(ctx: Context) {
        if (prefs(ctx).contains(KEY_PREVIOUS) && !isOn(ctx)) turnOff(ctx)
    }

    fun toggle(ctx: Context): Boolean = if (isOn(ctx)) {
        turnOff(ctx)
        true
    } else {
        turnOn(ctx)
    }

    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    private fun notifyChanged(ctx: Context) {
        _changes.value += 1
        refreshTile(ctx)
    }

    private fun tileComponent(ctx: Context) = ComponentName(ctx, KeepAwakeTileService::class.java)

    fun isTileEnabled(ctx: Context): Boolean =
        when (ctx.packageManager.getComponentEnabledSetting(tileComponent(ctx))) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }

    fun setTileEnabled(ctx: Context, enabled: Boolean) {
        ctx.packageManager.setComponentEnabledSetting(
            tileComponent(ctx),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        if (enabled) {
            refreshTile(ctx)
            requestAddTile(ctx)
        }
    }

    fun refreshTile(ctx: Context) {
        if (!isTileEnabled(ctx)) return
        runCatching { TileService.requestListeningState(ctx, tileComponent(ctx)) }
    }

    fun requestAddTile(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!isTileEnabled(ctx)) return
        val bar = ctx.getSystemService(StatusBarManager::class.java) ?: return
        runCatching {
            bar.requestAddTileService(
                tileComponent(ctx),
                "Keep awake",
                Icon.createWithResource(ctx, R.drawable.ic_tile_keep_awake),
                ctx.mainExecutor,
            ) { }
        }
    }

    private fun alarms(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun expiryIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            0,
            Intent(ctx, KeepAwakeReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

class KeepAwakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        KeepAwake.turnOff(context)
    }
}

class KeepAwakeTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        KeepAwake.restoreIfExpired(this)
        update()
    }

    override fun onClick() {
        super.onClick()
        if (KeepAwake.toggle(this)) {
            update()
            return
        }
        Toast.makeText(this, "Allow FTTools to modify system settings first", Toast.LENGTH_LONG).show()
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(open)
        }
    }

    private fun update() {
        val tile = qsTile ?: return
        val on = KeepAwake.isOn(this)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Keep awake"
        tile.subtitle = if (on) KeepAwake.statusLabel(this).replaceFirstChar { it.uppercase() } else KeepAwake.duration(this).label
        runCatching { tile.updateTile() }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeepAwakeCard(resumeTick: Int, canWrite: Boolean, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(KeepAwake.isOn(ctx)) }
    var duration by remember { mutableStateOf(KeepAwake.duration(ctx)) }
    var tileOn by remember { mutableStateOf(KeepAwake.isTileEnabled(ctx)) }
    val changes by KeepAwake.changes.collectAsState()
    LaunchedEffect(resumeTick, changes) {
        KeepAwake.restoreIfExpired(ctx)
        on = KeepAwake.isOn(ctx)
        duration = KeepAwake.duration(ctx)
        tileOn = KeepAwake.isTileEnabled(ctx)
        onChanged()
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Tool.ScreenTimeout, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Keep awake", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (on) "On ${KeepAwake.statusLabel(ctx)}, then your timeout comes back" else "Keeps the screen on, then restores your timeout",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = on,
                    enabled = canWrite,
                    onCheckedChange = {
                        if (!KeepAwake.toggle(ctx)) {
                            Toast.makeText(ctx, "Permission missing - see the card at the top", Toast.LENGTH_LONG).show()
                        }
                        on = KeepAwake.isOn(ctx)
                        onChanged()
                    },
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AwakeDuration.entries.forEach { choice ->
                    FilterChip(
                        selected = duration == choice,
                        onClick = {
                            duration = choice
                            KeepAwake.setDuration(ctx, choice)
                            if (on) {
                                KeepAwake.turnOn(ctx)
                                on = KeepAwake.isOn(ctx)
                                onChanged()
                            }
                        },
                        label = { Text(choice.label) },
                    )
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Quick Settings tile", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (tileOn) "The tile uses the time chosen here" else "Tile removed. Keep awake still works from this card.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = tileOn,
                    onCheckedChange = { wanted ->
                        KeepAwake.setTileEnabled(ctx, wanted)
                        tileOn = KeepAwake.isTileEnabled(ctx)
                        if (wanted && tileOn && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            Toast.makeText(ctx, "Add \"Keep awake\" from the Quick Settings edit screen", Toast.LENGTH_LONG).show()
                        }
                    },
                )
            }
            if (tileOn) {
                Text(
                    "Swipe down twice, tap the pencil and drag \"Keep awake\" into your tiles.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(onClick = { KeepAwake.requestAddTile(ctx) }) { Text("Add tile to Quick Settings") }
                }
            }
        }
    }
}
