package com.pdns.switcher.device

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

private val PixelColours = listOf(
    "Black" to Color.Black,
    "White" to Color.White,
    "Red" to Color.Red,
    "Green" to Color.Green,
    "Blue" to Color.Blue,
    "Grey" to Color(0xFF808080),
)

private val StrokeColours = listOf(
    Color(0xFF1E88E5), Color(0xFFE53935), Color(0xFF43A047), Color(0xFFFB8C00),
    Color(0xFF8E24AA), Color(0xFF00ACC1), Color(0xFFD81B60), Color(0xFF6D4C41),
)

private const val GRID_COLUMNS = 8

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        val keptOn = view.keepScreenOn
        view.keepScreenOn = true
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (previousBehavior != null) controller.systemBarsBehavior = previousBehavior
            view.keepScreenOn = keptOn
        }
    }
}

@Composable
fun DeadPixelTest(onClose: () -> Unit) {
    ImmersiveMode()
    var index by rememberSaveable { mutableIntStateOf(0) }
    var showHint by remember { mutableStateOf(true) }
    LaunchedEffect(index) {
        showHint = true
        delay(1_500)
        showHint = false
    }
    val (name, colour) = PixelColours[index]
    Box(
        Modifier
            .fillMaxSize()
            .background(colour)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (index < PixelColours.lastIndex) index++ else onClose()
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(showHint, enter = fadeIn(), exit = fadeOut()) {
            Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$name  ${index + 1} of ${PixelColours.size}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (index < PixelColours.lastIndex) "Tap for the next colour, back to stop" else "Tap or go back to finish",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
fun TouchTest(onClose: () -> Unit) {
    ImmersiveMode()
    var gridMode by rememberSaveable { mutableStateOf(false) }
    val strokes = remember { ArrayList<ArrayList<Offset>>() }
    val live = remember { HashMap<PointerId, ArrayList<Offset>>() }
    val filled = remember { HashSet<Int>() }
    var tick by remember { mutableIntStateOf(0) }
    var pointers by remember { mutableIntStateOf(0) }
    var mostPointers by remember { mutableIntStateOf(0) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val rows = DeviceMath.gridRows(size.width, size.height, GRID_COLUMNS)

    fun clear() {
        strokes.clear()
        live.clear()
        filled.clear()
        mostPointers = 0
        tick++
    }

    val background = MaterialTheme.colorScheme.background
    val gridLine = MaterialTheme.colorScheme.outlineVariant
    val fillColour = MaterialTheme.colorScheme.primary

    Box(Modifier.fillMaxSize().background(background)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .onSizeChanged {
                    if (it != size) {
                        size = it
                        filled.clear()
                        tick++
                    }
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val w = this.size.width
                            val h = this.size.height
                            val gridRows = DeviceMath.gridRows(w, h, GRID_COLUMNS)
                            event.changes.forEach { c ->
                                if (c.pressed) {
                                    val path = live.getOrPut(c.id) { ArrayList<Offset>().also { strokes.add(it) } }
                                    path.add(c.position)
                                    DeviceMath.gridCell(c.position.x, c.position.y, w, h, GRID_COLUMNS, gridRows)?.let { filled.add(it) }
                                } else {
                                    live.remove(c.id)
                                }
                                c.consume()
                            }
                            pointers = event.changes.count { it.pressed }
                            if (pointers > mostPointers) mostPointers = pointers
                            tick++
                        }
                    }
                },
        ) {
            tick
            if (gridMode) {
                val cw = this.size.width / GRID_COLUMNS
                val ch = this.size.height / rows
                filled.forEach { cell ->
                    val r = cell / GRID_COLUMNS
                    val c = cell % GRID_COLUMNS
                    drawRect(fillColour.copy(alpha = 0.55f), Offset(c * cw, r * ch), Size(cw, ch))
                }
                for (c in 1 until GRID_COLUMNS) drawLine(gridLine, Offset(c * cw, 0f), Offset(c * cw, this.size.height), 2f)
                for (r in 1 until rows) drawLine(gridLine, Offset(0f, r * ch), Offset(this.size.width, r * ch), 2f)
            } else {
                strokes.forEachIndexed { i, points ->
                    val colour = StrokeColours[i % StrokeColours.size]
                    if (points.size == 1) {
                        drawCircle(colour, 6.dp.toPx(), points[0])
                    } else if (points.size > 1) {
                        val path = Path().apply {
                            moveTo(points[0].x, points[0].y)
                            for (p in 1 until points.size) lineTo(points[p].x, points[p].y)
                        }
                        drawPath(path, colour, style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
            live.values.forEach { points ->
                points.lastOrNull()?.let { drawCircle(fillColour.copy(alpha = 0.3f), 36.dp.toPx(), it) }
            }
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
            modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 12.dp),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                tick
                Text("Touching now: $pointers · most at once: $mostPointers", style = MaterialTheme.typography.titleSmall)
                if (gridMode) {
                    val total = GRID_COLUMNS * rows
                    Text("${filled.size.coerceAtMost(total)} of $total squares filled", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Draw anywhere with one or more fingers", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            FilledTonalButton(onClick = { gridMode = !gridMode; tick++ }) { Text(if (gridMode) "Draw" else "Grid") }
            OutlinedButton(onClick = ::clear) { Text("Clear") }
            Button(onClick = onClose) { Text("Done") }
        }
    }
}
