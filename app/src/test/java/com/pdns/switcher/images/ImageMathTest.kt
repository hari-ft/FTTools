package com.pdns.switcher.images

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageMathTest {
    private val photo = Dims(4000, 3000)

    @Test
    fun percentScalesBothSides() {
        assertEquals(Dims(2000, 1500), ImageMath.percent(photo, 50))
        assertEquals(Dims(400, 300), ImageMath.percent(photo, 10))
        assertEquals(photo, ImageMath.percent(photo, 100))
    }

    @Test
    fun longestSideNeverUpscales() {
        assertEquals(Dims(2048, 1536), ImageMath.longestSide(photo, 2048))
        assertEquals(Dims(1080, 1440), ImageMath.longestSide(Dims(3000, 4000), 1440))
        assertEquals(Dims(800, 600), ImageMath.longestSide(Dims(800, 600), 2048))
    }

    @Test
    fun lockedAspectFieldsFollowEachOther() {
        assertEquals(750, ImageMath.heightFor(1000, photo))
        assertEquals(1333, ImageMath.widthFor(1000, photo))
        assertEquals(1, ImageMath.heightFor(1, Dims(1000, 10)))
    }

    @Test
    fun originalAspectFitsInsideBox() {
        val opts = ResizeOptions(mode = SizeMode.WidthHeight, width = 1000, height = 1000, aspect = AspectChoice.Original)
        assertEquals(Dims(1000, 750), ImageMath.targetDims(photo, opts))
        assertEquals(Dims(750, 1000), ImageMath.targetDims(Dims(3000, 4000), opts))
        assertFalse(ImageMath.framed(photo, opts))
    }

    @Test
    fun originalAspectWithOneField() {
        val opts = ResizeOptions(mode = SizeMode.WidthHeight, width = 800, height = null, aspect = AspectChoice.Original)
        assertEquals(Dims(800, 600), ImageMath.targetDims(photo, opts))
        assertEquals(Dims(1600, 1200), ImageMath.targetDims(photo, opts.copy(width = null, height = 1200)))
        assertEquals(photo, ImageMath.targetDims(photo, opts.copy(width = null)))
    }

    @Test
    fun customSizeUsesTypedWidthAndHeight() {
        val opts = ResizeOptions(mode = SizeMode.WidthHeight, width = 150, height = 200, aspect = AspectChoice.Custom, ratio = Ratio(16, 9))
        assertEquals(Dims(150, 200), ImageMath.targetDims(photo, opts))
        assertTrue(ImageMath.framed(photo, opts))
        assertFalse(ImageMath.framed(photo, opts.copy(fit = FitMode.Stretch)))
    }

    @Test
    fun typedSizeMatchesPreset() {
        assertEquals(Ratio(4, 3), ImageMath.matchingPreset(Dims(800, 600)))
        assertEquals(Ratio(9, 16), ImageMath.matchingPreset(Dims(1080, 1920)))
        assertNull(ImageMath.matchingPreset(Dims(150, 200)))
        assertEquals(Dims(3, 4), ImageMath.reduced(Dims(150, 200)))
    }

    @Test
    fun maxSizeAppliesOutsideTargetMode() {
        assertEquals(50, ImageMath.sizeLimitKb(ResizeOptions(mode = SizeMode.WidthHeight, maxKb = 50)))
        assertNull(ImageMath.sizeLimitKb(ResizeOptions(mode = SizeMode.WidthHeight)))
        assertEquals(500, ImageMath.sizeLimitKb(ResizeOptions(mode = SizeMode.TargetSize, maxKb = 50)))
        assertEquals(ProcessPlan.ReEncode, ImageMath.plan("image/jpeg", ResizeOptions(maxKb = 50)))
    }

    @Test
    fun customRatioDerivesOtherSide() {
        val opts = ResizeOptions(mode = SizeMode.WidthHeight, aspect = AspectChoice.Custom, ratio = Ratio(16, 9), width = 1920)
        assertEquals(Dims(1920, 1080), ImageMath.targetDims(photo, opts))
        assertEquals(Dims(1080, 1350), ImageMath.targetDims(photo, opts.copy(ratio = Ratio(4, 5), width = null, height = 1350)))
    }

    @Test
    fun customRatioWithoutSizeUsesSourceResolution() {
        val crop = ResizeOptions(mode = SizeMode.WidthHeight, aspect = AspectChoice.Custom, ratio = Ratio(1, 1), fit = FitMode.Crop)
        assertEquals(Dims(3000, 3000), ImageMath.targetDims(photo, crop))
        assertEquals(Dims(4000, 4000), ImageMath.targetDims(photo, crop.copy(fit = FitMode.Pad)))
    }

    @Test
    fun ratioIsClamped() {
        assertEquals(Dims(1, 1000), Ratio(0, 5000).dims)
        assertEquals("1:1000", Ratio(-3, 5000).label)
    }

    @Test
    fun needsFramingToleratesRounding() {
        assertFalse(ImageMath.needsFraming(photo, Dims(1001, 750)))
        assertTrue(ImageMath.needsFraming(photo, Dims(1000, 1000)))
    }

    @Test
    fun decodeDimsCoverOrFitFrame() {
        val frame = Dims(1000, 1000)
        assertEquals(Dims(1333, 1000), ImageMath.decodeDims(photo, frame, FitMode.Crop))
        assertEquals(Dims(1000, 750), ImageMath.decodeDims(photo, frame, FitMode.Pad))
        assertEquals(frame, ImageMath.decodeDims(photo, frame, FitMode.Stretch))
    }

    @Test
    fun cropPlacementFollowsAlignment() {
        val image = Dims(1333, 1000)
        val frame = Dims(1000, 1000)
        val full = PixelRect(0, 0, 1000, 1000)
        assertEquals(Placement(PixelRect(0, 0, 1000, 1000), full), ImageMath.placement(image, frame, FitMode.Crop, Align(0f, 0.5f)))
        assertEquals(Placement(PixelRect(167, 0, 1167, 1000), full), ImageMath.placement(image, frame, FitMode.Crop, Align.Center))
        assertEquals(Placement(PixelRect(333, 0, 1333, 1000), full), ImageMath.placement(image, frame, FitMode.Crop, Align(1f, 0f)))
    }

    @Test
    fun cropPlacementScalesSourceRegion() {
        val placed = ImageMath.placement(photo, Dims(1000, 1000), FitMode.Crop, Align(0f, 1f))
        assertEquals(PixelRect(0, 0, 3000, 3000), placed.source)
        val tall = ImageMath.placement(Dims(3000, 4000), Dims(1000, 1000), FitMode.Crop, Align(0.5f, 1f))
        assertEquals(PixelRect(0, 1000, 3000, 4000), tall.source)
    }

    @Test
    fun padPlacementFollowsAlignment() {
        val image = Dims(1000, 750)
        val frame = Dims(1000, 1000)
        val full = PixelRect(0, 0, 1000, 750)
        assertEquals(Placement(full, PixelRect(0, 0, 1000, 750)), ImageMath.placement(image, frame, FitMode.Pad, Align(0.5f, 0f)))
        assertEquals(Placement(full, PixelRect(0, 125, 1000, 875)), ImageMath.placement(image, frame, FitMode.Pad, Align.Center))
        assertEquals(Placement(full, PixelRect(0, 250, 1000, 1000)), ImageMath.placement(image, frame, FitMode.Pad, Align(0.5f, 1f)))
    }

    @Test
    fun padPlacementScalesLargeImage() {
        val placed = ImageMath.placement(photo, Dims(1080, 1920), FitMode.Pad, Align.Center)
        assertEquals(PixelRect(0, 0, 4000, 3000), placed.source)
        assertEquals(PixelRect(0, 555, 1080, 1365), placed.destination)
    }

    @Test
    fun stretchPlacementUsesWholeImageAndFrame() {
        val placed = ImageMath.placement(photo, Dims(500, 500), FitMode.Stretch, Align(0f, 0f))
        assertEquals(Placement(PixelRect(0, 0, 4000, 3000), PixelRect(0, 0, 500, 500)), placed)
    }

    @Test
    fun alignmentOutsideRangeIsClamped() {
        val placed = ImageMath.placement(Dims(1333, 1000), Dims(1000, 1000), FitMode.Crop, Align(5f, -1f))
        assertEquals(PixelRect(333, 0, 1333, 1000), placed.source)
    }

    @Test
    fun imageFrameMatchesFitAndAlignment() {
        assertFrame(FrameRect(-50f, 0f, 400f, 300f), ImageMath.imageFrame(photo, 300f, 300f, FitMode.Crop, Align.Center))
        assertFrame(FrameRect(0f, 75f, 300f, 225f), ImageMath.imageFrame(photo, 300f, 300f, FitMode.Pad, Align(0f, 1f)))
        assertFrame(FrameRect(0f, 0f, 300f, 300f), ImageMath.imageFrame(photo, 300f, 300f, FitMode.Stretch, Align(1f, 1f)))
    }

    private fun assertFrame(expected: FrameRect, actual: FrameRect) {
        assertEquals(expected.left, actual.left, 0.01f)
        assertEquals(expected.top, actual.top, 0.01f)
        assertEquals(expected.width, actual.width, 0.01f)
        assertEquals(expected.height, actual.height, 0.01f)
    }

    @Test
    fun nudgeMovesAlignmentWithDrag() {
        assertEquals(0.25f, ImageMath.nudge(0.5f, 25f, -100f), 0.0001f)
        assertEquals(0.75f, ImageMath.nudge(0.5f, 25f, 100f), 0.0001f)
        assertEquals(1f, ImageMath.nudge(0.9f, 500f, 100f), 0.0001f)
        assertEquals(0f, ImageMath.nudge(0.1f, 500f, -100f), 0.0001f)
        assertEquals(0.5f, ImageMath.nudge(0.5f, 40f, 0.2f), 0.0001f)
    }

    @Test
    fun transparentPadOnlyForFormatsWithAlpha() {
        assertEquals(PadColor.White, ImageMath.padColorFor(PadColor.Transparent, EncodedFormat.Jpeg))
        assertEquals(PadColor.Transparent, ImageMath.padColorFor(PadColor.Transparent, EncodedFormat.Png))
        assertEquals(PadColor.Transparent, ImageMath.padColorFor(PadColor.Transparent, EncodedFormat.WebP))
        assertEquals(PadColor.Black, ImageMath.padColorFor(PadColor.Black, EncodedFormat.Jpeg))
    }

    @Test
    fun ratioLabelReduces() {
        assertEquals("4:3", ImageMath.ratioLabel(photo))
        assertEquals("16:9", ImageMath.ratioLabel(Dims(1920, 1080)))
        assertEquals("1:1", ImageMath.ratioLabel(Dims(500, 500)))
        assertEquals("1.33:1", ImageMath.ratioLabel(Dims(1001, 750)))
    }

    @Test
    fun keepAndTargetSizeKeepDimensions() {
        assertEquals(photo, ImageMath.targetDims(photo, ResizeOptions(mode = SizeMode.Keep)))
        assertEquals(photo, ImageMath.targetDims(photo, ResizeOptions(mode = SizeMode.TargetSize)))
    }

    @Test
    fun capPixelsStaysUnderLimit() {
        val capped = ImageMath.capPixels(Dims(20000, 15000), 40_000_000)
        assertTrue(capped.pixels <= 40_000_000)
        assertEquals(4.0 / 3.0, capped.width.toDouble() / capped.height, 0.01)
        assertEquals(photo, ImageMath.capPixels(photo, 40_000_000))
    }

    @Test
    fun bestQualityFindsHighestThatFits() {
        val sizeAt: (Int) -> Long = { q -> q * 10_000L }
        assertEquals(50, ImageMath.bestQuality(500_000, 20, 95, sizeAt))
        assertEquals(95, ImageMath.bestQuality(10_000_000, 20, 95, sizeAt))
        assertNull(ImageMath.bestQuality(100_000, 20, 95, sizeAt))
    }

    @Test
    fun bestQualityUsesFewEncodes() {
        var calls = 0
        ImageMath.bestQuality(400_000, 20, 95) { q -> calls++; q * 10_000L }
        assertTrue("used $calls encodes", calls <= 7)
    }

    @Test
    fun shrinkFactorIsBounded() {
        assertEquals(0.475, ImageMath.shrinkFactor(4_000_000, 1_000_000), 0.001)
        assertEquals(0.1, ImageMath.shrinkFactor(100_000_000, 10_000), 0.0001)
        assertEquals(0.9, ImageMath.shrinkFactor(1_010_000, 1_000_000), 0.0001)
        assertEquals(0.9, ImageMath.shrinkFactor(0, 1_000_000), 0.0001)
    }

    @Test
    fun planPicksLosslessOnlyForUntouchedJpeg() {
        val keep = ResizeOptions(mode = SizeMode.Keep, format = OutputFormat.Same, removeDetails = true)
        assertEquals(ProcessPlan.LosslessStrip, ImageMath.plan("image/jpeg", keep))
        assertEquals(ProcessPlan.ReEncode, ImageMath.plan("image/png", keep))
        assertEquals(ProcessPlan.Copy, ImageMath.plan("image/jpeg", keep.copy(removeDetails = false)))
        assertEquals(ProcessPlan.ReEncode, ImageMath.plan("image/jpeg", keep.copy(mode = SizeMode.Percent)))
        assertEquals(ProcessPlan.ReEncode, ImageMath.plan("image/jpeg", keep.copy(format = OutputFormat.Jpeg)))
    }

    @Test
    fun sameFormatResolvesFromSource() {
        assertEquals(EncodedFormat.Png, ImageMath.resolveFormat(OutputFormat.Same, "image/png"))
        assertEquals(EncodedFormat.WebP, ImageMath.resolveFormat(OutputFormat.Same, "image/webp"))
        assertEquals(EncodedFormat.Jpeg, ImageMath.resolveFormat(OutputFormat.Same, "image/heic"))
        assertEquals(EncodedFormat.Jpeg, ImageMath.resolveFormat(OutputFormat.Same, null))
        assertEquals(EncodedFormat.WebP, ImageMath.resolveFormat(OutputFormat.WebP, "image/jpeg"))
    }

    @Test
    fun editedNameAddsSuffixBeforeExtension() {
        assertEquals("IMG_1234-edited.jpg", ImageMath.editedName("IMG_1234.jpg", "jpg"))
        assertEquals("IMG_1234-edited.webp", ImageMath.editedName("IMG_1234.HEIC", "webp"))
        assertEquals("my.photo-edited.png", ImageMath.editedName("my.photo.png", "png"))
        assertEquals("noext-edited.jpg", ImageMath.editedName("noext", "jpg"))
        assertEquals("image-edited.jpg", ImageMath.editedName(".jpg", "jpg"))
    }

    @Test
    fun formatsBytes() {
        assertEquals("512 B", ImageMath.formatBytes(512))
        assertEquals("200 KB", ImageMath.formatBytes(200 * 1024))
        assertEquals("2.5 MB", ImageMath.formatBytes(5 * 512 * 1024))
    }
}
