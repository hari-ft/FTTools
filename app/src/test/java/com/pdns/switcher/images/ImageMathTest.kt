package com.pdns.switcher.images

import org.junit.Assert.assertEquals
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
    fun widthHeightModeLockedFitsInsideBox() {
        val opts = ResizeOptions(mode = SizeMode.WidthHeight, width = 1000, height = 1000, lockAspect = true)
        assertEquals(Dims(1000, 750), ImageMath.targetDims(photo, opts))
        assertEquals(Dims(750, 1000), ImageMath.targetDims(Dims(3000, 4000), opts))
    }

    @Test
    fun widthHeightModeUnlockedStretches() {
        val opts = ResizeOptions(mode = SizeMode.WidthHeight, width = 1000, height = 1000, lockAspect = false)
        assertEquals(Dims(1000, 1000), ImageMath.targetDims(photo, opts))
    }

    @Test
    fun widthHeightModeWithOneField() {
        val locked = ResizeOptions(mode = SizeMode.WidthHeight, width = 800, height = null, lockAspect = true)
        assertEquals(Dims(800, 600), ImageMath.targetDims(photo, locked))
        val unlocked = locked.copy(lockAspect = false)
        assertEquals(Dims(800, 3000), ImageMath.targetDims(photo, unlocked))
        val none = locked.copy(width = null)
        assertEquals(photo, ImageMath.targetDims(photo, none))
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
