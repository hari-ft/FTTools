package com.pdns.switcher.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfLayoutTest {
    @Test
    fun portraitImageOnA4IsCentredWithinMargins() {
        val l = PdfLayout.layout(1000, 2000, PageSize.A4, PageMargin.Normal)
        assertEquals(595, l.pageWidth)
        assertEquals(842, l.pageHeight)
        assertEquals(770f, l.height, 0.01f)
        assertEquals(385f, l.width, 0.01f)
        assertEquals(36f, l.top, 0.01f)
        assertEquals((595 - 385) / 2f, l.left, 0.01f)
    }

    @Test
    fun landscapeImageGetsLandscapePage() {
        val l = PdfLayout.layout(1600, 1200, PageSize.Letter, PageMargin.None)
        assertEquals(792, l.pageWidth)
        assertEquals(612, l.pageHeight)
        assertEquals(792f, l.width, 0.01f)
        assertEquals(594f, l.height, 0.01f)
        assertEquals(9f, l.top, 0.01f)
    }

    @Test
    fun fitToImagePageMatchesImageShapePlusMargins() {
        val l = PdfLayout.layout(1200, 800, PageSize.FitToImage, PageMargin.Small)
        assertEquals(842 + 36, l.pageWidth)
        assertEquals(561 + 36, l.pageHeight)
        assertEquals(18f, l.left, 0.5f)
        assertEquals(18f, l.top, 0.5f)
    }

    @Test
    fun longEdgeShrinksForManyPages() {
        assertEquals(1600, PdfLayout.longEdgeFor(PdfQuality.Medium, 10, 150_000_000))
        assertEquals(1414, PdfLayout.longEdgeFor(PdfQuality.Medium, 100, 150_000_000))
        assertEquals(600, PdfLayout.longEdgeFor(PdfQuality.High, 10_000, 150_000_000))
    }
}
