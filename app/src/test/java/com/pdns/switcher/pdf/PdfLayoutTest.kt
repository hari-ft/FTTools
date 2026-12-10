package com.pdns.switcher.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun originalKeepsSizeUpToTheSafetyCap() {
        assertEquals(PixelSize(3000, 4000), PdfLayout.targetPixels(3000, 4000, PageSize.A4, PageMargin.Small, ImageResolution.Original))
        assertEquals(PixelSize(4096, 3072), PdfLayout.targetPixels(8000, 6000, PageSize.A4, PageMargin.Small, ImageResolution.Original))
    }

    @Test
    fun pixelLimitScalesLongestSideAndNeverEnlarges() {
        assertEquals(PixelSize(1600, 1200), PdfLayout.targetPixels(4000, 3000, PageSize.A4, PageMargin.Small, ImageResolution.Px1600))
        assertEquals(PixelSize(900, 1200), PdfLayout.targetPixels(3000, 4000, PageSize.Letter, PageMargin.None, ImageResolution.Px1200))
        assertEquals(PixelSize(800, 600), PdfLayout.targetPixels(800, 600, PageSize.A4, PageMargin.Small, ImageResolution.Px2400))
    }

    @Test
    fun dpiUsesTheDrawnSizeOnThePage() {
        assertEquals(PixelSize(1240, 1653), PdfLayout.targetPixels(3000, 4000, PageSize.A4, PageMargin.None, ImageResolution.Dpi150))
        assertEquals(PixelSize(2480, 3306), PdfLayout.targetPixels(3000, 4000, PageSize.A4, PageMargin.None, ImageResolution.Dpi300))
        assertEquals(PixelSize(1169, 779), PdfLayout.targetPixels(1200, 800, PageSize.FitToImage, PageMargin.Small, ImageResolution.Dpi100))
        assertEquals(PixelSize(500, 400), PdfLayout.targetPixels(500, 400, PageSize.A4, PageMargin.Normal, ImageResolution.Dpi300))
    }

    @Test
    fun dpiLimitShrinksWithLargerMargins() {
        val none = PdfLayout.longEdgeLimit(3000, 4000, PageSize.A4, PageMargin.None, ImageResolution.Dpi150)
        val normal = PdfLayout.longEdgeLimit(3000, 4000, PageSize.A4, PageMargin.Normal, ImageResolution.Dpi150)
        assertEquals(1653, none)
        assertTrue(normal < none)
    }

    @Test
    fun samplesAreSpreadEvenly() {
        assertEquals(listOf(0, 1, 2), PdfLayout.sampleIndices(3, 6))
        assertEquals(listOf(0, 19, 39, 59, 79, 99), PdfLayout.sampleIndices(100, 6))
        assertEquals(listOf(0), PdfLayout.sampleIndices(10, 1))
        assertEquals(emptyList<Int>(), PdfLayout.sampleIndices(0, 6))
    }

    @Test
    fun estimateScalesSamplesToAllPagesPlusOverhead() {
        assertEquals(10_000_000L + PdfLayout.FILE_OVERHEAD_BYTES + 100 * PdfLayout.PAGE_OVERHEAD_BYTES, PdfLayout.estimateBytes(600_000, 6, 100))
        assertEquals(0L, PdfLayout.estimateBytes(600_000, 0, 100))
        assertEquals(0L, PdfLayout.estimateBytes(600_000, 6, 0))
    }
}
