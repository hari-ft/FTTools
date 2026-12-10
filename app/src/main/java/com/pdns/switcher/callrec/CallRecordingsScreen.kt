package com.pdns.switcher.callrec

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdns.switcher.StatusCard
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import com.pdns.switcher.storage.CleanupLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class RecordingsPage(
    val key: String,
    val title: String,
    val subtitle: String,
    val recordings: List<CallRecording>,
    val unmatchedPage: Boolean,
)

private fun pageFor(library: CallRecLibrary, key: String): RecordingsPage? {
    if (key == RecordingMatcher.UNMATCHED_KEY) {
        val n = library.unmatched.size
        return RecordingsPage(key, "Not matched", "$n ${if (n == 1) "recording" else "recordings"} with no call in the call log", library.unmatched, true)
    }
    val group = library.groups.firstOrNull { it.key == key } ?: return null
    val calls = group.calls.size
    val recorded = group.recordedCalls
    val subtitle = buildString {
        if (group.number != null && group.number != group.title) append(group.number).append(" · ")
        append("$calls ${if (calls == 1) "call" else "calls"}, $recorded recorded")
        val extra = group.recordings.size - recorded
        if (extra > 0) append(" · $extra older ${if (extra == 1) "recording" else "recordings"}")
    }
    return RecordingsPage(key, group.title, subtitle, group.recordings, false)
}

private fun typeIcon(type: CallType?): ImageVector = when (type) {
    CallType.Incoming -> Icons.AutoMirrored.Rounded.CallReceived
    CallType.Outgoing -> Icons.AutoMirrored.Rounded.CallMade
    CallType.Missed -> Icons.AutoMirrored.Rounded.CallMissed
    CallType.Rejected -> Icons.Rounded.PhoneDisabled
    CallType.Other, null -> Icons.Rounded.Call
}

private fun typeLabel(type: CallType): String = when (type) {
    CallType.Incoming -> "Incoming"
    CallType.Outgoing -> "Outgoing"
    CallType.Missed -> "Missed"
    CallType.Rejected -> "Declined"
    CallType.Other -> "Call"
}

@Composable
fun CallRecordingsScreen(resumeTick: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val vm: CallRecordingsViewModel = viewModel()
    var filesAccess by remember { mutableStateOf(CallRecordingSource.hasFilesAccess(ctx)) }
    var callLogAccess by remember { mutableStateOf(CallRecordingSource.hasCallLog(ctx)) }
    var callLogDenied by remember { mutableStateOf(false) }
    var filesDenied by remember { mutableStateOf(false) }
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(resumeTick) {
        filesAccess = CallRecordingSource.hasFilesAccess(ctx)
        callLogAccess = CallRecordingSource.hasCallLog(ctx)
        if (filesAccess || callLogAccess) vm.refresh()
    }

    val callLogLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        callLogAccess = CallRecordingSource.hasCallLog(ctx)
        callLogDenied = !callLogAccess
        if (callLogAccess) vm.refresh()
    }
    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        filesAccess = CallRecordingSource.hasFilesAccess(ctx)
        filesDenied = !filesAccess
        if (filesAccess) vm.refresh()
    }

    val library = vm.library
    if (showSettings) {
        BackHandler { showSettings = false }
        CallRecordingsSettings(resumeTick, library, onBack = { showSettings = false })
        return
    }
    val page = openKey?.let { key -> library?.let { pageFor(it, key) } }
    if (page != null) {
        BackHandler { openKey = null }
        RecordingsPageScreen(page, onBack = { openKey = null })
        return
    }

    ToolScaffold(
        title = Tool.CallRecordings.title,
        tool = Tool.CallRecordings,
        onBack = onBack,
        actions = {
            if (filesAccess || callLogAccess) {
                if (vm.loading) {
                    CircularProgressIndicator(Modifier.padding(end = 16.dp).size(22.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh") }
                }
            }
            IconButton(onClick = { showSettings = true }) { Icon(Icons.Rounded.Settings, contentDescription = "Settings and archive") }
        },
    ) { pad ->
        val shown = remember(library, query) { library?.groups?.filter { RecordingMatcher.matchesQuery(it, query) }.orEmpty() }
        val now = remember(library) { System.currentTimeMillis() }
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!filesAccess) {
                item(key = "files-access") {
                    PermissionCard(
                        title = "Allow access to all files",
                        body = "Call recordings are saved in the Recordings folder, which Android only shows to apps with \"All files access\". " +
                            "FTTools only reads them here; nothing is changed or sent anywhere.",
                        hint = if (Build.VERSION.SDK_INT >= 30) "On the next screen, turn on \"Allow access to manage all files\", then come back." else null,
                        denied = if (filesDenied) "Storage access wasn't granted. Allow it for FTTools in the app's settings." else null,
                        button = "Allow access",
                        onAllow = {
                            if (Build.VERSION.SDK_INT >= 30) {
                                if (!CallRecordingSource.openFilesAccessSettings(ctx)) {
                                    Toast.makeText(ctx, "Couldn't open the access screen", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                legacyLauncher.launch(CallRecordingSource.legacyStoragePermissions)
                            }
                        },
                        onSettings = { CallRecordingSource.openAppSettings(ctx) },
                    )
                }
            }
            if (!callLogAccess) {
                item(key = "call-log-access") {
                    PermissionCard(
                        title = "Allow the call log",
                        body = "The call log shows who each recording is with, whether the call was incoming or outgoing, and groups recordings by contact. " +
                            "Contacts access is asked too, to show names; it's optional.",
                        hint = null,
                        denied = if (callLogDenied) "Call log access wasn't granted. If Android doesn't ask again, allow \"Call logs\" in the app's settings." else null,
                        button = "Allow call log",
                        onAllow = { callLogLauncher.launch(CallRecordingSource.callLogPermissions) },
                        onSettings = { CallRecordingSource.openAppSettings(ctx) },
                    )
                }
            }
            vm.error?.let { message ->
                item(key = "error") { StatusCard("Couldn't load recordings", message) }
            }
            if (library == null && vm.loading) {
                item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            if (library != null) {
                item(key = "search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Search name or number") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Clear, contentDescription = "Clear search") }
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item(key = "summary") {
                    Text(
                        "${library.recordingCount} ${if (library.recordingCount == 1) "recording" else "recordings"} · " +
                            "${library.callCount} ${if (library.callCount == 1) "call" else "calls"} · ${shown.size} ${if (shown.size == 1) "contact" else "contacts"}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (query.isBlank() && library.unmatched.isNotEmpty()) {
                    item(key = "unmatched") {
                        UnmatchedRow(library.unmatched.size) { openKey = RecordingMatcher.UNMATCHED_KEY }
                    }
                }
                if (shown.isEmpty()) {
                    item(key = "empty") {
                        if (query.isNotBlank()) StatusCard("No matches", "No contact or number matches \"${query.trim()}\".")
                        else StatusCard("Nothing here yet", "No calls or call recordings were found.")
                    }
                }
                items(shown, key = { it.key }) { group ->
                    ContactRow(group, now) { openKey = group.key }
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    body: String,
    hint: String?,
    denied: String?,
    button: String,
    onAllow: () -> Unit,
    onSettings: () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
            if (denied != null) Text(denied, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAllow) { Text(button) }
                if (denied != null) OutlinedButton(onClick = onSettings) { Text("App settings") }
            }
        }
    }
}

@Composable
private fun Avatar(title: String, icon: ImageVector? = null) {
    val letter = title.trim().firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar()
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (icon == null && letter != null) {
            Text(letter.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        } else {
            Icon(icon ?: Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun UnmatchedRow(count: Int, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar("", Icons.Rounded.LinkOff)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Not matched", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Recordings with no call in the call log",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ContactRow(group: ContactGroup, now: Long, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(group.title, if (RecordingMatcher.isNumberLike(group.title)) Icons.Rounded.Person else null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(group.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val type = group.latestType
                    Icon(
                        typeIcon(type),
                        contentDescription = type?.let(::typeLabel),
                        tint = if (type == CallType.Missed || type == CallType.Rejected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        buildString {
                            append(RecordingMatcher.whenLabel(group.latest, now))
                            val calls = group.calls.size
                            if (calls > 0) append(" · $calls ${if (calls == 1) "call" else "calls"}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (group.recordings.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.Mic, contentDescription = "Recordings", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(2.dp))
                Text(group.recordings.size.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun RecordingsPageScreen(page: RecordingsPage, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = rememberRecordingPlayer()

    fun share(recording: CallRecording) {
        scope.launch {
            val intent = withContext(Dispatchers.IO) { runCatching { CallRecordingSource.shareIntent(ctx, recording) } }
            intent.fold(
                { runCatching { ctx.startActivity(it) }.onFailure { Toast.makeText(ctx, "No app can share this", Toast.LENGTH_SHORT).show() } },
                { Toast.makeText(ctx, "Couldn't share: ${it.message ?: it.javaClass.simpleName}", Toast.LENGTH_SHORT).show() },
            )
        }
    }

    ToolScaffold(title = page.title, onBack = onBack) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "header") {
                    Text(
                        page.subtitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (page.recordings.isEmpty()) {
                    item(key = "empty") { StatusCard("No recordings", "None of these calls was recorded.") }
                }
                items(page.recordings, key = { it.path }) { recording ->
                    RecordingRow(
                        recording = recording,
                        showLabel = page.unmatchedPage,
                        active = player.current?.path == recording.path,
                        playing = player.current?.path == recording.path && player.playing,
                        onPlay = { player.play(recording) },
                        onShare = { share(recording) },
                    )
                }
            }
            player.current?.let { current ->
                RecordingPlayerPanel(
                    state = player,
                    title = if (page.unmatchedPage) current.label ?: current.fileName else RecordingMatcher.dateTimeLabel(current.start),
                    subtitle = if (page.unmatchedPage) RecordingMatcher.dateTimeLabel(current.start) else detailLine(current),
                )
            }
        }
    }
}

private fun detailLine(recording: CallRecording): String = buildList {
    add(recording.call?.type?.let(::typeLabel) ?: "Not in call log")
    recording.lengthMs?.let { add(RecordingMatcher.lengthLabel(it)) }
    add(CleanupLogic.formatSize(recording.size))
}.joinToString(" · ")

@Composable
private fun RecordingRow(
    recording: CallRecording,
    showLabel: Boolean,
    active: Boolean,
    playing: Boolean,
    onPlay: () -> Unit,
    onShare: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onPlay),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when {
                        playing -> Icons.Rounded.Pause
                        active -> Icons.Rounded.GraphicEq
                        else -> Icons.Rounded.PlayArrow
                    },
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (showLabel) recording.label ?: recording.fileName else RecordingMatcher.dateTimeLabel(recording.start),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showLabel) {
                    Text(
                        RecordingMatcher.dateTimeLabel(recording.start),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val type = recording.call?.type
                    if (type != null) {
                        Icon(typeIcon(type), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        detailLine(recording),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, contentDescription = "Share recording") }
        }
    }
}
