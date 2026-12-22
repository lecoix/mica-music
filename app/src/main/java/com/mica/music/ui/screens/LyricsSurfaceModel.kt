package com.mica.music.ui.screens

import com.mica.music.data.LyricLine
import com.mica.music.data.LyricsRenderState
import com.mica.music.data.LyricsTimelinePhase
import com.mica.music.data.LyricsTiming
import kotlinx.coroutines.delay

/** A view of the existing session snapshot. Never rebuild a session or parse lyrics here. */
@JvmInline
internal value class LyricsSurfaceModel(private val state: LyricsRenderState) {
    val canSeek: Boolean get() = state.hasTimedLyrics
    val currentIndex: Int get() = state.activeLineIndex

    // Compact, landscape and cloud preview row zero even before playback reaches it.
    val displayIndex: Int get() = currentIndex.coerceIn(0, state.lyrics.lastIndex.coerceAtLeast(0))

    // Letter reveals nothing before the first cue and retains written text across gaps.
    val revealedIndex: Int get() = when (val phase = state.timeline.phase) {
        is LyricsTimelinePhase.Line -> phase.index
        is LyricsTimelinePhase.Gap -> phase.previousIndex
        LyricsTimelinePhase.BeforeFirstLine -> -1
        LyricsTimelinePhase.AfterLastLine -> state.document.lines.lastIndex
    }

    /** Leading instrumental intro before the first timed lyric when >= 4s. */
    val intro: ExpandedLyricDisplayItem.Intro?
        get() {
            if (!state.hasTimedLyrics) return null
            if (state.timeline.phase !is LyricsTimelinePhase.BeforeFirstLine) return null
            val firstStart = state.lyrics.firstOrNull()?.timeMs ?: return null
            if (!LyricsTiming.isIntroGap(firstStart) || state.positionMs !in 0 until firstStart) return null
            return ExpandedLyricDisplayItem.Intro(endTimeMs = firstStart)
        }

    /** The slot lasts until the next line. A long distance between starts alone is insufficient. */
    val interlude: ExpandedLyricDisplayItem.Interlude?
        get() {
            val gap = state.timeline.phase as? LyricsTimelinePhase.Gap ?: return null
            val start = state.lyrics.getOrNull(gap.previousIndex)?.endTimeMs ?: return null
            val end = state.lyrics.getOrNull(gap.nextIndex)?.timeMs ?: return null
            if (!LyricsTiming.isInterludeGap(start, end) || state.positionMs !in start until end) return null
            return ExpandedLyricDisplayItem.Interlude(gap.nextIndex, start, end)
        }

    fun cloudInterlude(framePositionMs: Int): LyricsCloudInterlude? {
        interlude?.let { slot ->
            val progress = (framePositionMs - slot.startTimeMs).toFloat() / (slot.endTimeMs - slot.startTimeMs)
            return LyricsCloudInterlude(slot.nextLyricIndex - 1, slot.nextLyricIndex, progress.coerceIn(0f, 1f))
        }
        val introSlot = intro ?: return null
        val progress = framePositionMs.toFloat() / introSlot.endTimeMs.coerceAtLeast(1)
        return LyricsCloudInterlude(
            previousIndex = null,
            nextIndex = 0,
            progress = progress.coerceIn(0f, 1f),
        )
    }

    /** Source row, never the display index. The player callback owns the inverse offset. */
    fun seek(index: Int, follow: LyricsScrollAuthority? = null, onLineClick: (Int) -> Unit) {
        if (!canSeek) return
        val line = state.lyrics.getOrNull(index) ?: return
        follow?.resetToFollowing()
        onLineClick(line.timeMs)
    }

    companion object {
        /** Called after the fling stops, on the same dispatcher as gestures and seeks. */
        suspend fun resumeAfterFling(follow: LyricsScrollAuthority, token: Int): Boolean {
            if (!follow.settleGesture(token)) return false
            delay(4_000L)
            return follow.returnToCurrent(token)
        }
    }
}

internal data class LyricsCloudInterlude(val previousIndex: Int?, val nextIndex: Int, val progress: Float)

internal fun lyricsCloudInterlude(
    renderState: LyricsRenderState,
    positionMs: Int = renderState.positionMs,
): LyricsCloudInterlude? = LyricsSurfaceModel(renderState).cloudInterlude(positionMs)

internal sealed interface ExpandedLyricDisplayItem {
    val key: String

    data class Intro(
        val endTimeMs: Int,
    ) : ExpandedLyricDisplayItem {
        override val key: String = "intro-$endTimeMs"
    }

    data class Line(val lyricIndex: Int, val line: LyricLine) : ExpandedLyricDisplayItem {
        override val key: String = "line-$lyricIndex-${line.timeMs}-${line.text}"
    }

    data class Interlude(
        val nextLyricIndex: Int,
        val startTimeMs: Int,
        val endTimeMs: Int,
    ) : ExpandedLyricDisplayItem {
        override val key: String = "interlude-$nextLyricIndex"
    }
}

internal fun expandedLyricsDisplayItems(
    lyrics: List<LyricLine>,
    interlude: ExpandedLyricDisplayItem.Interlude?,
    intro: ExpandedLyricDisplayItem.Intro? = null,
): List<ExpandedLyricDisplayItem> = buildList(
    lyrics.size + (if (interlude == null) 0 else 1) + (if (intro == null) 0 else 1),
) {
    if (intro != null) add(intro)
    lyrics.forEachIndexed { index, line ->
        if (interlude?.nextLyricIndex == index) add(interlude)
        add(ExpandedLyricDisplayItem.Line(index, line))
    }
}
