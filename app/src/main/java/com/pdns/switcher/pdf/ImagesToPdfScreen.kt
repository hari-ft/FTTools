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
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
                OptionsCard(
                    options = options,
                    estimate = vm.estimate,
                    fileName = vm.fileName,
                    enabled = !working,
                    onOptions = vm::changeOptions,
                    onFileName = { vm.fileName = it.take(100) },
                )
            }
            item {
                BuildControls(
                    run = run,
                    pageCount = pages.size,
                    estimate = vm.estimate.bytes,
                    onBuild = vm::build,
                    onCancel = vm::cancel,
                    onPreview = vm::showPreview,
                    onSave = vm::save,
                    onShareDraft = { PdfMaker.shareDraft(ctx, it) },
                    onOpen = { PdfMaker.open(ctx, it) },
                    onShare = { PdfMaker.share(ctx, it) },
                )
            }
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

    if (vm.previewOpen) {
        val draft = when (run) {
            is PdfRun.Ready -> run.draft
            is PdfRun.Done -> run.draft
            else -> null
        }
        if (draft != null) {
            val saved = (run as? PdfRun.Done)?.result
            PdfPreviewDialog(
                draft = draft,
                estimate = vm.estimate.bytes,
                savedResult = saved,
                saving = (run as? PdfRun.Ready)?.saving == true,
                onDismiss = vm::hidePreview,
                onSave = vm::save,
                onShare = { if (saved != null) PdfMaker.share(ctx, saved.uri) else PdfMaker.shareDraft(ctx, draft) },
                onOpenSaved = { saved?.let { PdfMaker.open(ctx, it.uri) } },
            )
        }
    }
}

@Composable
private fun OptionsCard(
    options: PdfOptions,
    estimate: PdfEstimate,
    fileName: String,
    enabled: Boolean,
    onOptions: (PdfOptions) -> Unit,
    onFileName: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Options", style = MaterialTheme.typography.titleMedium)
            OptionDropdown(
                label = "Page size",
                options = PageSize.entries,
                selected = options.pageSize,
                optionLabel = { it.label },
                onSelect = { onOptions(options.copy(pageSize = it)) },
                enabled = enabled,
            )
            OptionDropdown(
                label = "Margin",
                options = PageMargin.entries,
                selected = options.margin,
                optionLabel = { it.label },
                onSelect = { onOptions(options.copy(margin = it)) },
                enabled = enabled,
            )
            Text("Reduce file size", style = MaterialTheme.typography.titleSmall)
            OptionDropdown(
                label = "Max image resolution",
                options = ImageResolution.entries,
                selected = options.resolution,
                optionLabel = { it.label },
                onSelect = { onOptions(options.copy(resolution = it)) },
                enabled = enabled,
            )
            OptionDropdown(
                label = "Image quality",
                options = PdfQuality.entries,
                selected = options.quality,
                optionLabel = { "${it.label} · JPEG ${it.jpegQuality}" },
                onSelect = { onOptions(options.copy(quality = it)) },
                enabled = enabled,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Grayscale", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Black and white pages, a little smaller",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = options.grayscale,
                    enabled = enabled,
                    onCheckedChange = { onOptions(options.copy(grayscale = it)) },
                )
            }
            EstimateLine(estimate)
            OutlinedTextField(
                value = fileName,
                onValueChange = onFileName,
                label = { Text("File name") },
                suffix = { Text(".pdf") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun EstimateLine(estimate: PdfEstimate) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val bytes = estimate.bytes
        val text = when {
            bytes == null && estimate.calculating -> "Estimating size…"
            bytes == null -> "Size estimate unavailable"
            estimate.sampled < estimate.pages -> "Estimated size ≈ ${ImageMath.formatBytes(bytes)} (from ${estimate.sampled} of ${estimate.pages} pages)"
            else -> "Estimated size ≈ ${ImageMath.formatBytes(bytes)}"
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (estimate.calculating) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun BuildControls(
    run: PdfRun,
    pageCount: Int,
    estimate: Long?,
    onBuild: () -> Unit,
    onCancel: () -> Unit,
    onPreview: () -> Unit,
    onSave: () -> Unit,
    onShareDraft: (PdfDraft) -> Unit,
    onOpen: (Uri) -> Unit,
    onShare: (Uri) -> Unit,
) {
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
        is PdfRun.Ready -> ResultCard(
            title = run.draft.name,
            detail = "${pagesText(run.draft.pages)} · ${ImageMath.formatBytes(run.draft.bytes)}" +
                (estimate?.let { " (estimated ${ImageMath.formatBytes(it)})" } ?: "") + " · not saved yet",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !run.saving, onClick = onSave) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (run.saving) "Saving…" else "Save")
                }
                OutlinedButton(enabled = !run.saving, onClick = { onShareDraft(run.draft) }) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !run.saving, onClick = onPreview) { Text("Preview") }
                TextButton(enabled = !run.saving, onClick = onBuild) { Text("Make again") }
            }
        }
        is PdfRun.Done -> ResultCard(
            title = run.result.name,
            detail = "${pagesText(run.result.pages)} · ${ImageMath.formatBytes(run.result.bytes)} · saved to ${PdfMaker.FOLDER}",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onOpen(run.result.uri) }) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open")
                }
                OutlinedButton(onClick = { onShare(run.result.uri) }) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onPreview) { Text("Preview") }
                TextButton(onClick = onBuild) { Text("Make again") }
            }
        }
        PdfRun.Idle -> Button(onClick = onBuild, enabled = pageCount > 0, modifier = Modifier.fillMaxWidth()) {
            Text("Create and preview PDF")
        }
    }
}

@Composable
private fun ResultCard(title: String, detail: String, actions: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall)
            actions()
        }
    }
}

private fun pagesText(count: Int): String = "$count page${if (count == 1) "" else "s"}"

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
