package com.pdns.switcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class SplitPartType(val key: String, val mime: String) {
    VIDEO("video", "video/mp4"),
    AUDIO("audio", "audio/mp4");

    companion object {
        fun fromKey(key: String?): SplitPartType = entries.firstOrNull { it.key == key } ?: VIDEO
    }
}

enum class SplitKind(val key: String) {
    SPLIT("split"),
    SEPARATE("separate");

    companion object {
        fun fromKey(key: String?): SplitKind = entries.firstOrNull { it.key == key } ?: SPLIT
    }
}

data class SplitPart(
    val file: String,
    val durationUs: Long,
    val bytes: Long,
    val savedUri: String?,
    val type: SplitPartType = SplitPartType.VIDEO,
)

data class SplitRecord(
    val id: String,
    val source: String,
    val createdAt: Long,
    val limitS: Int,
    val lossless: Boolean,
    val parts: List<SplitPart>,
    val kind: SplitKind = SplitKind.SPLIT,
    val transient: Boolean = false,
) {
    val totalBytes: Long get() = parts.sumOf { it.bytes }
}

object SplitHistory {
    val KEEP_OPTIONS = listOf(1, 3, 5, 10)
    const val DEFAULT_KEEP = 5
    private const val META = "meta.json"
    private const val PREFS = "video_splitter"
    private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.forLanguageTag("en-IN"))

    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    private fun root(ctx: Context) = File(ctx.filesDir, "splits")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun newDir(ctx: Context, id: String): File = File(root(ctx), id).apply { mkdirs() }

    fun dir(ctx: Context, record: SplitRecord) = File(root(ctx), record.id)

    fun file(ctx: Context, record: SplitRecord, part: SplitPart) = File(dir(ctx, record), part.file)

    fun keepCount(ctx: Context): Int = prefs(ctx).getInt("history_keep", DEFAULT_KEEP)

    fun setKeepCount(ctx: Context, count: Int) {
        prefs(ctx).edit().putInt("history_keep", count).apply()
        prune(ctx)
    }

    fun historyOn(ctx: Context): Boolean = prefs(ctx).getBoolean("history_on", true)

    fun turnOn(ctx: Context) {
        prefs(ctx).edit().putBoolean("history_on", true).apply()
        all(ctx).filter { it.transient }.forEach { write(ctx, it.copy(transient = false)) }
        prune(ctx)
        _changes.value += 1
    }

    fun turnOff(ctx: Context, clearExisting: Boolean, currentId: String?) {
        prefs(ctx).edit().putBoolean("history_on", false).apply()
        if (clearExisting) {
            all(ctx).forEach { record ->
                if (record.id == currentId) write(ctx, record.copy(transient = true)) else dir(ctx, record).deleteRecursively()
            }
        }
        _changes.value += 1
    }

    fun list(ctx: Context): List<SplitRecord> = all(ctx).filter { !it.transient }

    private fun all(ctx: Context): List<SplitRecord> =
        root(ctx).listFiles { f -> f.isDirectory }.orEmpty()
            .mapNotNull { read(it) }
            .sortedByDescending { it.createdAt }

    fun exists(ctx: Context, record: SplitRecord): Boolean = File(dir(ctx, record), META).exists()

    fun isTransient(ctx: Context, record: SplitRecord): Boolean = read(dir(ctx, record))?.transient ?: record.transient

    fun save(ctx: Context, record: SplitRecord) {
        write(ctx, record)
        prune(ctx)
        _changes.value += 1
    }

    private fun write(ctx: Context, record: SplitRecord) {
        val parts = JSONArray()
        record.parts.forEach { p ->
            parts.put(
                JSONObject()
                    .put("file", p.file)
                    .put("durationUs", p.durationUs)
                    .put("bytes", p.bytes)
                    .put("savedUri", p.savedUri ?: "")
                    .put("type", p.type.key)
            )
        }
        val json = JSONObject()
            .put("id", record.id)
            .put("source", record.source)
            .put("createdAt", record.createdAt)
            .put("limitS", record.limitS)
            .put("lossless", record.lossless)
            .put("kind", record.kind.key)
            .put("transient", record.transient)
            .put("parts", parts)
        File(dir(ctx, record), META).writeText(json.toString())
    }

    fun delete(ctx: Context, record: SplitRecord) {
        dir(ctx, record).deleteRecursively()
        _changes.value += 1
    }

    fun clear(ctx: Context) {
        list(ctx).forEach { dir(ctx, it).deleteRecursively() }
        _changes.value += 1
    }

    fun discard(dir: File) {
        dir.deleteRecursively()
    }

    fun dropTransient(ctx: Context, keepId: String?, includeUnfinished: Boolean) {
        root(ctx).listFiles { f -> f.isDirectory && f.name != keepId }.orEmpty().forEach { folder ->
            val record = read(folder)
            val stale = includeUnfinished && System.currentTimeMillis() - folder.lastModified() > 60_000L
            if (record?.transient == true || (record == null && stale)) folder.deleteRecursively()
        }
        _changes.value += 1
    }

    private fun prune(ctx: Context) {
        val keep = keepCount(ctx)
        val kept = list(ctx)
        if (kept.size > keep) kept.drop(keep).forEach { dir(ctx, it).deleteRecursively() }
        root(ctx).listFiles { f -> f.isDirectory && !File(f, META).exists() && System.currentTimeMillis() - f.lastModified() > 86_400_000L }
            .orEmpty().forEach { it.deleteRecursively() }
    }

    private fun read(dir: File): SplitRecord? = runCatching {
        val json = JSONObject(File(dir, META).readText())
        val parts = json.getJSONArray("parts")
        SplitRecord(
            id = json.getString("id"),
            source = json.getString("source"),
            createdAt = json.getLong("createdAt"),
            limitS = json.getInt("limitS"),
            lossless = json.getBoolean("lossless"),
            parts = (0 until parts.length()).map { i ->
                val p = parts.getJSONObject(i)
                SplitPart(
                    p.getString("file"),
                    p.getLong("durationUs"),
                    p.getLong("bytes"),
                    p.optString("savedUri").ifBlank { null },
                    SplitPartType.fromKey(p.optString("type")),
                )
            },
            kind = SplitKind.fromKey(json.optString("kind")),
            transient = json.optBoolean("transient", false),
        )
    }.getOrNull()

    fun contentUri(ctx: Context, file: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)

    fun saveToGallery(ctx: Context, record: SplitRecord, indexes: List<Int>): SplitRecord {
        val folder = VideoSplitter.folderName(record.source)
        val parts = record.parts.mapIndexed { i, part ->
            if (i !in indexes || part.savedUri != null) part
            else part.copy(
                savedUri = VideoSplitter.publish(ctx, file(ctx, record, part), folder, publishName(record, part), part.type).toString()
            )
        }
        val updated = record.copy(parts = parts, transient = isTransient(ctx, record))
        save(ctx, updated)
        return updated
    }

    internal fun publishName(record: SplitRecord, part: SplitPart): String =
        if (record.kind == SplitKind.SEPARATE) "${VideoSplitter.folderName(record.source)}-${part.file}" else part.file

    internal fun shareMime(types: Collection<SplitPartType>): String = types.distinct().singleOrNull()?.mime ?: "*/*"

    internal fun savedLabel(types: Collection<SplitPartType>, folder: String): String =
        types.distinct().sortedBy { it.ordinal }.joinToString(" and ") { type ->
            when (type) {
                SplitPartType.VIDEO -> "Movies/FTTools/$folder"
                SplitPartType.AUDIO -> "Music/FTTools/$folder"
            }
        }

    fun share(ctx: Context, record: SplitRecord, indexes: List<Int>) {
        val parts = indexes.map { record.parts[it] }
        val uris = parts.map { contentUri(ctx, file(ctx, record, it)) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        val mime = shareMime(parts.map { it.type })
        intent.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val title = if (mime == SplitPartType.AUDIO.mime) "Share audio" else if (mime == SplitPartType.VIDEO.mime) "Share video" else "Share"
        ctx.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun dateLabel(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateFormat).replace("AM", "am").replace("PM", "pm")

    fun sizeLabel(bytes: Long): String =
        if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "%.1f MB".format(bytes / 1e6)
}

private fun partTitle(record: SplitRecord, part: SplitPart, index: Int): String =
    if (record.kind == SplitKind.SEPARATE) {
        if (part.type == SplitPartType.AUDIO) "Audio only" else "Video only, no sound"
    } else {
        "Part ${index + 1}"
    }

private fun recordSummary(record: SplitRecord): String =
    if (record.kind == SplitKind.SEPARATE) "Video and audio" else "${record.parts.size} parts"

@Composable
fun SplitRecordCard(record: SplitRecord, startExpanded: Boolean, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember(record) { mutableStateOf(record) }
    var expanded by remember(record.id) { mutableStateOf(startExpanded) }
    var playing by remember { mutableStateOf<Pair<File, SplitPartType>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun saveParts(indexes: List<Int>) {
        scope.launch {
            val types = indexes.map { current.parts[it].type }
            val result = withContext(Dispatchers.IO) { runCatching { SplitHistory.saveToGallery(ctx, current, indexes) } }
            result.getOrNull()?.let { current = it }
            Toast.makeText(
                ctx,
                result.fold(
                    { "Saved to ${SplitHistory.savedLabel(types, VideoSplitter.folderName(current.source))}" },
                    { "Couldn't save: ${it.message ?: it.javaClass.simpleName}" },
                ),
                Toast.LENGTH_SHORT,
            ).show()
            onChanged()
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(current.source, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${SplitHistory.dateLabel(current.createdAt)} · ${recordSummary(current)} · ${SplitHistory.sizeLabel(current.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, contentDescription = "Remove") }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                current.parts.forEachIndexed { i, part ->
                    val title = partTitle(current, part, i)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("$title · ${VideoSplitter.label(part.durationUs)}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                SplitHistory.sizeLabel(part.bytes) + if (part.savedUri != null) " · saved" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { playing = SplitHistory.file(ctx, current, part) to part.type }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play $title")
                        }
                        IconButton(onClick = { SplitHistory.share(ctx, current, listOf(i)) }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share $title")
                        }
                        IconButton(onClick = { saveParts(listOf(i)) }, enabled = part.savedUri == null) {
                            Icon(
                                if (part.savedUri != null) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                contentDescription = if (part.savedUri != null) "$title saved" else "Save $title",
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { SplitHistory.share(ctx, current, current.parts.indices.toList()) }) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (current.parts.size == 2 && current.kind == SplitKind.SEPARATE) "Share both" else "Share all")
                    }
                    FilledTonalButton(
                        onClick = { saveParts(current.parts.indices.toList()) },
                        enabled = current.parts.any { it.savedUri == null },
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                current.parts.all { it.savedUri != null } -> "All saved"
                                current.kind == SplitKind.SEPARATE -> "Save both"
                                else -> "Save all"
                            }
                        )
                    }
                }
            }
        }
    }

    playing?.let { (file, type) -> PartPlayer(file, type) { playing = null } }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Remove?") },
            text = { Text("These files are deleted from FTTools. Copies you saved to the gallery or music stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    SplitHistory.delete(ctx, current)
                    VideoSplitter.forgetIfDeleted(ctx)
                    onChanged()
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PartPlayer(file: File, type: SplitPartType, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val player = remember(file) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    val audio = type == SplitPartType.AUDIO
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (audio) {
                Icon(
                    Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(96.dp).align(Alignment.Center),
                )
            }
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        this.player = player
                        if (audio) {
                            controllerShowTimeoutMs = 0
                            controllerHideOnTouch = false
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitHistorySection(refreshKey: Int, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val changes by SplitHistory.changes.collectAsState()
    val splitState by VideoSplitter.state.collectAsState()
    var records by remember { mutableStateOf<List<SplitRecord>>(emptyList()) }
    var keep by remember { mutableIntStateOf(SplitHistory.keepCount(ctx)) }
    var historyOn by remember { mutableStateOf(SplitHistory.historyOn(ctx)) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }
    LaunchedEffect(refreshKey, changes) {
        records = withContext(Dispatchers.IO) { SplitHistory.list(ctx) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("History", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (historyOn) "Keep history · last $keep · ${SplitHistory.sizeLabel(records.sumOf { it.totalBytes })}"
                    else "Keep history is off · results are deleted when you leave them",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = historyOn,
                onCheckedChange = { on ->
                    if (on) {
                        historyOn = true
                        SplitHistory.turnOn(ctx)
                        onChanged()
                    } else if (records.isEmpty()) {
                        historyOn = false
                        SplitHistory.turnOff(ctx, clearExisting = false, currentId = null)
                        onChanged()
                    } else {
                        confirmOff = true
                    }
                },
            )
        }
        if (historyOn) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton(onClick = { menuOpen = true }) { Text("Keep $keep") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        SplitHistory.KEEP_OPTIONS.forEach { n ->
                            DropdownMenuItem(
                                text = { Text("Keep last $n" + if (n == SplitHistory.DEFAULT_KEEP) " · default" else "") },
                                onClick = {
                                    menuOpen = false
                                    keep = n
                                    SplitHistory.setKeepCount(ctx, n)
                                    onChanged()
                                },
                            )
                        }
                    }
                }
                TextButton(onClick = { confirmClear = true }, enabled = records.isNotEmpty()) { Text("Clear") }
            }
            if (records.isEmpty()) {
                Text(
                    "Splits and separated videos appear here, ready to play, share or save.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            records.forEach { record ->
                key(record.id) { SplitRecordCard(record, startExpanded = false, onChanged = onChanged) }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear history?") },
            text = { Text("All files kept in FTTools history are deleted. Copies you saved to the gallery or music stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    SplitHistory.clear(ctx)
                    VideoSplitter.forgetIfDeleted(ctx)
                    onChanged()
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }

    if (confirmOff) {
        fun turnOff(clear: Boolean) {
            confirmOff = false
            historyOn = false
            SplitHistory.turnOff(ctx, clearExisting = clear, currentId = (splitState as? SplitState.Done)?.record?.id)
            onChanged()
        }
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text("Turn off history?") },
            text = {
                Text(
                    "New results won't be kept after you leave them. Also delete the ${records.size} kept in history now? " +
                        "Copies you saved to the gallery or music stay."
                )
            },
            confirmButton = { TextButton(onClick = { turnOff(clear = true) }) { Text("Delete them") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmOff = false }) { Text("Cancel") }
                    TextButton(onClick = { turnOff(clear = false) }) { Text("Keep them") }
                }
            },
        )
    }
}
