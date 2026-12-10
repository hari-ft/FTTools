package com.pdns.switcher.images

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImageItem(
    val uri: Uri,
    val details: ImageDetails? = null,
    val loadError: String? = null,
    val result: ImageResult? = null,
    val failure: String? = null,
)

sealed interface ResizeRun {
    data object Idle : ResizeRun
    data class Working(val done: Int, val total: Int) : ResizeRun
    data class Done(val saved: List<Uri>, val failed: Int) : ResizeRun
}

sealed interface PreviewState {
    data object Hidden : PreviewState
    data class Loading(val index: Int, val count: Int, val name: String) : PreviewState
    data class Ready(val index: Int, val count: Int, val name: String, val output: OutputPreview) : PreviewState
    data class Failed(val index: Int, val count: Int, val name: String, val message: String) : PreviewState
}

class ImageResizeViewModel(app: Application) : AndroidViewModel(app) {
    var items by mutableStateOf(listOf<ImageItem>())
        private set
    var options by mutableStateOf(ResizeOptions())
    var run by mutableStateOf<ResizeRun>(ResizeRun.Idle)
        private set
    var preview by mutableStateOf<PreviewState>(PreviewState.Hidden)
        private set
    private var job: Job? = null
    private var previewJob: Job? = null

    val working: Boolean get() = run is ResizeRun.Working

    fun add(uris: List<Uri>) {
        if (working) return
        val known = items.map { it.uri }.toSet()
        val fresh = uris.distinct().filterNot { it in known }
        if (fresh.isEmpty()) return
        items = items + fresh.map { ImageItem(it) }
        run = ResizeRun.Idle
        fresh.forEach(::load)
    }

    fun reloadAll() {
        if (working) return
        items.forEach { load(it.uri) }
    }

    fun remove(uri: Uri) {
        if (working) return
        items = items.filterNot { it.uri == uri }
    }

    fun clear() {
        if (working) return
        items = emptyList()
        run = ResizeRun.Idle
    }

    fun updateOptions(change: (ResizeOptions) -> ResizeOptions) {
        options = change(options)
    }

    fun start() {
        if (working) return
        val ready = items.filter { it.details != null }
        if (ready.isEmpty()) return
        val opts = options
        items = items.map { it.copy(result = null, failure = null) }
        job = viewModelScope.launch {
            val saved = mutableListOf<Uri>()
            var failed = 0
            ready.forEachIndexed { index, item ->
                run = ResizeRun.Working(index, ready.size)
                val outcome = withContext(Dispatchers.IO) {
                    try {
                        Result.success(ImageTools.process(getApplication(), item.details!!, opts))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                }
                outcome.onSuccess { result -> saved += result.savedUri }.onFailure { failed++ }
                update(item.uri) {
                    it.copy(
                        result = outcome.getOrNull(),
                        failure = outcome.exceptionOrNull()?.let { e -> e.message ?: e.javaClass.simpleName },
                    )
                }
            }
            run = ResizeRun.Done(saved, failed)
        }
    }

    fun showPreview(index: Int = 0) {
        val ready = items.mapNotNull { it.details }
        if (ready.isEmpty()) return
        val at = index.coerceIn(0, ready.lastIndex)
        val details = ready[at]
        val opts = options
        previewJob?.cancel()
        preview = PreviewState.Loading(at, ready.size, details.name)
        previewJob = viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    Result.success(ImageTools.preview(getApplication(), details, opts))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }
            preview = outcome.fold(
                onSuccess = { PreviewState.Ready(at, ready.size, details.name, it) },
                onFailure = { PreviewState.Failed(at, ready.size, details.name, it.message ?: it.javaClass.simpleName) },
            )
        }
    }

    fun closePreview() {
        previewJob?.cancel()
        previewJob = null
        preview = PreviewState.Hidden
    }

    fun cancel() {
        job?.cancel()
        job = null
        run = ResizeRun.Idle
    }

    private fun load(uri: Uri) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { ImageTools.readDetails(getApplication(), uri) } }
            update(uri) {
                it.copy(
                    details = loaded.getOrNull(),
                    loadError = loaded.exceptionOrNull()?.let { e -> e.message ?: "Can't read this image" },
                )
            }
        }
    }

    private fun update(uri: Uri, change: (ImageItem) -> ImageItem) {
        items = items.map { if (it.uri == uri) change(it) else it }
    }
}
