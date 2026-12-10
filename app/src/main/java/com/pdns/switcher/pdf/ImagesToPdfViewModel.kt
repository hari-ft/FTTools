package com.pdns.switcher.pdf

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface PdfRun {
    data object Idle : PdfRun
    data class Working(val done: Int, val total: Int) : PdfRun
    data class Ready(val draft: PdfDraft, val saving: Boolean = false) : PdfRun
    data class Done(val draft: PdfDraft, val result: PdfResult) : PdfRun
    data class Failed(val message: String) : PdfRun
}

data class PdfEstimate(val bytes: Long?, val sampled: Int, val pages: Int, val calculating: Boolean)

class ImagesToPdfViewModel(app: Application) : AndroidViewModel(app) {
    var pages by mutableStateOf(listOf<Uri>())
        private set
    var options by mutableStateOf(PdfOptions())
        private set
    var fileName by mutableStateOf(defaultName())
    var run by mutableStateOf<PdfRun>(PdfRun.Idle)
        private set
    var estimate by mutableStateOf(PdfEstimate(null, 0, 0, false))
        private set
    var previewOpen by mutableStateOf(false)
        private set
    private var job: Job? = null
    private var estimateJob: Job? = null
    private val sizeCache = HashMap<Pair<Uri, PdfOptions>, Long>()

    val working: Boolean get() = run is PdfRun.Working || (run as? PdfRun.Ready)?.saving == true

    init {
        PdfMaker.clearDrafts(app)
    }

    fun add(uris: List<Uri>) {
        if (working || uris.isEmpty()) return
        pages = pages + uris
        invalidate()
    }

    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (working || index !in pages.indices || target !in pages.indices) return
        pages = pages.toMutableList().apply { add(target, removeAt(index)) }
        invalidate()
    }

    fun remove(index: Int) {
        if (working || index !in pages.indices) return
        pages = pages.toMutableList().apply { removeAt(index) }
        invalidate()
    }

    fun clear() {
        if (working) return
        pages = emptyList()
        invalidate()
    }

    fun changeOptions(value: PdfOptions) {
        if (working || value == options) return
        options = value
        invalidate()
    }

    fun build() {
        if (working || pages.isEmpty()) return
        val images = pages
        val opts = options
        val name = fileName.ifBlank { defaultName() }
        discardDraft()
        run = PdfRun.Working(0, images.size)
        job = viewModelScope.launch {
            run = try {
                val draft = PdfMaker.buildDraft(getApplication(), images, opts, name) { done, total -> run = PdfRun.Working(done, total) }
                previewOpen = true
                PdfRun.Ready(draft)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                PdfRun.Failed("Not enough memory. Try a lower resolution or fewer images.")
            } catch (e: Throwable) {
                PdfRun.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun save() {
        val ready = run as? PdfRun.Ready ?: return
        if (ready.saving) return
        val name = "${PdfMaker.cleanName(fileName.ifBlank { ready.draft.name })}.pdf"
        run = ready.copy(saving = true)
        job = viewModelScope.launch {
            run = try {
                val result = PdfMaker.save(getApplication(), ready.draft, name)
                fileName = defaultName()
                PdfRun.Done(ready.draft, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                PdfRun.Failed(e.message ?: "Couldn't save to Documents")
            }
        }
    }

    fun showPreview() {
        if (run is PdfRun.Ready || run is PdfRun.Done) previewOpen = true
    }

    fun hidePreview() {
        previewOpen = false
    }

    fun cancel() {
        job?.cancel()
        job = null
        run = PdfRun.Idle
    }

    override fun onCleared() {
        PdfMaker.clearDrafts(getApplication())
    }

    private fun invalidate() {
        if (run !is PdfRun.Working) {
            discardDraft()
            run = PdfRun.Idle
        }
        refreshEstimate()
    }

    private fun discardDraft() {
        previewOpen = false
        when (val current = run) {
            is PdfRun.Ready -> PdfMaker.deleteDraft(current.draft)
            is PdfRun.Done -> PdfMaker.deleteDraft(current.draft)
            else -> Unit
        }
    }

    private fun refreshEstimate() {
        estimateJob?.cancel()
        val images = pages
        val opts = options
        if (images.isEmpty()) {
            estimate = PdfEstimate(null, 0, 0, false)
            return
        }
        estimate = estimate.copy(pages = images.size, calculating = true)
        estimateJob = viewModelScope.launch {
            delay(ESTIMATE_DELAY_MS)
            if (sizeCache.size > MAX_CACHE) sizeCache.clear()
            var sum = 0L
            var count = 0
            for (index in PdfLayout.sampleIndices(images.size)) {
                val uri = images[index]
                val key = uri to opts
                val size = sizeCache[key] ?: try {
                    PdfMaker.encodedSize(getApplication(), uri, opts).also { sizeCache[key] = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    null
                }
                if (size != null) {
                    sum += size
                    count++
                }
            }
            estimate = PdfEstimate(if (count > 0) PdfLayout.estimateBytes(sum, count, images.size) else null, count, images.size, false)
        }
    }

    private fun defaultName(): String = "FTTools-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())

    private companion object {
        const val ESTIMATE_DELAY_MS = 400L
        const val MAX_CACHE = 400
    }
}
