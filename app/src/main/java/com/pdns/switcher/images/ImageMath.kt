package com.pdns.switcher.images

import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Dims(val width: Int, val height: Int) {
    val longest: Int get() = max(width, height)
    val pixels: Long get() = width.toLong() * height
    val label: String get() = "$width × $height"
}

enum class SizeMode(val label: String) {
    Keep("Keep original size"),
    Percent("Percentage"),
    WidthHeight("Width and height"),
    Longest("Longest side"),
    TargetSize("Target file size"),
}

enum class OutputFormat(val label: String) {
    Same("Same as original"),
    Jpeg("JPEG"),
    Png("PNG"),
    WebP("WebP"),
}

enum class EncodedFormat(val label: String, val mime: String, val extension: String, val lossy: Boolean) {
    Jpeg("JPEG", "image/jpeg", "jpg", true),
    Png("PNG", "image/png", "png", false),
    WebP("WebP", "image/webp", "webp", true),
}

enum class ProcessPlan { Copy, LosslessStrip, ReEncode }

data class ResizeOptions(
    val mode: SizeMode = SizeMode.Keep,
    val percent: Int = 50,
    val width: Int? = null,
    val height: Int? = null,
    val lockAspect: Boolean = true,
    val longest: Int = 2048,
    val targetKb: Int? = 500,
    val format: OutputFormat = OutputFormat.Same,
    val quality: Int = 90,
    val removeDetails: Boolean = true,
)

object ImageMath {
    val LONGEST_PRESETS = listOf(4096, 2048, 1600, 1280, 1080, 720)
    const val MIN_SEARCH_QUALITY = 20
    const val MAX_SIDE = 20_000

    fun isJpeg(mime: String?): Boolean =
        mime?.lowercase(Locale.ROOT) in setOf("image/jpeg", "image/jpg", "image/pjpeg")

    fun scaled(src: Dims, factor: Double): Dims =
        Dims(atLeastOne(src.width * factor), atLeastOne(src.height * factor))

    fun percent(src: Dims, percent: Int): Dims = scaled(src, percent.coerceIn(1, 100) / 100.0)

    fun longestSide(src: Dims, longest: Int): Dims =
        if (src.longest <= longest) src else scaled(src, longest.toDouble() / src.longest)

    fun fitInside(src: Dims, box: Dims): Dims =
        scaled(src, minOf(box.width.toDouble() / src.width, box.height.toDouble() / src.height))

    fun heightFor(width: Int, aspect: Dims): Int = atLeastOne(width.toDouble() * aspect.height / aspect.width)

    fun widthFor(height: Int, aspect: Dims): Int = atLeastOne(height.toDouble() * aspect.width / aspect.height)

    fun capPixels(src: Dims, maxPixels: Long): Dims {
        if (src.pixels <= maxPixels) return src
        val factor = sqrt(maxPixels.toDouble() / src.pixels)
        return Dims(max(1, floor(src.width * factor).toInt()), max(1, floor(src.height * factor).toInt()))
    }

    fun targetDims(src: Dims, options: ResizeOptions): Dims = when (options.mode) {
        SizeMode.Keep, SizeMode.TargetSize -> src
        SizeMode.Percent -> percent(src, options.percent)
        SizeMode.Longest -> longestSide(src, options.longest)
        SizeMode.WidthHeight -> {
            val w = options.width?.coerceIn(1, MAX_SIDE)
            val h = options.height?.coerceIn(1, MAX_SIDE)
            when {
                w == null && h == null -> src
                w == null -> Dims(if (options.lockAspect) widthFor(h!!, src) else src.width, h!!)
                h == null -> Dims(w, if (options.lockAspect) heightFor(w, src) else src.height)
                options.lockAspect -> fitInside(src, Dims(w, h))
                else -> Dims(w, h)
            }
        }
    }

    fun resolveFormat(choice: OutputFormat, sourceMime: String?): EncodedFormat = when (choice) {
        OutputFormat.Jpeg -> EncodedFormat.Jpeg
        OutputFormat.Png -> EncodedFormat.Png
        OutputFormat.WebP -> EncodedFormat.WebP
        OutputFormat.Same -> when (sourceMime?.lowercase(Locale.ROOT)) {
            "image/png" -> EncodedFormat.Png
            "image/webp" -> EncodedFormat.WebP
            else -> EncodedFormat.Jpeg
        }
    }

    fun plan(sourceMime: String?, options: ResizeOptions): ProcessPlan {
        val untouched = options.mode == SizeMode.Keep && options.format == OutputFormat.Same
        return when {
            untouched && !options.removeDetails -> ProcessPlan.Copy
            untouched && isJpeg(sourceMime) -> ProcessPlan.LosslessStrip
            else -> ProcessPlan.ReEncode
        }
    }

    fun bestQuality(targetBytes: Long, low: Int, high: Int, sizeAt: (Int) -> Long): Int? {
        var lo = low
        var hi = high
        var best: Int? = null
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (sizeAt(mid) <= targetBytes) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return best
    }

    fun shrinkFactor(actualBytes: Long, targetBytes: Long): Double {
        if (actualBytes <= 0) return 0.9
        return (sqrt(targetBytes.toDouble() / actualBytes) * 0.95).coerceIn(0.1, 0.9)
    }

    fun editedName(original: String, extension: String): String {
        val base = original.substringBeforeLast('.', original).trim().ifEmpty { "image" }
        return "$base-edited.$extension"
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
        bytes >= 1024 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun atLeastOne(value: Double): Int = max(1, value.roundToInt())
}
