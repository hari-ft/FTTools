package com.pdns.switcher.storage

import android.app.Activity
import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdns.switcher.StatusCard
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CleanupTab(val label: String) { Overview("Overview"), Large("Large files"), Duplicates("Duplicates") }

@Composable
fun StorageCleanupScreen(resumeTick: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val vm: StorageCleanupViewModel = viewModel()
    val scope = rememberCoroutineScope()
    var access by remember { mutableStateOf(StorageScanner.hasAccess(ctx)) }
    var tab by rememberSaveable { mutableStateOf(CleanupTab.Overview) }
    var confirming by remember { mutableStateOf(false) }
    var legacyDenied by remember { mutableStateOf(false) }

    LaunchedEffect(resumeTick) { access = StorageScanner.hasAccess(ctx) }
    LaunchedEffect(access) { if (access) vm.scanIfNeeded() }

    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = StorageScanner.hasAccess(ctx)
        legacyDenied = !access
    }
    val trashLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        vm.onTrashResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(vm.trashRequest) {
        val sender = vm.trashRequest ?: return@LaunchedEffect
        vm.trashLaunched()
        try {
            trashLauncher.launch(IntentSenderRequest.Builder(sender).build())
        } catch (e: ActivityNotFoundException) {
            vm.onTrashResult(false)
        }
    }

    val selection = when (tab) {
        CleanupTab.Large -> vm.largeSelection
        CleanupTab.Duplicates -> vm.duplicateSelection
        CleanupTab.Overview -> emptySet()
    }
    val selectedFiles = remember(selection, vm.largeFiles, vm.exactGroups, vm.similarGroups) { vm.filesFor(selection) }
    val selectedBytes = selectedFiles.sumOf { it.size }

    fun clearSelection() = when (tab) {
        CleanupTab.Large -> vm.clearLarge()
        CleanupTab.Duplicates -> vm.clearDuplicates()
        CleanupTab.Overview -> Unit
    }

    if (selection.isNotEmpty() && tab == CleanupTab.Large) BackHandler { clearSelection() }

    fun open(file: ScannedFile) {
        scope.launch {
            val intent = withContext(Dispatchers.IO) { StorageScanner.viewIntent(ctx, file) }
            if (intent == null) {
                Toast.makeText(ctx, "No app can open this file here", Toast.LENGTH_SHORT).show()
                return@launch
            }
            try {
                ctx.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(ctx, "No app can open this file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    ToolScaffold(
        title = if (selection.isEmpty()) Tool.StorageCleanup.title else "${selection.size} selected",
        tool = Tool.StorageCleanup.takeIf { selection.isEmpty() },
        onBack = onBack,
        actions = {
            if (selection.isNotEmpty()) {
                if (tab == CleanupTab.Large) {
                    IconButton(onClick = { vm.selectAllLarge() }) { Icon(Icons.Rounded.SelectAll, "Select all shown") }
                }
                IconButton(onClick = { clearSelection() }) { Icon(Icons.Rounded.Clear, "Clear selection") }
            } else if (access && !vm.scanning && !vm.deleting) {
                IconButton(onClick = { vm.scan() }) { Icon(Icons.Rounded.Refresh, "Rescan") }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!access) {
                AccessCard(legacyDenied) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        if (!StorageScanner.openAccessSettings(ctx)) {
                            Toast.makeText(ctx, "Couldn't open the access screen", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        legacyLauncher.launch(StorageScanner.legacyPermissions)
                    }
                }
                return@Column
            }
            when (val phase = vm.phase) {
                ScanPhase.Idle -> IdleCard { vm.scan() }
                ScanPhase.Walking -> ScanningCard(vm) { vm.cancelScan() }
                is ScanPhase.Failed -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusCard("The scan stopped", phase.message)
                    Button(onClick = { vm.scan() }) { Text("Scan again") }
                }
                ScanPhase.Done -> {
                    PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                        CleanupTab.entries.forEach { t ->
                            Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label, maxLines = 1) })
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            CleanupTab.Overview -> OverviewTab(vm)
                            CleanupTab.Large -> LargeFilesTab(vm, onOpen = ::open)
                            CleanupTab.Duplicates -> DuplicatesTab(vm, onOpen = ::open)
                        }
                    }
                    if (tab != CleanupTab.Overview && (selection.isNotEmpty() || vm.deleting)) {
                        DeleteBar(selection.size, selectedBytes, vm.deleting) { confirming = true }
                    }
                }
            }
        }
    }

    if (confirming) {
        val fullGroups = if (tab == CleanupTab.Duplicates) vm.groupsFullySelected(selection) else 0
        ConfirmDialog(
            files = selectedFiles,
            fullGroups = fullGroups,
            onDismiss = { confirming = false },
            onConfirm = {
                confirming = false
                vm.delete(selection)
            },
        )
    }
}

@Composable
private fun AccessCard(legacyDenied: Boolean, onAllow: () -> Unit) {
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Allow access to all files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "To find large files and duplicate photos, FTTools needs to see every file in your phone's storage, " +
                        "not only photos and videos. Android calls this \"All files access\".",
                )
                Text(
                    "Even with it, Android keeps every app's private Android/data and Android/obb folders off-limits, so those aren't scanned.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Nothing is deleted until you review the files and confirm.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (Build.VERSION.SDK_INT >= 30) {
                    Text("On the next screen, turn on \"Allow access to manage all files\", then come back.", style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = onAllow) { Text("Allow access") }
            }
        }
        if (legacyDenied) {
            StatusCard("Storage access wasn't granted", "Allow storage access for FTTools in the app's settings to scan your files.")
        }
    }
}

@Composable
private fun IdleCard(onScan: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusCard("Scan your storage", "Finds the largest files and duplicate photos. Nothing is deleted until you review and confirm.")
        Button(onClick = onScan) { Text("Scan storage") }
    }
}

@Composable
private fun ScanningCard(vm: StorageCleanupViewModel, onCancel: () -> Unit) {
    val progress by vm.progress.collectAsState()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Section("Scanning storage") {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Text("${progress.folders} folders · ${progress.files} files", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                progress.currentFolder.ifEmpty { "Starting…" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

@Composable
private fun MessageCard(vm: StorageCleanupViewModel) {
    val text = vm.message ?: return
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = { vm.message = null }) { Icon(Icons.Rounded.Close, "Dismiss") }
        }
    }
}

@Composable
private fun OverviewTab(vm: StorageCleanupViewModel) {
    val summary = vm.summary
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "message") { MessageCard(vm) }
        item(key = "total") {
            Section(null) {
                Text(CleanupLogic.formatSize(summary.totalBytes), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "in ${summary.totalFiles} files across ${summary.folders} folders",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val large = vm.largeFiles.count { it.size >= SizeThreshold.Mb50.bytes }
                val exact = vm.exactGroups
                Text(
                    buildString {
                        append("$large files over 50 MB")
                        if (exact != null) {
                            val freeable = exact.sumOf { it.eachSize * (it.files.size - 1) }
                            append(" · ${exact.size} sets of duplicate photos (${CleanupLogic.formatSize(freeable)} can be freed)")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item(key = "categories") {
            Section("By type") {
                val rows = FileCategory.entries.map { it to (summary.bytesByCategory[it] ?: 0L) }.filter { it.second > 0 }.sortedByDescending { it.second }
                rows.forEachIndexed { i, (cat, bytes) ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    BarRow(cat.label, "${summary.filesByCategory[cat] ?: 0} files", bytes, summary.totalBytes, categoryIcon(cat))
                }
                if (rows.isEmpty()) Text("No files found", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item(key = "folders") {
            Section("By folder", "Top-level folders, largest first") {
                val rows = summary.bytesByFolder.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(12)
                rows.forEachIndexed { i, (folder, bytes) ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    BarRow(folder, null, bytes, summary.totalBytes, null)
                }
                if (rows.isEmpty()) Text("No files found", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item(key = "note") {
            Text(
                "Apps' private Android/data and Android/obb folders can't be read by any app, so their size isn't included.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun BarRow(label: String, detail: String?, bytes: Long, total: Long, icon: ImageVector?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(CleanupLogic.formatSize(bytes), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth(),
            drawStopIndicator = {},
        )
    }
}

@Composable
private fun LargeFilesTab(vm: StorageCleanupViewModel, onOpen: (ScannedFile) -> Unit) {
    val shown = vm.visibleLarge
    val selection = vm.largeSelection
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "message") { MessageCard(vm) }
        item(key = "choices") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    Dropdown("Larger than", SizeThreshold.entries, vm.threshold, { it.label }) { vm.threshold = it }
                }
                Box(Modifier.weight(1f)) {
                    Dropdown("Type", listOf<FileCategory?>(null) + FileCategory.entries, vm.categoryFilter, { it?.label ?: "All types" }) {
                        vm.categoryFilter = it
                    }
                }
            }
        }
        item(key = "count") {
            Text(
                "${shown.size} ${if (shown.size == 1) "file" else "files"} · ${CleanupLogic.formatSize(shown.sumOf { it.size })}" +
                    if (shown.isNotEmpty()) " · long-press to select" else "",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        if (shown.isEmpty()) {
            item(key = "empty") { StatusCard("No large files", "Nothing over ${vm.threshold.label} matches this filter.") }
        }
        items(shown, key = { it.path }) { file ->
            val selected = file.path in selection
            LargeFileRow(
                file = file,
                selected = selected,
                onClick = { if (selection.isEmpty()) onOpen(file) else vm.toggleLarge(file.path) },
                onLongClick = { vm.toggleLarge(file.path) },
                onCheck = { vm.toggleLarge(file.path) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LargeFileRow(file: ScannedFile, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onCheck: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        ),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FileThumb(file, 52.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    file.folder,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${CleanupLogic.formatSize(file.size)} · ${CleanupLogic.formatDate(file.modified)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Checkbox(checked = selected, onCheckedChange = { onCheck() })
        }
    }
}

@Composable
private fun FileThumb(file: ScannedFile, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState(StorageScanner.cachedThumbnail(file, px), file.path) {
        if (value == null && file.isVisual) value = withContext(Dispatchers.IO) { StorageScanner.thumbnail(file, px) }
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(remember(bmp) { bmp.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (file.category == FileCategory.Videos) {
                Icon(Icons.Rounded.PlayCircle, null, tint = Color.White, modifier = Modifier.size(size * 0.45f))
            }
        } else {
            Icon(categoryIcon(file.category), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun categoryIcon(category: FileCategory): ImageVector = when (category) {
    FileCategory.Images -> Icons.Rounded.Image
    FileCategory.Videos -> Icons.Rounded.Videocam
    FileCategory.Audio -> Icons.Rounded.AudioFile
    FileCategory.Documents -> Icons.Rounded.Description
    FileCategory.Apks -> Icons.Rounded.Android
    FileCategory.Archives -> Icons.Rounded.Archive
    FileCategory.Other -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

@Composable
private fun DuplicatesTab(vm: StorageCleanupViewModel, onOpen: (ScannedFile) -> Unit) {
    val exact = vm.exactGroups
    val similar = vm.similarGroups
    val selection = vm.duplicateSelection
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "message") { MessageCard(vm) }
        item(key = "controls") {
            Section(null) {
                Dropdown("Which copy to keep", KeepRule.entries, vm.keepRule, { it.label }) { vm.changeKeepRule(it) }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Similar photos", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            "Also find near-identical shots, such as bursts or resized copies",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = vm.similarEnabled, onCheckedChange = { vm.setSimilar(it) })
                }
            }
        }
        val exactProgress = vm.exactProgress
        when {
            exactProgress != null -> item(key = "exact-progress") { WorkCard("Checking photos for duplicates", exactProgress) }
            exact == null -> item(key = "exact-stopped") { StatusCard("Duplicate check stopped", "Tap Rescan at the top to check again.") }
            exact.isEmpty() -> item(key = "exact-none") { StatusCard("No duplicate photos", "No photo has an exact copy elsewhere on your phone.") }
            else -> {
                item(key = "exact-head") {
                    val freeable = exact.sumOf { it.eachSize * (it.files.size - 1) }
                    GroupHeader(
                        "Exact duplicates",
                        "${exact.size} sets · ${CleanupLogic.formatSize(freeable)} can be freed. Extra copies are selected; tap a photo to change, long-press to open.",
                    )
                }
                groupItems("exact", exact, selection, vm, onOpen, showKeep = true)
            }
        }
        if (vm.similarEnabled) {
            val similarProgress = vm.similarProgress
            when {
                similarProgress != null -> item(key = "similar-progress") { WorkCard("Comparing photos", similarProgress) }
                similar == null -> Unit
                similar.isEmpty() -> item(key = "similar-none") { StatusCard("No similar photos", "No other near-identical photos were found.") }
                else -> {
                    item(key = "similar-head") {
                        GroupHeader("Similar photos", "${similar.size} sets. Nothing is selected here; tap the ones you want to delete.")
                    }
                    groupItems("similar", similar, selection, vm, onOpen, showKeep = false)
                }
            }
        }
    }
}

private fun LazyListScope.groupItems(
    prefix: String,
    groups: List<DuplicateGroup>,
    selection: Set<String>,
    vm: StorageCleanupViewModel,
    onOpen: (ScannedFile) -> Unit,
    showKeep: Boolean,
) {
    items(groups, key = { "$prefix:${it.key}" }) { group ->
        val chosen = group.files.count { it.path in selection }
        val sizes = if (group.files.all { it.size == group.eachSize }) "${CleanupLogic.formatSize(group.eachSize)} each"
        else CleanupLogic.formatSize(group.files.sumOf { it.size })
        Section("${group.files.size} copies · $sizes", if (chosen > 0) "$chosen selected to delete" else "None selected") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(group.files, key = { it.path }) { file ->
                    PhotoTile(
                        file = file,
                        selected = file.path in selection,
                        keep = showKeep && file.path !in selection,
                        onClick = { vm.toggleDuplicate(file.path) },
                        onLongClick = { onOpen(file) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(file: ScannedFile, selected: Boolean, keep: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val px = with(LocalDensity.current) { 110.dp.roundToPx() }
    val bitmap by produceState<Bitmap?>(StorageScanner.cachedThumbnail(file, px), file.path) {
        if (value == null) value = withContext(Dispatchers.IO) { StorageScanner.thumbnail(file, px) }
    }
    Column(Modifier.width(110.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(10.dp)) else Modifier)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(remember(bmp) { bmp.asImageBitmap() }, contentDescription = file.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
            }
            if (selected) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = "Selected to delete",
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(MaterialTheme.colorScheme.error, RoundedCornerShape(50)).padding(3.dp).size(16.dp),
                )
            } else if (keep) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                ) {
                    Text("Keep", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
        Text(file.folder, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(CleanupLogic.formatDate(file.modified), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GroupHeader(title: String, detail: String) {
    Column(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WorkCard(title: String, progress: WorkProgress) {
    Section(title) {
        if (progress.total > 0) {
            LinearProgressIndicator(
                progress = { (progress.done.toFloat() / progress.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text("${progress.done} of ${progress.total} photos", style = MaterialTheme.typography.bodySmall)
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun DeleteBar(count: Int, bytes: Long, deleting: Boolean, onDelete: () -> Unit) {
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (deleting) "Deleting…" else "$count selected · ${CleanupLogic.formatSize(bytes)}",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            if (deleting) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            } else {
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Delete")
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(files: List<ScannedFile>, fullGroups: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val bytes = files.sumOf { it.size }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
        title = { Text("Delete ${files.size} ${if (files.size == 1) "file" else "files"}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${CleanupLogic.formatSize(bytes)} will be freed.", fontWeight = FontWeight.SemiBold)
                Text(
                    if (Build.VERSION.SDK_INT >= 30) "Photos, videos and audio go to the trash, where they can be restored for 30 days. Android will ask you to allow it. Other files are deleted for good."
                    else "Files are deleted for good.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (fullGroups > 0) {
                    Text(
                        "Every copy of $fullGroups ${if (fullGroups == 1) "photo is" else "photos are"} selected, so none will be kept.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                files.sortedByDescending { it.size }.take(4).forEach {
                    Text("${it.name} · ${CleanupLogic.formatSize(it.size)}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (files.size > 4) Text("and ${files.size - 4} more", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Section(title: String?, subtitle: String? = null, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Dropdown(label: String, options: List<T>, selected: T, optionLabel: (T) -> String, onSelect: (T) -> Unit) {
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
                    text = { Text(optionLabel(option), fontWeight = if (option == selected) FontWeight.SemiBold else FontWeight.Normal) },
                    trailingIcon = if (option == selected) {
                        { Icon(Icons.Rounded.Check, contentDescription = "Selected") }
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
