package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** 列表 / 迷你播放栏 / 播放页封面的缩放策略。 */
enum class CoverDisplayMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    /** 裁切填充方框（默认）。 */
    CROP_FILL("crop_fill", R.string.cover_display_crop_fill),

    /** 方框内完整显示；播放页全屏封面可按比例排版（列表 / 歌词聚焦仍为正方形容器）。 */
    FIT_ORIGINAL("fit_original", R.string.cover_display_fit_original),
    ;

    companion object {
        fun fromStorage(value: String?): CoverDisplayMode =
            entries.find { it.storageValue == value } ?: CROP_FILL
    }
}
