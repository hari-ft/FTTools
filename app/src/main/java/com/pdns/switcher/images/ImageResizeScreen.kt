package com.pdns.switcher.images

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdns.switcher.StatusCard
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ImageResizeScreen(sharedImages: List<android.net.Uri>, onSharedImagesUsed: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val vm: ImageResizeViewModel = viewModel()
    val items = vm.items
    val options = vm.options
    val run = vm.run
    val working = vm.working

    LaunchedEffect(sharedImages) {
        if (sharedImages.isNotEmpty()) {
            vm.add(sharedImages)
            onSharedImagesUsed()
        }
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { vm.add(it) }
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.add(it) }
    val canAskLocation = remember { ImageTools.declaresLocationPermission(ctx) }
    var locationGranted by remember { mutableStateOf(ImageTools.canReadLocation(ctx)) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        locationGranted = granted
        if (granted) vm.reloadAll()
    }

    ToolScaffold(title = Tool.ImageClean.title, onBack = onBack, tool = Tool.ImageClean) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        enabled = !working,
                        onClick = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    ) { Text("Select images") }
                    OutlinedButton(enabled = !working, onClick = { openFiles.launch(arrayOf("image/*")) }) { Text("Browse files") }
                    if (items.isNotEmpty()) {
                        TextButton(enabled = !working, onClick = vm::clear) { Text("Clear") }
                    }
                }
            }
            if (items.isEmpty()) {
                item {
                    StatusCard(
                        "No images selected",
                        "Pick one or more photos, or share them to FTTools from your gallery. Resize them and remove location and camera details.",
                    )
                }
                return@LazyColumn
            }
            if (canAskLocation && !locationGranted) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Location may be hidden", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Android hides photo locations from apps without the media location permission, so photos may show no location even when they have one.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            FilledTonalButton(onClick = { askLocation.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) }) { Text("Allow") }
                        }
                    }
                }
            }
            val withLocation = items.count { it.details?.location != null }
            item {
                StatusCard(
                    "${items.size} image${if (items.size == 1) "" else "s"}",
                    if (withLocation > 0) "$withLocation contain${if (withLocation == 1) "s" else ""} location" else "No location found",
                )
            }
            item { OptionsCard(options, items.firstNotNullOfOrNull { it.details?.dims }, !working, vm::updateOptions) }
            item { RunControls(run, items.any { it.details != null }, onStart = vm::start, onCancel = vm::cancel, onShare = { ImageTools.share(ctx, it) }) }
            items(items, key = { it.uri.toString() }) { item ->
                ImageCard(item, enabled = !working, onRemove = { vm.remove(item.uri) })
            }
        }
    }
}

@Composable
private fun OptionsCard(options: ResizeOptions, aspect: Dims?, enabled: Boolean, onChange: ((ResizeOptions) -> ResizeOptions) -> Unit) {
    var widthText by rememberSaveable { mutableStateOf(options.width?.toString().orEmpty()) }
    var heightText by rememberSaveable { mutableStateOf(options.height?.toString().orEmpty()) }
    var targetText by rememberSaveable { mutableStateOf(options.targetKb?.toString().orEmpty()) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Options", style = MaterialTheme.typography.titleMedium)
            OptionDropdown(
                label = "Size",
                options = SizeMode.entries,
                selected = options.mode,
                optionLabel = { it.label },
                onSelect = { mode -> onChange { it.copy(mode = mode) } },
                enabled = enabled,
            )
            when (options.mode) {
                SizeMode.Keep -> Unit
                SizeMode.Percent -> Column {
                    Text("${options.percent}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = options.percent.toFloat(),
                        onValueChange = { v -> onChange { it.copy(percent = v.roundToInt()) } },
                        valueRange = 10f..100f,
                        steps = 17,
                        enabled = enabled,
                    )
                }
                SizeMode.WidthHeight -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { text ->
                            widthText = text.filter(Char::isDigit).take(5)
                            val w = widthText.toIntOrNull()
                            if (options.lockAspect && w != null && aspect != null) {
                                val h = ImageMath.heightFor(w, aspect)
                                heightText = h.toString()
                                onChange { it.copy(width = w, height = h) }
                            } else {
                                onChange { it.copy(width = w) }
                            }
                        },
                        label = { Text("Width") },
                        singleLine = true,
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    IconToggleButton(
                        checked = options.lockAspect,
                        enabled = enabled,
                        onCheckedChange = { locked -> onChange { it.copy(lockAspect = locked) } },
                    ) {
                        Icon(
                            if (options.lockAspect) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = if (options.lockAspect) "Aspect ratio locked" else "Aspect ratio unlocked",
                        )
                    }
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { text ->
                            heightText = text.filter(Char::isDigit).take(5)
                            val h = heightText.toIntOrNull()
                            if (options.lockAspect && h != null && aspect != null) {
                                val w = ImageMath.widthFor(h, aspect)
                                widthText = w.toString()
                                onChange { it.copy(width = w, height = h) }
                            } else {
                                onChange { it.copy(height = h) }
                            }
                        },
                        label = { Text("Height") },
                        singleLine = true,
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                SizeMode.Longest -> OptionDropdown(
                    label = "Longest side",
                    options = ImageMath.LONGEST_PRESETS,
                    selected = options.longest,
                    optionLabel = { "$it px" },
                    onSelect = { px -> onChange { it.copy(longest = px) } },
                    enabled = enabled,
                )
                SizeMode.TargetSize -> OutlinedTextField(
                    value = targetText,
                    onValueChange = { text ->
                        targetText = text.filter(Char::isDigit).take(6)
                        onChange { it.copy(targetKb = targetText.toIntOrNull()?.takeIf { kb -> kb > 0 }) }
                    },
                    label = { Text("Target size (KB)") },
                    singleLine = true,
                    enabled = enabled,
                    isError = options.targetKb == null,
                    supportingText = { Text("Lowers quality first, then shrinks the image if needed") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (options.mode == SizeMode.WidthHeight) {
                Text(
                    if (options.lockAspect) "Each image fits inside this box, keeping its shape." else "Each image is stretched to exactly this size.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OptionDropdown(
                label = "Format",
                options = OutputFormat.entries,
                selected = options.format,
                optionLabel = { it.label },
                onSelect = { f -> onChange { it.copy(format = f) } },
                enabled = enabled,
            )
            if (options.format != OutputFormat.Png) {
                Column {
                    Text(
                        if (options.mode == SizeMode.TargetSize) "Highest quality ${options.quality}" else "Quality ${options.quality}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Slider(
                        value = options.quality.toFloat(),
                        onValueChange = { v -> onChange { it.copy(quality = v.roundToInt()) } },
                        valueRange = 10f..100f,
                        enabled = enabled,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Remove location and camera details", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (ImageMath.plan("image/jpeg", options) == ProcessPlan.LosslessStrip) "JPEG photos are cleaned without re-compressing"
                        else "Also removes the date taken",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = options.removeDetails,
                    enabled = enabled,
                    onCheckedChange = { on -> onChange { it.copy(removeDetails = on) } },
                )
            }
        }
    }
}

@Composable
private fun RunControls(run: ResizeRun, ready: Boolean, onStart: () -> Unit, onCancel: () -> Unit, onShare: (List<Uri>) -> Unit) {
    when (run) {
        is ResizeRun.Working -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Processing ${run.done + 1} of ${run.total}")
            LinearProgressIndicator(progress = { run.done.toFloat() / run.total }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        is ResizeRun.Done -> Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${run.saved.size} image${if (run.saved.size == 1) "" else "s"} saved",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text("Gallery folder: ${ImageTools.FOLDER}", style = MaterialTheme.typography.bodySmall)
                if (run.failed > 0) {
                    Text("${run.failed} failed, see below", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (run.saved.isNotEmpty()) {
                        Button(onClick = { onShare(run.saved) }) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Share all")
                        }
                    }
                    OutlinedButton(enabled = ready, onClick = onStart) { Text("Run again") }
                }
            }
        }
        ResizeRun.Idle -> Button(enabled = ready, onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Process and save") }
    }
}

@Composable
private fun ImageCard(item: ImageItem, enabled: Boolean, onRemove: () -> Unit) {
    val d = item.details
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                UriThumbnail(item.uri, Modifier.size(64.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(d?.name ?: "Reading…", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    when {
                        item.loadError != null -> Text(item.loadError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        d == null -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else -> Text(
                            listOfNotNull(d.sizeBytes?.let(ImageMath::formatBytes), d.dims?.label, d.formatLabel).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Rounded.Close, contentDescription = "Remove") }
            }
            if (d != null) {
                Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    d.location?.let { (lat, lon) ->
                        DetailRow(
                            Icons.Rounded.LocationOn,
                            "Location ${String.format(Locale.ROOT, "%.5f, %.5f", lat, lon)}",
                            highlight = true,
                        )
                    }
                    d.camera?.let { DetailRow(Icons.Rounded.CameraAlt, it) }
                    d.dateTaken?.let { DetailRow(Icons.Rounded.Event, "Taken $it") }
                    if (!d.hasPrivateDetails) DetailRow(Icons.Rounded.VerifiedUser, "No location or camera details found")
                }
            }
            item.result?.let { r ->
                Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Before ${listOfNotNull(r.beforeDims?.label, r.beforeBytes?.let(ImageMath::formatBytes)).joinToString(" · ")}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "After ${listOfNotNull(r.afterDims?.label, ImageMath.formatBytes(r.afterBytes)).joinToString(" · ")}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        listOfNotNull(r.savedName, r.note).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item.failure?.let {
                Text("Failed: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(end = 8.dp))
            }
        }
    }
}

@Composable
private fun DetailRow(icon: ImageVector, text: String, highlight: Boolean = false) {
    val color = if (highlight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
