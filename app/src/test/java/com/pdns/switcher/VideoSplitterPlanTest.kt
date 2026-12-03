package com.pdns.switcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSplitterPlanTest {
    private val s = 1_000_000L

    private fun everyTwoSeconds(durationUs: Long) = (0 until durationUs step 2 * s).toList()

    private fun assertCovers(pieces: List<Piece>, durationUs: Long) {
        assertEquals(0L, pieces.first().startUs)
        assertEquals(durationUs, pieces.last().endUs)
        pieces.zipWithNext().forEach { (a, b) -> assertEquals(a.endUs, b.startUs) }
    }

    @Test
    fun phoneVideoIsCutLosslesslyWithinWhatsAppLimit() {
        val duration = 220 * s
        val plan = VideoSplitter.plan(everyTwoSeconds(duration), duration, null, 90)
        assertTrue(plan.lossless)
        assertEquals(listOf(90 * s, 90 * s, 40 * s), plan.pieces.map { it.durationUs })
        assertCovers(plan.pieces, duration)
    }

    @Test
    fun piecesEndOnLastKeyframeBeforeLimit() {
        val duration = 200 * s
        val keyframes = (0 until duration step 7 * s).toList()
        val plan = VideoSplitter.plan(keyframes, duration, null, 60)
        assertTrue(plan.lossless)
        assertTrue(plan.pieces.all { it.durationUs <= 60 * s })
        assertEquals(56 * s, plan.pieces.first().durationUs)
        assertCovers(plan.pieces, duration)
    }

    @Test
    fun shortVideoStaysOnePiece() {
        val plan = VideoSplitter.plan(everyTwoSeconds(45 * s), 45 * s, null, 60)
        assertTrue(plan.lossless)
        assertEquals(1, plan.pieces.size)
    }

    @Test
    fun farApartKeyframesFallBackToReEncodingUnderLimit() {
        val duration = 200 * s
        val plan = VideoSplitter.plan(listOf(0L, 100 * s), duration, null, 60)
        assertFalse(plan.lossless)
        assertNull(plan.reEncodeReason)
        assertTrue(plan.pieces.all { it.durationUs < 60 * s })
        assertEquals(4, plan.pieces.size)
        assertCovers(plan.pieces, duration)
    }

    @Test
    fun unsupportedFormatIsReEncodedWithItsReason() {
        val duration = 150 * s
        val plan = VideoSplitter.plan(emptyList(), duration, "this file format can't be cut directly", 90)
        assertFalse(plan.lossless)
        assertEquals("this file format can't be cut directly", plan.reEncodeReason)
        assertTrue(plan.pieces.all { it.durationUs < 90 * s })
        assertCovers(plan.pieces, duration)
    }

    @Test
    fun reEncodedPiecesStayUnderEveryLimit() {
        listOf(5, 60, 90, 600).forEach { limit ->
            listOf(7 * s, 61 * s, 3_601 * s + 123).forEach { duration ->
                val pieces = VideoSplitter.plan(emptyList(), duration, "x", limit).pieces
                assertTrue(pieces.all { it.durationUs <= limit * s - VideoSplitter.RE_ENCODE_MARGIN_US })
                assertCovers(pieces, duration)
            }
        }
    }
}
