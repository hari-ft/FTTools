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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface PdfRun {
    data object Idle : PdfRun
    data class Working(val done: Int, val total: Int) : PdfRun
    data class Done(val result: PdfResult) : PdfRun
    data class Failed(val message: String) : PdfRun
}

class ImagesToPdfViewModel(app: Application) : AndroidViewModel(app) {
    var pages by mutableStateOf(listOf<Uri>())
        private set
    var options by mutableStateOf(PdfOptions())
    var fileName by mutableStateOf(defaultName())
    var run by mutableStateOf<PdfRun>(PdfRun.Idle)
        private set
    private var job: Job? = null

    val working: Boolean get() = run is PdfRun.Working

    fun add(uris: List<Uri>) {
        if (working || uris.isEmpty()) return
        pages = pages + uris
        run = PdfRun.Idle
    }

    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (working || index !in pages.indices || target !in pages.indices) return
        pages = pages.toMutableList().apply { add(target, removeAt(index)) }
        run = PdfRun.Idle
    }

    fun remove(index: Int) {
        if (working || index !in pages.indices) return
        pages = pages.toMutableList().apply { removeAt(index) }
        run = PdfRun.Idle
    }

    fun clear() {
        if (working) return
        pages = emptyList()
        run = PdfRun.Idle
    }

    fun build() {
        if (working || pages.isEmpty()) return
        val images = pages
        val opts = options
        val name = fileName.ifBlank { defaultName() }
        run = PdfRun.Working(0, images.size)
        job = viewModelScope.launch {
            run = try {
                val result = PdfMaker.build(getApplication(), images, opts, name) { done, total -> run = PdfRun.Working(done, total) }
                fileName = defaultName()
                PdfRun.Done(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                PdfRun.Failed("Not enough memory. Try a lower quality or fewer images.")
            } catch (e: Throwable) {
                PdfRun.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        run = PdfRun.Idle
    }

    private fun defaultName(): String = "FTTools-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
}
