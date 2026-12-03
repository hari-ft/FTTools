package com.pdns.switcher

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StatusSaverScreen(resumeTick: Int, onSplit: (Uri) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var folder by remember { mutableStateOf(StatusSaver.grantedFolder(ctx)) }
    var items by remember { mutableStateOf<List<StatusItem>?>(null) }
    var saved by remember { mutableStateOf(StatusSaver.savedNames(ctx)) }
    var showVideos by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Uri>()) }
    var preview by remember { mutableStateOf<StatusItem?>(null) }
    var wrongFolder by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null) return@rememberLauncherForActivityResult
        wrongFolder = !StatusSaver.isStatusFolder(tree)
        if (!wrongFolder) {
            StatusSaver.keepAccess(ctx, tree)
            folder = tree
        }
    }

    LaunchedEffect(folder, resumeTick, refreshTick) {
        val tree = folder ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) { runCatching { StatusSaver.list(ctx, tree) } }
        result.onSuccess { items = it; loadError = null }
            .onFailure { loadError = "Couldn't read the statuses folder. Allow access again." }
        saved = StatusSaver.savedNames(ctx)
    }

    fun save(list: List<StatusItem>) {
        scope.launch {
            val failures = withContext(Dispatchers.IO) {
                list.count { item -> runCatching { StatusSaver.save(ctx, item) }.isFailure }
            }
            saved = StatusSaver.savedNames(ctx)
            selected = emptySet()
            val done = list.size - failures
            val message = when {
                failures == 0 && done == 1 -> "Saved to ${StatusSaver.saveFolderLabel(list.first().isVideo)}"
                failures == 0 -> "Saved $done statuses"
                else -> "Saved $done, $failures failed"
            }
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun share(list: List<StatusItem>, toWhatsApp: Boolean) {
        try {
            ctx.startActivity(StatusSaver.shareIntent(list, toWhatsApp))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "WhatsApp isn't installed", Toast.LENGTH_SHORT).show()
        }
    }

    if (selected.isNotEmpty()) BackHandler { selected = emptySet() }

    val visible = items.orEmpty().filter { it.isVideo == showVideos }
    val chosen = items.orEmpty().filter { it.uri in selected }

    ToolScaffold(
        title = if (selected.isEmpty()) "Status saver" else "${selected.size} selected",
        tool = Tool.StatusSaver.takeIf { selected.isEmpty() },
        onBack = onBack,
        actions = {
            if (selected.isNotEmpty()) {
                IconButton(onClick = { share(chosen, toWhatsApp = false) }) { Icon(Icons.Default.Share, "Share selected") }
                IconButton(onClick = { save(chosen) }) { Icon(Icons.Default.Download, "Save selected") }
            } else if (folder != null) {
                IconButton(onClick = { refreshTick++ }) { Icon(Icons.Default.Refresh, "Refresh") }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (folder == null) {
                AccessCard(wrongFolder) { pickFolder.launch(StatusSaver.initialFolderUri) }
                return@Column
            }
            PrimaryTabRow(selectedTabIndex = if (showVideos) 1 else 0) {
                Tab(selected = !showVideos, onClick = { showVideos = false; selected = emptySet() }, text = {
                    Text("Photos (${items.orEmpty().count { !it.isVideo }})")
                })
                Tab(selected = showVideos, onClick = { showVideos = true; selected = emptySet() }, text = {
                    Text("Videos (${items.orEmpty().count { it.isVideo }})")
                })
            }
            when {
                loadError != null -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusCard("Can't read statuses", loadError!!)
                    Button(onClick = { pickFolder.launch(StatusSaver.initialFolderUri) }) { Text("Allow access again") }
                }
                items == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                visible.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    StatusCard(
                        "No ${if (showVideos) "videos" else "photos"} yet",
                        "Open statuses in WhatsApp first. Only statuses you've viewed in the last 24 hours appear here.",
                    )
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(visible, key = { it.uri.toString() }) { item ->
                        StatusTile(
                            item = item,
                            isSaved = item.name in saved,
                            isSelected = item.uri in selected,
                            onClick = {
                                if (selected.isEmpty()) preview = item
                                else selected = if (item.uri in selected) selected - item.uri else selected + item.uri
                            },
                            onLongClick = { selected = selected + item.uri },
                        )
                    }
                }
            }
        }
    }

    preview?.let { first ->
        StatusPreview(
            items = visible,
            startIndex = visible.indexOf(first).coerceAtLeast(0),
            saved = saved,
            onDismiss = { preview = null },
            onSave = { save(listOf(it)) },
            onRepost = { share(listOf(it), toWhatsApp = true) },
            onShare = { share(listOf(it), toWhatsApp = false) },
            onSplit = { preview = null; onSplit(it.uri) },
        )
    }
}

@Composable
private fun AccessCard(wrongFolder: Boolean, onAllow: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Allow access to WhatsApp statuses", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("WhatsApp keeps the statuses you've viewed in a hidden folder. Android needs your OK once to let FTTools read it.")
                Text("On the next screen, tap \"Use this folder\" and then \"Allow\".", style = MaterialTheme.typography.bodySmall)
                Button(onClick = onAllow) { Text("Allow access") }
            }
        }
        if (wrongFolder) {
            StatusCard(
                "That's not the statuses folder",
                "Pick Android › media › com.whatsapp › WhatsApp › Media › .Statuses. If it's missing, open a status in WhatsApp first.",
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StatusTile(item: StatusItem, isSaved: Boolean, isSelected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val sizePx = with(LocalDensity.current) { 160.dp.roundToPx() }
    val bitmap by produceState<Bitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) { StatusSaver.thumbnail(ctx, item, sizePx) }
    }
    Box(
        Modifier
            .aspectRatio(0.75f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (item.isVideo) {
            Icon(Icons.Default.PlayCircle, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(36.dp))
        }
        if (isSaved) {
            Icon(
                Icons.Default.DownloadDone,
                contentDescription = "Saved",
                tint = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(3.dp).size(16.dp),
            )
        }
        if (isSelected) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.White, RoundedCornerShape(50)).size(22.dp),
            )
        }
    }
}

@Composable
private fun StatusPreview(
    items: List<StatusItem>,
    startIndex: Int,
    saved: Set<String>,
    onDismiss: () -> Unit,
    onSave: (StatusItem) -> Unit,
    onRepost: (StatusItem) -> Unit,
    onShare: (StatusItem) -> Unit,
    onSplit: (StatusItem) -> Unit,
) {
    if (items.isEmpty()) return
    val pager = rememberPagerState(initialPage = startIndex) { items.size }
    var zoomed by remember { mutableStateOf(false) }
    val current = items[pager.currentPage.coerceIn(0, items.lastIndex)]
    val isSaved = current.name in saved

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Text(
                "${pager.currentPage + 1} / ${items.size}",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp),
            )
            HorizontalPager(
                state = pager,
                userScrollEnabled = !zoomed,
                beyondViewportPageCount = 1,
                key = { items[it].uri.toString() },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { page ->
                val item = items[page]
                val onScreen = page == pager.settledPage
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        !item.isVideo -> FullImage(item.uri, onZoomChanged = { if (onScreen) zoomed = it })
                        onScreen -> VideoPlayer(item.uri)
                        else -> VideoPoster(item)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                PreviewAction(if (isSaved) "Saved" else "Save", if (isSaved) Icons.Default.DownloadDone else Icons.Default.Download) { onSave(current) }
                PreviewAction("Repost", Icons.Default.Refresh) { onRepost(current) }
                PreviewAction("Share", Icons.Default.Share) { onShare(current) }
                if (current.isVideo) PreviewAction("Split", Icons.Default.ContentCut) { onSplit(current) }
            }
        }
    }
}

@Composable
private fun VideoPoster(item: StatusItem) {
    val ctx = LocalContext.current
    val sizePx = with(LocalDensity.current) { 160.dp.roundToPx() }
    val bitmap by produceState<Bitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) { StatusSaver.thumbnail(ctx, item, sizePx) }
    }
    bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
    Icon(Icons.Default.PlayCircle, null, tint = Color.White, modifier = Modifier.size(56.dp))
}

@Composable
private fun PreviewAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) { Icon(icon, contentDescription = label, tint = Color.White) }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun FullImage(uri: Uri, onZoomChanged: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val maxPx = with(LocalDensity.current) { 1600.dp.roundToPx() }.coerceAtMost(2400)
    val bitmap by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { StatusSaver.decodeImage(ctx, uri, maxPx) }.getOrNull() }
    }
    val image = bitmap ?: run {
        CircularProgressIndicator()
        return
    }
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun clamped(value: Offset, zoom: Float): Offset {
        val maxX = size.width * (zoom - 1) / 2
        val maxY = size.height * (zoom - 1) / 2
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    fun zoomAround(point: Offset, newScale: Float) {
        val fromCenter = point - Offset(size.width / 2f, size.height / 2f)
        offset = clamped(fromCenter - (fromCenter - offset) * (newScale / scale), newScale)
        scale = newScale
    }

    LaunchedEffect(scale > 1f) { onZoomChanged(scale > 1f) }

    Image(
        image.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(uri) {
                detectTapGestures(onDoubleTap = { tap ->
                    if (scale > 1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        zoomAround(tap, DOUBLE_TAP_ZOOM)
                    }
                })
            }
            .pointerInput(uri) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val twoFingers = event.changes.count { it.pressed } > 1
                        if (twoFingers || scale > 1f) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) zoomAround(event.calculateCentroid(), (scale * zoom).coerceIn(1f, MAX_ZOOM))
                            offset = clamped(offset + event.calculatePan(), scale)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

@Composable
private fun VideoPlayer(uri: Uri) {
    val ctx = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxSize())
}
