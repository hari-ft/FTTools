package com.pdns.switcher.images

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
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

enum class AspectChoice(val label: String) {
    Original("Keep original"),
    Custom("Custom size"),
}

enum class FitMode(val label: String) {
    Crop("Crop to fill"),
    Pad("Fit inside"),
    Stretch("Stretch"),
}

enum class PadColor(val label: String) {
    White("White"),
    Black("Black"),
    Transparent("Transparent"),
}

data class Ratio(val width: Int, val height: Int) {
    val dims: Dims get() = Dims(width.coerceIn(1, MAX_PART), height.coerceIn(1, MAX_PART))
    val label: String get() = "${dims.width}:${dims.height}"

    companion object {
        const val MAX_PART = 1000
    }
}

data class Align(val x: Float = 0.5f, val y: Float = 0.5f) {
    companion object {
        val Center = Align()
    }
}

data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class Placement(val source: PixelRect, val destination: PixelRect)

data class FrameRect(val left: Float, val top: Float, val width: Float, val height: Float)

data class ResizeOptions(
    val mode: SizeMode = SizeMode.Keep,
    val percent: Int = 50,
    val width: Int? = null,
    val height: Int? = null,
    val aspect: AspectChoice = AspectChoice.Original,
    val ratio: Ratio = Ratio(1, 1),
    val fit: FitMode = FitMode.Crop,
    val align: Align = Align.Center,
    val padColor: PadColor = PadColor.White,
    val longest: Int = 2048,
    val targetKb: Int? = 500,
    val maxKb: Int? = null,
    val format: OutputFormat = OutputFormat.Same,
    val quality: Int = 90,
    val removeDetails: Boolean = true,
)

object ImageMath {
    val LONGEST_PRESETS = listOf(4096, 2048, 1600, 1280, 1080, 720)
    val RATIO_PRESETS = listOf(Ratio(1, 1), Ratio(4, 5), Ratio(4, 3), Ratio(3, 2), Ratio(16, 9), Ratio(9, 16))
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
        SizeMode.WidthHeight -> frameDims(src, options)
    }

    fun frameDims(src: Dims, options: ResizeOptions): Dims {
        val w = options.width?.coerceIn(1, MAX_SIDE)
        val h = options.height?.coerceIn(1, MAX_SIDE)
        return when (options.aspect) {
            AspectChoice.Original -> when {
                w == null && h == null -> src
                w == null -> Dims(widthFor(h!!, src), h)
                h == null -> Dims(w, heightFor(w, src))
                else -> fitInside(src, Dims(w, h))
            }
            AspectChoice.Custom -> {
                val ratio = options.ratio.dims
                when {
                    w != null && h != null -> Dims(w, h)
                    w != null -> Dims(w, heightFor(w, ratio))
                    h != null -> Dims(widthFor(h, ratio), h)
                    else -> ratioFrame(src, ratio, options.fit)
                }
            }
        }
    }

    fun ratioFrame(src: Dims, ratio: Dims, fit: FitMode): Dims {
        val byWidth = src.width.toDouble() / ratio.width
        val byHeight = src.height.toDouble() / ratio.height
        val factor = if (fit == FitMode.Pad) max(byWidth, byHeight) else min(byWidth, byHeight)
        return scaled(ratio, factor)
    }

    fun needsFraming(src: Dims, frame: Dims): Boolean {
        val fitted = fitInside(src, frame)
        return abs(fitted.width - frame.width) > 1 || abs(fitted.height - frame.height) > 1
    }

    fun framed(src: Dims, options: ResizeOptions): Boolean =
        options.mode == SizeMode.WidthHeight && options.fit != FitMode.Stretch && needsFraming(src, targetDims(src, options))

    fun decodeDims(src: Dims, frame: Dims, fit: FitMode): Dims {
        val byWidth = frame.width.toDouble() / src.width
        val byHeight = frame.height.toDouble() / src.height
        return when (fit) {
            FitMode.Stretch -> frame
            FitMode.Crop -> scaled(src, max(byWidth, byHeight))
            FitMode.Pad -> scaled(src, min(byWidth, byHeight))
        }
    }

    fun placement(image: Dims, frame: Dims, fit: FitMode, align: Align): Placement {
        val full = PixelRect(0, 0, image.width, image.height)
        val canvas = PixelRect(0, 0, frame.width, frame.height)
        val ax = align.x.coerceIn(0f, 1f).toDouble()
        val ay = align.y.coerceIn(0f, 1f).toDouble()
        val byWidth = frame.width.toDouble() / image.width
        val byHeight = frame.height.toDouble() / image.height
        return when (fit) {
            FitMode.Stretch -> Placement(full, canvas)
            FitMode.Crop -> {
                val scale = max(byWidth, byHeight)
                val w = (frame.width / scale).roundToInt().coerceIn(1, image.width)
                val h = (frame.height / scale).roundToInt().coerceIn(1, image.height)
                val left = ((image.width - w) * ax).roundToInt()
                val top = ((image.height - h) * ay).roundToInt()
                Placement(PixelRect(left, top, left + w, top + h), canvas)
            }
            FitMode.Pad -> {
                val scale = min(byWidth, byHeight)
                val w = (image.width * scale).roundToInt().coerceIn(1, frame.width)
                val h = (image.height * scale).roundToInt().coerceIn(1, frame.height)
                val left = ((frame.width - w) * ax).roundToInt()
                val top = ((frame.height - h) * ay).roundToInt()
                Placement(full, PixelRect(left, top, left + w, top + h))
            }
        }
    }

    fun imageFrame(image: Dims, frameWidth: Float, frameHeight: Float, fit: FitMode, align: Align): FrameRect {
        if (fit == FitMode.Stretch) return FrameRect(0f, 0f, frameWidth, frameHeight)
        val byWidth = frameWidth / image.width
        val byHeight = frameHeight / image.height
        val scale = if (fit == FitMode.Crop) max(byWidth, byHeight) else min(byWidth, byHeight)
        val w = image.width * scale
        val h = image.height * scale
        return FrameRect(
            (frameWidth - w) * align.x.coerceIn(0f, 1f),
            (frameHeight - h) * align.y.coerceIn(0f, 1f),
            w,
            h,
        )
    }

    fun nudge(fraction: Float, dragPx: Float, slackPx: Float): Float =
        if (abs(slackPx) < 0.5f) fraction.coerceIn(0f, 1f) else (fraction + dragPx / slackPx).coerceIn(0f, 1f)

    fun padColorFor(choice: PadColor, format: EncodedFormat): PadColor =
        if (choice == PadColor.Transparent && format == EncodedFormat.Jpeg) PadColor.White else choice

    fun ratioLabel(dims: Dims): String {
        val divisor = gcd(dims.width, dims.height).coerceAtLeast(1)
        val w = dims.width / divisor
        val h = dims.height / divisor
        return if (w <= 50 && h <= 50) "$w:$h"
        else String.format(Locale.ROOT, "%.2f:1", dims.width.toDouble() / dims.height)
    }

    fun reduced(dims: Dims): Dims {
        val divisor = gcd(dims.width, dims.height).coerceAtLeast(1)
        return Dims(dims.width / divisor, dims.height / divisor)
    }

    fun matchingPreset(dims: Dims): Ratio? = RATIO_PRESETS.firstOrNull { reduced(it.dims) == reduced(dims) }

    fun sizeLimitKb(options: ResizeOptions): Int? =
        if (options.mode == SizeMode.TargetSize) options.targetKb else options.maxKb

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) abs(a) else gcd(b, a % b)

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
        val untouched = options.mode == SizeMode.Keep && options.format == OutputFormat.Same && options.maxKb == null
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
