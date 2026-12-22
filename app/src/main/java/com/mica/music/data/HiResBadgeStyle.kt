package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** Hi-Res 标志展示样式；内置预设后续在此 enum 扩展。 */
enum class HiResBadgeStyle(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    DEFAULT("default", R.string.hires_badge_default),
    GOLD_LABEL("gold_label", R.string.hires_badge_gold_label),
    CUSTOM_IMAGE("custom_image", R.string.hires_badge_custom_image),
    ;

    companion object {
        fun fromStorage(value: String?): HiResBadgeStyle =
            entries.find { it.storageValue == value } ?: DEFAULT
    }
}

data class HiResBadgeAppearance(
    val style: HiResBadgeStyle = HiResBadgeStyle.DEFAULT,
    val customImagePath: String? = null,
)
