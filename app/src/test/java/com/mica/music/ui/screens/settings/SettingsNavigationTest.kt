package com.mica.music.ui.screens.settings

import com.mica.music.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {
    @Test
    fun searchResolvesNestedPagesWithoutChangingCategory() {
        val destinations = mapOf(
            "appearance.wallpaper-blur" to SettingsDetailPage.WALLPAPER,
            "appearance.restore-wallpaper" to SettingsDetailPage.WALLPAPER,
            "appearance.mini-player-lyrics" to SettingsDetailPage.MINI_PLAYER,
            "playback.info-custom-text" to SettingsDetailPage.PLAYER_INFO,
            "playback.hires-badge" to SettingsDetailPage.PLAYER_INFO,
            "audio.usb-exclusive" to SettingsDetailPage.USB,
            "library.remote" to SettingsDetailPage.REMOTE,
            "lyrics.external" to SettingsDetailPage.EXTERNAL_LYRICS,
        )
        destinations.forEach { (id, page) ->
            assertEquals(id, page, SettingsSearchIndex.entries.first { it.id == id }.detailPage())
        }
        assertNull(SettingsSearchIndex.entries.first { it.id == "lyrics.lyricon" }.detailPage())
    }

    @Test
    fun canSettingsSubpageBackFalseAtRoot() {
        assertFalse(canSettingsSubpageBack(null, playerOverlayOpen = false))
    }

    @Test
    fun canSettingsSubpageBackFalseWhenPlayerOverlayOpen() {
        assertFalse(
            canSettingsSubpageBack(
                SettingsCategory.APPEARANCE,
                playerOverlayOpen = true,
            ),
        )
    }

    @Test
    fun canSettingsSubpageBackTrueOnSubpage() {
        assertTrue(
            canSettingsSubpageBack(
                SettingsCategory.LIBRARY,
                playerOverlayOpen = false,
            ),
        )
    }

    @Test
    fun consumeSettingsBackClearsSelection() {
        assertNull(consumeSettingsBack(SettingsCategory.PLAYBACK))
    }

    @Test
    fun resolveSettingsTopBarBackActionAtRootExitsSettings() {
        assertEquals(
            SettingsTopBarBackAction.ExitSettings,
            resolveSettingsTopBarBackAction(null),
        )
    }

    @Test
    fun resolveSettingsTopBarBackActionOnSubpagePopsCategory() {
        assertEquals(
            SettingsTopBarBackAction.PopCategory,
            resolveSettingsTopBarBackAction(SettingsCategory.DIAGNOSTICS),
        )
    }

    @Test
    fun settingsScreenTitleShowsCategoryOrDefault() {
        assertEquals(R.string.drawer_item_settings, settingsScreenTitleRes(null))
        assertEquals(R.string.settings_cat_playback_title, settingsScreenTitleRes(SettingsCategory.PLAYBACK))
        assertEquals(
            R.string.settings_detail_usb,
            settingsScreenTitleRes(SettingsCategory.AUDIO, usbHybridSubpageOpen = true),
        )
        assertEquals(
            R.string.settings_detail_remote,
            settingsScreenTitleRes(SettingsCategory.LIBRARY, remoteMusicSubpageOpen = true),
        )
        assertEquals(
            R.string.settings_detail_external_lyrics,
            settingsScreenTitleRes(SettingsCategory.LYRICS, externalLyricsSubpageOpen = true),
        )
    }

    @Test
    fun settingsRootSearchOpensTutorialEqualizerOrCategory() {
        var tutorial = false
        var equalizer = false
        var category: SettingsCategory? = null

        SettingsSearchIndex.entries.first { it.id == "help.tutorial" }
            .navigateFromSettingsRoot({ category = it }, { tutorial = true }, { equalizer = true })
        assertTrue(tutorial)
        assertFalse(equalizer)
        assertNull(category)

        tutorial = false
        SettingsSearchIndex.entries.first { it.id == "equalizer" }
            .navigateFromSettingsRoot({ category = it }, { tutorial = true }, { equalizer = true })
        assertFalse(tutorial)
        assertTrue(equalizer)
        assertNull(category)

        equalizer = false
        SettingsSearchIndex.entries.first { it.id == "lyrics.external" }
            .navigateFromSettingsRoot({ category = it }, { tutorial = true }, { equalizer = true })
        assertFalse(tutorial)
        assertFalse(equalizer)
        assertEquals(SettingsCategory.LYRICS, category)
    }
}
