package com.mica.music.util

import android.content.Context
import androidx.compose.runtime.Composable
import com.mica.music.R

/**
 * 落库元数据哨兵值展示层映射。
 *
 * 历史数据库与扫描器仍持久化中文哨兵字符串（`未知艺人` / `未知艺术家` / `未知专辑` / `未知标题`）
 * 以保证既有索引、分组与备份兼容；展示层统一通过本工具按当前语言映射为本地化文案。
 */
object MetadataSentinels {
    const val PERSISTED_UNKNOWN_ARTIST = "未知艺人"
    const val PERSISTED_UNKNOWN_ARTIST_ALT = "未知艺术家"
    const val PERSISTED_UNKNOWN_ALBUM = "未知专辑"
    const val PERSISTED_UNKNOWN_TITLE = "未知标题"
    const val MEDIA_STORE_UNKNOWN = "<unknown>"

    fun isUnknownArtist(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.isEmpty() ||
            trimmed == PERSISTED_UNKNOWN_ARTIST ||
            trimmed == PERSISTED_UNKNOWN_ARTIST_ALT ||
            trimmed.equals(MEDIA_STORE_UNKNOWN, ignoreCase = true)
    }

    fun isUnknownAlbum(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.isEmpty() ||
            trimmed == PERSISTED_UNKNOWN_ALBUM ||
            trimmed.equals(MEDIA_STORE_UNKNOWN, ignoreCase = true)
    }

    fun isUnknownTitle(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.isEmpty() ||
            trimmed == PERSISTED_UNKNOWN_TITLE ||
            trimmed.equals(MEDIA_STORE_UNKNOWN, ignoreCase = true)
    }

    fun displayArtistUiText(raw: String?): UiText =
        if (isUnknownArtist(raw)) UiText.res(R.string.unknown_artist) else UiText.DynamicString(raw!!.trim())

    fun displayAlbumUiText(raw: String?): UiText =
        if (isUnknownAlbum(raw)) UiText.res(R.string.unknown_album) else UiText.DynamicString(raw!!.trim())

    fun displayTitleUiText(raw: String?): UiText =
        if (isUnknownTitle(raw)) UiText.res(R.string.unknown_title) else UiText.DynamicString(raw!!.trim())

    fun displayArtist(context: Context, raw: String?): String = displayArtistUiText(raw).asString(context)

    fun displayAlbum(context: Context, raw: String?): String = displayAlbumUiText(raw).asString(context)

    fun displayTitle(context: Context, raw: String?): String = displayTitleUiText(raw).asString(context)

    @Composable
    fun displayArtist(raw: String?): String = displayArtistUiText(raw).asString()

    @Composable
    fun displayAlbum(raw: String?): String = displayAlbumUiText(raw).asString()

    @Composable
    fun displayTitle(raw: String?): String = displayTitleUiText(raw).asString()
}
