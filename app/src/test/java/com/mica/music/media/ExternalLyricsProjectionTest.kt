package com.mica.music.media

import com.mica.music.lyrics.LyricsDisplayOptions
import com.mica.music.data.LyricDisplayRows
import com.mica.music.ui.components.wordSyncedFill
import com.mica.music.ui.components.lyricCueRanges
import com.mica.music.data.LyricCue
import com.mica.music.data.LyricLineNode
import com.mica.music.data.LyricTextPart
import com.mica.music.data.LyricTextRole
import com.mica.music.data.LyricToken
import com.mica.music.ui.overlay.externalLyricsFillFraction
import com.mica.music.ui.overlay.externalLyricsFramePositionMs
import com.mica.music.ui.overlay.statusBarLyricsWindowFlags
import com.mica.music.data.LyricLine
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsDocument
import com.mica.music.data.toLegacyLyricLines
import com.mica.music.data.toLyricsDocumentCompat
import com.mica.music.data.renderStateAt
import com.mica.music.ui.screens.LyricsSurfaceModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalLyricsProjectionTest {
    @Test
    fun externalInterludeMatchesClassicEvenWithWordFillDisabledAndOverlappingLines() {
        val previous = LyricLine(1_000, "previous", endTimeMs = 2_000)
        val next = LyricLine(9_000, "next")
        for (lines in listOf(
            listOf(previous, next),
            listOf(previous.copy(endTimeMs = null), next),
            listOf(previous, next.copy(timeMs = 8_999)),
            listOf(previous),
            listOf(LyricLine(500, "overlap", endTimeMs = 4_000), previous, next),
            listOf(LyricLine(500, "unknown"), previous, next),
        )) {
            val document = lines.toLyricsDocumentCompat()
            val line = checkNotNull(buildExternalLyricsLine(
                document, lines, lines.indexOfFirst { it.text == "previous" },
                LyricsDisplayOptions(false, LyricsBilingualDisplayMode.ALL, wordByWordEnabled = false),
            ))
            val store = DesktopLyricsOverlayStateStore()
            store.publish(line, 1_000, desktopEnabled = true, statusBarEnabled = false)
            store.setPlaying(true)
            for (position in listOf(1_999, 2_000, 3_999, 4_000, 8_999, 9_000, 3_000, 1_500)) {
                store.updatePosition(position)
                val classic = LyricsSurfaceModel(document.renderStateAt(position)).interlude
                val external = store.state.value.desktop.activeInterlude
                assertEquals("at $position for $lines", classic?.startTimeMs, external?.startMs)
                assertEquals(classic?.endTimeMs, external?.endMs)
                assertEquals(classic != null, store.needsPositionUpdates())
            }
        }
    }

    @Test
    fun statusBarWakesAtGapAtPlaybackSpeedAndDropsItOnPauseOrReplacement() {
        val lines = listOf(LyricLine(1_000, "one", endTimeMs = 3_000), LyricLine(11_000, "two"))
        val line = checkNotNull(buildExternalLyricsLine(
            lines.toLyricsDocumentCompat(), lines, 0, LyricsDisplayOptions(false, LyricsBilingualDisplayMode.ALL),
        ))
        val store = DesktopLyricsOverlayStateStore()
        store.publish(line, 1_500, desktopEnabled = false, statusBarEnabled = true)
        store.setPlaybackState(true, 2f)
        assertEquals(750L, store.interludeWakeInMs())
        store.updatePosition(3_000)
        assertNotNull(store.state.value.statusBar.activeInterlude)
        assertNull(store.state.value.desktop.activeInterlude)
        assertNull(store.interludeWakeInMs())
        store.setPlaying(false)
        assertNull(store.state.value.statusBar.activeInterlude)
        store.setPlaying(true)
        store.publish(line.copy(interlude = null), 3_500, false, true)
        assertNull(store.state.value.statusBar.activeInterlude)
        assertEquals(false, store.needsPositionUpdates())
    }


    @Test
    fun absentSourceLineEndDoesNotTurnNextLineFallbackIntoWordBoundary() {
        val document = LyricsDocument(
            lines = listOf(
                LyricLineNode(
                    "overlap", 1000, parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, "AB")),
                    tokens = listOf(LyricToken("A", 1000), LyricToken("B", 3000)),
                ),
                LyricLineNode("next", 2000, parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, "C"))),
            ),
        )
        val lyrics = document.toLegacyLyricLines()
        for (splitEnabled in listOf(false, true)) {
            val external = buildExternalLyricsLine(
                document, lyrics, 0,
                LyricsDisplayOptions(splitEnabled = splitEnabled, bilingualMode = LyricsBilingualDisplayMode.ORIGINAL),
            )!!
            assertNull(external.endMs)
            assertEquals(2000, external.nextLineTimeMs)
            val row = LyricDisplayRows.DisplayRow("AB", 0, 2, 0)
            val classic = wordSyncedFill(
                lyrics[0], row, lyricCueRanges(lyrics[0]), 1500, 2000, false,
            )
            assertEquals(0.125f, classic.fillFraction, 0.0001f)
            assertEquals(classic.fillFraction, externalLyricsFillFraction(external.original!!, external, 1500), 0.0001f)
        }
    }

    @Test
    fun structuredExternalLyricsKeepReadingOriginalAndTranslationAsIndependentTimedRows() {
        val document = LyricsDocument(
            lines = listOf(
                LyricLineNode(
                    id = "triple",
                    startMs = 1_000,
                    endMs = 3_000,
                    parts = listOf(
                        LyricTextPart(LyricTextRole.READING, "ni hao"),
                        LyricTextPart(LyricTextRole.ORIGINAL, "你好"),
                        LyricTextPart(LyricTextRole.TRANSLATION, "hello"),
                    ),
                    tokens = listOf(
                        LyricToken("ni", 1_000, 1_500, LyricTextRole.READING),
                        LyricToken("hao", 1_500, 3_000, LyricTextRole.READING),
                        LyricToken("你", 1_000, 1_500, LyricTextRole.ORIGINAL),
                        LyricToken("好", 1_500, 3_000, LyricTextRole.ORIGINAL),
                        LyricToken("hel", 1_000, 1_700, LyricTextRole.TRANSLATION),
                        LyricToken("lo", 1_700, 3_000, LyricTextRole.TRANSLATION),
                    ),
                ),
            ),
        )

        val line = buildExternalLyricsLine(
            document = document,
            lyrics = document.toLegacyLyricLines(),
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ALL,
                wordByWordEnabled = true,
                readingEnabled = true,
            ),
        )

        assertEquals(
            listOf(LyricTextRole.READING, LyricTextRole.ORIGINAL, LyricTextRole.TRANSLATION),
            line?.rows?.map { it.role },
        )
        assertEquals(listOf("ni hao", "你好", "hello"), line?.rows?.map { it.text.text })
        assertEquals(
            listOf(listOf("ni", "hao"), listOf("你", "好"), listOf("hel", "lo")),
            line?.rows?.map { row -> row.text.cues.map { it.text } },
        )
    }

    @Test
    fun finalExternalDisplayModeFiltersTheProjectedLine() {
        val line = ExternalLyricsLine(
            lineIndex = 0,
            startMs = 1_000,
            endMs = 2_000,
            original = ExternalLyricsText("original"),
            translation = ExternalLyricsText("translation"),
        )

        assertEquals("original", line.forExternalDisplay(LyricsBilingualDisplayMode.ORIGINAL).original?.text)
        assertNull(line.forExternalDisplay(LyricsBilingualDisplayMode.ORIGINAL).translation)
        assertNull(line.forExternalDisplay(LyricsBilingualDisplayMode.TRANSLATION).original)
        assertEquals(
            "translation",
            line.forExternalDisplay(LyricsBilingualDisplayMode.TRANSLATION).translation?.text,
        )
    }

    @Test
    fun finalTranslationModeFallsBackToTheAvailableSide() {
        val line = ExternalLyricsLine(
            lineIndex = 0,
            startMs = 1_000,
            endMs = 2_000,
            original = ExternalLyricsText("original"),
        )

        assertEquals(
            "original",
            line.forExternalDisplay(LyricsBilingualDisplayMode.TRANSLATION).original?.text,
        )
    }

    @Test
    fun finalExternalDisplayHidesReadingWithoutRepublishingTheCurrentLine() {
        val line = ExternalLyricsLine(
            lineIndex = 0,
            startMs = 1_000,
            endMs = 2_000,
            rows = listOf(
                ExternalLyricsRow(LyricTextRole.READING, ExternalLyricsText("ni hao")),
                ExternalLyricsRow(LyricTextRole.ORIGINAL, ExternalLyricsText("你好")),
                ExternalLyricsRow(LyricTextRole.TRANSLATION, ExternalLyricsText("hello")),
            ),
        )

        assertEquals(
            listOf(LyricTextRole.ORIGINAL, LyricTextRole.TRANSLATION),
            line.forExternalDisplay(
                mode = LyricsBilingualDisplayMode.ALL,
                readingEnabled = false,
            ).rows.map { it.role },
        )
    }

    @Test
    fun statusBarSplitDisabledCollapsesBilingualTextIntoOneProgressSurface() {
        val lyrics = listOf(
            LyricLine(
                timeMs = 1_000,
                text = "original\ntranslation",
                cues = listOf(
                    LyricCue(1_000, "original"),
                    LyricCue(1_500, ""),
                ),
                endTimeMs = 3_000,
            ),
        )

        val line = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = false,
                bilingualMode = LyricsBilingualDisplayMode.ALL,
            ),
        )

        assertNotNull(line)
        assertEquals("original translation", line?.original?.text)
        assertNull(line?.translation)
        assertTrue(line?.original?.cues.isNullOrEmpty())
    }

    @Test
    fun statusBarSplitEnabledKeepsIndependentRows() {
        val lyrics = listOf(LyricLine(1_000, "original\ntranslation"))

        val line = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ALL,
            ),
        )

        assertEquals(listOf("original", "translation"), line?.rows?.map { it.text.text })
        assertEquals(listOf(LyricTextRole.ORIGINAL, LyricTextRole.ORIGINAL), line?.rows?.map { it.role })
        assertNull(line?.translation)
    }

    @Test
    fun externalDisplayModeCanSelectOriginalOrTranslationWhenSplit() {
        val lyrics = listOf(LyricLine(1_000, "original\ntranslation"))

        val original = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ORIGINAL,
            ),
        )
        val translation = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.TRANSLATION,
            ),
        )

        assertEquals(listOf("original", "translation"), original?.rows?.map { it.text.text })
        assertEquals(listOf("original", "translation"), translation?.rows?.map { it.text.text })
        assertEquals(listOf(LyricTextRole.ORIGINAL, LyricTextRole.ORIGINAL),
            translation?.rows?.map { it.role })
        assertNull(original?.translation)
        assertNull(translation?.translation)
    }

    @Test
    fun externalDisplayModeCanSelectEachPartWhenNotSplit() {
        val lyrics = listOf(LyricLine(1_000, "original\ntranslation"))

        fun text(mode: LyricsBilingualDisplayMode): String? = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = false,
                bilingualMode = mode,
            ),
        )?.let { it.original?.text ?: it.translation?.text }

        assertEquals("original translation", text(LyricsBilingualDisplayMode.ORIGINAL))
        assertEquals("original translation", text(LyricsBilingualDisplayMode.TRANSLATION))
        assertEquals("original translation", text(LyricsBilingualDisplayMode.ALL))

        val translationLine = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = false,
                bilingualMode = LyricsBilingualDisplayMode.TRANSLATION,
            ),
        )
        assertEquals("original translation", translationLine?.original?.text)
        assertNull(translationLine?.translation)
    }

    @Test
    fun legacyThinSpaceNeverLeaksTranslationRoleToExternalSurfaces() {
        val lyrics = listOf(LyricLine(1_000, "愛は\u2009爱"))
        val document = lyrics.toLyricsDocumentCompat()
        val line = buildExternalLyricsLine(
            document, lyrics, 0,
            LyricsDisplayOptions(splitEnabled = true, bilingualMode = LyricsBilingualDisplayMode.ALL),
        )
        assertEquals(listOf("愛は", "爱"), line?.rows?.map { it.text.text })
        assertEquals(listOf(LyricTextRole.ORIGINAL, LyricTextRole.ORIGINAL), line?.rows?.map { it.role })
        assertNull(line?.translation)
    }

    @Test
    fun ttmlOriginalOnlySlashIsNotProjectedAsTranslationOrSecondaryDisplayLine() {
        val text = "你好 / hello"
        val document = LyricsDocument(
            format = com.mica.music.data.LyricsFormat.TTML,
            lines = listOf(LyricLineNode(
                id = "raw", startMs = 1_000, endMs = 2_000,
                parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, text)),
            )),
        )
        val line = buildExternalLyricsLine(
            document, document.toLegacyLyricLines(), 0,
            LyricsDisplayOptions(splitEnabled = true, bilingualMode = LyricsBilingualDisplayMode.ALL),
        )
        assertEquals(listOf(text), line?.rows?.map { it.text.text })
        assertEquals(listOf(LyricTextRole.ORIGINAL), line?.rows?.map { it.role })
        assertNull(line?.translation)
    }

    @Test
    fun ttmlReadingAndOriginalWithoutTranslationProjectEachRoleExactlyOnce() {
        val document = LyricsDocument(
            format = com.mica.music.data.LyricsFormat.TTML,
            lines = listOf(LyricLineNode(
                id = "reading-only", startMs = 0, endMs = 1_000,
                parts = listOf(
                    LyricTextPart(LyricTextRole.READING, "ni hao"),
                    LyricTextPart(LyricTextRole.ORIGINAL, "你好 / hello"),
                ),
            )),
        )
        val line = buildExternalLyricsLine(
            document, document.toLegacyLyricLines(), 0,
            LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ALL,
                readingEnabled = true,
            ),
        )
        assertEquals(
            listOf(LyricTextRole.READING, LyricTextRole.ORIGINAL),
            line?.rows?.map { it.role },
        )
        assertEquals(listOf("ni hao", "你好 / hello"), line?.rows?.map { it.text.text })
        assertNull(line?.translation)
    }

    @Test
    fun explicitExternalTranslationModeIgnoresItsPhysicalSplitToggle() {
        val doc = LyricsDocument(
            format = com.mica.music.data.LyricsFormat.TTML,
            lines = listOf(LyricLineNode(
                id="dual",startMs=1000,endMs=2000,
                parts=listOf(
                    LyricTextPart(LyricTextRole.ORIGINAL,"Hello / world"),
                    LyricTextPart(LyricTextRole.TRANSLATION,"你好世界")
                ),
            )),
        )
        val line=buildExternalLyricsLine(doc,doc.toLegacyLyricLines(),0,
            LyricsDisplayOptions(
                splitEnabled=false,bilingualMode=LyricsBilingualDisplayMode.TRANSLATION,
            ))
        assertEquals(listOf("你好世界"),line?.rows?.map{it.text.text})
        assertEquals(listOf(LyricTextRole.TRANSLATION),line?.rows?.map{it.role})
        assertEquals("你好世界",line?.translation?.text)
    }

    @Test
    fun wordByWordProjectionCanBeDisabledForExternalLyrics() {
        val lyrics = listOf(
            LyricLine(
                timeMs = 1_000,
                text = "one two",
                cues = listOf(
                    LyricCue(1_000, "one"),
                    LyricCue(1_500, "two"),
                ),
                endTimeMs = 3_000,
            ),
        )

        val line = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ORIGINAL,
                wordByWordEnabled = false,
            ),
        )

        assertTrue(line?.original?.cues.isNullOrEmpty())
    }

    @Test
    fun wordByWordProjectionFallsBackToLineProgressWithoutWordTiming() {
        val lyrics = listOf(
            LyricLine(
                timeMs = 1_000,
                text = "whole line",
                cues = listOf(LyricCue(1_000, "whole line")),
                endTimeMs = 3_000,
            ),
        )

        val line = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ORIGINAL,
                wordByWordEnabled = true,
            ),
        )

        assertTrue(line?.original?.cues.isNullOrEmpty())
    }

    @Test
    fun wordByWordProjectionKeepsWordTimingWhenAvailableAndEnabled() {
        val lyrics = listOf(
            LyricLine(
                timeMs = 1_000,
                text = "one two",
                cues = listOf(
                    LyricCue(1_000, "one"),
                    LyricCue(1_500, "two"),
                ),
                endTimeMs = 3_000,
            ),
        )

        val line = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ORIGINAL,
                wordByWordEnabled = true,
            ),
        )

        assertEquals(listOf("one", "two"), line?.original?.cues?.map { it.text })
    }

    @Test
    fun wordByWordExternalDisplaySuppressesTranslation() {
        val lyrics = listOf(LyricLine(1_000, "original\ntranslation"))

        val line = buildExternalLyricsLine(
            document = lyrics.toLyricsDocumentCompat(),
            lyrics = lyrics,
            index = 0,
            display = LyricsDisplayOptions(
                splitEnabled = true,
                bilingualMode = LyricsBilingualDisplayMode.ALL,
                wordByWordEnabled = true,
                hideTranslationWhenWordByWordEnabled = true,
            ),
        )

        assertEquals("original", line?.original?.text)
        assertNull(line?.translation)
    }

    @Test
    fun lineFallbackDoesNotGraduallyRevealCharacters() {
        val text = ExternalLyricsText("plain lyric")
        val line = ExternalLyricsLine(
            lineIndex = 0,
            startMs = 1_000,
            endMs = 3_000,
            original = text,
        )

        assertEquals(0f, externalLyricsFillFraction(text, line, positionMs = 0), 0.001f)
        assertEquals(1f, externalLyricsFillFraction(text, line, positionMs = 1_500), 0.001f)
    }

    @Test
    fun overlayPositionTickerSkipsLineTimedSurface() {
        val store = DesktopLyricsOverlayStateStore()
        store.publish(
            line = ExternalLyricsLine(
                lineIndex = 0,
                startMs = 1_000,
                endMs = 3_000,
                original = ExternalLyricsText("plain lyric"),
            ),
            positionMs = 0,
            desktopEnabled = true,
            statusBarEnabled = false,
        )
        store.setPlaying(true)

        store.updatePosition(1_500)

        assertEquals(0, store.state.value.desktop.positionMs)
    }

    @Test
    fun overlayPositionTickerUpdatesCueTimedSurface() {
        val store = DesktopLyricsOverlayStateStore()
        store.publish(
            line = ExternalLyricsLine(
                lineIndex = 0,
                startMs = 1_000,
                endMs = 3_000,
                original = ExternalLyricsText(
                    text = "one two",
                    cues = listOf(LyricCue(1_000, "one"), LyricCue(1_500, "two")),
                ),
            ),
            positionMs = 0,
            desktopEnabled = true,
            statusBarEnabled = false,
        )
        store.setPlaying(true)

        store.updatePosition(1_500)

        assertEquals(1_500, store.state.value.desktop.positionMs)
    }

    @Test
    fun wordFillAccountsForSeparatorsOutsideCueText() {
        val text = ExternalLyricsText(
            text = "A B",
            cues = listOf(
                LyricCue(1_000, "A"),
                LyricCue(1_500, "B"),
            ),
        )
        val line = ExternalLyricsLine(
            lineIndex = 0,
            startMs = 1_000,
            endMs = 2_000,
            original = text,
        )

        assertEquals(
            2f / 3f,
            externalLyricsFillFraction(text, line, positionMs = 1_500),
            0.001f,
        )
    }

    @Test
    fun frameClockExtrapolatesPlaybackAnchorsWithoutAddingTweenLag() {
        assertEquals(
            1_150L,
            externalLyricsFramePositionMs(
                anchorPositionMs = 1_000L,
                elapsedFrameNanos = 100_000_000L,
                playbackSpeed = 1.5f,
            ),
        )
        assertEquals(
            1_200L,
            externalLyricsFramePositionMs(
                anchorPositionMs = 1_000L,
                elapsedFrameNanos = 100_000_000L,
                playbackSpeed = 2f,
            ),
        )
    }

    @Test
    fun statusBarWindowCanLayoutInSystemBarArea() {
        val flags = statusBarLyricsWindowFlags()

        assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN != 0)
        assertTrue(flags and android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS != 0)
    }
}
