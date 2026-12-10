package com.pdns.switcher.device

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold

enum class DeviceTest(val title: String, val description: String, val icon: ImageVector, val fullScreen: Boolean) {
    DeadPixels("Dead pixels", "Fills the screen with black, white, red, green, blue and grey. Look for dots that stay the wrong colour. Tap for the next colour, back to stop.", Icons.Rounded.GridOn, true),
    Touch("Touch", "Draw with one or more fingers to check every part of the screen responds, or fill in a grid.", Icons.Rounded.TouchApp, true),
    Speakers("Speakers", "Plays a short beep on the loudspeaker (left, right or both) and on the earpiece.", Icons.AutoMirrored.Rounded.VolumeUp, false),
    Microphone("Microphone", "Shows a live sound level and records 5 seconds for you to play back.", Icons.Rounded.Mic, false),
    Vibration("Vibration", "Short, long, double and pattern buzzes.", Icons.Rounded.Vibration, false),
    Sensors("Sensors", "Lists every sensor and shows live readings.", Icons.Rounded.Sensors, false),
}

private val ResultsSaver = Saver<Map<DeviceTest, Boolean>, ArrayList<String>>(
    save = { map -> ArrayList(map.map { "${it.key.name}=${it.value}" }) },
    restore = { list ->
        list.mapNotNull { entry ->
            val parts = entry.split("=")
            val test = DeviceTest.entries.firstOrNull { it.name == parts.getOrNull(0) }
            val pass = parts.getOrNull(1)?.toBooleanStrictOrNull()
            if (test != null && pass != null) test to pass else null
        }.toMap()
    },
)

@Composable
fun DeviceInfoScreen(resumeTick: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var activeName by rememberSaveable { mutableStateOf<String?>(null) }
    var results by rememberSaveable(stateSaver = ResultsSaver) { mutableStateOf(mapOf<DeviceTest, Boolean>()) }
    val active = DeviceTest.entries.firstOrNull { it.name == activeName }
    val info = rememberInfoState(resumeTick, live = tab == 0 && active == null)

    fun record(test: DeviceTest, pass: Boolean?) {
        results = if (pass == null) results - test else results + (test to pass)
    }

    if (active != null) {
        val close = { activeName = null }
        BackHandler(onBack = close)
        when (active) {
            DeviceTest.DeadPixels -> DeadPixelTest(onClose = close)
            DeviceTest.Touch -> TouchTest(onClose = close)
            else -> TestPage(active, results[active], onResult = { record(active, it) }, onClose = close) {
                when (active) {
                    DeviceTest.Speakers -> SpeakerTest()
                    DeviceTest.Microphone -> MicrophoneTest(resumeTick)
                    DeviceTest.Vibration -> VibrationTest()
                    DeviceTest.Sensors -> SensorTest()
                }
            }
        }
        return
    }

    ToolScaffold(
        title = Tool.DeviceInfo.title,
        onBack = onBack,
        tool = Tool.DeviceInfo,
        actions = {
            if (tab == 0) {
                IconButton(onClick = { copyText(ctx, "Device info", infoAsText(info), "Device info copied") }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy all")
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Info") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Tests") })
            }
            val inner = PaddingValues(bottom = padding.calculateBottomPadding())
            if (tab == 0) InfoTab(info, inner)
            else TestsTab(inner, results, onStart = { activeName = it.name }, onResult = ::record)
        }
    }
}

@Composable
private fun TestsTab(
    padding: PaddingValues,
    results: Map<DeviceTest, Boolean>,
    onStart: (DeviceTest) -> Unit,
    onResult: (DeviceTest, Boolean?) -> Unit,
) {
    ScrollColumn(padding) {
        SummaryCard(results)
        DeviceTest.entries.forEach { test ->
            TestCard(test, results[test], onStart = { onStart(test) }, onResult = { onResult(test, it) })
        }
    }
}

@Composable
private fun SummaryCard(results: Map<DeviceTest, Boolean>) {
    val passed = results.count { it.value }
    val failed = results.count { !it.value }
    val untested = DeviceTest.entries.size - passed - failed
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when {
                    untested == DeviceTest.entries.size -> "No tests run yet"
                    failed > 0 -> "$failed failed"
                    untested == 0 -> "All tests passed"
                    else -> "$passed passed so far"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text("$passed passed · $failed failed · $untested not tested", style = MaterialTheme.typography.bodyMedium)
            Text("Run a test, then mark it Pass or Fail by what you saw or heard.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TestCard(test: DeviceTest, result: Boolean?, onStart: () -> Unit, onResult: (Boolean?) -> Unit) {
    Section(test.title) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
            Icon(test.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Text(test.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = onStart) { Text("Start") }
            Spacer(Modifier.weight(1f))
            ResultChips(result, onResult)
        }
    }
}

@Composable
fun ResultChips(result: Boolean?, onResult: (Boolean?) -> Unit) {
    FilterChip(
        selected = result == true,
        onClick = { onResult(if (result == true) null else true) },
        label = { Text("Pass") },
        leadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PassColor,
            selectedLabelColor = androidx.compose.ui.graphics.Color.White,
            selectedLeadingIconColor = androidx.compose.ui.graphics.Color.White,
        ),
    )
    FilterChip(
        selected = result == false,
        onClick = { onResult(if (result == false) null else false) },
        label = { Text("Fail") },
        leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp)) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.error,
            selectedLabelColor = MaterialTheme.colorScheme.onError,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onError,
        ),
    )
}

@Composable
private fun TestPage(
    test: DeviceTest,
    result: Boolean?,
    onResult: (Boolean?) -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    ToolScaffold(title = test.title, onBack = onClose, tool = Tool.DeviceInfo) { padding ->
        ScrollColumn(padding) {
            content()
            Section("Result", "Mark the test by what you saw, heard or felt.") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ResultChips(result, onResult)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Done") }
                }
            }
        }
    }
}
