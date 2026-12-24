package com.mica.music.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import com.mica.music.R
import com.mica.music.data.ArtistNames
import com.mica.music.data.LibraryAnalyzer
import com.mica.music.data.Song
import com.mica.music.data.SongListInfoVisibility
import com.mica.music.data.SongTrailingInfo
import com.mica.music.imaging.CoverDecodeTarget
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.ui.theme.QualityTierColors
import com.mica.music.ui.theme.coverColor

/**
 * 列表行：
 * - isCurrent：是否为"当前选中"的歌，决定紫色左侧条 + 标题着色
 * - isPlaying：是否真实在出声，决定动态均衡器图标的显示与动画
 *
 * 这两个状态分开是为了暂停场景：暂停时仍然是"当前曲"，但不应该有动态条。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song,
    trackNumber: String? = null,
    trailingLabel: String? = null,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    showCover: Boolean = true,
    compact: Boolean = false,
    subtitleOverride: String? = null,
    infoVisibility: SongListInfoVisibility = SongListInfoVisibility(),
    modifier: Modifier = Modifier,
) {
    val titleStyle = if (compact) MicaTheme.typography.bodyMd else MicaTheme.typography.bodyLg
    val rowHeight = if (compact) 48.dp else HifiSize.listRowHeight
    val qualityBadge = songQualityBadgeLabel(song, infoVisibility).takeIf { subtitleOverride == null }
    val artistDisplay = ArtistNames.normalizeDisplay(song.artist)
    val rowContentDescription = if (selectionMode) {
        if (isSelected) {
            stringResource(R.string.cd_song_deselect, song.title, artistDisplay)
        } else {
            stringResource(R.string.cd_song_select, song.title, artistDisplay)
        }
    } else if (!compact && qualityBadge != null) {
        stringResource(R.string.cd_song_play_with_quality, song.title, artistDisplay, qualityBadge)
    } else {
        stringResource(R.string.cd_song_play, song.title, artistDisplay)
    }
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .clearAndSetSemantics {
                    contentDescription = rowContentDescription
                    selected = if (selectionMode) isSelected else isCurrent
                    role = Role.Button
                }
                .then(
                    if (selectionMode) {
                        Modifier.clickable(onClick = onClick)
                    } else if (onLongClick != null) {
                        Modifier.combinedClickable(
                            onClick = onClick,
                            onLongClick = onLongClick,
                        )
                    } else {
                        Modifier.clickable(onClick = onClick)
                    },
                )
                // 与 LibraryStatsRow 右侧（排序/重载）同一内容边距
                .padding(end = HifiSpacing.lg),
        ) {
            Box(
                Modifier
                    .width(HifiSize.accentBarWidth)
                    .fillMaxHeight()
                    .background(if (isCurrent) MicaTheme.colors.accent else Color.Transparent)
            )

            Spacer(Modifier.width(HifiSpacing.md))

            trackNumber?.let { number ->
                Text(
                    text = number,
                    style = MicaTheme.typography.monoSm,
                    color = if (isCurrent) MicaTheme.colors.accent else MicaTheme.colors.textTertiary,
                    maxLines = 1,
                    modifier = Modifier.width(28.dp),
                )
                Spacer(Modifier.width(HifiSpacing.sm))
            }

            if (showCover) {
                SongCover(
                    albumArtUri = song.albumArtUri,
                    fallbackColor = song.coverColor,
                    contentDescription = null,
                    noCoverPlaceholderResId = R.drawable.no_cover_placeholder_small,
                    decodeTarget = CoverDecodeTarget.forCompactCover(),
                    crossfadeMillis = 0,
                    modifier = Modifier.size(HifiSize.coverSm),
                )
                Spacer(Modifier.width(HifiSpacing.md))
            }

            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = song.title,
                        style = titleStyle,
                        color = if (isCurrent) MicaTheme.colors.accent else MicaTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isPlaying) {
                        Spacer(Modifier.width(HifiSpacing.sm))
                        PlayingIndicator(modifier = Modifier.size(12.dp))
                    }
                }
                if (!compact || subtitleOverride != null) {
                    SongSubtitleLine(
                        song = song,
                        visibility = infoVisibility,
                        subtitleOverride = subtitleOverride,
                    )
                }
            }

            Spacer(Modifier.width(HifiSpacing.xs))

            if (selectionMode) {
                SongSelectionCheckbox(selected = isSelected)
            } else {
                (trailingLabel ?: songTrailingLabel(song, infoVisibility.trailingInfo))?.let { label ->
                    Text(
                        text = label,
                        style = MicaTheme.typography.monoSm,
                        color = MicaTheme.colors.textTertiary,
                    )
                }
            }
        }
    }
}

internal fun songTrailingLabel(song: Song, mode: SongTrailingInfo): String? = when (mode) {
    SongTrailingInfo.PLAY_COUNT -> song.playCount.toString()
    SongTrailingInfo.FORMAT -> song.metadata.formatLabel
    SongTrailingInfo.DURATION -> song.durationLabel
    SongTrailingInfo.NONE -> null
}

internal fun songQualityBadgeLabel(song: Song, visibility: SongListInfoVisibility): String? =
    if (visibility.showSongQualityTier) LibraryAnalyzer.qualityBadgeLabel(song.metadata) else null

internal fun songSubtitle(
    song: Song,
    visibility: SongListInfoVisibility,
    playCountFormatter: (Int) -> String = { count -> if (count == 1) "1 play" else "$count plays" },
): String =
    listOfNotNull(
        ArtistNames.normalizeDisplay(song.artist).takeIf { visibility.showSongArtist },
        song.album.takeIf { visibility.showSongAlbum },
        playCountFormatter(song.playCount).takeIf { visibility.showSongPlayCount && song.playCount > 0 },
        song.durationLabel.takeIf { visibility.showSongDuration && song.durationSec > 0 },
    ).joinToString(" · ")

private data class QualityBadgeBitmapKey(
    val label: String,
    val colorArgb: Int,
    val widthPx: Int,
    val heightPx: Int,
)

private val qualityBadgeBitmapCache = ConcurrentHashMap<QualityBadgeBitmapKey, ImageBitmap>()

private fun renderQualityBadgeBitmap(
    label: String,
    color: Color,
    density: Density,
    layoutDirection: LayoutDirection,
    widthPx: Int,
    heightPx: Int,
): ImageBitmap? {
    val key = QualityBadgeBitmapKey(label, color.toArgb(), widthPx, heightPx)
    qualityBadgeBitmapCache[key]?.let { return it }
    val vector = tracedQualityBadgeVector(label) ?: return null
    val bitmap = ImageBitmap(widthPx, heightPx)
    val canvas = Canvas(bitmap)
    val drawScope = CanvasDrawScope()
    val size = Size(widthPx.toFloat(), heightPx.toFloat())
    drawScope.draw(density, layoutDirection, canvas, size) {
        drawRect(color = color, size = size)
        val inset = 1.05.dp.toPx()
        val scale = minOf(
            (size.width - inset * 2f) / vector.width,
            (size.height - inset * 2f) / vector.height,
        )
        val left = (size.width - vector.width * scale) / 2f
        val top = (size.height - vector.height * scale) / 2f + 0.2.dp.toPx()
        withTransform({
            translate(left = left, top = top)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            drawPath(
                path = vector.path,
                color = Color.White,
                blendMode = BlendMode.DstOut,
            )
        }
    }
    if (qualityBadgeBitmapCache.size >= 32) {
        qualityBadgeBitmapCache.clear()
    }
    qualityBadgeBitmapCache[key] = bitmap
    return bitmap
}

@Composable
internal fun SongQualityBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    val color = QualityTierColors.of(label, MicaTheme.colors.isDark) ?: MicaTheme.colors.textTertiary
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val widthPx = with(density) { 14.dp.roundToPx().coerceAtLeast(1) }
    val heightPx = with(density) { 9.dp.roundToPx().coerceAtLeast(1) }
    val badgeBitmap = remember(label, color, widthPx, heightPx, density.density, layoutDirection) {
        renderQualityBadgeBitmap(label, color, density, layoutDirection, widthPx, heightPx)
    } ?: return
    Box(
        modifier = modifier
            .width(14.dp)
            .height(9.dp)
            .drawBehind {
                drawImage(
                    image = badgeBitmap,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                )
            },
    )
}

@Composable
internal fun SongSubtitleLine(
    song: Song,
    visibility: SongListInfoVisibility,
    subtitleOverride: String? = null,
    modifier: Modifier = Modifier,
) {
    val badge = if (subtitleOverride == null) songQualityBadgeLabel(song, visibility) else null
    val resources = LocalContext.current.resources
    val text = subtitleOverride ?: songSubtitle(song, visibility) { count ->
        resources.getQuantityString(R.plurals.song_play_count, count, count)
    }
    if (badge == null && text.isBlank()) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (badge != null) {
            SongQualityBadge(label = badge)
            if (text.isNotBlank()) {
                Spacer(Modifier.width(HifiSpacing.xs))
            }
        }
        if (text.isNotBlank()) {
            Text(
                text = text,
                style = MicaTheme.typography.bodySm,
                color = MicaTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}
