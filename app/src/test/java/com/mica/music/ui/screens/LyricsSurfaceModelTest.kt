package com.mica.music.ui.screens

import com.mica.music.data.LyricLine
import com.mica.music.data.LyricsTiming
import com.mica.music.data.renderStateAt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsSurfaceModelTest {
    private val lines = listOf(
        LyricLine(1_000, "first", endTimeMs = 2_000),
        LyricLine(9_000, "second", endTimeMs = 10_000),
    )

    @Test fun fourSecondsStartAfterFlingAndOldTimerCannotStealANewerHold() = runTest {
        val follow = LyricsScrollAuthority()
        follow.beginGesture()
        val first = follow.handOffToFling()
        advanceTimeBy(5_000)
        assertFalse(follow.mayFollow)
        launch { LyricsSurfaceModel.resumeAfterFling(follow, first) }
        advanceTimeBy(2_000)
        follow.beginGesture()
        val second = follow.handOffToFling()
        launch { LyricsSurfaceModel.resumeAfterFling(follow, second) }
        advanceTimeBy(3_999)
        assertEquals(LyricsScrollMode.BROWSING_HOLD, follow.mode)
        assertEquals(0, follow.returnToCurrentRevision)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(LyricsScrollMode.RECOVERING, follow.mode)
        assertEquals(1, follow.returnToCurrentRevision)
        assertTrue(follow.mayFollow)
    }

    @Test fun seekInvalidatesPendingReturnAndUsesSourceIndexWithoutDoubleOffset() = runTest {
        val follow = LyricsScrollAuthority()
        follow.beginGesture()
        val token = follow.handOffToFling()
        launch { LyricsSurfaceModel.resumeAfterFling(follow, token) }
        runCurrent()
        val model = LyricsSurfaceModel(lines.renderStateAt(3_000))
        val seeks = mutableListOf<Int>()
        model.seek(1, follow) { seeks += LyricsTiming.seekPositionMs(it, 350) }
        assertEquals(listOf(8_650), seeks)
        assertEquals(LyricsScrollMode.FOLLOWING, follow.mode)
        advanceTimeBy(4_001)
        assertEquals(1, follow.returnToCurrentRevision)
        assertEquals(LyricsScrollMode.FOLLOWING, follow.mode)
        assertFalse(LyricsSurfaceModel.resumeAfterFling(follow, token))
    }

    @Test fun untimedOrInvalidLinesNeverSeekOrResetTheGesture() {
        val follow = LyricsScrollAuthority()
        follow.beginGesture()
        val plain = LyricsSurfaceModel(listOf(LyricLine(0, "plain")).renderStateAt(0))
        assertEquals(-1, plain.currentIndex)
        assertEquals(0, plain.displayIndex)
        plain.seek(0, follow) { error("untimed") }
        val model = LyricsSurfaceModel(lines.renderStateAt(0))
        model.seek(-1, follow) { error("synthetic row") }
        model.seek(2, follow) { error("past end") }
        assertEquals(LyricsScrollMode.BROWSING_DRAG, follow.mode)
    }

    @Test fun timelineDistinguishesTheFirstRowPreviewFromLetterReveal() {
        val before = LyricsSurfaceModel(lines.renderStateAt(999))
        assertEquals(0, before.displayIndex)
        assertEquals(-1, before.revealedIndex)
        val gap = LyricsSurfaceModel(lines.renderStateAt(5_500))
        assertEquals(0, gap.revealedIndex)
        assertEquals(0, gap.currentIndex)
        assertEquals(1, gap.interlude?.nextLyricIndex)
        assertEquals(0.5f, gap.cloudInterlude(5_500)!!.progress, 0f)
        assertNull(LyricsSurfaceModel(lines.renderStateAt(9_000)).interlude)
        assertEquals(1, LyricsSurfaceModel(lines.renderStateAt(11_000)).revealedIndex)
    }

    @Test fun onlyExplicitNonOverlappingGapsAtLeastSevenSecondsQualify() {
        for (end in listOf(null, 2_001, 6_000)) {
            val candidate = listOf(lines.first().copy(endTimeMs = end), lines.last())
            assertNull(LyricsSurfaceModel(candidate.renderStateAt(3_000)).interlude)
        }
        val overlap = listOf(LyricLine(0, "still singing", endTimeMs = 6_000)) + lines
        assertNull(LyricsSurfaceModel(overlap.renderStateAt(3_000)).interlude)
        assertNull(LyricsSurfaceModel(emptyList<LyricLine>().renderStateAt(0)).interlude)
    }
}
