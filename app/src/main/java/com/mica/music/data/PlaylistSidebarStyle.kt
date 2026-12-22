package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** How playlists are exposed from the home navigation drawer. */
enum class PlaylistSidebarStyle(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    DEFAULT("default", R.string.playlist_sidebar_default),
    OVERVIEW("overview", R.string.playlist_sidebar_overview),
    ;

    companion object {
        fun fromStorage(value: String?): PlaylistSidebarStyle =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}
