package com.pdns.switcher.callrec.archive

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

private data class ArchiveState(
    val access: Boolean = true,
    val notificationsOk: Boolean = true,
    val callLogOk: Boolean = true,
    val nextRun: LocalDate? = null,
    val last: Pair<YearMonth, Long>? = null,
    val zips: List<ArchiveZip> = emptyList(),
)

@Composable
fun CallArchiveCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(ArchiveState()) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var progress by remember { mutableStateOf<ArchiveProgress?>(null) }
    var runningMonth by remember { mutableStateOf<YearMonth?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var pickerMonths by remember { mutableStateOf<Map<YearMonth, Int>?>(null) }
    var confirmMonth by remember { mutableStateOf<YearMonth?>(null) }
    var deleteTarget by remember { mutableStateOf<ArchiveZip?>(null) }
    var deleteFolderCount by remember { mutableStateOf<Int?>(null) }
    var deleteFolderToo by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reloadTick++ }

    LaunchedEffect(reloadTick) {
        state = withContext(Dispatchers.IO) {
            val access = CallArchiver.hasAccess(ctx)
            CallArchiveNotifier.refresh(ctx)
            ArchiveState(
                access = access,
                notificationsOk = CallArchiveNotifier.canPost(ctx),
                callLogOk = CallArchiver.hasCallLog(ctx),
                nextRun = ArchiveMath.nextRunDate(LocalDate.now(), CallArchiver.doneMonths(ctx)),
                last = CallArchiver.lastArchived(ctx),
                zips = if (access) CallArchiver.zips() else emptyList(),
            )
        }
    }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(settings) }
        }
        reloadTick++
    }

    val askCallLog = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(settings) }
        }
        reloadTick++
    }

    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Archive, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Monthly archive", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "On the 15th, last month's recordings are zipped for OneDrive",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!state.access) {
                Text(
                    "Needs All files access to read the Call recordings folder.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    OutlinedButton(onClick = {
                        val specific = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { ctx.startActivity(specific) }
                            .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    }) { Text("Allow All files access") }
                }
            }

            if (!state.notificationsOk) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.NotificationsOff, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Turn on notifications to get the upload reminder", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { ctx.startActivity(settings) }
                            }
                        }) { Text("Allow") }
                    }
                }
            }

            if (!state.callLogOk) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Allow Call log to fill in the number, direction and talk time in calls.csv",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { askCallLog.launch(Manifest.permission.READ_CALL_LOG) }) { Text("Allow") }
                    }
                }
            }

            state.nextRun?.let { next ->
                InfoLine("Next run", "${next.format(dayFormat)} (${ArchiveMath.monthLabel(ArchiveMath.monthCoveredByRun(next))})")
            }
            InfoLine(
                "Last archived",
                state.last?.let { (month, at) ->
                    val day = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().format(dayFormat)
                    "${ArchiveMath.monthLabel(month)}, on $day"
                } ?: "Nothing yet",
            )

            if (state.zips.isNotEmpty()) {
                HorizontalDivider()
                Text("Waiting to upload", style = MaterialTheme.typography.titleSmall)
                state.zips.forEach { zip ->
                    ZipRow(
                        zip = zip,
                        onUpload = {
                            runCatching { ctx.startActivity(CallArchiveNotifier.uploadIntent(ctx, zip)) }
                                .onFailure { Toast.makeText(ctx, "No app can upload this zip", Toast.LENGTH_LONG).show() }
                        },
                        onDelete = {
                            scope.launch {
                                deleteFolderCount = withContext(Dispatchers.IO) { CallArchiver.folderRecordingCount(zip.month) }
                                deleteFolderToo = false
                                deleteTarget = zip
                            }
                        },
                    )
                }
            }

            HorizontalDivider()
            val current = progress
            if (current != null && runningMonth != null) {
                Text(
                    "${runningMonth?.let(ArchiveMath::monthLabel)}: ${current.stage}",
                    style = MaterialTheme.typography.bodySmall,
                )
                LinearProgressIndicator(progress = { current.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else {
                FilledTonalButton(
                    enabled = state.access,
                    onClick = {
                        scope.launch {
                            pickerMonths = withContext(Dispatchers.IO) { CallArchiver.pendingMonths() }
                        }
                    },
                ) { Text("Archive a month now") }
            }
            message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    pickerMonths?.let { months ->
        AlertDialog(
            onDismissRequest = { pickerMonths = null },
            title = { Text("Archive a month") },
            text = {
                if (months.isEmpty()) {
                    Text("No past months have recordings left in the Call folder.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(months.entries.toList(), key = { it.key.toString() }) { (month, count) ->
                            ListItem(
                                headlineContent = { Text(ArchiveMath.monthLabel(month)) },
                                supportingContent = { Text(ArchiveMath.countLabel(count)) },
                                modifier = Modifier.clickable {
                                    pickerMonths = null
                                    confirmMonth = month
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickerMonths = null }) { Text("Close") } },
        )
    }

    confirmMonth?.let { month ->
        AlertDialog(
            onDismissRequest = { confirmMonth = null },
            title = { Text("Archive ${ArchiveMath.monthLabel(month)}?") },
            text = {
                Text(
                    "The recordings are zipped into \"${ArchiveMath.zipName(month)}\", the zip is checked, " +
                        "then the recordings move to the folder ${ArchiveMath.folderName(month)}. A calls.csv index is added to the zip. Nothing is deleted.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmMonth = null
                    runningMonth = month
                    progress = ArchiveProgress("Starting", 0f)
                    message = null
                    scope.launch {
                        val outcome = CallArchiver.archive(ctx, month) { progress = it }
                        message = when (outcome) {
                            is ArchiveOutcome.Done -> "${ArchiveMath.monthLabel(month)} archived: ${ArchiveMath.countLabel(outcome.moved)}, ${ArchiveMath.formatSize(outcome.zip.sizeBytes)}"
                            ArchiveOutcome.NoRecordings -> "No recordings found for ${ArchiveMath.monthLabel(month)}"
                            ArchiveOutcome.NoAccess -> "All files access is off"
                            ArchiveOutcome.Busy -> "An archive is already running, try again shortly"
                            is ArchiveOutcome.Failed -> "Archive failed: ${outcome.reason}"
                        }
                        progress = null
                        runningMonth = null
                        reloadTick++
                    }
                }) { Text("Archive") }
            },
            dismissButton = { TextButton(onClick = { confirmMonth = null }) { Text("Cancel") } },
        )
    }

    deleteTarget?.let { zip ->
        val folderName = ArchiveMath.folderName(zip.month)
        val folderCount = deleteFolderCount
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${zip.file.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${ArchiveMath.formatSize(zip.sizeBytes)}. Make sure it is uploaded to OneDrive first. " +
                            "Deleting it also clears its notification.",
                    )
                    if (folderCount != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { deleteFolderToo = !deleteFolderToo },
                        ) {
                            Checkbox(checked = deleteFolderToo, onCheckedChange = { deleteFolderToo = it })
                            Text("Also delete the $folderName folder (${ArchiveMath.countLabel(folderCount)})")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val alsoFolder = deleteFolderToo && folderCount != null
                    deleteTarget = null
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { CallArchiver.deleteZip(ctx, zip, alsoFolder) }
                        if (!ok) Toast.makeText(ctx, "Could not delete everything", Toast.LENGTH_LONG).show()
                        reloadTick++
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ZipRow(zip: ArchiveZip, onUpload: () -> Unit, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(ArchiveMath.monthLabel(zip.month), style = MaterialTheme.typography.bodyLarge)
            Text(
                "${ArchiveMath.countLabel(zip.count)}, ${ArchiveMath.formatSize(zip.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onUpload) { Icon(Icons.Rounded.CloudUpload, contentDescription = "Upload") }
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, contentDescription = "Delete") }
    }
}
