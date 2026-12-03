package com.pdns.switcher.screentime.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.graphics.Color
import com.pdns.switcher.screentime.data.LogLevel
import com.pdns.switcher.screentime.data.PermissionId
import com.pdns.switcher.screentime.data.PermissionState
import com.pdns.switcher.screentime.data.PermissionStatus
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pdns.switcher.screentime.data.Settings
import java.time.LocalDate
import java.util.Locale

private val SettingsDateFmt = indianPattern("d MMM yyyy")

@Composable
fun SettingsScreen(
    state: SettingsState,
    padding: PaddingValues,
    versionName: String,
    permissions: List<PermissionStatus>,
    onRetention: (Int) -> Unit,
    onMinDaily: (Int) -> Unit,
    onLogLevel: (LogLevel) -> Unit,
    onLogRetention: (Int) -> Unit,
    onViewLog: () -> Unit,
    onOpenPermissions: () -> Unit,
) {
    var pendingRetention by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingMinDaily by rememberSaveable { mutableStateOf<Int?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(
            PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 16.dp)
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard("History", "What is kept on this phone") {
            DropdownSetting(
                label = "Keep history",
                options = Settings.RETENTION_OPTIONS,
                selected = state.retentionMonths,
                default = Settings.DEFAULT_RETENTION_MONTHS,
                optionLabel = Settings::retentionLabel,
            ) { months ->
                val shrinking = Settings.retentionRank(months) < Settings.retentionRank(state.retentionMonths)
                if (shrinking) pendingRetention = months else onRetention(months)
            }
            Hint(
                if (state.retentionMonths == Settings.FOREVER) "Nothing is ever deleted."
                else "Usage older than ${Settings.retentionLabel(state.retentionMonths)} is deleted automatically."
            )
            Spacer(Modifier.height(12.dp))
            DropdownSetting(
                label = "Skip rarely used apps",
                options = Settings.MIN_DAILY_OPTIONS,
                selected = state.minDailyMinutes,
                default = Settings.DEFAULT_MIN_DAILY_MINUTES,
                optionLabel = Settings::minDailyLabel,
            ) { minutes ->
                if (minutes > state.minDailyMinutes) pendingMinDaily = minutes else onMinDaily(minutes)
            }
            Hint(
                if (state.minDailyMinutes == 0) "Every app is kept, however briefly it was used."
                else "Every day at 12:00 AM, apps used less than this that day are deleted."
            )
        }

        PermissionsRow(permissions, onOpenPermissions)

        SectionCard(
            "Storage",
            "Saved in a private database on this phone and included in your phone's encrypted Google " +
                "backup, so history survives a reinstall or a new phone. Never shared with anyone.",
        ) {
            val stats = state.stats
            StorageRow("Database size", stats?.let { formatBytes(it.bytes) } ?: "…")
            StorageRow("Oldest record", stats?.oldest?.format(SettingsDateFmt) ?: if (stats == null) "…" else "None yet")
            StorageRow("Days recorded", stats?.days?.let(::formatCount) ?: "…")
            StorageRow("App-day records", stats?.appDays?.let(::formatCount) ?: "…")
            StorageRow("Sessions saved", stats?.sessions?.let(::formatCount) ?: "…", last = true)
        }

        SectionCard("App log", "A record of what the tool does, to find problems. Stored only on this phone and never backed up") {
            DropdownSetting(
                label = "Log level",
                options = LogLevel.entries,
                selected = state.logLevel,
                default = Settings.DEFAULT_LOG_LEVEL,
                optionLabel = { it.label },
                onSelect = onLogLevel,
            )
            Spacer(Modifier.height(12.dp))
            DropdownSetting(
                label = "Keep logs for",
                options = Settings.LOG_RETENTION_OPTIONS,
                selected = state.logRetentionDays,
                default = Settings.DEFAULT_LOG_RETENTION_DAYS,
                optionLabel = Settings::logRetentionLabel,
                onSelect = onLogRetention,
            )
            Spacer(Modifier.height(4.dp))
            StorageRow(
                "Log files",
                if (state.logDays == 0) "None" else "${formatCount(state.logDays)} day${if (state.logDays == 1) "" else "s"} · ${formatBytes(state.logBytes)}",
                last = true,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onViewLog, modifier = Modifier.fillMaxWidth()) { Text("View log") }
        }

        SectionCard("About") {
            StorageRow("Version", versionName, last = true)
        }
    }

    pendingMinDaily?.let { minutes ->
        AlertDialog(
            onDismissRequest = { pendingMinDaily = null },
            title = { Text("Skip apps under $minutes min?") },
            text = {
                Text(
                    "Apps used less than $minutes min on a day will be deleted from all past days now. " +
                        "Only the last 7 days can be brought back by lowering this again."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingMinDaily = null
                    onMinDaily(minutes)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingMinDaily = null }) { Text("Cancel") } },
        )
    }

    pendingRetention?.let { months ->
        val cutoff = LocalDate.now().minusMonths(months.toLong())
        AlertDialog(
            onDismissRequest = { pendingRetention = null },
            title = { Text("Keep ${Settings.retentionLabel(months)}?") },
            text = {
                Text(
                    "Usage from before ${cutoff.format(SettingsDateFmt)} will be deleted now. " +
                        "This can't be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRetention = null
                    onRetention(months)
                }) { Text("Delete older history") }
            },
            dismissButton = { TextButton(onClick = { pendingRetention = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> DropdownSetting(
    label: String,
    options: List<T>,
    selected: T,
    default: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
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
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(optionLabel(option), fontWeight = if (option == selected) FontWeight.SemiBold else FontWeight.Normal)
                            if (option == default) {
                                Text("  · default", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                            }
                        }
                    },
                    trailingIcon = if (option == selected) {
                        { Icon(Icons.Filled.Check, contentDescription = "Selected") }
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

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
    )
}

@Composable
private fun PermissionsRow(permissions: List<PermissionStatus>, onOpen: () -> Unit) {
    val missing = permissions.count { it.state == PermissionState.NOT_ALLOWED }
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (missing == 0) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                tint = if (missing == 0) AllowedColor else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Permissions", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        permissions.isEmpty() -> "Checking…"
                        missing == 0 -> "Everything needed for background saving is allowed"
                        missing == 1 -> "1 item needs attention"
                        else -> "$missing items need attention"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (missing == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
fun PermissionsScreen(permissions: List<PermissionStatus>, padding: PaddingValues, onOpenPermission: (PermissionId) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(
            PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 16.dp)
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard(
            "Background saving",
            "Permissions needed to save history every hour and at midnight, even when FTTools is closed",
        ) {
            val missing = permissions.count { it.state == PermissionState.NOT_ALLOWED }
            Text(
                when (missing) {
                    0 -> "Everything needed is allowed."
                    1 -> "1 item needs attention. Tap Allow to open its setting."
                    else -> "$missing items need attention. Tap Allow to open its setting."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (missing == 0) AllowedColor else MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(4.dp))
            permissions.forEachIndexed { i, p ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                PermissionRow(p) { onOpenPermission(p.id) }
            }
        }
    }
}

@Composable
private fun StorageRow(label: String, value: String, last: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
    if (!last) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}

private val AllowedColor = Color(0xFF2E9E5B)

@Composable
private fun PermissionRow(p: PermissionStatus, onOpen: () -> Unit) {
    val (icon, tint, defaultText) = when (p.state) {
        PermissionState.ALLOWED -> Triple(Icons.Filled.CheckCircle, AllowedColor, "Allowed")
        PermissionState.NOT_ALLOWED -> Triple(Icons.Filled.Warning, MaterialTheme.colorScheme.error, "Not allowed")
        PermissionState.CANNOT_CHECK -> Triple(Icons.Filled.Info, MaterialTheme.colorScheme.outline, "Can't be checked")
    }
    val stateText = p.stateLabel ?: defaultText
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = stateText, tint = tint, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(stateText, style = MaterialTheme.typography.labelMedium, color = tint, fontWeight = FontWeight.SemiBold)
            Text(
                p.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            p.state == PermissionState.NOT_ALLOWED && p.canOpenSettings -> {
                Spacer(Modifier.width(8.dp))
                Button(onClick = onOpen) { Text("Allow") }
            }
            p.state == PermissionState.CANNOT_CHECK && p.canOpenSettings -> {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onOpen) { Text("Check") }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1_024 -> "${bytes / 1_024} KB"
    else -> "$bytes B"
}
