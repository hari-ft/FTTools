package com.pdns.switcher.pdf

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pdns.switcher.StatusCard
import com.pdns.switcher.Tool
import com.pdns.switcher.ToolScaffold
import com.pdns.switcher.images.ImageMath
import com.pdns.switcher.images.OptionDropdown
import com.pdns.switcher.images.UriThumbnail

@Composable
fun ImagesToPdfScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val vm: ImagesToPdfViewModel = viewModel()
    val pages = vm.pages
    val options = vm.options
    val run = vm.run
    val working = vm.working

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { vm.add(it) }
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.add(it) }

    ToolScaffold(title = Tool.ImagesToPdf.title, onBack = onBack, tool = Tool.ImagesToPdf) { pad ->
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
                    ) { Text("Add images") }
                    OutlinedButton(enabled = !working, onClick = { openFiles.launch(arrayOf("image/*")) }) { Text("Browse files") }
                    if (pages.isNotEmpty()) {
                        TextButton(enabled = !working, onClick = vm::clear) { Text("Clear") }
                    }
                }
            }
            if (pages.isEmpty()) {
                item { StatusCard("No images added", "Add photos to turn them into a PDF, one image per page.") }
                return@LazyColumn
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Options", style = MaterialTheme.typography.titleMedium)
                        OptionDropdown(
                            label = "Page size",
                            options = PageSize.entries,
                            selected = options.pageSize,
                            optionLabel = { it.label },
                            onSelect = { vm.options = options.copy(pageSize = it) },
                            enabled = !working,
                        )
                        OptionDropdown(
                            label = "Margin",
                            options = PageMargin.entries,
                            selected = options.margin,
                            optionLabel = { it.label },
                            onSelect = { vm.options = options.copy(margin = it) },
                            enabled = !working,
                        )
                        OptionDropdown(
                            label = "Quality",
                            options = PdfQuality.entries,
                            selected = options.quality,
                            optionLabel = { "${it.label} · up to ${it.longEdgePx} px" },
                            onSelect = { vm.options = options.copy(quality = it) },
                            enabled = !working,
                        )
                        OutlinedTextField(
                            value = vm.fileName,
                            onValueChange = { vm.fileName = it.take(100) },
                            label = { Text("File name") },
                            suffix = { Text(".pdf") },
                            singleLine = true,
                            enabled = !working,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item { BuildControls(run, pages.size, onBuild = vm::build, onCancel = vm::cancel, onOpen = { PdfMaker.open(ctx, it) }, onShare = { PdfMaker.share(ctx, it) }) }
            item {
                Text("${pages.size} page${if (pages.size == 1) "" else "s"}", style = MaterialTheme.typography.titleMedium)
            }
            itemsIndexed(pages) { index, uri ->
                PageRow(
                    uri = uri,
                    number = index + 1,
                    enabled = !working,
                    canMoveUp = index > 0,
                    canMoveDown = index < pages.lastIndex,
                    onUp = { vm.move(index, -1) },
                    onDown = { vm.move(index, 1) },
                    onRemove = { vm.remove(index) },
                )
            }
        }
    }
}

@Composable
private fun BuildControls(run: PdfRun, pageCount: Int, onBuild: () -> Unit, onCancel: () -> Unit, onOpen: (Uri) -> Unit, onShare: (Uri) -> Unit) {
    when (run) {
        is PdfRun.Working -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (run.done < run.total) "Adding page ${run.done + 1} of ${run.total}" else "Writing PDF…")
            LinearProgressIndicator(progress = { run.done.toFloat() / run.total }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        is PdfRun.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Couldn't make the PDF", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(run.message)
                }
            }
            Button(onClick = onBuild) { Text("Try again") }
        }
        is PdfRun.Done -> Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            val r = run.result
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${r.pages} page${if (r.pages == 1) "" else "s"} · ${ImageMath.formatBytes(r.bytes)} · saved to ${PdfMaker.FOLDER}",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (r.loweredForMemory) {
                    Text(
                        "Images were limited to ${r.longEdgePx} px so this many pages fit in memory.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onOpen(r.uri) }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open")
                    }
                    OutlinedButton(onClick = { onShare(r.uri) }) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share")
                    }
                }
                TextButton(onClick = onBuild) { Text("Make again") }
            }
        }
        PdfRun.Idle -> Button(onClick = onBuild, enabled = pageCount > 0, modifier = Modifier.fillMaxWidth()) {
            Text("Create PDF")
        }
    }
}

@Composable
private fun PageRow(
    uri: Uri,
    number: Int,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            UriThumbnail(uri, Modifier.size(56.dp))
            Text("Page $number", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp).weight(1f))
            IconButton(enabled = enabled && canMoveUp, onClick = onUp) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move page $number up")
            }
            IconButton(enabled = enabled && canMoveDown, onClick = onDown) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move page $number down")
            }
            IconButton(enabled = enabled, onClick = onRemove) {
                Icon(Icons.Rounded.Close, contentDescription = "Remove page $number")
            }
        }
    }
}
