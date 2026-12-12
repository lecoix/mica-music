package com.mica.music.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mica.music.data.preferences.PlaybackUiPreferences
import com.mica.music.data.scanner.VideoCoverPosterPrefetcher

/**
 * Domain-scoped UI state holder for Now Playing surface chrome, cover renderers,
 * MiniPlayer behavior, spectrum, and track metadata badges.
 */
class PlayerSurfaceUiSettings(context: Context) {
    private val appContext = context.applicationContext

    var playerLowerBackground by mutableStateOf(PlaybackUiPreferences.playerLowerBackground(appContext))
        private set

    var coverEdgeProgress by mutableStateOf(PlaybackUiPreferences.coverEdgeProgress(appContext))
        private set

    var keepScreenOnWhenPlaying by mutableStateOf(PlaybackUiPreferences.keepScreenOnWhenPlaying(appContext))
        private set

    var playerImmersiveLower by mutableStateOf(PlaybackUiPreferences.playerImmersiveLower(appContext))
        private set

    var photoStackImmersiveLyricsEnabled by mutableStateOf(
        PlaybackUiPreferences.photoStackImmersiveLyricsEnabled(appContext),
    )
        private set

    var compactLyricsLineMode by mutableStateOf(PlaybackUiPreferences.compactLyricsLineMode(appContext))
        private set

    var stripSongTitleParentheses by mutableStateOf(PlaybackUiPreferences.stripSongTitleParentheses(appContext))
        private set

    var miniPlayerStyle by mutableStateOf(PlaybackUiPreferences.miniPlayerStyle(appContext))
        private set

    var miniPlayerLyricsEnabled by mutableStateOf(PlaybackUiPreferences.miniPlayerLyricsEnabled(appContext))
        private set

    var miniPlayerWordLyricsEnabled by mutableStateOf(PlaybackUiPreferences.miniPlayerWordLyricsEnabled(appContext))
        private set

    var miniPlayerSwipeEnabled by mutableStateOf(PlaybackUiPreferences.miniPlayerSwipeEnabled(appContext))
        private set

    var miniPlayerLeftSwipeAction by mutableStateOf(PlaybackUiPreferences.miniPlayerLeftSwipeAction(appContext))
        private set

    var miniPlayerRightSwipeAction by mutableStateOf(PlaybackUiPreferences.miniPlayerRightSwipeAction(appContext))
        private set

    var coverDisplayMode by mutableStateOf(PlaybackUiPreferences.coverDisplayMode(appContext))
        private set

    var playerCoverFlowMode by mutableStateOf(PlaybackUiPreferences.playerCoverFlowMode(appContext))
        private set

    var videoAlbumCoverEnabled by mutableStateOf(PlaybackUiPreferences.videoAlbumCoverEnabled(appContext))
        private set

    var musicVideoEnabled by mutableStateOf(PlaybackUiPreferences.musicVideoEnabled(appContext))
        private set

    var customPlayerLowerLayout by mutableStateOf(PlaybackUiPreferences.customPlayerLowerLayout(appContext))
        private set

    var particleCoverTuning by mutableStateOf(PlaybackUiPreferences.particleCoverTuning(appContext))
        private set

    var spectrumEnabled by mutableStateOf(PlaybackUiPreferences.spectrumEnabled(appContext))
        private set

    var audioFocusEnabled by mutableStateOf(PlaybackUiPreferences.audioFocusEnabled(appContext))
        private set

    var autoPlayOnLaunch by mutableStateOf(PlaybackUiPreferences.autoPlayOnLaunch(appContext))
        private set

    var songListInfoVisibility by mutableStateOf(PlaybackUiPreferences.songListInfoVisibility(appContext))
        private set

    var browseListInfoVisibility by mutableStateOf(PlaybackUiPreferences.browseListInfoVisibility(appContext))
        private set

    var playerInfoVisibility by mutableStateOf(PlaybackUiPreferences.playerInfoVisibility(appContext))
        private set

    var hiResBadgeStyle by mutableStateOf(PlaybackUiPreferences.hiResBadgeStyle(appContext))
        private set

    var hiResBadgeCustomImagePath by mutableStateOf(PlaybackUiPreferences.hiResBadgeCustomImagePath(appContext))
        private set

    val hiResBadgeAppearance: HiResBadgeAppearance
        get() = HiResBadgeAppearance(
            style = hiResBadgeStyle,
            customImagePath = hiResBadgeCustomImagePath,
        )

    fun updatePlayerLowerBackground(mode: PlayerLowerBackgroundMode) {
        playerLowerBackground = mode
        PlaybackUiPreferences.setPlayerLowerBackground(appContext, mode)
    }

    fun updateCoverEdgeProgress(enabled: Boolean) {
        coverEdgeProgress = enabled
        PlaybackUiPreferences.setCoverEdgeProgress(appContext, enabled)
    }

    fun updateKeepScreenOnWhenPlaying(enabled: Boolean) {
        keepScreenOnWhenPlaying = enabled
        PlaybackUiPreferences.setKeepScreenOnWhenPlaying(appContext, enabled)
    }

    fun updatePlayerImmersiveLower(enabled: Boolean) {
        playerImmersiveLower = enabled
        PlaybackUiPreferences.setPlayerImmersiveLower(appContext, enabled)
    }

    fun togglePlayerImmersiveLower() {
        updatePlayerImmersiveLower(!playerImmersiveLower)
    }

    fun updatePhotoStackImmersiveLyricsEnabled(enabled: Boolean) {
        photoStackImmersiveLyricsEnabled = enabled
        PlaybackUiPreferences.setPhotoStackImmersiveLyricsEnabled(appContext, enabled)
    }

    fun updateCompactLyricsLineMode(mode: CompactLyricsLineMode) {
        compactLyricsLineMode = mode
        PlaybackUiPreferences.setCompactLyricsLineMode(appContext, mode)
    }

    fun updateStripSongTitleParentheses(enabled: Boolean) {
        stripSongTitleParentheses = enabled
        PlaybackUiPreferences.setStripSongTitleParentheses(appContext, enabled)
    }

    fun updateMiniPlayerStyle(style: MiniPlayerStyle) {
        miniPlayerStyle = style
        PlaybackUiPreferences.setMiniPlayerStyle(appContext, style)
    }

    fun updateMiniPlayerLyricsEnabled(enabled: Boolean) {
        miniPlayerLyricsEnabled = enabled
        PlaybackUiPreferences.setMiniPlayerLyricsEnabled(appContext, enabled)
    }

    fun updateMiniPlayerWordLyricsEnabled(enabled: Boolean) {
        miniPlayerWordLyricsEnabled = enabled
        PlaybackUiPreferences.setMiniPlayerWordLyricsEnabled(appContext, enabled)
    }

    fun updateMiniPlayerSwipeEnabled(enabled: Boolean) {
        miniPlayerSwipeEnabled = enabled
        PlaybackUiPreferences.setMiniPlayerSwipeEnabled(appContext, enabled)
    }

    fun updateMiniPlayerLeftSwipeAction(action: MiniPlayerSwipeAction) {
        miniPlayerLeftSwipeAction = action
        PlaybackUiPreferences.setMiniPlayerLeftSwipeAction(appContext, action)
    }

    fun updateMiniPlayerRightSwipeAction(action: MiniPlayerSwipeAction) {
        miniPlayerRightSwipeAction = action
        PlaybackUiPreferences.setMiniPlayerRightSwipeAction(appContext, action)
    }

    fun updateCoverDisplayMode(mode: CoverDisplayMode) {
        coverDisplayMode = mode
        PlaybackUiPreferences.setCoverDisplayMode(appContext, mode)
    }

    fun updatePlayerCoverFlowMode(mode: PlayerCoverFlowMode) {
        playerCoverFlowMode = mode
        PlaybackUiPreferences.setPlayerCoverFlowMode(appContext, mode)
    }

    fun updateVideoAlbumCoverEnabled(enabled: Boolean) {
        videoAlbumCoverEnabled = enabled
        PlaybackUiPreferences.setVideoAlbumCoverEnabled(appContext, enabled)
        if (!enabled) VideoCoverPosterPrefetcher.cancel()
    }

    fun updateMusicVideoEnabled(enabled: Boolean) {
        musicVideoEnabled = enabled
        PlaybackUiPreferences.setMusicVideoEnabled(appContext, enabled)
    }

    fun updateCustomPlayerLowerLayout(config: PlayerLowerLayoutConfig) {
        customPlayerLowerLayout = config.normalized()
        PlaybackUiPreferences.setCustomPlayerLowerLayout(appContext, customPlayerLowerLayout)
    }

    fun updateSpectrumEnabled(enabled: Boolean) {
        spectrumEnabled = enabled
        PlaybackUiPreferences.setSpectrumEnabled(appContext, enabled)
    }

    fun updateAudioFocusEnabled(enabled: Boolean) {
        audioFocusEnabled = enabled
        PlaybackUiPreferences.setAudioFocusEnabled(appContext, enabled)
    }

    fun updateAutoPlayOnLaunch(enabled: Boolean) {
        autoPlayOnLaunch = enabled
        PlaybackUiPreferences.setAutoPlayOnLaunch(appContext, enabled)
    }

    fun updateSongListInfoVisibility(visibility: SongListInfoVisibility) {
        songListInfoVisibility = visibility
        PlaybackUiPreferences.setSongListInfoVisibility(appContext, visibility)
    }

    fun updateBrowseListInfoVisibility(visibility: BrowseListInfoVisibility) {
        browseListInfoVisibility = visibility
        PlaybackUiPreferences.setBrowseListInfoVisibility(appContext, visibility)
    }

    fun updatePlayerInfoVisibility(visibility: PlayerInfoVisibility) {
        playerInfoVisibility = visibility
        PlaybackUiPreferences.setPlayerInfoVisibility(appContext, visibility)
    }

    fun updateHiResBadgeStyle(style: HiResBadgeStyle) {
        hiResBadgeStyle = style
        PlaybackUiPreferences.setHiResBadgeStyle(appContext, style)
    }

    fun updateHiResBadgeCustomImagePath(path: String?) {
        hiResBadgeCustomImagePath = path
        PlaybackUiPreferences.setHiResBadgeCustomImagePath(appContext, path)
    }

    fun useCoverEdgeProgressNow(): Boolean =
        coverEdgeProgress && playerLowerBackground.supportsStandardCoverEdgeProgress
}
