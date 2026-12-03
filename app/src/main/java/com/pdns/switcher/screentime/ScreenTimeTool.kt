package com.pdns.switcher.screentime

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdns.switcher.screentime.data.AppLog
import com.pdns.switcher.screentime.data.AppPermissions
import com.pdns.switcher.screentime.data.PermissionId
import com.pdns.switcher.screentime.data.PermissionState
import com.pdns.switcher.screentime.data.PermissionStatus
import com.pdns.switcher.screentime.data.Permissions
import com.pdns.switcher.screentime.ui.AppDetailScreen
import com.pdns.switcher.screentime.ui.DateRangeDialog
import com.pdns.switcher.screentime.ui.LogScreen
import com.pdns.switcher.screentime.ui.PermissionScreen
import com.pdns.switcher.screentime.ui.PermissionsScreen
import com.pdns.switcher.screentime.ui.ReportRange
import com.pdns.switcher.screentime.ui.ReportScreen
import com.pdns.switcher.screentime.ui.SettingsScreen
import com.pdns.switcher.screentime.ui.TodayScreen
import com.pdns.switcher.screentime.ui.UsageViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val LIVE_REFRESH_MS = 30_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenTimeTool(resumeTick: Int, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val vm: UsageViewModel = viewModel()
    var hasAccess by remember { mutableStateOf(Permissions.hasUsageAccess(ctx)) }
    var permissions by remember { mutableStateOf(emptyList<PermissionStatus>()) }

    LaunchedEffect(resumeTick) {
        hasAccess = Permissions.hasUsageAccess(ctx)
        val previous = permissions
        permissions = AppPermissions.check(ctx)
        logPermissionChanges(previous, permissions)
    }

    val back: @Composable () -> Unit = {
        IconButton(onClick = onExit) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
    }

    if (!hasAccess) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text("Screen time") },
                    navigationIcon = back,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { padding ->
            Box(Modifier.padding(padding)) { PermissionScreen { openPermission(ctx, PermissionId.USAGE_ACCESS) } }
        }
        return
    }

    val today by vm.today.collectAsStateWithLifecycle()
    val report by vm.report.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    var confirmClearLog by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var pickingDates by rememberSaveable { mutableStateOf(false) }
    var showingPermissionsList by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refresh()
                delay(LIVE_REFRESH_MS)
            }
        }
    }

    val showingDetail = tab == 1 && detail != null
    val showingLog = tab == 2 && log != null
    val showingPermissions = tab == 2 && !showingLog && showingPermissionsList
    BackHandler(enabled = showingDetail) { vm.closeApp() }
    BackHandler(enabled = showingLog) { vm.closeLog() }
    BackHandler(enabled = showingPermissions) { showingPermissionsList = false }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            showingDetail -> detail?.app?.label ?: ""
                            showingLog -> "App log"
                            showingPermissions -> "Permissions"
                            tab == 0 -> "Screen time"
                            tab == 2 -> "Settings"
                            else -> "Usage report"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (showingDetail || showingLog || showingPermissions) {
                        IconButton(onClick = {
                            when {
                                showingLog -> vm.closeLog()
                                showingPermissions -> showingPermissionsList = false
                                else -> vm.closeApp()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                        }
                    } else {
                        back()
                    }
                },
                actions = {
                    if (showingLog) {
                        val day = log?.day
                        IconButton(onClick = { day?.let { shareLog(ctx, it) } }, enabled = day != null) {
                            Icon(Icons.Rounded.Share, "Share log")
                        }
                        IconButton(onClick = { confirmClearLog = true }, enabled = log?.days?.isNotEmpty() == true) {
                            Icon(Icons.Rounded.Delete, "Clear logs")
                        }
                        IconButton(onClick = { vm.openLog(day) }) { Icon(Icons.Rounded.Refresh, "Reload log") }
                    } else {
                        IconButton(onClick = { scope.launch { vm.refresh() } }) { Icon(Icons.Rounded.Refresh, "Refresh") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Rounded.Today, null) },
                    label = { Text("Today") },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { if (tab == 1) vm.closeApp() else tab = 1 },
                    icon = { Icon(Icons.Rounded.BarChart, null) },
                    label = { Text("Report") },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = {
                        if (tab == 2) {
                            vm.closeLog()
                            showingPermissionsList = false
                        } else {
                            tab = 2
                        }
                    },
                    icon = { Icon(Icons.Rounded.Settings, null) },
                    label = { Text("Settings") },
                )
            }
        },
    ) { padding ->
        val current = detail
        val logState = log
        when {
            tab == 2 && logState != null -> LogScreen(logState, padding, onDay = vm::openLog)
            showingPermissions -> PermissionsScreen(permissions, padding) { openPermission(ctx, it) }
            tab == 2 -> SettingsScreen(
                settings, padding, versionName(ctx), permissions,
                onRetention = vm::setRetention,
                onMinDaily = vm::setMinDaily,
                onLogLevel = vm::setLogLevel,
                onLogRetention = vm::setLogRetention,
                onViewLog = { vm.openLog() },
                onOpenPermissions = { showingPermissionsList = true },
            )
            tab == 0 -> TodayScreen(
                today, padding,
                missingPermissions = permissions.count { it.state == PermissionState.NOT_ALLOWED },
                onFixPermissions = {
                    tab = 2
                    showingPermissionsList = true
                },
                onAppClick = { pkg ->
                    vm.setRange(ReportRange.TODAY)
                    vm.openApp(pkg)
                    tab = 1
                },
            )
            current != null -> AppDetailScreen(
                current, padding, vm::setRange,
                onCustom = { pickingDates = true },
                onShiftMonth = vm::shiftCalendar,
                onDayClick = { day -> vm.setCustomRange(day, day) },
            )
            else -> ReportScreen(report, padding, vm::setRange, { pickingDates = true }, vm::openApp)
        }
    }

    if (confirmClearLog) {
        AlertDialog(
            onDismissRequest = { confirmClearLog = false },
            title = { Text("Clear all logs?") },
            text = { Text("Every saved log file will be deleted. Usage history is not affected.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearLog = false
                    vm.clearLogs()
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClearLog = false }) { Text("Cancel") } },
        )
    }

    if (pickingDates) {
        val shown = detail ?: report
        DateRangeDialog(
            initialFrom = shown.from,
            initialTo = shown.to,
            earliest = shown.earliest,
            onDismiss = { pickingDates = false },
            onConfirm = { from, to ->
                pickingDates = false
                vm.setCustomRange(from, to)
            },
        )
    }
}

private fun versionName(ctx: Context): String =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty() }.getOrDefault("")

private fun logPermissionChanges(before: List<PermissionStatus>, after: List<PermissionStatus>) {
    if (before.isEmpty()) {
        AppLog.d("Permissions", after.joinToString { "${it.title}: ${it.stateLabel ?: it.state}" })
        after.filter { it.state == PermissionState.NOT_ALLOWED }
            .forEach { AppLog.w("Permissions", "${it.title} is not allowed") }
        return
    }
    val old = before.associateBy { it.id }
    after.forEach { p ->
        val was = old[p.id]?.state
        if (was != null && was != p.state) AppLog.i("Permissions", "${p.title}: $was -> ${p.state}")
    }
}

private fun shareLog(ctx: Context, day: LocalDate) {
    val file = AppLog.file(day) ?: return
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
    val label = day.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("en-IN")))
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "FTTools screen time log, $label")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    AppLog.i("Log", "Sharing log for $label")
    ctx.startActivity(Intent.createChooser(send, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun openPermission(ctx: Context, id: PermissionId) {
    for (intent in AppPermissions.settingsIntents(ctx, id)) {
        try {
            ctx.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            AppLog.d("Permissions", "No screen for ${intent.action}; trying the next one")
        } catch (e: SecurityException) {
            AppLog.w("Permissions", "Screen ${intent.action} is protected; trying the next one", e)
        }
    }
}
