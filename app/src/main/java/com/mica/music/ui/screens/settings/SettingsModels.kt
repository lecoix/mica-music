package com.mica.music.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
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

internal val DurationChoices = listOf(
    0 to "不限",
    15 to "≥15秒",
    30 to "≥30秒",
    60 to "≥1分",
    120 to "≥2分",
)

internal val ThemeChoices = listOf(
    AppThemeMode.SYSTEM.ordinal to "跟随系统",
    AppThemeMode.LIGHT.ordinal to "浅色",
    AppThemeMode.DARK.ordinal to "深色",
)

internal val FontSourceChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        AppFontSource.SYSTEM.ordinal to stringResource(AppFontSource.SYSTEM.settingsLabelRes),
        AppFontSource.IMPORTED.ordinal to "导入字体…",
    )

internal val MiniPlayerLyricsModeChoices = listOf(
    0 to "关闭",
    1 to "整行",
    2 to "逐字",
)

internal val InfoRowLyricsModeChoices = listOf(
    0 to "关闭",
    1 to "整行",
    2 to "逐字",
)

internal val LyricsLanguageDisplayChoices = listOf(
    0 to "全部",
    1 to "仅原文",
    2 to "仅译文",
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

internal val ReplayGainChoices = listOf(
    ReplayGainMode.OFF.ordinal to "关闭",
    ReplayGainMode.TRACK.ordinal to "按曲目",
    ReplayGainMode.ALBUM.ordinal to "按专辑",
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

internal val ExternalLyricsBilingualDisplayChoices = listOf(
    LyricsBilingualDisplayMode.ORIGINAL.ordinal to "\u4EC5\u539F\u6587",
    LyricsBilingualDisplayMode.TRANSLATION.ordinal to "\u4EC5\u8BD1\u6587",
    LyricsBilingualDisplayMode.ALL.ordinal to "\u5168\u6587",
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

internal val ExternalLyricsColorCountChoices = listOf(
    2 to "2 色",
    3 to "3 色",
    4 to "4 色",
)

internal val ExternalLyricsGradientAngleChoices = listOf(
    0 to "0°（左→右）",
    45 to "45°",
    90 to "90°（上→下）",
    135 to "135°",
    180 to "180°（右→左）",
    225 to "225°",
    270 to "270°（下→上）",
    315 to "315°",
    360 to "360°",
)

internal val LyricsPriorityChoices = listOf(
    listOf(LyricsSlot.EXTERNAL_TTML, LyricsSlot.EXTERNAL_LRC, LyricsSlot.EMBEDDED) to
        "外部 TTML → 外部 LRC → 内嵌",
    listOf(LyricsSlot.EXTERNAL_TTML, LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_LRC) to
        "外部 TTML → 内嵌 → 外部 LRC",
    listOf(LyricsSlot.EXTERNAL_LRC, LyricsSlot.EXTERNAL_TTML, LyricsSlot.EMBEDDED) to
        "外部 LRC → 外部 TTML → 内嵌",
    listOf(LyricsSlot.EXTERNAL_LRC, LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_TTML) to
        "外部 LRC → 内嵌 → 外部 TTML",
    listOf(LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_TTML, LyricsSlot.EXTERNAL_LRC) to
        "内嵌 → 外部 TTML → 外部 LRC",
    listOf(LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_LRC, LyricsSlot.EXTERNAL_TTML) to
        "内嵌 → 外部 LRC → 外部 TTML",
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
    val title: String,
    val subtitle: String,
) {
    APPEARANCE(
        title = "外观",
        subtitle = "主题、强调色、云母背景、壁纸、状态栏、迷你播放",
    ),
    PLAYBACK(
        title = "播放页",
        subtitle = "封面、背景、播放页主题、信息行",
    ),
    LYRICS(
        title = "歌词",
        subtitle = "歌词主题、显示、经典列表、字体、歌词输出",
    ),
    LIBRARY(
        title = "曲库与扫描",
        subtitle = "曲库文件夹、重新扫描、过滤与扫描行为",
    ),
    AUDIO(
        title = "音频与设备",
        subtitle = "ReplayGain、响度扫描、声道平衡、音频焦点、USB 独占输出",
    ),
    DIAGNOSTICS(
        title = "诊断与系统",
        subtitle = "元数据调试、空间音频、系统权限",
    ),
}
