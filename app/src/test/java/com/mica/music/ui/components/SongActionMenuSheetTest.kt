package com.mica.music.ui.components

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.mica.music.R
import com.mica.music.data.SongSource
import com.mica.music.testutil.SongFixtures
import com.mica.music.ui.theme.MicaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SongActionMenuSheetTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun remoteMenuKeepsLibraryActionsButHidesLocalFileWrites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val song = SongFixtures.song("remote-menu", "Remote menu").copy(source = SongSource.REMOTE)

        composeRule.setContent {
            MicaTheme {
                SongActionMenuSheet(
                    song = song,
                    onDismiss = {},
                    onAction = {},
                    onArtistClick = {},
                    onAlbumClick = {},
                    showLibraryActions = true,
                    showFileActions = false,
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.song_menu_add_to_playlist)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.song_menu_play_next)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.song_menu_share)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.song_menu_track_info)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.song_menu_edit_tags_lyrico)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.song_menu_delete_track)).assertDoesNotExist()
    }
}
