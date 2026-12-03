package com.pdns.switcher.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pdns.switcher.StatusCard
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import com.pdns.switcher.screentime.data.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val GrantedColor = Color(0xFF2E9E5B)

@Composable
fun AppManagerScreen(resumeTick: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var sizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(AppFilter.User) }
    var sort by rememberSaveable { mutableStateOf(AppSort.Name) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val usageAccess = remember(resumeTick) { Permissions.hasUsageAccess(ctx) }

    LaunchedEffect(resumeTick) {
        apps = withContext(Dispatchers.IO) { runCatching { AppManager.installedApps(ctx) }.getOrDefault(emptyList()) }
    }

    LaunchedEffect(apps, usageAccess, sort) {
        val list = apps ?: return@LaunchedEffect
        if (!usageAccess) {
            sizes = emptyMap()
            if (sort == AppSort.Size) sort = AppSort.Name
            return@LaunchedEffect
        }
        if (sort == AppSort.Size || sizes.isNotEmpty()) {
            sizes = withContext(Dispatchers.IO) { AppManager.sizes(ctx, list.map { it.packageName }) }
        }
    }

    val pkg = selected
    if (pkg != null) {
        BackHandler { selected = null }
        AppDetailScreen(pkg, resumeTick, usageAccess, onBack = { selected = null })
        return
    }

    val shown = remember(apps, query, filter, sort, sizes) {
        apps?.let { AppManager.filterAndSort(it, query, filter, sort, sizes) }
    }

    ToolScaffold(title = Tool.AppManager.title, onBack = onBack, tool = Tool.AppManager) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search apps or package names") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Clear, contentDescription = "Clear search") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item(key = "choices") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) {
                        Dropdown("Show", AppFilter.entries, filter, { it.label }) { filter = it }
                    }
                    Box(Modifier.weight(1f)) {
                        val sorts = if (usageAccess) AppSort.entries else AppSort.entries - AppSort.Size
                        Dropdown("Sort by", sorts, sort, { it.label }) { sort = it }
                    }
                }
            }
            item(key = "count") {
                Text(
                    when {
                        shown == null -> "Loading apps…"
                        shown.size == 1 -> "1 app"
                        else -> "${shown.size} apps"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            if (shown == null) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            } else {
                items(shown, key = { it.packageName }) { app ->
                    AppRow(app, sizes[app.packageName]) { selected = app.packageName }
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppEntry, size: Long?, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.packageName, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(app.versionName.ifBlank { null }, size?.let(AppManager::formatBytes)).joinToString(" · ")
                        .ifBlank { app.packageName },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Chips(app)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Chips(app: AppEntry) {
    val chips = buildList {
        if (app.isDebuggable) add("Debug")
        if (app.isUpdatedSystem) add("Updated system app") else if (app.isSystem) add("System")
        if (!app.enabled) add("Disabled")
    }
    if (chips.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        chips.forEach { chip ->
            val (bg, fg) = when (chip) {
                "Debug" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                "Disabled" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
            }
            Surface(shape = RoundedCornerShape(8.dp), color = bg, contentColor = fg) {
                Text(chip, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
    }
}

@Composable
private fun AppIcon(pkg: String, size: Dp) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<Bitmap?>(AppManager.cachedIcon(pkg), pkg) {
        if (value == null) value = withContext(Dispatchers.IO) { AppManager.loadIcon(ctx, pkg, px) }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(remember(bmp) { bmp.asImageBitmap() }, contentDescription = null, modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.25f)))
    } else {
        Box(
            Modifier.size(size).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(size * 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Android, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Dropdown(label: String, options: List<T>, selected: T, optionLabel: (T) -> String, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = optionLabel(selected),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option), fontWeight = if (option == selected) FontWeight.SemiBold else FontWeight.Normal) },
                    trailingIcon = if (option == selected) {
                        { Icon(Icons.Rounded.Check, contentDescription = "Selected") }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        if (option != selected) onSelect(option)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

private fun launch(ctx: Context, intent: Intent?, pkg: String) {
    try {
        if (intent == null) throw ActivityNotFoundException()
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        try {
            ctx.startActivity(AppManager.appInfoIntent(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e2: ActivityNotFoundException) {
            Toast.makeText(ctx, "Couldn't open that screen", Toast.LENGTH_SHORT).show()
        }
    } catch (e: SecurityException) {
        Toast.makeText(ctx, "Couldn't open that screen", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun AppDetailScreen(pkg: String, resumeTick: Int, usageAccess: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var detail by remember(pkg) { mutableStateOf<AppDetail?>(null) }
    var missing by remember(pkg) { mutableStateOf(false) }

    LaunchedEffect(pkg, resumeTick, usageAccess) {
        val loaded = withContext(Dispatchers.IO) { AppManager.detail(ctx, pkg, usageAccess) }
        if (loaded == null) missing = true else detail = loaded
    }

    LaunchedEffect(missing) {
        if (missing) {
            Toast.makeText(ctx, "That app is no longer installed", Toast.LENGTH_SHORT).show()
            onBack()
        }
    }

    val d = detail
    ToolScaffold(title = d?.entry?.label ?: "App details", onBack = onBack) { padding ->
        if (d == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@ToolScaffold
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(
                PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 16.dp)
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeaderCard(d)
            ActionsCard(d)
            StatusCard(
                "Changing app settings",
                "Android doesn't let one app change another app's permissions, settings or clear its cache. " +
                    "The buttons open the system page where you change them.",
            )
            Section("About") {
                InfoRow("Package", d.entry.packageName, mono = true)
                InfoRow("Version", d.entry.versionName.ifBlank { "None" })
                InfoRow("Version code", d.versionCode.toString())
                InfoRow("Target SDK", d.targetSdk.toString())
                InfoRow("Min SDK", d.minSdk.toString())
                InfoRow("Installed", AppManager.formatDate(d.entry.firstInstall))
                InfoRow("Updated", AppManager.formatDate(d.entry.lastUpdate))
                InfoRow("Installed from", d.installSource)
                InfoRow("Debuggable", if (d.entry.isDebuggable) "Yes" else "No")
                InfoRow("APK size", AppManager.formatBytes(d.apkBytes))
                InfoRow("APK path", d.apkPath, mono = true, last = true)
            }
            Section("Storage") {
                val s = d.storage
                when {
                    !usageAccess -> {
                        Text("Allow usage access to see storage", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { launch(ctx, AppManager.usageAccessIntent(), ctx.packageName) }) { Text("Allow usage access") }
                    }
                    s == null -> Text("Storage couldn't be read for this app", style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        InfoRow("App", AppManager.formatBytes(s.appBytes))
                        InfoRow("Data", AppManager.formatBytes(s.dataBytes - s.cacheBytes))
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Cache", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(AppManager.formatBytes(s.cacheBytes), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = {
                                    Toast.makeText(ctx, "Tap Storage, then Clear cache", Toast.LENGTH_LONG).show()
                                    launch(ctx, AppManager.appInfoIntent(d.entry.packageName), d.entry.packageName)
                                },
                                enabled = s.cacheBytes > 0,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            ) { Text("Clear") }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        InfoRow("Total", AppManager.formatBytes(s.totalBytes), last = true)
                    }
                }
            }
            PermissionsCard(d.permissions)
        }
    }
}

@Composable
private fun HeaderCard(d: AppDetail) {
    Section(null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(d.entry.packageName, 56.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.entry.label, style = MaterialTheme.typography.titleLarge)
                Text(
                    d.entry.versionName.ifBlank { d.entry.packageName },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Chips(d.entry)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ActionsCard(d: AppDetail) {
    val ctx = LocalContext.current
    val pkg = d.entry.packageName
    Section("Actions") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("Open app", Icons.AutoMirrored.Rounded.OpenInNew, enabled = d.hasLaunchIntent, primary = true) {
                launch(ctx, AppManager.launchIntent(ctx, pkg), pkg)
            }
            ActionButton("App info", Icons.Rounded.Info) { launch(ctx, AppManager.appInfoIntent(pkg), pkg) }
            ActionButton("Notifications", Icons.Rounded.Notifications) { launch(ctx, AppManager.notificationsIntent(pkg), pkg) }
            if (Build.VERSION.SDK_INT >= 31) {
                ActionButton("Open by default", Icons.Rounded.Link) { launch(ctx, AppManager.openByDefaultIntent(pkg), pkg) }
            }
            ActionButton(if (d.entry.enabled) "Disable" else "Enable", Icons.Rounded.Block) {
                Toast.makeText(ctx, if (d.entry.enabled) "Tap Disable if your phone offers it" else "Tap Enable", Toast.LENGTH_LONG).show()
                launch(ctx, AppManager.appInfoIntent(pkg), pkg)
            }
            if (AppManager.canUninstall(d.entry)) {
                ActionButton(AppManager.uninstallLabel(d.entry), Icons.Rounded.Delete) { launch(ctx, AppManager.uninstallIntent(pkg), pkg) }
            }
        }
        Spacer(Modifier.height(12.dp))
        val command = if (d.entry.enabled) "adb shell pm disable-user --user 0 $pkg" else "adb shell pm enable $pkg"
        Text(
            if (d.entry.enabled) "Android lets apps be disabled only from the phone's own settings, and only some apps there. Any app can be disabled from a computer with:"
            else "This app is disabled. Enable it from its settings, or from a computer with:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(command, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        TextButton(onClick = {
            ctx.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("adb", command))
            Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
        }) { Text("Copy command") }
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, enabled: Boolean = true, primary: Boolean = false, onClick: () -> Unit) {
    val content: @Composable () -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
    if (primary) {
        Button(onClick = onClick, enabled = enabled) { content() }
    } else {
        FilledTonalButton(onClick = onClick, enabled = enabled) { content() }
    }
}

@Composable
private fun PermissionsCard(permissions: List<PermissionEntry>) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val granted = permissions.count { it.granted }
    Section("Permissions", if (permissions.isEmpty()) "None requested" else "$granted of ${permissions.size} granted · runtime permissions first") {
        val visible = if (showAll) permissions else permissions.take(20)
        visible.forEachIndexed { i, p ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                Icon(
                    if (p.granted) Icons.Rounded.CheckCircle else Icons.Rounded.RemoveCircleOutline,
                    contentDescription = null,
                    tint = if (p.granted) GrantedColor else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 2.dp).size(18.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        p.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        (if (p.granted) "Granted" else "Not granted") + if (p.dangerous) " · Runtime" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (p.granted) GrantedColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (permissions.size > 20) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showAll) "Show fewer" else "Show all ${permissions.size}")
            }
        }
    }
}

@Composable
private fun Section(title: String?, subtitle: String? = null, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, mono: Boolean = false, last: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (mono) FontFamily.Monospace else null,
            textAlign = TextAlign.End,
        )
    }
    if (!last) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}
