package com.mica.music.data.preferences

import com.mica.music.data.PlaybackContentColorMode
import com.mica.music.data.LyricsPageTheme
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsPageAlignment
import com.mica.music.data.LyricsWordAnimationPreset
import com.mica.music.data.DEFAULT_LYRICS_SLOT_PRIORITY
import com.mica.music.data.DEFAULT_LETTER_SEAL_OPACITY_PERCENT
import com.mica.music.data.DEFAULT_LETTER_SEAL_ROTATION_DEGREES
import com.mica.music.data.DEFAULT_LETTER_SEAL_SIZE_DP
import com.mica.music.data.DEFAULT_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.LyricsSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
class LyricsPreferencesRobolectricTest {

    private val context = PreferencesTestFixtures.context()

    @Before
    fun clearPreferences() {
        PreferencesTestFixtures.clearMicaSettings(context)
    }

    @Test
    fun playerPageTextColorModeDefaultsToAutoAndRoundTrips() {
        assertEquals(PlaybackContentColorMode.AUTO, LyricsPreferences.playerPageTextColorMode(context))

        LyricsPreferences.setPlayerPageTextColorMode(context, PlaybackContentColorMode.LIGHT)
        assertEquals(PlaybackContentColorMode.LIGHT, LyricsPreferences.playerPageTextColorMode(context))
    }

    @Test
    fun hideLyricsMetadataDefaultsToFalseRoundTripsAndNotifiesDisplayChange() {
        assertFalse(LyricsPreferences.hideLyricsMetadataEnabled(context))
        val changes = mutableListOf<LyricsPreferences.NotificationLyricsChange>()
        val unregister = LyricsPreferences.registerNotificationLyricsChangeListener(context) {
            changes += it
        }
        try {
            LyricsPreferences.setHideLyricsMetadataEnabled(context, true)
            assertTrue(LyricsPreferences.hideLyricsMetadataEnabled(context))
            assertTrue(LyricsPreferences.NotificationLyricsChange.DISPLAY in changes)
        } finally {
            unregister()
        }
    }

    @Test
    fun lyricsPageTextColorModeDefaultsToAutoAndRoundTrips() {
        assertEquals(PlaybackContentColorMode.AUTO, LyricsPreferences.lyricsPageTextColorMode(context))

        LyricsPreferences.setLyricsPageTextColorMode(context, PlaybackContentColorMode.LIGHT)
        assertEquals(PlaybackContentColorMode.LIGHT, LyricsPreferences.lyricsPageTextColorMode(context))

        LyricsPreferences.setLyricsPageTextColorMode(context, PlaybackContentColorMode.DARK)
        assertEquals(PlaybackContentColorMode.DARK, LyricsPreferences.lyricsPageTextColorMode(context))
    }

    @Test
    fun lyricsPageThemeDefaultsToListAndRoundTrips() {
        assertEquals(LyricsPageTheme.LIST, LyricsPreferences.lyricsPageTheme(context))

        LyricsPreferences.setLyricsPageTheme(context, LyricsPageTheme.CLOUD)

        assertEquals(LyricsPageTheme.CLOUD, LyricsPreferences.lyricsPageTheme(context))
    }

    @Test
    fun letterSealSettingsDefaultRoundTripAndClamp() {
        assertEquals(null, LyricsPreferences.letterSealCustomImagePath(context))
        assertEquals(DEFAULT_LETTER_SEAL_SIZE_DP, LyricsPreferences.letterSealSizeDp(context))
        assertEquals(
            DEFAULT_LETTER_SEAL_OPACITY_PERCENT,
            LyricsPreferences.letterSealOpacityPercent(context),
        )
        assertEquals(
            DEFAULT_LETTER_SEAL_ROTATION_DEGREES,
            LyricsPreferences.letterSealRotationDegrees(context),
        )

        LyricsPreferences.setLetterSealCustomImagePath(context, "/tmp/seal.png")
        LyricsPreferences.setLetterSealSizeDp(context, 999)
        LyricsPreferences.setLetterSealOpacityPercent(context, -1)
        LyricsPreferences.setLetterSealRotationDegrees(context, 999)

        assertEquals("/tmp/seal.png", LyricsPreferences.letterSealCustomImagePath(context))
        assertEquals(56, LyricsPreferences.letterSealSizeDp(context))
        assertEquals(40, LyricsPreferences.letterSealOpacityPercent(context))
        assertEquals(5, LyricsPreferences.letterSealRotationDegrees(context))
    }

    @Test
    fun lyricsWordAnimationPresetDefaultsToCurrentLiftAndRoundTrips() {
        assertEquals(
            LyricsWordAnimationPreset.SYLLABLE_LIFT,
            LyricsPreferences.lyricsWordAnimationPreset(context),
        )

        LyricsPreferences.setLyricsWordAnimationPreset(context, LyricsWordAnimationPreset.WORD_STEP)

        assertEquals(
            LyricsWordAnimationPreset.WORD_STEP,
            LyricsPreferences.lyricsWordAnimationPreset(context),
        )
    }

    @Test
    fun lyricsWordAnimationPresetsMapToDistinctRenderingParameters() {
        val actual = LyricsWordAnimationPreset.entries.map {
            Triple(it.usesDiscreteCueFill, it.syllableLiftEnabled, it.wordFadeWidthEm)
        }

        assertEquals(
            listOf(
                Triple(false, false, 0f),
                Triple(true, true, 0f),
                Triple(false, false, 1f),
                Triple(true, false, 0f),
            ),
            actual,
        )
    }

    @Test
    fun lyricsCurrentLinePositionDefaultsRoundTripsAndClamps() {
        assertEquals(
            DEFAULT_LYRICS_CURRENT_LINE_POSITION_PERCENT,
            LyricsPreferences.lyricsCurrentLinePositionPercent(context),
        )

        LyricsPreferences.setLyricsCurrentLinePositionPercent(context, 42)
        assertEquals(42, LyricsPreferences.lyricsCurrentLinePositionPercent(context))

        LyricsPreferences.setLyricsCurrentLinePositionPercent(context, -1)
        assertEquals(
            MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT,
            LyricsPreferences.lyricsCurrentLinePositionPercent(context),
        )

        LyricsPreferences.setLyricsCurrentLinePositionPercent(context, 999)
        assertEquals(
            MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT,
            LyricsPreferences.lyricsCurrentLinePositionPercent(context),
        )
    }

    @Test
    fun lyricsPageTranslationFontSizeDefaultsToOriginalAndRoundTrips() {
        context.getSharedPreferences("mica_settings", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("lyrics_page_font_size", "large")
            .commit()

        assertEquals(22, LyricsPreferences.lyricsPageFontSizeSp(context))
        assertEquals(22, LyricsPreferences.lyricsPageTranslationFontSizeSp(context))

        LyricsPreferences.setLyricsPageTranslationFontSizeSp(context, 14)

        assertEquals(22, LyricsPreferences.lyricsPageFontSizeSp(context))
        assertEquals(14, LyricsPreferences.lyricsPageTranslationFontSizeSp(context))
    }

    @Test
    fun externalLyricsDisplayModesDefaultToSharedModeAndRemainIndependent() {
        LyricsPreferences.setLyricsBilingualDisplayMode(
            context,
            LyricsBilingualDisplayMode.TRANSLATION,
        )

        assertEquals(
            LyricsBilingualDisplayMode.TRANSLATION,
            LyricsPreferences.desktopLyricsBilingualDisplayMode(context),
        )
        assertEquals(
            LyricsBilingualDisplayMode.TRANSLATION,
            LyricsPreferences.statusBarLyricsBilingualDisplayMode(context),
        )

        LyricsPreferences.setDesktopLyricsBilingualDisplayMode(
            context,
            LyricsBilingualDisplayMode.ORIGINAL,
        )

        assertEquals(
            LyricsBilingualDisplayMode.ORIGINAL,
            LyricsPreferences.desktopLyricsBilingualDisplayMode(context),
        )
        assertEquals(
            LyricsBilingualDisplayMode.TRANSLATION,
            LyricsPreferences.statusBarLyricsBilingualDisplayMode(context),
        )
    }

    @Test
    fun externalLyricsWordByWordSettingsDefaultOnAndRemainIndependent() {
        assertTrue(LyricsPreferences.desktopLyricsWordByWordEnabled(context))
        assertTrue(LyricsPreferences.statusBarLyricsWordByWordEnabled(context))

        LyricsPreferences.setDesktopLyricsWordByWordEnabled(context, false)

        assertFalse(LyricsPreferences.desktopLyricsWordByWordEnabled(context))
        assertTrue(LyricsPreferences.statusBarLyricsWordByWordEnabled(context))

        LyricsPreferences.setStatusBarLyricsWordByWordEnabled(context, false)

        assertFalse(LyricsPreferences.statusBarLyricsWordByWordEnabled(context))
    }

    @Test
    fun desktopLyricsLockDefaultsToUnlockedAndRoundTrips() {
        assertFalse(LyricsPreferences.desktopLyricsLocked(context))

        LyricsPreferences.setDesktopLyricsLocked(context, true)
        assertTrue(LyricsPreferences.desktopLyricsLocked(context))

        LyricsPreferences.setDesktopLyricsLocked(context, false)
        assertFalse(LyricsPreferences.desktopLyricsLocked(context))
    }

    @Test
    fun statusBarLyricsTextAlignmentDefaultsToCenterAndRoundTrips() {
        assertEquals(
            LyricsPageAlignment.CENTER,
            LyricsPreferences.statusBarLyricsTextAlignment(context),
        )

        LyricsPreferences.setStatusBarLyricsTextAlignment(context, LyricsPageAlignment.START)

        assertEquals(
            LyricsPageAlignment.START,
            LyricsPreferences.statusBarLyricsTextAlignment(context),
        )
    }

    @Test
    fun externalLyricsEffectsDefaultRoundTripAndClamp() {
        assertEquals(100, LyricsPreferences.externalLyricsOpacityPercent(context))
        assertEquals(100, LyricsPreferences.externalLyricsShadowStrengthPercent(context))
        assertEquals(0, LyricsPreferences.externalLyricsGlowStrengthPercent(context))

        LyricsPreferences.setExternalLyricsOpacityPercent(context, -1)
        LyricsPreferences.setExternalLyricsShadowStrengthPercent(context, 62)
        LyricsPreferences.setExternalLyricsGlowStrengthPercent(context, 101)

        assertEquals(0, LyricsPreferences.externalLyricsOpacityPercent(context))
        assertEquals(62, LyricsPreferences.externalLyricsShadowStrengthPercent(context))
        assertEquals(100, LyricsPreferences.externalLyricsGlowStrengthPercent(context))
        assertEquals(0, LyricsPreferences.externalLyricsStyle(context).opacityPercent)
        assertEquals(62, LyricsPreferences.externalLyricsStyle(context).shadowStrengthPercent)
        assertEquals(100, LyricsPreferences.externalLyricsStyle(context).glowStrengthPercent)
    }

    @Test
    fun unfilledColorPersistsIndependentlyAndCanReturnToFollowingFill() {
        val settings = com.mica.music.data.AppUiSettings(context)
        val fill = 0xFF66CCFF.toInt()
        val custom = 0xFFFF80B5.toInt()
        assertEquals(null, settings.externalLyricsUnfilledColorArgb)
        settings.updateExternalLyricsColors(listOf(fill))
        assertEquals(fill, LyricsPreferences.externalLyricsStyle(context).resolvedUnfilledColorArgb)

        settings.updateExternalLyricsUnfilledColorArgb(custom)
        assertEquals(custom, com.mica.music.data.AppUiSettings(context).externalLyricsUnfilledColorArgb)
        assertEquals(custom, LyricsPreferences.externalLyricsStyle(context).resolvedUnfilledColorArgb)
        assertEquals(listOf(fill), LyricsPreferences.externalLyricsColors(context))

        settings.updateExternalLyricsUnfilledColorArgb(null)
        assertEquals(null, com.mica.music.data.AppUiSettings(context).externalLyricsUnfilledColorArgb)
        assertEquals(fill, LyricsPreferences.externalLyricsStyle(context).resolvedUnfilledColorArgb)
    }

    @Test
    fun unfilledColorAndOpacitySaveAtomicallyAndRemainIndependentOfFilledOpacity() {
        val settings = com.mica.music.data.AppUiSettings(context)
        val custom = 0xFF00FF00.toInt()
        assertEquals(42, settings.externalLyricsUnfilledOpacityPercent)
        val observed = mutableListOf<Pair<Int?, Int>>()
        val unregister = LyricsPreferences.registerNotificationLyricsChangeListener(context) { change ->
            assertEquals(LyricsPreferences.NotificationLyricsChange.DISPLAY, change)
            val style = LyricsPreferences.externalLyricsStyle(context)
            observed += style.unfilledColorArgb to style.unfilledOpacityPercent
        }
        try {
            settings.updateExternalLyricsUnfilledColorAndOpacity(custom, 65)
        } finally {
            unregister()
        }
        assertTrue(observed.isNotEmpty())
        assertTrue(observed.all { it == (custom to 65) })
        val restored = com.mica.music.data.AppUiSettings(context)
        assertEquals(custom, restored.externalLyricsUnfilledColorArgb)
        assertEquals(65, restored.externalLyricsUnfilledOpacityPercent)
        assertEquals(100, restored.externalLyricsOpacityPercent)
        settings.updateExternalLyricsUnfilledColorArgb(null)
        assertEquals(0.65f, LyricsPreferences.externalLyricsStyle(context).unfilledOpacityFraction)
        settings.updateExternalLyricsUnfilledColorAndOpacity(custom, -1)
        assertEquals(0, LyricsPreferences.externalLyricsStyle(context).unfilledOpacityPercent)
        settings.updateExternalLyricsUnfilledColorAndOpacity(custom, 200)
        assertEquals(100, LyricsPreferences.externalLyricsStyle(context).unfilledOpacityPercent)
    }

    @Test
    fun delayedUnfilledOpacityRefreshCannotOverwriteNewerColorAndOpacity() {
        val store = com.mica.music.media.DesktopLyricsOverlayStateStore()
        val pending = mutableListOf<() -> Unit>()
        val unregister = LyricsPreferences.registerNotificationLyricsChangeListener(context) {
            pending.add { store.setStyle(LyricsPreferences.externalLyricsStyle(context)) }
        }
        try {
            LyricsPreferences.setExternalLyricsUnfilledColorAndOpacity(context, 0xFFFF0000.toInt(), 65)
            assertTrue(pending.isNotEmpty())
            val oldRefreshes = pending.toList()
            pending.clear()
            LyricsPreferences.setExternalLyricsUnfilledColorAndOpacity(context, 0xFF00FF00.toInt(), 7)
            assertTrue(pending.isNotEmpty())
            pending.forEach { it() }
            oldRefreshes.forEach { it() }
            assertEquals(0xFF00FF00.toInt(), store.state.value.style.unfilledColorArgb)
            assertEquals(0.07f, store.state.value.style.unfilledOpacityFraction)
            assertEquals(7, LyricsPreferences.externalLyricsUnfilledOpacityPercent(context))
            assertEquals(0xFF00FF00.toInt(), LyricsPreferences.externalLyricsUnfilledColorArgb(context))
        } finally {
            unregister()
        }
    }

    @Test
    fun delayedUnfilledColorRefreshPublishesLatestPreferenceInsteadOfOldColor() {
        val store = com.mica.music.media.DesktopLyricsOverlayStateStore()
        val pending = mutableListOf<() -> Unit>()
        val unregister = LyricsPreferences.registerNotificationLyricsChangeListener(context) { change ->
            assertEquals(LyricsPreferences.NotificationLyricsChange.DISPLAY, change)
            // Like the coordinator's posted refresh: read preferences only when it executes.
            pending.add { store.setStyle(LyricsPreferences.externalLyricsStyle(context)) }
        }
        try {
            LyricsPreferences.setExternalLyricsUnfilledColorArgb(context, 0xFFFF0000.toInt())
            assertEquals(1, pending.size)
            val oldRefresh = pending.removeAt(0)

            LyricsPreferences.setExternalLyricsUnfilledColorArgb(context, 0xFF00FF00.toInt())
            assertEquals(1, pending.size)
            pending.removeAt(0).invoke()
            assertEquals(0xFF00FF00.toInt(), store.state.value.style.resolvedUnfilledColorArgb)

            oldRefresh()
            assertEquals(0xFF00FF00.toInt(), store.state.value.style.resolvedUnfilledColorArgb)
            assertEquals(0xFF00FF00.toInt(), LyricsPreferences.externalLyricsUnfilledColorArgb(context))

            LyricsPreferences.setExternalLyricsUnfilledColorArgb(context, null)
            assertEquals(1, pending.size)
            pending.removeAt(0).invoke()
            assertEquals(null, store.state.value.style.unfilledColorArgb)
        } finally {
            unregister()
        }
    }

    @Test
    fun externalLyricsEffectChangesInvalidateTheLiveDisplay() {
        val changes = mutableListOf<LyricsPreferences.NotificationLyricsChange>()
        val unregister = LyricsPreferences.registerNotificationLyricsChangeListener(context, changes::add)
        try {
            LyricsPreferences.setExternalLyricsOpacityPercent(context, 80)
            LyricsPreferences.setExternalLyricsShadowStrengthPercent(context, 60)
            LyricsPreferences.setExternalLyricsGlowStrengthPercent(context, 40)
        } finally {
            unregister()
        }

        assertEquals(
            listOf(
                LyricsPreferences.NotificationLyricsChange.DISPLAY,
                LyricsPreferences.NotificationLyricsChange.DISPLAY,
                LyricsPreferences.NotificationLyricsChange.DISPLAY,
            ),
            changes,
        )
    }

    @Test
    fun lyricsPageLineSpacingDefaultsToTwentyFourAndRoundTrips() {
        assertEquals(24, LyricsPreferences.lyricsPageLineSpacingDp(context))

        LyricsPreferences.setLyricsPageLineSpacingDp(context, 36)

        assertEquals(36, LyricsPreferences.lyricsPageLineSpacingDp(context))
    }

    @Test
    fun infoRowLyricsDefaultsOffAndRoundTrips() {
        assertFalse(LyricsPreferences.infoRowLyricsEnabled(context))

        LyricsPreferences.setInfoRowLyricsEnabled(context, true)

        assertTrue(LyricsPreferences.infoRowLyricsEnabled(context))
    }

    @Test
    fun infoRowWordLyricsDefaultsOffAndRoundTrips() {
        assertFalse(LyricsPreferences.infoRowWordLyricsEnabled(context))

        LyricsPreferences.setInfoRowWordLyricsEnabled(context, true)

        assertTrue(LyricsPreferences.infoRowWordLyricsEnabled(context))
    }

    @Test
    fun notificationLyricsDefaultsOnAndRoundTrips() {
        assertTrue(LyricsPreferences.notificationLyricsEnabled(context))

        LyricsPreferences.setNotificationLyricsEnabled(context, false)
        assertFalse(LyricsPreferences.notificationLyricsEnabled(context))

        LyricsPreferences.setNotificationLyricsEnabled(context, true)
        assertTrue(LyricsPreferences.notificationLyricsEnabled(context))
    }

    @Test
    fun lyriconLyricsDefaultsOnAndRoundTrips() {
        assertTrue(LyricsPreferences.lyriconLyricsEnabled(context))

        LyricsPreferences.setLyriconLyricsEnabled(context, false)
        assertFalse(LyricsPreferences.lyriconLyricsEnabled(context))

        LyricsPreferences.setLyriconLyricsEnabled(context, true)
        assertTrue(LyricsPreferences.lyriconLyricsEnabled(context))
    }

    @Test
    fun lyricsSlotPriorityDefaultsRoundTripsAndRejectsDuplicates() {
        assertEquals(DEFAULT_LYRICS_SLOT_PRIORITY, LyricsPreferences.lyricsSlotPriority(context))
        val embeddedFirst = listOf(
            LyricsSlot.EMBEDDED,
            LyricsSlot.EXTERNAL_TTML,
            LyricsSlot.EXTERNAL_LRC,
        )

        LyricsPreferences.setLyricsSlotPriority(context, embeddedFirst)
        assertEquals(embeddedFirst, LyricsPreferences.lyricsSlotPriority(context))

        LyricsPreferences.setLyricsSlotPriority(
            context,
            listOf(LyricsSlot.EMBEDDED, LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_LRC),
        )
        assertEquals(DEFAULT_LYRICS_SLOT_PRIORITY, LyricsPreferences.lyricsSlotPriority(context))
    }

    @Test
    fun globalLyricsOffsetDefaultsToZeroRoundTripsAndClamps() {
        assertEquals(0, LyricsPreferences.globalLyricsOffsetMs(context))

        LyricsPreferences.setGlobalLyricsOffsetMs(context, 500)
        assertEquals(500, LyricsPreferences.globalLyricsOffsetMs(context))

        LyricsPreferences.setGlobalLyricsOffsetMs(context, 99_000)
        assertEquals(5_000, LyricsPreferences.globalLyricsOffsetMs(context))
    }
}
