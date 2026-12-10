package com.mica.music.ui.spatial

import androidx.compose.ui.geometry.Rect
import com.mica.music.data.AppShellTheme
import com.mica.music.data.Song
import com.mica.music.data.SpatialAccentSource
import com.mica.music.data.SpatialCanvasMode
import com.mica.music.data.SpatialCoverFrameStyle
import com.mica.music.data.SpatialDockPolicy
import com.mica.music.data.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialShellStateTest {

    @Test
    fun storageEnumRoundTripsAndFallsBackSafely() {
        assertEquals(AppShellTheme.CLASSIC, AppShellTheme.fromStorage(null))
        assertEquals(AppShellTheme.CLASSIC, AppShellTheme.fromStorage("unknown"))
        assertEquals(AppShellTheme.SPATIAL, AppShellTheme.fromStorage("spatial"))

        assertEquals(SpatialDockPolicy.BOTH, SpatialDockPolicy.fromStorage(null))
        assertEquals(SpatialDockPolicy.BOTTOM_ONLY, SpatialDockPolicy.fromStorage("bottom"))

        assertEquals(SpatialAccentSource.COVER_INK, SpatialAccentSource.fromStorage(null))
        assertEquals(SpatialAccentSource.TEAL, SpatialAccentSource.fromStorage("teal"))

        assertEquals(SpatialCanvasMode.TINTED, SpatialCanvasMode.fromStorage(null))
        assertEquals(SpatialCanvasMode.DARKROOM_BLACK, SpatialCanvasMode.fromStorage("darkroom_black"))

        assertEquals(SpatialCoverFrameStyle.SHARP_0DP, SpatialCoverFrameStyle.fromStorage(null))
        assertEquals(SpatialCoverFrameStyle.INSET_BORDER, SpatialCoverFrameStyle.fromStorage("inset_border"))
    }

    @Test
    fun resolveTabsIncludesRemoteOnlyWhenEnabled() {
        val withoutRemote = resolveSpatialTabs(includeRemote = false)
        assertFalse(SpatialTab.REMOTE in withoutRemote)
        assertEquals(SpatialTab.TRACKS, withoutRemote.first())
        assertEquals(SpatialTab.SETTINGS, withoutRemote.last())

        val withRemote = resolveSpatialTabs(includeRemote = true)
        assertTrue(SpatialTab.REMOTE in withRemote)
        assertEquals(withoutRemote.size + 1, withRemote.size)
    }

    @Test
    fun playheadEmbedsInFlowWhenSlotWithinViewport() {
        val result = computeListPlayheadPlacement(
            slot = ActiveSlotObservation(
                activeIndexInList = 4,
                firstVisibleIndex = 1,
                lastVisibleIndex = 10,
                slotTopInRootPx = 320f,
            ),
            topEdgePx = 100f,
            dockBottomYPx = 696f,
            viewportHeightPx = 760f,
            dockPolicy = SpatialDockPolicy.BOTH,
            pickerOpen = false,
        )

        assertEquals(PlayheadDockMode.IN_FLOW, result.mode)
        assertEquals(320f, result.yPx, 0.01f)
        assertEquals(JumpArrow.NONE, result.jumpArrow)
        assertFalse(result.canJump)
    }

    @Test
    fun playheadDocksTopOrBottomAccordingToDockPolicyWhenScrolledAbove() {
        val slotAbove = ActiveSlotObservation(
            activeIndexInList = 2,
            firstVisibleIndex = 5,
            lastVisibleIndex = 15,
            slotTopInRootPx = null, // LazyColumn 已回收该行
        )

        val bothPolicy = computeListPlayheadPlacement(
            slot = slotAbove,
            topEdgePx = 98f,
            dockBottomYPx = 696f,
            viewportHeightPx = 760f,
            dockPolicy = SpatialDockPolicy.BOTH,
            pickerOpen = false,
        )
        assertEquals(PlayheadDockMode.DOCK_TOP, bothPolicy.mode)
        assertEquals(98f, bothPolicy.yPx, 0.01f)
        assertEquals(JumpArrow.UP, bothPolicy.jumpArrow)

        val bottomOnlyPolicy = computeListPlayheadPlacement(
            slot = slotAbove,
            topEdgePx = 98f,
            dockBottomYPx = 696f,
            viewportHeightPx = 760f,
            dockPolicy = SpatialDockPolicy.BOTTOM_ONLY,
            pickerOpen = false,
        )
        assertEquals(PlayheadDockMode.DOCK_BOTTOM, bottomOnlyPolicy.mode)
        assertEquals(696f, bottomOnlyPolicy.yPx, 0.01f)
        assertEquals(JumpArrow.UP, bottomOnlyPolicy.jumpArrow)
    }

    @Test
    fun playheadDocksBottomWithDownArrowWhenScrolledBelow() {
        val slotBelow = ActiveSlotObservation(
            activeIndexInList = 8500,
            firstVisibleIndex = 10,
            lastVisibleIndex = 24,
            slotTopInRootPx = null, // 10,000 首曲库中被回收的远端行
        )

        val result = computeListPlayheadPlacement(
            slot = slotBelow,
            topEdgePx = 98f,
            dockBottomYPx = 696f,
            viewportHeightPx = 760f,
            dockPolicy = SpatialDockPolicy.BOTH,
            pickerOpen = false,
        )

        assertEquals(PlayheadDockMode.DOCK_BOTTOM, result.mode)
        assertEquals(696f, result.yPx, 0.01f)
        assertEquals(JumpArrow.DOWN, result.jumpArrow)
    }

    @Test
    fun playheadYieldsOffScreenWhenPickerOpensAndUndocksOnDetailExit() {
        val slotInFlow = ActiveSlotObservation(
            activeIndexInList = 3,
            firstVisibleIndex = 0,
            lastVisibleIndex = 10,
            slotTopInRootPx = 240f,
        )

        val yielded = computeListPlayheadPlacement(
            slot = slotInFlow,
            topEdgePx = 98f,
            dockBottomYPx = 696f,
            viewportHeightPx = 760f,
            dockPolicy = SpatialDockPolicy.BOTH,
            pickerOpen = true,
        )
        assertEquals(PlayheadDockMode.YIELD_HIDDEN, yielded.mode)
        assertTrue(yielded.yPx > 760f)

        val undocking = computeListPlayheadPlacement(
            slot = slotInFlow,
            topEdgePx = 98f,
            dockBottomYPx = 696f,
            viewportHeightPx = 760f,
            dockPolicy = SpatialDockPolicy.BOTH,
            pickerOpen = false,
            forceUndockToBottom = true,
        )
        assertEquals(PlayheadDockMode.UNDOCK_TO_BOTTOM, undocking.mode)
        assertEquals(696f, undocking.yPx, 0.01f)
    }

    @Test
    fun playheadSnapsImmediatelyAcrossTopOrBottomScrollBoundaryWithoutAnimating() {
        // 列表自然上滑到达顶边：IN_FLOW -> DOCK_TOP 必须瞬时锁位，绝不触发从底部弹飞
        assertFalse(
            shouldAnimatePlayheadYTransition(
                previousMode = PlayheadDockMode.IN_FLOW,
                newMode = PlayheadDockMode.DOCK_TOP,
                startYPx = 104f,
                targetYPx = 98f,
                snapThresholdPx = 140f,
            ),
        )
        // 从顶吸自然回滑进流：DOCK_TOP -> IN_FLOW 瞬时释放
        assertFalse(
            shouldAnimatePlayheadYTransition(
                previousMode = PlayheadDockMode.DOCK_TOP,
                newMode = PlayheadDockMode.IN_FLOW,
                startYPx = 98f,
                targetYPx = 106f,
                snapThresholdPx = 140f,
            ),
        )
        // 单向底吸模式下跨过顶边跳至底部（跨距大）：允许平滑补间
        assertTrue(
            shouldAnimatePlayheadYTransition(
                previousMode = PlayheadDockMode.IN_FLOW,
                newMode = PlayheadDockMode.DOCK_BOTTOM,
                startYPx = 100f,
                targetYPx = 696f,
                snapThresholdPx = 140f,
            ),
        )
        // 底部停靠点击列表远处新歌：平滑飞入新槽位
        assertTrue(
            shouldAnimatePlayheadYTransition(
                previousMode = PlayheadDockMode.DOCK_BOTTOM,
                newMode = PlayheadDockMode.IN_FLOW,
                startYPx = 696f,
                targetYPx = 280f,
                snapThresholdPx = 140f,
            ),
        )
        // 弹层避让与详情退场归底：始终平滑补间
        assertTrue(
            shouldAnimatePlayheadYTransition(
                previousMode = PlayheadDockMode.DOCK_BOTTOM,
                newMode = PlayheadDockMode.YIELD_HIDDEN,
                startYPx = 696f,
                targetYPx = 820f,
                snapThresholdPx = 140f,
            ),
        )
        assertTrue(
            shouldAnimatePlayheadYTransition(
                previousMode = PlayheadDockMode.IN_FLOW,
                newMode = PlayheadDockMode.UNDOCK_TO_BOTTOM,
                startYPx = 320f,
                targetYPx = 696f,
                snapThresholdPx = 140f,
            ),
        )
        // 首次挂载绝不补间
        assertFalse(
            shouldAnimatePlayheadYTransition(
                previousMode = null,
                newMode = PlayheadDockMode.DOCK_BOTTOM,
                startYPx = 696f,
                targetYPx = 696f,
                snapThresholdPx = 140f,
            ),
        )
    }

    @Test
    fun flipRectAndSiblingPartingInterpolateMonotonically() {
        val from = Rect(18f, 200f, 180f, 362f)
        val to = Rect(18f, 90f, 134f, 206f)

        assertEquals(from, lerpRect(from, to, 0f))
        assertEquals(to, lerpRect(from, to, 1f))
        val mid = lerpRect(from, to, 0.5f)
        assertEquals(145f, mid.top, 0.01f)
        assertEquals(157f, mid.right, 0.01f)

        assertEquals(-44f, siblingPartOffsetPx(rowIndex = 0, anchorRowIndex = 2, progress = 1f, maxShiftPx = 44f), 0.01f)
        assertEquals(0f, siblingPartOffsetPx(rowIndex = 2, anchorRowIndex = 2, progress = 1f, maxShiftPx = 44f), 0.01f)
        assertEquals(22f, siblingPartOffsetPx(rowIndex = 4, anchorRowIndex = 2, progress = 0.5f, maxShiftPx = 44f), 0.01f)
    }

    @Test
    fun albumArchiveMetricsAggregatesTracksAccurately() {
        val songs = listOf(
            sampleSong(id = "1", year = 2024, durSec = 198, format = "ALAC", sr = 96_000, bits = 24),
            sampleSong(id = "2", year = 2024, durSec = 216, format = "ALAC", sr = 96_000, bits = 24),
        )
        val metrics = computeAlbumArchiveMetrics(songs)

        assertEquals("2024", metrics.yearLabel)
        assertEquals("ALAC", metrics.formatLabel)
        assertEquals("96.0 kHz", metrics.sampleRateLabel)
        assertEquals("24-bit", metrics.bitDepthLabel)
        assertEquals("06:54", metrics.totalDurationLabel)
        assertEquals("2 首", metrics.trackCountLabel)
    }

    private fun sampleSong(
        id: String,
        year: Int,
        durSec: Int,
        format: String,
        sr: Int,
        bits: Int,
    ): Song = Song(
        id = id,
        title = "Track $id",
        artist = "Artist",
        album = "Album",
        durationSec = durSec,
        metadata = TrackMetadata(
            containerName = format,
            sampleRateHz = sr,
            bitsPerSample = bits,
            bitrateKbps = 2400,
            channelCount = 2,
            playbackMimeType = "audio/alac",
        ),
        albumArtUri = null,
        coverColorArgb = 0xFFD4A36A.toInt(),
        mediaUri = "content://test/$id",
        year = year,
    )
}
