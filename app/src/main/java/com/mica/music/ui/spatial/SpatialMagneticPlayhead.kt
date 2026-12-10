package com.mica.music.ui.spatial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.mica.music.data.AppUiSettings
import com.mica.music.data.LyricsPageAlignment
import com.mica.music.data.LyricsSession
import com.mica.music.data.LyricsTiming
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlayerCoverFlowMode
import com.mica.music.data.PlayerLowerBackgroundMode
import com.mica.music.data.Song
import com.mica.music.data.SongLyricsOffsetStore
import com.mica.music.data.SongTitleDisplay
import com.mica.music.data.SpatialCoverFrameStyle
import com.mica.music.imaging.CoverDecodeTarget
import com.mica.music.playback.PlaybackProgressState
import com.mica.music.playback.PlaybackQueueState
import com.mica.music.playback.PlaybackSurfaceState
import com.mica.music.playback.SleepTimerController
import com.mica.music.ui.components.rememberSongWithLyrics
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.screens.ExpandedLyricsPanel
import com.mica.music.ui.screens.NowPlayingActions
import com.mica.music.ui.theme.NowPlayingBackground
import com.mica.music.ui.theme.PlayerContentColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 全站唯一物理实体（#magnetic-playhead）：
 * - LIST 态滚动时：离散模式（IN_FLOW / DOCK_TOP / DOCK_BOTTOM）由 derivedStateOf 仅在跨界时触发重组；
 *   连续像素 Y 坐标在 graphicsLayer 阶段直接读取，进度扫光与 1.5dp 进度线在 drawBehind 阶段读取，实现滚动/播放零重组！
 * - PLAYER / LYRICS / THEME_EDIT：平滑形变为全屏播放台、左对齐全屏歌词页、0.72× 实时编辑舞台。
 */
@Composable
internal fun SpatialMagneticPlayhead(
    library: MusicLibrary,
    surfaceState: PlaybackSurfaceState,
    progressStateProvider: () -> PlaybackProgressState,
    queueState: PlaybackQueueState,
    sleepTimer: SleepTimerController,
    actions: NowPlayingActions,
    uiSettings: AppUiSettings,
    coverColor: Color,
    playheadLayer: PlayheadLayer,
    slotSource: SpatialScrollSlotSource?,
    topEdgePx: Float,
    dockBottomYPx: Float,
    viewportHeightPx: Float,
    pickerOpen: Boolean,
    forceUndockToBottom: Boolean,
    statusBarTop: Dp,
    navBarBottom: Dp,
    predictiveBackProgress: Float?,
    onJumpBackToSlot: (() -> Unit)?,
    onLayerChange: (PlayheadLayer) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenTuning: () -> Unit,
    onOpenLyricsOffset: () -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onShareSong: (Song) -> Unit,
    onOpenSongInfo: (Song) -> Unit,
    onEditTags: (Song) -> Unit,
    onRequestDeleteSong: (Song) -> Unit,
    modifier: Modifier = Modifier,
) {
    val summarySong = surfaceState.currentSong ?: return
    val palette = LocalSpatialPalette.current
    val motionEnabled = rememberMicaMotionEnabled()
    val density = LocalDensity.current
    val context = LocalContext.current

    // 水合当前曲目歌词（遵循 pitfalls.md §2：仅缓存歌词载荷，不吞掉异步元数据）
    val nextSong = queueState.queue.getOrNull(queueState.currentIndex + 1)
    val song = rememberSongWithLyrics(library, summarySong, nextSong, uiSettings.lyricsSlotPriority)

    // 单曲 + 全局歌词偏移
    val lyricsOffsetStore = remember(context) { SongLyricsOffsetStore.get(context) }
    val songLyricsOffsetMs by remember(song.id, song.mediaUri, song.source) {
        lyricsOffsetStore.observe(song)
    }.collectAsState(initial = 0)
    val effectiveLyricsOffsetMs = LyricsTiming.effectiveOffsetMs(uiSettings.globalLyricsOffsetMs, songLyricsOffsetMs)

    // 复用现网统一 LyricsSession
    val lyricsSession = remember(song.id, song.lyricsDocument) {
        LyricsSession(song.lyricsDocument)
    }

    // 定时轮询播放进度
    val isPlaying = surfaceState.playbackStatus.showsPauseAction
    LaunchedEffect(isPlaying, playheadLayer) {
        if (!isPlaying && playheadLayer == PlayheadLayer.LIST) return@LaunchedEffect
        while (true) {
            actions.syncPosition()
            delay(if (playheadLayer == PlayheadLayer.LYRICS) 80L else 220L)
        }
    }

    val progressFractionProvider: () -> Float = remember(progressStateProvider, song.durationSec) {
        {
            val p = progressStateProvider()
            val dur = p.durationMs.takeIf { it > 0 } ?: (song.durationSec * 1000).coerceAtLeast(1)
            (p.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }
    }

    // 离散吸附模式（仅在跨顶/底边界或弹层开关时变化，滚动期间绝不重组！）
    val dockPolicy = uiSettings.spatialDockPolicy
    val discretePlacement by remember(
        slotSource,
        topEdgePx,
        dockBottomYPx,
        viewportHeightPx,
        dockPolicy,
        pickerOpen,
        forceUndockToBottom,
    ) {
        derivedStateOf {
            val obs = slotSource?.observe() ?: ActiveSlotObservation.None
            val raw = computeListPlayheadPlacement(
                slot = obs,
                topEdgePx = topEdgePx,
                dockBottomYPx = dockBottomYPx,
                viewportHeightPx = viewportHeightPx,
                dockPolicy = dockPolicy,
                pickerOpen = pickerOpen,
                forceUndockToBottom = forceUndockToBottom,
            )
            // 抹平连续 yPx（仅保留离散目标用于非 IN_FLOW 补间），防止 IN_FLOW 滚动引发重组
            val discreteY = if (raw.mode == PlayheadDockMode.IN_FLOW) Float.NaN else raw.yPx
            raw.copy(yPx = discreteY)
        }
    }

    // 仅在停靠态或播放页时按需派生当前歌词行文本（同一句内绝不触发重组！）
    val needInlineLyric = playheadLayer == PlayheadLayer.PLAYER ||
        (playheadLayer == PlayheadLayer.LIST && discretePlacement.isDocked)
    val currentLyricMainText by remember(lyricsSession, effectiveLyricsOffsetMs, needInlineLyric, song.lyricsLoaded) {
        derivedStateOf {
            if (!needInlineLyric) {
                null
            } else {
                val p = progressStateProvider()
                val snap = lyricsSession.snapshotAt(
                    positionMs = p.positionMs,
                    effectiveOffsetMs = effectiveLyricsOffsetMs,
                    positionRevision = p.positionRevision,
                )
                snap.lyrics.getOrNull(snap.activeLineIndex)?.text?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
    }

    val cueLabel = formatTrackCueIndex(queueState.currentIndex.coerceAtLeast(0))
    val displayTitle = remember(song.title, uiSettings.stripSongTitleParentheses) {
        SongTitleDisplay.displayTitle(song.title, uiSettings.stripSongTitleParentheses)
    }

    // C3 3D 翻面状态
    var isFlipped by remember(song.id) { mutableStateOf(false) }
    LaunchedEffect(playheadLayer) {
        if (playheadLayer != PlayheadLayer.PLAYER) isFlipped = false
    }
    val flipDegrees by animateFloatAsState(
        targetValue = if (isFlipped) 180f else 0f,
        animationSpec = MicaMotion.tweenFloat(motionEnabled, 440),
        label = "c3FlipDegrees",
    )

    // 4 态核心连续进度
    val animatedExpand by animateFloatAsState(
        targetValue = if (playheadLayer == PlayheadLayer.LIST) 0f else 1f,
        animationSpec = MicaMotion.tweenFloat(
            motionEnabled,
            if (playheadLayer == PlayheadLayer.LIST) 260 else 360,
        ),
        label = "playheadExpand",
    )
    val animatedLyrics by animateFloatAsState(
        targetValue = if (playheadLayer == PlayheadLayer.LYRICS) 1f else 0f,
        animationSpec = MicaMotion.tweenFloat(motionEnabled, 320),
        label = "playheadLyrics",
    )
    val animatedEditStage by animateFloatAsState(
        targetValue = if (playheadLayer == PlayheadLayer.THEME_EDIT) 1f else 0f,
        animationSpec = MicaMotion.tweenFloat(motionEnabled, 340),
        label = "playheadEditStage",
    )

    var pullDownFraction by remember { mutableFloatStateOf(0f) }
    val activePullBack = when {
        predictiveBackProgress != null && playheadLayer == PlayheadLayer.PLAYER -> predictiveBackProgress
        pullDownFraction > 0f && playheadLayer == PlayheadLayer.PLAYER -> pullDownFraction
        else -> 0f
    }
    val expandProgress = (animatedExpand * (1f - activePullBack)).coerceIn(0f, 1f)

    // 磁吸行 Y 坐标状态机（零首帧竞态）：
    // - lastRenderedYRef 始终记录真实绘制的像素 Y，杜绝跨界切态时从陈旧 dockBottomYPx 起点弹飞；
    // - IN_FLOW 自然滑入顶/底边（distance <= snapThreshold）时瞬时磁吸锁位，绝不消失或从底部升起；
    // - 切表 / 点击新歌 / YIELD_HIDDEN / UNDOCK_TO_BOTTOM / 单向底吸跨顶跳底 时在绘制首帧即锁住 startY，
    //   再由 LaunchedEffect 接管平滑补间，杜绝 LaunchedEffect 滞后一帧导致的底部闪跳。
    val lastRenderedYRef = remember { floatArrayOf(Float.NaN) }
    val lastSettledModeRef = remember { arrayOf<PlayheadDockMode?>(null) }
    val playheadYAnim = remember { Animatable(dockBottomYPx) }
    var animRunning by remember { mutableStateOf(false) }
    val transitionKey = remember(discretePlacement.mode, discretePlacement.yPx, song.id, slotSource) {
        arrayOf<Any?>(discretePlacement.mode, discretePlacement.yPx, song.id, slotSource)
    }
    var settledKey by remember { mutableStateOf<Array<Any?>?>(null) }
    val snapThresholdPx = with(density) { 56.dp.toPx() }

    LaunchedEffect(transitionKey) {
        val newMode = discretePlacement.mode
        val prevMode = lastSettledModeRef[0]
        lastSettledModeRef[0] = newMode

        val liveY = if (newMode == PlayheadDockMode.IN_FLOW) {
            val obs = slotSource?.observe() ?: ActiveSlotObservation.None
            computeListPlayheadPlacement(
                slot = obs,
                topEdgePx = topEdgePx,
                dockBottomYPx = dockBottomYPx,
                viewportHeightPx = viewportHeightPx,
                dockPolicy = dockPolicy,
                pickerOpen = pickerOpen,
                forceUndockToBottom = forceUndockToBottom,
            ).yPx
        } else {
            discretePlacement.yPx
        }

        val startY = if (prevMode == null || lastRenderedYRef[0].isNaN()) liveY else lastRenderedYRef[0]
        val shouldAnim = motionEnabled && shouldAnimatePlayheadYTransition(
            previousMode = prevMode,
            newMode = newMode,
            startYPx = startY,
            targetYPx = liveY,
            snapThresholdPx = snapThresholdPx,
        )

        if (shouldAnim) {
            playheadYAnim.snapTo(startY)
            animRunning = true
            settledKey = transitionKey
            val durMs = if (newMode == PlayheadDockMode.UNDOCK_TO_BOTTOM) 240 else 260
            try {
                playheadYAnim.animateTo(
                    targetValue = liveY,
                    animationSpec = MicaMotion.tweenFloat(enabled = true, durationMs = durMs),
                )
                lastRenderedYRef[0] = liveY
            } finally {
                animRunning = false
            }
        } else {
            animRunning = false
            playheadYAnim.snapTo(liveY)
            lastRenderedYRef[0] = liveY
            settledKey = transitionKey
        }
    }

    // 吸附态横滑切歌位移
    var dockSwipeOffsetPx by remember { mutableFloatStateOf(0f) }

    val sleepTick = sleepTimer.displayTick
    val sleepTimerLabel = remember(sleepTimer.isActive, sleepTick) {
        if (!sleepTimer.isActive) "关闭"
        else formatSpatialClock(((sleepTimer.remainingMs / 1000L).toInt().coerceAtLeast(0)) * 1000)
    }
    val tuning = surfaceState.playbackTuning
    val tuningActive = abs(tuning.speed - 1f) > 0.01f || abs(tuning.pitchSemitones) > 0.05f
    val tuningLabel = remember(tuning.speed, tuning.pitchSemitones) {
        val pitchInt = tuning.pitchSemitones.roundToInt()
        val pitchStr = if (pitchInt > 0) "+$pitchInt" else "$pitchInt"
        "%.2fx · %s".format(tuning.speed, pitchStr)
    }
    val offsetLabel = remember(effectiveLyricsOffsetMs) {
        if (effectiveLyricsOffsetMs > 0) "+$effectiveLyricsOffsetMs ms" else "$effectiveLyricsOffsetMs ms"
    }

    val useCustomBg = uiSettings.playerLowerBackground != PlayerLowerBackgroundMode.THEME
    val isPolaroid = uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.PHOTO_STACK
    val insetCoverBorder = uiSettings.spatialCoverFrameStyle == SpatialCoverFrameStyle.INSET_BORDER

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullWidthPx = with(density) { maxWidth.toPx() }
        val fullHeightPx = with(density) { maxHeight.toPx() }
        val rowHeightPx = with(density) { SpatialTrackRowHeight.toPx() }
        val statusTopPx = with(density) { statusBarTop.toPx() }
        val navBottomPx = with(density) { navBarBottom.toPx() }
        val editShiftYPx = with(density) { 18.dp.toPx() }
        val pullShiftYPx = with(density) { 26.dp.toPx() }

        val containerHeightPx = lerp(rowHeightPx, fullHeightPx, expandProgress)
        val containerScale = lerp(1f, 0.72f, animatedEditStage) * (1f - 0.08f * activePullBack)

        // 共享封面矩形插值
        val rowCoverSizePx = with(density) { 44.dp.toPx() }
        val rowCoverX = with(density) { 18.dp.toPx() }
        val rowCoverY = with(density) { 10.dp.toPx() }

        val playerCoverSizePx = minOf(
            with(density) { 268.dp.toPx() },
            fullWidthPx - with(density) { 88.dp.toPx() },
            (fullHeightPx - statusTopPx - navBottomPx) * 0.38f,
        ).coerceAtLeast(with(density) { 168.dp.toPx() })
        val playerCoverX = (fullWidthPx - playerCoverSizePx) * 0.5f
        val playerCoverY = statusTopPx + with(density) { 64.dp.toPx() }

        val lyricsCoverX = with(density) { 18.dp.toPx() }
        val lyricsCoverY = statusTopPx + with(density) { 14.dp.toPx() }

        val coverX = lerp(rowCoverX, lerp(playerCoverX, lyricsCoverX, animatedLyrics), expandProgress)
        val coverY = lerp(rowCoverY, lerp(playerCoverY, lyricsCoverY, animatedLyrics), expandProgress)
        val coverSize = lerp(rowCoverSizePx, lerp(playerCoverSizePx, rowCoverSizePx, animatedLyrics), expandProgress)

        // 共享 Meta 矩形插值
        val rowMetaX = with(density) { 74.dp.toPx() }
        val rowMetaY = with(density) { 12.dp.toPx() }
        val rowMetaW = (fullWidthPx - with(density) { (if (discretePlacement.canJump) 186.dp else 132.dp).toPx() })
            .coerceAtLeast(with(density) { 120.dp.toPx() })

        val playerMetaX = with(density) { 32.dp.toPx() }
        val playerMetaY = playerCoverY + playerCoverSizePx + with(density) { 28.dp.toPx() }
        val playerMetaW = (fullWidthPx - with(density) { 64.dp.toPx() }).coerceAtLeast(with(density) { 160.dp.toPx() })

        val lyricsMetaX = with(density) { 74.dp.toPx() }
        val lyricsMetaY = statusTopPx + with(density) { 15.dp.toPx() }
        val lyricsMetaW = (fullWidthPx - with(density) { 164.dp.toPx() }).coerceAtLeast(with(density) { 120.dp.toPx() })

        val metaX = lerp(rowMetaX, lerp(playerMetaX, lyricsMetaX, animatedLyrics), expandProgress)
        val metaY = lerp(rowMetaY, lerp(playerMetaY, lyricsMetaY, animatedLyrics), expandProgress)
        val metaW = lerp(rowMetaW, lerp(playerMetaW, lyricsMetaW, animatedLyrics), expandProgress)

        val titleSizeSp = lerp(13.5f, lerp(22f, 14.5f, animatedLyrics), expandProgress)
        val subSizeSp = lerp(11.5f, lerp(13f, 11.5f, animatedLyrics), expandProgress)

        if (animatedEditStage > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        (if (palette.isDark) Color(0xFF09090B) else Color(0xFFDAD7D1))
                            .copy(alpha = 0.92f * animatedEditStage),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onLayerChange(PlayheadLayer.LIST) },
                    ),
            )
        }

        val isInFlowMode = discretePlacement.mode == PlayheadDockMode.IN_FLOW
        val isDockedTop = playheadLayer == PlayheadLayer.LIST && discretePlacement.mode == PlayheadDockMode.DOCK_TOP
        val isDockedBottom = playheadLayer == PlayheadLayer.LIST &&
            (discretePlacement.mode == PlayheadDockMode.DOCK_BOTTOM || discretePlacement.mode == PlayheadDockMode.UNDOCK_TO_BOTTOM)
        val baseContainerColor = if (expandProgress < 0.25f && (isDockedTop || isDockedBottom)) {
            palette.dockGlass
        } else {
            palette.canvas
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { containerHeightPx.toDp() })
                .graphicsLayer {
                    // 优先处理未决切态（LaunchedEffect 尚未接管的首帧）：
                    // 若无需补间（如 IN_FLOW ↔ DOCK_TOP 贴边），直接绘制实时目标 Y；
                    // 若需要补间，首帧稳停于 lastRenderedYRef，绝不闪跳至陈旧值！
                    val liveListY = if (settledKey !== transitionKey) {
                        val targetY = if (isInFlowMode) {
                            val obs = slotSource?.observe() ?: ActiveSlotObservation.None
                            computeListPlayheadPlacement(
                                slot = obs,
                                topEdgePx = topEdgePx,
                                dockBottomYPx = dockBottomYPx,
                                viewportHeightPx = viewportHeightPx,
                                dockPolicy = dockPolicy,
                                pickerOpen = pickerOpen,
                                forceUndockToBottom = forceUndockToBottom,
                            ).yPx
                        } else {
                            discretePlacement.yPx
                        }
                        val prevY = lastRenderedYRef[0]
                        val prevMode = lastSettledModeRef[0]
                        val willAnimate = motionEnabled && prevMode != null && !prevY.isNaN() &&
                            shouldAnimatePlayheadYTransition(
                                previousMode = prevMode,
                                newMode = discretePlacement.mode,
                                startYPx = prevY,
                                targetYPx = targetY,
                                snapThresholdPx = snapThresholdPx,
                            )
                        if (willAnimate) prevY else targetY
                    } else if (animRunning) {
                        playheadYAnim.value
                    } else if (isInFlowMode) {
                        val obs = slotSource?.observe() ?: ActiveSlotObservation.None
                        computeListPlayheadPlacement(
                            slot = obs,
                            topEdgePx = topEdgePx,
                            dockBottomYPx = dockBottomYPx,
                            viewportHeightPx = viewportHeightPx,
                            dockPolicy = dockPolicy,
                            pickerOpen = pickerOpen,
                            forceUndockToBottom = forceUndockToBottom,
                        ).yPx
                    } else {
                        discretePlacement.yPx
                    }
                    lastRenderedYRef[0] = liveListY
                    translationX = if (expandProgress < 0.05f) dockSwipeOffsetPx * 0.45f else 0f
                    translationY = lerp(liveListY, 0f, expandProgress) +
                        editShiftYPx * animatedEditStage +
                        pullShiftYPx * activePullBack
                    scaleX = containerScale
                    scaleY = containerScale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                .clipToBounds()
                .background(baseContainerColor)
                .drawBehind {
                    // 仅在 LIST 态绘制 IN_FLOW 进度扫光 + 1.5dp 底部细进度线（零重组！）
                    if (expandProgress < 0.38f) {
                        val listAlpha = (1f - expandProgress * 2.6f).coerceIn(0f, 1f)
                        val frac = progressFractionProvider()
                        if (isInFlowMode) {
                            drawRect(
                                color = palette.inkSweep.copy(alpha = palette.inkSweep.alpha * listAlpha),
                                size = Size(size.width * frac, size.height),
                            )
                            drawRect(
                                color = palette.ink.copy(alpha = listAlpha),
                                size = Size(2.dp.toPx(), size.height),
                            )
                        }
                        val railH = 1.5.dp.toPx()
                        val railY = size.height - railH
                        drawRect(
                            color = palette.hairline.copy(alpha = palette.hairline.alpha * listAlpha),
                            topLeft = Offset(0f, railY),
                            size = Size(size.width, railH),
                        )
                        drawRect(
                            color = palette.ink.copy(alpha = listAlpha),
                            topLeft = Offset(0f, railY),
                            size = Size(size.width * frac, railH),
                        )
                    }
                }
                .then(
                    if (animatedEditStage > 0.1f) Modifier.border(1.dp, palette.hairline) else Modifier,
                )
                .then(
                    if (playheadLayer == PlayheadLayer.LIST) {
                        Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onLayerChange(PlayheadLayer.PLAYER) },
                            )
                            .pointerInput(discretePlacement.isDocked, song.id) {
                                if (!discretePlacement.isDocked) return@pointerInput
                                var totalX = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { totalX = 0f },
                                    onDragEnd = {
                                        val threshold = with(density) { 48.dp.toPx() }
                                        if (totalX < -threshold) actions.next()
                                        else if (totalX > threshold) actions.previous()
                                        dockSwipeOffsetPx = 0f
                                        totalX = 0f
                                    },
                                    onDragCancel = {
                                        dockSwipeOffsetPx = 0f
                                        totalX = 0f
                                    },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        totalX += dragAmount
                                        dockSwipeOffsetPx = totalX.coerceIn(-120f, 120f)
                                    },
                                )
                            }
                    } else {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                    },
                ),
        ) {
            // 1) 播放页复用现网 GLES / 动态背景
            if (expandProgress > 0.02f && useCustomBg) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = expandProgress },
                ) {
                    NowPlayingBackground(
                        coverColor = coverColor,
                        albumArtUri = song.albumArtUri,
                        mode = uiSettings.playerLowerBackground,
                        sceneKey = song.id,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.canvas.copy(alpha = if (palette.isDark) 0.48f else 0.56f)),
                    )
                }
            }

            // 2) DOCK 态上下 1dp hairline 边线
            if (expandProgress < 0.35f) {
                val listAlpha = (1f - expandProgress * 3f).coerceIn(0f, 1f)
                if (isDockedTop) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = palette.hairline,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .graphicsLayer { alpha = listAlpha },
                    )
                } else if (isDockedBottom) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = palette.hairline,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .graphicsLayer { alpha = listAlpha },
                    )
                }
            }

            // 3) 列表/磁吸态右侧快捷动作（回原位徽章 + 迷你播/停）
            if (expandProgress < 0.35f) {
                val actionsAlpha = (1f - expandProgress * 3f).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .height(SpatialTrackRowHeight)
                        .padding(end = 10.dp)
                        .graphicsLayer { alpha = actionsAlpha },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (discretePlacement.canJump && onJumpBackToSlot != null) {
                        Box(
                            modifier = Modifier
                                .background(palette.inkSoft)
                                .clickable(onClick = onJumpBackToSlot)
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "${discretePlacement.jumpArrow.symbol} $cueLabel",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.ink,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clickable(onClick = actions.togglePlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = palette.ink,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // 4) 全屏播放页专属层
            val playerChromeAlpha = (expandProgress * (1f - animatedLyrics)).coerceIn(0f, 1f)
            if (playerChromeAlpha > 0.02f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = playerChromeAlpha },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = statusBarTop)
                            .height(54.dp)
                            .pointerInput(playheadLayer) {
                                if (playheadLayer != PlayheadLayer.PLAYER) return@pointerInput
                                var totalY = 0f
                                detectVerticalDragGestures(
                                    onDragStart = { totalY = 0f },
                                    onDragEnd = {
                                        if (pullDownFraction > 0.24f) onLayerChange(PlayheadLayer.LIST)
                                        pullDownFraction = 0f
                                        totalY = 0f
                                    },
                                    onDragCancel = {
                                        pullDownFraction = 0f
                                        totalY = 0f
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        totalY = (totalY + dragAmount).coerceAtLeast(0f)
                                        pullDownFraction = (totalY / with(density) { 260.dp.toPx() }).coerceIn(0f, 1f)
                                    },
                                )
                            }
                            .padding(horizontal = 18.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 10.dp)
                                .width(28.dp)
                                .height(2.dp)
                                .background(palette.textMuted),
                        )
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clickable(enabled = playheadLayer == PlayheadLayer.PLAYER) {
                                        onLayerChange(PlayheadLayer.LIST)
                                    },
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = "收起播放页",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "CUE",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    letterSpacing = 0.8.sp,
                                    color = palette.textSecondary,
                                )
                                Text(
                                    text = cueLabel,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.ink,
                                )
                                Text(
                                    text = "/ ${queueState.queue.size.coerceAtLeast(1)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = palette.textSecondary,
                                )
                            }
                        }
                    }

                    Text(
                        text = if (isFlipped) "SIDE B · 点击空白翻回" else "点击封面翻转 C3 · 顶部下拉收起",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        color = palette.textMuted,
                        modifier = Modifier.offset {
                            IntOffset(
                                playerCoverX.roundToInt(),
                                (playerCoverY + playerCoverSizePx + with(density) { 8.dp.toPx() }).roundToInt(),
                            )
                        },
                    )

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(
                                start = 28.dp,
                                end = 28.dp,
                                bottom = navBarBottom + 24.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = playheadLayer == PlayheadLayer.PLAYER) {
                                    onLayerChange(PlayheadLayer.LYRICS)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(34.dp)
                                    .background(palette.ink),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = currentLyricMainText ?: "暂无同步歌词",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "点击展开瑞士左对齐全屏歌词 →",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp,
                                    color = palette.textMuted,
                                )
                            }
                        }

                        // 独立隔离作用域读取播放进度，避免触发外层播放页重组
                        SpatialPlayheadVernierSection(
                            progressStateProvider = progressStateProvider,
                            fallbackDurationSec = song.durationSec,
                            compact = false,
                            onSeekActiveChange = actions.setSeekUiActive,
                            onSeekCommitMs = actions.seekToMs,
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable(enabled = playheadLayer == PlayheadLayer.PLAYER) {
                                        onLayerChange(PlayheadLayer.LYRICS)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "词",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textSecondary,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable(enabled = playheadLayer == PlayheadLayer.PLAYER, onClick = actions.previous),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SkipPrevious,
                                    contentDescription = "上一首",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clickable(enabled = playheadLayer == PlayheadLayer.PLAYER, onClick = actions.togglePlay),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "暂停" else "播放",
                                    tint = palette.ink,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable(enabled = playheadLayer == PlayheadLayer.PLAYER, onClick = actions.next),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SkipNext,
                                    contentDescription = "下一首",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable(enabled = playheadLayer == PlayheadLayer.PLAYER, onClick = onOpenQueue),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                                    contentDescription = "播放队列",
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 5) 全屏歌词页专属层（独立作用域读取 progressStateProvider）
            val lyricsChromeAlpha = (expandProgress * animatedLyrics).coerceIn(0f, 1f)
            if (lyricsChromeAlpha > 0.02f) {
                SpatialPlayheadLyricsLayer(
                    lyricsSession = lyricsSession,
                    effectiveLyricsOffsetMs = effectiveLyricsOffsetMs,
                    progressStateProvider = progressStateProvider,
                    fallbackDurationSec = song.durationSec,
                    isPlaying = isPlaying,
                    uiSettings = uiSettings,
                    lyricsOpen = playheadLayer == PlayheadLayer.LYRICS,
                    lyricsFocusAlpha = lyricsChromeAlpha,
                    statusBarTop = statusBarTop,
                    navBarBottom = navBarBottom,
                    onBackToPlayer = { onLayerChange(PlayheadLayer.PLAYER) },
                    onSeekActiveChange = actions.setSeekUiActive,
                    onSeekCommitMs = actions.seekToMs,
                    onPrevious = actions.previous,
                    onTogglePlay = actions.togglePlay,
                    onNext = actions.next,
                )
            }

            // 6) 共享封面实体（跨 LIST / PLAYER / LYRICS / THEME_EDIT 唯一连续形变 + C3 3D 翻面）
            val coverSizeDp = with(density) { coverSize.toDp() }
            Box(
                modifier = Modifier
                    .offset { IntOffset(coverX.roundToInt(), coverY.roundToInt()) }
                    .size(coverSizeDp)
                    .graphicsLayer {
                        rotationY = flipDegrees
                        cameraDistance = 12f * density.density
                    }
                    .then(
                        if (playheadLayer == PlayheadLayer.PLAYER) {
                            Modifier
                                .pointerInput(song.id, isFlipped) {
                                    if (isFlipped) return@pointerInput
                                    var totalX = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { totalX = 0f },
                                        onDragEnd = {
                                            val threshold = with(density) { 56.dp.toPx() }
                                            if (totalX < -threshold) actions.next()
                                            else if (totalX > threshold) actions.previous()
                                            totalX = 0f
                                        },
                                        onHorizontalDrag = { change, amount ->
                                            change.consume()
                                            totalX += amount
                                        },
                                    )
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { isFlipped = !isFlipped },
                                )
                        } else if (playheadLayer == PlayheadLayer.LYRICS) {
                            Modifier.clickable { onLayerChange(PlayheadLayer.PLAYER) }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (flipDegrees <= 90f) {
                    val showPolaroidFrame = isPolaroid && expandProgress > 0.5f && animatedLyrics < 0.5f
                    if (showPolaroidFrame) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFFF5F2EB))
                                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 42.dp),
                        ) {
                            SpatialCoverBox(
                                albumArtUri = song.albumArtUri,
                                fallbackColor = coverColor,
                                decodeTarget = null,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Text(
                            text = "NO.${cueLabel.removePrefix("#")} · ${song.metadata.sampleRateLabel}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            letterSpacing = 0.8.sp,
                            color = Color(0xFF242220).copy(alpha = 0.52f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 12.dp, bottom = 12.dp),
                        )
                    } else {
                        SpatialCoverBox(
                            albumArtUri = song.albumArtUri,
                            fallbackColor = coverColor,
                            decodeTarget = if (expandProgress > 0.3f) null else CoverDecodeTarget.forCompactCover(),
                            insetBorder = insetCoverBorder && expandProgress > 0.5f && animatedLyrics < 0.5f,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationY = 180f },
                    ) {
                        SpatialC3Console(
                            lookSummary = "${uiSettings.playerCoverFlowMode.settingsLabel} · ${uiSettings.playerLowerBackground.settingsLabel}",
                            sleepTimerLabel = sleepTimerLabel,
                            sleepTimerActive = sleepTimer.isActive,
                            tuningLabel = tuningLabel,
                            tuningActive = tuningActive,
                            lyricsOffsetLabel = offsetLabel,
                            lyricsOffsetActive = effectiveLyricsOffsetMs != 0,
                            queueMode = surfaceState.playbackQueueMode,
                            canDelete = !song.isRemote && !song.isTransient,
                            onFlipFront = { isFlipped = false },
                            onOpenLookEdit = {
                                isFlipped = false
                                onLayerChange(PlayheadLayer.THEME_EDIT)
                            },
                            onOpenSleepTimer = onOpenSleepTimer,
                            onOpenTuning = onOpenTuning,
                            onOpenLyricsOffset = onOpenLyricsOffset,
                            onCycleQueueMode = actions.cyclePlaybackQueueMode,
                            onAddToPlaylist = { onAddToPlaylist(song) },
                            onShare = { onShareSong(song) },
                            onOpenSongInfo = { onOpenSongInfo(song) },
                            onEditTags = { onEditTags(song) },
                            onDelete = { onRequestDeleteSong(song) },
                        )
                    }
                }
            }

            // 7) 共享标题 / 声学规格 / 歌手或吸附态实时歌词
            val specAlpha = (expandProgress * (1f - animatedLyrics)).coerceIn(0f, 1f)
            val showDockedLyric = expandProgress < 0.35f && discretePlacement.isDocked && !currentLyricMainText.isNullOrBlank()
            val subtitleText = when {
                showDockedLyric -> "♪ $currentLyricMainText"
                expandProgress < 0.35f -> "$cueLabel · ${song.artist.ifBlank { "未知艺术家" }}"
                else -> "${song.artist.ifBlank { "未知艺术家" }} · ${song.album.ifBlank { "未知专辑" }}"
            }

            Column(
                modifier = Modifier
                    .offset { IntOffset(metaX.roundToInt(), metaY.roundToInt()) }
                    .width(with(density) { metaW.toDp() }),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (specAlpha > 0.05f) {
                    Text(
                        text = "$cueLabel · ${song.metadata.formatLabel} · ${song.metadata.sampleRateLabel}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer { alpha = specAlpha },
                    )
                }
                Text(
                    text = displayTitle,
                    fontSize = titleSizeSp.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (expandProgress < 0.35f) palette.ink else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleText,
                    fontSize = subSizeSp.sp,
                    color = if (showDockedLyric) palette.textPrimary.copy(alpha = 0.86f) else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SpatialPlayheadVernierSection(
    progressStateProvider: () -> PlaybackProgressState,
    fallbackDurationSec: Int,
    compact: Boolean,
    onSeekActiveChange: (Boolean) -> Unit,
    onSeekCommitMs: (Int) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val p = progressStateProvider()
    val durationMs = p.durationMs.takeIf { it > 0 } ?: (fallbackDurationSec * 1000).coerceAtLeast(1)
    SpatialVernierRail(
        positionMs = p.positionMs,
        durationMs = durationMs,
        compact = compact,
        inkColor = palette.ink,
        inkOnColor = palette.inkOn,
        idleTickColor = palette.tickIdle,
        secondaryTextColor = palette.textSecondary,
        onSeekActiveChange = onSeekActiveChange,
        onSeekCommitMs = onSeekCommitMs,
    )
}

@Composable
private fun SpatialPlayheadLyricsLayer(
    lyricsSession: LyricsSession,
    effectiveLyricsOffsetMs: Int,
    progressStateProvider: () -> PlaybackProgressState,
    fallbackDurationSec: Int,
    isPlaying: Boolean,
    uiSettings: AppUiSettings,
    lyricsOpen: Boolean,
    lyricsFocusAlpha: Float,
    statusBarTop: Dp,
    navBarBottom: Dp,
    onBackToPlayer: () -> Unit,
    onSeekActiveChange: (Boolean) -> Unit,
    onSeekCommitMs: (Int) -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val p = progressStateProvider()
    val durationMs = p.durationMs.takeIf { it > 0 } ?: (fallbackDurationSec * 1000).coerceAtLeast(1)
    val renderState = remember(lyricsSession, p.positionMs, effectiveLyricsOffsetMs, p.positionRevision) {
        lyricsSession.snapshotAt(
            positionMs = p.positionMs,
            effectiveOffsetMs = effectiveLyricsOffsetMs,
            positionRevision = p.positionRevision,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = lyricsFocusAlpha }
            .padding(top = statusBarTop, bottom = navBarBottom),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clickable(enabled = lyricsOpen, onClick = onBackToPlayer)
                .padding(end = 18.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(
                text = "返回播放",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.ink,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        val lyricsContentColors = remember(palette) {
            PlayerContentColors(
                primary = palette.ink,
                secondary = palette.textSecondary,
                tertiary = palette.textMuted,
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
        ) {
            ExpandedLyricsPanel(
                renderState = renderState,
                isPlaying = isPlaying,
                colors = lyricsContentColors,
                onLineClick = onSeekCommitMs,
                lyricsAlignment = LyricsPageAlignment.START,
                lyricsFontSizeSp = uiSettings.lyricsPageFontSizeSp,
                lyricsTranslationFontSizeSp = uiSettings.lyricsPageTranslationFontSizeSp,
                lyricsLineSpacingDp = uiSettings.lyricsPageLineSpacingDp,
                lyricsCurrentLinePositionPercent = uiSettings.lyricsCurrentLinePositionPercent,
                lyricsWordAnimationPreset = uiSettings.lyricsWordAnimationPreset,
                bilingualDisplayMode = uiSettings.lyricsBilingualDisplayMode,
                lyricsPageOpen = lyricsOpen,
                lyricsLayoutFocus = lyricsFocusAlpha,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SpatialVernierRail(
                positionMs = p.positionMs,
                durationMs = durationMs,
                compact = true,
                inkColor = palette.ink,
                inkOnColor = palette.inkOn,
                idleTickColor = palette.tickIdle,
                secondaryTextColor = palette.textSecondary,
                onSeekActiveChange = onSeekActiveChange,
                onSeekCommitMs = onSeekCommitMs,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = formatSpatialClock(p.positionMs),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.ink,
                    )
                    Text(
                        text = "/ ${formatSpatialClock(durationMs)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = "上一首",
                        tint = palette.textPrimary,
                        modifier = Modifier
                            .size(22.dp)
                            .clickable(onClick = onPrevious),
                    )
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        tint = palette.ink,
                        modifier = Modifier
                            .size(26.dp)
                            .clickable(onClick = onTogglePlay),
                    )
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "下一首",
                        tint = palette.textPrimary,
                        modifier = Modifier
                            .size(22.dp)
                            .clickable(onClick = onNext),
                    )
                }
            }
        }
    }
}
