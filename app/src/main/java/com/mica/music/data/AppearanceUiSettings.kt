package com.mica.music.data

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mica.music.R
import com.mica.music.data.preferences.AppearancePreferences
import com.mica.music.data.preferences.FontPreferences
import com.mica.music.data.preferences.LibraryBrowseSettings

/**
 * Domain-scoped UI state holder for shell appearance, theme, wallpaper transactions,
 * sidebar Chrome, and typography selections.
 */
class AppearanceUiSettings(context: Context) {
    private val appContext = context.applicationContext

    var themeMode by mutableStateOf(AppearancePreferences.themeMode(appContext))
        private set

    var statusBarVisibilityMode by mutableStateOf(
        AppearancePreferences.statusBarVisibilityMode(appContext),
    )
        private set

    var accentColor by mutableStateOf(AppearancePreferences.appAccentColor(appContext))
        private set

    var customAccentColorArgb by mutableIntStateOf(AppearancePreferences.customAccentColorArgb(appContext))
        private set

    var micaBackgroundPreset by mutableStateOf(AppearancePreferences.micaBackgroundPreset(appContext))
        private set

    var customMicaStartArgb by mutableIntStateOf(AppearancePreferences.customMicaStartArgb(appContext))
        private set

    var customMicaEndArgb by mutableIntStateOf(AppearancePreferences.customMicaEndArgb(appContext))
        private set

    var customMicaSingleColor by mutableStateOf(AppearancePreferences.customMicaSingleColor(appContext))
        private set

    var customWallpaperPath by mutableStateOf(loadValidCustomWallpaperPath())
        private set

    var customWallpaperOverlayPercent by mutableIntStateOf(
        AppearancePreferences.customWallpaperOverlayPercent(appContext),
    )
        private set

    var customWallpaperBlurDp by mutableIntStateOf(
        AppearancePreferences.customWallpaperBlurDp(appContext),
    )
        private set

    var customWallpaperCrop by mutableStateOf(AppearancePreferences.customWallpaperCrop(appContext))
        private set

    var pendingCustomWallpaperPath by mutableStateOf<String?>(null)
        private set

    private var pendingCustomWallpaper: AppWallpaperStore.PreparedWallpaper? = null

    private val wallpaperStore by lazy {
        AppWallpaperStore(
            directory = AppWallpaperImporter.wallpaperDirectory(appContext),
            publishPath = { path -> publishCustomWallpaperPath(path, CustomWallpaperCrop.Default) },
        )
    }

    var playlistSidebarStyle by mutableStateOf(
        AppearancePreferences.playlistSidebarStyle(appContext),
    )
        private set

    var remoteLibrarySidebarEnabled by mutableStateOf(
        LibraryBrowseSettings.remoteLibrarySidebarEnabled(appContext),
    )
        private set

    var globalFont by mutableStateOf(FontPreferences.globalFont(appContext))
        private set

    var lyricFont by mutableStateOf(FontPreferences.lyricFont(appContext))
        private set

    fun updateThemeMode(mode: AppThemeMode) {
        themeMode = mode
        AppearancePreferences.setThemeMode(appContext, mode)
    }

    fun updateStatusBarVisibilityMode(mode: StatusBarVisibilityMode) {
        statusBarVisibilityMode = mode
        AppearancePreferences.setStatusBarVisibilityMode(appContext, mode)
    }

    fun updateAccentColor(accent: AppAccentColor) {
        accentColor = accent
        AppearancePreferences.setAppAccentColor(appContext, accent)
    }

    fun updateCustomAccentColorArgb(colorArgb: Int) {
        customAccentColorArgb = colorArgb
        AppearancePreferences.setCustomAccentColorArgb(appContext, colorArgb)
        updateAccentColor(AppAccentColor.CUSTOM)
    }

    fun updateMicaBackgroundPreset(preset: MicaPreset) {
        micaBackgroundPreset = preset
        AppearancePreferences.setMicaBackgroundPreset(appContext, preset)
    }

    fun updateCustomMicaBackground(startArgb: Int, endArgb: Int, singleColor: Boolean) {
        customMicaStartArgb = startArgb
        customMicaEndArgb = endArgb
        customMicaSingleColor = singleColor
        AppearancePreferences.setCustomMicaStartArgb(appContext, startArgb)
        AppearancePreferences.setCustomMicaEndArgb(appContext, endArgb)
        AppearancePreferences.setCustomMicaSingleColor(appContext, singleColor)
        updateMicaBackgroundPreset(MicaPreset.CUSTOM)
    }

    suspend fun prepareCustomWallpaper(uri: Uri): AppWallpaperImporter.ImportResult {
        pendingCustomWallpaper?.let { wallpaperStore.discard(it) }
        pendingCustomWallpaper = null
        pendingCustomWallpaperPath = null
        val outcome = wallpaperStore.prepare { candidate ->
            AppWallpaperImporter.writeCandidate(appContext, uri, candidate)
        }
        return when (outcome.result) {
            AppWallpaperStore.ReplaceResult.PREPARED -> {
                val prepared = requireNotNull(outcome.wallpaper)
                pendingCustomWallpaper = prepared
                pendingCustomWallpaperPath = prepared.previewPath
                AppWallpaperImporter.ImportResult(true, "")
            }
            AppWallpaperStore.ReplaceResult.SUPERSEDED -> {
                AppWallpaperImporter.ImportResult(false, "")
            }
            AppWallpaperStore.ReplaceResult.PREPARE_FAILED -> {
                AppWallpaperImporter.ImportResult(
                    false,
                    appContext.getString(R.string.wallpaper_error_read_save),
                )
            }
            AppWallpaperStore.ReplaceResult.COMMIT_FAILED -> {
                AppWallpaperImporter.ImportResult(
                    false,
                    appContext.getString(R.string.wallpaper_error_commit),
                )
            }
            AppWallpaperStore.ReplaceResult.APPLIED -> {
                error("prepare must not return APPLIED")
            }
        }
    }

    suspend fun applyPendingCustomWallpaper(
        crop: CustomWallpaperCrop,
        expectedPath: String? = pendingCustomWallpaperPath,
    ): Boolean {
        val prepared = pendingCustomWallpaper ?: return false
        if (prepared.previewPath != expectedPath) return false
        val normalizedCrop = crop.clamped()
        val result = wallpaperStore.commit(prepared) { path ->
            publishCustomWallpaperPath(path, normalizedCrop)
        }
        if (pendingCustomWallpaper === prepared) {
            pendingCustomWallpaper = null
            pendingCustomWallpaperPath = null
        }
        return result == AppWallpaperStore.ReplaceResult.APPLIED
    }

    suspend fun cancelPendingCustomWallpaper(expectedPath: String? = pendingCustomWallpaperPath) {
        val prepared = pendingCustomWallpaper ?: return
        if (prepared.previewPath != expectedPath) return
        pendingCustomWallpaper = null
        pendingCustomWallpaperPath = null
        wallpaperStore.discard(prepared)
    }

    suspend fun clearCustomWallpaper() {
        pendingCustomWallpaper = null
        pendingCustomWallpaperPath = null
        wallpaperStore.clear()
    }

    private fun publishCustomWallpaperPath(path: String?, crop: CustomWallpaperCrop) {
        customWallpaperCrop = crop.clamped()
        AppearancePreferences.setCustomWallpaperCrop(appContext, customWallpaperCrop)
        customWallpaperPath = path
        AppearancePreferences.setCustomWallpaperPath(appContext, path)
    }

    private fun loadValidCustomWallpaperPath(): String? {
        val storedPath = AppearancePreferences.customWallpaperPath(appContext)
        val validPath = AppWallpaperImporter.validStoredPath(storedPath)
        if (storedPath != null && validPath == null) {
            AppearancePreferences.setCustomWallpaperPath(appContext, null)
        }
        return validPath
    }

    fun updateCustomWallpaperOverlayPercent(percent: Int) {
        customWallpaperOverlayPercent = percent.coerceIn(
            MIN_CUSTOM_WALLPAPER_OVERLAY_PERCENT,
            MAX_CUSTOM_WALLPAPER_OVERLAY_PERCENT,
        )
        AppearancePreferences.setCustomWallpaperOverlayPercent(appContext, customWallpaperOverlayPercent)
    }

    fun updateCustomWallpaperBlurDp(blurDp: Int) {
        customWallpaperBlurDp = blurDp.coerceIn(MIN_CUSTOM_WALLPAPER_BLUR_DP, MAX_CUSTOM_WALLPAPER_BLUR_DP)
        AppearancePreferences.setCustomWallpaperBlurDp(appContext, customWallpaperBlurDp)
    }

    fun updateCustomWallpaperCrop(crop: CustomWallpaperCrop) {
        customWallpaperCrop = crop.clamped()
        AppearancePreferences.setCustomWallpaperCrop(appContext, customWallpaperCrop)
    }

    fun updatePlaylistSidebarStyle(style: PlaylistSidebarStyle) {
        playlistSidebarStyle = style
        AppearancePreferences.setPlaylistSidebarStyle(appContext, style)
    }

    fun updateRemoteLibrarySidebarEnabled(enabled: Boolean) {
        remoteLibrarySidebarEnabled = enabled
        LibraryBrowseSettings.setRemoteLibrarySidebarEnabled(appContext, enabled)
    }

    fun updateGlobalFont(selection: AppFontSelection) {
        globalFont = selection
        FontPreferences.setGlobalFont(appContext, selection)
    }

    fun updateLyricFont(selection: AppFontSelection) {
        lyricFont = selection
        FontPreferences.setLyricFont(appContext, selection)
    }

    @Composable
    fun isDarkTheme(): Boolean = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
}
