package com.pdns.switcher.pdf

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PageSize(val label: String, val shortPt: Int, val longPt: Int) {
    A4("A4", 595, 842),
    Letter("Letter", 612, 792),
    FitToImage("Fit to image", 0, 842),
}

enum class PageMargin(val label: String, val points: Int) {
    None("None", 0),
    Small("Small", 18),
    Normal("Normal", 36),
}

enum class PdfQuality(val label: String, val jpegQuality: Int) {
    Best("Best", 92),
    High("High", 85),
    Medium("Medium", 75),
    Low("Low", 60),
    Smallest("Smallest", 45),
}

enum class ImageResolution(val label: String, val longEdgePx: Int?, val dpi: Int?) {
    Original("Original", null, null),
    Px2400("2400 px longest side", 2400, null),
    Px1600("1600 px longest side", 1600, null),
    Px1200("1200 px longest side", 1200, null),
    Dpi300("300 DPI · print", null, 300),
    Dpi150("150 DPI · screen", null, 150),
    Dpi100("100 DPI · smallest", null, 100),
}

data class PageLayout(val pageWidth: Int, val pageHeight: Int, val left: Float, val top: Float, val width: Float, val height: Float)

data class PixelSize(val width: Int, val height: Int)

object PdfLayout {
    const val MAX_EDGE_PX = 4096
    const val FILE_OVERHEAD_BYTES = 400L
    const val PAGE_OVERHEAD_BYTES = 450L
    const val ESTIMATE_SAMPLES = 6

    fun layout(imageWidth: Int, imageHeight: Int, size: PageSize, margin: PageMargin): PageLayout {
        val m = margin.points
        val landscape = imageWidth > imageHeight
        val (pageW, pageH) = when (size) {
            PageSize.FitToImage -> {
                val scale = size.longPt.toDouble() / max(imageWidth, imageHeight)
                max(1, (imageWidth * scale).roundToInt()) + 2 * m to max(1, (imageHeight * scale).roundToInt()) + 2 * m
            }
            else -> if (landscape) size.longPt to size.shortPt else size.shortPt to size.longPt
        }
        val boxW = (pageW - 2 * m).toFloat()
        val boxH = (pageH - 2 * m).toFloat()
        val scale = minOf(boxW / imageWidth, boxH / imageHeight)
        val w = imageWidth * scale
        val h = imageHeight * scale
        return PageLayout(pageW, pageH, (pageW - w) / 2f, (pageH - h) / 2f, w, h)
    }

    fun longEdgeLimit(imageWidth: Int, imageHeight: Int, size: PageSize, margin: PageMargin, resolution: ImageResolution, cap: Int = MAX_EDGE_PX): Int {
        var limit = min(cap, resolution.longEdgePx ?: cap)
        resolution.dpi?.let { dpi ->
            val placed = layout(imageWidth, imageHeight, size, margin)
            val drawnLongPt = max(placed.width, placed.height).toDouble()
            limit = min(limit, max(1, (drawnLongPt * dpi / 72.0).roundToInt()))
        }
        return limit
    }

    fun targetPixels(imageWidth: Int, imageHeight: Int, size: PageSize, margin: PageMargin, resolution: ImageResolution, cap: Int = MAX_EDGE_PX): PixelSize {
        if (imageWidth <= 0 || imageHeight <= 0) return PixelSize(max(1, imageWidth), max(1, imageHeight))
        val longest = max(imageWidth, imageHeight)
        val limit = longEdgeLimit(imageWidth, imageHeight, size, margin, resolution, cap)
        if (longest <= limit) return PixelSize(imageWidth, imageHeight)
        return PixelSize(scaled(imageWidth, limit, longest), scaled(imageHeight, limit, longest))
    }

    fun sampleIndices(count: Int, maxSamples: Int = ESTIMATE_SAMPLES): List<Int> {
        if (count <= 0 || maxSamples <= 0) return emptyList()
        if (count <= maxSamples) return (0 until count).toList()
        if (maxSamples == 1) return listOf(0)
        return (0 until maxSamples).map { it * (count - 1) / (maxSamples - 1) }.distinct()
    }

    fun estimateBytes(sampleBytes: Long, sampleCount: Int, pageCount: Int): Long {
        if (pageCount <= 0 || sampleCount <= 0) return 0L
        val images = sampleBytes * pageCount / sampleCount
        return images + FILE_OVERHEAD_BYTES + PAGE_OVERHEAD_BYTES * pageCount
    }

    private fun scaled(side: Int, limit: Int, longest: Int): Int =
        max(1, ((side.toLong() * limit + longest / 2) / longest).toInt())
}
