package com.pdns.switcher.storage

import android.app.Application
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

sealed interface ScanPhase {
    data object Idle : ScanPhase
    data object Walking : ScanPhase
    data object Done : ScanPhase
    data class Failed(val message: String) : ScanPhase
}

data class WorkProgress(val done: Int, val total: Int)

data class DuplicateGroup(val files: List<ScannedFile>) {
    val key: String get() = files.first().path
    val eachSize: Long get() = files.first().size
}

private data class PendingTrash(val media: List<ScannedFile>, val alreadyDeleted: List<ScannedFile>)

class StorageCleanupViewModel(app: Application) : AndroidViewModel(app) {
    private val _progress = MutableStateFlow(ScanProgress())
    val progress: StateFlow<ScanProgress> = _progress

    var phase by mutableStateOf<ScanPhase>(ScanPhase.Idle)
        private set
    var summary by mutableStateOf(ScanSummary())
        private set
    var largeFiles by mutableStateOf(listOf<ScannedFile>())
        private set
    private var photos = listOf<ScannedFile>()

    var exactGroups by mutableStateOf<List<DuplicateGroup>?>(null)
        private set
    var exactProgress by mutableStateOf<WorkProgress?>(null)
        private set
    var similarEnabled by mutableStateOf(false)
        private set
    var similarGroups by mutableStateOf<List<DuplicateGroup>?>(null)
        private set
    var similarProgress by mutableStateOf<WorkProgress?>(null)
        private set
    var keepRule by mutableStateOf(KeepRule.Oldest)
        private set

    var threshold by mutableStateOf(SizeThreshold.Mb50)
    var categoryFilter by mutableStateOf<FileCategory?>(null)

    var largeSelection by mutableStateOf(setOf<String>())
        private set
    var duplicateSelection by mutableStateOf(setOf<String>())
        private set

    var deleting by mutableStateOf(false)
        private set
    var trashRequest by mutableStateOf<IntentSender?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    private var scanJob: Job? = null
    private var similarJob: Job? = null
    private var pendingTrash: PendingTrash? = null
    private val dHashCache = ConcurrentHashMap<String, Long>()

    val scanning: Boolean get() = phase == ScanPhase.Walking

    val visibleLarge: List<ScannedFile>
        get() = largeFiles.filter { it.size >= threshold.bytes && (categoryFilter == null || it.category == categoryFilter) }

    fun scanIfNeeded() {
        if (phase == ScanPhase.Idle && scanJob?.isActive != true) scan()
    }

    fun scan() {
        scanJob?.cancel()
        similarJob?.cancel()
        message = null
        phase = ScanPhase.Walking
        _progress.value = ScanProgress()
        exactGroups = null
        exactProgress = null
        similarGroups = null
        similarProgress = null
        largeSelection = emptySet()
        duplicateSelection = emptySet()
        scanJob = viewModelScope.launch {
            try {
                val job = coroutineContext.job
                val output = withContext(Dispatchers.IO) {
                    StorageScanner.scan(onProgress = { _progress.value = it }, ensureActive = { job.ensureActive() })
                }
                summary = output.summary
                largeFiles = output.large
                photos = output.photos
                phase = ScanPhase.Done
                findExactDuplicates()
                if (similarEnabled) similarJob = viewModelScope.launch { findSimilar() }
            } catch (e: CancellationException) {
                if (phase == ScanPhase.Walking) phase = ScanPhase.Idle
                throw e
            } catch (e: Exception) {
                phase = ScanPhase.Failed(e.message ?: "The scan stopped unexpectedly")
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        similarJob?.cancel()
        if (phase == ScanPhase.Walking) phase = ScanPhase.Idle
        if (exactGroups == null) exactProgress = null
        if (similarGroups == null) similarProgress = null
    }

    private suspend fun findExactDuplicates() {
        val candidates = photos.groupBy { it.size }.values.filter { it.size > 1 }.flatten()
        exactProgress = WorkProgress(0, candidates.size)
        val job = coroutineContext.job
        val done = AtomicInteger(0)
        val quick = ConcurrentHashMap<String, String>()
        withContext(Dispatchers.IO.limitedParallelism(4)) {
            candidates.chunked(32).map { chunk ->
                async {
                    chunk.forEach { f ->
                        job.ensureActive()
                        StorageScanner.sha256(f.path, CleanupLogic.QUICK_HASH_BYTES.toLong())?.let { quick[f.path] = it }
                        val count = done.incrementAndGet()
                        if (count % 25 == 0) exactProgress = WorkProgress(count, candidates.size)
                    }
                }
            }.awaitAll()
        }
        val groups = withContext(Dispatchers.IO) {
            CleanupLogic.groupExactDuplicates(
                candidates,
                sizeOf = { it.size },
                quickHash = { quick[it.path] },
                fullHash = { StorageScanner.sha256(it.path, ensureActive = { job.ensureActive() }) },
            )
        }.map { DuplicateGroup(it.sortedBy { f -> f.modified }) }
            .sortedByDescending { it.eachSize * (it.files.size - 1) }
        exactGroups = groups
        exactProgress = null
        applyKeepRule()
    }

    fun changeKeepRule(rule: KeepRule) {
        keepRule = rule
        applyKeepRule()
    }

    private fun applyKeepRule() {
        val groups = exactGroups ?: return
        val members = groups.flatMap { g -> g.files.map { it.path } }.toSet()
        val toDelete = groups.flatMap { g ->
            val keep = CleanupLogic.chooseKeeper(g.files.map { KeepCandidate(it.path, it.modified) }, keepRule)
            g.files.filterIndexed { i, _ -> i != keep }.map { it.path }
        }
        duplicateSelection = duplicateSelection - members + toDelete
    }

    fun setSimilar(enabled: Boolean) {
        similarEnabled = enabled
        if (enabled) {
            if (phase == ScanPhase.Done && exactGroups != null && similarGroups == null && similarJob?.isActive != true) {
                similarJob = viewModelScope.launch { findSimilar() }
            }
        } else {
            similarJob?.cancel()
            similarProgress = null
            val similarPaths = similarGroups.orEmpty().flatMap { g -> g.files.map { it.path } }.toSet()
            val exactPaths = exactGroups.orEmpty().flatMap { g -> g.files.map { it.path } }.toSet()
            duplicateSelection = duplicateSelection.filter { it !in similarPaths || it in exactPaths }.toSet()
        }
    }

    private suspend fun findSimilar() {
        val list = photos
        similarProgress = WorkProgress(0, list.size)
        val job = coroutineContext.job
        val done = AtomicInteger(0)
        try {
            val hashes = withContext(Dispatchers.Default.limitedParallelism(4)) {
                list.chunked(24).map { chunk ->
                    async {
                        chunk.map { f ->
                            job.ensureActive()
                            val key = "${f.path}|${f.size}|${f.modified}"
                            val hash = dHashCache[key] ?: StorageScanner.perceptualHash(f.path)?.also { dHashCache[key] = it }
                            val count = done.incrementAndGet()
                            if (count % 20 == 0) similarProgress = WorkProgress(count, list.size)
                            f to hash
                        }
                    }
                }.awaitAll().flatten()
            }.filter { it.second != null }
            val groups = withContext(Dispatchers.Default) {
                CleanupLogic.similarGroups(hashes.map { it.second!! })
            }
            val exactSets = exactGroups.orEmpty().map { g -> g.files.map { it.path }.toSet() }
            similarGroups = groups
                .map { idx -> idx.map { hashes[it].first } }
                .filterNot { files -> val paths = files.map { it.path }.toSet(); exactSets.any { it.containsAll(paths) } }
                .map { DuplicateGroup(it.sortedBy { f -> f.modified }) }
                .sortedByDescending { it.files.sumOf { f -> f.size } }
        } finally {
            similarProgress = null
        }
    }

    fun toggleLarge(path: String) {
        largeSelection = if (path in largeSelection) largeSelection - path else largeSelection + path
    }

    fun toggleDuplicate(path: String) {
        duplicateSelection = if (path in duplicateSelection) duplicateSelection - path else duplicateSelection + path
    }

    fun clearLarge() {
        largeSelection = emptySet()
    }

    fun clearDuplicates() {
        duplicateSelection = emptySet()
    }

    fun selectAllLarge() {
        largeSelection = largeSelection + visibleLarge.map { it.path }
    }

    private fun allKnownFiles(): Map<String, ScannedFile> {
        val map = HashMap<String, ScannedFile>()
        largeFiles.forEach { map[it.path] = it }
        photos.forEach { map[it.path] = it }
        return map
    }

    fun filesFor(paths: Set<String>): List<ScannedFile> {
        val known = allKnownFiles()
        return paths.mapNotNull { known[it] }
    }

    fun groupsFullySelected(paths: Set<String>): Int =
        exactGroups.orEmpty().count { g -> g.files.all { it.path in paths } } +
            similarGroups.orEmpty().count { g -> g.files.all { it.path in paths } }

    fun delete(paths: Set<String>) {
        if (deleting || paths.isEmpty()) return
        val files = filesFor(paths)
        if (files.isEmpty()) return
        deleting = true
        message = null
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            try {
                val entries = withContext(Dispatchers.IO) { StorageScanner.mediaEntries(ctx, files.map { it.path }) }
                val (media, others) = files.partition { entries[it.path]?.isMedia == true }
                val deletedOthers = withContext(Dispatchers.IO) {
                    StorageScanner.deleteFiles(others).also { StorageScanner.rescan(ctx, it.map { f -> f.path }) }
                }
                if (media.isEmpty()) {
                    finish(trashed = emptyList(), deleted = deletedOthers, failed = files.size - deletedOthers.size)
                    return@launch
                }
                if (Build.VERSION.SDK_INT >= 30) {
                    val uris = media.mapNotNull { entries[it.path]?.uri }
                    val sender = runCatching { MediaStore.createTrashRequest(ctx.contentResolver, uris, true).intentSender }.getOrNull()
                    if (sender != null) {
                        pendingTrash = PendingTrash(media, deletedOthers)
                        trashRequest = sender
                        return@launch
                    }
                }
                val deletedMedia = withContext(Dispatchers.IO) {
                    StorageScanner.deleteMediaLegacy(ctx, media, entries).also { StorageScanner.rescan(ctx, it.map { f -> f.path }) }
                }
                val deleted = deletedOthers + deletedMedia
                finish(trashed = emptyList(), deleted = deleted, failed = files.size - deleted.size)
            } catch (e: Exception) {
                deleting = false
                message = "Couldn't delete: ${e.message ?: "unknown error"}"
            }
        }
    }

    fun trashLaunched() {
        trashRequest = null
    }

    fun onTrashResult(approved: Boolean) {
        val pending = pendingTrash ?: run { deleting = false; return }
        pendingTrash = null
        viewModelScope.launch {
            val trashed = if (approved) withContext(Dispatchers.IO) { pending.media.filter { !File(it.path).exists() } } else emptyList()
            val total = pending.media.size + pending.alreadyDeleted.size
            finish(
                trashed = trashed,
                deleted = pending.alreadyDeleted,
                failed = total - trashed.size - pending.alreadyDeleted.size,
                cancelled = !approved,
            )
        }
    }

    private fun finish(trashed: List<ScannedFile>, deleted: List<ScannedFile>, failed: Int, cancelled: Boolean = false) {
        val removed = trashed + deleted
        val gone = removed.map { it.path }.toSet()
        StorageScanner.forget(gone)
        largeFiles = largeFiles.filterNot { it.path in gone }
        photos = photos.filterNot { it.path in gone }
        summary = summary.without(removed)
        exactGroups = exactGroups?.prune(gone)
        similarGroups = similarGroups?.prune(gone)
        largeSelection = largeSelection - gone
        duplicateSelection = duplicateSelection - gone
        deleting = false
        val freed = CleanupLogic.formatSize(removed.sumOf { it.size })
        val parts = buildList {
            if (trashed.isNotEmpty()) add("${trashed.size} ${plural(trashed.size)} moved to trash")
            if (deleted.isNotEmpty()) add("${deleted.size} deleted")
        }
        message = when {
            removed.isEmpty() && cancelled -> "Nothing was deleted"
            removed.isEmpty() -> "Couldn't delete the selected files"
            else -> buildString {
                append("Freed $freed (${parts.joinToString(", ")})")
                if (cancelled) append(". Moving photos and videos to the trash was cancelled")
                else if (failed > 0) append(". $failed couldn't be deleted")
            }
        }
    }

    private fun plural(n: Int) = if (n == 1) "file" else "files"

    private fun List<DuplicateGroup>.prune(gone: Set<String>): List<DuplicateGroup> =
        mapNotNull { g -> g.files.filterNot { it.path in gone }.takeIf { it.size > 1 }?.let(::DuplicateGroup) }
}
