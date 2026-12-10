package com.pdns.switcher.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val TONE_RATE = 48_000
private const val TONE_HZ = 1_000.0
private const val TONE_MS = 1_500
private const val MIC_RATE = 16_000
private const val CLIP_SECONDS = 5

enum class ToneTarget(val label: String) { Left("left speaker"), Right("right speaker"), Both("both speakers"), Earpiece("earpiece") }

object TonePlayer {
    private fun track(attributes: AudioAttributes, channelMask: Int, samples: ShortArray): AudioTrack {
        val t = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(TONE_RATE)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        t.write(samples, 0, samples.size)
        return t
    }

    private fun outputDevice(am: AudioManager, type: Int): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == type }

    suspend fun play(ctx: Context, target: ToneTarget) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val mono = DeviceMath.tone(TONE_RATE, TONE_HZ, TONE_MS)
        if (target == ToneTarget.Earpiece) playEarpiece(am, mono) else playSpeaker(am, mono, target)
    }

    private suspend fun playSpeaker(am: AudioManager, mono: ShortArray, target: ToneTarget) {
        val samples = DeviceMath.stereo(mono, left = target != ToneTarget.Right, right = target != ToneTarget.Left)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val t = track(attrs, AudioFormat.CHANNEL_OUT_STEREO, samples)
        try {
            outputDevice(am, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)?.let { t.setPreferredDevice(it) }
            t.play()
            delay(TONE_MS + 150L)
        } finally {
            runCatching { t.stop() }
            t.release()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun playEarpiece(am: AudioManager, mono: ShortArray) {
        val previousMode = am.mode
        val previousSpeaker = am.isSpeakerphoneOn
        var track: AudioTrack? = null
        try {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                    ?.let { am.setCommunicationDevice(it) }
            } else {
                am.isSpeakerphoneOn = false
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val t = track(attrs, AudioFormat.CHANNEL_OUT_MONO, mono)
            track = t
            outputDevice(am, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)?.let { t.setPreferredDevice(it) }
            t.play()
            delay(TONE_MS + 150L)
        } finally {
            track?.let {
                runCatching { it.stop() }
                it.release()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { am.clearCommunicationDevice() }
            else runCatching { am.isSpeakerphoneOn = previousSpeaker }
            runCatching { am.mode = previousMode }
        }
    }

    suspend fun playClip(samples: ShortArray, count: Int) {
        if (count <= 0) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(MIC_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(count * 2)
            .build()
        try {
            t.write(samples, 0, count)
            t.play()
            delay(count * 1000L / MIC_RATE + 200)
        } finally {
            runCatching { t.stop() }
            t.release()
        }
    }
}

@Composable
fun SpeakerTest() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf<ToneTarget?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun play(target: ToneTarget) {
        job?.cancel()
        job = scope.launch {
            playing = target
            try {
                withContext(Dispatchers.Default) { TonePlayer.play(ctx, target) }
            } catch (e: IllegalStateException) {
                android.widget.Toast.makeText(ctx, "Couldn't play the tone", android.widget.Toast.LENGTH_SHORT).show()
            } catch (e: UnsupportedOperationException) {
                android.widget.Toast.makeText(ctx, "Couldn't play the tone", android.widget.Toast.LENGTH_SHORT).show()
            } catch (e: IllegalArgumentException) {
                android.widget.Toast.makeText(ctx, "Couldn't play the tone", android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                if (playing == target) playing = null
            }
        }
    }

    Section("Loudspeaker", "Plays a 1 kHz beep for 1.5 seconds. Turn the media volume up. Many phones use the earpiece as the second stereo speaker, so hold the phone sideways to hear left and right.") {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { play(ToneTarget.Left) }, modifier = Modifier.weight(1f)) { Text("Left") }
            FilledTonalButton(onClick = { play(ToneTarget.Right) }, modifier = Modifier.weight(1f)) { Text("Right") }
            Button(onClick = { play(ToneTarget.Both) }, modifier = Modifier.weight(1f)) { Text("Both") }
        }
    }
    Section("Earpiece", "Plays the beep through the earpiece used for calls. Hold the phone to your ear; the call volume applies.") {
        Button(onClick = { play(ToneTarget.Earpiece) }, modifier = Modifier.padding(top = 8.dp)) { Text("Play on earpiece") }
    }
    Text(
        playing?.let { "Playing on the ${it.label}…" } ?: "Tap a button to play the tone.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private class Clip {
    val samples = ShortArray(MIC_RATE * CLIP_SECONDS)
    @Volatile var count = 0
    @Volatile var recording = false
}

@SuppressLint("MissingPermission")
@Composable
fun MicrophoneTest(resumeTick: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun hasPermission() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasPermission()) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asked = true
    }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.RECORD_AUDIO) }
    LaunchedEffect(resumeTick) { granted = hasPermission() }

    if (!granted) {
        Section("Microphone access needed", "The microphone test needs permission to record audio. Nothing is saved or sent anywhere: the 5-second clip stays in memory and is gone when you leave the test.") {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { launcher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow") }
                if (asked) OutlinedButton(onClick = { openAppSettings(ctx) }) { Text("App settings") }
            }
            if (asked) {
                Text(
                    "If Android no longer shows the prompt, open App settings › Permissions › Microphone and choose Allow.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        return
    }

    val clip = remember { Clip() }
    var db by remember { mutableFloatStateOf(DeviceMath.SILENCE_DB.toFloat()) }
    var peak by remember { mutableFloatStateOf(DeviceMath.SILENCE_DB.toFloat()) }
    var recordedSamples by remember { mutableIntStateOf(0) }
    var recording by remember { mutableStateOf(false) }
    var playingBack by remember { mutableStateOf(false) }
    var micError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(granted) {
        withContext(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) {
                micError = "This phone can't record at the test's format."
                return@withContext
            }
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.MIC, MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2)
            } catch (e: Exception) {
                micError = "Couldn't open the microphone."
                return@withContext
            }
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                micError = "Couldn't open the microphone. Another app may be using it."
                return@withContext
            }
            val buf = ShortArray(MIC_RATE / 20)
            try {
                rec.startRecording()
                micError = null
                while (isActive) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) {
                        delay(20)
                        continue
                    }
                    val level = DeviceMath.dbfs(DeviceMath.rms(buf, n)).toFloat()
                    db = level
                    peak = if (level > peak) level else (peak - 0.5f).coerceAtLeast(level)
                    if (clip.recording) {
                        val take = minOf(n, clip.samples.size - clip.count)
                        System.arraycopy(buf, 0, clip.samples, clip.count, take)
                        clip.count += take
                        recordedSamples = clip.count
                        if (clip.count >= clip.samples.size) {
                            clip.recording = false
                            recording = false
                        }
                    }
                }
            } catch (e: IllegalStateException) {
                micError = "The microphone stopped unexpectedly."
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
        }
    }

    Section("Live level", "Speak, clap or tap near the bottom of the phone. The bar should jump.") {
        LinearProgressIndicator(
            progress = { DeviceMath.meterFraction(db.toDouble()) },
            modifier = Modifier.fillMaxWidth().height(14.dp).padding(top = 8.dp),
            drawStopIndicator = {},
        )
        InfoRow("Level", String.format(Locale.US, "%.0f dB", db))
        InfoRow("Peak", String.format(Locale.US, "%.0f dB", peak), last = true)
        Text(
            "0 dB is the loudest the microphone can take; quiet rooms sit around -60 dB.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        micError?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        }
    }

    Section("Record and play back", "Records 5 seconds, then plays it through the loudspeaker so you can hear how the microphone sounds.") {
        if (recording) {
            LinearProgressIndicator(
                progress = { recordedSamples.toFloat() / clip.samples.size },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                drawStopIndicator = {},
            )
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !recording && !playingBack && micError == null,
                onClick = {
                    clip.count = 0
                    recordedSamples = 0
                    recording = true
                    clip.recording = true
                },
            ) { Text(if (recording) "Recording…" else "Record 5 s") }
            FilledTonalButton(
                enabled = !recording && !playingBack && recordedSamples > 0,
                onClick = {
                    scope.launch {
                        playingBack = true
                        try {
                            withContext(Dispatchers.Default) { TonePlayer.playClip(clip.samples, clip.count) }
                        } catch (e: IllegalStateException) {
                            micError = "Couldn't play the recording."
                        } catch (e: UnsupportedOperationException) {
                            micError = "Couldn't play the recording."
                        } finally {
                            playingBack = false
                        }
                    }
                },
            ) { Text(if (playingBack) "Playing…" else "Play back") }
        }
    }
}
