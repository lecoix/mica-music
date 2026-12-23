package com.mica.music.ui.screens

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.mica.music.R
import com.mica.music.data.LyricDisplayRows
import com.mica.music.data.DEFAULT_LYRICS_PAGE_FONT_SIZE_SP
import com.mica.music.data.DEFAULT_LYRICS_PAGE_LINE_SPACING_DP
import com.mica.music.data.DEFAULT_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsPageAlignment
import com.mica.music.data.LyricsWordAnimationPreset
import com.mica.music.data.LyricsRenderState
import com.mica.music.ui.components.LyricLineBlock
import com.mica.music.ui.components.LyricsAreaEdgeFade
import com.mica.music.ui.components.rememberLyricUniformStyle
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.LocalLyricSplitEnabled
import com.mica.music.ui.theme.LocalLyricReadingEnabled
import com.mica.music.ui.theme.PlayerContentColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first

@Composable
internal fun ExpandedLyricsPanel(
    renderState: LyricsRenderState,
    isPlaying: Boolean,
    colors: PlayerContentColors,
    onLineClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    lyricsAlignment: LyricsPageAlignment = LyricsPageAlignment.CENTER,
    lyricsFontSizeSp: Int = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
    lyricsTranslationFontSizeSp: Int = lyricsFontSizeSp,
    lyricsLineSpacingDp: Int = DEFAULT_LYRICS_PAGE_LINE_SPACING_DP,
    lyricsCurrentLinePositionPercent: Int = DEFAULT_LYRICS_CURRENT_LINE_POSITION_PERCENT,
    lyricsWordAnimationPreset: LyricsWordAnimationPreset = LyricsWordAnimationPreset.SYLLABLE_LIFT,
    bilingualDisplayMode: LyricsBilingualDisplayMode = LyricsBilingualDisplayMode.ALL,
    lyricsPageOpen: Boolean = true,
    lyricsLayoutFocus: Float = 1f,
    /** QA-only real geometry/scroll observer. Inactive in production. */
    debugMotionTrace: ((ExpandedLyricsMotionTrace) -> Unit)? = null,
    /** Integration-test control: separate a fixed list from ordinary auto-follow. */
    debugFreezeFollowAfterSnap: Boolean = false,
) {
    val layoutTransition = expandedLyricsLayoutTransition(lyricsPageOpen, lyricsLayoutFocus)
    val lyrics = renderState.lyrics
    val positionMs = renderState.positionMs
    val textStyle = rememberLyricUniformStyle().withFontSizeSp(lyricsFontSizeSp)
    val translationTextStyle = rememberLyricUniformStyle().withFontSizeSp(lyricsTranslationFontSizeSp)
    val lyricSplitEnabled = LocalLyricSplitEnabled.current
    val lyricReadingEnabled = LocalLyricReadingEnabled.current
    val textAlign = lyricsAlignment.toTextAlign()
    val horizontalAlignment = lyricsAlignment.toHorizontalAlignment()
    val horizontalPadding = if (lyricsAlignment == LyricsPageAlignment.CENTER) {
        HifiSpacing.lg
    } else {
        HifiSpacing.lg * 1.5f
    }

    if (!lyrics.hasDisplayableLyrics()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.lyrics_empty),
                style = textStyle,
                color = colors.secondary,
                textAlign = textAlign,
            )
        }
        return
    }

    // Dots finish their own fade before the next lyric starts. Remove their
    // layout slot with that lyric change: retaining an invisible slot would let
    // follow scroll past the final geometry before a second, delayed reflow.
    val surface = LyricsSurfaceModel(renderState)
    val activeIntro = surface.intro
    val activeInterlude = surface.interlude
    val displayItems = remember(lyrics, activeInterlude, activeIntro) {
        expandedLyricsDisplayItems(lyrics, activeInterlude, activeIntro)
    }
    val timed = surface.canSeek
    val currentIndex = surface.currentIndex
    val introOffset = if (activeIntro != null) 1 else 0
    val currentDisplayItemIndex = when {
        activeIntro != null && currentIndex < 0 -> 0
        currentIndex < 0 -> -1
        activeInterlude != null && currentIndex >= activeInterlude.nextLyricIndex ->
            currentIndex + introOffset + 1
        else -> currentIndex + introOffset
    }
    val interludeKey = activeInterlude?.key
    val listState = rememberLazyListState()
    val scrollAuthority = remember(lyrics) { LyricsScrollAuthority() }
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    val debugLedger = remember { ExpandedLyricsScrollLedger() }
    // A stable measured geometry receipt from BEFORE the interlude enters the list.
    // It is keyed by real lyric identity, never by the shifting LazyColumn index.
    val preInterludeGeometry = remember(lyrics) { mutableMapOf<String, ExpandedLyricsInterludeReceipt>() }
    var debugListRootY by remember { mutableFloatStateOf(Float.NaN) }
    val layoutTrace = remember(lyrics) { LyricsLayoutTrace() }
    DisposableEffect(layoutTrace) {
        onDispose { layoutTrace.close() }
    }
    val traceContext = {
        val info = listState.layoutInfo
        "position=$positionMs revision=${renderState.positionRevision} current=$currentIndex " +
            "display=$currentDisplayItemIndex viewport=${info.viewportStartOffset}..${info.viewportEndOffset} " +
            "first=${listState.firstVisibleItemIndex}:${listState.firstVisibleItemScrollOffset} " +
            "logical=[${info.visibleItemsInfo.take(LyricsLayoutTrace.MAX_ROWS).joinToString(";") { "${it.index}:${it.offset}:${it.size}" }}]"
    }
    val density = LocalDensity.current
    val lineHeightPx = with(density) { textStyle.lineHeight.toPx().toInt() }
    val translationLineHeightPx = with(density) { translationTextStyle.lineHeight.toPx().toInt() }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var frozenLayoutViewportPx by remember { mutableIntStateOf(0) }
    SideEffect {
        if (layoutTransition.snapshotViewport) {
            if (frozenLayoutViewportPx == 0 && viewportHeightPx > 0) {
                frozenLayoutViewportPx = viewportHeightPx
            }
        } else {
            frozenLayoutViewportPx = 0
        }
    }
    val layoutViewportHeightPx = if (layoutTransition.snapshotViewport && frozenLayoutViewportPx > 0) {
        frozenLayoutViewportPx
    } else {
        viewportHeightPx
    }
    val currentLineAnchorYPx = expandedLyricsCurrentLineAnchorYPx(
        viewportHeightPx = layoutViewportHeightPx,
        currentLinePositionPercent = lyricsCurrentLinePositionPercent,
    )
    val anchorRangePadding = expandedLyricsAnchorRangePaddingPx(
        viewportHeightPx = layoutViewportHeightPx,
        itemHeightPx = lineHeightPx,
    )
    val leadingPaddingPx = maxOf(
        with(density) { HifiSpacing.sm.roundToPx() },
        anchorRangePadding.leadingPx,
    )
    val leadingPadding = with(density) { leadingPaddingPx.toDp() }
    val trailingPadding = HifiSpacing.xl + with(density) {
        anchorRangePadding.trailingPx.toDp()
    }
    // Display indices change when an interlude is removed; the same lyric keeps its lag.
    val staggerOffsets = remember { mutableStateMapOf<String, Float>() }
    val motionEnabled = rememberMicaMotionEnabled()
    val lineIntervalMs = currentIndex.takeIf { it > 0 }?.let { index ->
        lyrics[index].timeMs - lyrics[index - 1].timeMs
    } ?: 800
    var previousInterludeKey by remember(lyrics) { mutableStateOf(interludeKey) }
    var interludeBridgeActive by remember(lyrics) { mutableStateOf(false) }
    // Snap (not spring) when lyrics document changes / first layout; spring only for line follow.
    // Also hide until snapped so "start at top → animate down to anchor" is not visible.
    val lyricsContentKey = remember(lyrics) {
        listOf(
            lyrics.size,
            lyrics.firstOrNull()?.timeMs,
            lyrics.firstOrNull()?.text,
            lyrics.lastOrNull()?.timeMs,
            lyrics.lastOrNull()?.text,
        )
    }
    // The layout motion controller is local to this lyrics document, not the Lazy item animator.
    val ownedMotionScope = rememberCoroutineScope()
    val ownedMotion = remember(lyricsContentKey) { OwnedLyricsPositionMotion(ownedMotionScope) }
    DisposableEffect(ownedMotion) { onDispose { ownedMotion.dispose() } }

    // Capture the OLD measured viewport geometry during composition, before a
    // typography/anchor reflow lays out the LazyColumn with new dimensions.
    // A browse receipt belongs to a stable lyric key and the existing gesture
    // generation; it must NOT restart the user's 4-second idle countdown.
    val browseReflowReceipt = remember(
        lyricsContentKey,
        lyricsFontSizeSp,
        lyricsTranslationFontSizeSp,
        lyricsLineSpacingDp,
        lyricsCurrentLinePositionPercent,
        layoutViewportHeightPx,
        lyricsAlignment,
        lyricSplitEnabled,
        bilingualDisplayMode,
    ) {
        if (scrollAuthority.mode != LyricsScrollMode.BROWSING_HOLD) {
            null
        } else {
            val info = listState.layoutInfo
            info.visibleItemsInfo
                .filter { it.key.toString().startsWith("line-") }
                .filter {
                    val physicalTop = it.offset + info.beforeContentPadding
                    physicalTop + it.size > 0 && physicalTop < info.viewportSize.height
                }
                .minByOrNull {
                    kotlin.math.abs(
                        it.offset + info.beforeContentPadding + it.size / 2f -
                            info.viewportSize.height / 3f,
                    )
                }
                ?.let { item ->
                    val key = item.key.toString()
                    ExpandedLyricsBrowseReflowReceipt(
                        key = key,
                        physicalTopPx = item.offset + info.beforeContentPadding +
                            ownedMotion.translationFor(key) + (staggerOffsets[key] ?: 0f),
                        gestureGeneration = scrollAuthority.generation,
                    )
                }
        }
    }
    var revealedLyricsKey by remember { mutableStateOf<List<Any?>?>(null) }
    val lyricsRevealed = (!timed || revealedLyricsKey == lyricsContentKey) &&
        !layoutTransition.hideUntilSettled
    // After a track/lyrics snap, one more layout pass often re-triggers the spring follow with
    // staggerOffsets; those translationY lags get clipped by the item bounds (top/bottom shaved).
    var suppressedFollowIndex by remember { mutableStateOf<Int?>(null) }
    val motionActive = rememberUpdatedState(
        motionEnabled && lyricsRevealed && !layoutTransition.freezeScroll,
    )
    val currentMotionStiffness = rememberUpdatedState(classicLyricsMoveStiffness(lineIntervalMs))
    val synchronizePosition = {
        ownedMotion.acceptLayout(
            layout = listState.layoutInfo,
            animate = motionActive.value,
            stiffness = currentMotionStiffness.value,
            scrolling = listState.isScrollInProgress,
        )
    }
    // The only authority for item layout endpoints is measured LazyColumn geometry.
    // Nested post-scroll contributes the consumed screen travel exactly once.
    val latestInterludeKey = rememberUpdatedState(interludeKey)
    val upcomingEndMs = lyrics.getOrNull(currentIndex)?.endTimeMs
    val approachingInsertion = upcomingEndMs != null &&
        (lyrics.getOrNull(currentIndex + 1)?.timeMs ?: 0) - upcomingEndMs >= 7_000 &&
        positionMs in (upcomingEndMs - 2_000) until upcomingEndMs
    // A running B3 FLIP spring updates graphic-layer Y without requiring a new
    // Lazy measurement. Refresh the visual receipt each frame close to the
    // insertion boundary, otherwise a stale receipt can cost 10px on rapid cues.
    LaunchedEffect(ownedMotion, listState, approachingInsertion) {
        if (!approachingInsertion) return@LaunchedEffect
        while (latestInterludeKey.value == null) {
            withFrameNanos { }
            if (latestInterludeKey.value != null) break
            // Only the currently visible geometry belongs to the pending transaction.
            // Do not retain an O(all visited lyric lines) historical map.
            preInterludeGeometry.clear()
            listState.layoutInfo.visibleItemsInfo.forEach { info ->
                val key = info.key.toString()
                preInterludeGeometry[key] = ExpandedLyricsInterludeReceipt(
                    itemOffsetPx = info.offset,
                    visualViewportYPx = info.offset +
                        ownedMotion.translationFor(key) + (staggerOffsets[key] ?: 0f),
                    followConsumedPx = debugLedger.followPx,
                )
            }
        }
    }
    LaunchedEffect(ownedMotion, listState) {
        snapshotFlow { listState.layoutInfo }.collect {
            // A queued notification is only a wake-up. Never publish its old geometry
            // over a newer placement commit (including after seek/reset).
            synchronizePosition()
            val measured = listState.layoutInfo.visibleItemsInfo
            if (latestInterludeKey.value == null) {
                preInterludeGeometry.clear()
                // Saved in the SAME Lazy viewport coordinate space as the next measurement.
                // A new insertion must not blindly scroll by its nominal height.
                measured.forEach {
                    preInterludeGeometry[it.key.toString()] = ExpandedLyricsInterludeReceipt(
                        itemOffsetPx = it.offset,
                        visualViewportYPx = it.offset + ownedMotion.translationFor(it.key.toString()),
                        followConsumedPx = debugLedger.followPx,
                    )
                }
            }
        }
    }
    LaunchedEffect(ownedMotion, viewportHeightPx, layoutTransition.freezeScroll,
        lyricsFontSizeSp, lyricsLineSpacingDp, lyricsCurrentLinePositionPercent,
    ) {
        ownedMotion.reset()
        preInterludeGeometry.clear()
    }
    LaunchedEffect(browseReflowReceipt, listState, ownedMotion, renderState.positionRevision) {
        val receipt = browseReflowReceipt ?: return@LaunchedEffect
        if (!scrollAuthority.isCurrent(receipt.gestureGeneration) ||
            scrollAuthority.mode != LyricsScrollMode.BROWSING_HOLD
        ) return@LaunchedEffect

        // The new Lazy item measurements are available after placement. Restore
        // the SAME row to its prior physical Y, even when top content padding,
        // wrapped text height and the configured follow anchor all change.
        withFrameNanos { }
        if (!scrollAuthority.isCurrent(receipt.gestureGeneration) ||
            scrollAuthority.mode != LyricsScrollMode.BROWSING_HOLD
        ) return@LaunchedEffect
        ownedMotion.reset()
        val itemIndex = displayItems.indexOfFirst { it.key.toString() == receipt.key }
        if (itemIndex < 0) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.key.toString() == receipt.key }) {
            listState.scrollToItem(itemIndex)
            withFrameNanos { }
        }
        repeat(2) {
            if (!scrollAuthority.isCurrent(receipt.gestureGeneration) ||
                scrollAuthority.mode != LyricsScrollMode.BROWSING_HOLD
            ) return@LaunchedEffect
            val geometry = listState.layoutInfo
            val row = geometry.visibleItemsInfo.firstOrNull {
                it.key.toString() == receipt.key
            } ?: return@LaunchedEffect
            val currentY = row.offset + geometry.beforeContentPadding +
                ownedMotion.translationFor(receipt.key) + (staggerOffsets[receipt.key] ?: 0f)
            val delta = currentY - receipt.physicalTopPx
            if (kotlin.math.abs(delta) <= 0.5f) return@repeat
            listState.scrollBy(delta)
            withFrameNanos { }
        }
    }
    LaunchedEffect(ownedMotion, renderState.positionRevision) {
        scrollAuthority.resetToFollowing()
        ownedMotion.reset()
        interludeBridgeActive = false
        preInterludeGeometry.clear()
    }
    // Drag and fling own the true LazyListState. The 4-second idle timer begins
    // only after kinetic scrolling ends; new touch/seek invalidates its generation.
    LaunchedEffect(isUserDragging, listState, scrollAuthority) {
        if (isUserDragging) {
            scrollAuthority.beginGesture()
            interludeBridgeActive = false
            ownedMotion.releasePins()
        } else if (scrollAuthority.mode == LyricsScrollMode.BROWSING_DRAG) {
            val token = scrollAuthority.handOffToFling()
            snapshotFlow { listState.isScrollInProgress }.first { !it }
            LyricsSurfaceModel.resumeAfterFling(scrollAuthority, token)
        }
    }

    val currentDebugState = rememberUpdatedState(
        Triple(positionMs, isPlaying, interludeKey),
    )
    val currentDebugOffsets = rememberUpdatedState(staggerOffsets.toMap())
    if (debugMotionTrace != null) {
        LaunchedEffect(debugMotionTrace, ownedMotion, listState) {
            while (true) {
                val frame = withFrameNanos { it }
                val (samplePosition, samplePlaying, sampleInterlude) = currentDebugState.value
                val info = listState.layoutInfo
                debugMotionTrace(
                    ExpandedLyricsMotionTrace(
                        frameNanos = frame,
                        positionMs = samplePosition,
                        playing = samplePlaying,
                        interludeKey = sampleInterlude,
                        event = "frame",
                        followConsumedPx = debugLedger.followPx,
                        interludeConsumedPx = debugLedger.interludePx,
                        listRootYPx = debugListRootY,
                        firstVisibleIndex = listState.firstVisibleItemIndex,
                        firstVisibleScrollOffset = listState.firstVisibleItemScrollOffset,
                        scrollMode = scrollAuthority.mode.name,
                        scrollInProgress = listState.isScrollInProgress,
                        followMode = debugLedger.followMode,
                        followDeltaPx = debugLedger.followDeltaPx,
                        followTargetIndex = debugLedger.followTargetIndex,
                        viewportStartOffsetPx = info.viewportStartOffset,
                        viewportEndOffsetPx = info.viewportEndOffset,
                        viewportPhysicalHeightPx = info.viewportSize.height,
                        afterContentPaddingPx = info.afterContentPadding,
                        beforeContentPaddingPx = info.beforeContentPadding,
                        items = info.visibleItemsInfo.map { measured ->
                            val key = measured.key.toString()
                            ExpandedLyricsRowTrace(
                                key = key,
                                index = measured.index,
                                measuredViewportYPx = measured.offset,
                                measuredHeightPx = measured.size,
                                rootGeometryYPx = debugListRootY + measured.offset + info.beforeContentPadding,
                                ownedTranslationPx = ownedMotion.translationFor(key),
                                staggerTranslationPx = currentDebugOffsets.value[key] ?: 0f,
                            )
                        },
                    ),
                )
            }
        }
    }

    LaunchedEffect(layoutTransition.hideUntilSettled) {
        if (layoutTransition.hideUntilSettled) {
            revealedLyricsKey = null
            suppressedFollowIndex = null
        }
    }

    LaunchedEffect(interludeKey, motionEnabled, lyricsLineSpacingDp,
        layoutTransition.freezeScroll, scrollAuthority.generation,
    ) {
        if (layoutTransition.freezeScroll || scrollAuthority.browsing) {
            previousInterludeKey = interludeKey
            interludeBridgeActive = false
            ownedMotion.releasePins()
            return@LaunchedEffect
        }
        val interludeAppeared = previousInterludeKey == null && interludeKey != null
        previousInterludeKey = interludeKey
        if (!interludeAppeared) {
            interludeBridgeActive = false
            ownedMotion.releasePins()
            return@LaunchedEffect
        }

        // ENTERING is a bounded layout transaction, not a state lasting for
        // the entire 12-second interlude. The next-line visual position is
        // held only until the measured list correction has been consumed.
        interludeBridgeActive = true
        try {
            withFrameNanos { }
            val entering = activeInterlude ?: return@LaunchedEffect
            val nextLine = lyrics.getOrNull(entering.nextLyricIndex) ?: return@LaunchedEffect
            val nextKey = ExpandedLyricDisplayItem.Line(entering.nextLyricIndex, nextLine).key
            val before = preInterludeGeometry[nextKey] ?: return@LaunchedEffect
            val after = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key.toString() == nextKey } ?: return@LaunchedEffect
            val maxHeightPx = with(density) { (10.dp + lyricsLineSpacingDp.dp).toPx() }
            val correction = expandedLyricsMeasuredInterludeCorrectionPx(
                beforeItemOffsetPx = before.itemOffsetPx,
                afterItemOffsetPx = after.offset,
                followScrollSinceBeforePx = debugLedger.followPx - before.followConsumedPx,
                maxInsertionHeightPx = maxHeightPx,
            )
            if (correction > 0.75f) {
                if (!motionEnabled) {
                    listState.scroll(MutatePriority.Default) {
                        debugLedger.interludePx += scrollBy(correction)
                    }
                } else {
                    val animation = TargetBasedAnimation(
                        animationSpec = classicLyricsScrollSpring(lineIntervalMs),
                        typeConverter = Float.VectorConverter,
                        initialValue = 0f,
                        targetValue = correction,
                    )
                    // The whole programmatic animation is one scroll mutation.
                    // LazyColumn's user-input priority can interrupt it cleanly.
                    listState.scroll(MutatePriority.Default) {
                        val start = withFrameNanos { it }
                        var previous = 0f
                        while (true) {
                            val elapsed = (withFrameNanos { it } - start).coerceAtLeast(0L)
                            val current = animation.getValueFromNanos(
                                elapsed.coerceAtMost(animation.durationNanos),
                            )
                            debugLedger.interludePx += scrollBy(current - previous)
                            previous = current
                            if (elapsed >= animation.durationNanos) break
                        }
                    }
                }
            }
        } finally {
            interludeBridgeActive = false
            ownedMotion.releasePins()
            preInterludeGeometry.clear()
        }
    }

    LaunchedEffect(
        currentIndex,
        currentDisplayItemIndex,
        activeIntro != null,
        timed,
        lyricsContentKey,
        renderState.document,
        lyricSplitEnabled,
        lyricReadingEnabled,
        bilingualDisplayMode,
        currentLineAnchorYPx,
        layoutViewportHeightPx,
        lineHeightPx,
        translationLineHeightPx,
        layoutTransition.freezeScroll,
        debugFreezeFollowAfterSnap,
        scrollAuthority.generation,
        scrollAuthority.returnToCurrentRevision,
    ) {
        if (layoutTransition.freezeScroll || !scrollAuthority.mayFollow) return@LaunchedEffect
        if (debugFreezeFollowAfterSnap && revealedLyricsKey == lyricsContentKey) {
            return@LaunchedEffect
        }
        if (!timed || currentDisplayItemIndex < 0) {
            revealedLyricsKey = lyricsContentKey
            return@LaunchedEffect
        }
        if (viewportHeightPx <= 0) return@LaunchedEffect
        staggerOffsets.clear()
        val currentRows = if (currentIndex >= 0) {
            lyrics.getOrNull(currentIndex)?.text
                ?.let {
                    LyricDisplayRows.rowsForDocumentLine(
                        document = renderState.document,
                        index = currentIndex,
                        text = it,
                        enabled = lyricSplitEnabled,
                        mode = bilingualDisplayMode,
                        readingEnabled = lyricReadingEnabled,
                    )
                }.orEmpty()
        } else {
            emptyList()
        }
        val bilingualGapPx = with(density) { HifiSpacing.lyricBilingualGap.roundToPx() }
        val itemHeightPx = when {
            currentIndex < 0 -> with(density) { INTRO_RULER_SLOT_HEIGHT_DP.dp.roundToPx() }
            currentRows.isEmpty() -> lineHeightPx
            else -> currentRows.sumOf { row ->
                if (row.usesSecondaryStyle) translationLineHeightPx else lineHeightPx
            } + bilingualGapPx * (currentRows.size - 1).coerceAtLeast(0)
        }
        val offset = expandedLyricsScrollOffset(
            viewportHeightPx = viewportHeightPx,
            itemHeightPx = itemHeightPx,
            currentLineAnchorYPx = currentLineAnchorYPx,
        )
        val indexedScrollOffset = expandedLyricsIndexedScrollOffset(leadingPaddingPx, offset)
        val needsSnap = revealedLyricsKey != lyricsContentKey
        val currentLayoutInfo = listState.layoutInfo
        val visibleTarget = currentLayoutInfo.visibleItemsInfo
            .firstOrNull { it.index == currentDisplayItemIndex }
        val scrollDistance = visibleTarget?.let { itemInfo ->
            expandedLyricsGeometryScrollDelta(
                viewportStartOffsetPx = currentLayoutInfo.viewportStartOffset,
                viewportEndOffsetPx = currentLayoutInfo.viewportEndOffset,
                currentLinePositionPercent = lyricsCurrentLinePositionPercent,
                itemOffsetPx = itemInfo.offset,
                itemSizePx = itemInfo.size,
            )
        }
        val followDecision = expandedLyricsFollowDecision(
            needsSnap = needsSnap,
            suppressedIndex = suppressedFollowIndex,
            currentIndex = currentIndex,
            motionEnabled = motionEnabled,
            targetVisible = visibleTarget != null,
            scrollDistancePx = scrollDistance,
        )
        debugLedger.followMode = followDecision.mode.name
        debugLedger.followDeltaPx = scrollDistance ?: Float.NaN
        debugLedger.followTargetIndex = currentDisplayItemIndex

        layoutTrace.event {
            "follow-start mode=${followDecision.mode} distance=$scrollDistance snap=$needsSnap " +
                "interlude=$interludeKey ${traceContext()}"
        }
        if (followDecision.mode == ExpandedLyricsFollowMode.SPRING) {
            val followToken = ownedMotion.beginFollow()
            // Keep this follow transaction attached to lyric identity. Removing the
            // fading dots must neither restart its spring nor shorten a row's delay.
            val staggerDelays = currentLayoutInfo.visibleItemsInfo.associate { itemInfo ->
                itemInfo.key.toString() to classicLyricsStaggerDelayMs(
                    kotlin.math.abs(itemInfo.index - currentDisplayItemIndex),
                ) * 1_000_000L
            }.toMutableMap()
            val springDistance = requireNotNull(scrollDistance)
            val scrollAnimation = TargetBasedAnimation(
                animationSpec = classicLyricsScrollSpring(lineIntervalMs),
                typeConverter = Float.VectorConverter,
                initialValue = 0f,
                targetValue = springDistance,
            )
            var previousScroll = 0f
            var maxDelayNanos = 0L
            var followStillOwned = false
            try {
                // One scrolling mutation for the full follow animation. A drag
                // preempts it via LazyColumn's UserInput priority.
                listState.scroll(MutatePriority.Default) {
                val startNanos = withFrameNanos { it }
                while (true) {
                    val frameNanos = withFrameNanos { it }
                    val playTimeNanos = (frameNanos - startNanos).coerceAtLeast(0L)
                    if (!ownedMotion.recordFollowFrame(followToken, playTimeNanos, staggerDelays)) return@scroll
                    val actualPlayTimeNanos = playTimeNanos.coerceAtMost(scrollAnimation.durationNanos)
                    val actualScroll = scrollAnimation.getValueFromNanos(actualPlayTimeNanos)
                    debugLedger.followPx += scrollBy(actualScroll - previousScroll)
                    previousScroll = actualScroll

                    listState.layoutInfo.visibleItemsInfo.forEach { itemInfo ->
                        val key = itemInfo.key.toString()
                        val delayNanos = staggerDelays.getOrPut(key) {
                            classicLyricsStaggerDelayMs(
                                kotlin.math.abs(itemInfo.index - currentDisplayItemIndex),
                            ) * 1_000_000L
                        }
                        maxDelayNanos = maxOf(maxDelayNanos, delayNanos)
                        val delayedPlayTimeNanos = (playTimeNanos - delayNanos)
                            .coerceIn(0L, scrollAnimation.durationNanos)
                        val delayedScroll = scrollAnimation.getValueFromNanos(delayedPlayTimeNanos)
                        staggerOffsets[key] = classicLyricsLagOffset(
                            actualScrollPx = actualScroll,
                            delayedScrollPx = delayedScroll,
                        )
                    }
                    layoutTrace.sample(traceContext)
                    if (playTimeNanos >= scrollAnimation.durationNanos + maxDelayNanos) break
                }
                }
            } finally {
                followStillOwned = ownedMotion.clearFollowFrame(followToken)
                if (followStillOwned) staggerOffsets.clear()
            }
            if (!followStillOwned) return@LaunchedEffect
        } else if (followDecision.mode == ExpandedLyricsFollowMode.INSTANT) {
            check(scrollDistance != null)
            debugLedger.followPx += listState.scrollBy(scrollDistance)
        } else {
            // Explicit seek / new lyrics / first open: establish the *real*
            // measured row before aligning its center. The former estimated
            // offset could position a long wrapped lyric outside the viewport,
            // so the post-snap measurement was absent and no correction ran.
            ownedMotion.reset()
            listState.scrollToItem(currentDisplayItemIndex, scrollOffset = 0)
            withFrameNanos { }
            repeat(2) {
                val measuredInfo = listState.layoutInfo
                val measuredItem = measuredInfo.visibleItemsInfo
                    .firstOrNull { it.index == currentDisplayItemIndex }
                    ?: return@repeat
                val correction = expandedLyricsGeometryScrollDelta(
                    viewportStartOffsetPx = measuredInfo.viewportStartOffset,
                    viewportEndOffsetPx = measuredInfo.viewportEndOffset,
                    currentLinePositionPercent = lyricsCurrentLinePositionPercent,
                    itemOffsetPx = measuredItem.offset,
                    itemSizePx = measuredItem.size,
                )
                if (kotlin.math.abs(correction) <= 0.5f) return@repeat
                debugLedger.followPx += listState.scrollBy(correction)
                withFrameNanos { }
            }
            ownedMotion.reset()
        }
        revealedLyricsKey = lyricsContentKey
        suppressedFollowIndex = followDecision.nextSuppressedIndex
        scrollAuthority.followSettled()
        layoutTrace.sample(traceContext, force = true)
        layoutTrace.event { "follow-end ${traceContext()}" }
    }

    LyricsAreaEdgeFade(
        modifier = modifier.graphicsLayer {
            alpha = if (lyricsRevealed) 1f else 0f
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(ownedMotion.nestedScrollConnection)
                .onGloballyPositioned { debugListRootY = it.positionInRoot().y }
                .onSizeChanged { viewportHeightPx = it.height },
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = leadingPadding,
                bottom = trailingPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(lyricsLineSpacingDp.dp),
            horizontalAlignment = horizontalAlignment,
        ) {
            itemsIndexed(
                items = displayItems,
                key = { _, item -> item.key },
            ) { displayIndex, item ->
                val staggerOffsetY = staggerOffsets[item.key] ?: 0f
                var entered by remember(item.key) { mutableStateOf(false) }
                LaunchedEffect(item.key) { entered = true }
                val itemFadeAlpha by animateFloatAsState(
                    targetValue = if (entered) 1f else 0f,
                    animationSpec = tween(CLASSIC_LYRICS_FADE_MS),
                    label = "ownedLyricsEnterFade",
                )
                when (item) {
                    is ExpandedLyricDisplayItem.Intro -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPlaced { synchronizePosition() }
                            .graphicsLayer {
                                alpha = itemFadeAlpha
                                translationY = staggerOffsetY + ownedMotion.translationFor(item.key)
                            },
                    ) {
                        IntroProgressRuler(
                            colors = colors,
                            animate = isPlaying,
                            endTimeMs = item.endTimeMs,
                            positionMs = positionMs,
                            alignment = lyricsAlignment,
                        )
                    }
                    is ExpandedLyricDisplayItem.Line -> {
                        val index = item.lyricIndex
                        val line = item.line
                        DisposableEffect(layoutTrace, index) {
                            onDispose { layoutTrace.removed(index) }
                        }
                        val isCurrent = timed && index == currentIndex
                        val lineScale by animateFloatAsState(
                            targetValue = if (isCurrent) 1f else 0.97f,
                            animationSpec = spring(
                                stiffness = 100f,
                                dampingRatio = 0.88f,
                            ),
                            label = "classicLyricsLineScale",
                        )
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()
                        val pressScale = remember { Animatable(1f) }
                        LaunchedEffect(isPressed, motionEnabled) {
                            if (!motionEnabled) {
                                pressScale.snapTo(1f)
                            } else if (isPressed) {
                                pressScale.animateTo(0.985f, tween(90, easing = MicaMotion.Easing))
                            } else if (pressScale.value < 1f) {
                                pressScale.animateTo(1.015f, tween(120, easing = MicaMotion.Easing))
                                pressScale.animateTo(1f, tween(180, easing = MicaMotion.Easing))
                            }
                        }
                        val pressEmphasis by animateFloatAsState(
                            targetValue = if (isPressed) 1f else 0f,
                            animationSpec = tween(if (motionEnabled) 90 else 0, easing = MicaMotion.Easing),
                            label = "classicLyricsPressEmphasis",
                        )
                        val pressedColors = colors.copy(
                            secondary = lerp(colors.secondary, colors.primary, pressEmphasis * 0.35f),
                            tertiary = lerp(colors.tertiary, colors.primary, pressEmphasis * 0.35f),
                        )
                        val pressShadow = Shadow(
                            color = colors.primary.copy(alpha = 0.38f * pressEmphasis),
                            offset = Offset.Zero,
                            blurRadius = 12f * pressEmphasis,
                        )
                        LyricLineBlock(
                            text = line.text,
                            isCurrent = isCurrent,
                            colors = pressedColors,
                            textStyle = textStyle.copy(shadow = pressShadow),
                            colorSpec = if (isCurrent) {
                                tween(250, delayMillis = 250, easing = ClassicLyricsColorEasing)
                            } else {
                                tween(350, delayMillis = 250, easing = ClassicLyricsColorEasing)
                            },
                            maxLines = Int.MAX_VALUE,
                            lyricLine = line,
                            nextLineTimeMs = lyrics.getOrNull(index + 1)?.timeMs,
                            positionMs = positionMs,
                            positionRevision = renderState.positionRevision,
                            isPlaying = isPlaying,
                            textAlign = textAlign,
                            horizontalAlignment = horizontalAlignment,
                            bilingualDisplayMode = bilingualDisplayMode,
                            translationTextStyle = translationTextStyle.copy(shadow = pressShadow),
                            parts = renderState.document.lines.getOrNull(index)?.parts,
                            tokens = renderState.document.lines.getOrNull(index)?.tokens,
                            sourceFormat = renderState.document.format,
                            karaokeSyllableLift = lyricsWordAnimationPreset.syllableLiftEnabled,
                            karaokeDiscreteActiveCue = lyricsWordAnimationPreset.usesDiscreteCueFill,
                            karaokeWordFadeWidthEm = lyricsWordAnimationPreset.wordFadeWidthEm,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPlaced { coordinates ->
                                    // The upper rows need their FLIP start in this layout pass,
                                    // too. Waiting for snapshotFlow exposes the final raw Y first.
                                    synchronizePosition()
                                    // Synchronous layout-stage handoff, before graphicsLayer is
                                    // drawn: no one-frame +84px dip while a spring is starting.
                                    val receipt = preInterludeGeometry[item.key]
                                    if (activeInterlude != null &&
                                        (interludeBridgeActive || previousInterludeKey == null) &&
                                        !scrollAuthority.browsing &&
                                        index >= activeInterlude.nextLyricIndex &&
                                        receipt != null
                                    ) {
                                        // onPlaced's LayoutCoordinates belong to the
                                        // LyricLineBlock's modifier, not the Lazy item
                                        // placement authority: use the actual Lazy info
                                        // instead of subtracting unrelated root origins.
                                        val rawY = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key.toString() == item.key }
                                            ?.offset?.toFloat()
                                        if (rawY != null) {
                                            val naturalScroll = debugLedger.followPx - receipt.followConsumedPx
                                            ownedMotion.pin(
                                                item.key,
                                                receipt.visualViewportYPx - naturalScroll - rawY - staggerOffsetY,
                                            )
                                        }
                                    }
                                }
                                .graphicsLayer {
                                    clip = false
                                    alpha = itemFadeAlpha
                                    scaleX = lineScale * pressScale.value
                                    scaleY = lineScale * pressScale.value
                                    translationY = staggerOffsetY + ownedMotion.translationFor(item.key)
                                }
                                .onGloballyPositioned { coordinates ->
                                    if (layoutTrace.isEnabled()) {
                                        layoutTrace.placed(index) {
                                            if (!coordinates.isAttached) null else LyricsTracePlacement(
                                                displayIndex = displayIndex,
                                                keyHash = item.key.hashCode(),
                                                timeMs = line.timeMs,
                                                rootY = coordinates.positionInRoot().y,
                                                heightPx = coordinates.size.height,
                                                lagPx = staggerOffsets[item.key] ?: 0f,
                                            )
                                        }
                                        layoutTrace.sample(traceContext)
                                    }
                                }
                                .then(
                                    if (timed) {
                                        Modifier.clickable(
                                            interactionSource = interactionSource,
                                            indication = null,
                                        ) {
                                            surface.seek(index, scrollAuthority) { lyricTimeMs ->
                                                ownedMotion.reset()
                                                onLineClick(lyricTimeMs)
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                    is ExpandedLyricDisplayItem.Interlude -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPlaced { synchronizePosition() }
                            .graphicsLayer {
                                alpha = itemFadeAlpha
                                translationY = staggerOffsetY + ownedMotion.translationFor(item.key)
                            },
                    ) {
                        InterludeDots(
                            colors = colors,
                            animate = isPlaying,
                            startTimeMs = item.startTimeMs,
                            endTimeMs = (item.endTimeMs - INTERLUDE_END_LEAD_MS)
                                .coerceAtLeast(item.startTimeMs + 1),
                            positionMs = positionMs,
                            alignment = lyricsAlignment,
                        )
                    }
                }
            }
        }
    }
}

private data class ExpandedLyricsBrowseReflowReceipt(
    val key: String,
    val physicalTopPx: Float,
    val gestureGeneration: Int,
)

internal data class ExpandedLyricsLayoutTransition(
    val freezeScroll: Boolean,
    /** Keep viewport/padding fixed while lyrics chrome is still visible during close. */
    val snapshotViewport: Boolean,
    /** Hide list content until open layout settles, then snap once. */
    val hideUntilSettled: Boolean,
)

internal fun expandedLyricsLayoutTransition(
    lyricsPageOpen: Boolean,
    lyricsLayoutFocus: Float,
): ExpandedLyricsLayoutTransition {
    val closing = !lyricsPageOpen && lyricsLayoutFocus > 0.01f
    val opening = lyricsPageOpen && lyricsLayoutFocus < 0.999f
    return ExpandedLyricsLayoutTransition(
        freezeScroll = closing || opening,
        snapshotViewport = closing,
        hideUntilSettled = opening,
    )
}

internal fun classicLyricsStaggerDelayMs(distance: Int): Long {
    var delaySeconds = 0.0
    var stepSeconds = 0.05
    repeat(distance.coerceAtLeast(0)) {
        delaySeconds += stepSeconds
        stepSeconds /= 1.05
    }
    return (delaySeconds * 1_000).toLong()
}

internal fun classicLyricsLagOffset(actualScrollPx: Float, delayedScrollPx: Float): Float =
    (actualScrollPx - delayedScrollPx) * 0.25f

private const val INTERLUDE_END_LEAD_MS = 500
private const val INTERLUDE_TAIL_MS = 800
private const val CLASSIC_LYRICS_FADE_MS = 250
private val ClassicLyricsColorEasing = CubicBezierEasing(0.39f, 0.575f, 0.565f, 1f)

internal fun classicLyricsMoveSpring(intervalMs: Int) = spring<IntOffset>(
    stiffness = classicLyricsMoveStiffness(intervalMs),
    dampingRatio = CLASSIC_LYRICS_DYNAMIC_DAMPING_RATIO,
)

internal fun classicLyricsScrollSpring(intervalMs: Int) = spring<Float>(
    stiffness = classicLyricsMoveStiffness(intervalMs),
    dampingRatio = CLASSIC_LYRICS_DYNAMIC_DAMPING_RATIO,
)

internal fun classicLyricsMoveStiffness(intervalMs: Int): Float {
    val clamped = intervalMs.coerceIn(100, 800)
    val ratio = 1f - (clamped - 100f) / 700f
    return 170f + ratio.pow(0.2f) * 50f
}

private const val CLASSIC_LYRICS_DYNAMIC_DAMPING_RATIO = 1.16f
private const val INTRO_RULER_SLOT_HEIGHT_DP = 20
private const val INTRO_RULER_WIDTH_DP = 72
private const val INTRO_RULER_STROKE_HEIGHT_DP = 2
private const val INTRO_RULER_HEAD_WIDTH_DP = 6
private const val INTRO_ENTER_FADE_MS = 240
private const val INTRO_EXIT_LEAD_MS = 450

internal data class ClassicIntroRulerVisuals(
    val fillProgress: Float,
    val globalAlpha: Float,
    val exitShiftFraction: Float,
    val headGlowAlpha: Float,
)

internal fun classicIntroRulerVisuals(
    endMs: Int,
    positionMs: Int,
    animatePulse: Boolean = true,
): ClassicIntroRulerVisuals {
    val duration = endMs.coerceAtLeast(1)
    val elapsed = positionMs.coerceIn(0, duration)
    val fillDuration = (duration - INTRO_EXIT_LEAD_MS).coerceAtLeast(1).toFloat()
    val fillProgress = (elapsed / fillDuration).coerceIn(0f, 1f)

    val enterAlpha = if (elapsed < INTRO_ENTER_FADE_MS) {
        (elapsed.toFloat() / INTRO_ENTER_FADE_MS).coerceIn(0f, 1f)
    } else {
        1f
    }

    val remaining = duration - elapsed
    val exitFraction = if (remaining < INTRO_EXIT_LEAD_MS) {
        val raw = ((INTRO_EXIT_LEAD_MS - remaining).toFloat() / INTRO_EXIT_LEAD_MS).coerceIn(0f, 1f)
        // Smooth FastOutSlowIn cubic-style curve matching MicaMotion feel.
        raw * raw * (3f - 2f * raw)
    } else {
        0f
    }

    val globalAlpha = (enterAlpha * (1f - exitFraction)).coerceIn(0f, 1f)
    val headGlowAlpha = if (animatePulse) {
        0.55f + 0.45f * (0.5f + 0.5f * kotlin.math.sin(elapsed * 0.006f))
    } else {
        0.75f
    }

    return ClassicIntroRulerVisuals(
        fillProgress = fillProgress,
        globalAlpha = globalAlpha,
        exitShiftFraction = exitFraction,
        headGlowAlpha = headGlowAlpha.coerceIn(0f, 1f),
    )
}

@Composable
internal fun IntroProgressRuler(
    colors: PlayerContentColors,
    animate: Boolean,
    endTimeMs: Int,
    positionMs: Int,
    alignment: LyricsPageAlignment,
) {
    val motionEnabled = rememberMicaMotionEnabled()
    val framePositionMs = rememberClassicInterludePositionMs(positionMs, animate && motionEnabled)
    val visuals = classicIntroRulerVisuals(
        endMs = endTimeMs,
        positionMs = framePositionMs,
        animatePulse = animate && motionEnabled,
    )
    val boxAlignment = when (alignment) {
        LyricsPageAlignment.START -> Alignment.CenterStart
        LyricsPageAlignment.CENTER -> Alignment.Center
        LyricsPageAlignment.END -> Alignment.CenterEnd
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(INTRO_RULER_SLOT_HEIGHT_DP.dp)
            .graphicsLayer {
                alpha = if (motionEnabled) visuals.globalAlpha else 0.85f
                translationY = if (motionEnabled) -4.dp.toPx() * visuals.exitShiftFraction else 0f
            },
        contentAlignment = boxAlignment,
    ) {
        Canvas(
            modifier = Modifier
                .width(INTRO_RULER_WIDTH_DP.dp)
                .height(INTRO_RULER_STROKE_HEIGHT_DP.dp),
        ) {
            // 0dp sharp track
            drawRect(
                color = colors.primary.copy(alpha = 0.22f),
                topLeft = Offset.Zero,
                size = size,
            )
            val fillWidth = (size.width * visuals.fillProgress).coerceIn(0f, size.width)
            if (fillWidth > 0f) {
                drawRect(
                    color = colors.primary.copy(alpha = 0.85f),
                    topLeft = Offset.Zero,
                    size = Size(fillWidth, size.height),
                )
                val headWidth = INTRO_RULER_HEAD_WIDTH_DP.dp.toPx().coerceAtMost(fillWidth)
                drawRect(
                    color = colors.primary.copy(alpha = visuals.headGlowAlpha),
                    topLeft = Offset(fillWidth - headWidth, 0f),
                    size = Size(headWidth, size.height),
                )
            }
        }
    }
}

@Composable
internal fun InterludeDots(
    colors: PlayerContentColors,
    animate: Boolean,
    startTimeMs: Int,
    endTimeMs: Int,
    positionMs: Int,
    alignment: LyricsPageAlignment,
) {
    val motionEnabled = rememberMicaMotionEnabled()
    val framePositionMs = rememberClassicInterludePositionMs(positionMs, animate && motionEnabled)
    val visuals = classicInterludeVisuals(startTimeMs, endTimeMs, framePositionMs)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = if (motionEnabled) visuals.globalAlpha else 0.85f
                scaleX = if (motionEnabled) visuals.scale else 1f
                scaleY = if (motionEnabled) visuals.scale else 1f
            },
        horizontalArrangement = when (alignment) {
            LyricsPageAlignment.START -> Arrangement.spacedBy(6.dp, Alignment.Start)
            LyricsPageAlignment.CENTER -> Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            LyricsPageAlignment.END -> Arrangement.spacedBy(6.dp, Alignment.End)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        alpha = if (motionEnabled) visuals.dotAlpha[index] else 1f
                    }
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(colors.primary),
            )
        }
    }
}

internal data class ClassicInterludeVisuals(
    val scale: Float,
    val globalAlpha: Float,
    val dotAlpha: List<Float>,
)

internal fun classicInterludeVisuals(startMs: Int, endMs: Int, positionMs: Int): ClassicInterludeVisuals {
    val duration = (endMs - startMs).coerceAtLeast(1)
    val elapsed = (positionMs - startMs).coerceIn(0, duration)
    val breatheDuration = duration.toFloat() / kotlin.math.ceil(duration / 1500f).coerceAtLeast(1f)
    var scale = kotlin.math.sin(1.5f * Math.PI.toFloat() - elapsed / breatheDuration * 2f) / 20f + 1f
    var globalAlpha = 1f

    if (elapsed < 2_000) scale *= 1f - 2f.pow(-10f * elapsed / 2_000f)
    if (elapsed < 500) globalAlpha = 0f
    else if (elapsed < 1_000) globalAlpha = (elapsed - 500f) / 500f

    val remaining = duration - elapsed
    if (remaining < 750) scale *= 1f - easeInOutBack((750f - remaining) / 1500f)
    if (remaining < 375) globalAlpha *= (remaining / 375f).coerceIn(0f, 1f)

    val dotsDuration = (duration - INTERLUDE_TAIL_MS).coerceAtLeast(1).toFloat()
    val dotAlpha = List(3) { index ->
        val offset = dotsDuration / 3f * index
        (((elapsed - offset) * 3f / dotsDuration) * 0.75f).coerceIn(0.25f, 1f)
    }
    return ClassicInterludeVisuals(
        scale = scale.coerceAtLeast(0f) * 0.7f,
        globalAlpha = globalAlpha.coerceIn(0f, 1f),
        dotAlpha = dotAlpha,
    )
}

private fun easeInOutBack(x: Float): Float {
    val c2 = 1.70158f * 1.525f
    return if (x < 0.5f) {
        (2f * x).pow(2) * ((c2 + 1f) * 2f * x - c2) / 2f
    } else {
        ((2f * x - 2f).pow(2) * ((c2 + 1f) * (2f * x - 2f) + c2) + 2f) / 2f
    }
}

private fun Float.pow(power: Float): Float = Math.pow(toDouble(), power.toDouble()).toFloat()
private fun Float.pow(power: Int): Float = pow(power.toFloat())

@Composable
internal fun rememberClassicInterludePositionMs(anchorPositionMs: Int, running: Boolean): Int {
    // D3: pausing freezes the last drawn animation phase. Resuming continues
    // from it; ordinary player time updates do not restart the dots at frame 0.
    var framePositionMs by remember { mutableIntStateOf(anchorPositionMs) }
    var previousPlayerPositionMs by remember { mutableIntStateOf(anchorPositionMs) }
    LaunchedEffect(anchorPositionMs, running) {
        val jumped = anchorPositionMs < previousPlayerPositionMs ||
            anchorPositionMs - previousPlayerPositionMs > 250
        previousPlayerPositionMs = anchorPositionMs
        if (jumped) framePositionMs = anchorPositionMs
        if (!running) return@LaunchedEffect
        val base = maxOf(framePositionMs, anchorPositionMs)
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            framePositionMs = base + ((now - start).coerceAtLeast(0L) / 1_000_000L).toInt()
        }
    }
    return framePositionMs
}

internal fun expandedLyricsCurrentLineAnchorYPx(
    viewportHeightPx: Int,
    currentLinePositionPercent: Int,
): Float {
    if (viewportHeightPx <= 0) return 0f
    val normalizedPercent = currentLinePositionPercent.coerceIn(
        MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT,
        MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT,
    )
    return viewportHeightPx * (normalizedPercent / 100f)
}

internal enum class ExpandedLyricsFollowMode {
    SPRING,
    INSTANT,
    SNAP,
}

internal data class ExpandedLyricsFollowDecision(
    val mode: ExpandedLyricsFollowMode,
    val nextSuppressedIndex: Int?,
)

internal fun expandedLyricsFollowDecision(
    needsSnap: Boolean,
    suppressedIndex: Int?,
    currentIndex: Int,
    motionEnabled: Boolean,
    targetVisible: Boolean,
    scrollDistancePx: Float?,
): ExpandedLyricsFollowDecision {
    val suppressThisLine = suppressedIndex != null && suppressedIndex == currentIndex
    val useSpring = motionEnabled &&
        !needsSnap &&
        !suppressThisLine &&
        targetVisible &&
        scrollDistancePx != null &&
        kotlin.math.abs(scrollDistancePx) > 1f
    val mode = when {
        useSpring -> ExpandedLyricsFollowMode.SPRING
        targetVisible && scrollDistancePx != null -> ExpandedLyricsFollowMode.INSTANT
        else -> ExpandedLyricsFollowMode.SNAP
    }
    return ExpandedLyricsFollowDecision(
        mode = mode,
        nextSuppressedIndex = if (needsSnap) currentIndex else null,
    )
}

/** Match LazyListItemInfo.offset to LazyListLayoutInfo's own coordinate system. */
internal fun expandedLyricsGeometryScrollDelta(
    viewportStartOffsetPx: Int,
    viewportEndOffsetPx: Int,
    currentLinePositionPercent: Int,
    itemOffsetPx: Int,
    itemSizePx: Int,
): Float {
    val span = (viewportEndOffsetPx - viewportStartOffsetPx).coerceAtLeast(0)
    val anchor = viewportStartOffsetPx + expandedLyricsCurrentLineAnchorYPx(
        viewportHeightPx = span,
        currentLinePositionPercent = currentLinePositionPercent,
    )
    return itemOffsetPx + itemSizePx / 2f - anchor
}

internal data class ExpandedLyricsAnchorRangePadding(
    val leadingPx: Int,
    val trailingPx: Int,
)

internal fun expandedLyricsAnchorRangePaddingPx(
    viewportHeightPx: Int,
    itemHeightPx: Int,
): ExpandedLyricsAnchorRangePadding {
    if (viewportHeightPx <= 0) return ExpandedLyricsAnchorRangePadding(0, 0)
    val lowestAnchor = expandedLyricsCurrentLineAnchorYPx(
        viewportHeightPx = viewportHeightPx,
        currentLinePositionPercent = MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT,
    )
    val highestAnchor = expandedLyricsCurrentLineAnchorYPx(
        viewportHeightPx = viewportHeightPx,
        currentLinePositionPercent = MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT,
    )
    return ExpandedLyricsAnchorRangePadding(
        leadingPx = expandedLyricsLeadingPaddingPx(
            viewportHeightPx = viewportHeightPx,
            itemHeightPx = itemHeightPx,
            currentLineAnchorYPx = lowestAnchor,
        ),
        trailingPx = expandedLyricsTrailingPaddingPx(
            viewportHeightPx = viewportHeightPx,
            currentLineAnchorYPx = highestAnchor,
        ),
    )
}

internal fun expandedLyricsScrollOffset(
    viewportHeightPx: Int,
    itemHeightPx: Int,
    currentLineAnchorYPx: Float?,
): Int {
    if (viewportHeightPx <= 0) return 0
    val anchor = currentLineAnchorYPx
        ?.takeIf { it.isFinite() && it > 0f }
        ?: (viewportHeightPx / 2f)
    return -((anchor - itemHeightPx / 2f).coerceAtLeast(0f)).roundToInt()
}

internal fun expandedLyricsIndexedScrollOffset(leadingPaddingPx: Int, viewportOffsetPx: Int): Int =
    leadingPaddingPx + viewportOffsetPx

internal fun expandedLyricsTrailingPaddingPx(
    viewportHeightPx: Int,
    currentLineAnchorYPx: Float?,
): Int {
    if (viewportHeightPx <= 0) return 0
    val anchor = currentLineAnchorYPx
        ?.takeIf { it.isFinite() && it > 0f }
        ?: (viewportHeightPx / 2f)
    return (viewportHeightPx - anchor).coerceAtLeast(0f).roundToInt()
}

internal fun expandedLyricsLeadingPaddingPx(
    viewportHeightPx: Int,
    itemHeightPx: Int,
    currentLineAnchorYPx: Float?,
): Int {
    if (viewportHeightPx <= 0) return 0
    val anchor = currentLineAnchorYPx
        ?.takeIf { it.isFinite() && it > 0f }
        ?: (viewportHeightPx / 2f)
    return (anchor - itemHeightPx / 2f).coerceAtLeast(0f).roundToInt()
}

private fun TextStyle.withFontSizeSp(fontSizeSp: Int): TextStyle {
    val lineHeightRatio = if (fontSize.value > 0f) lineHeight.value / fontSize.value else 1.45f
    return copy(
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * lineHeightRatio).sp,
    )
}

private fun LyricsPageAlignment.toTextAlign(): TextAlign = when (this) {
    LyricsPageAlignment.START -> TextAlign.Start
    LyricsPageAlignment.CENTER -> TextAlign.Center
    LyricsPageAlignment.END -> TextAlign.End
}

private fun LyricsPageAlignment.toHorizontalAlignment(): Alignment.Horizontal = when (this) {
    LyricsPageAlignment.START -> Alignment.Start
    LyricsPageAlignment.CENTER -> Alignment.CenterHorizontally
    LyricsPageAlignment.END -> Alignment.End
}
