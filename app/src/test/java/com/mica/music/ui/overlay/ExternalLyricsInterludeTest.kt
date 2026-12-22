package com.mica.music.ui.overlay

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.AppUiSettings
import com.mica.music.data.LyricLine
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.toLyricsDocumentCompat
import com.mica.music.lyrics.LyricsDisplayOptions
import com.mica.music.media.DesktopLyricsOverlayStateStore
import com.mica.music.media.buildExternalLyricsLine
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExternalLyricsInterludeTest {
    @get:Rule val rule = createComposeRule()

    @Test fun desktop() = checkOverlay(ExternalLyricsSurface.DESKTOP)
    @Test fun statusBar() = checkOverlay(ExternalLyricsSurface.STATUS_BAR)

    private fun checkOverlay(surface: ExternalLyricsSurface) {
        val settings = AppUiSettings(ApplicationProvider.getApplicationContext())
        val store = DesktopLyricsOverlayStateStore()
        val lines = listOf(LyricLine(1_000, "first", endTimeMs = 2_000), LyricLine(10_000, "next"))
        fun publish(index: Int, positionMs: Int) {
            val line = checkNotNull(buildExternalLyricsLine(
                lines.toLyricsDocumentCompat(), lines, index,
                LyricsDisplayOptions(false, LyricsBilingualDisplayMode.ALL, wordByWordEnabled = false),
            ))
            store.publish(line, positionMs, surface == ExternalLyricsSurface.DESKTOP, surface == ExternalLyricsSurface.STATUS_BAR)
        }
        publish(0, 1_500)
        store.setPlaying(true)
        rule.mainClock.autoAdvance = false
        rule.setContent { DesktopLyricsOverlayContent(store, settings, surface, 360.dp) }
        rule.mainClock.advanceTimeBy(400)
        // External lyrics stack the base and filled text layers.
        rule.onAllNodesWithText("first")[0].assertIsDisplayed()
        store.updatePosition(4_000)
        rule.mainClock.advanceTimeBy(250)
        rule.onNodeWithContentDescription("间奏").assertIsDisplayed()
        rule.onAllNodesWithText("first").assertCountEquals(0)
        store.updatePosition(1_500)
        rule.mainClock.advanceTimeBy(250)
        rule.onAllNodesWithText("first")[0].assertIsDisplayed()
        rule.onNodeWithContentDescription("间奏").assertDoesNotExist()
        store.updatePosition(8_000)
        rule.mainClock.advanceTimeBy(250)
        rule.onNodeWithContentDescription("间奏").assertIsDisplayed()
        publish(1, 10_000)
        rule.mainClock.advanceTimeBy(250)
        rule.onAllNodesWithText("next")[0].assertIsDisplayed()
        rule.onNodeWithContentDescription("间奏").assertDoesNotExist()
    }
}
