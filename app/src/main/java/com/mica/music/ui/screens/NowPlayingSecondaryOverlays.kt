package com.mica.music.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.mica.music.data.LyricsRenderState
import com.mica.music.data.LyricsUiSettings
import com.mica.music.data.Song
import com.mica.music.playback.PlaybackQueueState
import com.mica.music.playback.PlaybackSurfaceState
import com.mica.music.ui.components.PlaybackQueueSheet
import com.mica.music.ui.components.PlaybackSeekState
import com.mica.music.ui.screens.player.CoverFrame
import com.mica.music.ui.screens.player.PlayerPageFrame
import com.mica.music.ui.screens.player.PlayerPageUiModel
import com.mica.music.ui.theme.PlayerContentColors

@Composable
internal fun NowPlayingSecondaryOverlays(
    song: Song,
    surfaceState: PlaybackSurfaceState,
    queueState: PlaybackQueueState,
    lyricsSettings: LyricsUiSettings,
    lyricsRenderState: LyricsRenderState,
    pageModel: PlayerPageUiModel,
    previewFrame: PlayerPageFrame,
    customCoverAtRest: CoverFrame?,
    customCoverFrame: CoverFrame,
    seekState: PlaybackSeekState,
    playerUiColors: PlayerContentColors,
    fullWidth: Dp,
    screenHeight: Dp,
    contentPadding: PaddingValues,
    letterLyricsAvailable: Boolean,
    letterLyricsRequested: Boolean,
    lyricsPageTransition: Float,
    photoStackLyricsPageEnabled: Boolean,
    photoStackLyricsFrame: PhotoStackLyricsTransitionFrame,
    photoStackClassicLyricsPageVisible: Boolean,
    isLandscapeWindow: Boolean,
    queueOverlayAlpha: Float,
    queueSheetOpen: Boolean,
    queueListState: LazyListState,
    onDismissQueueSheet: () -> Unit,
    seekToLyricMs: (Int) -> Unit,
    actions: NowPlayingActions,
    onPlayerPrevious: () -> Unit,
    onPlayerNext: () -> Unit,
    onOpenEqualizer: () -> Unit,
    openPlaybackQueue: () -> Unit,
) {
    val density = LocalDensity.current

    if (letterLyricsAvailable && (letterLyricsRequested || lyricsPageTransition > 0f)) {
        LetterLyricsPrototype(
            renderState = lyricsRenderState,
            isPlaying = surfaceState.isPlaying,
            bilingualDisplayMode = lyricsSettings.lyricsBilingualDisplayMode,
            customSealImagePath = lyricsSettings.letterSealCustomImagePath,
            sealSizeDp = lyricsSettings.letterSealSizeDp,
            sealOpacityPercent = lyricsSettings.letterSealOpacityPercent,
            sealRotationDegrees = lyricsSettings.letterSealRotationDegrees,
            modifier = Modifier
                .fillMaxSize()
                .photoStackLyricsInputEnabled(
                    enabled = !photoStackLyricsPageEnabled ||
                        photoStackLyricsFrame.lyricsInputEnabled,
                )
                .graphicsLayer {
                    if (photoStackLyricsPageEnabled) {
                        translationX = with(density) { fullWidth.toPx() } *
                            photoStackLyricsFrame.lyricsTranslationFraction
                    }
                    alpha = if (photoStackLyricsPageEnabled) {
                        photoStackLyricsFrame.lyricsAlpha
                    } else {
                        lyricsPageTransition
                    }
                },
        )
    }

    if (photoStackClassicLyricsPageVisible) {
        val lyricsFrame = pageModel.lyricsFrameFor(screenHeight)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .photoStackLyricsInputEnabled(
                    enabled = photoStackLyricsFrame.lyricsInputEnabled,
                )
                .graphicsLayer {
                    translationX = with(density) { fullWidth.toPx() } *
                        photoStackLyricsFrame.lyricsTranslationFraction
                    alpha = photoStackLyricsFrame.lyricsAlpha
                },
        ) {
            key(song.id) {
                PhotoStackLyricsPage(
                    renderState = lyricsRenderState,
                    surfaceState = surfaceState,
                    colors = playerUiColors,
                    lower = lyricsFrame.lower,
                    effectiveScreenHeight = screenHeight,
                    seekState = seekState,
                    lyricsPageImmersive = lyricsSettings.lyricsPageImmersive,
                    lyricsAlignment = lyricsSettings.lyricsPageAlignment,
                    lyricsFontSizeSp = lyricsSettings.lyricsPageFontSizeSp,
                    lyricsTranslationFontSizeSp = lyricsSettings.lyricsPageTranslationFontSizeSp,
                    lyricsLineSpacingDp = lyricsSettings.lyricsPageLineSpacingDp,
                    lyricsCurrentLinePositionPercent = lyricsSettings.lyricsCurrentLinePositionPercent,
                    lyricsWordAnimationPreset = lyricsSettings.lyricsWordAnimationPreset,
                    lyricsBilingualDisplayMode = lyricsSettings.lyricsBilingualDisplayMode,
                    onLineClick = seekToLyricMs,
                    onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                    onPrevious = onPlayerPrevious,
                    onTogglePlay = actions.togglePlay,
                    onNext = onPlayerNext,
                    onToggleLyricsPageImmersive = actions.toggleLyricsPageImmersive,
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenQueue = openPlaybackQueue,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (!isLandscapeWindow && queueOverlayAlpha > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(
                    top = if (customCoverAtRest != null) {
                        customCoverFrame.blockHeight
                    } else {
                        previewFrame.cover.blockHeight
                    },
                    bottom = previewFrame.lower.chromeHeight,
                )
                .graphicsLayer { alpha = queueOverlayAlpha },
        ) {
            PlaybackQueueSheet(
                queue = queueState.queue,
                currentIndex = queueState.currentIndex,
                isPlaying = surfaceState.isPlaying,
                contentColors = playerUiColors,
                onDismiss = onDismissQueueSheet,
                onPlayAt = actions.playQueueIndex,
                onMove = actions.moveQueueItem,
                onRemove = actions.removeQueueItem,
                landscape = false,
                listState = queueListState,
                embedded = true,
                interactive = queueSheetOpen,
            )
        }
    }
}
