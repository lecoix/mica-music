package com.mica.music.ui.spatial

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.mica.music.data.SpatialAccentSource
import com.mica.music.data.SpatialCanvasMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialPaletteTest {

    @Test
    fun darkModeNormalizesDarkCoverInkToReadableLuminance() {
        val palette = deriveSpatialPalette(
            coverColor = Color(0xFF1A0810), // 极暗封面色
            isDark = true,
            accentSource = SpatialAccentSource.COVER_INK,
            canvasMode = SpatialCanvasMode.TINTED,
            appAccentColor = Color(0xFF8B7AFF),
        )

        assertTrue("Dark mode ink should stay readable", palette.ink.luminance() > 0.25f)
        assertTrue("Dark mode canvas should stay dark", palette.canvas.luminance() < 0.05f)
    }

    @Test
    fun lightModeNormalizesBrightCoverInkToDeepReadableInk() {
        val palette = deriveSpatialPalette(
            coverColor = Color(0xFFFDF5D0), // 极亮封面色
            isDark = false,
            accentSource = SpatialAccentSource.COVER_INK,
            canvasMode = SpatialCanvasMode.TINTED,
            appAccentColor = Color(0xFF8B7AFF),
        )

        assertTrue("Light mode ink should stay dark enough on cotton paper", palette.ink.luminance() < 0.35f)
        assertTrue("Light mode canvas should stay cotton bright", palette.canvas.luminance() > 0.80f)
    }

    @Test
    fun darkroomPureBlackOverridesCanvasTintOnlyInDarkMode() {
        val darkroom = deriveSpatialPalette(
            coverColor = Color(0xFFD4A36A),
            isDark = true,
            accentSource = SpatialAccentSource.COVER_INK,
            canvasMode = SpatialCanvasMode.DARKROOM_BLACK,
            appAccentColor = Color(0xFF8B7AFF),
        )

        assertEquals(SpatialPaletteDefaults.DarkroomPureBlack, darkroom.canvas)
    }

    @Test
    fun accentOverridesApplyExplicitSwatches() {
        val purple = deriveSpatialPalette(
            coverColor = Color(0xFFD4A36A),
            isDark = true,
            accentSource = SpatialAccentSource.MICA_PURPLE,
            canvasMode = SpatialCanvasMode.TINTED,
            appAccentColor = Color(0xFF112233),
        )
        val teal = deriveSpatialPalette(
            coverColor = Color(0xFFD4A36A),
            isDark = false,
            accentSource = SpatialAccentSource.TEAL,
            canvasMode = SpatialCanvasMode.TINTED,
            appAccentColor = Color(0xFF112233),
        )

        assertEquals(SpatialPaletteDefaults.MicaPurpleDark, purple.ink)
        assertEquals(SpatialPaletteDefaults.TealLight, teal.ink)
    }
}
