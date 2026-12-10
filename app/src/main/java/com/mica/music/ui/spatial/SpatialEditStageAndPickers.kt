package com.mica.music.ui.spatial

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mica.music.data.AppUiSettings
import com.mica.music.data.PlayerCoverFlowMode
import com.mica.music.data.PlayerLowerBackgroundMode
import com.mica.music.data.SpatialAccentSource
import com.mica.music.data.SpatialCanvasMode
import com.mica.music.data.SpatialCoverFrameStyle
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled

@Immutable
internal data class SpatialPickerRequest(
    val title: String,
    val options: List<String>,
    val selectedOption: String,
    val onPick: (Int) -> Unit,
)

/**
 * 0dp 底部选单：弹出时同步通知上层使磁吸播放行下沉避让（YIELD_HIDDEN）。
 */
@Composable
internal fun SpatialPickerSheetOverlay(
    request: SpatialPickerRequest?,
    navBarBottom: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val motionEnabled = rememberMicaMotionEnabled()

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = request != null,
            enter = fadeIn(MicaMotion.tweenFloat(motionEnabled, 200)),
            exit = fadeOut(MicaMotion.tweenFloat(motionEnabled, 180)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = request != null,
            enter = slideInVertically(MicaMotion.tweenIntOffset(motionEnabled, 320)) { it },
            exit = slideOutVertically(MicaMotion.tweenIntOffset(motionEnabled, 240)) { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            request?.let { req ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.sheetBg)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 18.dp,
                                end = 18.dp,
                                top = 16.dp,
                                bottom = navBarBottom + 24.dp,
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = req.title.uppercase(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                letterSpacing = 0.8.sp,
                                color = palette.textSecondary,
                            )
                            Text(
                                text = "关闭",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.ink,
                                modifier = Modifier
                                    .clickable(onClick = onDismiss)
                                    .padding(4.dp),
                            )
                        }
                        req.options.forEachIndexed { idx, label ->
                            val selected = label == req.selectedOption
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .clickable {
                                        req.onPick(idx)
                                        onDismiss()
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) palette.ink else palette.textPrimary,
                                )
                                if (selected) {
                                    Text(
                                        text = "ACTIVE",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.ink,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class SpatialThemePresetOption(
    val label: String,
    val coverFlowMode: PlayerCoverFlowMode,
    val backgroundMode: PlayerLowerBackgroundMode,
)

private val ThemeStagePresets = listOf(
    SpatialThemePresetOption("标准", PlayerCoverFlowMode.STANDARD, PlayerLowerBackgroundMode.THEME),
    SpatialThemePresetOption("星图", PlayerCoverFlowMode.STANDARD, PlayerLowerBackgroundMode.STAR_MAP),
    SpatialThemePresetOption("雨幕玻璃", PlayerCoverFlowMode.STANDARD, PlayerLowerBackgroundMode.RAIN_GLASS),
    SpatialThemePresetOption("拍立得", PlayerCoverFlowMode.PHOTO_STACK, PlayerLowerBackgroundMode.THEME),
    SpatialThemePresetOption("封面模糊", PlayerCoverFlowMode.STANDARD, PlayerLowerBackgroundMode.COVER_GLOW),
    SpatialThemePresetOption("流光溢彩", PlayerCoverFlowMode.STANDARD, PlayerLowerBackgroundMode.DYNAMIC_ARTWORK),
)

/**
 * 0.72× 实时编辑舞台底部浮层（184dp 0dp 毛玻璃）：
 * 四维切换（主题 / 背景 / 封面 / 配色），实时修改真实播放页外观。
 */
@Composable
internal fun SpatialThemeEditDock(
    visible: Boolean,
    uiSettings: AppUiSettings,
    navBarBottom: Dp,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val motionEnabled = rememberMicaMotionEnabled()
    var activeDim by remember { mutableStateOf(SpatialEditDimension.THEME) }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(MicaMotion.tweenIntOffset(motionEnabled, 340)) { it },
        exit = slideOutVertically(MicaMotion.tweenIntOffset(motionEnabled, 260)) { it },
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.sheetBg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 18.dp,
                        end = 18.dp,
                        top = 14.dp,
                        bottom = navBarBottom + 20.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        SpatialEditDimension.entries.forEach { dim ->
                            val selected = dim == activeDim
                            Text(
                                text = dim.label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) palette.ink else palette.textMuted,
                                modifier = Modifier
                                    .clickable { activeDim = dim }
                                    .padding(vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = "完成",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.ink,
                        modifier = Modifier
                            .clickable(onClick = onDone)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = palette.hairline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    when (activeDim) {
                        SpatialEditDimension.THEME -> {
                            ThemeStagePresets.forEach { preset ->
                                val selected =
                                    uiSettings.playerCoverFlowMode == preset.coverFlowMode &&
                                        uiSettings.playerLowerBackground == preset.backgroundMode
                                EditOptionChip(
                                    label = preset.label,
                                    selected = selected,
                                    onClick = {
                                        uiSettings.updatePlayerCoverFlowMode(preset.coverFlowMode)
                                        uiSettings.updatePlayerLowerBackground(preset.backgroundMode)
                                    },
                                )
                            }
                        }

                        SpatialEditDimension.BACKGROUND -> {
                            SpatialCanvasMode.entries.forEach { mode ->
                                EditOptionChip(
                                    label = mode.settingsLabel,
                                    selected = uiSettings.spatialCanvasMode == mode,
                                    onClick = { uiSettings.updateSpatialCanvasMode(mode) },
                                )
                            }
                        }

                        SpatialEditDimension.COVER -> {
                            SpatialCoverFrameStyle.entries.forEach { style ->
                                EditOptionChip(
                                    label = style.settingsLabel,
                                    selected = uiSettings.spatialCoverFrameStyle == style,
                                    onClick = { uiSettings.updateSpatialCoverFrameStyle(style) },
                                )
                            }
                        }

                        SpatialEditDimension.COLOR -> {
                            SpatialAccentSource.entries.forEach { source ->
                                EditOptionChip(
                                    label = source.settingsLabel,
                                    selected = uiSettings.spatialAccentSource == source,
                                    onClick = { uiSettings.updateSpatialAccentSource(source) },
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "由底端磁吸行原地撑开 · 实时作用于真实播放页",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    letterSpacing = 0.4.sp,
                    color = palette.textMuted,
                )
            }
        }
    }
}

@Composable
private fun EditOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) palette.ink else palette.textSecondary,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .background(if (selected) palette.ink else palette.canvas.copy(alpha = 0f)),
        )
    }
}

/** 顶部 0dp 主墨色 Toast 提示条。 */
@Composable
internal fun SpatialToastBanner(
    message: String?,
    statusBarTop: Dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val motionEnabled = rememberMicaMotionEnabled()

    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(MicaMotion.tweenFloat(motionEnabled, 180)) +
            slideInVertically(MicaMotion.tweenIntOffset(motionEnabled, 200)) { -it },
        exit = fadeOut(MicaMotion.tweenFloat(motionEnabled, 160)) +
            slideOutVertically(MicaMotion.tweenIntOffset(motionEnabled, 180)) { -it },
        modifier = modifier
            .fillMaxWidth()
            .padding(top = statusBarTop + 8.dp, start = 16.dp, end = 16.dp),
    ) {
        message?.let { msg ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.ink)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    text = msg,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.inkOn,
                )
            }
        }
    }
}
