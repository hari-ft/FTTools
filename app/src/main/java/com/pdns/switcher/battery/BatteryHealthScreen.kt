package com.pdns.switcher.battery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pdns.switcher.StatusCard
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val GoodColor = Color(0xFF2E9E5B)

@Composable
fun BatteryHealthScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var snapshot by remember { mutableStateOf<BatterySnapshot?>(null) }
    var designMah by remember { mutableStateOf<Int?>(null) }
    var designChecked by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        designMah = withContext(Dispatchers.IO) { Battery.designCapacityMah(ctx) }
        designChecked = true
    }

    LaunchedEffect(Unit) {
        while (true) {
            snapshot = withContext(Dispatchers.Default) { runCatching { Battery.read(ctx) }.getOrNull() }
            delay(2_000)
        }
    }

    ToolScaffold(title = Tool.BatteryHealth.title, onBack = onBack, tool = Tool.BatteryHealth) { padding ->
        val s = snapshot
        if (s == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@ToolScaffold
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(
                PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 16.dp)
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LevelCard(s)
            val healthPct = Battery.healthPercent(s.estimatedFullMah, designMah)
            Section("Health") {
                InfoRow("Condition", s.health, valueColor = if (s.health == "Good") GoodColor else if (s.health == "Unknown") null else MaterialTheme.colorScheme.error)
                InfoRow("Estimated health", healthPct?.let { "$it%" } ?: "Not available")
                InfoRow("Estimated full capacity", s.estimatedFullMah?.let { "$it mAh" } ?: "Not available")
                InfoRow("Design capacity", designMah?.let { "$it mAh" } ?: if (designChecked) "Not available" else "…")
                InfoRow(
                    "Charge cycles",
                    when {
                        s.cycleCount != null -> s.cycleCount.toString()
                        else -> "Not reported"
                    },
                )
                InfoRow("Temperature", Battery.formatTemperature(s.temperatureC), last = true)
            }
            Section("Charging") {
                InfoRow("Status", s.status.label)
                InfoRow("Plugged into", s.plug ?: "Not plugged in")
                InfoRow("Current now", Battery.formatCurrent(s.currentNowMa))
                InfoRow("Current average", Battery.formatCurrent(s.currentAverageMa))
                InfoRow(
                    "Time to full",
                    when {
                        s.status != ChargeStatus.Charging -> "Not charging"
                        s.chargeTimeRemainingMs != null -> Battery.formatDuration(s.chargeTimeRemainingMs)
                        else -> "Not reported"
                    },
                    last = true,
                )
            }
            Section("Details") {
                InfoRow("Voltage", Battery.formatVoltage(s.voltageV))
                InfoRow("Technology", s.technology ?: "Not reported")
                InfoRow("Charge left", s.chargeMah?.let { "$it mAh" } ?: "Not reported", last = true)
            }
            StatusCard(
                "These are estimates",
                "Capacity and health are worked out from what the phone reports, which varies by maker and is often rounded. Treat them as a rough guide.",
            )
        }
    }
}

@Composable
private fun LevelCard(s: BatterySnapshot) {
    val level = s.level
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                level?.let { "$it%" } ?: "–",
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                listOfNotNull(s.status.label, s.plug?.let { "on $it" }).joinToString(" "),
                style = MaterialTheme.typography.titleMedium,
            )
            if (level != null) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { level / 100f },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                    color = when {
                        level <= 15 -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                    drawStopIndicator = {},
                )
            }
            val extra = when {
                s.status == ChargeStatus.Charging && s.chargeTimeRemainingMs != null ->
                    "Full in about ${Battery.formatDuration(s.chargeTimeRemainingMs)}"
                s.currentNowMa != null -> Battery.formatCurrent(s.currentNowMa)
                else -> null
            }
            if (extra != null) Text(extra, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, valueColor: Color? = null, last: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
        )
    }
    if (!last) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}
