package com.mica.music.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import com.mica.music.R
import com.mica.music.playback.PlaybackSurfaceState
import com.mica.music.data.PlaybackQueueMode
import com.mica.music.data.PlayerControlButton
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.ui.theme.PlayerContentColors

@Composable
internal fun PlayerPlaybackBottomSection(
    surfaceState: PlaybackSurfaceState,
    colors: PlayerContentColors,
    seekState: PlaybackSeekState,
    showStandardProgress: Boolean,
    afterProgress: Dp,
    onCyclePlaybackQueueMode: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onPlayLongPress: (() -> Unit)? = null,
    onNext: () -> Unit,
    onOpenEqualizer: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = HifiSpacing.lg),
    ) {
        if (showStandardProgress) {
            PlayerProgressBarSection(seekState, colors)
            Spacer(Modifier.height(afterProgress))
        }
        PlayerPlaybackControlsSection(
            surfaceState = surfaceState,
            colors = colors,
            onCyclePlaybackQueueMode = onCyclePlaybackQueueMode,
            onPrevious = onPrevious,
            onTogglePlay = onTogglePlay,
            onPlayLongPress = onPlayLongPress,
            onNext = onNext,
            onOpenEqualizer = onOpenEqualizer,
            onOpenQueue = onOpenQueue,
        )
    }
}

@Composable
internal fun PlayerProgressBarSection(
    seekState: PlaybackSeekState,
    colors: PlayerContentColors,
    modifier: Modifier = Modifier,
    spectrumEnabled: Boolean = false,
    spectrumPlaying: Boolean = true,
    spectrumAlpha: Float = 1f,
    spectrumHeight: Dp = 56.dp,
    visualScale: Float = 1f,
    trackHeight: Dp = 3.dp,
    showTimeLabels: Boolean = true,
    showRemainingTime: Boolean = false,
) {
    val spectrumProgress = spectrumAlpha.coerceIn(0f, 1f)
    val showSpectrum = spectrumEnabled && spectrumProgress > 0.01f
    // Width can only shrink: scale>1 already fills the padded slot.
    Column(modifier = modifier.fillMaxWidth(visualScale.coerceIn(0f, 1f))) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp * visualScale),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (showSpectrum) {
                LivePlayerSpectrumStrip(
                    enabled = true,
                    isPlaying = spectrumPlaying,
                    colors = colors,
                    height = spectrumHeight * spectrumProgress,
                    alpha = spectrumProgress,
                    modifier = Modifier.alignSpectrumBottomToTrack(),
                )
            }
            HiFiSeekBar(
                value = seekState.sliderValue,
                onValueChange = seekState.onValueChange,
                onValueChangeFinished = seekState.onValueChangeFinished,
                valueRange = seekState.valueRange,
                colors = colors,
                trackHeight = trackHeight,
                visualScale = visualScale,
            )
        }
        if (showTimeLabels) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = formatPlaybackTime(seekState.displaySec),
                    style = MicaTheme.typography.monoMd.let { style ->
                        style.copy(
                            fontSize = style.fontSize * visualScale,
                            lineHeight = style.lineHeight * visualScale,
                        )
                    },
                    color = colors.secondary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (showRemainingTime) {
                        "-${formatPlaybackTime((seekState.totalSec - seekState.displaySec).coerceAtLeast(0))}"
                    } else {
                        formatPlaybackTime(seekState.totalSec)
                    },
                    style = MicaTheme.typography.monoMd.let { style ->
                        style.copy(
                            fontSize = style.fontSize * visualScale,
                            lineHeight = style.lineHeight * visualScale,
                        )
                    },
                    color = colors.secondary,
                )
            }
        }
    }
}

/**
 * HiFiSeekBar 的实际轨道位于 32dp×visualScale 触控区中心。
 * 频谱可越界覆盖上方歌词，但底边必须精确落在该轨道基线上。
 */
private fun Modifier.alignSpectrumBottomToTrack(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        constraints.copy(
            minHeight = 0,
            maxHeight = Constraints.Infinity,
        ),
    )
    layout(constraints.maxWidth, constraints.maxHeight) {
        val trackCenterY = constraints.maxHeight / 2
        placeable.placeRelative(
            x = 0,
            y = trackCenterY - placeable.height,
        )
    }
}

@Composable
internal fun PlayerPlaybackControlsSection(
    surfaceState: PlaybackSurfaceState,
    colors: PlayerContentColors,
    onCyclePlaybackQueueMode: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onPlayLongPress: (() -> Unit)? = null,
    onNext: () -> Unit,
    onOpenEqualizer: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
    visualScale: Float = 1f,
    hiddenButtons: Set<PlayerControlButton> = emptySet(),
    redistributeHiddenButtons: Boolean = false,
    compactTwoRow: Boolean = false,
    maximizeInteractionSlots: Boolean = false,
) {
    val mode = surfaceState.playbackQueueMode
    val modeActive = mode != PlaybackQueueMode.OFF

    if (compactTwoRow) {
        Column(modifier = modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(HifiSize.touchTarget),
                ) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_previous_track),
                        tint = colors.primary,
                        modifier = Modifier.size(HifiSize.iconXl * visualScale),
                    )
                }
                SharpPlayPauseButton(
                    isPlaying = surfaceState.playbackStatus.showsPauseAction,
                    onToggle = onTogglePlay,
                    onLongPress = onPlayLongPress,
                    size = HifiSize.iconXxl * visualScale,
                    color = colors.primary,
                )
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(HifiSize.touchTarget),
                ) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_track),
                        tint = colors.primary,
                        modifier = Modifier.size(HifiSize.iconXl * visualScale),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(
                    onClick = onCyclePlaybackQueueMode,
                    modifier = Modifier.size(HifiSize.touchTarget),
                ) {
                    Icon(
                        imageVector = playbackQueueModeIcon(mode),
                        contentDescription = stringResource(playbackQueueModeDescriptionRes(mode)),
                        tint = if (modeActive) colors.primary else colors.secondary,
                        modifier = Modifier.size(HifiSize.iconLg * visualScale),
                    )
                }
                IconButton(
                    onClick = onOpenQueue,
                    modifier = Modifier.size(HifiSize.touchTarget),
                ) {
                    Icon(
                        imageVector = MicaPlaybackIcons.queueMusic19,
                        contentDescription = stringResource(R.string.cd_playback_queue),
                        tint = colors.secondary,
                        modifier = Modifier.size(HifiSize.iconLg * visualScale),
                    )
                }
            }
        }
        return
    }

    if (maximizeInteractionSlots && hiddenButtons.isEmpty()) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val slots = equalPlayerControlInteractionSlots(
                availableWidthDp = maxWidth.value,
                count = 5,
                minimumTouchTargetDp = HifiSize.touchTarget.value,
            )
            if (slots == null) {
                PlayerPlaybackControlsSection(
                    surfaceState = surfaceState,
                    colors = colors,
                    onCyclePlaybackQueueMode = onCyclePlaybackQueueMode,
                    onPrevious = onPrevious,
                    onTogglePlay = onTogglePlay,
                    onPlayLongPress = onPlayLongPress,
                    onNext = onNext,
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenQueue = onOpenQueue,
                    visualScale = visualScale,
                    compactTwoRow = true,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(HifiSize.touchTarget),
                ) {
                    IconButton(
                        onClick = onCyclePlaybackQueueMode,
                        modifier = Modifier
                            .weight(1f)
                            .height(HifiSize.touchTarget),
                    ) {
                        Icon(
                            imageVector = playbackQueueModeIcon(mode),
                            contentDescription = stringResource(playbackQueueModeDescriptionRes(mode)),
                            tint = if (modeActive) colors.primary else colors.secondary,
                            modifier = Modifier.size(HifiSize.iconLg * visualScale),
                        )
                    }
                    IconButton(
                        onClick = onPrevious,
                        modifier = Modifier
                            .weight(1f)
                            .height(HifiSize.touchTarget),
                    ) {
                        Icon(
                            Icons.Default.SkipPrevious,
                            contentDescription = stringResource(R.string.cd_previous_track),
                            tint = colors.primary,
                            modifier = Modifier.size(HifiSize.iconXl * visualScale),
                        )
                    }
                    SharpPlayPauseButton(
                        isPlaying = surfaceState.playbackStatus.showsPauseAction,
                        onToggle = onTogglePlay,
                        onLongPress = onPlayLongPress,
                        modifier = Modifier
                            .weight(1f)
                            .height(HifiSize.touchTarget),
                        size = HifiSize.iconXxl * visualScale,
                        color = colors.primary,
                    )
                    IconButton(
                        onClick = onNext,
                        modifier = Modifier
                            .weight(1f)
                            .height(HifiSize.touchTarget),
                    ) {
                        Icon(
                            Icons.Default.SkipNext,
                            contentDescription = stringResource(R.string.cd_next_track),
                            tint = colors.primary,
                            modifier = Modifier.size(HifiSize.iconXl * visualScale),
                        )
                    }
                    IconButton(
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .weight(1f)
                            .height(HifiSize.touchTarget),
                    ) {
                        Icon(
                            imageVector = MicaPlaybackIcons.queueMusic19,
                            contentDescription = stringResource(R.string.cd_playback_queue),
                            tint = colors.secondary,
                            modifier = Modifier.size(HifiSize.iconLg * visualScale),
                        )
                    }
                }
            }
        }
        return
    }

    // 默认保留五个槽位；自定义主题可选择移除隐藏槽位，让剩余按钮由 SpaceEvenly 重新均分。
    val playPauseSlot = maxOf(HifiSize.iconXxl * visualScale, HifiSize.touchTarget)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = modifier.fillMaxWidth(),
    ) {
        ControlButtonSlot(
            button = PlayerControlButton.QUEUE_MODE,
            hiddenButtons = hiddenButtons,
            redistributeHiddenButtons = redistributeHiddenButtons,
            slotSize = HifiSize.touchTarget,
        ) {
            IconButton(
                onClick = onCyclePlaybackQueueMode,
                modifier = Modifier.size(HifiSize.touchTarget),
            ) {
                Icon(
                    imageVector = playbackQueueModeIcon(mode),
                    contentDescription = stringResource(playbackQueueModeDescriptionRes(mode)),
                    tint = if (modeActive) colors.primary else colors.secondary,
                    modifier = Modifier.size(HifiSize.iconLg * visualScale),
                )
            }
        }
        ControlButtonSlot(
            button = PlayerControlButton.PREVIOUS,
            hiddenButtons = hiddenButtons,
            redistributeHiddenButtons = redistributeHiddenButtons,
            slotSize = HifiSize.touchTarget,
        ) {
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.size(HifiSize.touchTarget),
            ) {
                Icon(
                    Icons.Default.SkipPrevious,
                    contentDescription = stringResource(R.string.cd_previous_track),
                    tint = colors.primary,
                    modifier = Modifier.size(HifiSize.iconXl * visualScale),
                )
            }
        }
        ControlButtonSlot(
            button = PlayerControlButton.PLAY_PAUSE,
            hiddenButtons = hiddenButtons,
            redistributeHiddenButtons = redistributeHiddenButtons,
            slotSize = playPauseSlot,
        ) {
            SharpPlayPauseButton(
                isPlaying = surfaceState.playbackStatus.showsPauseAction,
                onToggle = onTogglePlay,
                onLongPress = onPlayLongPress,
                size = HifiSize.iconXxl * visualScale,
                color = colors.primary,
            )
        }
        ControlButtonSlot(
            button = PlayerControlButton.NEXT,
            hiddenButtons = hiddenButtons,
            redistributeHiddenButtons = redistributeHiddenButtons,
            slotSize = HifiSize.touchTarget,
        ) {
            IconButton(
                onClick = onNext,
                modifier = Modifier.size(HifiSize.touchTarget),
            ) {
                Icon(
                    Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.cd_next_track),
                    tint = colors.primary,
                    modifier = Modifier.size(HifiSize.iconXl * visualScale),
                )
            }
        }
        ControlButtonSlot(
            button = PlayerControlButton.QUEUE,
            hiddenButtons = hiddenButtons,
            redistributeHiddenButtons = redistributeHiddenButtons,
            slotSize = HifiSize.touchTarget,
        ) {
            IconButton(
                onClick = onOpenQueue,
                modifier = Modifier.size(HifiSize.touchTarget),
            ) {
                Icon(
                    imageVector = MicaPlaybackIcons.queueMusic19,
                    contentDescription = stringResource(R.string.cd_playback_queue),
                    tint = colors.secondary,
                    modifier = Modifier.size(HifiSize.iconLg * visualScale),
                )
            }
        }
    }
}

@Composable
private fun ControlButtonSlot(
    button: PlayerControlButton,
    hiddenButtons: Set<PlayerControlButton>,
    redistributeHiddenButtons: Boolean,
    slotSize: Dp,
    content: @Composable () -> Unit,
) {
    if (button in hiddenButtons) {
        if (!redistributeHiddenButtons) Spacer(Modifier.size(slotSize))
    } else {
        content()
    }
}

private fun playbackQueueModeIcon(mode: PlaybackQueueMode) = when (mode) {
    PlaybackQueueMode.OFF -> MicaPlaybackIcons.shuffleDisabled
    PlaybackQueueMode.REPEAT_ALL -> Icons.Outlined.Repeat
    PlaybackQueueMode.REPEAT_ONE -> Icons.Filled.RepeatOne
    PlaybackQueueMode.SHUFFLE -> Icons.Outlined.Shuffle
}

private fun playbackQueueModeDescriptionRes(mode: PlaybackQueueMode): Int = when (mode) {
    PlaybackQueueMode.OFF -> R.string.queue_mode_sequential
    PlaybackQueueMode.REPEAT_ALL -> R.string.queue_mode_repeat_all
    PlaybackQueueMode.REPEAT_ONE -> R.string.queue_mode_repeat_one
    PlaybackQueueMode.SHUFFLE -> R.string.queue_mode_shuffle
}

internal fun formatPlaybackTime(seconds: Int): String =
    "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
