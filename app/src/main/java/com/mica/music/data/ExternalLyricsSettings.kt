package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** Exactly one external lyric surface can be active at a time. */
enum class ExternalLyricsMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    OFF("off", R.string.external_lyrics_mode_off),
    DESKTOP("desktop", R.string.external_lyrics_mode_desktop),
    STATUS_BAR("status_bar", R.string.external_lyrics_mode_status_bar),
    ;

    companion object {
        fun fromStorage(value: String?): ExternalLyricsMode = entries.firstOrNull {
            it.storageValue == value
        } ?: OFF
    }
}

/** How external lyric windows behave while Mica itself is in the foreground. */
enum class ExternalLyricsVisibilityMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    DEFAULT("default", R.string.external_lyrics_visibility_default),
    HIDE_WHEN_APP_FOREGROUND("hide_when_app_foreground", R.string.external_lyrics_visibility_hide_in_app),
    ;

    companion object {
        fun fromStorage(value: String?): ExternalLyricsVisibilityMode = entries.firstOrNull {
            it.storageValue == value
        } ?: DEFAULT
    }
}

/** Color treatment shared by the desktop and status-bar lyric surfaces. */
enum class ExternalLyricsColorMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    SINGLE("single", R.string.external_lyrics_color_single),
    GRADIENT("gradient", R.string.external_lyrics_color_gradient),
    ;

    companion object {
        fun fromStorage(value: String?): ExternalLyricsColorMode = entries.firstOrNull {
            it.storageValue == value
        } ?: SINGLE
    }
}

data class ExternalLyricsStyle(
    val visibilityMode: ExternalLyricsVisibilityMode = ExternalLyricsVisibilityMode.DEFAULT,
    val colorMode: ExternalLyricsColorMode = ExternalLyricsColorMode.SINGLE,
    val colorsArgb: List<Int> = DEFAULT_EXTERNAL_LYRICS_COLORS,
    val gradientAngleDegrees: Int = DEFAULT_EXTERNAL_LYRICS_GRADIENT_ANGLE,
    val desktopOriginalFontSizeSp: Int = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
    val desktopTranslationFontSizeSp: Int = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
    val statusBarOriginalFontSizeSp: Int = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
    val statusBarTranslationFontSizeSp: Int = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
    val desktopBilingualDisplayMode: LyricsBilingualDisplayMode = LyricsBilingualDisplayMode.ALL,
    val statusBarBilingualDisplayMode: LyricsBilingualDisplayMode = LyricsBilingualDisplayMode.ALL,
    val desktopWidthPercent: Int = DEFAULT_EXTERNAL_LYRICS_WIDTH_PERCENT,
    val statusBarWidthPercent: Int = DEFAULT_EXTERNAL_LYRICS_WIDTH_PERCENT,
    val statusBarTextAlignment: LyricsPageAlignment = LyricsPageAlignment.CENTER,
    val opacityPercent: Int = DEFAULT_EXTERNAL_LYRICS_OPACITY_PERCENT,
    val shadowStrengthPercent: Int = DEFAULT_EXTERNAL_LYRICS_SHADOW_STRENGTH_PERCENT,
    val glowStrengthPercent: Int = DEFAULT_EXTERNAL_LYRICS_GLOW_STRENGTH_PERCENT,
    /** Null preserves the existing behavior: follow the first filled color. */
    val unfilledColorArgb: Int? = null,
    val unfilledOpacityPercent: Int = DEFAULT_EXTERNAL_LYRICS_UNFILLED_OPACITY_PERCENT,
) {
    val normalizedColors: List<Int>
        get() = normalizeExternalLyricsColors(colorsArgb)

    val resolvedUnfilledColorArgb: Int
        get() = unfilledColorArgb ?: normalizedColors.first()

    val opacityFraction: Float
        get() = normalizeExternalLyricsEffectPercent(opacityPercent) / 100f

    val unfilledOpacityFraction: Float
        get() = normalizeExternalLyricsEffectPercent(unfilledOpacityPercent) / 100f

    val shadowStrengthFraction: Float
        get() = normalizeExternalLyricsEffectPercent(shadowStrengthPercent) / 100f

    val glowStrengthFraction: Float
        get() = normalizeExternalLyricsEffectPercent(glowStrengthPercent) / 100f
}

const val DEFAULT_EXTERNAL_LYRICS_GRADIENT_ANGLE = 0
const val DEFAULT_STATUS_BAR_LYRICS_TOP_OFFSET_DP = 0
const val DEFAULT_STATUS_BAR_LYRICS_HORIZONTAL_OFFSET_DP = 0
const val DEFAULT_EXTERNAL_LYRICS_WIDTH_PERCENT = 100
const val MIN_EXTERNAL_LYRICS_WIDTH_PERCENT = 50
const val MAX_EXTERNAL_LYRICS_WIDTH_PERCENT = 100
const val MIN_STATUS_BAR_LYRICS_TOP_OFFSET_DP = 0
const val MAX_STATUS_BAR_LYRICS_TOP_OFFSET_DP = 60
const val MIN_STATUS_BAR_LYRICS_HORIZONTAL_OFFSET_DP = -120
const val MAX_STATUS_BAR_LYRICS_HORIZONTAL_OFFSET_DP = 120
const val MAX_EXTERNAL_LYRICS_COLORS = 4
const val MIN_EXTERNAL_LYRICS_EFFECT_PERCENT = 0
const val MAX_EXTERNAL_LYRICS_EFFECT_PERCENT = 100
const val DEFAULT_EXTERNAL_LYRICS_OPACITY_PERCENT = 100
const val DEFAULT_EXTERNAL_LYRICS_UNFILLED_OPACITY_PERCENT = 42
const val DEFAULT_EXTERNAL_LYRICS_SHADOW_STRENGTH_PERCENT = 100
const val DEFAULT_EXTERNAL_LYRICS_GLOW_STRENGTH_PERCENT = 0

val DEFAULT_EXTERNAL_LYRICS_COLORS = listOf(
    0xFFFFFFFF.toInt(),
    0xFF66CCFF.toInt(),
    0xFFFF80B5.toInt(),
    0xFFFFD166.toInt(),
)

fun normalizeExternalLyricsColors(colors: List<Int>): List<Int> =
    colors.take(MAX_EXTERNAL_LYRICS_COLORS).ifEmpty { DEFAULT_EXTERNAL_LYRICS_COLORS }

fun normalizeExternalLyricsEffectPercent(percent: Int): Int =
    percent.coerceIn(MIN_EXTERNAL_LYRICS_EFFECT_PERCENT, MAX_EXTERNAL_LYRICS_EFFECT_PERCENT)
