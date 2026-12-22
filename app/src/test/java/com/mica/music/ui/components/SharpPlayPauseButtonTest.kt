package com.mica.music.ui.components

import android.content.Context
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.mica.music.R
import com.mica.music.ui.theme.MicaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SharpPlayPauseButtonTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pausedButtonHasAccessibleNameClickActionAndMinimumTouchTarget() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val playCd = context.getString(R.string.cd_play)
        var clicks = 0
        composeRule.setContent {
            MicaTheme {
                SharpPlayPauseButton(
                    isPlaying = false,
                    onToggle = { clicks++ },
                    size = 28.dp,
                )
            }
        }

        val node = composeRule.onNodeWithContentDescription(playCd)
            .assertContentDescriptionEquals(playCd)
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        node.performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun playingButtonIsAnnouncedAsPause() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pauseCd = context.getString(R.string.cd_pause)
        composeRule.setContent {
            MicaTheme {
                SharpPlayPauseButton(
                    isPlaying = true,
                    onToggle = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription(pauseCd)
            .assertContentDescriptionEquals(pauseCd)
            .assertHasClickAction()
    }
}
