package com.mica.music.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mica.music.R
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.AppUiSettings
import com.mica.music.data.MusicLibrary
import com.mica.music.data.LyricsPageTheme
import com.mica.music.data.LyricsSession
import com.mica.music.data.LyricsTiming
import com.mica.music.data.forDisplay
import com.mica.music.data.SongLyricsOffsetStore
import com.mica.music.playback.PlaybackProgressState
import com.mica.music.playback.PlaybackQueueState
import com.mica.music.playback.PlaybackSurfaceState
import com.mica.music.ui.screens.player.view.CoverFlowCarouselNavigationBridge
import com.mica.music.data.PlayerLowerBackgroundMode
import com.mica.music.data.PlayerCoverFlowMode
import com.mica.music.data.PlayerLowerComponent
import com.mica.music.data.PlayerLowerLayoutConfig
import com.mica.music.data.PlaylistStore
import com.mica.music.playback.SleepTimerController
import com.mica.music.data.Song
import com.mica.music.data.TrackSkipDirection
import com.mica.music.imaging.MicaImageLoaders
import com.mica.music.imaging.CoverDecodeTarget
import com.mica.music.ui.components.MicaSnackbarHost
import com.mica.music.ui.components.MicaSnackbarKind
import com.mica.music.ui.components.cachedCoverAspectRatio
import com.mica.music.ui.components.rememberPlaybackSeekState
import com.mica.music.ui.components.showMicaSnackbar
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.screens.player.ParticleCoverPlayerLayer
import com.mica.music.ui.screens.player.ImmersiveProgressEpsilon
import com.mica.music.ui.screens.player.customPlayerCoverFrameAtRest
import com.mica.music.ui.screens.player.customQueueCoverFrameInSlot
import com.mica.music.ui.screens.player.lerpCoverFrame
import com.mica.music.ui.screens.player.photoStackImmersiveCaption
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.screens.player.landscapeCoverFlowCloudExitActive
import com.mica.music.ui.screens.player.landscapeCoverFlowImmersiveEligible
import com.mica.music.ui.screens.player.landscapeCoverFlowStageActive
import com.mica.music.ui.screens.player.landscapeCoverFlowStageCoverSizeDp
import com.mica.music.ui.screens.player.landscapeCoverModeForPage
import com.mica.music.ui.screens.player.landscapePlayerLayoutPlanForBounds
import com.mica.music.ui.screens.player.adaptiveLandscapeStandardArtworkEligible
import com.mica.music.ui.screens.player.landscapeStandardArtworkLayout
import com.mica.music.ui.screens.player.playerViewportPlan
import com.mica.music.ui.screens.player.playerPageSpectrumAllowed
import com.mica.music.ui.screens.player.stableGeometry
import com.mica.music.ui.screens.player.rememberPlayerPageUiModel
import com.mica.music.ui.screens.player.view.PhotoStackCarouselNavigationBridge
import com.mica.music.ui.system.ImmersiveSystemBarsEffect
import com.mica.music.ui.system.StatusBarEffect
import com.mica.music.ui.system.homeStatusBarTopPadding
import com.mica.music.ui.theme.NowPlayingBackground
import com.mica.music.ui.theme.LocalCoverDisplayMode
import com.mica.music.ui.theme.rememberPlaybackContentColors
import com.mica.music.ui.theme.rememberLyricsContentColors
import com.mica.music.ui.theme.rememberPlayerScreenAppearance
import com.mica.music.ui.theme.relativeLuminance
import com.mica.music.util.TrackSwitchPerformance
import android.view.TextureView
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.delay

data class NowPlayingActions(
    val syncPosition: () -> Unit,
    val setSeekUiActive: (Boolean) -> Unit,
    val seekToMs: (Int) -> Unit,
    val playQueueIndex: (Int) -> Unit,
    val moveQueueItem: (Int, Int) -> Unit,
    val removeQueueItem: (Int) -> Unit,
    val togglePlay: () -> Unit,
    val previous: () -> Unit,
    val next: () -> Unit,
    val coverFlowPreviousTarget: () -> Int?,
    val coverFlowNextTarget: () -> Int?,
    val cyclePlaybackQueueMode: () -> Unit,
    val toggleImmersiveLower: () -> Unit,
    val toggleLyricsPageImmersive: () -> Unit,
    val insertPlayNext: (Song) -> Unit,
    val setQueue: (List<Song>) -> Unit,
    val removeSongById: (String) -> Boolean,
    val setPlaybackSpeed: (Float) -> Unit,
    val setPlaybackPitchSemitones: (Float) -> Unit,
    val resetPlaybackTuning: () -> Unit,
    val peekTrackSkipDirection: () -> TrackSkipDirection?,
    val consumeTrackSkipDirection: () -> TrackSkipDirection?,
    val attachMusicVideoOutput: (TextureView) -> Long?,
    val detachMusicVideoOutput: (TextureView, Long) -> Unit,
)

internal suspend fun pollNowPlayingProgress(
    isPlaying: Boolean,
    intervalMs: Long = 500L,
    syncPosition: () -> Unit,
) {
    syncPosition()
    if (!isPlaying) return
    while (true) {
        delay(intervalMs.coerceAtLeast(50L))
        syncPosition()
    }
}

internal fun nowPlayingProgressPollIntervalMs(hasWordSyncedLyrics: Boolean): Long =
    if (hasWordSyncedLyrics) 50L else 500L

private val LandscapeCoverFadeOpaque = Color.White
private val LandscapeCoverFadeClear = Color.White.copy(alpha = 0f)

/**
 * STANDARD 横屏封面右缘 alpha 渐隐。
 *
 * 节奏沿用封面渐变已有的 38/58/76/90% 多段过渡，但把颜色叠加反转成 alpha mask：
 * 前段保持完整封面，接近左右交界时再逐级淡出，最终直接露出 NowPlayingBackground。
 */
internal fun Modifier.landscapeStandardCoverRightFade(
    fadeStartFraction: Float = 0.60f,
): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val start = fadeStartFraction.coerceIn(0f, 0.95f)
            val span = 1f - start
            fun atFade(t: Float): Float = start + span * t.coerceIn(0f, 1f)
            val mask = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0f to LandscapeCoverFadeOpaque,
                    atFade(0.38f) to LandscapeCoverFadeOpaque,
                    atFade(0.58f) to LandscapeCoverFadeOpaque.copy(alpha = 0.58f),
                    atFade(0.76f) to LandscapeCoverFadeOpaque.copy(alpha = 0.28f),
                    atFade(0.90f) to LandscapeCoverFadeOpaque.copy(alpha = 0.10f),
                    atFade(0.98f) to LandscapeCoverFadeClear,
                    1f to LandscapeCoverFadeClear,
                ),
                startX = 0f,
                endX = size.width,
            )
            onDrawWithContent {
                drawContent()
                drawRect(
                    brush = mask,
                    blendMode = BlendMode.DstIn,
                )
            }
        }

@Composable
fun NowPlayingContent(
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    surfaceState: PlaybackSurfaceState,
    progressState: PlaybackProgressState,
    queueState: PlaybackQueueState,
    sleepTimer: SleepTimerController,
    actions: NowPlayingActions,
    uiSettings: AppUiSettings,
    onClose: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSongDetail: (String) -> Unit = {},
    onBrowseArtist: (String) -> Unit = {},
    onBrowseAlbum: (AlbumBrowseKey) -> Unit = {},
    customLayoutEditRequested: Boolean = false,
    onCustomLayoutEditRequestConsumed: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    handleBackToClose: Boolean = true,
) {
    val song = surfaceState.currentSong
    if (song == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val context = LocalContext.current
    val lyricsOffsetStore = remember(context) { SongLyricsOffsetStore.get(context) }
    val songLyricsOffsetMs by remember(song.id, song.mediaUri, song.source) {
        lyricsOffsetStore.observe(song)
    }.collectAsState(initial = 0)
    val effectiveLyricsOffsetMs = LyricsTiming.effectiveOffsetMs(
        uiSettings.globalLyricsOffsetMs,
        songLyricsOffsetMs,
    )
    val view = LocalView.current
    val keepScreenOn = uiSettings.keepScreenOnWhenPlaying && surfaceState.isPlaying
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val modalState = rememberNowPlayingModalState()
    var queueSheetOpen by rememberSaveable { mutableStateOf(false) }
    var lyricsExpanded by rememberSaveable { mutableStateOf(false) }
    var landscapeCoverFlowImmersive by remember { mutableStateOf(false) }
    var customLayoutEditing by rememberSaveable { mutableStateOf(false) }
    var customLayoutDraft by remember { mutableStateOf(uiSettings.customPlayerLowerLayout.normalized()) }
    var customLayoutSelectedComponent by remember { mutableStateOf(PlayerLowerComponent.COVER) }
    val configuration = LocalConfiguration.current
    val viewportPlan = remember(
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        uiSettings.playerCoverFlowMode,
    ) {
        playerViewportPlan(
            widthDp = configuration.screenWidthDp.toFloat(),
            heightDp = configuration.screenHeightDp.toFloat(),
            mode = uiSettings.playerCoverFlowMode,
        )
    }
    val isLandscapeWindow = viewportPlan.usesLandscapeLayout
    val queueListState = rememberSaveable(saver = LazyListState.Saver) {
        LazyListState(
            firstVisibleItemIndex = (queueState.currentIndex - 2).coerceAtLeast(0),
            firstVisibleItemScrollOffset = 0,
        )
    }
    val openPlaybackQueue = {
        customLayoutEditing = false
        lyricsExpanded = false
        queueSheetOpen = true
    }
    val playerOverlayOpen = (queueSheetOpen && isLandscapeWindow) ||
        modalState.hasOpenModal ||
        customLayoutEditing
    val motionEnabled = rememberMicaMotionEnabled()
    val photoStackLyricsEnabled = uiSettings.playerCoverFlowMode.usesPhotoStack &&
        !isLandscapeWindow
    val photoStackLyricsTransition = rememberPhotoStackLyricsTransition(
        enabled = photoStackLyricsEnabled,
        open = lyricsExpanded,
        motionEnabled = motionEnabled,
    )
    var previousLandscapeWindow by remember { mutableStateOf(isLandscapeWindow) }

    LaunchedEffect(isLandscapeWindow) {
        if (previousLandscapeWindow != isLandscapeWindow) {
            modalState.dismissAllForOrientationChange()
        }
        previousLandscapeWindow = isLandscapeWindow
    }

    LaunchedEffect(queueSheetOpen) {
        if (queueSheetOpen) {
            lyricsExpanded = false
            customLayoutEditing = false
        }
    }
    LaunchedEffect(lyricsExpanded) {
        if (lyricsExpanded) queueSheetOpen = false
    }

    LaunchedEffect(uiSettings.customPlayerLowerLayout, customLayoutEditing) {
        if (!customLayoutEditing) {
            customLayoutDraft = uiSettings.customPlayerLowerLayout.normalized()
        }
    }

    LaunchedEffect(isLandscapeWindow, uiSettings.playerCoverFlowMode) {
        if (isLandscapeWindow || uiSettings.playerCoverFlowMode != PlayerCoverFlowMode.CUSTOM_STANDARD) {
            customLayoutEditing = false
            customLayoutDraft = uiSettings.customPlayerLowerLayout.normalized()
        }
    }

    LaunchedEffect(
        customLayoutEditRequested,
        isLandscapeWindow,
        uiSettings.playerCoverFlowMode,
    ) {
        if (!customLayoutEditRequested) return@LaunchedEffect
        if (!isLandscapeWindow && uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD) {
            customLayoutDraft = uiSettings.customPlayerLowerLayout
                .copy(freeformEnabled = true)
                .normalized()
            customLayoutSelectedComponent = PlayerLowerComponent.COVER
            customLayoutEditing = true
        }
        onCustomLayoutEditRequestConsumed()
    }

    LaunchedEffect(
        isLandscapeWindow,
        uiSettings.playerCoverFlowMode,
        lyricsExpanded,
    ) {
        if (
            !landscapeCoverFlowImmersiveEligible(
                landscapeMode = isLandscapeWindow,
                mode = uiSettings.playerCoverFlowMode,
                lyricsExpanded = lyricsExpanded,
            )
        ) {
            landscapeCoverFlowImmersive = false
        }
    }

    LaunchedEffect(sleepTimer) {
        sleepTimer.expiredEvents.collect {
            snackbarHostState.showMicaSnackbar(context.getString(R.string.sleep_timer_ended_toast), MicaSnackbarKind.SleepEnded)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val hasWordSyncedLyrics = remember(song.lyricsDocument) {
        song.lyricsDocument.lines.any { it.tokens.isNotEmpty() }
    }
    LaunchedEffect(actions, surfaceState.isPlaying, lifecycleOwner, hasWordSyncedLyrics) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            pollNowPlayingProgress(
                isPlaying = surfaceState.isPlaying,
                syncPosition = actions.syncPosition,
                intervalMs = nowPlayingProgressPollIntervalMs(hasWordSyncedLyrics),
            )
        }
    }

    val displayPositionMs = progressState.positionMs.coerceIn(
        0,
        progressState.durationMs.coerceAtLeast(0).takeIf { it > 0 } ?: Int.MAX_VALUE,
    )
    val seekState = rememberPlaybackSeekState(
        progressState = progressState.copy(positionMs = displayPositionMs),
        onSeekUiActiveChanged = actions.setSeekUiActive,
        onSeekToMs = actions.seekToMs,
    )

    val lowerBackground = uiSettings.playerLowerBackground
    val pendingTrackSkipDirection = remember(song.id) { actions.peekTrackSkipDirection() }
    val portraitTrackWipeDirection = pendingTrackSkipDirection.takeIf {
        uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD ||
            uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD
    }
    LaunchedEffect(song.id) {
        actions.consumeTrackSkipDirection()
    }
    val immersiveLower = uiSettings.playerImmersiveLower &&
        uiSettings.playerCoverFlowMode.supportsImmersiveLower
    val preloadBlurredBackground = lowerBackground.usesBlurredArtwork

    LaunchedEffect(song.id, song.albumArtUri, preloadBlurredBackground) {
        TrackSwitchPerformance.mark(
            "compose-song",
            "song=${song.id} background=$preloadBlurredBackground",
        )
        // 播放页封面由 NowPlayingCoverSection 在布局尺寸确定后按目标尺寸预载。
        if (preloadBlurredBackground) {
            MicaImageLoaders.preloadBackground(context, song.albumArtUri)
        }
        TrackSwitchPerformance.mark("compose-preload-requested", "song=${song.id}")
    }

    var coverAspectRatio by remember(song.albumArtUri) {
        mutableFloatStateOf(cachedCoverAspectRatio(song.albumArtUri) ?: 1f)
    }
    var coverMotionActive by remember { mutableStateOf(false) }
    val coverFlowNavigation = remember { CoverFlowCarouselNavigationBridge() }
    val photoStackNavigation = remember { PhotoStackCarouselNavigationBridge() }

    BackHandler(enabled = landscapeCoverFlowImmersive && !playerOverlayOpen) {
        landscapeCoverFlowImmersive = false
    }
    BackHandler(enabled = lyricsExpanded) {
        lyricsExpanded = false
    }
    BackHandler(enabled = queueSheetOpen) {
        queueSheetOpen = false
    }
    BackHandler(
        enabled = handleBackToClose &&
            !lyricsExpanded &&
            !queueSheetOpen &&
            !landscapeCoverFlowImmersive &&
            !customLayoutEditing,
    ) {
        onClose()
    }
    BackHandler(enabled = customLayoutEditing) {
        customLayoutEditing = false
        customLayoutDraft = uiSettings.customPlayerLowerLayout.normalized()
    }

    val appearance = rememberPlayerScreenAppearance(song, lowerBackground)
    val playerUiColors = rememberPlaybackContentColors(
        appearance.contentColors,
        uiSettings.playerPageTextColorMode,
    )

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .photoStackLyricsSwipe(
                    enabled = photoStackLyricsEnabled && !playerOverlayOpen && !queueSheetOpen,
                    transition = photoStackLyricsTransition,
                    onSettled = { lyricsExpanded = it },
                )
                .then(
                    if (playerOverlayOpen) Modifier.clearAndSetSemantics { } else Modifier,
                ),
        ) {
            val fullHeight = maxHeight
            val fullWidth = maxWidth
            val bottomInset = contentPadding.calculateBottomPadding()
            val screenHeight = fullHeight - bottomInset
            val screenWidth = fullWidth
            val density = LocalDensity.current
            val landscapeMode = isLandscapeWindow
            val landscapePlan = if (landscapeMode) {
                landscapePlayerLayoutPlanForBounds(fullWidth.value, screenHeight.value)
            } else {
                null
            }
            val effectiveCoverFlowMode = if (landscapeMode) {
                landscapeCoverModeForPage(uiSettings.playerCoverFlowMode, lyricsExpanded)
            } else {
                uiSettings.playerCoverFlowMode
            }
            val landscapeCoverFlowImmersiveActive =
                landscapeCoverFlowImmersive &&
                    landscapeCoverFlowImmersiveEligible(
                        landscapeMode = landscapeMode,
                        mode = effectiveCoverFlowMode,
                        lyricsExpanded = lyricsExpanded,
                    )
            val landscapeCoverFlowImmersiveProgress by animateFloatAsState(
                targetValue = if (landscapeCoverFlowImmersiveActive) 1f else 0f,
                animationSpec = MicaMotion.tweenFloat(
                    motionEnabled,
                    MicaMotion.DurationLongMs,
                ),
                label = "landscapeCoverFlowImmersiveProgress",
            )
            ImmersiveSystemBarsEffect(
                enabled = landscapeCoverFlowImmersiveActive,
                restoreStatusBarHidden = uiSettings.statusBarVisibilityMode.hidesOnPlayer,
            )
            // Landscape STANDARD: keep the pre–full-page-wipe feel (fade), not directional clip.
            val effectiveTrackWipeDirection = when {
                landscapeMode -> null
                effectiveCoverFlowMode == PlayerCoverFlowMode.STANDARD ||
                    effectiveCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD -> {
                    pendingTrackSkipDirection
                }
                else -> portraitTrackWipeDirection
            }
            val effectiveImmersiveLower = !landscapeMode && immersiveLower
            val landscapeTopPadding = if (landscapeMode) {
                if (uiSettings.statusBarVisibilityMode.hidesOnPlayer) {
                    0.dp
                } else {
                    homeStatusBarTopPadding(hideStatusBar = false) + 8.dp
                }
            } else {
                0.dp
            }
            val landscapeGeometry = landscapePlan?.stableGeometry(
                widthDp = fullWidth.value,
                heightDp = screenHeight.value,
                topPaddingDp = landscapeTopPadding.value,
            )
            val landscapeEdgePadding = landscapeGeometry?.edgePaddingDp?.dp ?: 0.dp
            val adaptiveLandscapeStandardArtwork =
                landscapeMode &&
                    uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD &&
                    adaptiveLandscapeStandardArtworkEligible(fullWidth.value, screenHeight.value)
            val tabletStandardArtworkLayout = if (adaptiveLandscapeStandardArtwork) {
                landscapeStandardArtworkLayout(
                    widthDp = fullWidth.value,
                    heightDp = screenHeight.value,
                    edgePaddingDp = landscapeEdgePadding.value,
                    columnGapDp = checkNotNull(landscapePlan).columnGapDp,
                )
            } else {
                null
            }
            val landscapeCoverSize = when {
                landscapeMode &&
                    (effectiveCoverFlowMode == PlayerCoverFlowMode.PAUSE_FOLD ||
                        effectiveCoverFlowMode == PlayerCoverFlowMode.RETRO_3D) -> {
                    landscapeCoverFlowStageCoverSizeDp(
                        widthDp = fullWidth.value,
                        heightDp = screenHeight.value,
                        edgePaddingDp = landscapeEdgePadding.value,
                        mode = effectiveCoverFlowMode,
                    ).dp
                }
                else -> landscapeGeometry?.playbackCoverSizeDp?.dp
            }
            val verticalCoverSizeLimit = if (!landscapeMode) {
                viewportPlan.verticalCoverMaxDp.dp
            } else {
                null
            }

            val darkTheme = uiSettings.isDarkTheme()
            val effectiveLyricsDocument = remember(
                song.lyricsDocument,
                uiSettings.hideLyricsMetadataEnabled,
                song.title,
                song.artist,
            ) {
                song.lyricsDocument.forDisplay(
                    hideMetadata = uiSettings.hideLyricsMetadataEnabled,
                    songTitle = song.title,
                    songArtist = song.artist,
                )
            }
            val hasTimedPageLyrics = remember(effectiveLyricsDocument) {
                effectiveLyricsDocument.lines.any { it.startMs > 0 }
            }
            val letterLyricsAvailable =
                uiSettings.lyricsPageTheme == LyricsPageTheme.LETTER &&
                    !landscapeMode &&
                    hasTimedPageLyrics
            val letterLyricsRequested = lyricsExpanded && letterLyricsAvailable
            val coverDrivenDarkStatusBarIcons = playerStatusBarUsesDarkIcons(
                coverColor = Color(song.coverColorArgb),
                lowerBackground = lowerBackground,
                darkTheme = darkTheme,
            )
            val delayedCoverDrivenDarkStatusBarIcons =
                rememberTrackTransitionStatusBarIcons(
                    targetValue = coverDrivenDarkStatusBarIcons,
                    delayForTrackTransition = motionEnabled && !letterLyricsRequested,
                )
            StatusBarEffect(
                hideStatusBar = uiSettings.statusBarVisibilityMode.hidesOnPlayer ||
                    letterLyricsRequested ||
                    landscapeCoverFlowImmersiveActive,
                darkStatusBarIcons = letterLyricsRequested ||
                    delayedCoverDrivenDarkStatusBarIcons,
                restoreFromPreferencesOnDispose = true,
            )

            val lyricsCloudAvailable = uiSettings.lyricsPageTheme == LyricsPageTheme.CLOUD &&
                hasTimedPageLyrics
            val lyricsSession = remember(effectiveLyricsDocument) {
                LyricsSession(effectiveLyricsDocument)
            }
            LyricsCloudLayoutPrewarm(
                enabled = lyricsCloudAvailable,
                document = effectiveLyricsDocument,
                lyrics = lyricsSession.lyrics,
                bilingualDisplayMode = uiSettings.lyricsBilingualDisplayMode,
            )
            val lyricsCloudRequested = lyricsExpanded && lyricsCloudAvailable
            val horizontalClassicMounted = usesHorizontalClassicLyricsPage(
                mode = effectiveCoverFlowMode,
                lyricsCloudAvailable = lyricsCloudAvailable,
                letterLyricsAvailable = letterLyricsAvailable,
            )
            val customHorizontalClassicRequested = lyricsExpanded && horizontalClassicMounted
            val classicLyricsExpanded =
                lyricsExpanded &&
                    !lyricsCloudAvailable &&
                    !letterLyricsAvailable &&
                    !customHorizontalClassicRequested
            val useVerticalCloudSplit = lyricsCloudUsesVerticalSplit(effectiveCoverFlowMode)
            val animatedLyricsPageTransition by animateFloatAsState(
                targetValue = if (
                    lyricsCloudRequested ||
                    letterLyricsRequested ||
                    customHorizontalClassicRequested
                ) {
                    1f
                } else {
                    0f
                },
                animationSpec = tween(
                    durationMillis = if (motionEnabled) MicaMotion.DurationLongMs else 0,
                    easing = MicaMotion.Easing,
                ),
                label = "lyricsPageTransition",
            )
            val photoStackLyricsPageEnabled = photoStackLyricsEnabled &&
                effectiveCoverFlowMode.usesPhotoStack &&
                !landscapeMode
            val photoStackLyricsFrame = photoStackLyricsTransitionFrame(
                progress = if (photoStackLyricsPageEnabled) {
                    photoStackLyricsTransition.progress
                } else {
                    0f
                },
                targetOpen = photoStackLyricsPageEnabled && lyricsExpanded,
                dragging = photoStackLyricsPageEnabled && photoStackLyricsTransition.dragging,
            )
            val lyricsPageTransition = if (photoStackLyricsPageEnabled) {
                photoStackLyricsFrame.progress
            } else animatedLyricsPageTransition
            // Landscape cover-flow + cloud: theme-specific cover exit (fold / scatter).
            val coverFlowCloudExitActive = landscapeCoverFlowCloudExitActive(
                landscapeMode = landscapeMode,
                mode = effectiveCoverFlowMode,
                lyricsCloudAvailable = lyricsCloudAvailable && !customHorizontalClassicRequested,
            )
            val coverFlowCloudExitProgress =
                if (coverFlowCloudExitActive) lyricsPageTransition else 0f
            val coverFlowCloudExitVisible =
                coverFlowCloudExitActive &&
                    (lyricsCloudRequested || coverFlowCloudExitProgress > 0.001f)
            val coverFlowCloudExitStyle = when (effectiveCoverFlowMode) {
                PlayerCoverFlowMode.RETRO_3D -> LandscapeCoverFlowCoverExit.CloudScatter
                else -> LandscapeCoverFlowCoverExit.CloudFold
            }
            val landscapeCoverFlowLyricsTransitionActive =
                landscapeCoverFlowStageActive(
                    landscapeMode = landscapeMode,
                    mode = effectiveCoverFlowMode,
                    lyricsCloudRequested = lyricsCloudRequested,
                ) && !coverFlowCloudExitVisible
            val landscapeCoverFlowLyricsProgress by animateFloatAsState(
                targetValue = if (
                    landscapeCoverFlowLyricsTransitionActive && classicLyricsExpanded
                ) {
                    1f
                } else {
                    0f
                },
                animationSpec = MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationLongMs),
                label = "landscapeCoverFlowLyricsProgress",
            )
            // Landscape STANDARD + cloud: player scatters outward, cloud expands from center.
            val landscapeCloudBurstActive =
                landscapeMode &&
                    lyricsCloudAvailable &&
                    !customHorizontalClassicRequested &&
                    !coverFlowCloudExitActive
            val landscapeCloudBurst =
                if (landscapeCloudBurstActive) lyricsPageTransition else 0f
            val landscapeCloudExitProgress =
                maxOf(landscapeCloudBurst, coverFlowCloudExitProgress)
            val landscapeCloudFullyOpen =
                landscapeMode && lyricsCloudRequested && lyricsPageTransition >= 0.999f
            val landscapeCloudScatterPx =
                with(density) { 96.dp.toPx() } * landscapeCloudExitProgress

            val modelLyricsExpanded = classicLyricsExpanded &&
                !landscapeMode &&
                !photoStackLyricsPageEnabled
            val spectrumAllowed = playerPageSpectrumAllowed(
                landscapeMode = landscapeMode,
                lyricsExpanded = lyricsExpanded,
                lyricsTransitionProgress = maxOf(lyricsPageTransition, landscapeCoverFlowLyricsProgress),
            )
            val pageModel = rememberPlayerPageUiModel(
                surfaceState = surfaceState,
                queueState = queueState,
                uiSettings = uiSettings,
                lyricsExpanded = modelLyricsExpanded,
                queueExpanded = queueSheetOpen && !isLandscapeWindow,
                screenHeight = screenHeight,
                screenWidth = screenWidth,
                coverViewportWidth = landscapeCoverSize,
                coverSizeLimit = verticalCoverSizeLimit,
                coverAspectRatio = coverAspectRatio,
                coverSwitching = coverMotionActive,
                spectrumAllowed = spectrumAllowed,
                coverFlowMode = effectiveCoverFlowMode,
                immersiveAllowed = !landscapeMode,
            ) ?: return@BoxWithConstraints
            val previewFrame = pageModel.frameFor(screenHeight * 0.45f)
            val stablePlaybackFrame = pageModel.playbackFrameFor(screenHeight * 0.45f)
            val queueOverlayAlpha by animateFloatAsState(
                targetValue = if (queueSheetOpen && !isLandscapeWindow) 1f else 0f,
                animationSpec = MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationLongMs),
                label = "queueOverlayAlpha",
            )
            val landscapeCoverFlowDecodeTargetCandidate = if (
                landscapeMode &&
                (effectiveCoverFlowMode == PlayerCoverFlowMode.PAUSE_FOLD ||
                    effectiveCoverFlowMode == PlayerCoverFlowMode.RETRO_3D)
            ) {
                CoverDecodeTarget.forCoverFlow(
                    viewportWidthPx = with(density) { screenWidth.toPx() },
                    slotWidthPx = with(density) { previewFrame.cover.width.toPx() },
                    slotHeightPx = with(density) { previewFrame.cover.height.toPx() },
                )
            } else {
                null
            }
            val landscapeCoverFlowDecodeTargetState = remember(
                landscapeMode,
                effectiveCoverFlowMode,
            ) {
                mutableStateOf(landscapeCoverFlowDecodeTargetCandidate)
            }
            val landscapeCoverFlowImmersiveTransitionActive =
                landscapeCoverFlowImmersiveActive ||
                    landscapeCoverFlowImmersiveProgress > ImmersiveProgressEpsilon
            val freezeLandscapeCoverFlowDecodeTarget =
                landscapeCoverFlowImmersiveTransitionActive
            LaunchedEffect(
                landscapeCoverFlowDecodeTargetCandidate,
                freezeLandscapeCoverFlowDecodeTarget,
            ) {
                if (!freezeLandscapeCoverFlowDecodeTarget ||
                    landscapeCoverFlowDecodeTargetState.value == null
                ) {
                    landscapeCoverFlowDecodeTargetState.value =
                        landscapeCoverFlowDecodeTargetCandidate
                }
            }
            val landscapeCoverFlowDecodeTarget = if (freezeLandscapeCoverFlowDecodeTarget) {
                landscapeCoverFlowDecodeTargetState.value
                    ?: landscapeCoverFlowDecodeTargetCandidate
            } else {
                landscapeCoverFlowDecodeTargetCandidate
            }
            val photoStackLyricsPageVisible = photoStackLyricsPageEnabled &&
                photoStackLyricsFrame.lyricsMounted
            val photoStackClassicLyricsPageVisible = photoStackLyricsPageVisible &&
                !lyricsCloudAvailable &&
                !letterLyricsAvailable &&
                !customHorizontalClassicRequested
            val customLayout = if (customLayoutEditing) {
                customLayoutDraft.normalized()
            } else {
                uiSettings.customPlayerLowerLayout.normalized()
            }
            val customPanelHeight = (
                fullHeight - contentPadding.calculateTopPadding() - contentPadding.calculateBottomPadding()
            ).coerceAtLeast(0.dp)
            val customMetrics = customPlayerLayoutMetrics(
                panelHeightDp = customPanelHeight.value,
                coverBaseHeightDp = stablePlaybackFrame.cover.blockHeight.value,
                config = customLayout,
            )
            val customCoverVisible = effectiveCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD &&
                customLayout.isVisible(PlayerLowerComponent.COVER)
            val customCoverAtRest = if (customCoverVisible && customMetrics.coverTopDp != null) {
                val scale = customMetrics.coverVisualScale
                customPlayerCoverFrameAtRest(
                    restCover = stablePlaybackFrame.cover,
                    visualScale = scale,
                    coverTop = customMetrics.coverTopDp.dp,
                    panelWidth = fullWidth,
                    panelHeight = customPanelHeight,
                    xOffsetPermille = effectiveCustomPlayerOffset(
                        customLayout.offsetOf(PlayerLowerComponent.COVER),
                    ).xPermille,
                )
            } else {
                null
            }
            val pinCustomCover = customCoverAtRest != null && !customLayoutEditing
            val customCoverFrame = if (customCoverAtRest == null) {
                previewFrame.cover
            } else {
                lerpCoverFrame(
                    from = customCoverAtRest,
                    to = pageModel.lyricsFrameFor(screenHeight * 0.45f).cover,
                    t = previewFrame.queueProgress,
                )
            }

            val backgroundZoneStop = if (fullHeight.value > 0f) {
                customCoverFrame.zoneStop * (screenHeight.value / fullHeight.value)
            } else {
                customCoverFrame.zoneStop
            }
            // Cover artwork wipes inside CoverSection via DirectionalTrackWipe so video hosts
            // stay mounted on the outgoing layer. Overlay artwork wipe would double-animate.
            // Keep internal wipe on in landscape (null direction → fade). Turning this off would
            // attach playerCoverIncomingWipe and flash alpha=0 for a frame before LaunchedEffect.
            val coverWipeEnabled =
                effectiveCoverFlowMode == PlayerCoverFlowMode.STANDARD ||
                    (effectiveCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD && customCoverVisible)
            val coverArtworkUsesInternalWipe = coverWipeEnabled
            val coverWipeTarget = PlayerCoverWipeVisual(
                song = song,
                cover = customCoverFrame,
                coverColor = appearance.coverColor,
                backgroundMode = lowerBackground,
                backgroundZoneStop = backgroundZoneStop,
                coverDisplayMode = LocalCoverDisplayMode.current,
            )
            val coverWipeState = rememberPlayerCoverWipeState(
                target = coverWipeTarget,
                direction = effectiveTrackWipeDirection,
                enabled = coverWipeEnabled,
                motionEnabled = motionEnabled,
            )
            LaunchedEffect(
                effectiveCoverFlowMode,
                lowerBackground,
                previewFrame.coverFlowStageActive,
                motionEnabled,
                queueState.queue.size,
            ) {
                TrackSwitchPerformance.updateVisualContext(
                    TrackSwitchPerformance.VisualContext(
                    coverFlowMode = effectiveCoverFlowMode.name,
                        lowerBackground = lowerBackground.name,
                        coverFlowStageActive = previewFrame.coverFlowStageActive,
                        motionEnabled = motionEnabled,
                        queueSize = queueState.queue.size,
                    ),
                )
            }

            val coverFlowStageActive = previewFrame.coverFlowStageActive
            val photoStackStageActive = effectiveCoverFlowMode.usesPhotoStack &&
                photoStackLyricsFrame.playbackInputEnabled &&
                previewFrame.photoStack.normalLayerVisible
            val onPlayerNext: () -> Unit = {
                if (coverFlowStageActive) {
                    val target = actions.coverFlowNextTarget()
                    if (target != null) coverFlowNavigation.skipToIndex(target)
                } else if (photoStackStageActive) {
                    val target = actions.coverFlowNextTarget()
                    if (target != null) photoStackNavigation.skipToIndex(target)
                } else {
                    actions.next()
                }
            }
            val onPlayerPrevious: () -> Unit = {
                if (coverFlowStageActive) {
                    val target = actions.coverFlowPreviousTarget()
                    if (target != null) coverFlowNavigation.skipToIndex(target)
                } else if (photoStackStageActive) {
                    val target = actions.coverFlowPreviousTarget()
                    if (target != null) photoStackNavigation.skipToIndex(target)
                } else {
                    actions.previous()
                }
            }
            val externalCoverIncomingWipe: Modifier =
                if (coverArtworkUsesInternalWipe) {
                    Modifier
                } else {
                    Modifier.playerCoverIncomingWipe(
                        state = coverWipeState,
                        target = coverWipeTarget,
                        pendingDirection = effectiveTrackWipeDirection,
                    )
                }
            val lyricsRenderState = remember(
                lyricsSession,
                displayPositionMs,
                progressState.positionRevision,
                effectiveLyricsOffsetMs,
            ) {
                lyricsSession.snapshotAt(
                    positionMs = displayPositionMs,
                    effectiveOffsetMs = effectiveLyricsOffsetMs,
                    positionRevision = progressState.positionRevision,
                )
            }
            val photoStackCaption = if (
                effectiveCoverFlowMode.usesPhotoStack &&
                uiSettings.photoStackImmersiveLyricsEnabled
            ) {
                photoStackImmersiveCaption(
                    song = song,
                    isPlaying = pageModel.isPlaying,
                    lyricsInTitleEnabled = true,
                    renderState = lyricsRenderState,
                    splitEnabled = uiSettings.lyricSplitEnabled,
                )
            } else {
                null
            }
            val landscapeStandardArtworkWidth =
                tabletStandardArtworkLayout?.artworkSizeDp?.dp ?: fullWidth * 0.50f
            val landscapeStandardArtworkHeight =
                tabletStandardArtworkLayout?.artworkSizeDp?.dp ?: fullHeight
            val landscapeStandardArtworkTop =
                tabletStandardArtworkLayout?.artworkTopDp?.dp ?: 0.dp
            val coverSection: @Composable (Modifier, Dp?, Float?) -> Unit =
                { coverModifier, coverStartPaddingOverride, coverFlowProgressOverride ->
                val fullBleedLandscapeStandard = LocalLandscapeStandardCoverFullBleed.current
                val baseFrame = if (coverFlowProgressOverride == null) {
                    previewFrame.copy(
                        cover = when {
                            pinCustomCover -> customCoverFrame
                            customCoverAtRest != null -> customQueueCoverFrameInSlot(customCoverAtRest)
                            else -> previewFrame.cover
                        },
                        gesturesEnabled = previewFrame.gesturesEnabled &&
                            photoStackLyricsFrame.playbackInputEnabled,
                    )
                } else {
                    previewFrame.copy(
                        coverFlowProgress = coverFlowProgressOverride,
                        // Keep the carousel mounted through the fold. At zero progress its
                        // own rail math leaves only the center cover visible.
                        coverFlowStageActive = true,
                        gesturesEnabled = previewFrame.gesturesEnabled &&
                            photoStackLyricsFrame.playbackInputEnabled &&
                            coverFlowProgressOverride > 0.99f,
                    )
                }
                val sectionFrame = if (fullBleedLandscapeStandard) {
                    baseFrame.copy(
                        cover = baseFrame.cover.copy(
                            width = landscapeStandardArtworkWidth,
                            height = landscapeStandardArtworkHeight,
                            startPadding = 0.dp,
                            topPadding = 0.dp,
                            blockHeight = landscapeStandardArtworkHeight,
                            particleInfoTopPadding = 0.dp,
                            letterboxAlpha = 0f,
                            zoneStop = 0.50f,
                        ),
                    )
                } else {
                    baseFrame
                }
                NowPlayingCoverSection(
                    song = pageModel.song,
                    queue = pageModel.queue,
                    currentIndex = pageModel.currentIndex,
                    frame = sectionFrame,
                    coverColor = appearance.coverColor,
                    contentColors = playerUiColors,
                    lowerBackground = lowerBackground,
                    artworkJunction = appearance.artworkJunction,
                    seekState = seekState,
                    isPlaying = pageModel.isPlaying,
                    photoStackImmersiveCaption = photoStackCaption,
                    coverFlowMode = effectiveCoverFlowMode,
                    videoAlbumCoverEnabled = uiSettings.videoAlbumCoverEnabled &&
                        (!landscapeMode || uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD) &&
                        !lyricsExpanded &&
                        !(queueSheetOpen && !isLandscapeWindow),
                    musicVideoState = surfaceState.videoState,
                    attachMusicVideoOutput = actions.attachMusicVideoOutput,
                    detachMusicVideoOutput = actions.detachMusicVideoOutput,
                    trackSkipDirection = effectiveTrackWipeDirection,
                    lyricsExpanded = classicLyricsExpanded && !photoStackLyricsPageEnabled,
                    coverSwipeEnabled = effectiveCoverFlowMode != PlayerCoverFlowMode.CUSTOM_STANDARD ||
                        customLayout.coverSwipeEnabled,
                    coverShadowEnabled = effectiveCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD &&
                        customLayout.coverShadow,
                    coverShadowStrength = if (
                        effectiveCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD
                    ) {
                        customLayout.coverShadowStrengthPercent / 100f
                    } else {
                        1f
                    },
                    suppressArtworkScrim = fullBleedLandscapeStandard,
                    onCoverAspectRatioChanged = { coverAspectRatio = it },
                    onCloseLyrics = { lyricsExpanded = false },
                    onCloseQueue = { queueSheetOpen = false },
                    onCoverClick = when {
                        effectiveCoverFlowMode.usesPhotoStack && effectiveImmersiveLower ->
                            actions.togglePlay
                        effectiveCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD &&
                            customLayout.coverTapPlayPause ->
                            actions.togglePlay
                        else -> null
                    },
                    onPlayQueueIndex = { index ->
                        TrackSwitchPerformance.armTrigger("queue-select")
                        actions.playQueueIndex(index)
                    },
                    onPrevious = actions.previous,
                    onNext = actions.next,
                    onCoverLongPress = if (
                        effectiveCoverFlowMode.usesPhotoStack && effectiveImmersiveLower
                    ) {
                        actions.toggleImmersiveLower
                    } else {
                        { modalState.openActionMenu(song) }
                    },
                    onCoverMotionActiveChanged = { coverMotionActive = it },
                    coverFlowNavigation = coverFlowNavigation,
                    photoStackNavigation = photoStackNavigation,
                    screenWidth = if (fullBleedLandscapeStandard) {
                        landscapeStandardArtworkWidth
                    } else {
                        screenWidth
                    },
                    standardCoverRequestWidth = if (fullBleedLandscapeStandard) {
                        landscapeStandardArtworkWidth
                    } else {
                        stablePlaybackFrame.cover.width
                    },
                    standardCoverRequestHeight = if (fullBleedLandscapeStandard) {
                        landscapeStandardArtworkHeight
                    } else {
                        stablePlaybackFrame.cover.height
                    },
                    stripSongTitleParentheses = uiSettings.stripSongTitleParentheses,
                    coverDecodeTargetOverride = landscapeCoverFlowDecodeTarget,
                    coverFlowGesturesEnabledOverride = if (
                        landscapeCoverFlowImmersiveTransitionActive
                    ) {
                        false
                    } else {
                        null
                    },
                    coverStartPaddingOverride = coverStartPaddingOverride,
                    sharedCoverWipeState = if (coverArtworkUsesInternalWipe) coverWipeState else null,
                    sharedCoverWipeTarget = if (coverArtworkUsesInternalWipe) coverWipeTarget else null,
                    modifier = coverModifier,
                )
            }

            NowPlayingBackground(
                coverColor = appearance.coverColor,
                albumArtUri = song.albumArtUri,
                mode = lowerBackground,
                sceneKey = song.id,
                coverZoneStop = backgroundZoneStop,
                artworkGradientSolidOnly = effectiveCoverFlowMode.usesPhotoStack,
                modifier = Modifier.fillMaxSize(),
            )
            if (!landscapeMode) {
                OutgoingCoverBackgroundWipe(
                    state = coverWipeState,
                    target = coverWipeTarget,
                    pendingDirection = effectiveTrackWipeDirection,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            val seekToLyricMs: (Int) -> Unit = remember(effectiveLyricsOffsetMs, actions) {
                { lyricTimeMs ->
                    actions.seekToMs(LyricsTiming.seekPositionMs(lyricTimeMs, effectiveLyricsOffsetMs))
                }
            }
            if (lyricsCloudAvailable && (lyricsCloudRequested || lyricsPageTransition > 0f)) {
                val cloudColors = rememberLyricsContentColors(
                    appearance.contentColors,
                    uiSettings.lyricsPageTextColorMode,
                )
                LyricsCloudPanel(
                    renderState = lyricsRenderState,
                    isPlaying = surfaceState.isPlaying,
                    isVisible = lyricsCloudRequested ||
                        (photoStackLyricsPageEnabled && lyricsPageTransition > 0.001f),
                    colors = cloudColors,
                    onLineClick = seekToLyricMs,
                    bilingualDisplayMode = uiSettings.lyricsBilingualDisplayMode,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .padding(top = landscapeTopPadding)
                        .photoStackLyricsInputEnabled(
                            enabled = !photoStackLyricsPageEnabled ||
                                photoStackLyricsFrame.lyricsInputEnabled,
                        )
                        .graphicsLayer {
                            if (photoStackLyricsPageEnabled) {
                                translationX = with(density) { fullWidth.toPx() } *
                                    (1f - lyricsPageTransition)
                                alpha = lyricsPageTransition
                            } else if (landscapeCloudBurstActive || coverFlowCloudExitActive) {
                                val t = landscapeCloudExitProgress
                                val scale = 0.88f + 0.12f * t
                                scaleX = scale
                                scaleY = scale
                                alpha = t
                            }
                        },
                )
            }

            if (horizontalClassicMounted && (customHorizontalClassicRequested || lyricsPageTransition > 0f)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val widthPx = with(density) { fullWidth.toPx() }
                            translationX = widthPx *
                                horizontalLyricsPageIncomingFraction(lyricsPageTransition)
                            clip = true
                        },
                ) {
                    HorizontalClassicLyricsPage(
                        pageModel = pageModel,
                        uiSettings = uiSettings,
                        surfaceState = surfaceState,
                        song = song,
                        lyricsRenderState = lyricsRenderState,
                        autoContentColors = appearance.contentColors,
                        colors = playerUiColors,
                        hifiBadgeColors = appearance.hifiBadgeColors,
                        lowerBackground = lowerBackground,
                        seekState = seekState,
                        actions = actions,
                        contentPadding = contentPadding,
                        onOpenEqualizer = onOpenEqualizer,
                        onOpenQueue = openPlaybackQueue,
                    )
                }
            }

            if (!photoStackLyricsPageEnabled || photoStackLyricsFrame.playbackMounted) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .photoStackLyricsInputEnabled(
                        enabled = !photoStackLyricsPageEnabled ||
                            photoStackLyricsFrame.playbackInputEnabled,
                    )
                    .graphicsLayer {
                        val widthPx = with(density) { fullWidth.toPx() }
                        translationX = when {
                            photoStackLyricsPageEnabled -> widthPx *
                                photoStackLyricsFrame.playbackTranslationFraction
                            letterLyricsAvailable -> 0f
                            useVerticalCloudSplit ||
                                landscapeCloudBurstActive ||
                                coverFlowCloudExitActive -> 0f
                            else -> widthPx *
                                horizontalLyricsPageOutgoingFraction(lyricsPageTransition)
                        }
                        clip = translationX != 0f
                        if (photoStackLyricsPageEnabled) {
                            alpha = photoStackLyricsFrame.playbackAlpha
                        }
                    },
            ) {
                ParticleCoverPlayerLayer(
                    song = pageModel.song,
                    frame = previewFrame,
                    seekState = seekState,
                    screenWidth = fullWidth,
                    screenHeight = fullHeight,
                    contentPadding = contentPadding,
                    motionEnabled = motionEnabled,
                    coverColor = appearance.coverColor,
                    tuning = uiSettings.particleCoverTuning,
                    onAspectRatioChanged = { coverAspectRatio = it },
                    onMotionActiveChanged = { coverMotionActive = it },
                )

            if (landscapeCloudFullyOpen) {
                // Cloud owns the surface after the burst finishes; drop the player host.
            } else if (
                landscapePlan != null &&
                !customHorizontalClassicRequested
            ) {
                NowPlayingLandscapeStage(
                    song = song,
                    surfaceState = surfaceState,
                    playerSurfaceSettings = uiSettings.playerSurface,
                    lyricsSettings = uiSettings.lyrics,
                    appearance = appearance,
                    playerUiColors = playerUiColors,
                    lowerBackground = lowerBackground,
                    pageModel = pageModel,
                    previewFrame = previewFrame,
                    landscapePlan = landscapePlan,
                    landscapeGeometry = checkNotNull(landscapeGeometry),
                    landscapeCoverSize = checkNotNull(landscapeCoverSize),
                    landscapeEdgePadding = landscapeEdgePadding,
                    landscapeTopPadding = landscapeTopPadding,
                    adaptiveLandscapeStandardArtwork = adaptiveLandscapeStandardArtwork,
                    tabletStandardArtworkLayout = tabletStandardArtworkLayout,
                    landscapeStandardArtworkWidth = landscapeStandardArtworkWidth,
                    landscapeStandardArtworkHeight = landscapeStandardArtworkHeight,
                    landscapeStandardArtworkTop = landscapeStandardArtworkTop,
                    screenWidth = screenWidth,
                    contentPadding = contentPadding,
                    motionEnabled = motionEnabled,
                    classicLyricsExpanded = classicLyricsExpanded,
                    landscapeCoverFlowLyricsTransitionActive = landscapeCoverFlowLyricsTransitionActive,
                    landscapeCoverFlowLyricsProgress = landscapeCoverFlowLyricsProgress,
                    landscapeCoverFlowImmersiveActive = landscapeCoverFlowImmersiveActive,
                    landscapeCoverFlowImmersiveProgress = landscapeCoverFlowImmersiveProgress,
                    landscapeCoverFlowImmersiveTransitionActive = landscapeCoverFlowImmersiveTransitionActive,
                    coverFlowCloudExitVisible = coverFlowCloudExitVisible,
                    coverFlowCloudExitProgress = coverFlowCloudExitProgress,
                    coverFlowCloudExitStyle = coverFlowCloudExitStyle,
                    landscapeCloudExitProgress = landscapeCloudExitProgress,
                    landscapeCloudScatterPx = landscapeCloudScatterPx,
                    effectiveTrackWipeDirection = effectiveTrackWipeDirection,
                    externalCoverIncomingWipe = externalCoverIncomingWipe,
                    coverFlowNavigation = coverFlowNavigation,
                    lyricsRenderState = lyricsRenderState,
                    seekState = seekState,
                    seekToLyricMs = seekToLyricMs,
                    actions = actions,
                    onPlayerPrevious = onPlayerPrevious,
                    onPlayerNext = onPlayerNext,
                    onOpenEqualizer = onOpenEqualizer,
                    openPlaybackQueue = openPlaybackQueue,
                    onOpenLyrics = { lyricsExpanded = true },
                    onEnterLandscapeCoverFlowImmersive = { landscapeCoverFlowImmersive = true },
                    onOpenSongActionMenu = modalState::openActionMenu,
                    onAspectRatioChanged = { coverAspectRatio = it },
                    coverSection = coverSection,
                )
            } else if (effectiveCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD) {
                CustomPlayerPagePanel(
                    config = customLayout,
                    coverBaseHeightDp = stablePlaybackFrame.cover.blockHeight.value,
                    queueProgress = previewFrame.queueProgress,
                    coverContent = { _ ->
                        coverSection(
                            Modifier.then(externalCoverIncomingWipe),
                            null,
                            null,
                        )
                    },
                    surfaceState = surfaceState,
                    activeSong = song,
                    lyricsRenderState = lyricsRenderState,
                    autoContentColors = appearance.contentColors,
                    colors = playerUiColors,
                    hifiBadgeColors = appearance.hifiBadgeColors,
                    playerPageTextColorMode = uiSettings.playerPageTextColorMode,
                    lowerBackground = lowerBackground,
                    seekState = seekState,
                    lyricsTextColorMode = uiSettings.lyricsPageTextColorMode,
                    bilingualDisplayMode = uiSettings.lyricsBilingualDisplayMode,
                    stripSongTitleParentheses = uiSettings.stripSongTitleParentheses,
                    playerInfoVisibility = uiSettings.playerInfoVisibility,
                    hiResBadgeAppearance = uiSettings.hiResBadgeAppearance,
                    playbackTuning = surfaceState.playbackTuning,
                    spectrumEnabled = previewFrame.spectrumEnabled,
                    trackSkipDirection = effectiveTrackWipeDirection,
                    trackWipeMotionEnabled = motionEnabled,
                    onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                    onPrevious = onPlayerPrevious,
                    onTogglePlay = actions.togglePlay,
                    onNext = onPlayerNext,
                    onOpenLyrics = { lyricsExpanded = true },
                    onOpenQueue = openPlaybackQueue,
                    isEditing = customLayoutEditing,
                    selectedComponent = customLayoutSelectedComponent,
                    onEnterEditMode = {
                        if (!landscapeMode) {
                            customLayoutDraft = uiSettings.customPlayerLowerLayout
                                .copy(freeformEnabled = true)
                                .normalized()
                            customLayoutSelectedComponent = PlayerLowerComponent.COVER
                            customLayoutEditing = true
                        }
                    },
                    onSelectComponent = { customLayoutSelectedComponent = it },
                    onEditConfigChange = { transform ->
                        customLayoutDraft = transform(customLayoutDraft).normalized()
                    },
                    onSaveEdit = {
                        customLayoutDraft = snapCustomPlayerLayoutOffsets(customLayoutDraft)
                        uiSettings.updateCustomPlayerLowerLayout(customLayoutDraft)
                        customLayoutEditing = false
                    },
                    onCancelEdit = {
                        customLayoutDraft = uiSettings.customPlayerLowerLayout.normalized()
                        customLayoutEditing = false
                    },
                    onResetEdit = {
                        customLayoutDraft = PlayerLowerLayoutConfig.Default.copy(freeformEnabled = true)
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                )
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                ) {
                    coverSection(
                        Modifier
                            .then(externalCoverIncomingWipe)
                            .graphicsLayer {
                                translationY = if (useVerticalCloudSplit) {
                                    -with(density) { fullHeight.toPx() } * 1.1f * lyricsPageTransition
                                } else {
                                    0f
                                }
                            },
                        null,
                        null,
                    )
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationY = if (useVerticalCloudSplit) {
                                    with(density) { fullHeight.toPx() } * 1.1f * lyricsPageTransition
                                } else {
                                    0f
                                }
                            },
                    ) {
                        val actualFrame = pageModel.frameFor(maxHeight)
                        PlayerLowerPanelSection(
                            surfaceState = surfaceState,
                            activeSong = song,
                            lyricsRenderState = lyricsRenderState,
                            autoContentColors = appearance.contentColors,
                            colors = playerUiColors,
                            hifiBadgeColors = appearance.hifiBadgeColors,
                            playerPageTextColorMode = uiSettings.playerPageTextColorMode,
                            lowerBackground = lowerBackground,
                            lower = actualFrame.lower,
                            seekState = seekState,
                            immersiveLower = effectiveImmersiveLower,
                            lyricsPageOpen = classicLyricsExpanded,
                            lyricsPageImmersive = uiSettings.lyricsPageImmersive,
                            lyricsTextColorMode = uiSettings.lyricsPageTextColorMode,
                            lyricsAlignment = uiSettings.lyricsPageAlignment,
                            lyricsFontSizeSp = uiSettings.lyricsPageFontSizeSp,
                            lyricsTranslationFontSizeSp = uiSettings.lyricsPageTranslationFontSizeSp,
                            lyricsLineSpacingDp = uiSettings.lyricsPageLineSpacingDp,
                            lyricsCurrentLinePositionPercent = uiSettings.lyricsCurrentLinePositionPercent,
                            lyricsWordAnimationPreset = uiSettings.lyricsWordAnimationPreset,
                            lyricsBilingualDisplayMode = uiSettings.lyricsBilingualDisplayMode,
                            stripSongTitleParentheses = uiSettings.stripSongTitleParentheses,
                            playerInfoVisibility = uiSettings.playerInfoVisibility,
                            hiResBadgeAppearance = uiSettings.hiResBadgeAppearance,
                            playbackTuning = surfaceState.playbackTuning,
                            spectrumEnabled = actualFrame.spectrumEnabled,
                            trackSkipDirection = effectiveTrackWipeDirection,
                            trackWipeMotionEnabled = motionEnabled,
                            photoStackVisualScale = actualFrame.photoStack.visualScale,
                            onCyclePlaybackQueueMode = actions.cyclePlaybackQueueMode,
                            onPrevious = onPlayerPrevious,
                            onTogglePlay = actions.togglePlay,
                            onNext = onPlayerNext,
                            onSeekToMs = actions.seekToMs,
                            onToggleImmersive = actions.toggleImmersiveLower,
                            onToggleLyricsPageImmersive = actions.toggleLyricsPageImmersive,
                            onOpenEqualizer = onOpenEqualizer,
                            onOpenLyrics = { lyricsExpanded = true },
                            onOpenQueue = openPlaybackQueue,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            }
            }
            NowPlayingSecondaryOverlays(
                song = song,
                surfaceState = surfaceState,
                queueState = queueState,
                lyricsSettings = uiSettings.lyrics,
                lyricsRenderState = lyricsRenderState,
                pageModel = pageModel,
                previewFrame = previewFrame,
                customCoverAtRest = customCoverAtRest,
                customCoverFrame = customCoverFrame,
                seekState = seekState,
                playerUiColors = playerUiColors,
                fullWidth = fullWidth,
                screenHeight = screenHeight,
                contentPadding = contentPadding,
                letterLyricsAvailable = letterLyricsAvailable,
                letterLyricsRequested = letterLyricsRequested,
                lyricsPageTransition = lyricsPageTransition,
                photoStackLyricsPageEnabled = photoStackLyricsPageEnabled,
                photoStackLyricsFrame = photoStackLyricsFrame,
                photoStackClassicLyricsPageVisible = photoStackClassicLyricsPageVisible,
                isLandscapeWindow = isLandscapeWindow,
                queueOverlayAlpha = queueOverlayAlpha,
                queueSheetOpen = queueSheetOpen,
                queueListState = queueListState,
                onDismissQueueSheet = { queueSheetOpen = false },
                seekToLyricMs = seekToLyricMs,
                actions = actions,
                onPlayerPrevious = onPlayerPrevious,
                onPlayerNext = onPlayerNext,
                onOpenEqualizer = onOpenEqualizer,
                openPlaybackQueue = openPlaybackQueue,
            )

            // No external OutgoingCoverArtworkWipe: disabled wipe themes raced a solid SongCover
            // frame on track change (particle classic lyrics). STANDARD/CUSTOM wipe in CoverSection.
        }

        MicaSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = HifiSpacing.xl)
                .then(
                    if (playerOverlayOpen) Modifier.clearAndSetSemantics { } else Modifier,
                ),
        )

        NowPlayingModalSheetsHost(
            song = song,
            library = library,
            playlistStore = playlistStore,
            surfaceState = surfaceState,
            queueState = queueState,
            queueSheetOpen = queueSheetOpen,
            onDismissQueueSheet = { queueSheetOpen = false },
            queueListState = queueListState,
            sleepTimer = sleepTimer,
            actions = actions,
            lyricsSettings = uiSettings.lyrics,
            lyricsOffsetStore = lyricsOffsetStore,
            songLyricsOffsetMs = songLyricsOffsetMs,
            playerUiColors = playerUiColors,
            isLandscapeWindow = isLandscapeWindow,
            modalState = modalState,
            snackbarHostState = snackbarHostState,
            onOpenSongDetail = onOpenSongDetail,
            onBrowseArtist = onBrowseArtist,
            onBrowseAlbum = onBrowseAlbum,
        )
    }
}

internal fun lyricsCloudUsesVerticalSplit(mode: com.mica.music.data.PlayerCoverFlowMode): Boolean =
    mode == com.mica.music.data.PlayerCoverFlowMode.STANDARD || mode.usesCoverFlowStage

internal fun usesHorizontalClassicLyricsPage(
    mode: com.mica.music.data.PlayerCoverFlowMode,
    lyricsCloudAvailable: Boolean,
    letterLyricsAvailable: Boolean = false,
): Boolean = mode.usesHorizontalLyricsPage && !lyricsCloudAvailable && !letterLyricsAvailable

/** 新页从右入：progress 0 在屏外右侧，1 停在终点。 */
internal fun horizontalLyricsPageIncomingFraction(progress: Float): Float =
    1f - progress.coerceIn(0f, 1f)

/** 旧页向左出：progress 0 在原位，1 完全移出左侧。 */
internal fun horizontalLyricsPageOutgoingFraction(progress: Float): Float =
    -progress.coerceIn(0f, 1f)

private fun playerStatusBarUsesDarkIcons(
    coverColor: Color,
    lowerBackground: PlayerLowerBackgroundMode,
    darkTheme: Boolean,
): Boolean {
    if (lowerBackground == PlayerLowerBackgroundMode.THEME) return !darkTheme
    return coverColor.relativeLuminance() > 0.35f
}

@Composable
private fun rememberTrackTransitionStatusBarIcons(
    targetValue: Boolean,
    delayForTrackTransition: Boolean,
): Boolean {
    if (!delayForTrackTransition) return targetValue

    var delayedValue by remember { mutableStateOf(targetValue) }
    LaunchedEffect(targetValue) {
        if (delayedValue != targetValue) {
            // Keep WindowManager relayout outside the 320 ms track wipe's critical frames.
            delay(MicaMotion.DurationMediumMs.toLong())
            delayedValue = targetValue
        }
    }
    return delayedValue
}
