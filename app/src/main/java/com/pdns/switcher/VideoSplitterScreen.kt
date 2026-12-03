package com.pdns.switcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class LimitPreset(val label: String, val seconds: Int?) {
    WhatsApp("WhatsApp status 90 s", 90),
    Instagram("Instagram story 60 s", 60),
    Custom("Custom", null),
}

private sealed interface ProbeState {
    data object Empty : ProbeState
    data object Reading : ProbeState
    data class Ready(val info: VideoInfo) : ProbeState
    data class Failed(val message: String) : ProbeState
}

@Composable
fun VideoSplitterScreen(sharedVideo: Uri?, onSharedVideoUsed: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { SplitterPrefs(ctx) }
    val splitState by VideoSplitter.state.collectAsState()
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var probe by remember { mutableStateOf<ProbeState>(ProbeState.Empty) }
    var limitS by remember { mutableIntStateOf(prefs.limitS) }
    var preset by remember { mutableStateOf(LimitPreset.entries.firstOrNull { it.seconds == limitS } ?: LimitPreset.Custom) }
    var customText by remember { mutableStateOf(limitS.toString()) }

    fun choose(uri: Uri?) {
        if (uri == null) return
        VideoSplitter.reset()
        videoUri = uri
    }

    LaunchedEffect(sharedVideo) {
        if (sharedVideo != null) {
            choose(sharedVideo)
            onSharedVideoUsed()
        }
    }
    LaunchedEffect(videoUri) {
        val uri = videoUri ?: return@LaunchedEffect
        probe = ProbeState.Reading
        probe = withContext(Dispatchers.IO) {
            runCatching { VideoSplitter.probe(ctx, uri) }
                .fold({ ProbeState.Ready(it) }, { ProbeState.Failed(it.message ?: "Can't read this video") })
        }
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { choose(it) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { choose(it) }
    val working = splitState is SplitState.Working

    ToolScaffold(title = "Video splitter", onBack = onBack, tool = Tool.VideoSplitter) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !working,
                        onClick = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    ) { Text("Select video") }
                    OutlinedButton(enabled = !working, onClick = { openFile.launch(arrayOf("video/*")) }) { Text("Browse files") }
                }
            }
            when (val p = probe) {
                ProbeState.Empty -> item {
                    StatusCard("No video selected", "Pick a video, or share one to FTTools from your gallery.")
                }
                ProbeState.Reading -> item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text("Reading video…")
                    }
                }
                is ProbeState.Failed -> item { ErrorCard("Can't use this video", p.message) }
                is ProbeState.Ready -> {
                    val info = p.info
                    val plan = VideoSplitter.plan(info, limitS)
                    item {
                        StatusCard(
                            info.name,
                            listOfNotNull(VideoSplitter.label(info.durationUs), info.sizeBytes?.let { sizeLabel(it) }).joinToString(" · "),
                        )
                    }
                    item {
                        LimitPicker(
                            preset = preset,
                            customText = customText,
                            enabled = !working,
                            onPreset = { choice ->
                                preset = choice
                                choice.seconds?.let { limitS = it; prefs.limitS = it; customText = it.toString() }
                            },
                            onCustom = { text ->
                                customText = text.filter(Char::isDigit).take(3)
                                customText.toIntOrNull()?.takeIf { it in VideoSplitter.MIN_LIMIT_S..VideoSplitter.MAX_LIMIT_S }?.let {
                                    limitS = it
                                    prefs.limitS = it
                                }
                            },
                        )
                    }
                    item { PlanCard(plan, limitS) }
                    item {
                        SplitControls(
                            state = splitState,
                            onSplit = { VideoSplitter.start(ctx, info, plan) },
                            onCancel = VideoSplitter::cancel,
                        )
                    }
                    val done = splitState as? SplitState.Done
                    if (done != null) {
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${done.outputs.size} pieces saved", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text("Gallery folder: ${done.folder}", style = MaterialTheme.typography.bodySmall)
                                    Button(onClick = { shareVideos(ctx, done.outputs) }) {
                                        Icon(Icons.Default.Share, null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Share all")
                                    }
                                }
                            }
                        }
                        itemsIndexed(done.outputs) { i, uri ->
                            Card(Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Part ${i + 1} · ${plan.pieces.getOrNull(i)?.let { VideoSplitter.label(it.durationUs) }.orEmpty()}",
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    IconButton(onClick = { shareVideos(ctx, listOf(uri)) }) {
                                        Icon(Icons.Default.Share, contentDescription = "Share part ${i + 1}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LimitPicker(
    preset: LimitPreset,
    customText: String,
    enabled: Boolean,
    onPreset: (LimitPreset) -> Unit,
    onCustom: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Longest piece", style = MaterialTheme.typography.titleMedium)
            LimitPreset.entries.forEach { choice ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = preset == choice, enabled = enabled, onClick = { onPreset(choice) })
                    Text(choice.label)
                }
            }
            if (preset == LimitPreset.Custom) {
                val value = customText.toIntOrNull()
                val invalid = value == null || value !in VideoSplitter.MIN_LIMIT_S..VideoSplitter.MAX_LIMIT_S
                OutlinedTextField(
                    value = customText,
                    onValueChange = onCustom,
                    enabled = enabled,
                    label = { Text("Seconds") },
                    singleLine = true,
                    isError = invalid,
                    supportingText = { Text("${VideoSplitter.MIN_LIMIT_S} to ${VideoSplitter.MAX_LIMIT_S} seconds") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
    }
}

@Composable
private fun PlanCard(plan: SplitPlan, limitS: Int) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (plan.pieces.size == 1) "1 piece, already under ${limitS}s" else "${plan.pieces.size} pieces",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(plan.pieces.joinToString(", ") { VideoSplitter.label(it.durationUs) }, style = MaterialTheme.typography.bodyMedium)
            if (plan.lossless) {
                Text(
                    "Original quality, no re-encoding. Pieces end on the nearest cut point, so some are a little shorter than ${limitS}s.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (plan.reEncodeReason != null) {
                Text(
                    "Will be re-encoded because ${plan.reEncodeReason}. Quality stays close to the original but it takes longer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun SplitControls(state: SplitState, onSplit: () -> Unit, onCancel: () -> Unit) {
    when (state) {
        is SplitState.Working -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${if (state.lossless) "Cutting" else "Re-encoding"} piece ${state.piece} of ${state.total}")
            LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        is SplitState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ErrorCard("Split failed", state.message)
            Button(onClick = onSplit) { Text("Try again") }
        }
        is SplitState.Done -> OutlinedButton(onClick = onSplit) { Text("Split again") }
        SplitState.Idle -> Button(onClick = onSplit, modifier = Modifier.fillMaxWidth()) { Text("Split") }
    }
}

@Composable
private fun ErrorCard(title: String, detail: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(detail)
        }
    }
}

private fun sizeLabel(bytes: Long): String =
    if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "%.0f MB".format(bytes / 1e6)

private fun shareVideos(ctx: Context, uris: List<Uri>) {
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    intent.setType("video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(intent, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
