package com.pdns.switcher.callrec

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import com.pdns.switcher.callrec.archive.CallArchiveCard

private data class AccessState(val files: Boolean, val callLog: Boolean, val contacts: Boolean, val notifications: Boolean)

private fun accessState(ctx: Context) = AccessState(
    files = CallRecordingSource.hasFilesAccess(ctx),
    callLog = CallRecordingSource.hasCallLog(ctx),
    contacts = CallRecordingSource.hasContacts(ctx),
    notifications = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
)

private fun openNotificationSettings(ctx: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { ctx.startActivity(intent) }.isFailure) CallRecordingSource.openAppSettings(ctx)
}

@Composable
internal fun CallRecordingsSettings(resumeTick: Int, library: CallRecLibrary?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var access by remember { mutableStateOf(accessState(ctx)) }
    LaunchedEffect(resumeTick) { access = accessState(ctx) }

    ToolScaffold(title = "Call recordings settings", tool = Tool.CallRecordings, onBack = onBack) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "archive") { CallArchiveCard() }
            item(key = "permissions") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Permissions", style = MaterialTheme.typography.titleMedium)
                        AccessRow("All files access", "Reads and archives the recordings", access.files) {
                            if (Build.VERSION.SDK_INT >= 30 && !CallRecordingSource.openFilesAccessSettings(ctx)) {
                                Toast.makeText(ctx, "Couldn't open the access screen", Toast.LENGTH_SHORT).show()
                            } else if (Build.VERSION.SDK_INT < 30) {
                                CallRecordingSource.openAppSettings(ctx)
                            }
                        }
                        HorizontalDivider()
                        AccessRow("Call log", "Matches recordings to calls", access.callLog) { CallRecordingSource.openAppSettings(ctx) }
                        HorizontalDivider()
                        AccessRow("Contacts", "Shows names (optional)", access.contacts) { CallRecordingSource.openAppSettings(ctx) }
                        HorizontalDivider()
                        AccessRow("Notifications", "Archive upload reminder", access.notifications) { openNotificationSettings(ctx) }
                    }
                }
            }
            item(key = "summary") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Recordings", style = MaterialTheme.typography.titleMedium)
                        Text("Folder: Recordings/Record/Call, including month folders", style = MaterialTheme.typography.bodyMedium)
                        if (library != null) {
                            val matched = library.recordingCount - library.unmatched.size
                            Text(
                                "${library.recordingCount} recordings · $matched matched to calls · ${library.unmatched.size} not matched",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text("${library.callCount} calls in the call log · ${library.groups.size} contacts", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(
                            "Recordings are only read and played on this phone. They leave it only when you tap Upload on an archive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccessRow(title: String, purpose: String, granted: Boolean, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = if (granted) "Allowed" else "Not allowed",
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(22.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                (if (granted) "Allowed" else "Not allowed") + " · " + purpose,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onOpen) { Text(if (granted) "Change" else "Allow") }
    }
}
