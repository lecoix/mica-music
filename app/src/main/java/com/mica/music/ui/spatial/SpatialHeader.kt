package com.mica.music.ui.spatial

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mica.music.data.Song
import com.mica.music.data.SongTitleDisplay
import com.mica.music.imaging.CoverDecodeTarget
import com.mica.music.ui.components.SongCover
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import kotlin.math.roundToInt

internal val SpatialHeaderContentHeight = 76.dp
internal val SpatialTrackRowHeight = 64.dp

/**
 * 顶栏品牌 + 可横滑扩展 Tab 导轨 + 2dp 主墨色平滑游标。
 * [recedeProgress] 0f = 正常显示，1f = 二级详情展开时上推淡出。
 */
@Composable
internal fun SpatialAppHeader(
    tabs: List<SpatialTab>,
    activeTab: SpatialTab,
    statusLabel: String,
    statusBarTopPadding: Dp,
    recedeProgressProvider: () -> Float,
    onSelectTab: (SpatialTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val motionEnabled = rememberMicaMotionEnabled()
    val density = LocalDensity.current
    val tabScrollState = rememberScrollState()
    val tabBounds = remember { mutableStateMapOf<SpatialTab, Pair<Float, Float>>() }

    val activeBound = tabBounds[activeTab]
    val targetIndicatorX = with(density) { (activeBound?.first ?: 0f).toDp() }
    val targetIndicatorW = with(density) { (activeBound?.second ?: 28f * density.density).toDp() }

    val indicatorX by animateDpAsState(
        targetValue = targetIndicatorX,
        animationSpec = MicaMotion.tweenDp(motionEnabled, 260),
        label = "spatialTabIndicatorX",
    )
    val indicatorW by animateDpAsState(
        targetValue = targetIndicatorW,
        animationSpec = MicaMotion.tweenDp(motionEnabled, 260),
        label = "spatialTabIndicatorW",
    )

    // 切换 Tab 时自动把目标 Tab 滚入可视区域中央
    LaunchedEffect(activeTab, activeBound) {
        val (leftPx, widthPx) = activeBound ?: return@LaunchedEffect
        val targetScroll = (leftPx - 96f + widthPx * 0.5f).roundToInt().coerceAtLeast(0)
        if (motionEnabled) {
            tabScrollState.animateScrollTo(targetScroll.coerceAtMost(tabScrollState.maxValue))
        } else {
            tabScrollState.scrollTo(targetScroll.coerceAtMost(tabScrollState.maxValue))
        }
    }

    val maxShiftPx = with(density) { (-16.dp).toPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = recedeProgressProvider().coerceIn(0f, 1f)
                translationY = maxShiftPx * p
                alpha = (1f - p).coerceIn(0f, 1f)
            }
            .background(palette.canvas)
            .padding(top = statusBarTopPadding),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(SpatialHeaderContentHeight)
                .padding(top = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = "MICA",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.8.sp,
                    color = palette.textPrimary,
                )
                Text(
                    text = statusLabel,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 0.7.sp,
                    color = palette.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(tabScrollState)
                    .padding(horizontal = 18.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab ->
                        val selected = tab == activeTab
                        Box(
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    val newX = coords.positionInParent().x
                                    val newW = coords.size.width.toFloat()
                                    val prev = tabBounds[tab]
                                    if (prev == null || kotlin.math.abs(prev.first - newX) > 0.5f || kotlin.math.abs(prev.second - newW) > 0.5f) {
                                        tabBounds[tab] = newX to newW
                                    }
                                }
                                .clickable { onSelectTab(tab) }
                                .padding(top = 6.dp, bottom = 10.dp),
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 13.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) palette.textPrimary else palette.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (activeBound != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset { IntOffset(indicatorX.roundToPx(), 0) }
                            .width(indicatorW)
                            .height(2.dp)
                            .background(palette.ink),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)
    }
}

/** 0dp 绝对直角封面 + 1px 防溶边内描边（可选底边播放进度细线，纯绘制阶段读取零重组）。 */
@Composable
internal fun SpatialCoverBox(
    albumArtUri: String?,
    fallbackColor: Color,
    modifier: Modifier = Modifier,
    decodeTarget: CoverDecodeTarget? = CoverDecodeTarget.forCompactCover(),
    liveProgressProvider: (() -> Float)? = null,
    insetBorder: Boolean = false,
) {
    val palette = LocalSpatialPalette.current
    Box(
        modifier = modifier
            .then(
                if (insetBorder) {
                    Modifier
                        .border(1.dp, palette.hairline)
                        .padding(6.dp)
                } else {
                    Modifier
                },
            )
            .drawWithContent {
                drawContent()
                if (liveProgressProvider != null) {
                    val frac = liveProgressProvider().coerceIn(0f, 1f)
                    val lineH = 2.dp.toPx()
                    drawRect(
                        color = palette.ink,
                        topLeft = Offset(0f, size.height - lineH),
                        size = Size(size.width * frac, lineH),
                    )
                }
                drawRect(
                    color = palette.coverStroke,
                    style = Stroke(width = 1.dp.toPx()),
                )
            },
    ) {
        SongCover(
            albumArtUri = albumArtUri,
            fallbackColor = fallbackColor,
            contentScale = ContentScale.Crop,
            decodeTarget = decodeTarget,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 歌单 2×2 绝对直角四宫格封面（1dp hairline 网格 + 1px 外内描边）。 */
@Composable
internal fun SpatialCollageCover(
    songs: List<Song>,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val slots = remember(songs) {
        if (songs.isEmpty()) {
            emptyList()
        } else {
            List(4) { i -> songs[i % songs.size] }
        }
    }
    Box(
        modifier = modifier
            .background(palette.hairline)
            .drawWithContent {
                drawContent()
                drawRect(
                    color = palette.coverStroke,
                    style = Stroke(width = 1.dp.toPx()),
                )
            },
    ) {
        if (slots.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.canvasElevated),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "PL",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = palette.textMuted,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    SongCover(
                        albumArtUri = slots[0].albumArtUri,
                        fallbackColor = Color(slots[0].coverColorArgb),
                        contentScale = ContentScale.Crop,
                        decodeTarget = CoverDecodeTarget.forCompactCover(),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    SongCover(
                        albumArtUri = slots[1].albumArtUri,
                        fallbackColor = Color(slots[1].coverColorArgb),
                        contentScale = ContentScale.Crop,
                        decodeTarget = CoverDecodeTarget.forCompactCover(),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    SongCover(
                        albumArtUri = slots[2].albumArtUri,
                        fallbackColor = Color(slots[2].coverColorArgb),
                        contentScale = ContentScale.Crop,
                        decodeTarget = CoverDecodeTarget.forCompactCover(),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    SongCover(
                        albumArtUri = slots[3].albumArtUri,
                        fallbackColor = Color(slots[3].coverColorArgb),
                        contentScale = ContentScale.Crop,
                        decodeTarget = CoverDecodeTarget.forCompactCover(),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

/** 列表顶部等宽眉栏（左：统计摘要；右：搜索 / 排序 / 跳转播放中）。 */
@Composable
internal fun SpatialEyebrowBar(
    leftLabel: String,
    actions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = leftLabel,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 0.5.sp,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actions()
        }
    }
}

@Composable
internal fun SpatialEyebrowAction(
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Text(
        text = label,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.sp,
        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
        color = if (highlighted) palette.ink else palette.textSecondary,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

/**
 * 瑞士 0dp 歌曲行（64dp 高）：
 * 当 [isActiveSlot] 为 true 时仅保留等高占位（alpha = 0），把实体位置让给顶层的唯一 #magnetic-playhead！
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpatialTrackRow(
    song: Song,
    cueIndexLabel: String,
    stripParentheses: Boolean,
    isActiveSlot: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val displayTitle = remember(song.title, stripParentheses) {
        SongTitleDisplay.displayTitle(song.title, stripParentheses)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(SpatialTrackRowHeight)
            .alpha(if (isActiveSlot) 0f else 1f)
            .then(
                if (isActiveSlot) {
                    Modifier
                } else {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onMoreClick,
                    )
                },
            )
            .padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpatialCoverBox(
            albumArtUri = song.albumArtUri,
            fallbackColor = Color(song.coverColorArgb),
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = displayTitle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$cueIndexLabel · ${song.artist.ifBlank { "未知艺术家" }}",
                fontSize = 11.5.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = song.metadata.formatLabel.ifBlank { "AUDIO" },
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                letterSpacing = 0.6.sp,
                color = palette.textMuted,
            )
            Text(
                text = formatSpatialClock(song.durationSec * 1000),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = palette.textSecondary,
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clickable(enabled = !isActiveSlot, onClick = onMoreClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = "更多操作",
                tint = palette.textMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 基于 LazyListState.layoutInfo 零开销观测当前曲目槽位位置（适配 10,000 首歌曲）。
 * [headerItemCount] 表示 LazyColumn 中位于歌曲项之前的头部 item 数量（如眉栏、专辑头）。
 */
@Composable
internal fun rememberActiveSlotObservation(
    listState: LazyListState,
    activeSongIndex: Int,
    headerItemCount: Int,
    listTopInRootPx: Float,
): ActiveSlotObservation {
    return remember(listState, activeSongIndex, headerItemCount, listTopInRootPx) {
        derivedStateOf {
            if (activeSongIndex < 0) {
                ActiveSlotObservation.None
            } else {
                val targetItemIndex = activeSongIndex + headerItemCount
                val layoutInfo = listState.layoutInfo
                val visible = layoutInfo.visibleItemsInfo
                val firstVisible = visible.firstOrNull()?.index ?: 0
                val lastVisible = visible.lastOrNull()?.index ?: -1
                val matched = visible.firstOrNull { it.index == targetItemIndex }
                ActiveSlotObservation(
                    activeIndexInList = targetItemIndex,
                    firstVisibleIndex = firstVisible,
                    lastVisibleIndex = lastVisible,
                    slotTopInRootPx = matched?.let { listTopInRootPx + it.offset },
                )
            }
        }
    }.value
}

/** SpatialShellHost 根容器在 Compose Root 中的原点，供所有 FLIP/槽位坐标统一换算为宿主本地像素。 */
internal val LocalSpatialHostOrigin = compositionLocalOf<() -> Offset> { { Offset.Zero } }

/** 捕获组件在 SpatialShellHost 局部坐标系中的精确 Rect（自动扣除宿主原点偏移）。 */
internal fun Modifier.captureRootBounds(onBounds: (Rect) -> Unit): Modifier =
    this.then(
        Modifier.onGloballyPositioned { coords ->
            val rect = coords.boundsInRoot()
            if (rect.width > 0f && rect.height > 0f) {
                onBounds(rect)
            }
        },
    )

/** 在 Composable 中安全捕获相对 SpatialShellHost 原点的未裁切 Rect（推荐用于所有 FLIP 起点与终点）。 */
@Composable
internal fun Modifier.captureHostBounds(onBounds: (Rect) -> Unit): Modifier {
    val hostOriginProvider = LocalSpatialHostOrigin.current
    return this.onGloballyPositioned { coords ->
        val size = coords.size
        if (size.width > 0 && size.height > 0) {
            val pos = coords.positionInRoot()
            val origin = hostOriginProvider()
            val left = pos.x - origin.x
            val top = pos.y - origin.y
            onBounds(Rect(left, top, left + size.width, top + size.height))
        }
    }
}
