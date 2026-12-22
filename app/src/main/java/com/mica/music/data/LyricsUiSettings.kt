package com.mica.music.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mica.music.data.preferences.LyricsPreferences

/**
 * Domain-scoped UI state holder for in-app lyrics presentation, typography, letter-theme seal,
 * slot priority, and global timing offset.
 */
class LyricsUiSettings(context: Context) {
    private val appContext = context.applicationContext

    var lyricSplitEnabled by mutableStateOf(LyricsPreferences.lyricSplitEnabled(appContext))
        private set

    var lyricReadingEnabled by mutableStateOf(LyricsPreferences.lyricReadingEnabled(appContext))
        private set

    var hideLyricsMetadataEnabled by mutableStateOf(LyricsPreferences.hideLyricsMetadataEnabled(appContext))
        private set

    var lyricsBilingualDisplayMode by mutableStateOf(LyricsPreferences.lyricsBilingualDisplayMode(appContext))
        private set

    var lyricLineFillEnabled by mutableStateOf(LyricsPreferences.lyricLineFillEnabled(appContext))
        private set

    var playerPageTextColorMode by mutableStateOf(LyricsPreferences.playerPageTextColorMode(appContext))
        private set

    var lyricsPageTextColorMode by mutableStateOf(LyricsPreferences.lyricsPageTextColorMode(appContext))
        private set

    var lyricsPageAlignment by mutableStateOf(LyricsPreferences.lyricsPageAlignment(appContext))
        private set

    var lyricsPageTheme by mutableStateOf(LyricsPreferences.lyricsPageTheme(appContext))
        private set

    var letterSealCustomImagePath by mutableStateOf(
        LyricsPreferences.letterSealCustomImagePath(appContext),
    )
        private set

    var letterSealSizeDp by mutableIntStateOf(LyricsPreferences.letterSealSizeDp(appContext))
        private set

    var letterSealOpacityPercent by mutableIntStateOf(
        LyricsPreferences.letterSealOpacityPercent(appContext),
    )
        private set

    var letterSealRotationDegrees by mutableIntStateOf(
        LyricsPreferences.letterSealRotationDegrees(appContext),
    )
        private set

    var lyricsWordAnimationPreset by mutableStateOf(LyricsPreferences.lyricsWordAnimationPreset(appContext))
        private set

    var lyricsPageFontSizeSp by mutableIntStateOf(LyricsPreferences.lyricsPageFontSizeSp(appContext))
        private set

    var lyricsPageTranslationFontSizeSp by mutableIntStateOf(
        LyricsPreferences.lyricsPageTranslationFontSizeSp(appContext),
    )
        private set

    var lyricsPageLineSpacingDp by mutableIntStateOf(LyricsPreferences.lyricsPageLineSpacingDp(appContext))
        private set

    var lyricsCurrentLinePositionPercent by mutableIntStateOf(
        LyricsPreferences.lyricsCurrentLinePositionPercent(appContext),
    )
        private set

    var lyricsPageImmersive by mutableStateOf(LyricsPreferences.lyricsPageImmersive(appContext))
        private set

    var infoRowLyricsEnabled by mutableStateOf(LyricsPreferences.infoRowLyricsEnabled(appContext))
        private set

    var infoRowWordLyricsEnabled by mutableStateOf(LyricsPreferences.infoRowWordLyricsEnabled(appContext))
        private set

    var lyricsSlotPriority by mutableStateOf(LyricsPreferences.lyricsSlotPriority(appContext))
        private set

    var globalLyricsOffsetMs by mutableIntStateOf(LyricsPreferences.globalLyricsOffsetMs(appContext))
        private set

    fun updateLyricSplitEnabled(enabled: Boolean) {
        lyricSplitEnabled = enabled
        LyricsPreferences.setLyricSplitEnabled(appContext, enabled)
    }

    fun updateLyricReadingEnabled(enabled: Boolean) {
        lyricReadingEnabled = enabled
        LyricsPreferences.setLyricReadingEnabled(appContext, enabled)
    }

    fun updateHideLyricsMetadataEnabled(enabled: Boolean) {
        hideLyricsMetadataEnabled = enabled
        LyricsPreferences.setHideLyricsMetadataEnabled(appContext, enabled)
    }

    fun updateLyricsBilingualDisplayMode(mode: LyricsBilingualDisplayMode) {
        lyricsBilingualDisplayMode = mode
        LyricsPreferences.setLyricsBilingualDisplayMode(appContext, mode)
    }

    fun updateLyricLineFillEnabled(enabled: Boolean) {
        lyricLineFillEnabled = enabled
        LyricsPreferences.setLyricLineFillEnabled(appContext, enabled)
    }

    fun updatePlayerPageTextColorMode(mode: PlaybackContentColorMode) {
        playerPageTextColorMode = mode
        LyricsPreferences.setPlayerPageTextColorMode(appContext, mode)
    }

    fun updateLyricsPageTextColorMode(mode: PlaybackContentColorMode) {
        lyricsPageTextColorMode = mode
        LyricsPreferences.setLyricsPageTextColorMode(appContext, mode)
    }

    fun updateLyricsPageAlignment(alignment: LyricsPageAlignment) {
        lyricsPageAlignment = alignment
        LyricsPreferences.setLyricsPageAlignment(appContext, alignment)
    }

    fun updateLyricsPageTheme(theme: LyricsPageTheme) {
        lyricsPageTheme = theme
        LyricsPreferences.setLyricsPageTheme(appContext, theme)
    }

    fun updateLetterSealCustomImagePath(path: String?) {
        letterSealCustomImagePath = path
        LyricsPreferences.setLetterSealCustomImagePath(appContext, path)
    }

    fun updateLetterSealSizeDp(sizeDp: Int) {
        letterSealSizeDp = sizeDp.coerceIn(MIN_LETTER_SEAL_SIZE_DP, MAX_LETTER_SEAL_SIZE_DP)
        LyricsPreferences.setLetterSealSizeDp(appContext, letterSealSizeDp)
    }

    fun updateLetterSealOpacityPercent(opacityPercent: Int) {
        letterSealOpacityPercent = opacityPercent.coerceIn(
            MIN_LETTER_SEAL_OPACITY_PERCENT,
            MAX_LETTER_SEAL_OPACITY_PERCENT,
        )
        LyricsPreferences.setLetterSealOpacityPercent(appContext, letterSealOpacityPercent)
    }

    fun updateLetterSealRotationDegrees(rotationDegrees: Int) {
        letterSealRotationDegrees = rotationDegrees.coerceIn(
            MIN_LETTER_SEAL_ROTATION_DEGREES,
            MAX_LETTER_SEAL_ROTATION_DEGREES,
        )
        LyricsPreferences.setLetterSealRotationDegrees(appContext, letterSealRotationDegrees)
    }

    fun updateLyricsWordAnimationPreset(preset: LyricsWordAnimationPreset) {
        lyricsWordAnimationPreset = preset
        LyricsPreferences.setLyricsWordAnimationPreset(appContext, preset)
    }

    fun updateLyricsPageFontSizeSp(fontSizeSp: Int) {
        lyricsPageFontSizeSp = fontSizeSp.coerceIn(
            MIN_LYRICS_PAGE_FONT_SIZE_SP,
            MAX_LYRICS_PAGE_FONT_SIZE_SP,
        )
        LyricsPreferences.setLyricsPageFontSizeSp(appContext, lyricsPageFontSizeSp)
    }

    fun updateLyricsPageTranslationFontSizeSp(fontSizeSp: Int) {
        lyricsPageTranslationFontSizeSp = fontSizeSp.coerceIn(
            MIN_LYRICS_PAGE_FONT_SIZE_SP,
            MAX_LYRICS_PAGE_FONT_SIZE_SP,
        )
        LyricsPreferences.setLyricsPageTranslationFontSizeSp(appContext, lyricsPageTranslationFontSizeSp)
    }

    fun updateLyricsPageLineSpacingDp(spacingDp: Int) {
        lyricsPageLineSpacingDp = spacingDp.coerceIn(
            MIN_LYRICS_PAGE_LINE_SPACING_DP,
            MAX_LYRICS_PAGE_LINE_SPACING_DP,
        )
        LyricsPreferences.setLyricsPageLineSpacingDp(appContext, lyricsPageLineSpacingDp)
    }

    fun updateLyricsCurrentLinePositionPercent(percent: Int) {
        lyricsCurrentLinePositionPercent = percent.coerceIn(
            MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT,
            MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT,
        )
        LyricsPreferences.setLyricsCurrentLinePositionPercent(
            appContext,
            lyricsCurrentLinePositionPercent,
        )
    }

    fun updateLyricsPageImmersive(enabled: Boolean) {
        lyricsPageImmersive = enabled
        LyricsPreferences.setLyricsPageImmersive(appContext, enabled)
    }

    fun toggleLyricsPageImmersive() {
        updateLyricsPageImmersive(!lyricsPageImmersive)
    }

    fun updateInfoRowLyricsEnabled(enabled: Boolean) {
        infoRowLyricsEnabled = enabled
        LyricsPreferences.setInfoRowLyricsEnabled(appContext, enabled)
    }

    fun updateInfoRowWordLyricsEnabled(enabled: Boolean) {
        infoRowWordLyricsEnabled = enabled
        LyricsPreferences.setInfoRowWordLyricsEnabled(appContext, enabled)
    }

    fun updateLyricsSlotPriority(priority: List<LyricsSlot>) {
        lyricsSlotPriority = priority
        LyricsPreferences.setLyricsSlotPriority(appContext, priority)
    }

    fun updateGlobalLyricsOffsetMs(offsetMs: Int) {
        globalLyricsOffsetMs = LyricsTiming.normalizeLayer(offsetMs)
        LyricsPreferences.setGlobalLyricsOffsetMs(appContext, globalLyricsOffsetMs)
    }
}
