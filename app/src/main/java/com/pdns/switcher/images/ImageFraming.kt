package com.pdns.switcher.images

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WidthHeightControls(
    options: ResizeOptions,
    source: Dims?,
    sourceUri: Uri?,
    imageCount: Int,
    enabled: Boolean,
    onChange: ((ResizeOptions) -> ResizeOptions) -> Unit,
) {
    var widthText by rememberSaveable { mutableStateOf(options.width?.toString().orEmpty()) }
    var heightText by rememberSaveable { mutableStateOf(options.height?.toString().orEmpty()) }

    fun commit(next: ResizeOptions) {
        widthText = next.width?.toString().orEmpty()
        heightText = next.height?.toString().orEmpty()
        onChange { next }
    }

    fun withOriginalShape(next: ResizeOptions): ResizeOptions {
        val shape = source ?: return next
        return when {
            next.width != null -> next.copy(height = ImageMath.heightFor(next.width, shape))
            next.height != null -> next.copy(width = ImageMath.widthFor(next.height, shape))
            else -> next
        }
    }

    fun withTypedRatio(next: ResizeOptions): ResizeOptions {
        val w = next.width ?: return next
        val h = next.height ?: return next
        val shape = ImageMath.reduced(Dims(w, h))
        return next.copy(ratio = Ratio(shape.width, shape.height))
    }

    fun pickAspect(choice: AspectChoice) {
        val next = options.copy(aspect = choice)
        commit(if (choice == AspectChoice.Original) withOriginalShape(next) else withTypedRatio(next))
    }

    fun pickRatio(ratio: Ratio) {
        val next = options.copy(aspect = AspectChoice.Custom, ratio = ratio)
        commit(
            when {
                next.width != null -> next.copy(height = ImageMath.heightFor(next.width, ratio.dims))
                next.height != null -> next.copy(width = ImageMath.widthFor(next.height, ratio.dims))
                else -> next
            },
        )
    }

    fun type(text: String, isWidth: Boolean) {
        val digits = text.filter(Char::isDigit).take(5)
        val value = digits.toIntOrNull()?.takeIf { it > 0 }
        if (isWidth) widthText = digits else heightText = digits
        val typed = if (isWidth) options.copy(width = value) else options.copy(height = value)
        if (options.aspect == AspectChoice.Original && value != null) {
            val linked = withOriginalShape(if (isWidth) typed.copy(height = null) else typed.copy(width = null))
            if (isWidth) heightText = linked.height?.toString().orEmpty() else widthText = linked.width?.toString().orEmpty()
            onChange { linked }
        } else {
            val next = withTypedRatio(typed)
            onChange { next }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OptionDropdown(
            label = "Aspect ratio",
            options = AspectChoice.entries,
            selected = options.aspect,
            optionLabel = { it.label },
            onSelect = ::pickAspect,
            enabled = enabled,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = widthText,
                onValueChange = { type(it, isWidth = true) },
                label = { Text("Width (px)") },
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            Text("×", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = heightText,
                onValueChange = { type(it, isWidth = false) },
                label = { Text("Height (px)") },
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        if (options.aspect == AspectChoice.Custom) {
            val shown = source?.let { ImageMath.targetDims(it, options) }
            val matched = shown?.let { ImageMath.matchingPreset(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImageMath.RATIO_PRESETS.forEach { preset ->
                    FilterChip(
                        selected = preset == matched,
                        enabled = enabled,
                        onClick = { pickRatio(preset) },
                        label = { Text(preset.label) },
                    )
                }
            }
        }
        val frame = source?.let { ImageMath.targetDims(it, options) }
        if (frame != null) {
            Text(
                "${if (imageCount > 1) "First image: " else "Output: "}${frame.label} px · ratio ${ImageMath.ratioLabel(frame)}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (options.aspect != AspectChoice.Original) {
            OptionDropdown(
                label = "When the shape differs",
                options = FitMode.entries,
                selected = options.fit,
                optionLabel = { it.label },
                onSelect = { fit -> onChange { it.copy(fit = fit) } },
                enabled = enabled,
            )
            if (options.fit == FitMode.Pad) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Fill", style = MaterialTheme.typography.bodyMedium)
                    PadColor.entries.forEach { color ->
                        FilterChip(
                            selected = options.padColor == color,
                            enabled = enabled,
                            onClick = { onChange { it.copy(padColor = color) } },
                            label = { Text(color.label) },
                        )
                    }
                }
                if (options.padColor == PadColor.Transparent) {
                    Hint("Transparent works for PNG and WebP output; JPEG output is filled with white.")
                }
            }
            if (source != null && frame != null && sourceUri != null && ImageMath.framed(source, options)) {
                AlignmentEditor(sourceUri, source, frame, options, enabled) { align -> onChange { it.copy(align = align) } }
            }
        }
        Hint(
            when {
                options.aspect == AspectChoice.Original -> "Typing one side fills in the other from the photo's shape."
                options.fit == FitMode.Crop -> "Images with a different shape are cropped to fill the frame."
                options.fit == FitMode.Pad -> "Images with a different shape fit inside the frame; the space around is filled."
                else -> "Images are stretched to exactly this size."
            } + if (imageCount > 1 && options.aspect != AspectChoice.Original && options.fit != FitMode.Stretch) {
                " The same position is used for every image."
            } else {
                ""
            },
        )
    }
}

@Composable
private fun AlignmentEditor(uri: Uri, source: Dims, frame: Dims, options: ResizeOptions, enabled: Boolean, onAlign: (Align) -> Unit) {
    val slack = ImageMath.imageFrame(source, frame.width.toFloat(), frame.height.toFloat(), options.fit, options.align)
    val movesX = abs(frame.width - slack.width) > 1f
    val movesY = abs(frame.height - slack.height) > 1f
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(if (options.fit == FitMode.Crop) "Drag the picture to choose which part is kept." else "Drag the picture to choose where it sits.")
        AlignmentFrame(uri, source, frame, options, enabled, onAlign)
        if (movesX) {
            AlignButtons("Across", listOf("Left", "Center", "Right"), options.align.x, enabled) { x -> onAlign(options.align.copy(x = x)) }
        }
        if (movesY) {
            AlignButtons("Up/down", listOf("Top", "Middle", "Bottom"), options.align.y, enabled) { y -> onAlign(options.align.copy(y = y)) }
        }
    }
}

@Composable
private fun AlignmentFrame(uri: Uri, source: Dims, frame: Dims, options: ResizeOptions, enabled: Boolean, onAlign: (Align) -> Unit) {
    val image = rememberUriBitmap(uri, 720)
    val latestAlign by rememberUpdatedState(options.align)
    val emit by rememberUpdatedState(onAlign)
    val fit = options.fit
    val outline = MaterialTheme.colorScheme.primary
    val fill = when {
        fit != FitMode.Pad -> MaterialTheme.colorScheme.surfaceVariant
        options.padColor == PadColor.White -> Color.White
        options.padColor == PadColor.Black -> Color.Black
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Box(Modifier.fillMaxWidth().heightIn(max = 280.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .aspectRatio(frame.width.toFloat() / frame.height)
                .clipToBounds()
                .pointerInput(source, frame, fit, enabled) {
                    if (!enabled) return@pointerInput
                    var current = latestAlign
                    detectDragGestures(onDragStart = { current = latestAlign }) { change, drag ->
                        change.consume()
                        val placed = ImageMath.imageFrame(source, size.width.toFloat(), size.height.toFloat(), fit, current)
                        current = Align(
                            ImageMath.nudge(current.x, drag.x, size.width - placed.width),
                            ImageMath.nudge(current.y, drag.y, size.height - placed.height),
                        )
                        emit(current)
                    }
                },
        ) {
            drawRect(fill)
            val placed = ImageMath.imageFrame(source, size.width, size.height, fit, options.align)
            image?.let {
                drawImage(
                    image = it,
                    dstOffset = IntOffset(placed.left.roundToInt(), placed.top.roundToInt()),
                    dstSize = IntSize(placed.width.roundToInt().coerceAtLeast(1), placed.height.roundToInt().coerceAtLeast(1)),
                )
            }
            drawRect(outline, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

@Composable
private fun AlignButtons(label: String, names: List<String>, value: Float, enabled: Boolean, onPick: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(60.dp))
        listOf(0f, 0.5f, 1f).zip(names).forEach { (position, name) ->
            FilterChip(
                selected = abs(value - position) < 0.01f,
                enabled = enabled,
                onClick = { onPick(position) },
                label = { Text(name) },
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun OutputPreviewDialog(state: PreviewState, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val index: Int
    val count: Int
    val name: String
    when (state) {
        PreviewState.Hidden -> return
        is PreviewState.Loading -> { index = state.index; count = state.count; name = state.name }
        is PreviewState.Ready -> { index = state.index; count = state.count; name = state.name }
        is PreviewState.Failed -> { index = state.index; count = state.count; name = state.name }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = if (count > 1) {
            {
                Row {
                    TextButton(enabled = index > 0, onClick = { onPick(index - 1) }) { Text("Previous") }
                    TextButton(enabled = index < count - 1, onClick = { onPick(index + 1) }) { Text("Next") }
                }
            }
        } else {
            null
        },
        title = { Text("Output preview") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (count > 1) "${index + 1} of $count · $name" else name,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 360.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    when (state) {
                        is PreviewState.Loading -> CircularProgressIndicator()
                        is PreviewState.Ready -> {
                            val bitmap = remember(state.output.image) { state.output.image.asImageBitmap() }
                            Image(
                                bitmap,
                                contentDescription = "Output preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            )
                        }
                        is PreviewState.Failed -> Text(
                            "Couldn't make a preview: ${state.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        PreviewState.Hidden -> Unit
                    }
                }
                if (state is PreviewState.Ready) {
                    val output = state.output
                    Text(
                        listOfNotNull(
                            output.dims?.let { "${it.label} px" },
                            (if (output.sizeIsEstimate) "about " else "") + ImageMath.formatBytes(output.bytes),
                            output.formatLabel,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    output.note?.let { Hint(it) }
                }
            }
        },
    )
}
