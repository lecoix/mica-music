package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

enum class StatusBarVisibilityMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
    val hidesOnPlayer: Boolean,
    val hidesOutsidePlayer: Boolean,
) {
    OFF("off", R.string.status_bar_off, hidesOnPlayer = false, hidesOutsidePlayer = false),
    PLAYER_ONLY("player_only", R.string.status_bar_player_only, hidesOnPlayer = true, hidesOutsidePlayer = false),
    NON_PLAYER_ONLY("non_player_only", R.string.status_bar_non_player_only, hidesOnPlayer = false, hidesOutsidePlayer = true),
    ALL("all", R.string.status_bar_all, hidesOnPlayer = true, hidesOutsidePlayer = true),
    ;

    companion object {
        fun fromStorage(value: String?): StatusBarVisibilityMode =
            entries.firstOrNull { it.storageValue == value } ?: OFF
    }
}
