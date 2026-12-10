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
import androidx.media3.transformer.EditedMediaItem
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
    val videoTrack: Int? = null,
    val videoMime: String? = null,
    val audioTrack: Int? = null,
    val audioMime: String? = null,
    val hasVideo: Boolean = true,
    val hasAudio: Boolean = true,
)

data class Piece(val startUs: Long, val endUs: Long) {
    val durationUs get() = endUs - startUs
}

data class SplitPlan(val pieces: List<Piece>, val lossless: Boolean, val reEncodeReason: String?)

data class SeparatePlan(val videoLossless: Boolean, val audioLossless: Boolean, val problem: String?)

private data class StreamMeta(val durationUs: Long?, val bitrate: Int?, val rotation: Int, val hasVideo: Boolean?, val hasAudio: Boolean?)

sealed interface SplitState {
    data object Idle : SplitState
    data class Working(
        val piece: Int,
        val total: Int,
        val fraction: Float,
        val lossless: Boolean,
        val kind: SplitKind = SplitKind.SPLIT,
    ) : SplitState
    data class Done(val record: SplitRecord, val lossless: Boolean) : SplitState
    data class Failed(val message: String, val kind: SplitKind = SplitKind.SPLIT) : SplitState
}

object VideoSplitter {
    const val MIN_LIMIT_S = 5
    const val MAX_LIMIT_S = 600
    internal const val RE_ENCODE_MARGIN_US = 100_000L
    private const val SAMPLE_BUFFER_BYTES = 8 * 1024 * 1024
    private val MP4_VIDEO = setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_MPEG4, MediaFormat.MIMETYPE_VIDEO_H263)
    private val MP4_AUDIO = setOf(MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB)
    const val VIDEO_FILE = "video.mp4"
    const val AUDIO_FILE = "audio.m4a"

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
                    StreamMeta(
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.times(1000),
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull(),
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0,
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)?.let { it == "yes" },
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)?.let { it == "yes" },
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
            val durationUs = meta?.durationUs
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
            return VideoInfo(
                uri = uri,
                name = name,
                durationUs = durationUs,
                sizeBytes = size,
                bitrate = meta?.bitrate,
                rotation = meta?.rotation ?: 0,
                losslessTracks = tracks,
                keyframesUs = keyframes,
                reEncodeReason = reason,
                videoTrack = video?.first,
                videoMime = video?.second?.mime,
                audioTrack = audio.firstOrNull()?.first,
                audioMime = audio.firstOrNull()?.second?.mime,
                hasVideo = if (opened) video != null else meta?.hasVideo ?: true,
                hasAudio = if (opened) audio.isNotEmpty() else meta?.hasAudio ?: false,
            )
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

    fun separatePlan(info: VideoInfo): SeparatePlan =
        separatePlan(info.hasVideo, info.hasAudio, info.videoTrack?.let { info.videoMime }, info.audioTrack?.let { info.audioMime })

    internal fun separatePlan(hasVideo: Boolean, hasAudio: Boolean, videoMime: String?, audioMime: String?): SeparatePlan =
        SeparatePlan(
            videoLossless = videoMime != null && videoMime in MP4_VIDEO,
            audioLossless = audioMime == MediaFormat.MIMETYPE_AUDIO_AAC,
            problem = when {
                !hasVideo -> "This file has no picture, so there's nothing to separate."
                !hasAudio -> "This video has no sound, so there's nothing to separate."
                else -> null
            },
        )

    fun start(ctx: Context, info: VideoInfo, plan: SplitPlan, limitS: Int) {
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        val previous = (_state.value as? SplitState.Done)?.record
        job = scope.launch {
            previous?.let { dropIfTransient(app, it) }
            val id = "split-${System.currentTimeMillis()}"
            val dir = SplitHistory.newDir(app, id)
            val parts = mutableListOf<SplitPart>()
            try {
                var lossless = plan.lossless
                var pieces = plan.pieces
                var i = 0
                while (i < pieces.size) {
                    _state.value = SplitState.Working(i + 1, pieces.size, i.toFloat() / pieces.size, lossless)
                    val name = "part-%02d.mp4".format(i + 1)
                    val out = File(dir, name)
                    if (lossless) {
                        try {
                            cutLossless(app, info, pieces[i], out) { f -> report(i, pieces.size, f, true) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            dir.listFiles().orEmpty().forEach { it.delete() }
                            parts.clear()
                            lossless = false
                            pieces = equalPieces(info.durationUs, pieces.maxOf { it.durationUs }.coerceAtLeast(1_000_000L))
                            i = 0
                            continue
                        }
                    } else {
                        reEncode(app, info, pieces[i], out) { f -> report(i, pieces.size, f, false) }
                    }
                    ensureActive()
                    parts += SplitPart(name, pieces[i].durationUs, out.length(), null)
                    i++
                }
                val record = SplitRecord(
                    id, info.name, System.currentTimeMillis(), limitS, lossless, parts.toList(),
                    kind = SplitKind.SPLIT,
                    transient = !SplitHistory.historyOn(app),
                )
                SplitHistory.save(app, record)
                _state.value = SplitState.Done(record, lossless)
            } catch (e: CancellationException) {
                SplitHistory.discard(dir)
                _state.value = SplitState.Idle
            } catch (e: Exception) {
                SplitHistory.discard(dir)
                _state.value = SplitState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun separate(ctx: Context, info: VideoInfo) {
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        val previous = (_state.value as? SplitState.Done)?.record
        val plan = separatePlan(info)
        if (plan.problem != null) {
            previous?.let { scope.launch { dropIfTransient(app, it) } }
            _state.value = SplitState.Failed(plan.problem, SplitKind.SEPARATE)
            return
        }
        job = scope.launch {
            previous?.let { dropIfTransient(app, it) }
            val id = "separate-${System.currentTimeMillis()}"
            val dir = SplitHistory.newDir(app, id)
            try {
                val video = File(dir, VIDEO_FILE)
                val videoLossless = extractStream(app, info, video, audio = false, lossless = plan.videoLossless)
                val audio = File(dir, AUDIO_FILE)
                val audioLossless = extractStream(app, info, audio, audio = true, lossless = plan.audioLossless)
                ensureActive()
                val record = SplitRecord(
                    id = id,
                    source = info.name,
                    createdAt = System.currentTimeMillis(),
                    limitS = 0,
                    lossless = videoLossless && audioLossless,
                    parts = listOf(
                        SplitPart(VIDEO_FILE, info.durationUs, video.length(), null, SplitPartType.VIDEO),
                        SplitPart(AUDIO_FILE, info.durationUs, audio.length(), null, SplitPartType.AUDIO),
                    ),
                    kind = SplitKind.SEPARATE,
                    transient = !SplitHistory.historyOn(app),
                )
                SplitHistory.save(app, record)
                _state.value = SplitState.Done(record, record.lossless)
            } catch (e: CancellationException) {
                SplitHistory.discard(dir)
                _state.value = SplitState.Idle
            } catch (e: Exception) {
                SplitHistory.discard(dir)
                _state.value = SplitState.Failed(e.message ?: e.javaClass.simpleName, SplitKind.SEPARATE)
            }
        }
    }

    private suspend fun extractStream(ctx: Context, info: VideoInfo, out: File, audio: Boolean, lossless: Boolean): Boolean {
        val step = if (audio) 1 else 0
        val track = if (audio) info.audioTrack else info.videoTrack
        if (lossless && track != null) {
            _state.value = SplitState.Working(step + 1, 2, step / 2f, true, SplitKind.SEPARATE)
            val copied = try {
                copyTrack(ctx, info, track, isVideo = !audio, out) { f -> report(step, 2, f, true, SplitKind.SEPARATE) }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (copied) return true
            out.delete()
        }
        _state.value = SplitState.Working(step + 1, 2, step / 2f, false, SplitKind.SEPARATE)
        val item = EditedMediaItem.Builder(MediaItem.fromUri(info.uri))
            .setRemoveVideo(audio)
            .setRemoveAudio(!audio)
            .build()
        transform(ctx, item, out, info.bitrate) { f -> report(step, 2, f, false, SplitKind.SEPARATE) }
        return false
    }

    fun cancel() {
        job?.cancel()
    }

    fun reset(ctx: Context) {
        if (job?.isActive == true) return
        val previous = (_state.value as? SplitState.Done)?.record
        _state.value = SplitState.Idle
        val app = ctx.applicationContext
        previous?.let { record -> scope.launch { dropIfTransient(app, record) } }
    }

    fun leaveScreen(ctx: Context) {
        if (job?.isActive == true) return
        val previous = (_state.value as? SplitState.Done)?.record ?: return
        if (SplitHistory.historyOn(ctx) && !previous.transient) return
        reset(ctx)
    }

    fun openScreen(ctx: Context) {
        val app = ctx.applicationContext
        val active = job?.isActive == true
        val done = (_state.value as? SplitState.Done)?.record
        if (!active && done != null && (done.transient || !SplitHistory.historyOn(app))) _state.value = SplitState.Idle
        scope.launch { SplitHistory.dropTransient(app, keepId = null, includeUnfinished = !active) }
    }

    fun forgetIfDeleted(ctx: Context) {
        val done = _state.value as? SplitState.Done ?: return
        if (!SplitHistory.exists(ctx, done.record)) _state.value = SplitState.Idle
    }

    private fun dropIfTransient(ctx: Context, record: SplitRecord) {
        if (SplitHistory.exists(ctx, record) && SplitHistory.isTransient(ctx, record)) SplitHistory.delete(ctx, record)
    }

    fun label(us: Long): String {
        val total = us / 1_000_000
        return "%d:%02d".format(total / 60, total % 60)
    }

    private fun report(index: Int, total: Int, pieceFraction: Float, lossless: Boolean, kind: SplitKind = SplitKind.SPLIT) {
        _state.value = SplitState.Working(index + 1, total, (index + pieceFraction.coerceIn(0f, 1f)) / total, lossless, kind)
    }

    private val MediaFormat.mime: String get() = getString(MediaFormat.KEY_MIME).orEmpty()

    private fun keyframes(extractor: MediaExtractor, track: Int): List<Long> {
        extractor.selectTrack(track)
        val result = mutableListOf<Long>()
        while (true) {
            val time = extractor.sampleTime
            if (extractor.sampleTrackIndex < 0) break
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
                if (ex.sampleTrackIndex < 0 || pastEnd) {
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

    private suspend fun copyTrack(ctx: Context, info: VideoInfo, track: Int, isVideo: Boolean, out: File, progress: (Float) -> Unit) {
        val reader = TrackReader(ctx, info.uri, track, isVideo)
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            if (isVideo) muxer.setOrientationHint(info.rotation)
            reader.muxerTrack = muxer.addTrack(reader.format)
            muxer.start()
            started = true
            val ex = reader.extractor
            val bufferInfo = MediaCodec.BufferInfo()
            var origin: Long? = null
            var lastReport = 0L
            var written = 0
            while (true) {
                coroutineContextCheck()
                if (ex.sampleTrackIndex < 0) break
                val time = ex.sampleTime
                val base = origin ?: streamOrigin(time).also { origin = it }
                reader.buffer.clear()
                val size = ex.readSampleData(reader.buffer, 0)
                if (size < 0) break
                val sync = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                bufferInfo.set(0, size, shiftedTime(time, base), if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(reader.muxerTrack, reader.buffer, bufferInfo)
                written++
                if (time - lastReport > 500_000 && info.durationUs > 0) {
                    lastReport = time
                    progress(time.toFloat() / info.durationUs)
                }
                if (!ex.advance()) break
            }
            check(written > 0) { "No samples in this track" }
            started = false
            muxer.stop()
        } finally {
            reader.extractor.release()
            runCatching { if (started) muxer.stop() }
            muxer.release()
        }
    }

    internal fun streamOrigin(firstSampleUs: Long): Long = minOf(firstSampleUs, 0L)

    internal fun shiftedTime(timeUs: Long, originUs: Long): Long = (timeUs - originUs).coerceAtLeast(0L)

    private suspend fun coroutineContextCheck() = kotlin.coroutines.coroutineContext.ensureActive()

    private suspend fun reEncode(ctx: Context, info: VideoInfo, piece: Piece, out: File, progress: (Float) -> Unit) {
        val item = MediaItem.Builder()
            .setUri(info.uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionUs(piece.startUs)
                    .setEndPositionUs(piece.endUs)
                    .build()
            )
            .build()
        transform(ctx, EditedMediaItem.Builder(item).build(), out, info.bitrate, progress)
    }

    private suspend fun transform(ctx: Context, item: EditedMediaItem, out: File, bitrate: Int?, progress: (Float) -> Unit) =
        withContext(Dispatchers.Main) {
            val encoderFactory = DefaultEncoderFactory.Builder(ctx)
                .setEnableFallback(true)
                .apply {
                    bitrate?.let { setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(it).build()) }
                }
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

    internal fun publish(ctx: Context, file: File, folder: String, name: String, type: SplitPartType = SplitPartType.VIDEO): Uri {
        val resolver = ctx.contentResolver
        val audio = type == SplitPartType.AUDIO
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES}/FTTools/$folder")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (audio) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val failure = if (audio) "Couldn't save to Music" else "Couldn't save to the gallery"
        val uri = resolver.insert(collection, values) ?: throw IllegalStateException(failure)
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException(failure)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    internal fun folderName(name: String): String =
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
