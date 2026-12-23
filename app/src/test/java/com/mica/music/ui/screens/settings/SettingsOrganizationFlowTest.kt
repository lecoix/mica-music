package com.mica.music.ui.screens.settings

import android.app.Application
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.mica.music.R
import com.mica.music.audiofx.loudness.LoudnessScanPort
import com.mica.music.audiofx.loudness.LoudnessScanState
import com.mica.music.data.AppUiSettings
import com.mica.music.data.ExternalLyricsMode
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlayerCoverFlowMode
import com.mica.music.data.preferences.PreferencesTestFixtures
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.usb.UsbHybridDiagnosticsPort
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Actual settings screen, real preference owners and Compose navigation/scrolling. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalRoborazziApi::class)
class SettingsOrganizationFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var library: MusicLibrary
    private lateinit var settings: AppUiSettings
    private val loudness = mockk<LoudnessScanPort> {
        every { state } returns MutableStateFlow(LoudnessScanState())
    }
    private val usb = object : UsbHybridDiagnosticsPort {
        override fun buildReport() = "test"
    }

    @Before fun prepare() {
        PreferencesTestFixtures.clearMicaSettings(compose.activity)
        library = MusicLibrary(compose.activity)
        settings = AppUiSettings(compose.activity)
    }

    @After fun release() {
        library.release()
        unmockkStatic(Toast::class)
    }

    private fun open(restoration: StateRestorationTester? = null) {
        val content: @androidx.compose.runtime.Composable () -> Unit = {
            MicaTheme(darkTheme = false) {
                SettingsScreen(
                    library, settings, loudness, usb,
                    onBack = {}, onOpenMetadataDebug = {}, onOpenSpatialAudio = {}, onOpenSoundFx = {},
                )
            }
        }
        if (restoration == null) compose.setContent(content) else restoration.setContent(content)
    }

    private fun search(query: String, result: String) {
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.settings_search_cd)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput(query)
        compose.onNode(hasText(result) and !hasSetTextAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun back() { compose.onNodeWithContentDescription(compose.activity.getString(R.string.action_back)).performClick() }

    @Test fun appearanceContainsTwoEntriesAndMiniLyricsPersistAfterReturning() {
        val appearanceLabel = compose.activity.getString(R.string.settings_cat_appearance_title)
        val wallpaperLabel = compose.activity.getString(R.string.settings_detail_wallpaper)
        val customWallpaperLabel = compose.activity.getString(R.string.settings_wallpaper_custom_title)
        val miniPlayerLabel = compose.activity.getString(R.string.settings_detail_mini_player)
        val wordModeLabel = compose.activity.getString(R.string.settings_lyrics_mode_word)
        open()
        compose.onNodeWithText(appearanceLabel).performClick()
        compose.onNodeWithText(wallpaperLabel).assertIsDisplayed()
        compose.onNodeWithTag("settings:appearance.wallpaper-overlay").assertDoesNotExist()
        compose.onNodeWithTag("settings:appearance.mini-player-lyrics").assertDoesNotExist()
        compose.onRoot().captureRoboImage(
            "build/reports/settings-organization/appearance.png",
            RoborazziOptions(taskType = RoborazziTaskType.Record),
        )
        compose.onNodeWithText(wallpaperLabel).performClick()
        compose.onNodeWithText(customWallpaperLabel).assertIsDisplayed()
        back()
        compose.onNodeWithText(miniPlayerLabel).performScrollTo().performClick()
        compose.onNodeWithText(wordModeLabel).performClick()
        compose.onRoot().captureRoboImage(
            "build/reports/settings-organization/mini-player.png",
            RoborazziOptions(taskType = RoborazziTaskType.Record),
        )
        back()
        compose.onNodeWithText(miniPlayerLabel).performScrollTo().performClick()
        compose.runOnIdle {
            val restored = AppUiSettings(compose.activity)
            assertTrue(restored.miniPlayerLyricsEnabled)
            assertTrue(restored.miniPlayerWordLyricsEnabled)
        }
    }

    @Test fun searchOpensInfoRowAndPreservesQueryAndSavedText() {
        val customTextQuery = compose.activity.getString(R.string.settings_playback_info_custom_text)
        val customTextResult = compose.activity.getString(R.string.settings_search_title_info_custom_text)
        settings.updatePlayerInfoVisibility(settings.playerInfoVisibility.copy(showCustomText = false))
        open()
        search(customTextQuery, customTextResult)
        compose.onNodeWithTag("settings:playback.info-custom-text").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithTag("settings:playback.info-custom-text").performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Mica test")
        compose.runOnIdle {
            val restored = AppUiSettings(compose.activity).playerInfoVisibility
            assertTrue(restored.showCustomText)
            assertEquals("Mica test", restored.customText)
        }
        back()
        compose.onNode(hasSetTextAction()).assertTextEquals(customTextQuery)
        compose.onNodeWithText(customTextResult).assertIsDisplayed()
    }

    @Test fun playbackInfoEntryOpensDetailsAndReturnsToParent() {
        val playbackLabel = compose.activity.getString(R.string.settings_cat_playback_title)
        val infoRowLabel = compose.activity.getString(R.string.settings_detail_player_info)
        open()
        compose.onNodeWithText(playbackLabel).performClick()
        compose.onNodeWithTag("settings:playback.info-format").assertDoesNotExist()
        compose.onNodeWithText(infoRowLabel).performScrollTo().performClick()
        compose.onNodeWithTag("settings:playback.info-format").assertIsDisplayed()
        back()
        compose.onNodeWithText(playbackLabel).assertIsDisplayed()
        compose.onNodeWithTag("settings:playback.info-format").assertDoesNotExist()
    }

    @Test fun lyriconSearchScrollsToActualToggleAndPersists() {
        val lyriconLabel = compose.activity.getString(R.string.settings_lyrics_lyricon)
        settings.updateLyriconLyricsEnabled(false)
        open()
        search("Lyricon", lyriconLabel)
        compose.onNodeWithTag("settings:lyrics.lyricon").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(AppUiSettings(compose.activity).lyriconLyricsEnabled) }
    }

    @Test fun unfilledOverlayColorTogglePersistsAcrossSurfacesAndRestoresFollowingFill() {
        val externalLyricsLabel = compose.activity.getString(R.string.settings_detail_external_lyrics)
        val editUnfilledLabel = compose.activity.getString(R.string.settings_ext_lyrics_edit_unfilled)
        val customUnfilledLabel = compose.activity.getString(R.string.settings_ext_lyrics_custom_unfilled)
        val unfilledCurrentLabel = compose.activity.getString(R.string.settings_ext_lyrics_unfilled_current_desc, "#FFFF80B5", 42)
        settings.updateExternalLyricsMode(ExternalLyricsMode.DESKTOP)
        open()
        search("unfilled", externalLyricsLabel)
        compose.onNodeWithText(editUnfilledLabel).assertDoesNotExist()
        compose.onNodeWithText(customUnfilledLabel).performScrollTo().performClick()
        compose.onNodeWithText(editUnfilledLabel).performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(settings.externalLyricsColors.first(), AppUiSettings(compose.activity).externalLyricsUnfilledColorArgb)
            settings.updateExternalLyricsUnfilledColorArgb(0xFFFF80B5.toInt())
            settings.updateExternalLyricsMode(ExternalLyricsMode.STATUS_BAR)
        }
        compose.onNodeWithText(editUnfilledLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(unfilledCurrentLabel).assertIsDisplayed()
        compose.onNodeWithText(customUnfilledLabel).performScrollTo().performClick()
        compose.onNodeWithText(editUnfilledLabel).assertDoesNotExist()
        compose.runOnIdle {
            assertNull(AppUiSettings(compose.activity).externalLyricsUnfilledColorArgb)
        }
    }

    @Test fun missingWallpaperShowsPrerequisiteWithoutChangingPreferences() {
        val blurLabel = compose.activity.getString(R.string.settings_wallpaper_blur_title)
        val wallpaperPrerequisite = compose.activity.getString(R.string.settings_search_avail_wallpaper)
        val tipText = compose.activity.getString(R.string.settings_search_unavailable_format, blurLabel, wallpaperPrerequisite)
        val customWallpaperLabel = compose.activity.getString(R.string.settings_wallpaper_custom_title)
        open()
        search(blurLabel, blurLabel)
        compose.onNodeWithText(tipText, substring = true).assertIsDisplayed()
        compose.onNodeWithTag("settings:appearance.wallpaper-blur").assertDoesNotExist()
        compose.onNodeWithText(customWallpaperLabel).assertIsDisplayed()
        compose.runOnIdle { assertNull(settings.customWallpaperPath) }
        back()
        compose.onNode(hasSetTextAction()).assertTextEquals(blurLabel)
    }

    @Test fun wallpaperPickerCallbackCropAndApplyPersistThroughNewEntry() {
        // Compose 1.7's unconfined test effect context can resume after real IO on
        // the worker. Stub only Toast (requires a Looper); picker dispatch, import,
        // crop UI, commit, file and preference assertions remain real.
        mockkStatic(Toast::class)
        every { Toast.makeText(any(), any<CharSequence>(), any()) } returns mockk(relaxed = true)
        val image = File(compose.activity.cacheDir, "settings-wallpaper.png")
        val bitmap = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val appearanceLabel = compose.activity.getString(R.string.settings_cat_appearance_title)
        val wallpaperLabel = compose.activity.getString(R.string.settings_detail_wallpaper)
        val customWallpaperLabel = compose.activity.getString(R.string.settings_wallpaper_custom_title)
        val applyLabel = compose.activity.getString(R.string.settings_action_apply)
        open()
        compose.onNodeWithText(appearanceLabel).performClick()
        compose.onNodeWithText(wallpaperLabel).performClick()
        compose.onNodeWithText(customWallpaperLabel).performClick()
        compose.runOnUiThread {
            val request = shadowOf(compose.activity).nextStartedActivityForResult
            assertNotNull(request)
            shadowOf(compose.activity).receiveResult(
                request.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(image)),
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(applyLabel).fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle { assertNull(settings.customWallpaperPath) }
        compose.onNodeWithText(applyLabel).performClick()
        compose.waitUntil(10_000) { settings.customWallpaperPath != null }
        compose.runOnIdle {
            val restored = AppUiSettings(compose.activity)
            assertEquals(settings.customWallpaperPath, restored.customWallpaperPath)
            assertTrue(File(requireNotNull(restored.customWallpaperPath)).exists())
        }
        compose.onRoot().captureRoboImage(
            "build/reports/settings-organization/wallpaper.png",
            RoborazziOptions(taskType = RoborazziTaskType.Record),
        )
        back()
        compose.onNodeWithText(wallpaperLabel).assertIsDisplayed()
    }

    @Test fun hiddenThemeOptionDoesNotSwitchThemeAndBackReturnsToSearch() {
        val mvLabel = compose.activity.getString(R.string.settings_playback_music_video)
        val mvUnavailablePrefix = compose.activity.getString(R.string.settings_search_unavailable_format, mvLabel, "")
        settings.updatePlayerCoverFlowMode(PlayerCoverFlowMode.PARTICLE_COVER)
        open()
        search(mvLabel, mvLabel)
        compose.onNodeWithText(mvUnavailablePrefix, substring = true).assertIsDisplayed()
        compose.onNodeWithTag("settings:playback.music-video").assertDoesNotExist()
        compose.runOnIdle { assertEquals(PlayerCoverFlowMode.PARTICLE_COVER, settings.playerCoverFlowMode) }
        back()
        compose.onNode(hasSetTextAction()).assertTextEquals(mvLabel)
    }

    @Test fun infoSearchDestinationSurvivesStateRestorationAndSystemBack() {
        val hiResLabel = compose.activity.getString(R.string.settings_playback_hires_badge)
        val restoration = StateRestorationTester(compose)
        open(restoration)
        search(hiResLabel, hiResLabel)
        compose.onNodeWithTag("settings:playback.hires-badge").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("settings:playback.hires-badge").assertIsDisplayed()
        compose.onRoot().captureRoboImage(
            "build/reports/settings-organization/info-search.png",
            RoborazziOptions(taskType = RoborazziTaskType.Record),
        )
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNode(hasSetTextAction()).assertTextEquals(hiResLabel)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    fun landscapeSearchBringsInfoTargetIntoShortViewport() {
        val hiResLabel = compose.activity.getString(R.string.settings_playback_hires_badge)
        open()
        search(hiResLabel, hiResLabel)
        compose.onNodeWithTag("settings:playback.hires-badge").assertIsDisplayed()
        compose.onRoot().captureRoboImage(
            "build/reports/settings-organization/info-search-landscape.png",
            RoborazziOptions(taskType = RoborazziTaskType.Record),
        )
    }
}
