package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

enum class LyricsPageAlignment(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    CENTER("center", R.string.align_center),
    START("start", R.string.align_start),
    END("end", R.string.align_end),
    ;

    companion object {
        fun fromStorage(value: String?): LyricsPageAlignment =
            entries.firstOrNull { it.storageValue == value } ?: CENTER
    }
}

enum class LyricsPageTheme(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    LIST("list", R.string.lyrics_theme_list),
    CLOUD("cloud", R.string.lyrics_theme_cloud),
    LETTER("letter", R.string.lyrics_theme_letter),
    ;

    companion object {
        fun fromStorage(value: String?): LyricsPageTheme =
            entries.firstOrNull { it.storageValue == value } ?: LIST
    }
}

enum class LyricsWordAnimationPreset(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
    val usesDiscreteCueFill: Boolean,
    val syllableLiftEnabled: Boolean,
    val wordFadeWidthEm: Float,
) {
    HARD_FILL("hard_fill", R.string.lyrics_word_anim_hard_fill, false, false, 0f),
    SYLLABLE_LIFT("syllable_lift", R.string.lyrics_word_anim_syllable_lift, true, true, 0f),
    SOFT_FILL("soft_fill", R.string.lyrics_word_anim_soft_fill, false, false, 1f),
    WORD_STEP("word_step", R.string.lyrics_word_anim_word_step, true, false, 0f),
    ;

    companion object {
        fun fromStorage(value: String?): LyricsWordAnimationPreset =
            entries.firstOrNull { it.storageValue == value } ?: SYLLABLE_LIFT
    }
}

/** 播放页控件/歌词前景色覆盖（自动 / 稳定动态取色 / 固定浅色 / 固定深色）。 */
enum class PlaybackContentColorMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    AUTO("auto", R.string.playback_content_color_auto),
    DYNAMIC("dynamic", R.string.playback_content_color_dynamic),
    LIGHT("light", R.string.playback_content_color_light),
    DARK("dark", R.string.playback_content_color_dark),
    ;

    companion object {
        fun fromStorage(value: String?): PlaybackContentColorMode =
            when (value) {
                // The former comparison mode was removed; keep existing users on the
                // replacement dynamic scheme instead of silently falling back to AUTO.
                "dynamic_reference" -> DYNAMIC
                else -> entries.firstOrNull { it.storageValue == value } ?: AUTO
            }
    }
}

typealias LyricsPageTextColorMode = PlaybackContentColorMode

enum class LyricsBilingualDisplayMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    ALL("all", R.string.lyrics_bilingual_all),
    ORIGINAL("original", R.string.lyrics_bilingual_original),
    TRANSLATION("translation", R.string.lyrics_bilingual_translation),
    ;

    companion object {
        fun fromStorage(value: String?): LyricsBilingualDisplayMode =
            entries.firstOrNull { it.storageValue == value } ?: ALL
    }
}

const val MIN_LYRICS_PAGE_FONT_SIZE_SP = 10
const val MAX_LYRICS_PAGE_FONT_SIZE_SP = 48
const val DEFAULT_LYRICS_PAGE_FONT_SIZE_SP = 19
const val MIN_LYRICS_PAGE_LINE_SPACING_DP = 0
const val MAX_LYRICS_PAGE_LINE_SPACING_DP = 48
const val DEFAULT_LYRICS_PAGE_LINE_SPACING_DP = 24
const val MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT = 20
const val MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT = 60
const val DEFAULT_LYRICS_CURRENT_LINE_POSITION_PERCENT = 25
