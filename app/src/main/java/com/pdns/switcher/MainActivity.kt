package com.pdns.switcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.pdns.switcher.apps.AppManagerScreen
import com.pdns.switcher.battery.BatteryHealthScreen
import com.pdns.switcher.callrec.CallRecordingsScreen
import com.pdns.switcher.device.DeviceInfoScreen
import com.pdns.switcher.storage.StorageCleanupScreen
import com.pdns.switcher.images.ImageResizeScreen
import com.pdns.switcher.notifications.NotificationHistoryScreen
import com.pdns.switcher.pdf.ImagesToPdfScreen
import com.pdns.switcher.qr.QrTool
import com.pdns.switcher.screentime.ScreenTimeTool

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)
    private var sharedVideo by mutableStateOf<Uri?>(null)
    private var sharedImages by mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dnsStore = DnsStore(this)
        val timeoutStore = TimeoutStore(this)
        sharedVideo = sharedVideoOf(intent)
        sharedImages = sharedImagesOf(intent)
        setContent {
            FtTheme {
                App(
                    dnsStore, timeoutStore, resumeTick, sharedVideo,
                    onSharedVideoUsed = { sharedVideo = null },
                    sharedImages = sharedImages,
                    onSharedImagesUsed = { sharedImages = emptyList() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedVideoOf(intent)?.let { sharedVideo = it }
        sharedImagesOf(intent).takeIf { it.isNotEmpty() }?.let { sharedImages = it }
    }

    private fun sharedImagesOf(intent: Intent?): List<Uri> {
        if (intent?.type?.startsWith("image/") != true) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            else -> emptyList()
        }
    }

    private fun sharedVideoOf(intent: Intent?): Uri? =
        intent?.takeIf { it.action == Intent.ACTION_SEND && it.type?.startsWith("video/") == true }
            ?.let { androidx.core.content.IntentCompat.getParcelableExtra(it, Intent.EXTRA_STREAM, Uri::class.java) }
}

private enum class Screen { Home, PrivateDns, DnsProviders, ScreenTimeout, VideoSplitter, Qr, StatusSaver, ScreenTime,
    NotificationHistory, WhatsAppChat, AppManager, BatteryHealth, ImageClean, ImagesToPdf,
    DeviceInfo, StorageCleanup, CallRecordings,
}

@Composable
private fun App(
    dnsStore: DnsStore,
    timeoutStore: TimeoutStore,
    resumeTick: Int,
    sharedVideo: Uri?,
    onSharedVideoUsed: () -> Unit,
    sharedImages: List<Uri>,
    onSharedImagesUsed: () -> Unit,
) {
    val ctx = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }

    var dnsEntries by remember { mutableStateOf(dnsStore.load()) }
    var dnsState by remember { mutableStateOf(PrivateDns.read(ctx)) }
    val timeoutOptions = remember { ScreenTimeout.phoneOptions(ctx).orEmpty() }
    var customTimeouts by remember { mutableStateOf(timeoutStore.loadCustom()) }
    var timeoutMs by remember { mutableStateOf(ScreenTimeout.read(ctx)) }
    var hasSecure by remember { mutableStateOf(Grants.hasSecureSettings(ctx)) }
    var canWriteSystem by remember { mutableStateOf(Grants.canWriteSystemSettings(ctx)) }

    fun refresh() {
        dnsState = PrivateDns.read(ctx)
        timeoutMs = ScreenTimeout.read(ctx)
        hasSecure = Grants.hasSecureSettings(ctx)
        canWriteSystem = Grants.canWriteSystemSettings(ctx)
    }
    LaunchedEffect(resumeTick) { refresh() }
    DisposableEffect(Unit) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refresh()
            }
        }
        val resolver = ctx.contentResolver
        resolver.registerContentObserver(android.provider.Settings.System.getUriFor(android.provider.Settings.System.SCREEN_OFF_TIMEOUT), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    var splitVideo by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(sharedVideo) { if (sharedVideo != null) screen = Screen.VideoSplitter }
    LaunchedEffect(sharedImages) { if (sharedImages.isNotEmpty()) screen = Screen.ImageClean }

    fun toastIfDenied(ok: Boolean) {
        if (!ok) Toast.makeText(ctx, "Permission missing - see the card at the top", Toast.LENGTH_LONG).show()
    }

    fun setDns(host: String?) {
        toastIfDenied(if (host == null) PrivateDns.disable(ctx) else PrivateDns.enable(ctx, host))
        refresh()
    }

    fun updateDnsEntries(list: List<DnsEntry>) {
        dnsEntries = list
        dnsStore.save(list)
    }

    fun updateCustomTimeouts(list: List<Int>) {
        customTimeouts = list
        timeoutStore.saveCustom(list)
    }

    if (screen != Screen.Home) {
        BackHandler {
            screen = if (screen == Screen.DnsProviders) Screen.PrivateDns else Screen.Home
        }
    }

    when (screen) {
        Screen.Home -> HomeScreen(
            hasSecure = hasSecure,
            summaries = mapOf(
                Tool.PrivateDns to privateDnsSummary(dnsState),
                Tool.ScreenTimeout to (
                    if (KeepAwake.isOn(ctx)) "Kept awake ${KeepAwake.statusLabel(ctx)}"
                    else timeoutMs?.let { ms -> timeoutOptions.firstOrNull { it.ms == ms }?.label ?: ScreenTimeout.label(ms) } ?: "Unknown"
                    ),
                Tool.QrScanner to "Scan and create QR codes",
                Tool.StatusSaver to "Save WhatsApp statuses",
                Tool.VideoSplitter to "Cut videos for status",
                Tool.ScreenTime to "App usage and history",
                Tool.NotificationHistory to "Keep every message, even deleted",
                Tool.WhatsAppChat to "Chat without saving the number",
                Tool.AppManager to "Apps, versions, storage, debug builds",
                Tool.BatteryHealth to "Health, temperature, charging",
                Tool.ImageClean to "Resize photos, remove location",
                Tool.ImagesToPdf to "Combine photos into a PDF",
                Tool.CallRecordings to "Recorded calls by contact, with a player",
                Tool.DeviceInfo to "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}",
                Tool.StorageCleanup to "Large files and duplicate photos",
            ),
            onOpen = { tool ->
                screen = when (tool) {
                    Tool.PrivateDns -> Screen.PrivateDns
                    Tool.ScreenTimeout -> Screen.ScreenTimeout
                    Tool.QrScanner -> Screen.Qr
                    Tool.StatusSaver -> Screen.StatusSaver
                    Tool.VideoSplitter -> Screen.VideoSplitter
                    Tool.ScreenTime -> Screen.ScreenTime
                    Tool.NotificationHistory -> Screen.NotificationHistory
                    Tool.WhatsAppChat -> Screen.WhatsAppChat
                    Tool.AppManager -> Screen.AppManager
                    Tool.BatteryHealth -> Screen.BatteryHealth
                    Tool.ImageClean -> Screen.ImageClean
                    Tool.ImagesToPdf -> Screen.ImagesToPdf
                    Tool.CallRecordings -> Screen.CallRecordings
                    Tool.DeviceInfo -> Screen.DeviceInfo
                    Tool.StorageCleanup -> Screen.StorageCleanup
                }
            },
        )
        Screen.PrivateDns -> PrivateDnsScreen(
            entries = dnsEntries,
            state = dnsState,
            hasPermission = hasSecure,
            onToggle = { e, on -> setDns(if (on) e.hostname else null) },
            onOpenSettings = { screen = Screen.DnsProviders },
            onBack = { screen = Screen.Home },
        )
        Screen.DnsProviders -> DnsProvidersScreen(
            entries = dnsEntries,
            activeHost = dnsState.activeHost,
            onBack = { screen = Screen.PrivateDns },
            onSave = { old, new ->
                updateDnsEntries(
                    if (old == null) dnsEntries + new else dnsEntries.map { if (it.id == old.id) new else it }
                )
                if (old != null && old.hostname == dnsState.activeHost && old.hostname != new.hostname) {
                    setDns(new.hostname)
                }
            },
            onDelete = { e ->
                updateDnsEntries(dnsEntries.filterNot { it.id == e.id })
                if (e.hostname == dnsState.activeHost) setDns(null)
            },
            onMove = { from, to ->
                updateDnsEntries(dnsEntries.toMutableList().apply { add(to, removeAt(from)) })
            },
        )
        Screen.ScreenTimeout -> ScreenTimeoutScreen(
            currentMs = timeoutMs,
            baseOptions = timeoutOptions,
            customMs = customTimeouts,
            canWrite = canWriteSystem,
            resumeTick = resumeTick,
            onKeepAwakeChanged = { refresh() },
            onSelect = { ms ->
                KeepAwake.forget(ctx)
                toastIfDenied(ScreenTimeout.write(ctx, ms))
                refresh()
            },
            onAddCustom = { ms -> if (ms !in customTimeouts) updateCustomTimeouts(customTimeouts + ms) },
            onDeleteCustom = { ms -> updateCustomTimeouts(customTimeouts - ms) },
            onBack = { screen = Screen.Home },
        )
        Screen.Qr -> QrTool(onExit = { screen = Screen.Home })
        Screen.ScreenTime -> ScreenTimeTool(resumeTick = resumeTick, onExit = { screen = Screen.Home })
        Screen.NotificationHistory -> NotificationHistoryScreen(resumeTick = resumeTick, onBack = { screen = Screen.Home })
        Screen.WhatsAppChat -> WhatsAppChatScreen(resumeTick = resumeTick, onBack = { screen = Screen.Home })
        Screen.AppManager -> AppManagerScreen(resumeTick = resumeTick, onBack = { screen = Screen.Home })
        Screen.BatteryHealth -> BatteryHealthScreen(onBack = { screen = Screen.Home })
        Screen.ImageClean -> ImageResizeScreen(
            sharedImages = sharedImages,
            onSharedImagesUsed = onSharedImagesUsed,
            onBack = { screen = Screen.Home },
        )
        Screen.ImagesToPdf -> ImagesToPdfScreen(onBack = { screen = Screen.Home })
        Screen.CallRecordings -> CallRecordingsScreen(resumeTick = resumeTick, onBack = { screen = Screen.Home })
        Screen.DeviceInfo -> DeviceInfoScreen(resumeTick = resumeTick, onBack = { screen = Screen.Home })
        Screen.StorageCleanup -> StorageCleanupScreen(resumeTick = resumeTick, onBack = { screen = Screen.Home })
        Screen.StatusSaver -> StatusSaverScreen(
            resumeTick = resumeTick,
            onSplit = { uri -> splitVideo = uri; screen = Screen.VideoSplitter },
            onBack = { screen = Screen.Home },
        )
        Screen.VideoSplitter -> VideoSplitterScreen(
            sharedVideo = sharedVideo ?: splitVideo,
            onSharedVideoUsed = { onSharedVideoUsed(); splitVideo = null },
            onBack = { screen = Screen.Home },
        )
    }
}
