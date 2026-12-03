package com.pdns.switcher.pdf

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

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

enum class PdfQuality(val label: String, val longEdgePx: Int, val jpegQuality: Int) {
    High("High", 2400, 90),
    Medium("Medium", 1600, 75),
    Small("Small", 1100, 55),
}

data class PageLayout(val pageWidth: Int, val pageHeight: Int, val left: Float, val top: Float, val width: Float, val height: Float)

object PdfLayout {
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

    fun longEdgeFor(quality: PdfQuality, pageCount: Int, pixelBudget: Long): Int {
        if (pageCount <= 0) return quality.longEdgePx
        val perPage = pixelBudget / pageCount
        val fromBudget = sqrt(perPage * 4.0 / 3.0).toInt()
        return minOf(quality.longEdgePx, max(600, fromBudget))
    }
}
