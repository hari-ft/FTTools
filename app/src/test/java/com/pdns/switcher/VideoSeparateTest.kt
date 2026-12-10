package com.pdns.switcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSeparateTest {
    @Test
    fun h264WithAacIsCopiedLosslessly() {
        val plan = VideoSplitter.separatePlan(true, true, "video/avc", "audio/mp4a-latm")
        assertTrue(plan.videoLossless)
        assertTrue(plan.audioLossless)
        assertNull(plan.problem)
    }

    @Test
    fun nonMp4CodecsFallBackToReEncoding() {
        val plan = VideoSplitter.separatePlan(true, true, "video/x-vnd.on2.vp9", "audio/opus")
        assertFalse(plan.videoLossless)
        assertFalse(plan.audioLossless)
        assertNull(plan.problem)
    }

    @Test
    fun amrAudioIsConvertedToAac() {
        assertFalse(VideoSplitter.separatePlan(true, true, "video/hevc", "audio/3gpp").audioLossless)
    }

    @Test
    fun unreadableContainerIsReEncoded() {
        val plan = VideoSplitter.separatePlan(true, true, null, null)
        assertFalse(plan.videoLossless)
        assertFalse(plan.audioLossless)
    }

    @Test
    fun videoWithoutSoundCannotBeSeparated() {
        assertNotNull(VideoSplitter.separatePlan(true, false, "video/avc", null).problem)
        assertNotNull(VideoSplitter.separatePlan(false, true, null, "audio/mp4a-latm").problem)
    }

    @Test
    fun negativeAudioTimestampsAreShiftedToStartAtZero() {
        val origin = VideoSplitter.streamOrigin(-21_333L)
        assertEquals(0L, VideoSplitter.shiftedTime(-21_333L, origin))
        assertEquals(21_333L, VideoSplitter.shiftedTime(0L, origin))
        assertEquals(1_021_333L, VideoSplitter.shiftedTime(1_000_000L, origin))
    }

    @Test
    fun positiveTimestampsAreKeptAsTheyAre() {
        val origin = VideoSplitter.streamOrigin(33_000L)
        assertEquals(0L, origin)
        assertEquals(33_000L, VideoSplitter.shiftedTime(33_000L, origin))
    }

    @Test
    fun shareMimeMatchesThePartTypes() {
        assertEquals("video/mp4", SplitHistory.shareMime(listOf(SplitPartType.VIDEO, SplitPartType.VIDEO)))
        assertEquals("audio/mp4", SplitHistory.shareMime(listOf(SplitPartType.AUDIO)))
        assertEquals("*/*", SplitHistory.shareMime(listOf(SplitPartType.VIDEO, SplitPartType.AUDIO)))
    }

    @Test
    fun savedLabelNamesEachDestination() {
        assertEquals("Movies/FTTools/clip", SplitHistory.savedLabel(listOf(SplitPartType.VIDEO), "clip"))
        assertEquals("Music/FTTools/clip", SplitHistory.savedLabel(listOf(SplitPartType.AUDIO), "clip"))
        assertEquals(
            "Movies/FTTools/clip and Music/FTTools/clip",
            SplitHistory.savedLabel(listOf(SplitPartType.AUDIO, SplitPartType.VIDEO), "clip"),
        )
    }

    @Test
    fun separatedFilesArePublishedUnderTheVideoName() {
        val video = SplitPart(VideoSplitter.VIDEO_FILE, 1, 1, null, SplitPartType.VIDEO)
        val audio = SplitPart(VideoSplitter.AUDIO_FILE, 1, 1, null, SplitPartType.AUDIO)
        val separated = SplitRecord("separate-1", "My trip.mp4", 0, 0, true, listOf(video, audio), SplitKind.SEPARATE)
        assertEquals("My trip-video.mp4", SplitHistory.publishName(separated, video))
        assertEquals("My trip-audio.m4a", SplitHistory.publishName(separated, audio))
        val part = SplitPart("part-01.mp4", 1, 1, null)
        val split = SplitRecord("split-1", "My trip.mp4", 0, 90, true, listOf(part))
        assertEquals("part-01.mp4", SplitHistory.publishName(split, part))
    }

    @Test
    fun unknownKeysFallBackToSplitAndVideo() {
        assertEquals(SplitKind.SPLIT, SplitKind.fromKey(""))
        assertEquals(SplitKind.SEPARATE, SplitKind.fromKey("separate"))
        assertEquals(SplitPartType.VIDEO, SplitPartType.fromKey(null))
        assertEquals(SplitPartType.AUDIO, SplitPartType.fromKey("audio"))
    }
}
