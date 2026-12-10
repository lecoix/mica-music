package com.mica.music.ui.spatial

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mica.music.data.PlaybackQueueMode

/**
 * 封面 3D 翻面后的 C3 背面不对称控制台（SIDE B · ZERO OVERLAY）。
 * 所有操作均直接接入现网真实业务链路。
 */
@Composable
internal fun SpatialC3Console(
    lookSummary: String,
    sleepTimerLabel: String,
    sleepTimerActive: Boolean,
    tuningLabel: String,
    tuningActive: Boolean,
    lyricsOffsetLabel: String,
    lyricsOffsetActive: Boolean,
    queueMode: PlaybackQueueMode,
    canDelete: Boolean,
    onFlipFront: () -> Unit,
    onOpenLookEdit: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenTuning: () -> Unit,
    onOpenLyricsOffset: () -> Unit,
    onCycleQueueMode: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onOpenSongInfo: () -> Unit,
    onEditTags: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val modeLabel = when (queueMode) {
        PlaybackQueueMode.OFF -> "顺序"
        PlaybackQueueMode.REPEAT_ALL -> "列表循环"
        PlaybackQueueMode.REPEAT_ONE -> "单曲循环"
        PlaybackQueueMode.SHUFFLE -> "随机"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.c3Bg)
            .border(1.dp, palette.coverStroke)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "SIDE B · C3 CONSOLE",
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                letterSpacing = 0.9.sp,
                color = palette.textMuted,
            )
            Text(
                text = "翻回正面",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.ink,
                modifier = Modifier
                    .clickable(onClick = onFlipFront)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            C3GroupRow(indexLabel = "LOOK") {
                C3ValueRow(
                    title = "播放页外观",
                    value = lookSummary,
                    active = true,
                    onClick = onOpenLookEdit,
                )
            }

            C3GroupRow(indexLabel = "TUNE") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    C3ValueRow(
                        title = "睡眠定时",
                        value = sleepTimerLabel,
                        active = sleepTimerActive,
                        onClick = onOpenSleepTimer,
                    )
                    C3ValueRow(
                        title = "速度与音高",
                        value = tuningLabel,
                        active = tuningActive,
                        onClick = onOpenTuning,
                    )
                    C3ValueRow(
                        title = "歌词偏移",
                        value = lyricsOffsetLabel,
                        active = lyricsOffsetActive,
                        onClick = onOpenLyricsOffset,
                    )
                }
            }

            C3GroupRow(indexLabel = "PLAY") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    C3InlineAction(label = modeLabel, highlighted = true, onClick = onCycleQueueMode)
                    C3InlineAction(label = "加入歌单", onClick = onAddToPlaylist)
                    C3InlineAction(label = "分享", onClick = onShare)
                }
            }

            C3GroupRow(indexLabel = "FILE") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    C3InlineAction(label = "信息", onClick = onOpenSongInfo)
                    C3InlineAction(label = "标签", onClick = onEditTags)
                    if (canDelete) {
                        Text(
                            text = "删除",
                            fontSize = 12.sp,
                            color = palette.danger,
                            modifier = Modifier
                                .clickable(onClick = onDelete)
                                .padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }

        Text(
            text = "PLAN A · ZERO OVERLAY",
            fontFamily = FontFamily.Monospace,
            fontSize = 8.5.sp,
            color = palette.textMuted,
            modifier = Modifier.align(Alignment.End),
        )
    }
}

@Composable
private fun C3GroupRow(
    indexLabel: String,
    content: @Composable () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = indexLabel,
            fontFamily = FontFamily.Monospace,
            fontSize = 8.5.sp,
            letterSpacing = 0.9.sp,
            color = palette.textMuted,
            modifier = Modifier
                .width(38.dp)
                .padding(top = 2.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun C3ValueRow(
    title: String,
    value: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 12.sp,
            color = palette.textPrimary,
            maxLines = 1,
        )
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) palette.ink else palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun C3InlineAction(
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
        color = if (highlighted) palette.ink else palette.textPrimary,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
    )
}
