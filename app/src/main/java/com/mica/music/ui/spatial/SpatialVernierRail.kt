package com.mica.music.ui.spatial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private const val VERNIER_TICK_COUNT = 49

/**
 * 游标刻度进度轨（Vernier Scale Seek Rail）：
 * - 49 格精密刻度（每 8 格主刻度 10dp、每 4 格中刻度 7dp、普通 4dp）
 * - 已播放刻度与 2dp×14dp 游标针呈主墨色
 * - 拖动时上方浮现 0dp 等宽时间浮标并钉住播放进度 UI，松手提交 seek
 */
@Composable
internal fun SpatialVernierRail(
    positionMs: Int,
    durationMs: Int,
    compact: Boolean,
    inkColor: Color,
    inkOnColor: Color,
    idleTickColor: Color,
    secondaryTextColor: Color,
    onSeekActiveChange: (Boolean) -> Unit,
    onSeekCommitMs: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeDuration = durationMs.coerceAtLeast(1)
    var widthPx by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val latestDuration by rememberUpdatedState(safeDuration)
    val latestOnSeekActive by rememberUpdatedState(onSeekActiveChange)
    val latestOnSeekCommit by rememberUpdatedState(onSeekCommitMs)

    val displayFraction = if (dragging) {
        dragFraction.coerceIn(0f, 1f)
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val displayPositionMs = if (dragging) {
        (displayFraction * safeDuration).roundToInt()
    } else {
        positionMs.coerceIn(0, safeDuration)
    }
    val density = LocalDensity.current

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        latestOnSeekCommit((frac * latestDuration).roundToInt())
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            dragging = true
                            latestOnSeekActive(true)
                            dragFraction = (startOffset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val targetMs = (dragFraction.coerceIn(0f, 1f) * latestDuration).roundToInt()
                            dragging = false
                            latestOnSeekCommit(targetMs)
                            latestOnSeekActive(false)
                        },
                        onDragCancel = {
                            dragging = false
                            latestOnSeekActive(false)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            if (dragging) {
                val clampedTipFrac = displayFraction.coerceIn(0.08f, 0.92f)
                val tipX = (clampedTipFrac * widthPx - with(density) { 22.dp.toPx() }).roundToInt()
                val tipY = with(density) { (-22.dp).roundToPx() }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset { IntOffset(tipX, tipY) }
                        .background(inkColor)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = formatSpatialClock(displayPositionMs),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = inkOnColor,
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp),
            ) {
                val totalW = size.width
                val centerY = size.height * 0.5f
                val litIndex = (displayFraction * (VERNIER_TICK_COUNT - 1)).roundToInt()
                val tickStroke = 1.dp.toPx()
                val minorH = 4.dp.toPx()
                val midH = 7.dp.toPx()
                val majorH = 10.dp.toPx()

                for (i in 0 until VERNIER_TICK_COUNT) {
                    val x = totalW * (i.toFloat() / (VERNIER_TICK_COUNT - 1).toFloat())
                    val h = when {
                        i % 8 == 0 -> majorH
                        i % 4 == 0 -> midH
                        else -> minorH
                    }
                    drawLine(
                        color = if (i <= litIndex) inkColor else idleTickColor,
                        start = Offset(x, centerY - h * 0.5f),
                        end = Offset(x, centerY + h * 0.5f),
                        strokeWidth = tickStroke,
                    )
                }

                val needleX = totalW * displayFraction
                val needleH = 14.dp.toPx()
                drawLine(
                    color = inkColor,
                    start = Offset(needleX, centerY - needleH * 0.5f),
                    end = Offset(needleX, centerY + needleH * 0.5f),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }

        if (!compact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatSpatialClock(displayPositionMs),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = inkColor,
                )
                Text(
                    text = formatSpatialClock(safeDuration),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = secondaryTextColor,
                )
            }
        }
    }
}
