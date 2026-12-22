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

    @Test fun introActivatesForLeadingGapAtLeastFourSecondsEvenWithoutEndTime() {
        val plainLrc = listOf(
            LyricLine(4_000, "first"),
            LyricLine(10_000, "second"),
        )
        val atStart = LyricsSurfaceModel(plainLrc.renderStateAt(0))
        assertEquals(4_000, atStart.intro?.endTimeMs)
        assertNull(atStart.interlude)
        assertEquals(0f, atStart.cloudInterlude(0)!!.progress, 0.0001f)
        assertNull(atStart.cloudInterlude(0)!!.previousIndex)
        assertEquals(0, atStart.cloudInterlude(0)!!.nextIndex)

        val mid = LyricsSurfaceModel(plainLrc.renderStateAt(2_000))
        assertEquals(0.5f, mid.cloudInterlude(2_000)!!.progress, 0.0001f)
        val items = expandedLyricsDisplayItems(plainLrc, mid.interlude, mid.intro)
        assertTrue(items.first() is ExpandedLyricDisplayItem.Intro)
        assertEquals(3, items.size)

        assertNull(LyricsSurfaceModel(plainLrc.renderStateAt(4_000)).intro)

        val shortIntro = listOf(LyricLine(3_999, "too short"))
        assertNull(LyricsSurfaceModel(shortIntro.renderStateAt(1_000)).intro)
        assertNull(LyricsSurfaceModel(shortIntro.renderStateAt(1_000)).cloudInterlude(1_000))
    }

    @Test fun hidingLeadingCreditsExposesFourSecondIntroAutomatically() {
        val doc = com.mica.music.data.LyricsDocument(
            format = com.mica.music.data.LyricsFormat.LRC,
            lines = listOf(
                com.mica.music.data.LyricLineNode(
                    id = "0",
                    startMs = 0,
                    parts = listOf(com.mica.music.data.LyricTextPart(com.mica.music.data.LyricTextRole.ORIGINAL, "作词：张三")),
                ),
                com.mica.music.data.LyricLineNode(
                    id = "1",
                    startMs = 12_000,
                    parts = listOf(com.mica.music.data.LyricTextPart(com.mica.music.data.LyricTextRole.ORIGINAL, "真正的首句")),
                ),
            ),
        )
        assertNull(LyricsSurfaceModel(doc.renderStateAt(2_000)).intro)

        val hidden = com.mica.music.data.LyricsMetadataFilter.filter(doc)
        val introModel = LyricsSurfaceModel(hidden.renderStateAt(2_000))
        assertEquals(12_000, introModel.intro?.endTimeMs)
    }

    @Test fun classicIntroRulerVisualsFadesInAdvancesAndExitsSmoothlyBeforeFirstLine() {
        val atZero = classicIntroRulerVisuals(endMs = 6_000, positionMs = 0)
        assertEquals(0f, atZero.fillProgress, 0.0001f)
        assertEquals(0f, atZero.globalAlpha, 0.0001f)

        val mid = classicIntroRulerVisuals(endMs = 6_000, positionMs = 3_000)
        assertTrue(mid.fillProgress in 0.5f..0.6f)
        assertEquals(1f, mid.globalAlpha, 0.0001f)
        assertEquals(0f, mid.exitShiftFraction, 0.0001f)

        val exiting = classicIntroRulerVisuals(endMs = 6_000, positionMs = 5_775)
        assertEquals(1f, exiting.fillProgress, 0.0001f)
        assertTrue(exiting.globalAlpha in 0.1f..0.9f)
        assertTrue(exiting.exitShiftFraction in 0.1f..0.9f)

        val atEnd = classicIntroRulerVisuals(endMs = 6_000, positionMs = 6_000)
        assertEquals(1f, atEnd.fillProgress, 0.0001f)
        assertEquals(0f, atEnd.globalAlpha, 0.0001f)
    }
}
