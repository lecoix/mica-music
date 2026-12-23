package com.mica.music.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.AppAccentColor
import com.mica.music.data.AppFontSource
import com.mica.music.data.AppLauncherIcon
import com.mica.music.data.AppThemeMode
import com.mica.music.data.CompactLyricsLineMode
import com.mica.music.data.CoverDisplayMode
import com.mica.music.data.ExternalLyricsColorMode
import com.mica.music.data.ExternalLyricsMode
import com.mica.music.data.ExternalLyricsVisibilityMode
import com.mica.music.data.DEFAULT_LETTER_SEAL_OPACITY_PERCENT
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsPageAlignment
import com.mica.music.data.LyricsPageTheme
import com.mica.music.data.LyricsSlot
import com.mica.music.data.LyricsWordAnimationPreset
import com.mica.music.data.MAX_LETTER_SEAL_OPACITY_PERCENT
import com.mica.music.data.MAX_LETTER_SEAL_ROTATION_DEGREES
import com.mica.music.data.MAX_LETTER_SEAL_SIZE_DP
import com.mica.music.data.MIN_LETTER_SEAL_OPACITY_PERCENT
import com.mica.music.data.MIN_LETTER_SEAL_ROTATION_DEGREES
import com.mica.music.data.MIN_LETTER_SEAL_SIZE_DP
import com.mica.music.data.MiniPlayerSwipeAction
import com.mica.music.data.HiResBadgeStyle
import com.mica.music.data.MiniPlayerStyle
import com.mica.music.data.PlaybackContentColorMode
import com.mica.music.data.PlayerCoverFlowMode
import com.mica.music.data.PlayerLowerBackgroundMode
import com.mica.music.data.PlaylistSidebarStyle
import com.mica.music.data.ReplayGainMode
import com.mica.music.data.StatusBarVisibilityMode
import com.mica.music.ui.theme.MicaPreset

internal val DurationChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        0 to stringResource(R.string.settings_duration_unlimited),
        15 to stringResource(R.string.settings_duration_15s),
        30 to stringResource(R.string.settings_duration_30s),
        60 to stringResource(R.string.settings_duration_1m),
        120 to stringResource(R.string.settings_duration_2m),
    )

internal val ThemeChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        AppThemeMode.SYSTEM.ordinal to stringResource(R.string.settings_theme_system),
        AppThemeMode.LIGHT.ordinal to stringResource(R.string.settings_theme_light),
        AppThemeMode.DARK.ordinal to stringResource(R.string.settings_theme_dark),
    )

internal val FontSourceChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        AppFontSource.SYSTEM.ordinal to stringResource(AppFontSource.SYSTEM.settingsLabelRes),
        AppFontSource.IMPORTED.ordinal to stringResource(R.string.settings_font_import),
    )

internal val MiniPlayerLyricsModeChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        0 to stringResource(R.string.toggle_off),
        1 to stringResource(R.string.settings_lyrics_mode_line),
        2 to stringResource(R.string.settings_lyrics_mode_word),
    )

internal val InfoRowLyricsModeChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        0 to stringResource(R.string.toggle_off),
        1 to stringResource(R.string.settings_lyrics_mode_line),
        2 to stringResource(R.string.settings_lyrics_mode_word),
    )

internal val LyricsLanguageDisplayChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        0 to stringResource(R.string.settings_bilingual_all),
        1 to stringResource(R.string.settings_bilingual_original),
        2 to stringResource(R.string.settings_bilingual_translation),
    )

internal val PlayerLowerBgChoices: List<Pair<Int, String>>
    @Composable get() = PlayerLowerBackgroundMode.entries
        .filterNot { it == PlayerLowerBackgroundMode.DYNAMIC_LIGHT }
        .map { it.ordinal to stringResource(it.settingsLabelRes) }

internal val MiniPlayerStyleChoices: List<Pair<Int, String>>
    @Composable get() = MiniPlayerStyle.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val HiResBadgeStyleChoices: List<Pair<Int, String>>
    @Composable get() = HiResBadgeStyle.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val MiniPlayerSwipeActionChoices: List<Pair<Int, String>>
    @Composable get() = MiniPlayerSwipeAction.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val AccentColorChoices: List<Pair<Int, String>>
    @Composable get() = AppAccentColor.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val LauncherIconChoices: List<Pair<Int, String>>
    @Composable get() = AppLauncherIcon.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val MicaBackgroundChoices: List<Pair<Int, String>>
    @Composable get() = MicaPreset.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val PlaylistSidebarStyleChoices: List<Pair<Int, String>>
    @Composable get() = PlaylistSidebarStyle.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val StatusBarVisibilityModeChoices: List<Pair<Int, String>>
    @Composable get() = StatusBarVisibilityMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val CoverDisplayChoices: List<Pair<Int, String>>
    @Composable get() = CoverDisplayMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val PlayerCoverFlowChoices: List<Pair<Int, String>>
    @Composable get() = PlayerCoverFlowMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val CompactLyricsLineModeChoices: List<Pair<Int, String>>
    @Composable get() = CompactLyricsLineMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val PlaybackContentColorChoices: List<Pair<Int, String>>
    @Composable get() = PlaybackContentColorMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val ReplayGainChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        ReplayGainMode.OFF.ordinal to stringResource(R.string.toggle_off),
        ReplayGainMode.TRACK.ordinal to stringResource(R.string.settings_replaygain_track),
        ReplayGainMode.ALBUM.ordinal to stringResource(R.string.settings_replaygain_album),
    )

internal val LyricsPageTextColorChoices: List<Pair<Int, String>>
    @Composable get() = PlaybackContentColorChoices

internal val LyricsPageAlignmentChoices: List<Pair<Int, String>>
    @Composable get() = LyricsPageAlignment.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val LyricsPageThemeChoices: List<Pair<Int, String>>
    @Composable get() = LyricsPageTheme.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val LyricsWordAnimationPresetChoices: List<Pair<Int, String>>
    @Composable get() = LyricsWordAnimationPreset.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val ExternalLyricsBilingualDisplayChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        LyricsBilingualDisplayMode.ORIGINAL.ordinal to stringResource(R.string.settings_bilingual_original),
        LyricsBilingualDisplayMode.TRANSLATION.ordinal to stringResource(R.string.settings_bilingual_translation),
        LyricsBilingualDisplayMode.ALL.ordinal to stringResource(R.string.settings_bilingual_full),
    )

internal val StatusBarLyricsTextAlignmentChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        LyricsPageAlignment.START,
        LyricsPageAlignment.CENTER,
        LyricsPageAlignment.END,
    ).map { it.ordinal to stringResource(it.settingsLabelRes) }

internal val ExternalLyricsVisibilityChoices: List<Pair<Int, String>>
    @Composable get() = ExternalLyricsVisibilityMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val ExternalLyricsModeChoices: List<Pair<Int, String>>
    @Composable get() = ExternalLyricsMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val ExternalLyricsColorModeChoices: List<Pair<Int, String>>
    @Composable get() = ExternalLyricsColorMode.entries.map {
        it.ordinal to stringResource(it.settingsLabelRes)
    }

internal val ExternalLyricsColorCountChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        2 to stringResource(R.string.settings_color_count_2),
        3 to stringResource(R.string.settings_color_count_3),
        4 to stringResource(R.string.settings_color_count_4),
    )

internal val ExternalLyricsGradientAngleChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        0 to stringResource(R.string.settings_angle_0),
        45 to "45°",
        90 to stringResource(R.string.settings_angle_90),
        135 to "135°",
        180 to stringResource(R.string.settings_angle_180),
        225 to "225°",
        270 to stringResource(R.string.settings_angle_270),
        315 to "315°",
        360 to "360°",
    )

internal val LyricsPriorityChoices: List<Pair<List<LyricsSlot>, String>>
    @Composable get() = listOf(
        listOf(LyricsSlot.EXTERNAL_TTML, LyricsSlot.EXTERNAL_LRC, LyricsSlot.EMBEDDED) to
            stringResource(R.string.settings_lyrics_prio_ttml_lrc_emb),
        listOf(LyricsSlot.EXTERNAL_TTML, LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_LRC) to
            stringResource(R.string.settings_lyrics_prio_ttml_emb_lrc),
        listOf(LyricsSlot.EXTERNAL_LRC, LyricsSlot.EXTERNAL_TTML, LyricsSlot.EMBEDDED) to
            stringResource(R.string.settings_lyrics_prio_lrc_ttml_emb),
        listOf(LyricsSlot.EXTERNAL_LRC, LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_TTML) to
            stringResource(R.string.settings_lyrics_prio_lrc_emb_ttml),
        listOf(LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_TTML, LyricsSlot.EXTERNAL_LRC) to
            stringResource(R.string.settings_lyrics_prio_emb_ttml_lrc),
        listOf(LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_LRC, LyricsSlot.EXTERNAL_TTML) to
            stringResource(R.string.settings_lyrics_prio_emb_lrc_ttml),
    )

internal val LetterSealSizeChoices =
    (MIN_LETTER_SEAL_SIZE_DP..MAX_LETTER_SEAL_SIZE_DP step 2).map { it to "$it dp" }

internal val LetterSealOpacityChoices =
    ((MIN_LETTER_SEAL_OPACITY_PERCENT..MAX_LETTER_SEAL_OPACITY_PERCENT step 5).toList() +
        DEFAULT_LETTER_SEAL_OPACITY_PERCENT)
        .distinct()
        .sorted()
        .map { it to "$it%" }

internal val LetterSealRotationChoices =
    (MIN_LETTER_SEAL_ROTATION_DEGREES..MAX_LETTER_SEAL_ROTATION_DEGREES)
        .map { it to if (it > 0) "+$it°" else "$it°" }

internal enum class SettingsCategory(
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
) {
    APPEARANCE(
        titleRes = R.string.settings_cat_appearance_title,
        subtitleRes = R.string.settings_cat_appearance_subtitle,
    ),
    PLAYBACK(
        titleRes = R.string.settings_cat_playback_title,
        subtitleRes = R.string.settings_cat_playback_subtitle,
    ),
    LYRICS(
        titleRes = R.string.settings_cat_lyrics_title,
        subtitleRes = R.string.settings_cat_lyrics_subtitle,
    ),
    LIBRARY(
        titleRes = R.string.settings_cat_library_title,
        subtitleRes = R.string.settings_cat_library_subtitle,
    ),
    AUDIO(
        titleRes = R.string.settings_cat_audio_title,
        subtitleRes = R.string.settings_cat_audio_subtitle,
    ),
    DIAGNOSTICS(
        titleRes = R.string.settings_cat_diagnostics_title,
        subtitleRes = R.string.settings_cat_diagnostics_subtitle,
    ),
}
