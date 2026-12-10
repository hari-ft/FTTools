package com.pdns.switcher.device

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pdns.switcher.battery.Battery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

@Stable
class InfoState {
    var phone by mutableStateOf(DeviceInfo.phoneRows())
    var androidId by mutableStateOf("…")
    var battery by mutableStateOf<String?>(null)
    var memory by mutableStateOf<MemoryInfo?>(null)
    var internal by mutableStateOf<StorageVolumeInfo?>(null)
    var removable by mutableStateOf<List<StorageVolumeInfo>>(emptyList())
    var cpu by mutableStateOf<CpuInfo?>(null)
    var screen by mutableStateOf<ScreenInfo?>(null)
    var wifi by mutableStateOf<WifiInfoBrief?>(null)
}

@Composable
fun rememberInfoState(resumeTick: Int, live: Boolean): InfoState {
    val ctx = LocalContext.current
    val state = remember { InfoState() }
    LaunchedEffect(resumeTick, live) {
        if (!live) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            state.androidId = DeviceInfo.androidId(ctx)
            state.internal = DeviceInfo.internalStorage()
            state.removable = DeviceInfo.removableStorage(ctx)
            state.wifi = DeviceInfo.wifi(ctx)
            state.battery = runCatching {
                val b = Battery.read(ctx)
                listOfNotNull(b.level?.let { "$it%" }, b.status.label, b.health.takeIf { it != "Unknown" }?.let { "health $it" })
                    .joinToString(" · ")
            }.getOrNull()
        }
        state.screen = DeviceInfo.screen(ctx)
    }
    LaunchedEffect(live) {
        while (live) {
            state.phone = DeviceInfo.phoneRows()
            state.memory = withContext(Dispatchers.Default) { DeviceInfo.memory(ctx) }
            state.cpu = withContext(Dispatchers.IO) { DeviceInfo.cpu() }
            delay(2_000)
        }
    }
    return state
}

private fun memoryRows(m: MemoryInfo?): List<InfoRowData> = if (m == null) listOf(InfoRowData("Memory", "Not available")) else listOf(
    InfoRowData("Total RAM", DeviceMath.formatBytes(m.total)),
    InfoRowData("Available RAM", DeviceMath.formatBytes(m.available)),
    InfoRowData("Used RAM", DeviceMath.formatBytes(m.total - m.available)),
    InfoRowData("Low-memory threshold", DeviceMath.formatBytes(m.threshold) + if (m.low) " (memory is low now)" else ""),
)

private fun storageRows(v: StorageVolumeInfo): List<InfoRowData> =
    if (v.total == null || v.free == null) listOf(InfoRowData(v.name, "Present, size not available"))
    else listOf(
        InfoRowData("Total", DeviceMath.formatBytes(v.total)),
        InfoRowData("Used", DeviceMath.formatBytes(v.total - v.free)),
        InfoRowData("Free", DeviceMath.formatBytes(v.free)),
    )

private fun cpuRows(c: CpuInfo?): List<InfoRowData> {
    if (c == null) return listOf(InfoRowData("CPU", "Reading…"))
    val rows = mutableListOf<InfoRowData>()
    if (c.socManufacturer != null || c.socModel != null) {
        rows += InfoRowData("Chip", listOfNotNull(c.socManufacturer, c.socModel).joinToString(" "))
    }
    rows += InfoRowData("Hardware", c.hardware)
    rows += InfoRowData("Cores", c.cores.size.toString())
    c.cores.forEach { core ->
        val now = if (core.currentKhz == null && core.maxKhz != null) "Asleep" else DeviceMath.formatKhz(core.currentKhz)
        val value = if (core.currentKhz == null && core.maxKhz == null) "Blocked by phone" else "$now · max ${DeviceMath.formatKhz(core.maxKhz)}"
        rows += InfoRowData("Core ${core.index}", value)
    }
    return rows
}

private fun formatRate(r: Float): String = if (kotlin.math.abs(r - Math.round(r)) < 0.05f) "${Math.round(r)}" else String.format(Locale.US, "%.1f", r)

private fun screenRows(s: ScreenInfo?): List<InfoRowData> {
    if (s == null) return listOf(InfoRowData("Screen", "Not available"))
    return listOf(
        InfoRowData("Resolution", "${s.widthPx} × ${s.heightPx} px"),
        InfoRowData("App window", "${s.windowWidthPx} × ${s.windowHeightPx} px"),
        InfoRowData("Density", "${s.densityDpi} dpi (${DeviceMath.densityBucket(s.densityDpi)})"),
        InfoRowData("Size", DeviceMath.formatInches(s.inches)),
        InfoRowData("Refresh rate", "${formatRate(s.refreshRate)} Hz"),
        InfoRowData("Supported rates", s.supportedRates.joinToString(", ") { formatRate(it) }.ifBlank { "Unknown" } + " Hz"),
        InfoRowData("HDR", if (s.hdrTypes.isEmpty()) (if (s.isHdr) "Supported" else "Not supported") else s.hdrTypes.joinToString(", ")),
        InfoRowData("Wide colour", if (s.wideColour) "Yes" else "No"),
    )
}

private fun wifiRows(w: WifiInfoBrief?): List<InfoRowData> = when {
    w == null -> listOf(InfoRowData("Wi-Fi", "Reading…"))
    !w.connected -> listOf(InfoRowData("Wi-Fi", "Not connected"))
    else -> listOf(
        InfoRowData("Wi-Fi", "Connected"),
        InfoRowData("Network name", w.ssid ?: "Hidden (needs location permission)"),
        InfoRowData("Link speed", w.linkMbps?.let { "$it Mbps" } ?: "Unknown"),
        InfoRowData("Band", w.band ?: "Unknown"),
    )
}

private fun macText(mac: String?): String = when {
    mac == null -> "Hidden by Android"
    DeviceMath.isRandomisedMac(mac) -> "$mac (random)"
    else -> mac
}

fun infoAsText(s: InfoState): String = buildString {
    fun section(title: String, rows: List<InfoRowData>) {
        appendLine(title)
        rows.forEach { appendLine("${it.label}: ${it.value}") }
        appendLine()
    }
    section("Phone", s.phone + listOfNotNull(s.battery?.let { InfoRowData("Battery", it) }))
    section(
        "Identifiers",
        listOf(
            InfoRowData("Serial number", "Hidden by Android"),
            InfoRowData("IMEI", "Hidden by Android"),
            InfoRowData("Wi-Fi MAC", macText(s.wifi?.mac)),
            InfoRowData("Android ID (this app only)", s.androidId),
        ),
    )
    section("Memory", memoryRows(s.memory))
    section("Storage", (listOfNotNull(s.internal) + s.removable).flatMap { v -> storageRows(v).map { it.copy(label = "${v.name} ${it.label.lowercase()}") } })
    section("CPU", cpuRows(s.cpu))
    section("Screen", screenRows(s.screen))
    section("Wi-Fi", wifiRows(s.wifi))
}.trimEnd()

@Composable
fun InfoTab(state: InfoState, padding: PaddingValues) {
    val ctx = LocalContext.current
    ScrollColumn(padding) {
        Section("Phone") {
            InfoRows(state.phone)
        }
        state.battery?.let {
            Section("Battery", "Full details are in the Battery health tool.") {
                InfoRow("Battery", it, last = true)
            }
        }
        IdentifiersSection(ctx, state)
        Section("Memory", "Updates every 2 seconds.") {
            val m = state.memory
            if (m != null) {
                UsageBar(DeviceMath.percentUsed(m.total, m.available))
            }
            InfoRows(memoryRows(m))
        }
        Section("Storage") {
            val vols = listOfNotNull(state.internal) + state.removable
            if (vols.isEmpty()) InfoRow("Storage", "Reading…", last = true)
            vols.forEachIndexed { i, v ->
                if (i > 0) Spacer(Modifier.height(12.dp))
                Text(if (v.name == "Internal") "Internal storage" else v.name, style = MaterialTheme.typography.labelLarge)
                if (v.total != null && v.free != null) UsageBar(DeviceMath.percentUsed(v.total, v.free))
                InfoRows(storageRows(v))
            }
        }
        Section("CPU", "Core speeds update every 2 seconds.") {
            InfoRows(cpuRows(state.cpu))
        }
        Section("Screen") {
            InfoRows(screenRows(state.screen))
        }
        Section("Wi-Fi") {
            InfoRows(wifiRows(state.wifi))
        }
    }
}

@Composable
private fun UsageBar(fraction: Float) {
    Spacer(Modifier.height(8.dp))
    LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier.fillMaxWidth().height(8.dp),
        color = if (fraction >= 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        drawStopIndicator = {},
    )
    Text(
        "${Math.round(fraction * 100)}% used",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun IdentifiersSection(ctx: Context, state: InfoState) {
    Section("Identifiers", "Android 10 and newer hide the phone's permanent IDs from all ordinary apps, including this one. Here is what can be shown and where to find the rest.") {
        IdentifierBlock(
            label = "Serial number",
            value = "Hidden by Android",
            explanation = "Reading it needs a permission only system apps get. You can see it in Settings › About phone › Status on most phones, or from a computer with USB debugging:",
            code = DeviceInfo.SERIAL_ADB_COMMAND,
            buttonText = "Copy adb command",
            buttonIcon = Icons.Rounded.ContentCopy,
            onClick = { copyText(ctx, "adb", DeviceInfo.SERIAL_ADB_COMMAND, "Command copied") },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        IdentifierBlock(
            label = "IMEI",
            value = "Hidden by Android",
            explanation = "Apps can't read the IMEI. The dialer can: Show IMEI opens it with ${DeviceInfo.IMEI_CODE} typed in, and most phones show both IMEIs straight away. If yours doesn't, press call.",
            buttonText = "Show IMEI",
            buttonIcon = Icons.Rounded.Dialpad,
            onClick = { startSafely(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(DeviceInfo.IMEI_CODE))), "No dialer found") },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        val mac = state.wifi?.mac
        IdentifierBlock(
            label = "Wi-Fi MAC",
            value = macText(mac),
            explanation = buildString {
                append("Android hides the hardware MAC from apps and uses a random MAC for each Wi-Fi network. ")
                if (mac != null) append("The address above is the one in use for the current connection. ")
                append("About phone shows the device MAC. To see whether a network uses the random one, open Wi-Fi settings, tap the network and look under Privacy.")
            },
            buttonText = "Open About phone",
            buttonIcon = Icons.Rounded.Settings,
            onClick = { startSafely(ctx, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        IdentifierBlock(
            label = "Android ID",
            value = state.androidId,
            explanation = "Since Android 8 this ID is different for every app (and changes after a factory reset), so other apps see a different value. It does not identify the phone itself.",
            buttonText = "Copy",
            buttonIcon = Icons.Rounded.ContentCopy,
            onClick = { copyText(ctx, "Android ID", state.androidId) },
        )
    }
}

@Composable
private fun IdentifierBlock(
    label: String,
    value: String,
    explanation: String,
    code: String? = null,
    buttonText: String,
    buttonIcon: ImageVector,
    onClick: () -> Unit,
) {
    Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        Text(explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (code != null) {
            Text(code, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        FilledTonalButton(onClick = onClick) {
            Icon(buttonIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(buttonText)
        }
    }
}
