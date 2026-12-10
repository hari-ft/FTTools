package com.pdns.switcher.notifications

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pdns.switcher.StatusCard
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface ClearRequest {
    data object All : ClearRequest
    data class App(val packageName: String, val label: String) : ClearRequest
}

private sealed interface SearchHit {
    val time: Long

    data class Message(val entity: MessageEntity) : SearchHit {
        override val time: Long get() = entity.timestamp
    }

    data class Plain(val entity: NotificationEntity) : SearchHit {
        override val time: Long get() = entity.postedAt
    }
}

private sealed interface ChatRow {
    data class Day(val label: String, val first: Long) : ChatRow
    data class Message(val entity: MessageEntity) : ChatRow
}

@Composable
fun NotificationHistoryScreen(resumeTick: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { NotificationHistoryStore.dao(ctx) }
    var hasAccess by remember { mutableStateOf(NotificationHistoryStore.hasAccess(ctx)) }
    var openPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var openConversation by rememberSaveable { mutableStateOf<String?>(null) }
    var openOther by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showApps by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var clearRequest by remember { mutableStateOf<ClearRequest?>(null) }
    var retentionDialog by remember { mutableStateOf(false) }
    var recorded by remember { mutableStateOf(NotificationHistoryStore.recorded(ctx)) }
    var retention by remember { mutableStateOf(NotificationHistoryStore.retention(ctx)) }
    var enabled by remember { mutableStateOf(NotificationHistoryStore.isEnabled(ctx)) }
    var turnOffDialog by remember { mutableStateOf(false) }

    LaunchedEffect(resumeTick) {
        hasAccess = NotificationHistoryStore.hasAccess(ctx)
        recorded = NotificationHistoryStore.recorded(ctx)
        enabled = NotificationHistoryStore.isEnabled(ctx)
    }

    val history by remember { dao.appSummaries() }.collectAsState(initial = null)
    val listedApps = remember(history, recorded) {
        history?.let { summaries ->
            val known = summaries.map { it.packageName }.toSet()
            val waiting = (recorded - known).map { AppSummary(it, appLabelOf(ctx, it), 0, 0L) }
            (summaries + waiting).sortedWith(
                compareBy<AppSummary> { AppChoices.suggestionRank(it.packageName) }
                    .thenBy { if (it.count == 0) 1 else 0 }
                    .thenByDescending { it.latest }
                    .thenBy { it.appLabel.lowercase() },
            )
        }
    }
    val openLabel = openPackage?.let { pkg -> listedApps?.firstOrNull { it.packageName == pkg }?.appLabel ?: appLabelOf(ctx, pkg) }

    fun stepBack() {
        when {
            openConversation != null -> openConversation = null
            openOther -> openOther = false
            openPackage != null -> openPackage = null
            showApps -> showApps = false
            showSettings -> showSettings = false
            query.isNotEmpty() -> query = ""
            else -> onBack()
        }
    }

    fun setRecorded(packageName: String, record: Boolean) {
        NotificationHistoryStore.setRecorded(ctx, packageName, record)
        recorded = NotificationHistoryStore.recorded(ctx)
    }

    fun turnOn() {
        NotificationHistoryStore.setEnabled(ctx, true)
        enabled = true
        Toast.makeText(ctx, "Notification history is on", Toast.LENGTH_SHORT).show()
    }

    fun turnOff(clear: Boolean) {
        turnOffDialog = false
        NotificationHistoryStore.setEnabled(ctx, false)
        enabled = false
        scope.launch {
            if (clear) {
                withContext(Dispatchers.IO) { runCatching { NotificationHistoryStore.clearAll(ctx) } }
                openConversation = null
                openOther = false
                openPackage = null
            }
            Toast.makeText(ctx, if (clear) "Turned off and cleared" else "Notification history is off", Toast.LENGTH_SHORT).show()
        }
    }

    fun setEnabledFromSwitch(on: Boolean) {
        if (on) turnOn() else turnOffDialog = true
    }

    fun pickRetention(option: Retention) {
        retentionDialog = false
        if (option == retention) return
        NotificationHistoryStore.setRetention(ctx, option)
        retention = option
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { NotificationHistoryStore.pruneNow(ctx) } }
            Toast.makeText(ctx, "Keeping history for ${option.label.lowercase()}", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(
        enabled = openConversation != null || openOther || openPackage != null || showApps || showSettings || query.isNotEmpty(),
    ) { stepBack() }

    val title = when {
        openConversation != null -> openConversation!!
        openOther -> "Other notifications"
        openPackage != null -> openLabel ?: Tool.NotificationHistory.title
        showApps -> "Apps to record"
        showSettings -> "History settings"
        else -> Tool.NotificationHistory.title
    }
    val atTop = openConversation == null && !openOther && openPackage == null && !showSettings && !showApps

    ToolScaffold(
        title = title,
        onBack = { stepBack() },
        tool = Tool.NotificationHistory.takeIf { atTop },
        actions = {
            if (openConversation == null && !openOther && !showSettings && !showApps) {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More options") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    val pkg = openPackage
                    if (pkg == null) {
                        DropdownMenuItem(
                            text = { Text(if (enabled) "Turn history off" else "Turn history on") },
                            onClick = { menuOpen = false; setEnabledFromSwitch(!enabled) },
                        )
                        DropdownMenuItem(text = { Text("Apps to record") }, onClick = { menuOpen = false; showApps = true })
                        DropdownMenuItem(text = { Text("Keep history: ${retention.label}") }, onClick = { menuOpen = false; retentionDialog = true })
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; showSettings = true })
                        DropdownMenuItem(text = { Text("Clear all history") }, onClick = { menuOpen = false; clearRequest = ClearRequest.All })
                    } else {
                        val label = openLabel ?: pkg
                        val isRecorded = pkg in recorded
                        DropdownMenuItem(
                            text = { Text(if (isRecorded) "Stop recording this app" else "Record this app") },
                            onClick = {
                                menuOpen = false
                                setRecorded(pkg, !isRecorded)
                                Toast.makeText(ctx, if (isRecorded) "Won't record $label" else "Recording $label", Toast.LENGTH_SHORT).show()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Clear this app's history") },
                            onClick = { menuOpen = false; clearRequest = ClearRequest.App(pkg, label) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val pkg = openPackage
            val conversation = openConversation
            when {
                pkg != null && conversation != null -> ChatPane(dao, pkg, conversation)
                pkg != null && openOther -> PlainPane(dao, pkg, isRecorded = enabled && pkg in recorded)
                pkg != null -> AppPane(
                    dao = dao,
                    packageName = pkg,
                    isRecorded = enabled && pkg in recorded,
                    onConversation = { openConversation = it },
                    onOther = { openOther = true },
                )
                showApps -> AppsPane(
                    historyApps = history.orEmpty(),
                    recorded = recorded,
                    onToggle = ::setRecorded,
                )
                showSettings -> SettingsPane(
                    enabled = enabled,
                    onEnabled = ::setEnabledFromSwitch,
                    recordedCount = recorded.size,
                    retention = retention,
                    hasAccess = hasAccess,
                    onRetention = { retentionDialog = true },
                    onApps = { showApps = true },
                    onOpenAccess = { openAccessSettings(ctx) },
                    onClearAll = { clearRequest = ClearRequest.All },
                )
                else -> MainPane(
                    dao = dao,
                    apps = listedApps,
                    recorded = recorded,
                    retention = retention,
                    hasAccess = hasAccess,
                    enabled = enabled,
                    onTurnOn = ::turnOn,
                    query = query,
                    onQuery = { query = it },
                    onOpenAccess = { openAccessSettings(ctx) },
                    onChooseApps = { showApps = true },
                    onRetention = { retentionDialog = true },
                    onApp = { openPackage = it },
                    onMessage = { openPackage = it.packageName; openConversation = it.conversation },
                )
            }
        }
    }

    if (turnOffDialog) {
        TurnOffDialog(onConfirm = ::turnOff, onDismiss = { turnOffDialog = false })
    }

    if (retentionDialog) {
        RetentionDialog(current = retention, onPick = ::pickRetention, onDismiss = { retentionDialog = false })
    }

    clearRequest?.let { request ->
        val text = when (request) {
            ClearRequest.All -> "Delete every recorded notification, message and saved image? This can't be undone."
            is ClearRequest.App -> "Delete everything recorded from ${request.label}, including saved images? This can't be undone."
        }
        AlertDialog(
            onDismissRequest = { clearRequest = null },
            title = { Text(if (request is ClearRequest.App) "Clear ${request.label}?" else "Clear all history?") },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = {
                    clearRequest = null
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            when (request) {
                                ClearRequest.All -> NotificationHistoryStore.clearAll(ctx)
                                is ClearRequest.App -> NotificationHistoryStore.clearApp(ctx, request.packageName)
                            }
                        }
                        if (request is ClearRequest.App) {
                            openConversation = null
                            openOther = false
                            openPackage = null
                        }
                        Toast.makeText(ctx, "History cleared", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Clear", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { clearRequest = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MainPane(
    dao: NotificationHistoryDao,
    apps: List<AppSummary>?,
    recorded: Set<String>,
    retention: Retention,
    hasAccess: Boolean,
    enabled: Boolean,
    onTurnOn: () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onOpenAccess: () -> Unit,
    onChooseApps: () -> Unit,
    onRetention: () -> Unit,
    onApp: (String) -> Unit,
    onMessage: (MessageEntity) -> Unit,
) {
    val trimmed = query.trim()
    var viewing by remember { mutableStateOf<MediaView?>(null) }
    val hits by remember(trimmed) {
        val pattern = NotificationHistoryStore.searchPattern(trimmed)
        combine(dao.searchMessages(pattern), dao.searchNotifications(pattern)) { messages, notifications ->
            (messages.map { SearchHit.Message(it) } + notifications.map { SearchHit.Plain(it) }).sortedByDescending { it.time }
        }
    }.collectAsState(initial = null)
    val recordedLabels = apps.orEmpty().filter { it.packageName in recorded }.map { it.appLabel }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (!enabled) {
            item { HistoryOffCard(onTurnOn) }
        } else {
            if (!hasAccess) item { AccessCard(onOpenAccess) }
            if (recorded.isEmpty()) item { ChooseAppsCard(onChooseApps) }
            item { OverviewCard(recordedLabels, recorded.size, retention, onChooseApps, onRetention) }
        }
        if (apps == null) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@LazyColumn
        }
        val hasHistory = apps.any { it.count > 0 }
        if (!hasHistory && trimmed.isEmpty()) {
            if (recorded.isNotEmpty() && enabled) {
                if (hasAccess) {
                    item {
                        StatusCard(
                            "Nothing recorded yet",
                            "New notifications from the apps you chose are saved here as they arrive. Only notifications received from now on are recorded.",
                        )
                    }
                }
                items(apps, key = { it.packageName }) { app -> AppRow(app, recording = enabled && app.packageName in recorded) { onApp(app.packageName) } }
                item { VivoHint() }
            }
            return@LazyColumn
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Search messages and notifications") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Clear, contentDescription = "Clear search") }
                    }
                },
            )
        }
        if (trimmed.isEmpty()) {
            items(apps, key = { it.packageName }) { app -> AppRow(app, recording = enabled && app.packageName in recorded) { onApp(app.packageName) } }
        } else {
            val results = hits
            when {
                results == null -> Unit
                results.isEmpty() -> item { StatusCard("No matches", "Nothing recorded contains \"$trimmed\".") }
                else -> items(results, key = { hit ->
                    when (hit) {
                        is SearchHit.Message -> "m${hit.entity.id}"
                        is SearchHit.Plain -> "n${hit.entity.id}"
                    }
                }) { hit ->
                    when (hit) {
                        is SearchHit.Message -> SearchMessageRow(hit.entity) { onMessage(hit.entity) }
                        is SearchHit.Plain -> NotificationCard(
                            hit.entity,
                            showApp = true,
                            onClick = { onApp(hit.entity.packageName) },
                            onImage = { viewing = it },
                        )
                    }
                }
            }
        }
    }
    viewing?.let { ImageViewer(it) { viewing = null } }
}

@Composable
private fun HistoryOffCard(onTurnOn: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.NotificationsOff, contentDescription = null)
                Text("Notification history is off", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text("Nothing is being recorded, from any app. Your chosen apps and settings are kept for when you turn it back on.")
            MasterSwitchRow(enabled = false, onEnabled = { if (it) onTurnOn() })
        }
    }
}

@Composable
private fun MasterSwitchRow(enabled: Boolean, onEnabled: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = enabled, role = Role.Switch, onValueChange = onEnabled)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Record notifications", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = null)
    }
}

@Composable
private fun TurnOffDialog(onConfirm: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var clear by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn off notification history?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nothing new is recorded from any app until you turn it back on. Your chosen apps and settings are kept.")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = clear, role = Role.Checkbox, onValueChange = { clear = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = clear, onCheckedChange = null)
                    Text("Also delete everything already saved", modifier = Modifier.padding(start = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(clear) }) {
                Text(
                    if (clear) "Turn off and delete" else "Turn off",
                    color = if (clear) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AccessCard(onOpenAccess: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Allow notification access", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "FTTools keeps a copy of the notifications from the apps you choose, including the full text and sender of " +
                    "WhatsApp messages. You can read them later, even ones the sender deleted for everyone.",
            )
            Text(
                "Everything stays on this phone. Turn on FTTools on the next screen and tap Allow.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "On vivo phones, also allow Auto-start for FTTools in i Manager so recording keeps running.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onOpenAccess) { Text("Open notification access") }
        }
    }
}

@Composable
private fun ChooseAppsCard(onChooseApps: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Choose apps to record", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("No app is recorded until you turn it on. Pick only the apps you want, for example WhatsApp.")
            Button(onClick = onChooseApps) { Text("Choose apps") }
        }
    }
}

@Composable
private fun OverviewCard(
    recordedLabels: List<String>,
    recordedCount: Int,
    retention: Retention,
    onApps: () -> Unit,
    onRetention: () -> Unit,
) {
    val names = when {
        recordedCount == 0 -> "No apps yet"
        recordedLabels.isEmpty() -> "$recordedCount ${if (recordedCount == 1) "app" else "apps"}"
        recordedLabels.size <= 3 -> recordedLabels.joinToString(", ")
        else -> recordedLabels.take(3).joinToString(", ") + " and ${recordedLabels.size - 3} more"
    }
    Card(Modifier.fillMaxWidth()) {
        Column {
            OverviewRow(Icons.Rounded.Apps, "Recording", names, onApps)
            HorizontalDivider()
            OverviewRow(Icons.Rounded.History, "Keep history", retention.label, onRetention)
        }
    }
}

@Composable
private fun OverviewRow(icon: ImageVector, label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VivoHint() {
    StatusCard(
        "Keep it running",
        "On vivo and some other phones, allow Auto-start for FTTools and don't restrict its battery use, or Android may stop recording.",
    )
}

@Composable
private fun AppPane(
    dao: NotificationHistoryDao,
    packageName: String,
    isRecorded: Boolean,
    onConversation: (String) -> Unit,
    onOther: () -> Unit,
) {
    val conversations by remember(packageName) { dao.conversations(packageName) }.collectAsState(initial = null)
    val notifications by remember(packageName) { dao.notifications(packageName) }.collectAsState(initial = null)
    val chats = conversations
    val plain = notifications
    if (chats == null || plain == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (chats.isEmpty()) {
        PlainList(plain, isRecorded)
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (!isRecorded) item { Box(Modifier.padding(8.dp)) { NotRecordingCard() } }
        items(chats, key = { "c:${it.conversation}" }) { chat -> ConversationRow(chat) { onConversation(chat.conversation) } }
        if (plain.isNotEmpty()) {
            item(key = "other") {
                Column {
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    OtherNotificationsRow(plain.size, plain.first().postedAt, onOther)
                }
            }
        }
    }
}

@Composable
private fun NotRecordingCard() {
    StatusCard("Not recording", "New notifications from this app aren't saved. Turn it on from the menu or in Apps to record.")
}

@Composable
private fun PlainPane(dao: NotificationHistoryDao, packageName: String, isRecorded: Boolean) {
    val notifications by remember(packageName) { dao.notifications(packageName) }.collectAsState(initial = null)
    val plain = notifications
    if (plain == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    PlainList(plain, isRecorded)
}

@Composable
private fun PlainList(plain: List<NotificationEntity>, isRecorded: Boolean) {
    var viewing by remember { mutableStateOf<MediaView?>(null) }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (!isRecorded) item { NotRecordingCard() }
        if (plain.isEmpty()) {
            item { StatusCard("No history", "Nothing recorded from this app.") }
        } else {
            item { HintText("Newest first. Long-press to copy the text, tap a picture to open it.") }
            items(plain, key = { "n:${it.id}" }) { NotificationCard(it, showApp = false, onClick = null, onImage = { media -> viewing = media }) }
        }
    }
    viewing?.let { ImageViewer(it) { viewing = null } }
}

@Composable
private fun ChatPane(dao: NotificationHistoryDao, packageName: String, conversation: String) {
    val ctx = LocalContext.current
    var viewing by remember { mutableStateOf<MediaView?>(null) }
    val messages by remember(packageName, conversation) { dao.messages(packageName, conversation) }.collectAsState(initial = null)
    val list = messages
    if (list == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val isGroup = list.any { it.isGroup }
    val rows = remember(list) {
        val now = System.currentTimeMillis()
        buildList {
            var lastDay: String? = null
            list.forEach { message ->
                val day = HistoryTime.day(message.timestamp)
                if (day != lastDay) add(ChatRow.Day(HistoryTime.dayLabel(message.timestamp, now), message.timestamp))
                lastDay = day
                add(ChatRow.Message(message))
            }
        }
    }
    val state = rememberLazyListState()
    LaunchedEffect(rows.size) { if (rows.isNotEmpty()) state.scrollToItem(rows.size) }
    LazyColumn(
        state = state,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { HintText("Long-press a message to copy it, tap a picture to open it.") }
        if (list.isEmpty()) item { StatusCard("No messages", "Nothing recorded in this chat.") }
        items(rows, key = { row ->
            when (row) {
                is ChatRow.Message -> "m:${row.entity.id}"
                is ChatRow.Day -> "d:${row.first}"
            }
        }) { row ->
            when (row) {
                is ChatRow.Message -> MessageBubble(
                    row.entity,
                    showSender = isGroup,
                    onCopy = { copyText(ctx, row.entity.text) },
                    onImage = { viewing = it },
                )
                is ChatRow.Day -> DaySeparator(row.label)
            }
        }
    }
    viewing?.let { ImageViewer(it) { viewing = null } }
}

@Composable
private fun AppsPane(historyApps: List<AppSummary>, recorded: Set<String>, onToggle: (String, Boolean) -> Unit) {
    val ctx = LocalContext.current
    var search by rememberSaveable { mutableStateOf("") }
    val installed by produceState<List<AppChoice>?>(null) {
        value = withContext(Dispatchers.IO) { launcherApps(ctx) }
    }
    val launcher = installed
    val choices = remember(launcher, historyApps, recorded) {
        if (launcher == null) {
            null
        } else {
            val known = launcher.map { it.packageName }.toSet()
            val fromHistory = historyApps.filter { it.packageName !in known }.map { AppChoice(it.packageName, it.appLabel) }
            val seen = known + fromHistory.map { it.packageName }
            val leftover = recorded.filter { it !in seen }.map { AppChoice(it, appLabelOf(ctx, it)) }
            launcher + fromHistory + leftover
        }
    }
    val arranged = remember(choices, recorded, search) { choices?.let { AppChoices.arrange(it, recorded, search) } }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text(
                "Only the apps turned on here are recorded. Everything else is ignored as soon as it arrives. " +
                    "Turning an app off keeps what's already saved until you clear it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
            )
        }
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                singleLine = true,
                placeholder = { Text("Search apps") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) { Icon(Icons.Rounded.Clear, contentDescription = "Clear search") }
                    }
                },
            )
        }
        if (arranged == null) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@LazyColumn
        }
        if (arranged.isEmpty()) {
            item { StatusCard("No apps", if (search.isBlank()) "No apps found." else "No app matches \"${search.trim()}\".") }
            return@LazyColumn
        }
        val on = arranged.filter { it.packageName in recorded }
        val off = arranged.filter { it.packageName !in recorded }
        if (on.isNotEmpty()) {
            item(key = "h:on") { SectionLabel("Recording (${on.size})") }
            items(on, key = { "a:${it.packageName}" }) { app -> AppSwitchRow(app, checked = true, suggested = false, onToggle) }
        }
        if (off.isNotEmpty()) {
            item(key = "h:off") { SectionLabel("Not recording") }
            items(off, key = { "a:${it.packageName}" }) { app ->
                AppSwitchRow(app, checked = false, suggested = app.packageName in AppChoices.whatsApp, onToggle)
            }
        }
    }
}

@Composable
private fun AppSwitchRow(app: AppChoice, checked: Boolean, suggested: Boolean, onToggle: (String, Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onToggle(app.packageName, !checked) }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(app.packageName, 36.dp)
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (suggested) {
                Text("Suggested", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        Switch(checked = checked, onCheckedChange = { onToggle(app.packageName, it) })
    }
}

@Composable
private fun SettingsPane(
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
    recordedCount: Int,
    retention: Retention,
    hasAccess: Boolean,
    onRetention: () -> Unit,
    onApps: () -> Unit,
    onOpenAccess: () -> Unit,
    onClearAll: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Notification history", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (enabled) {
                            "On. Notifications from the apps you chose are recorded."
                        } else {
                            "Off. Nothing is recorded from any app. Your choices below are kept."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    MasterSwitchRow(enabled = enabled, onEnabled = onEnabled)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column {
                    OverviewRow(
                        Icons.Rounded.Apps,
                        "Apps to record",
                        if (recordedCount == 0) "None yet, tap to choose" else "$recordedCount ${if (recordedCount == 1) "app" else "apps"} on",
                        onApps,
                    )
                    HorizontalDivider()
                    OverviewRow(Icons.Rounded.History, "Keep history for", retention.label, onRetention)
                }
            }
        }
        item {
            Text(
                "Older items and their saved images are deleted as soon as you change this, then automatically every few hours while recording.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Notification access", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (hasAccess) "On. Turn it off in Settings to stop recording completely." else "Off. Nothing new is being recorded.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = onOpenAccess) { Text("Open notification access") }
                }
            }
        }
        item { VivoHint() }
        item {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Clear all history", style = MaterialTheme.typography.titleMedium)
                    Text("Deletes every saved notification, message and image from this phone.", style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = onClearAll,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) { Text("Clear all history") }
                }
            }
        }
    }
}
