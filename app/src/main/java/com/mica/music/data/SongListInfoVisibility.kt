package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

data class SongListInfoVisibility(
    val showSongArtist: Boolean = true,
    val showSongAlbum: Boolean = true,
    val showSongPlayCount: Boolean = true,
    val showSongDuration: Boolean = false,
    val showSongQualityTier: Boolean = false,
    val showSongCount: Boolean = true,
    val showLibrarySize: Boolean = true,
    val showSortOrder: Boolean = true,
    val showLastScanTime: Boolean = true,
    val showCustomText: Boolean = false,
    val customText: String = "",
    val trailingInfo: SongTrailingInfo = SongTrailingInfo.FORMAT,
)

enum class SongTrailingInfo(val storageValue: Int, @get:StringRes val labelRes: Int) {
    PLAY_COUNT(0, R.string.sort_field_play_count),
    FORMAT(1, R.string.song_trailing_format),
    DURATION(2, R.string.sort_field_duration),
    NONE(3, R.string.song_trailing_none);

    companion object {
        fun fromStorage(value: Int): SongTrailingInfo = entries.firstOrNull { it.storageValue == value } ?: FORMAT
    }
}
