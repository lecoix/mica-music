package com.mica.music.ui.spatial

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.util.lerp
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.SpatialDockPolicy
import com.mica.music.ui.screens.settings.SettingsCategory

/** 顶栏横向可扩展一级 Tab。 */
enum class SpatialTab(val label: String) {
    TRACKS("歌曲"),
    ALBUMS("专辑"),
    ARTISTS("艺术家"),
    FOLDERS("文件夹"),
    PLAYLISTS("歌单"),
    REMOTE("远程"),
    RECENT("最近"),
    ANALYSIS("分析"),
    SETTINGS("设置"),
}

fun resolveSpatialTabs(includeRemote: Boolean): List<SpatialTab> =
    if (includeRemote) {
        SpatialTab.entries
    } else {
        SpatialTab.entries.filterNot { it == SpatialTab.REMOTE }
    }

/** 二级详情层目的地（支持双向 FLIP + Predictive Back）。 */
internal sealed interface SpatialDetail {
    data class Album(
        val key: AlbumBrowseKey,
        val title: String,
        val artist: String,
        val albumArtUri: String?,
        val coverColorArgb: Int,
        val originRect: Rect? = null,
    ) : SpatialDetail

    data class Artist(
        val name: String,
        val rowIndex: Int = 0,
        val originRect: Rect? = null,
    ) : SpatialDetail

    data class Folder(
        val pathSegments: List<String>,
        val rowIndex: Int = 0,
        val originRect: Rect? = null,
    ) : SpatialDetail

    data class Playlist(
        val id: String,
        val originRect: Rect? = null,
    ) : SpatialDetail

    data class Settings(
        val category: SettingsCategory,
        val rowIndex: Int = 0,
        val originRect: Rect? = null,
    ) : SpatialDetail
}

/** 全站唯一物理实体（#magnetic-playhead）的四大层级状态。 */
enum class PlayheadLayer {
    LIST,
    PLAYER,
    LYRICS,
    THEME_EDIT,
}

/** 列表层中磁吸播放行的物理吸附模式。 */
enum class PlayheadDockMode {
    IN_FLOW,
    DOCK_TOP,
    DOCK_BOTTOM,
    UNDOCK_TO_BOTTOM,
    YIELD_HIDDEN,
}

enum class JumpArrow(val symbol: String) {
    NONE(""),
    UP("↑"),
    DOWN("↓"),
}

@Immutable
data class ListPlayheadPlacement(
    val yPx: Float,
    val mode: PlayheadDockMode,
    val jumpArrow: JumpArrow,
) {
    val canJump: Boolean get() = jumpArrow != JumpArrow.NONE
    val isDocked: Boolean get() = mode != PlayheadDockMode.IN_FLOW
}

/**
 * 列表内当前曲目槽位的可观测状态（直接来自 LazyListState.layoutInfo，适配 10,000 首零额外测量）。
 * - [activeIndexInList] < 0 表示当前列表不含正在播放的曲目（例如处于专辑网格、设置页或另一张专辑）。
 * - [slotTopInRootPx] 非空表示当前曲目 item 当前正挂载在视口中，值为该行顶部相对根容器的像素 Y。
 * - 当 item 滚出视口被 LazyColumn 回收时，通过 [firstVisibleIndex] / [lastVisibleIndex] 精确判断在上方还是下方。
 */
@Immutable
data class ActiveSlotObservation(
    val activeIndexInList: Int = -1,
    val firstVisibleIndex: Int = 0,
    val lastVisibleIndex: Int = -1,
    val slotTopInRootPx: Float? = null,
) {
    val hasTrackInCurrentList: Boolean get() = activeIndexInList >= 0

    companion object {
        val None = ActiveSlotObservation()
    }
}

/**
 * 轻量级槽位观测源（持有稳定的 LazyListState 引用），
 * 仅在 graphicsLayer / derivedStateOf 中按需读取 layoutInfo，滚动期间零重组上层宿主。
 */
internal class SpatialScrollSlotSource(
    val listState: androidx.compose.foundation.lazy.LazyListState,
    val activeSongIndex: Int,
    val headerItemCount: Int,
    val listTopInRootPxProvider: () -> Float,
) {
    fun observe(): ActiveSlotObservation {
        if (activeSongIndex < 0) return ActiveSlotObservation.None
        val targetItemIndex = activeSongIndex + headerItemCount
        val layoutInfo = listState.layoutInfo
        val visible = layoutInfo.visibleItemsInfo
        val firstVisible = visible.firstOrNull()?.index ?: 0
        val lastVisible = visible.lastOrNull()?.index ?: -1
        val matched = visible.firstOrNull { it.index == targetItemIndex }
        return ActiveSlotObservation(
            activeIndexInList = targetItemIndex,
            firstVisibleIndex = firstVisible,
            lastVisibleIndex = lastVisible,
            slotTopInRootPx = matched?.let { listTopInRootPxProvider() + it.offset },
        )
    }
}

/**
 * 计算列表模式下磁吸播放行的位置、模式与回原位箭头。
 * 纯函数实现，严格复现原型的双向磁吸 / 单向底吸 / YIELD_HIDDEN / UNDOCK_TO_BOTTOM 规则。
 */
fun computeListPlayheadPlacement(
    slot: ActiveSlotObservation,
    topEdgePx: Float,
    dockBottomYPx: Float,
    viewportHeightPx: Float,
    dockPolicy: SpatialDockPolicy,
    pickerOpen: Boolean,
    forceUndockToBottom: Boolean = false,
): ListPlayheadPlacement {
    if (pickerOpen) {
        return ListPlayheadPlacement(
            yPx = viewportHeightPx + 48f,
            mode = PlayheadDockMode.YIELD_HIDDEN,
            jumpArrow = JumpArrow.NONE,
        )
    }

    if (forceUndockToBottom || !slot.hasTrackInCurrentList) {
        return ListPlayheadPlacement(
            yPx = dockBottomYPx,
            mode = if (forceUndockToBottom) PlayheadDockMode.UNDOCK_TO_BOTTOM else PlayheadDockMode.DOCK_BOTTOM,
            jumpArrow = JumpArrow.NONE,
        )
    }

    val naturalY = slot.slotTopInRootPx
    if (naturalY != null) {
        if (naturalY < topEdgePx) {
            return if (dockPolicy == SpatialDockPolicy.BOTH) {
                ListPlayheadPlacement(topEdgePx, PlayheadDockMode.DOCK_TOP, JumpArrow.UP)
            } else {
                ListPlayheadPlacement(dockBottomYPx, PlayheadDockMode.DOCK_BOTTOM, JumpArrow.UP)
            }
        }
        if (naturalY > dockBottomYPx) {
            return ListPlayheadPlacement(dockBottomYPx, PlayheadDockMode.DOCK_BOTTOM, JumpArrow.DOWN)
        }
        return ListPlayheadPlacement(naturalY, PlayheadDockMode.IN_FLOW, JumpArrow.NONE)
    }

    // Item 已被 LazyColumn 回收：根据索引判断在视口上方还是下方
    return if (slot.activeIndexInList < slot.firstVisibleIndex) {
        if (dockPolicy == SpatialDockPolicy.BOTH) {
            ListPlayheadPlacement(topEdgePx, PlayheadDockMode.DOCK_TOP, JumpArrow.UP)
        } else {
            ListPlayheadPlacement(dockBottomYPx, PlayheadDockMode.DOCK_BOTTOM, JumpArrow.UP)
        }
    } else {
        ListPlayheadPlacement(dockBottomYPx, PlayheadDockMode.DOCK_BOTTOM, JumpArrow.DOWN)
    }
}

/**
 * 判定磁吸行切换吸附模式时是否需要做位置补间：
 * - 当列表滚动自然穿过顶/底边（IN_FLOW ↔ DOCK_TOP/DOCK_BOTTOM 且起止距离 ≤ 阈值）时必须瞬时磁吸锁住，绝不补间跳动；
 * - 当跨距较大（切表、点击远处新歌、弹层避让、详情离槽归底、单向底吸跨顶跳底）时才平滑补间。
 */
fun shouldAnimatePlayheadYTransition(
    previousMode: PlayheadDockMode?,
    newMode: PlayheadDockMode,
    startYPx: Float,
    targetYPx: Float,
    snapThresholdPx: Float,
): Boolean {
    if (previousMode == null) return false
    if (newMode == PlayheadDockMode.YIELD_HIDDEN || newMode == PlayheadDockMode.UNDOCK_TO_BOTTOM) {
        return true
    }
    val distance = kotlin.math.abs(targetYPx - startYPx)
    val adjacentScrollBoundary =
        (previousMode == PlayheadDockMode.IN_FLOW && (newMode == PlayheadDockMode.DOCK_TOP || newMode == PlayheadDockMode.DOCK_BOTTOM)) ||
            ((previousMode == PlayheadDockMode.DOCK_TOP || previousMode == PlayheadDockMode.DOCK_BOTTOM) && newMode == PlayheadDockMode.IN_FLOW)
    if (adjacentScrollBoundary && distance <= snapThresholdPx) {
        return false
    }
    return distance > 2f
}

/** 0.72× 实时编辑舞台的 4 个维度。 */
enum class SpatialEditDimension(val label: String) {
    THEME("主题"),
    BACKGROUND("背景"),
    COVER("封面"),
    COLOR("配色"),
}

/**
 * FLIP 共享元素矩形插值（用于 340ms 进场、260ms 逆向退场与 1:1 Predictive Back）。
 */
fun lerpRect(start: Rect, stop: Rect, fraction: Float): Rect {
    val t = fraction.coerceIn(0f, 1f)
    return Rect(
        left = lerp(start.left, stop.left, t),
        top = lerp(start.top, stop.top, t),
        right = lerp(start.right, stop.right, t),
        bottom = lerp(start.bottom, stop.bottom, t),
    )
}

/** 详情层进/退场时的兄弟行拨开/聚拢位移比例。 */
fun siblingPartOffsetPx(rowIndex: Int, anchorRowIndex: Int, progress: Float, maxShiftPx: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return when {
        rowIndex < anchorRowIndex -> -maxShiftPx * p
        rowIndex > anchorRowIndex -> maxShiftPx * p
        else -> 0f
    }
}

/** 格式化等宽时间 MM:SS。 */
fun formatSpatialClock(positionMs: Int): String {
    val totalSec = (positionMs / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}

/** 格式化列表序号标签，例如 #05（超过 99 时自然扩展为 #105）。 */
fun formatTrackCueIndex(zeroBasedIndex: Int): String {
    val n = (zeroBasedIndex + 1).coerceAtLeast(1)
    return "#${n.toString().padStart(2, '0')}"
}

/** 详情页 B3 专辑档案摘要统计。 */
@Immutable
data class AlbumArchiveMetrics(
    val yearLabel: String,
    val formatLabel: String,
    val sampleRateLabel: String,
    val bitDepthLabel: String,
    val totalDurationLabel: String,
    val trackCountLabel: String,
)

fun computeAlbumArchiveMetrics(
    songs: List<com.mica.music.data.Song>,
): AlbumArchiveMetrics {
    if (songs.isEmpty()) {
        return AlbumArchiveMetrics("—", "—", "—", "—", "00:00", "0 首")
    }
    val primary = songs.first()
    val year = songs.firstOrNull { it.year > 0 }?.year?.toString() ?: "—"
    val format = primary.metadata.formatLabel.ifBlank { "AUDIO" }
    val srHz = primary.metadata.sampleRateHz
    val rate = if (srHz > 0) {
        val khz = srHz / 1000.0
        if (kotlin.math.abs(khz - khz.toInt()) < 0.05) "${khz.toInt()}.0 kHz" else "%.1f kHz".format(khz)
    } else {
        "—"
    }
    val depth = primary.metadata.bitsPerSample?.takeIf { it > 0 }?.let { "$it-bit" } ?: "—"
    val totalSec = songs.sumOf { it.durationSec.coerceAtLeast(0) }
    val totalLen = formatSpatialClock(totalSec * 1000)
    return AlbumArchiveMetrics(
        yearLabel = year,
        formatLabel = format,
        sampleRateLabel = rate,
        bitDepthLabel = depth,
        totalDurationLabel = totalLen,
        trackCountLabel = "${songs.size} 首",
    )
}
