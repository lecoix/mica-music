package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

enum class MiniPlayerSwipeAction(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    NONE("none", R.string.mini_player_swipe_none),
    PREVIOUS("previous", R.string.mini_player_swipe_previous),
    NEXT("next", R.string.mini_player_swipe_next),
    ;

    companion object {
        fun fromStorage(value: String?, defaultValue: MiniPlayerSwipeAction): MiniPlayerSwipeAction =
            entries.find { it.storageValue == value } ?: defaultValue
    }
}
