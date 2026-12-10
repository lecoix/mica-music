package com.mica.music.data.preferences

import android.content.Context
import com.mica.music.data.AppAccentColor
import com.mica.music.data.AppShellTheme
import com.mica.music.data.AppThemeMode
import com.mica.music.data.SpatialAccentSource
import com.mica.music.data.SpatialCanvasMode
import com.mica.music.data.SpatialCoverFrameStyle
import com.mica.music.data.SpatialDockPolicy
import com.mica.music.data.CustomWallpaperCrop
import com.mica.music.data.CustomMicaBackground
import com.mica.music.data.DEFAULT_CUSTOM_WALLPAPER_BLUR_DP
import com.mica.music.data.DEFAULT_CUSTOM_WALLPAPER_OVERLAY_PERCENT
import com.mica.music.data.MAX_CUSTOM_WALLPAPER_BLUR_DP
import com.mica.music.data.MAX_CUSTOM_WALLPAPER_OVERLAY_PERCENT
import com.mica.music.data.MIN_CUSTOM_WALLPAPER_BLUR_DP
import com.mica.music.data.MIN_CUSTOM_WALLPAPER_OVERLAY_PERCENT
import com.mica.music.data.MicaPreset
import com.mica.music.data.PlaylistSidebarStyle
import com.mica.music.data.StatusBarVisibilityMode

/** 主题、状态栏、强调色与云母背景偏好。 */
object AppearancePreferences {
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_HIDE_STATUS_BAR = "hide_status_bar"
    private const val KEY_STATUS_BAR_VISIBILITY_MODE = "status_bar_visibility_mode"
    /** 更早版本的播放页沉浸 key；仅用于兼容迁移。 */
    private const val KEY_IMMERSIVE_PLAYER_STATUS_BAR = "immersive_player_status_bar"
    private const val KEY_APP_ACCENT_COLOR = "app_accent_color"
    private const val KEY_CUSTOM_ACCENT_COLOR = "custom_accent_color"
    private const val KEY_MICA_BACKGROUND_PRESET = "mica_background_preset"
    private const val KEY_CUSTOM_MICA_START = "custom_mica_start"
    private const val KEY_CUSTOM_MICA_END = "custom_mica_end"
    private const val KEY_CUSTOM_MICA_SINGLE_COLOR = "custom_mica_single_color"
    private const val KEY_CUSTOM_WALLPAPER_PATH = "custom_wallpaper_path"
    private const val KEY_CUSTOM_WALLPAPER_OVERLAY_PERCENT = "custom_wallpaper_overlay_percent"
    private const val KEY_CUSTOM_WALLPAPER_BLUR_DP = "custom_wallpaper_blur_dp"
    private const val KEY_CUSTOM_WALLPAPER_CROP_ZOOM = "custom_wallpaper_crop_zoom"
    private const val KEY_CUSTOM_WALLPAPER_CROP_OFFSET_X = "custom_wallpaper_crop_offset_x"
    private const val KEY_CUSTOM_WALLPAPER_CROP_OFFSET_Y = "custom_wallpaper_crop_offset_y"
    private const val KEY_PLAYLIST_SIDEBAR_STYLE = "playlist_sidebar_style"
    private const val KEY_APP_SHELL_THEME = "app_shell_theme"
    private const val KEY_SPATIAL_DOCK_POLICY = "spatial_dock_policy"
    private const val KEY_SPATIAL_ACCENT_SOURCE = "spatial_accent_source"
    private const val KEY_SPATIAL_CANVAS_MODE = "spatial_canvas_mode"
    private const val KEY_SPATIAL_COVER_FRAME_STYLE = "spatial_cover_frame_style"

    private const val DEFAULT_CUSTOM_ACCENT_COLOR_ARGB = 0xFF8B7AFF.toInt()
    private const val DEFAULT_CUSTOM_MICA_START_ARGB = CustomMicaBackground.DEFAULT_START_ARGB
    private const val DEFAULT_CUSTOM_MICA_END_ARGB = CustomMicaBackground.DEFAULT_END_ARGB

    fun themeMode(context: Context): AppThemeMode {
        val p = MicaSettingsStore.prefs(context)
        if (!p.contains(KEY_THEME_MODE)) return AppThemeMode.SYSTEM
        return AppThemeMode.fromStorage(p.getString(KEY_THEME_MODE, null))
    }

    fun setThemeMode(context: Context, mode: AppThemeMode) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_THEME_MODE, mode.storageValue)
            .apply()
    }

    /** 状态栏分页面显示策略；旧布尔值按原语义迁移为“关闭”或“全部隐藏”。 */
    fun statusBarVisibilityMode(context: Context): StatusBarVisibilityMode {
        val p = MicaSettingsStore.prefs(context)
        return when {
            p.contains(KEY_STATUS_BAR_VISIBILITY_MODE) ->
                StatusBarVisibilityMode.fromStorage(p.getString(KEY_STATUS_BAR_VISIBILITY_MODE, null))
            p.contains(KEY_HIDE_STATUS_BAR) -> if (p.getBoolean(KEY_HIDE_STATUS_BAR, false)) {
                StatusBarVisibilityMode.ALL
            } else {
                StatusBarVisibilityMode.OFF
            }
            p.contains(KEY_IMMERSIVE_PLAYER_STATUS_BAR) ->
                if (p.getBoolean(KEY_IMMERSIVE_PLAYER_STATUS_BAR, true)) {
                    StatusBarVisibilityMode.ALL
                } else {
                    StatusBarVisibilityMode.OFF
                }
            else -> StatusBarVisibilityMode.OFF
        }
    }

    fun setStatusBarVisibilityMode(context: Context, mode: StatusBarVisibilityMode) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_STATUS_BAR_VISIBILITY_MODE, mode.storageValue)
            .apply()
    }

    fun appAccentColor(context: Context): AppAccentColor =
        AppAccentColor.fromStorage(MicaSettingsStore.prefs(context).getString(KEY_APP_ACCENT_COLOR, null))

    fun setAppAccentColor(context: Context, accent: AppAccentColor) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_APP_ACCENT_COLOR, accent.storageValue)
            .apply()
    }

    fun customAccentColorArgb(context: Context): Int =
        MicaSettingsStore.prefs(context).getInt(KEY_CUSTOM_ACCENT_COLOR, DEFAULT_CUSTOM_ACCENT_COLOR_ARGB)

    fun setCustomAccentColorArgb(context: Context, colorArgb: Int) {
        MicaSettingsStore.prefs(context).edit()
            .putInt(KEY_CUSTOM_ACCENT_COLOR, colorArgb)
            .apply()
    }

    fun micaBackgroundPreset(context: Context): MicaPreset =
        MicaPreset.fromStorage(MicaSettingsStore.prefs(context).getString(KEY_MICA_BACKGROUND_PRESET, null))

    fun setMicaBackgroundPreset(context: Context, preset: MicaPreset) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_MICA_BACKGROUND_PRESET, preset.storageValue)
            .apply()
    }

    fun customMicaStartArgb(context: Context): Int =
        MicaSettingsStore.prefs(context).getInt(KEY_CUSTOM_MICA_START, DEFAULT_CUSTOM_MICA_START_ARGB)

    fun setCustomMicaStartArgb(context: Context, colorArgb: Int) {
        MicaSettingsStore.prefs(context).edit()
            .putInt(KEY_CUSTOM_MICA_START, colorArgb)
            .apply()
    }

    fun customMicaEndArgb(context: Context): Int =
        MicaSettingsStore.prefs(context).getInt(KEY_CUSTOM_MICA_END, DEFAULT_CUSTOM_MICA_END_ARGB)

    fun setCustomMicaEndArgb(context: Context, colorArgb: Int) {
        MicaSettingsStore.prefs(context).edit()
            .putInt(KEY_CUSTOM_MICA_END, colorArgb)
            .apply()
    }

    fun customMicaSingleColor(context: Context): Boolean =
        MicaSettingsStore.prefs(context).getBoolean(KEY_CUSTOM_MICA_SINGLE_COLOR, false)

    fun setCustomMicaSingleColor(context: Context, singleColor: Boolean) {
        MicaSettingsStore.prefs(context).edit()
            .putBoolean(KEY_CUSTOM_MICA_SINGLE_COLOR, singleColor)
            .apply()
    }

    fun customWallpaperPath(context: Context): String? =
        MicaSettingsStore.prefs(context)
            .getString(KEY_CUSTOM_WALLPAPER_PATH, null)
            ?.takeIf { it.isNotBlank() }

    fun setCustomWallpaperPath(context: Context, path: String?) {
        MicaSettingsStore.prefs(context).edit().apply {
            if (path.isNullOrBlank()) {
                remove(KEY_CUSTOM_WALLPAPER_PATH)
            } else {
                putString(KEY_CUSTOM_WALLPAPER_PATH, path)
            }
        }.apply()
    }

    fun customWallpaperOverlayPercent(context: Context): Int =
        MicaSettingsStore.prefs(context)
            .getInt(KEY_CUSTOM_WALLPAPER_OVERLAY_PERCENT, DEFAULT_CUSTOM_WALLPAPER_OVERLAY_PERCENT)
            .coerceIn(MIN_CUSTOM_WALLPAPER_OVERLAY_PERCENT, MAX_CUSTOM_WALLPAPER_OVERLAY_PERCENT)

    fun setCustomWallpaperOverlayPercent(context: Context, percent: Int) {
        MicaSettingsStore.prefs(context).edit()
            .putInt(
                KEY_CUSTOM_WALLPAPER_OVERLAY_PERCENT,
                percent.coerceIn(MIN_CUSTOM_WALLPAPER_OVERLAY_PERCENT, MAX_CUSTOM_WALLPAPER_OVERLAY_PERCENT),
            )
            .apply()
    }

    fun customWallpaperBlurDp(context: Context): Int =
        MicaSettingsStore.prefs(context)
            .getInt(KEY_CUSTOM_WALLPAPER_BLUR_DP, DEFAULT_CUSTOM_WALLPAPER_BLUR_DP)
            .coerceIn(MIN_CUSTOM_WALLPAPER_BLUR_DP, MAX_CUSTOM_WALLPAPER_BLUR_DP)

    fun setCustomWallpaperBlurDp(context: Context, blurDp: Int) {
        MicaSettingsStore.prefs(context).edit()
            .putInt(
                KEY_CUSTOM_WALLPAPER_BLUR_DP,
                blurDp.coerceIn(MIN_CUSTOM_WALLPAPER_BLUR_DP, MAX_CUSTOM_WALLPAPER_BLUR_DP),
            )
            .apply()
    }

    fun customWallpaperCrop(context: Context): CustomWallpaperCrop {
        val prefs = MicaSettingsStore.prefs(context)
        return CustomWallpaperCrop(
            zoom = prefs.getFloat(KEY_CUSTOM_WALLPAPER_CROP_ZOOM, CustomWallpaperCrop.MIN_ZOOM),
            offsetX = prefs.getFloat(KEY_CUSTOM_WALLPAPER_CROP_OFFSET_X, 0f),
            offsetY = prefs.getFloat(KEY_CUSTOM_WALLPAPER_CROP_OFFSET_Y, 0f),
        ).clamped()
    }

    fun setCustomWallpaperCrop(context: Context, crop: CustomWallpaperCrop) {
        val normalized = crop.clamped()
        MicaSettingsStore.prefs(context).edit()
            .putFloat(KEY_CUSTOM_WALLPAPER_CROP_ZOOM, normalized.zoom)
            .putFloat(KEY_CUSTOM_WALLPAPER_CROP_OFFSET_X, normalized.offsetX)
            .putFloat(KEY_CUSTOM_WALLPAPER_CROP_OFFSET_Y, normalized.offsetY)
            .apply()
    }

    fun playlistSidebarStyle(context: Context): PlaylistSidebarStyle =
        PlaylistSidebarStyle.fromStorage(
            MicaSettingsStore.prefs(context).getString(KEY_PLAYLIST_SIDEBAR_STYLE, null),
        )

    fun setPlaylistSidebarStyle(context: Context, style: PlaylistSidebarStyle) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_PLAYLIST_SIDEBAR_STYLE, style.storageValue)
            .apply()
    }

    fun appShellTheme(context: Context): AppShellTheme =
        AppShellTheme.fromStorage(
            MicaSettingsStore.prefs(context).getString(KEY_APP_SHELL_THEME, null),
        )

    fun setAppShellTheme(context: Context, theme: AppShellTheme) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_APP_SHELL_THEME, theme.storageValue)
            .apply()
    }

    fun spatialDockPolicy(context: Context): SpatialDockPolicy =
        SpatialDockPolicy.fromStorage(
            MicaSettingsStore.prefs(context).getString(KEY_SPATIAL_DOCK_POLICY, null),
        )

    fun setSpatialDockPolicy(context: Context, policy: SpatialDockPolicy) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_SPATIAL_DOCK_POLICY, policy.storageValue)
            .apply()
    }

    fun spatialAccentSource(context: Context): SpatialAccentSource =
        SpatialAccentSource.fromStorage(
            MicaSettingsStore.prefs(context).getString(KEY_SPATIAL_ACCENT_SOURCE, null),
        )

    fun setSpatialAccentSource(context: Context, source: SpatialAccentSource) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_SPATIAL_ACCENT_SOURCE, source.storageValue)
            .apply()
    }

    fun spatialCanvasMode(context: Context): SpatialCanvasMode =
        SpatialCanvasMode.fromStorage(
            MicaSettingsStore.prefs(context).getString(KEY_SPATIAL_CANVAS_MODE, null),
        )

    fun setSpatialCanvasMode(context: Context, mode: SpatialCanvasMode) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_SPATIAL_CANVAS_MODE, mode.storageValue)
            .apply()
    }

    fun spatialCoverFrameStyle(context: Context): SpatialCoverFrameStyle =
        SpatialCoverFrameStyle.fromStorage(
            MicaSettingsStore.prefs(context).getString(KEY_SPATIAL_COVER_FRAME_STYLE, null),
        )

    fun setSpatialCoverFrameStyle(context: Context, style: SpatialCoverFrameStyle) {
        MicaSettingsStore.prefs(context).edit()
            .putString(KEY_SPATIAL_COVER_FRAME_STYLE, style.storageValue)
            .apply()
    }
}
