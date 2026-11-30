package com.pdns.switcher

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil

data class VideoInfo(
    val uri: Uri,
    val name: String,
    val durationUs: Long,
    val sizeBytes: Long?,
    val bitrate: Int?,
    val rotation: Int,
    val losslessTracks: List<Int>?,
    val keyframesUs: List<Long>,
    val reEncodeReason: String?,
)

data class Piece(val startUs: Long, val endUs: Long) {
    val durationUs get() = endUs - startUs
}

data class SplitPlan(val pieces: List<Piece>, val lossless: Boolean, val reEncodeReason: String?)

sealed interface SplitState {
    data object Idle : SplitState
    data class Working(val piece: Int, val total: Int, val fraction: Float, val lossless: Boolean) : SplitState
    data class Done(val outputs: List<Uri>, val folder: String, val lossless: Boolean) : SplitState
    data class Failed(val message: String) : SplitState
}

object VideoSplitter {
    const val MIN_LIMIT_S = 5
    const val MAX_LIMIT_S = 600
    internal const val RE_ENCODE_MARGIN_US = 100_000L
    private const val SAMPLE_BUFFER_BYTES = 8 * 1024 * 1024
    private val MP4_VIDEO = setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_MPEG4, MediaFormat.MIMETYPE_VIDEO_H263)
    private val MP4_AUDIO = setOf(MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val _state = MutableStateFlow<SplitState>(SplitState.Idle)
    val state: StateFlow<SplitState> = _state

    fun probe(ctx: Context, uri: Uri): VideoInfo {
        val (name, size) = nameAndSize(ctx, uri)
        val meta = runCatching {
            MediaMetadataRetriever().run {
                try {
                    setDataSource(ctx, uri)
                    Triple(
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.times(1000),
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull(),
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0,
                    )
                } finally {
                    release()
                }
            }
        }.getOrNull()

        val extractor = MediaExtractor()
        try {
            val opened = runCatching { extractor.setDataSource(ctx, uri, null) }.isSuccess
            val formats = if (opened) (0 until extractor.trackCount).map { it to extractor.getTrackFormat(it) } else emptyList()
            val durationUs = meta?.first
                ?: formats.mapNotNull { (_, f) -> if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) else null }.maxOrNull()
                ?: throw IllegalArgumentException("Can't read this video's length")

            val video = formats.firstOrNull { (_, f) -> f.mime.startsWith("video/") }
            val audio = formats.filter { (_, f) -> f.mime.startsWith("audio/") }
            val reason = when {
                !opened -> "this file format can't be cut directly"
                video == null -> "no video track that can be cut directly"
                video.second.mime !in MP4_VIDEO -> "its video codec (${video.second.mime.removePrefix("video/")}) can't go into MP4 directly"
                audio.firstOrNull()?.let { it.second.mime !in MP4_AUDIO } == true ->
                    "its audio codec (${audio.first().second.mime.removePrefix("audio/")}) can't go into MP4 directly"
                else -> null
            }
            val tracks = if (reason == null) listOfNotNull(video?.first, audio.firstOrNull()?.first) else null
            val keyframes = if (reason == null) keyframes(extractor, video!!.first) else emptyList()
            return VideoInfo(uri, name, durationUs, size, meta?.second, meta?.third ?: 0, tracks, keyframes, reason)
        } finally {
            extractor.release()
        }
    }

    fun plan(info: VideoInfo, limitS: Int): SplitPlan =
        plan(info.keyframesUs, info.durationUs, info.reEncodeReason, limitS)

    internal fun plan(keyframesUs: List<Long>, durationUs: Long, reEncodeReason: String?, limitS: Int): SplitPlan {
        val limitUs = limitS * 1_000_000L
        if (reEncodeReason == null) {
            losslessPieces(keyframesUs, durationUs, limitUs)?.let { return SplitPlan(it, lossless = true, reEncodeReason = null) }
        }
        return SplitPlan(equalPieces(durationUs, limitUs - RE_ENCODE_MARGIN_US), lossless = false, reEncodeReason = reEncodeReason)
    }

    fun start(ctx: Context, info: VideoInfo, plan: SplitPlan) {
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        job = scope.launch {
            val folder = folderName(info.name)
            val outputs = mutableListOf<Uri>()
            try {
                var lossless = plan.lossless
                var pieces = plan.pieces
                var i = 0
                while (i < pieces.size) {
                    _state.value = SplitState.Working(i + 1, pieces.size, i.toFloat() / pieces.size, lossless)
                    val temp = File(app.cacheDir, "split-${System.nanoTime()}.mp4")
                    try {
                        if (lossless) {
                            try {
                                cutLossless(app, info, pieces[i], temp) { f -> report(i, pieces.size, f, true) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                outputs.forEach { app.contentResolver.delete(it, null, null) }
                                outputs.clear()
                                lossless = false
                                pieces = equalPieces(info.durationUs, pieces.maxOf { it.durationUs }.coerceAtLeast(1_000_000L))
                                i = 0
                                continue
                            }
                        } else {
                            reEncode(app, info, pieces[i], temp) { f -> report(i, pieces.size, f, false) }
                        }
                        ensureActive()
                        outputs += publish(app, temp, folder, "part-%02d.mp4".format(i + 1))
                    } finally {
                        temp.delete()
                    }
                    i++
                }
                _state.value = SplitState.Done(outputs.toList(), "${Environment.DIRECTORY_MOVIES}/FTTools/$folder", lossless)
            } catch (e: CancellationException) {
                outputs.forEach { app.contentResolver.delete(it, null, null) }
                _state.value = SplitState.Idle
            } catch (e: Exception) {
                outputs.forEach { app.contentResolver.delete(it, null, null) }
                _state.value = SplitState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun reset() {
        if (job?.isActive != true) _state.value = SplitState.Idle
    }

    fun label(us: Long): String {
        val total = us / 1_000_000
        return "%d:%02d".format(total / 60, total % 60)
    }

    private fun report(index: Int, total: Int, pieceFraction: Float, lossless: Boolean) {
        _state.value = SplitState.Working(index + 1, total, (index + pieceFraction.coerceIn(0f, 1f)) / total, lossless)
    }

    private val MediaFormat.mime: String get() = getString(MediaFormat.KEY_MIME).orEmpty()

    private fun keyframes(extractor: MediaExtractor, track: Int): List<Long> {
        extractor.selectTrack(track)
        val result = mutableListOf<Long>()
        while (true) {
            val time = extractor.sampleTime
            if (time < 0) break
            if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) result += time
            if (!extractor.advance()) break
        }
        extractor.unselectTrack(track)
        return result.distinct().sorted()
    }

    internal fun losslessPieces(keyframesUs: List<Long>, durationUs: Long, limitUs: Long): List<Piece>? {
        if (keyframesUs.isEmpty()) return null
        val pieces = mutableListOf<Piece>()
        var start = 0L
        while (durationUs - start > limitUs) {
            val cut = keyframesUs.lastOrNull { it > start && it - start <= limitUs } ?: return null
            pieces += Piece(start, cut)
            start = cut
        }
        pieces += Piece(start, durationUs)
        return pieces
    }

    internal fun equalPieces(durationUs: Long, maxUs: Long): List<Piece> {
        val count = ceil(durationUs.toDouble() / maxUs).toInt().coerceAtLeast(1)
        val step = durationUs / count
        return (0 until count).map { i -> Piece(i * step, if (i == count - 1) durationUs else (i + 1) * step) }
    }

    private class TrackReader(ctx: Context, uri: Uri, val track: Int, val isVideo: Boolean) {
        val extractor = MediaExtractor().apply {
            setDataSource(ctx, uri, null)
            selectTrack(track)
        }
        val format: MediaFormat = extractor.getTrackFormat(track)
        val buffer: ByteBuffer = ByteBuffer.allocateDirect(
            maxOf(SAMPLE_BUFFER_BYTES, if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0)
        )
        var muxerTrack = -1
        var done = false
    }

    private suspend fun cutLossless(ctx: Context, info: VideoInfo, piece: Piece, out: File, progress: (Float) -> Unit) {
        val isLast = piece.endUs >= info.durationUs
        val readers = info.losslessTracks.orEmpty().map { track ->
            TrackReader(ctx, info.uri, track, isVideo = track == info.losslessTracks!!.first())
        }
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            muxer.setOrientationHint(info.rotation)
            readers.forEach { r ->
                r.muxerTrack = muxer.addTrack(r.format)
                r.extractor.seekTo(piece.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            muxer.start()
            started = true
            val bufferInfo = MediaCodec.BufferInfo()
            var lastReport = 0L
            while (true) {
                coroutineContextCheck()
                val reader = readers.filter { !it.done }.minByOrNull { it.extractor.sampleTime } ?: break
                val ex = reader.extractor
                val time = ex.sampleTime
                val sync = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                val pastEnd = !isLast && if (reader.isVideo) sync && time >= piece.endUs else time >= piece.endUs
                if (time < 0 || pastEnd) {
                    reader.done = true
                    continue
                }
                if (reader.isVideo || time >= piece.startUs) {
                    reader.buffer.clear()
                    val size = ex.readSampleData(reader.buffer, 0)
                    if (size < 0) {
                        reader.done = true
                        continue
                    }
                    bufferInfo.set(0, size, (time - piece.startUs).coerceAtLeast(0), if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(reader.muxerTrack, reader.buffer, bufferInfo)
                    if (reader.isVideo && time - lastReport > 500_000) {
                        lastReport = time
                        progress((time - piece.startUs).toFloat() / piece.durationUs)
                    }
                }
                if (!ex.advance()) reader.done = true
            }
        } finally {
            readers.forEach { it.extractor.release() }
            runCatching { if (started) muxer.stop() }
            muxer.release()
        }
    }

    private suspend fun coroutineContextCheck() = kotlin.coroutines.coroutineContext.ensureActive()

    private suspend fun reEncode(ctx: Context, info: VideoInfo, piece: Piece, out: File, progress: (Float) -> Unit) =
        withContext(Dispatchers.Main) {
            val encoderFactory = DefaultEncoderFactory.Builder(ctx)
                .setEnableFallback(true)
                .apply {
                    info.bitrate?.let { setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(it).build()) }
                }
                .build()
            val item = MediaItem.Builder()
                .setUri(info.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionUs(piece.startUs)
                        .setEndPositionUs(piece.endUs)
                        .build()
                )
                .build()
            val holder = ProgressHolder()
            var transformer: Transformer? = null
            val poller = launch {
                while (isActive) {
                    transformer?.let { if (it.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f) }
                    delay(300)
                }
            }
            try {
                suspendCancellableCoroutine { cont ->
                    val t = Transformer.Builder(ctx)
                        .setEncoderFactory(encoderFactory)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (cont.isActive) cont.resume(Unit)
                            }

                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                if (cont.isActive) cont.resumeWithException(
                                    IllegalStateException("This phone can't convert this video (${exportException.errorCodeName})")
                                )
                            }
                        })
                        .build()
                    transformer = t
                    cont.invokeOnCancellation { t.cancel() }
                    t.start(item, out.path)
                }
            } finally {
                poller.cancel()
            }
        }

    private fun publish(ctx: Context, file: File, folder: String, name: String): Uri {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/FTTools/$folder")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IllegalStateException("Couldn't save to the gallery")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("Couldn't save to the gallery")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    private fun folderName(name: String): String =
        name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifEmpty { "video" }.take(60)

    private fun nameAndSize(ctx: Context, uri: Uri): Pair<String, Long?> =
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (!c.moveToFirst()) null
                else (c.getString(0) ?: "video") to (if (c.isNull(1)) null else c.getLong(1))
            }
        }.getOrNull() ?: ((uri.lastPathSegment ?: "video") to null)
}

class SplitterPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("video_splitter", Context.MODE_PRIVATE)

    var limitS: Int
        get() = prefs.getInt("limit_s", 90)
        set(value) = prefs.edit().putInt("limit_s", value).apply()
}
