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
import com.pdns.switcher.qr.QrTool

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)
    private var sharedVideo by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dnsStore = DnsStore(this)
        val timeoutStore = TimeoutStore(this)
        sharedVideo = sharedVideoOf(intent)
        setContent {
            FtTheme {
                App(dnsStore, timeoutStore, resumeTick, sharedVideo, onSharedVideoUsed = { sharedVideo = null })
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
    }

    private fun sharedVideoOf(intent: Intent?): Uri? =
        intent?.takeIf { it.action == Intent.ACTION_SEND && it.type?.startsWith("video/") == true }
            ?.let { androidx.core.content.IntentCompat.getParcelableExtra(it, Intent.EXTRA_STREAM, Uri::class.java) }
}

private enum class Screen { Home, PrivateDns, DnsProviders, ScreenTimeout, VideoSplitter, Qr, StatusSaver }

@Composable
private fun App(
    dnsStore: DnsStore,
    timeoutStore: TimeoutStore,
    resumeTick: Int,
    sharedVideo: Uri?,
    onSharedVideoUsed: () -> Unit,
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
    var splitVideo by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(sharedVideo) { if (sharedVideo != null) screen = Screen.VideoSplitter }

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
                    timeoutMs?.let { ms -> timeoutOptions.firstOrNull { it.ms == ms }?.label ?: ScreenTimeout.label(ms) } ?: "Unknown"
                    ),
                Tool.QrScanner to "Scan and create QR codes",
                Tool.StatusSaver to "Save WhatsApp statuses",
                Tool.VideoSplitter to "Cut videos for status",
            ),
            onOpen = { tool ->
                screen = when (tool) {
                    Tool.PrivateDns -> Screen.PrivateDns
                    Tool.ScreenTimeout -> Screen.ScreenTimeout
                    Tool.QrScanner -> Screen.Qr
                    Tool.StatusSaver -> Screen.StatusSaver
                    Tool.VideoSplitter -> Screen.VideoSplitter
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
            onSelect = { ms ->
                toastIfDenied(ScreenTimeout.write(ctx, ms))
                refresh()
            },
            onAddCustom = { ms -> if (ms !in customTimeouts) updateCustomTimeouts(customTimeouts + ms) },
            onDeleteCustom = { ms -> updateCustomTimeouts(customTimeouts - ms) },
            onBack = { screen = Screen.Home },
        )
        Screen.Qr -> QrTool(onExit = { screen = Screen.Home })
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
