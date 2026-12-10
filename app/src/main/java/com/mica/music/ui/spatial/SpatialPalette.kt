package com.mica.music.ui.spatial

import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.mica.music.data.SpatialAccentSource
import com.mica.music.data.SpatialCanvasMode
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.theme.LocalHifiColors
import com.mica.music.ui.theme.MicaTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 瑞士一镜（Plan A）动态调色板：
 * - 深色暗房：封面主色高明度墨色 + 微染炭黑画布（或暗房纯黑）
 * - 浅色棉纸：封面主色深沉墨色 + 微染棉纸画布
 */
@Immutable
data class SpatialPalette(
    val isDark: Boolean,
    val ink: Color,
    val inkSweep: Color,
    val inkSoft: Color,
    val inkOn: Color,
    val canvas: Color,
    val canvasElevated: Color,
    val dockGlass: Color,
    val sheetBg: Color,
    val c3Bg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val hairline: Color,
    val coverStroke: Color,
    val tickIdle: Color,
    val scrim: Color,
    val danger: Color = Color(0xFFD9534F),
)

internal object SpatialPaletteDefaults {
    val FallbackInkDark = Color(0xFFD4A36A)
    val FallbackInkLight = Color(0xFF8F6232)
    val MicaPurpleDark = Color(0xFF8A83FF)
    val MicaPurpleLight = Color(0xFF5B52E6)
    val TealDark = Color(0xFF6BBAB5)
    val TealLight = Color(0xFF2A6B68)

    val DarkCanvasBase = Color(0xFF141312)
    val DarkroomPureBlack = Color(0xFF0E0E10)
    val LightCanvasBase = Color(0xFFF6F4EF)
}

/**
 * 纯函数计算目标调色板（无 Android 依赖，供 JVM 单测直接验证对比度与色相策略）。
 */
fun deriveSpatialPalette(
    coverColor: Color?,
    isDark: Boolean,
    accentSource: SpatialAccentSource,
    canvasMode: SpatialCanvasMode,
    appAccentColor: Color,
): SpatialPalette {
    val coverInk = coverColor?.let { normalizeCoverInk(it, isDark) }
        ?: if (isDark) SpatialPaletteDefaults.FallbackInkDark else SpatialPaletteDefaults.FallbackInkLight

    val ink = when (accentSource) {
        SpatialAccentSource.COVER_INK -> coverInk
        SpatialAccentSource.MICA_PURPLE ->
            if (isDark) SpatialPaletteDefaults.MicaPurpleDark else SpatialPaletteDefaults.MicaPurpleLight
        SpatialAccentSource.TEAL ->
            if (isDark) SpatialPaletteDefaults.TealDark else SpatialPaletteDefaults.TealLight
        SpatialAccentSource.FOLLOW_APP -> normalizeCoverInk(appAccentColor, isDark)
    }

    val canvas = when {
        isDark && canvasMode == SpatialCanvasMode.DARKROOM_BLACK -> SpatialPaletteDefaults.DarkroomPureBlack
        isDark -> lerp(SpatialPaletteDefaults.DarkCanvasBase, coverInk, 0.075f)
        else -> lerp(SpatialPaletteDefaults.LightCanvasBase, coverInk, 0.045f)
    }

    val canvasElevated = if (isDark) {
        lerp(canvas, Color.White, 0.045f)
    } else {
        lerp(canvas, Color.Black, 0.035f)
    }

    return if (isDark) {
        SpatialPalette(
            isDark = true,
            ink = ink,
            inkSweep = ink.copy(alpha = 0.09f),
            inkSoft = ink.copy(alpha = 0.19f),
            inkOn = Color(0xFF121011),
            canvas = canvas,
            canvasElevated = canvasElevated,
            dockGlass = canvas.copy(alpha = 0.86f),
            sheetBg = lerp(canvas, Color.White, 0.03f).copy(alpha = 0.96f),
            c3Bg = canvas.copy(alpha = 0.94f),
            textPrimary = Color(0xFFF4F2EE),
            textSecondary = Color(0xFFF4F2EE).copy(alpha = 0.60f),
            textMuted = Color(0xFFF4F2EE).copy(alpha = 0.36f),
            hairline = Color.White.copy(alpha = 0.09f),
            coverStroke = Color.White.copy(alpha = 0.12f),
            tickIdle = Color.White.copy(alpha = 0.22f),
            scrim = Color(0xFF060608).copy(alpha = 0.58f),
        )
    } else {
        SpatialPalette(
            isDark = false,
            ink = ink,
            inkSweep = ink.copy(alpha = 0.075f),
            inkSoft = ink.copy(alpha = 0.14f),
            inkOn = Color.White,
            canvas = canvas,
            canvasElevated = canvasElevated,
            dockGlass = canvas.copy(alpha = 0.88f),
            sheetBg = lerp(canvas, Color.White, 0.35f).copy(alpha = 0.97f),
            c3Bg = lerp(canvas, Color.White, 0.25f).copy(alpha = 0.95f),
            textPrimary = Color(0xFF1A1918),
            textSecondary = Color(0xFF1A1918).copy(alpha = 0.60f),
            textMuted = Color(0xFF1A1918).copy(alpha = 0.38f),
            hairline = Color(0xFF1A1918).copy(alpha = 0.09f),
            coverStroke = Color.Black.copy(alpha = 0.08f),
            tickIdle = Color(0xFF1A1918).copy(alpha = 0.20f),
            scrim = Color(0xFF121110).copy(alpha = 0.38f),
        )
    }
}

/**
 * 将任意封面采样色规范化为满足可读性与克制饱和度的瑞士墨色。
 */
internal fun normalizeCoverInk(raw: Color, isDark: Boolean): Color {
    val hsl = rgbToHsl(raw.red, raw.green, raw.blue)
    val hue = hsl[0]
    val rawSat = hsl[1]
    val sat = if (rawSat < 0.08f) {
        // 极低饱和度灰黑白封面时保持克制暖灰/石板灰，不强行染色
        rawSat.coerceAtMost(0.10f)
    } else {
        rawSat.coerceIn(0.32f, 0.62f)
    }
    val light = if (isDark) {
        hsl[2].coerceIn(0.62f, 0.74f)
    } else {
        hsl[2].coerceIn(0.32f, 0.44f)
    }
    return hslToColor(hue, sat, light)
}

private fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val l = (maxC + minC) * 0.5f
    if (delta < 1e-5f) return floatArrayOf(0f, 0f, l)
    val s = delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
    val rawH = when (maxC) {
        r -> ((g - b) / delta) % 6f
        g -> ((b - r) / delta) + 2f
        else -> ((r - g) / delta) + 4f
    }
    val h = ((rawH * 60f) + 360f) % 360f
    return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = l - c * 0.5f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f,
    )
}

val LocalSpatialPalette = staticCompositionLocalOf {
    deriveSpatialPalette(
        coverColor = null,
        isDark = true,
        accentSource = SpatialAccentSource.COVER_INK,
        canvasMode = SpatialCanvasMode.TINTED,
        appAccentColor = SpatialPaletteDefaults.MicaPurpleDark,
    )
}

@Composable
fun SpatialPaletteProvider(
    coverColor: Color?,
    isDark: Boolean,
    accentSource: SpatialAccentSource,
    canvasMode: SpatialCanvasMode,
    content: @Composable () -> Unit,
) {
    val baseHifiColors = MicaTheme.colors
    val motionEnabled = rememberMicaMotionEnabled()
    val target = remember(coverColor, isDark, accentSource, canvasMode, baseHifiColors.accent) {
        deriveSpatialPalette(
            coverColor = coverColor,
            isDark = isDark,
            accentSource = accentSource,
            canvasMode = canvasMode,
            appAccentColor = baseHifiColors.accent,
        )
    }

    val spec = MicaMotion.tweenColor(motionEnabled, MicaMotion.DurationMediumMs)
    val ink = animateColorAsState(target.ink, spec, label = "spatialInk").value
    val canvas = animateColorAsState(target.canvas, spec, label = "spatialCanvas").value
    val canvasElevated = animateColorAsState(target.canvasElevated, spec, label = "spatialCanvasElevated").value
    val dockGlass = animateColorAsState(target.dockGlass, spec, label = "spatialDockGlass").value
    val sheetBg = animateColorAsState(target.sheetBg, spec, label = "spatialSheetBg").value
    val c3Bg = animateColorAsState(target.c3Bg, spec, label = "spatialC3Bg").value

    val animatedPalette = target.copy(
        ink = ink,
        inkSweep = ink.copy(alpha = if (isDark) 0.09f else 0.075f),
        inkSoft = ink.copy(alpha = if (isDark) 0.19f else 0.14f),
        canvas = canvas,
        canvasElevated = canvasElevated,
        dockGlass = dockGlass,
        sheetBg = sheetBg,
        c3Bg = c3Bg,
    )

    // 将活跃墨色和底色同步投影给复用的既有组件（设置项、弹窗、Sheet）
    val adaptedHifiColors = remember(baseHifiColors, animatedPalette) {
        baseHifiColors.copy(
            textPrimary = animatedPalette.textPrimary,
            textSecondary = animatedPalette.textSecondary,
            textTertiary = animatedPalette.textMuted,
            divider = animatedPalette.hairline,
            surfaceCard = animatedPalette.canvasElevated,
            accent = animatedPalette.ink,
        )
    }

    CompositionLocalProvider(
        LocalSpatialPalette provides animatedPalette,
        LocalHifiColors provides adaptedHifiColors,
        content = content,
    )
}
