package com.mica.music.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mica.music.R
import com.mica.music.data.CoverDisplayMode
import com.mica.music.data.LyricsRenderState
import com.mica.music.data.LyricsUiSettings
import com.mica.music.data.PlayerCoverFlowMode
import com.mica.music.data.PlayerLowerBackgroundMode
import com.mica.music.data.PlayerSurfaceUiSettings
import com.mica.music.data.Song
import com.mica.music.data.SongTitleDisplay
import com.mica.music.data.TrackSkipDirection
import com.mica.music.imaging.CoverDecodeTarget
import com.mica.music.playback.PlaybackSurfaceState
import com.mica.music.ui.components.DirectionalTrackWipe
import com.mica.music.ui.components.PlaybackSeekState
import com.mica.music.ui.components.PlayerPlaybackControlsSection
import com.mica.music.ui.components.PlayerProgressBarSection
import com.mica.music.ui.components.SongCover
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.screens.player.CoverFlowMath
import com.mica.music.ui.screens.player.LandscapePlayerLayoutPlan
import com.mica.music.ui.screens.player.LandscapePlayerStableGeometry
import com.mica.music.ui.screens.player.LandscapeStandardArtworkLayout
import com.mica.music.ui.screens.player.PlayerPageFrame
import com.mica.music.ui.screens.player.PlayerPageUiModel
import com.mica.music.ui.screens.player.landscapeChromeHeight
import com.mica.music.ui.screens.player.view.CoverFlowCarouselNavigationBridge
import com.mica.music.ui.theme.LocalCoverDisplayMode
import com.mica.music.ui.theme.PlayerContentColors
import com.mica.music.ui.theme.PlayerScreenAppearance
import com.mica.music.ui.theme.rememberLyricsContentColors

internal val LocalLandscapeStandardCoverFullBleed = compositionLocalOf { false }

/**
 * Dedicated landscape stage composition for Now Playing (CoverFlow stage fold/immersive,
 * CoverFlow cloud exit, Standard adaptive full-bleed / split stage, and SharedTransitionLayout
 * classic lyrics lane). Consumes narrow [PlayerSurfaceUiSettings] and [LyricsUiSettings] slices.
 */
@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
internal fun NowPlayingLandscapeStage(
    song: Song,
    surfaceState: PlaybackSurfaceState,
    playerSurfaceSettings: PlayerSurfaceUiSettings,
    lyricsSettings: LyricsUiSettings,
    appearance: PlayerScreenAppearance,
    playerUiColors: PlayerContentColors,
    lowerBackground: PlayerLowerBackgroundMode,
    pageModel: PlayerPageUiModel,
    previewFrame: PlayerPageFrame,
    landscapePlan: LandscapePlayerLayoutPlan,
    landscapeGeometry: LandscapePlayerStableGeometry,
    landscapeCoverSize: Dp,
    landscapeEdgePadding: Dp,
    landscapeTopPadding: Dp,
    adaptiveLandscapeStandardArtwork: Boolean,
    tabletStandardArtworkLayout: LandscapeStandardArtworkLayout?,
    landscapeStandardArtworkWidth: Dp,
    landscapeStandardArtworkHeight: Dp,
    landscapeStandardArtworkTop: Dp,
    screenWidth: Dp,
    contentPadding: PaddingValues,
    motionEnabled: Boolean,
    classicLyricsExpanded: Boolean,
    landscapeCoverFlowLyricsTransitionActive: Boolean,
    landscapeCoverFlowLyricsProgress: Float,
    landscapeCoverFlowImmersiveActive: Boolean,
    landscapeCoverFlowImmersiveProgress: Float,
    landscapeCoverFlowImmersiveTransitionActive: Boolean,
    coverFlowCloudExitVisible: Boolean,
    coverFlowCloudExitProgress: Float,
    coverFlowCloudExitStyle: LandscapeCoverFlowCoverExit,
    landscapeCloudExitProgress: Float,
    landscapeCloudScatterPx: Float,
    effectiveTrackWipeDirection: TrackSkipDirection?,
    externalCoverIncomingWipe: Modifier,
    coverFlowNavigation: CoverFlowCarouselNavigationBridge,
    lyricsRenderState: LyricsRenderState,
    seekState: PlaybackSeekState,
    seekToLyricMs: (Int) -> Unit,
    actions: NowPlayingActions,
    onPlayerPrevious: () -> Unit,
    onPlayerNext: () -> Unit,
    onOpenEqualizer: () -> Unit,
    openPlaybackQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
    onEnterLandscapeCoverFlowImmersive: () -> Unit,
    onOpenSongActionMenu: (Song) -> Unit,
    onAspectRatioChanged: (Float) -> Unit,
    coverSection: @Composable (Modifier, Dp?, Float?) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val classicCoverSize = landscapeGeometry.lyricsCoverSizeDp.dp
    var landscapeCoverFlowLyricsCoverBounds by remember(classicCoverSize) {
        mutableStateOf<Rect?>(null)
    }
    val lyricsColors = rememberLyricsContentColors(
        appearance.contentColors,
        lyricsSettings.lyricsPageTextColorMode,
    )
    val compactStandardLandscapeControls =
        playerSurfaceSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD &&
            (tabletStandardArtworkLayout?.compactControls == true ||
                (!adaptiveLandscapeStandardArtwork && configuration.screenWidthDp < 520))

    val landscapeLowerSection: @Composable (Modifier, Dp, Modifier, Modifier) -> Unit =
        { lowerModifier, panelHeight, titleSharedModifier, chromeSharedModifier ->
            val actualFrame = pageModel.frameFor(
                panelHeight = panelHeight,
                compactLyricsPreferThreeWhenCompressed =
                    playerSurfaceSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD,
            )
            val baseLandscapeChromeHeight = landscapeChromeHeight(
                portraitChromeHeight = actualFrame.lower.chromeHeight,
                portraitControlsBottomPadding = actualFrame.lower.controlsBottomPadding,
            )
            val landscapeLower = actualFrame.lower.copy(
                chromeHeight = if (compactStandardLandscapeControls) {
                    maxOf(baseLandscapeChromeHeight, 148.dp)
                } else {
                    baseLandscapeChromeHeight
                },
                controlsBottomPadding = 0.dp,
            )
            val cloudHeaderMod = if (landscapeCloudExitProgress > 0.001f) {
                Modifier.graphicsLayer {
                    translationY = -landscapeCloudScatterPx
                    alpha = 1f - landscapeCloudExitProgress
                }
            } else {
                Modifier
            }
            val cloudLyricsMod = if (landscapeCloudExitProgress > 0.001f) {
                Modifier.graphicsLayer {
                    alpha = 1f - landscapeCloudExitProgress
                }
            } else {
                Modifier
            }
            val cloudChromeMod = if (landscapeCloudExitProgress > 0.001f) {
                Modifier.graphicsLayer {
                    translationY = landscapeCloudScatterPx
                    alpha = 1f - landscapeCloudExitProgress
                }
            } else {
                Modifier
            }
            PlayerLowerPanelSection(
                surfaceState = surfaceState,
                activeSong = song,
                lyricsRenderState = lyricsRenderState,
                autoContentColors = appearance.contentColors,
                colors = playerUiColors,
                hifiBadgeColors = appearance.hifiBadgeColors,
                playerPageTextColorMode = lyricsSettings.playerPageTextColorMode,
                lowerBackground = lowerBackground,
                lower = landscapeLower,
                seekState = seekState,
                immersiveLower = false,
                lyricsPageOpen = false,
                lyricsPageImmersive = false,
                lyricsTextColorMode = lyricsSettings.lyricsPageTextColorMode,
                lyricsAlignment = lyricsSettings.lyricsPageAlignment,
                lyricsFontSizeSp = lyricsSettings.lyricsPageFontSizeSp,
                lyricsTranslationFontSizeSp = lyricsSettings.lyricsPageTranslationFontSizeSp,
                lyricsLineSpacingDp = lyricsSettings.lyricsPageLineSpacingDp,
                lyricsCurrentLinePositionPercent = lyricsSettings.lyricsCurrentLinePositionPercent,
                lyricsWordAnimationPreset = lyricsSettings.lyricsWordAnimationPreset,
                lyricsBilingualDisplayMode = lyricsSettings.lyricsBilingualDisplayMode,
                stripSongTitleParentheses = playerSurfaceSettings.stripSongTitleParentheses,
                playerInfoVisibility = playerSurfaceSettings.playerInfoVisibility,
                hiResBadgeAppearance = playerSurfaceSettings.hiResBadgeAppearance,
                playbackTuning = surfaceState.playbackTuning,
                spectrumEnabled = actualFrame.spectrumEnabled,
                trackSkipDirection = effectiveTrackWipeDirection,
                trackWipeMotionEnabled = motionEnabled,
                titleContentScale = if (compactStandardLandscapeControls) 0.78f else 1f,
                titleModifier = titleSharedModifier.then(cloudHeaderMod),
                chromeModifier = chromeSharedModifier.then(cloudChromeMod),
                metaModifier = cloudHeaderMod,
                compactLyricsModifier = cloudLyricsMod,
                compactLandscapeControls = compactStandardLandscapeControls,
                onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                onPrevious = onPlayerPrevious,
                onTogglePlay = actions.togglePlay,
                onNext = onPlayerNext,
                onSeekToMs = actions.seekToMs,
                onToggleImmersive = {},
                onToggleLyricsPageImmersive = {},
                onOpenEqualizer = onOpenEqualizer,
                onOpenLyrics = onOpenLyrics,
                onOpenQueue = openPlaybackQueue,
                modifier = lowerModifier,
            )
        }

    if (landscapeCoverFlowLyricsTransitionActive) {
        val landscapeSharedBoundsTransform =
            rememberLandscapeClassicBoundsTransform(motionEnabled)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .landscapeCoverFlowImmersiveDragInput(
                    enabled = landscapeCoverFlowImmersiveTransitionActive,
                    navigationBridge = coverFlowNavigation,
                ),
        ) {
            // CoverFlow stays mounted; side covers fold with progress.
            LandscapeCoverFlowCoverLayer(
                progress = landscapeCoverFlowLyricsProgress,
                immersiveActive = landscapeCoverFlowImmersiveActive,
                immersiveProgress = landscapeCoverFlowImmersiveProgress,
                immersiveReferenceCenterScale = CoverFlowMath.centerScale(
                    PlayerCoverFlowMode.PAUSE_FOLD,
                    foldProgress = 1f,
                ),
                edgePadding = landscapeEdgePadding,
                coverHeight = previewFrame.cover.height,
                coverBlockHeight = previewFrame.cover.blockHeight,
                coverTopPadding = previewFrame.cover.topPadding,
                contentPadding = contentPadding,
                lyricsCoverSize = classicCoverSize,
                lyricsCoverBoundsInRoot = landscapeCoverFlowLyricsCoverBounds,
                coverLaneWidth = landscapePlan.coverLaneWidthDp.dp,
                horizontalPadding = landscapePlan.horizontalPaddingDp.dp,
                topPadding = landscapeTopPadding,
                coverContent = { landscapeCoverModifier, foldProgress ->
                    coverSection(
                        landscapeCoverModifier
                            .requiredHeight(previewFrame.cover.blockHeight)
                            .then(externalCoverIncomingWipe),
                        ((screenWidth - previewFrame.cover.width) / 2)
                            .coerceAtLeast(0.dp),
                        foldProgress,
                    )
                },
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (landscapeCoverFlowImmersiveTransitionActive) 2f else 0f),
            )
            // Title / controls shift like STANDARD via sharedBounds.
            SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = classicLyricsExpanded,
                    transitionSpec = MicaMotion.landscapeClassicLyricsTransition(motionEnabled),
                    label = "landscapeCoverFlowClassicLyrics",
                    modifier = Modifier.fillMaxSize(),
                ) { expanded ->
                    val animatedVisibilityScope = this@AnimatedContent
                    val titleSharedModifier = with(this@SharedTransitionLayout) {
                        Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(
                                LandscapeClassicSharedKeys.Title,
                            ),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = landscapeSharedBoundsTransform,
                        )
                    }
                    val chromeSharedModifier = with(this@SharedTransitionLayout) {
                        Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(
                                LandscapeClassicSharedKeys.Chrome,
                            ),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = landscapeSharedBoundsTransform,
                        )
                    }
                    if (expanded) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(contentPadding)
                                .padding(
                                    start = landscapePlan.horizontalPaddingDp.dp,
                                    top = landscapeTopPadding,
                                    end = landscapePlan.horizontalPaddingDp.dp,
                                ),
                            horizontalArrangement = Arrangement.spacedBy(
                                landscapePlan.columnGapDp.dp,
                            ),
                        ) {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .width(landscapePlan.coverLaneWidthDp.dp)
                                    .fillMaxHeight(),
                            ) {
                                val classicFrame = pageModel.frameFor(maxHeight)
                                val classicLower = classicFrame.lower.copy(
                                    chromeHeight = landscapeChromeHeight(
                                        portraitChromeHeight = classicFrame.lower.chromeHeight,
                                        portraitControlsBottomPadding =
                                            classicFrame.lower.controlsBottomPadding,
                                    ),
                                    controlsBottomPadding = 0.dp,
                                )
                                LandscapeClassicLeftColumn(
                                    maxCoverSize = classicCoverSize,
                                    modifier = Modifier.fillMaxSize(),
                                    onCoverBoundsResolved = { resolvedBounds ->
                                        if (landscapeCoverFlowLyricsCoverBounds != resolvedBounds) {
                                            landscapeCoverFlowLyricsCoverBounds = resolvedBounds
                                        }
                                    },
                                    coverContent = { _, coverModifier ->
                                        Box(coverModifier)
                                    },
                                    titleContent = {
                                        DirectionalTrackWipe(
                                            targetState = song,
                                            contentKey = Song::id,
                                            direction = null,
                                            motionEnabled = motionEnabled,
                                            modifier = titleSharedModifier,
                                        ) { titleSong ->
                                            SongTitleSection(
                                                title = SongTitleDisplay.displayTitle(
                                                    titleSong.title,
                                                    playerSurfaceSettings.stripSongTitleParentheses,
                                                ),
                                                artist = titleSong.artist,
                                                album = titleSong.album,
                                                isBuffering = surfaceState.isBuffering,
                                                playbackError = surfaceState.playbackError,
                                                colors = playerUiColors,
                                                immersiveProgress = 0f,
                                                showAlbum = false,
                                            )
                                        }
                                    },
                                    chromeContent = {
                                        PlayerLowerPanelChrome(
                                            surfaceState = surfaceState,
                                            colors = playerUiColors,
                                            seekState = seekState,
                                            lower = classicLower,
                                            spectrumEnabled = classicFrame.spectrumEnabled,
                                            onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                                            onPrevious = onPlayerPrevious,
                                            onTogglePlay = actions.togglePlay,
                                            onNext = onPlayerNext,
                                            onOpenEqualizer = onOpenEqualizer,
                                            onOpenQueue = openPlaybackQueue,
                                            modifier = chromeSharedModifier,
                                        )
                                    },
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                key(song.id) {
                                    ExpandedLyricsPanel(
                                        renderState = lyricsRenderState,
                                        isPlaying = surfaceState.isPlaying,
                                        colors = lyricsColors,
                                        onLineClick = seekToLyricMs,
                                        lyricsAlignment = lyricsSettings.lyricsPageAlignment,
                                        lyricsFontSizeSp = lyricsSettings.lyricsPageFontSizeSp,
                                        lyricsTranslationFontSizeSp =
                                            lyricsSettings.lyricsPageTranslationFontSizeSp,
                                        lyricsLineSpacingDp = lyricsSettings.lyricsPageLineSpacingDp,
                                        lyricsCurrentLinePositionPercent =
                                            lyricsSettings.lyricsCurrentLinePositionPercent,
                                        lyricsWordAnimationPreset =
                                            lyricsSettings.lyricsWordAnimationPreset,
                                        bilingualDisplayMode =
                                            lyricsSettings.lyricsBilingualDisplayMode,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    } else if (landscapeCoverFlowImmersiveProgress < 0.999f) {
                        LandscapeCoverFlowPlayerBar(
                            edgePadding = landscapeEdgePadding,
                            contentPadding = contentPadding,
                            showStandardProgress = !previewFrame.lower.coverEdgeOnPlaySurface,
                            titleContent = { titleModifier ->
                                DirectionalTrackWipe(
                                    targetState = song,
                                    contentKey = Song::id,
                                    direction = null,
                                    motionEnabled = motionEnabled,
                                    modifier = titleModifier.then(titleSharedModifier),
                                ) { titleSong ->
                                    SongTitleSection(
                                        title = SongTitleDisplay.displayTitle(
                                            titleSong.title,
                                            playerSurfaceSettings.stripSongTitleParentheses,
                                        ),
                                        artist = titleSong.artist,
                                        album = titleSong.album,
                                        isBuffering = surfaceState.isBuffering,
                                        playbackError = surfaceState.playbackError,
                                        colors = playerUiColors,
                                        immersiveProgress = 0f,
                                        showAlbum = false,
                                        contentScale = if (configuration.screenWidthDp < 520) 0.68f else 0.84f,
                                        onClick = onOpenLyrics,
                                        onLongPress = onEnterLandscapeCoverFlowImmersive,
                                        onLongPressLabel = stringResource(R.string.cd_enter_cover_flow_immersive),
                                    )
                                }
                            },
                            lyricsContent = { lyricsModifier ->
                                LandscapeSingleLineLyrics(
                                    renderState = lyricsRenderState,
                                    isPlaying = surfaceState.isPlaying,
                                    colors = lyricsColors,
                                    onClick = onOpenLyrics,
                                    bilingualDisplayMode = lyricsSettings.lyricsBilingualDisplayMode,
                                    modifier = lyricsModifier,
                                )
                            },
                            progressContent = { progressModifier ->
                                PlayerProgressBarSection(
                                    seekState = seekState,
                                    colors = playerUiColors,
                                    spectrumEnabled = previewFrame.spectrumEnabled,
                                    spectrumPlaying = surfaceState.isPlaying,
                                    modifier = progressModifier,
                                    visualScale = 0.74f,
                                )
                            },
                            controlsContent = { controlsModifier ->
                                PlayerPlaybackControlsSection(
                                    surfaceState = surfaceState,
                                    colors = playerUiColors,
                                    onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                                    onPrevious = onPlayerPrevious,
                                    onTogglePlay = actions.togglePlay,
                                    onNext = onPlayerNext,
                                    onOpenQueue = openPlaybackQueue,
                                    modifier = controlsModifier.then(chromeSharedModifier),
                                    visualScale = 0.88f,
                                )
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    alpha = 1f - landscapeCoverFlowImmersiveProgress
                                }
                                .then(
                                    if (landscapeCoverFlowImmersiveActive) {
                                        Modifier.clearAndSetSemantics { }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }
            }
        }
    } else if (coverFlowCloudExitVisible) {
        Box(modifier = Modifier.fillMaxSize()) {
            LandscapeCoverFlowCoverLayer(
                progress = coverFlowCloudExitProgress,
                exit = coverFlowCloudExitStyle,
                edgePadding = landscapeEdgePadding,
                coverHeight = previewFrame.cover.height,
                coverBlockHeight = previewFrame.cover.blockHeight,
                coverTopPadding = previewFrame.cover.topPadding,
                contentPadding = contentPadding,
                lyricsCoverSize = classicCoverSize,
                coverLaneWidth = landscapePlan.coverLaneWidthDp.dp,
                horizontalPadding = landscapePlan.horizontalPaddingDp.dp,
                topPadding = landscapeTopPadding,
                coverContent = { landscapeCoverModifier, foldProgress ->
                    coverSection(
                        landscapeCoverModifier
                            .requiredHeight(previewFrame.cover.blockHeight)
                            .then(externalCoverIncomingWipe),
                        ((screenWidth - previewFrame.cover.width) / 2)
                            .coerceAtLeast(0.dp),
                        foldProgress,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            )
            val barScatter = if (coverFlowCloudExitProgress > 0.001f) {
                Modifier.graphicsLayer {
                    alpha = 1f - coverFlowCloudExitProgress
                    translationY = landscapeCloudScatterPx * 0.45f
                }
            } else {
                Modifier
            }
            LandscapeCoverFlowPlayerBar(
                edgePadding = landscapeEdgePadding,
                contentPadding = contentPadding,
                showStandardProgress = !previewFrame.lower.coverEdgeOnPlaySurface,
                titleContent = { titleModifier ->
                    DirectionalTrackWipe(
                        targetState = song,
                        contentKey = Song::id,
                        direction = null,
                        motionEnabled = motionEnabled,
                        modifier = titleModifier.then(barScatter),
                    ) { titleSong ->
                        SongTitleSection(
                            title = SongTitleDisplay.displayTitle(
                                titleSong.title,
                                playerSurfaceSettings.stripSongTitleParentheses,
                            ),
                            artist = titleSong.artist,
                            album = titleSong.album,
                            isBuffering = surfaceState.isBuffering,
                            playbackError = surfaceState.playbackError,
                            colors = playerUiColors,
                            immersiveProgress = 0f,
                            showAlbum = false,
                            contentScale = 0.84f,
                            onClick = onOpenLyrics,
                            onLongPress = { onOpenSongActionMenu(song) },
                        )
                    }
                },
                lyricsContent = { lyricsModifier ->
                    LandscapeSingleLineLyrics(
                        renderState = lyricsRenderState,
                        isPlaying = surfaceState.isPlaying,
                        colors = lyricsColors,
                        onClick = onOpenLyrics,
                        bilingualDisplayMode = lyricsSettings.lyricsBilingualDisplayMode,
                        modifier = lyricsModifier.then(barScatter),
                    )
                },
                progressContent = { progressModifier ->
                    PlayerProgressBarSection(
                        seekState = seekState,
                        colors = playerUiColors,
                        spectrumEnabled = previewFrame.spectrumEnabled,
                        spectrumPlaying = surfaceState.isPlaying,
                        modifier = progressModifier.then(barScatter),
                        visualScale = 0.74f,
                    )
                },
                controlsContent = { controlsModifier ->
                    PlayerPlaybackControlsSection(
                        surfaceState = surfaceState,
                        colors = playerUiColors,
                        onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                        onPrevious = onPlayerPrevious,
                        onTogglePlay = actions.togglePlay,
                        onNext = onPlayerNext,
                        onOpenQueue = openPlaybackQueue,
                        modifier = controlsModifier.then(barScatter),
                        visualScale = 0.88f,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        val landscapeSharedBoundsTransform =
            rememberLandscapeClassicBoundsTransform(motionEnabled)
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = classicLyricsExpanded,
                transitionSpec = MicaMotion.landscapeClassicLyricsTransition(motionEnabled),
                label = "landscapeClassicLyrics",
                modifier = Modifier.fillMaxSize(),
            ) { expanded ->
                val animatedVisibilityScope = this@AnimatedContent
                val coverSharedModifier = with(this@SharedTransitionLayout) {
                    Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState(
                            LandscapeClassicSharedKeys.Cover,
                        ),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = landscapeSharedBoundsTransform,
                    )
                }
                val titleSharedModifier = with(this@SharedTransitionLayout) {
                    Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState(
                            LandscapeClassicSharedKeys.Title,
                        ),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = landscapeSharedBoundsTransform,
                    )
                }
                val chromeSharedModifier = with(this@SharedTransitionLayout) {
                    Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState(
                            LandscapeClassicSharedKeys.Chrome,
                        ),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = landscapeSharedBoundsTransform,
                    )
                }
                if (expanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding)
                            .padding(
                                start = landscapePlan.horizontalPaddingDp.dp,
                                top = landscapeTopPadding,
                                end = landscapePlan.horizontalPaddingDp.dp,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(
                            landscapePlan.columnGapDp.dp,
                        ),
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .width(landscapePlan.coverLaneWidthDp.dp)
                                .fillMaxHeight(),
                        ) {
                            val classicFrame = pageModel.frameFor(maxHeight)
                            val classicLower = classicFrame.lower.copy(
                                chromeHeight = landscapeChromeHeight(
                                    portraitChromeHeight = classicFrame.lower.chromeHeight,
                                    portraitControlsBottomPadding =
                                        classicFrame.lower.controlsBottomPadding,
                                ),
                                controlsBottomPadding = 0.dp,
                            )
                            LandscapeClassicLeftColumn(
                                maxCoverSize = classicCoverSize,
                                modifier = Modifier.fillMaxSize(),
                                coverContent = { effectiveCoverSize, coverModifier ->
                                    // Match landscape player: cover fades, title hard-cuts.
                                    DirectionalTrackWipe(
                                        targetState = song,
                                        contentKey = Song::id,
                                        direction = null,
                                        motionEnabled = motionEnabled,
                                        fadeWhenNoDirection = true,
                                        modifier = coverModifier.then(coverSharedModifier),
                                    ) { coverSong ->
                                        SongCover(
                                            albumArtUri = coverSong.albumArtUri,
                                            fallbackColor = appearance.coverColor,
                                            contentDescription = coverSong.album,
                                            decodeTarget = CoverDecodeTarget.forSpecialTheme(
                                                with(density) { effectiveCoverSize.toPx() },
                                            ),
                                            onAspectRatioChanged = onAspectRatioChanged,
                                            crossfadeMillis = if (motionEnabled) 200 else 0,
                                            allowPreviousImageUnderlay = false,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                },
                                titleContent = {
                                    DirectionalTrackWipe(
                                        targetState = song,
                                        contentKey = Song::id,
                                        direction = null,
                                        motionEnabled = motionEnabled,
                                        modifier = titleSharedModifier,
                                    ) { titleSong ->
                                        SongTitleSection(
                                            title = SongTitleDisplay.displayTitle(
                                                titleSong.title,
                                                playerSurfaceSettings.stripSongTitleParentheses,
                                            ),
                                            artist = titleSong.artist,
                                            album = titleSong.album,
                                            isBuffering = surfaceState.isBuffering,
                                            playbackError = surfaceState.playbackError,
                                            colors = playerUiColors,
                                            immersiveProgress = 0f,
                                            showAlbum = false,
                                        )
                                    }
                                },
                                chromeContent = {
                                    PlayerLowerPanelChrome(
                                        surfaceState = surfaceState,
                                        colors = playerUiColors,
                                        seekState = seekState,
                                        lower = classicLower,
                                        spectrumEnabled = classicFrame.spectrumEnabled,
                                        onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                                        onPrevious = onPlayerPrevious,
                                        onTogglePlay = actions.togglePlay,
                                        onNext = onPlayerNext,
                                        onOpenEqualizer = onOpenEqualizer,
                                        onOpenQueue = openPlaybackQueue,
                                        modifier = chromeSharedModifier,
                                    )
                                },
                            )
                        }
                        // Remount on track change so LazyListState does not keep the
                        // previous song's scroll offset (avoids a downward jump to anchor).
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            key(song.id) {
                                ExpandedLyricsPanel(
                                    renderState = lyricsRenderState,
                                    isPlaying = surfaceState.isPlaying,
                                    colors = lyricsColors,
                                    onLineClick = seekToLyricMs,
                                    lyricsAlignment = lyricsSettings.lyricsPageAlignment,
                                    lyricsFontSizeSp = lyricsSettings.lyricsPageFontSizeSp,
                                    lyricsTranslationFontSizeSp =
                                        lyricsSettings.lyricsPageTranslationFontSizeSp,
                                    lyricsLineSpacingDp = lyricsSettings.lyricsPageLineSpacingDp,
                                    lyricsCurrentLinePositionPercent =
                                        lyricsSettings.lyricsCurrentLinePositionPercent,
                                    lyricsWordAnimationPreset =
                                        lyricsSettings.lyricsWordAnimationPreset,
                                    bilingualDisplayMode = lyricsSettings.lyricsBilingualDisplayMode,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                } else if (playerSurfaceSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .width(landscapeStandardArtworkWidth)
                                .height(landscapeStandardArtworkHeight)
                                .offset(y = landscapeStandardArtworkTop)
                                .graphicsLayer {
                                    if (landscapeCloudExitProgress > 0f) {
                                        translationX = -landscapeCloudScatterPx
                                        alpha = 1f - landscapeCloudExitProgress
                                    }
                                }
                                .landscapeStandardCoverRightFade(),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            CompositionLocalProvider(
                                LocalLandscapeStandardCoverFullBleed provides true,
                                LocalCoverDisplayMode provides if (adaptiveLandscapeStandardArtwork) {
                                    CoverDisplayMode.FIT_ORIGINAL
                                } else {
                                    CoverDisplayMode.CROP_FILL
                                },
                            ) {
                                coverSection(
                                    Modifier
                                        .fillMaxSize()
                                        .then(coverSharedModifier)
                                        .then(externalCoverIncomingWipe),
                                    0.dp,
                                    null,
                                )
                            }
                        }
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(contentPadding)
                                .padding(
                                    start = landscapeStandardArtworkWidth +
                                        landscapePlan.columnGapDp.dp * 0.5f,
                                    top = landscapeEdgePadding,
                                    end = landscapeEdgePadding,
                                    bottom = landscapeEdgePadding,
                                ),
                        ) {
                            landscapeLowerSection(
                                Modifier.fillMaxSize(),
                                maxHeight,
                                titleSharedModifier,
                                chromeSharedModifier,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding)
                            .padding(
                                start = landscapeEdgePadding,
                                top = landscapeEdgePadding,
                                end = landscapeEdgePadding,
                                bottom = landscapeEdgePadding,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(
                            landscapePlan.columnGapDp.dp,
                        ),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(landscapeCoverSize)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    if (landscapeCloudExitProgress > 0f) {
                                        translationX = -landscapeCloudScatterPx
                                        alpha = 1f - landscapeCloudExitProgress
                                    }
                                },
                            contentAlignment = Alignment.TopStart,
                        ) {
                            coverSection(
                                Modifier
                                    .width(landscapeCoverSize)
                                    .requiredHeight(previewFrame.cover.blockHeight)
                                    .then(coverSharedModifier)
                                    .then(externalCoverIncomingWipe),
                                null,
                                null,
                            )
                        }
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            landscapeLowerSection(
                                Modifier.fillMaxSize(),
                                maxHeight,
                                titleSharedModifier,
                                chromeSharedModifier,
                            )
                        }
                    }
                }
            }
        }
    }
}
