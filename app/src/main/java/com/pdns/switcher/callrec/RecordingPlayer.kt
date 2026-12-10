package com.pdns.switcher.callrec

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import java.io.File

@Stable
class RecordingPlayerState internal constructor(private val player: ExoPlayer) {
    var current by mutableStateOf<CallRecording?>(null)
        private set
    var playing by mutableStateOf(false)
        internal set
    var position by mutableLongStateOf(0L)
        private set
    var duration by mutableLongStateOf(0L)
        private set

    fun play(recording: CallRecording) {
        if (current?.path == recording.path) {
            toggle()
            return
        }
        current = recording
        position = 0L
        duration = recording.lengthMs ?: 0L
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(recording.path))))
        player.prepare()
        player.play()
    }

    fun toggle() {
        if (current == null) return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun stop() {
        if (current == null) return
        player.pause()
        player.seekTo(0)
        position = 0L
    }

    fun close() {
        player.stop()
        player.clearMediaItems()
        current = null
        playing = false
        position = 0L
        duration = 0L
    }

    fun pause() {
        player.pause()
    }

    fun seekBy(deltaMs: Long) {
        if (current == null) return
        val max = duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        seekTo((player.currentPosition + deltaMs).coerceIn(0L, max))
    }

    fun seekTo(ms: Long) {
        if (current == null) return
        player.seekTo(ms.coerceAtLeast(0L))
        position = ms.coerceAtLeast(0L)
    }

    internal fun sync() {
        position = player.currentPosition.coerceAtLeast(0L)
        val d = player.duration
        if (d > 0) duration = d
        playing = player.isPlaying
    }
}

@Composable
fun rememberRecordingPlayer(): RecordingPlayerState {
    val ctx = LocalContext.current
    val player = remember { ExoPlayer.Builder(ctx).build() }
    val state = remember(player) { RecordingPlayerState(player) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                state.playing = isPlaying
                state.sync()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                state.sync()
            }

            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(ctx, "Couldn't play this recording", Toast.LENGTH_SHORT).show()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(state.current) {
        while (state.current != null) {
            state.sync()
            delay(250)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { state.pause() }
    return state
}

@Composable
fun RecordingPlayerPanel(state: RecordingPlayerState, title: String, subtitle: String) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val total = state.duration.coerceAtLeast(1L)
    val shown = if (dragging) dragValue.toLong() else state.position.coerceAtMost(total)
    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { state.close() }) { Icon(Icons.Rounded.Close, contentDescription = "Close player") }
            }
            Slider(
                value = shown.toFloat(),
                onValueChange = {
                    dragging = true
                    dragValue = it
                },
                onValueChangeFinished = {
                    state.seekTo(dragValue.toLong())
                    dragging = false
                },
                valueRange = 0f..total.toFloat(),
                modifier = Modifier.padding(end = 10.dp),
            )
            Row(Modifier.fillMaxWidth().padding(end = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(RecordingMatcher.lengthLabel(shown), style = MaterialTheme.typography.labelMedium)
                Text(
                    if (state.duration > 0) RecordingMatcher.lengthLabel(state.duration) else "--:--",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(end = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { state.seekBy(-5_000L) }) { Icon(Icons.Rounded.Replay5, contentDescription = "Back 5 seconds") }
                FilledIconButton(onClick = { state.toggle() }, modifier = Modifier.size(56.dp)) {
                    Icon(
                        if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.playing) "Pause" else "Play",
                        modifier = Modifier.size(30.dp),
                    )
                }
                IconButton(onClick = { state.stop() }) { Icon(Icons.Rounded.Stop, contentDescription = "Stop") }
                IconButton(onClick = { state.seekBy(5_000L) }) { Icon(Icons.Rounded.Forward5, contentDescription = "Forward 5 seconds") }
            }
        }
    }
}
