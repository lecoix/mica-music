package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** 播放页下半部分（歌词、进度条、控制区）背景样式。 */
enum class PlayerLowerBackgroundMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    /** 仅使用设置中的云母背景渐变（不用专辑取色、不叠加强调色）。 */
    THEME("theme", R.string.player_bg_theme),

    /** 从封面底边扩散专辑取色，下半屏保持取色（与「主题色」独立）。 */
    ARTWORK_GRADIENT("artwork_gradient", R.string.player_bg_artwork_gradient),

    /** 全屏强模糊封面（Android 12+）；低版本为取色渐变兜底 */
    COVER_GLOW("cover_glow", R.string.player_bg_cover_glow),

    /** 将封面色彩抽成低分辨率纹理，由 GLES 以 30fps 渲染动态烟云背景。 */
    DYNAMIC_LIGHT("dynamic_light", R.string.player_bg_dynamic_light),

    /** Apple Music-style dynamic artwork texture: low-res artwork layers, blur, shader crossfade. */
    DYNAMIC_ARTWORK("dynamic_artwork", R.string.player_bg_dynamic_artwork),

    /** Mica 自研的程序化动态星图 GLES 背景。 */
    STAR_MAP("star_map", R.string.player_bg_star_map),

    /** 封面仅参与取色；抽象雨夜环境 + 程序化雨滴焦距/折射模拟湿玻璃。 */
    RAIN_GLASS("rain_glass", R.string.player_bg_rain_glass),
    ;

    val usesBlurredArtwork: Boolean
        get() = this == COVER_GLOW ||
            this == DYNAMIC_LIGHT ||
            this == DYNAMIC_ARTWORK ||
            this == RAIN_GLASS

    /** 标准封面模式下可把播放进度/频谱移到封面底边的背景。 */
    val supportsStandardCoverEdgeProgress: Boolean
        get() = this == THEME || usesBlurredArtwork || this == STAR_MAP

    companion object {
        fun fromStorage(value: String?): PlayerLowerBackgroundMode =
            when (value) {
                "aurora", "constellation" -> STAR_MAP
                else -> entries.find { it.storageValue == value } ?: COVER_GLOW
            }
    }
}
