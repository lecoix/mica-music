package com.mica.music.data

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable

/**
 * 进程/界面级偏好门面，组合四个高内聚领域状态容器：
 * - [appearance]：主题、状态栏、强调色、云母背景、自定义壁纸事务、侧栏与全局字体
 * - [playerSurface]：播放页背景/沉浸/封面渲染模式、MiniPlayer、频谱、焦点与音质徽章
 * - [lyrics]：应用内歌词排版、双语/注音、信笺印章、槽位优先级与全局偏移
 * - [externalLyrics]：媒体通知栏、Lyricon、桌面悬浮窗与状态栏外部歌词样式
 *
 * 新组件应优先依赖具体领域子容器以缩小状态订阅面；现有调用点通过门面委托保持 100% 兼容，
 * 且每个属性读取的底层仍是各自独立的 Compose Snapshot State，不会引入额外重组。
 */
class AppUiSettings(context: Context) {
    private val appContext = context.applicationContext

    val appearance = AppearanceUiSettings(appContext)
    val playerSurface = PlayerSurfaceUiSettings(appContext)
    val lyrics = LyricsUiSettings(appContext)
    val externalLyrics = ExternalLyricsUiSettings(appContext)

    // --- Appearance domain ---
    val themeMode: AppThemeMode get() = appearance.themeMode
    val statusBarVisibilityMode: StatusBarVisibilityMode get() = appearance.statusBarVisibilityMode
    val accentColor: AppAccentColor get() = appearance.accentColor
    val customAccentColorArgb: Int get() = appearance.customAccentColorArgb
    val micaBackgroundPreset: MicaPreset get() = appearance.micaBackgroundPreset
    val customMicaStartArgb: Int get() = appearance.customMicaStartArgb
    val customMicaEndArgb: Int get() = appearance.customMicaEndArgb
    val customMicaSingleColor: Boolean get() = appearance.customMicaSingleColor
    val customWallpaperPath: String? get() = appearance.customWallpaperPath
    val customWallpaperOverlayPercent: Int get() = appearance.customWallpaperOverlayPercent
    val customWallpaperBlurDp: Int get() = appearance.customWallpaperBlurDp
    val customWallpaperCrop: CustomWallpaperCrop get() = appearance.customWallpaperCrop
    val pendingCustomWallpaperPath: String? get() = appearance.pendingCustomWallpaperPath
    val playlistSidebarStyle: PlaylistSidebarStyle get() = appearance.playlistSidebarStyle
    val remoteLibrarySidebarEnabled: Boolean get() = appearance.remoteLibrarySidebarEnabled
    val globalFont: AppFontSelection get() = appearance.globalFont
    val lyricFont: AppFontSelection get() = appearance.lyricFont

    fun updateThemeMode(mode: AppThemeMode) = appearance.updateThemeMode(mode)
    fun updateStatusBarVisibilityMode(mode: StatusBarVisibilityMode) =
        appearance.updateStatusBarVisibilityMode(mode)
    fun updateAccentColor(accent: AppAccentColor) = appearance.updateAccentColor(accent)
    fun updateCustomAccentColorArgb(colorArgb: Int) = appearance.updateCustomAccentColorArgb(colorArgb)
    fun updateMicaBackgroundPreset(preset: MicaPreset) = appearance.updateMicaBackgroundPreset(preset)
    fun updateCustomMicaBackground(startArgb: Int, endArgb: Int, singleColor: Boolean) =
        appearance.updateCustomMicaBackground(startArgb, endArgb, singleColor)
    suspend fun prepareCustomWallpaper(uri: Uri): AppWallpaperImporter.ImportResult =
        appearance.prepareCustomWallpaper(uri)
    suspend fun applyPendingCustomWallpaper(
        crop: CustomWallpaperCrop,
        expectedPath: String? = pendingCustomWallpaperPath,
    ): Boolean = appearance.applyPendingCustomWallpaper(crop, expectedPath)
    suspend fun cancelPendingCustomWallpaper(expectedPath: String? = pendingCustomWallpaperPath) =
        appearance.cancelPendingCustomWallpaper(expectedPath)
    suspend fun clearCustomWallpaper() = appearance.clearCustomWallpaper()
    fun updateCustomWallpaperOverlayPercent(percent: Int) =
        appearance.updateCustomWallpaperOverlayPercent(percent)
    fun updateCustomWallpaperBlurDp(blurDp: Int) = appearance.updateCustomWallpaperBlurDp(blurDp)
    fun updateCustomWallpaperCrop(crop: CustomWallpaperCrop) = appearance.updateCustomWallpaperCrop(crop)
    fun updatePlaylistSidebarStyle(style: PlaylistSidebarStyle) =
        appearance.updatePlaylistSidebarStyle(style)
    fun updateRemoteLibrarySidebarEnabled(enabled: Boolean) =
        appearance.updateRemoteLibrarySidebarEnabled(enabled)
    fun updateGlobalFont(selection: AppFontSelection) = appearance.updateGlobalFont(selection)
    fun updateLyricFont(selection: AppFontSelection) = appearance.updateLyricFont(selection)

    @Composable
    fun isDarkTheme(): Boolean = appearance.isDarkTheme()

    // --- Player surface domain ---
    val playerLowerBackground: PlayerLowerBackgroundMode get() = playerSurface.playerLowerBackground
    val coverEdgeProgress: Boolean get() = playerSurface.coverEdgeProgress
    val keepScreenOnWhenPlaying: Boolean get() = playerSurface.keepScreenOnWhenPlaying
    val playerImmersiveLower: Boolean get() = playerSurface.playerImmersiveLower
    val photoStackImmersiveLyricsEnabled: Boolean get() = playerSurface.photoStackImmersiveLyricsEnabled
    val compactLyricsLineMode: CompactLyricsLineMode get() = playerSurface.compactLyricsLineMode
    val stripSongTitleParentheses: Boolean get() = playerSurface.stripSongTitleParentheses
    val miniPlayerStyle: MiniPlayerStyle get() = playerSurface.miniPlayerStyle
    val miniPlayerLyricsEnabled: Boolean get() = playerSurface.miniPlayerLyricsEnabled
    val miniPlayerWordLyricsEnabled: Boolean get() = playerSurface.miniPlayerWordLyricsEnabled
    val miniPlayerSwipeEnabled: Boolean get() = playerSurface.miniPlayerSwipeEnabled
    val miniPlayerLeftSwipeAction: MiniPlayerSwipeAction get() = playerSurface.miniPlayerLeftSwipeAction
    val miniPlayerRightSwipeAction: MiniPlayerSwipeAction get() = playerSurface.miniPlayerRightSwipeAction
    val coverDisplayMode: CoverDisplayMode get() = playerSurface.coverDisplayMode
    val playerCoverFlowMode: PlayerCoverFlowMode get() = playerSurface.playerCoverFlowMode
    val videoAlbumCoverEnabled: Boolean get() = playerSurface.videoAlbumCoverEnabled
    val musicVideoEnabled: Boolean get() = playerSurface.musicVideoEnabled
    val customPlayerLowerLayout: PlayerLowerLayoutConfig get() = playerSurface.customPlayerLowerLayout
    val particleCoverTuning: ParticleCoverTuning get() = playerSurface.particleCoverTuning
    val spectrumEnabled: Boolean get() = playerSurface.spectrumEnabled
    val audioFocusEnabled: Boolean get() = playerSurface.audioFocusEnabled
    val autoPlayOnLaunch: Boolean get() = playerSurface.autoPlayOnLaunch
    val songListInfoVisibility: SongListInfoVisibility get() = playerSurface.songListInfoVisibility
    val browseListInfoVisibility: BrowseListInfoVisibility get() = playerSurface.browseListInfoVisibility
    val playerInfoVisibility: PlayerInfoVisibility get() = playerSurface.playerInfoVisibility
    val hiResBadgeStyle: HiResBadgeStyle get() = playerSurface.hiResBadgeStyle
    val hiResBadgeCustomImagePath: String? get() = playerSurface.hiResBadgeCustomImagePath
    val hiResBadgeAppearance: HiResBadgeAppearance get() = playerSurface.hiResBadgeAppearance

    fun updatePlayerLowerBackground(mode: PlayerLowerBackgroundMode) =
        playerSurface.updatePlayerLowerBackground(mode)
    fun updateCoverEdgeProgress(enabled: Boolean) = playerSurface.updateCoverEdgeProgress(enabled)
    fun updateKeepScreenOnWhenPlaying(enabled: Boolean) =
        playerSurface.updateKeepScreenOnWhenPlaying(enabled)
    fun updatePlayerImmersiveLower(enabled: Boolean) = playerSurface.updatePlayerImmersiveLower(enabled)
    fun togglePlayerImmersiveLower() = playerSurface.togglePlayerImmersiveLower()
    fun updatePhotoStackImmersiveLyricsEnabled(enabled: Boolean) =
        playerSurface.updatePhotoStackImmersiveLyricsEnabled(enabled)
    fun updateCompactLyricsLineMode(mode: CompactLyricsLineMode) =
        playerSurface.updateCompactLyricsLineMode(mode)
    fun updateStripSongTitleParentheses(enabled: Boolean) =
        playerSurface.updateStripSongTitleParentheses(enabled)
    fun updateMiniPlayerStyle(style: MiniPlayerStyle) = playerSurface.updateMiniPlayerStyle(style)
    fun updateMiniPlayerLyricsEnabled(enabled: Boolean) =
        playerSurface.updateMiniPlayerLyricsEnabled(enabled)
    fun updateMiniPlayerWordLyricsEnabled(enabled: Boolean) =
        playerSurface.updateMiniPlayerWordLyricsEnabled(enabled)
    fun updateMiniPlayerSwipeEnabled(enabled: Boolean) =
        playerSurface.updateMiniPlayerSwipeEnabled(enabled)
    fun updateMiniPlayerLeftSwipeAction(action: MiniPlayerSwipeAction) =
        playerSurface.updateMiniPlayerLeftSwipeAction(action)
    fun updateMiniPlayerRightSwipeAction(action: MiniPlayerSwipeAction) =
        playerSurface.updateMiniPlayerRightSwipeAction(action)
    fun updateCoverDisplayMode(mode: CoverDisplayMode) = playerSurface.updateCoverDisplayMode(mode)
    fun updatePlayerCoverFlowMode(mode: PlayerCoverFlowMode) =
        playerSurface.updatePlayerCoverFlowMode(mode)
    fun updateVideoAlbumCoverEnabled(enabled: Boolean) =
        playerSurface.updateVideoAlbumCoverEnabled(enabled)
    fun updateMusicVideoEnabled(enabled: Boolean) = playerSurface.updateMusicVideoEnabled(enabled)
    fun updateCustomPlayerLowerLayout(config: PlayerLowerLayoutConfig) =
        playerSurface.updateCustomPlayerLowerLayout(config)
    fun updateSpectrumEnabled(enabled: Boolean) = playerSurface.updateSpectrumEnabled(enabled)
    fun updateAudioFocusEnabled(enabled: Boolean) = playerSurface.updateAudioFocusEnabled(enabled)
    fun updateAutoPlayOnLaunch(enabled: Boolean) = playerSurface.updateAutoPlayOnLaunch(enabled)
    fun updateSongListInfoVisibility(visibility: SongListInfoVisibility) =
        playerSurface.updateSongListInfoVisibility(visibility)
    fun updateBrowseListInfoVisibility(visibility: BrowseListInfoVisibility) =
        playerSurface.updateBrowseListInfoVisibility(visibility)
    fun updatePlayerInfoVisibility(visibility: PlayerInfoVisibility) =
        playerSurface.updatePlayerInfoVisibility(visibility)
    fun updateHiResBadgeStyle(style: HiResBadgeStyle) = playerSurface.updateHiResBadgeStyle(style)
    fun updateHiResBadgeCustomImagePath(path: String?) =
        playerSurface.updateHiResBadgeCustomImagePath(path)
    fun useCoverEdgeProgressNow(): Boolean = playerSurface.useCoverEdgeProgressNow()

    // --- In-app lyrics domain ---
    val lyricSplitEnabled: Boolean get() = lyrics.lyricSplitEnabled
    val lyricReadingEnabled: Boolean get() = lyrics.lyricReadingEnabled
    val hideLyricsMetadataEnabled: Boolean get() = lyrics.hideLyricsMetadataEnabled
    val lyricsBilingualDisplayMode: LyricsBilingualDisplayMode get() = lyrics.lyricsBilingualDisplayMode
    val lyricLineFillEnabled: Boolean get() = lyrics.lyricLineFillEnabled
    val playerPageTextColorMode: PlaybackContentColorMode get() = lyrics.playerPageTextColorMode
    val lyricsPageTextColorMode: PlaybackContentColorMode get() = lyrics.lyricsPageTextColorMode
    val lyricsPageAlignment: LyricsPageAlignment get() = lyrics.lyricsPageAlignment
    val lyricsPageTheme: LyricsPageTheme get() = lyrics.lyricsPageTheme
    val letterSealCustomImagePath: String? get() = lyrics.letterSealCustomImagePath
    val letterSealSizeDp: Int get() = lyrics.letterSealSizeDp
    val letterSealOpacityPercent: Int get() = lyrics.letterSealOpacityPercent
    val letterSealRotationDegrees: Int get() = lyrics.letterSealRotationDegrees
    val lyricsWordAnimationPreset: LyricsWordAnimationPreset get() = lyrics.lyricsWordAnimationPreset
    val lyricsPageFontSizeSp: Int get() = lyrics.lyricsPageFontSizeSp
    val lyricsPageTranslationFontSizeSp: Int get() = lyrics.lyricsPageTranslationFontSizeSp
    val lyricsPageLineSpacingDp: Int get() = lyrics.lyricsPageLineSpacingDp
    val lyricsCurrentLinePositionPercent: Int get() = lyrics.lyricsCurrentLinePositionPercent
    val lyricsPageImmersive: Boolean get() = lyrics.lyricsPageImmersive
    val infoRowLyricsEnabled: Boolean get() = lyrics.infoRowLyricsEnabled
    val infoRowWordLyricsEnabled: Boolean get() = lyrics.infoRowWordLyricsEnabled
    val lyricsSlotPriority: List<LyricsSlot> get() = lyrics.lyricsSlotPriority
    val globalLyricsOffsetMs: Int get() = lyrics.globalLyricsOffsetMs

    fun updateLyricSplitEnabled(enabled: Boolean) = lyrics.updateLyricSplitEnabled(enabled)
    fun updateLyricReadingEnabled(enabled: Boolean) = lyrics.updateLyricReadingEnabled(enabled)
    fun updateHideLyricsMetadataEnabled(enabled: Boolean) = lyrics.updateHideLyricsMetadataEnabled(enabled)
    fun updateLyricsBilingualDisplayMode(mode: LyricsBilingualDisplayMode) =
        lyrics.updateLyricsBilingualDisplayMode(mode)
    fun updateLyricLineFillEnabled(enabled: Boolean) = lyrics.updateLyricLineFillEnabled(enabled)
    fun updatePlayerPageTextColorMode(mode: PlaybackContentColorMode) =
        lyrics.updatePlayerPageTextColorMode(mode)
    fun updateLyricsPageTextColorMode(mode: PlaybackContentColorMode) =
        lyrics.updateLyricsPageTextColorMode(mode)
    fun updateLyricsPageAlignment(alignment: LyricsPageAlignment) =
        lyrics.updateLyricsPageAlignment(alignment)
    fun updateLyricsPageTheme(theme: LyricsPageTheme) = lyrics.updateLyricsPageTheme(theme)
    fun updateLetterSealCustomImagePath(path: String?) = lyrics.updateLetterSealCustomImagePath(path)
    fun updateLetterSealSizeDp(sizeDp: Int) = lyrics.updateLetterSealSizeDp(sizeDp)
    fun updateLetterSealOpacityPercent(opacityPercent: Int) =
        lyrics.updateLetterSealOpacityPercent(opacityPercent)
    fun updateLetterSealRotationDegrees(rotationDegrees: Int) =
        lyrics.updateLetterSealRotationDegrees(rotationDegrees)
    fun updateLyricsWordAnimationPreset(preset: LyricsWordAnimationPreset) =
        lyrics.updateLyricsWordAnimationPreset(preset)
    fun updateLyricsPageFontSizeSp(fontSizeSp: Int) = lyrics.updateLyricsPageFontSizeSp(fontSizeSp)
    fun updateLyricsPageTranslationFontSizeSp(fontSizeSp: Int) =
        lyrics.updateLyricsPageTranslationFontSizeSp(fontSizeSp)
    fun updateLyricsPageLineSpacingDp(spacingDp: Int) = lyrics.updateLyricsPageLineSpacingDp(spacingDp)
    fun updateLyricsCurrentLinePositionPercent(percent: Int) =
        lyrics.updateLyricsCurrentLinePositionPercent(percent)
    fun updateLyricsPageImmersive(enabled: Boolean) = lyrics.updateLyricsPageImmersive(enabled)
    fun toggleLyricsPageImmersive() = lyrics.toggleLyricsPageImmersive()
    fun updateInfoRowLyricsEnabled(enabled: Boolean) = lyrics.updateInfoRowLyricsEnabled(enabled)
    fun updateInfoRowWordLyricsEnabled(enabled: Boolean) = lyrics.updateInfoRowWordLyricsEnabled(enabled)
    fun updateLyricsSlotPriority(priority: List<LyricsSlot>) = lyrics.updateLyricsSlotPriority(priority)
    fun updateGlobalLyricsOffsetMs(offsetMs: Int) = lyrics.updateGlobalLyricsOffsetMs(offsetMs)

    // --- External / notification / Lyricon / overlay lyrics domain ---
    val notificationLyricsEnabled: Boolean get() = externalLyrics.notificationLyricsEnabled
    val lyriconLyricsEnabled: Boolean get() = externalLyrics.lyriconLyricsEnabled
    val desktopLyricsEnabled: Boolean get() = externalLyrics.desktopLyricsEnabled
    val externalLyricsMode: ExternalLyricsMode get() = externalLyrics.externalLyricsMode
    val desktopLyricsOriginalFontSizeSp: Int get() = externalLyrics.desktopLyricsOriginalFontSizeSp
    val desktopLyricsTranslationFontSizeSp: Int get() = externalLyrics.desktopLyricsTranslationFontSizeSp
    val desktopLyricsBilingualDisplayMode: LyricsBilingualDisplayMode
        get() = externalLyrics.desktopLyricsBilingualDisplayMode
    val desktopLyricsWordByWordEnabled: Boolean get() = externalLyrics.desktopLyricsWordByWordEnabled
    val desktopLyricsWidthPercent: Int get() = externalLyrics.desktopLyricsWidthPercent
    val statusBarLyricsEnabled: Boolean get() = externalLyrics.statusBarLyricsEnabled
    val statusBarLyricsTopOffsetDp: Int get() = externalLyrics.statusBarLyricsTopOffsetDp
    val statusBarLyricsHorizontalOffsetDp: Int get() = externalLyrics.statusBarLyricsHorizontalOffsetDp
    val statusBarLyricsOriginalFontSizeSp: Int get() = externalLyrics.statusBarLyricsOriginalFontSizeSp
    val statusBarLyricsTranslationFontSizeSp: Int get() = externalLyrics.statusBarLyricsTranslationFontSizeSp
    val statusBarLyricsSplitEnabled: Boolean get() = externalLyrics.statusBarLyricsSplitEnabled
    val statusBarLyricsBilingualDisplayMode: LyricsBilingualDisplayMode
        get() = externalLyrics.statusBarLyricsBilingualDisplayMode
    val statusBarLyricsWordByWordEnabled: Boolean get() = externalLyrics.statusBarLyricsWordByWordEnabled
    val statusBarLyricsTextAlignment: LyricsPageAlignment get() = externalLyrics.statusBarLyricsTextAlignment
    val statusBarLyricsWidthPercent: Int get() = externalLyrics.statusBarLyricsWidthPercent
    val externalLyricsVisibilityMode: ExternalLyricsVisibilityMode
        get() = externalLyrics.externalLyricsVisibilityMode
    val externalLyricsColorMode: ExternalLyricsColorMode get() = externalLyrics.externalLyricsColorMode
    val externalLyricsColorCount: Int get() = externalLyrics.externalLyricsColorCount
    val externalLyricsGradientAngleDegrees: Int get() = externalLyrics.externalLyricsGradientAngleDegrees
    val externalLyricsColors: List<Int> get() = externalLyrics.externalLyricsColors
    val externalLyricsUnfilledColorArgb: Int? get() = externalLyrics.externalLyricsUnfilledColorArgb
    val externalLyricsUnfilledOpacityPercent: Int get() = externalLyrics.externalLyricsUnfilledOpacityPercent
    val externalLyricsOpacityPercent: Int get() = externalLyrics.externalLyricsOpacityPercent
    val externalLyricsShadowStrengthPercent: Int get() = externalLyrics.externalLyricsShadowStrengthPercent
    val externalLyricsGlowStrengthPercent: Int get() = externalLyrics.externalLyricsGlowStrengthPercent

    fun updateNotificationLyricsEnabled(enabled: Boolean) =
        externalLyrics.updateNotificationLyricsEnabled(enabled)
    fun updateLyriconLyricsEnabled(enabled: Boolean) = externalLyrics.updateLyriconLyricsEnabled(enabled)
    fun updateDesktopLyricsEnabled(enabled: Boolean) = externalLyrics.updateDesktopLyricsEnabled(enabled)
    fun updateExternalLyricsMode(mode: ExternalLyricsMode) = externalLyrics.updateExternalLyricsMode(mode)
    fun updateDesktopLyricsOriginalFontSizeSp(fontSizeSp: Int) =
        externalLyrics.updateDesktopLyricsOriginalFontSizeSp(fontSizeSp)
    fun updateDesktopLyricsTranslationFontSizeSp(fontSizeSp: Int) =
        externalLyrics.updateDesktopLyricsTranslationFontSizeSp(fontSizeSp)
    fun updateDesktopLyricsBilingualDisplayMode(mode: LyricsBilingualDisplayMode) =
        externalLyrics.updateDesktopLyricsBilingualDisplayMode(mode)
    fun updateDesktopLyricsWordByWordEnabled(enabled: Boolean) =
        externalLyrics.updateDesktopLyricsWordByWordEnabled(enabled)
    fun updateDesktopLyricsWidthPercent(percent: Int) =
        externalLyrics.updateDesktopLyricsWidthPercent(percent)
    fun updateStatusBarLyricsEnabled(enabled: Boolean) =
        externalLyrics.updateStatusBarLyricsEnabled(enabled)
    fun updateStatusBarLyricsTopOffsetDp(offsetDp: Int) =
        externalLyrics.updateStatusBarLyricsTopOffsetDp(offsetDp)
    fun updateStatusBarLyricsHorizontalOffsetDp(offsetDp: Int) =
        externalLyrics.updateStatusBarLyricsHorizontalOffsetDp(offsetDp)
    fun updateStatusBarLyricsOriginalFontSizeSp(fontSizeSp: Int) =
        externalLyrics.updateStatusBarLyricsOriginalFontSizeSp(fontSizeSp)
    fun updateStatusBarLyricsTranslationFontSizeSp(fontSizeSp: Int) =
        externalLyrics.updateStatusBarLyricsTranslationFontSizeSp(fontSizeSp)
    fun updateStatusBarLyricsSplitEnabled(enabled: Boolean) =
        externalLyrics.updateStatusBarLyricsSplitEnabled(enabled)
    fun updateStatusBarLyricsBilingualDisplayMode(mode: LyricsBilingualDisplayMode) =
        externalLyrics.updateStatusBarLyricsBilingualDisplayMode(mode)
    fun updateStatusBarLyricsWordByWordEnabled(enabled: Boolean) =
        externalLyrics.updateStatusBarLyricsWordByWordEnabled(enabled)
    fun updateStatusBarLyricsTextAlignment(alignment: LyricsPageAlignment) =
        externalLyrics.updateStatusBarLyricsTextAlignment(alignment)
    fun updateStatusBarLyricsWidthPercent(percent: Int) =
        externalLyrics.updateStatusBarLyricsWidthPercent(percent)
    fun updateExternalLyricsVisibilityMode(mode: ExternalLyricsVisibilityMode) =
        externalLyrics.updateExternalLyricsVisibilityMode(mode)
    fun updateExternalLyricsColorMode(mode: ExternalLyricsColorMode) =
        externalLyrics.updateExternalLyricsColorMode(mode)
    fun updateExternalLyricsColorCount(count: Int) =
        externalLyrics.updateExternalLyricsColorCount(count)
    fun updateExternalLyricsGradientAngleDegrees(angleDegrees: Int) =
        externalLyrics.updateExternalLyricsGradientAngleDegrees(angleDegrees)
    fun updateExternalLyricsColors(colors: List<Int>) =
        externalLyrics.updateExternalLyricsColors(colors)
    fun updateExternalLyricsOpacityPercent(percent: Int) =
        externalLyrics.updateExternalLyricsOpacityPercent(percent)
    fun updateExternalLyricsUnfilledColorArgb(colorArgb: Int?) =
        externalLyrics.updateExternalLyricsUnfilledColorArgb(colorArgb)
    fun updateExternalLyricsUnfilledColorAndOpacity(colorArgb: Int, opacityPercent: Int) =
        externalLyrics.updateExternalLyricsUnfilledColorAndOpacity(colorArgb, opacityPercent)
    fun updateExternalLyricsShadowStrengthPercent(percent: Int) =
        externalLyrics.updateExternalLyricsShadowStrengthPercent(percent)
    fun updateExternalLyricsGlowStrengthPercent(percent: Int) =
        externalLyrics.updateExternalLyricsGlowStrengthPercent(percent)
}
