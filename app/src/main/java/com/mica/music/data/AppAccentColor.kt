package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** 应用强调色（按钮、当前曲高亮、频谱等）。 */
enum class AppAccentColor(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    PURPLE("purple", R.string.accent_color_purple),
    GOLD("gold", R.string.accent_color_gold),
    TEAL("teal", R.string.accent_color_teal),
    CORAL("coral", R.string.accent_color_coral),
    /** Android 12+ 跟随系统 Material You 主色；低版本回退紫韵。 */
    DYNAMIC("dynamic", R.string.accent_color_dynamic),
    CUSTOM("custom", R.string.accent_color_custom),
    ;

    companion object {
        fun fromStorage(value: String?): AppAccentColor =
            entries.find { it.storageValue == value } ?: PURPLE
    }
}
