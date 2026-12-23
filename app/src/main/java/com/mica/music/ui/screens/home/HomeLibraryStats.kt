package com.mica.music.ui.screens.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.mica.music.R
import com.mica.music.data.AlbumBrowseSortField
import com.mica.music.data.ArtistBrowseSortField
import com.mica.music.data.BrowseListInfoVisibility
import com.mica.music.data.FolderBrowseMode
import com.mica.music.data.LibraryBrowse
import com.mica.music.data.MusicLibrary
import com.mica.music.data.Song
import com.mica.music.data.SongListInfoVisibility
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.data.formatSortLabel

internal data class LibraryStatsBarModel(
    val segments: List<String>,
    val isScanning: Boolean = false,
    val scanProgressLabel: String? = null,
    val scanError: String? = null,
    val showSortAction: Boolean = false,
    val showFolderModeAction: Boolean = false,
    val showRescanAction: Boolean = false,
    val showDeletePlaylistAction: Boolean = false,
    val showMultiSelectAction: Boolean = false,
)

@Composable
internal fun rememberLibraryStatsBarModel(
    section: HomeSection,
    browseDestination: BrowseDestination,
    library: MusicLibrary,
    shell: HomeShellStateHolder,
    remoteSongs: List<Song> = emptyList(),
    remoteSortField: SongSortField = SongSortField.TITLE,
    remoteSortDirection: SortDirection = SortDirection.ASC,
    activePlaylistId: String?,
    playlistSongCount: Int,
    playlistSortField: SongSortField?,
    playlistSortDirection: SortDirection?,
    albumSortField: AlbumBrowseSortField = AlbumBrowseSortField.TITLE,
    albumSortDirection: SortDirection = SortDirection.ASC,
    albumGridColumns: Int = 1,
    artistSortField: ArtistBrowseSortField = ArtistBrowseSortField.TITLE,
    artistSortDirection: SortDirection = SortDirection.ASC,
    artistGridColumns: Int = 1,
    folderBrowseMode: FolderBrowseMode = FolderBrowseMode.HIERARCHY,
    songListInfoVisibility: SongListInfoVisibility = SongListInfoVisibility(),
    browseListInfoVisibility: BrowseListInfoVisibility = BrowseListInfoVisibility(),
): LibraryStatsBarModel? {
    val context = LocalContext.current
    val songs = library.songs
    return remember(
        context,
        section,
        browseDestination,
        shell,
        remoteSongs,
        remoteSortField,
        remoteSortDirection,
        activePlaylistId,
        playlistSongCount,
        playlistSortField,
        playlistSortDirection,
        albumSortField,
        albumSortDirection,
        albumGridColumns,
        artistSortField,
        artistSortDirection,
        artistGridColumns,
        folderBrowseMode,
        songListInfoVisibility,
        browseListInfoVisibility,
        songs,
        library.totalSizeMb,
        library.lastScanAtMs,
        library.isUserVisibleScanning,
        library.scanProgressLabel,
        library.sortField,
        library.sortDirection,
    ) {
        resolveLibraryStatsBarModel(
            context,
            section,
            browseDestination,
            library,
            if (section == HomeSection.Recent) shell.recentSongs.size else null,
            remoteSongs,
            remoteSortField,
            remoteSortDirection,
            activePlaylistId,
            playlistSongCount,
            playlistSortField,
            playlistSortDirection,
            albumSortField,
            albumSortDirection,
            albumGridColumns,
            artistSortField,
            artistSortDirection,
            artistGridColumns,
            folderBrowseMode,
            songListInfoVisibility,
            browseListInfoVisibility,
            browseSongs = { shell.browseSongs },
        )
    }
}

private fun sortSegment(context: Context, library: MusicLibrary): String =
    formatSortLabel(context, library.sortField, library.sortDirection)

internal fun resolveLibraryStatsBarModel(
    context: Context,
    section: HomeSection,
    browseDestination: BrowseDestination,
    library: MusicLibrary,
    recentSongCount: Int? = null,
    remoteSongs: List<Song> = emptyList(),
    remoteSortField: SongSortField = SongSortField.TITLE,
    remoteSortDirection: SortDirection = SortDirection.ASC,
    activePlaylistId: String?,
    playlistSongCount: Int,
    playlistSortField: SongSortField?,
    playlistSortDirection: SortDirection?,
    albumSortField: AlbumBrowseSortField = AlbumBrowseSortField.TITLE,
    albumSortDirection: SortDirection = SortDirection.ASC,
    albumGridColumns: Int = 1,
    artistSortField: ArtistBrowseSortField = ArtistBrowseSortField.TITLE,
    artistSortDirection: SortDirection = SortDirection.ASC,
    artistGridColumns: Int = 1,
    folderBrowseMode: FolderBrowseMode = FolderBrowseMode.HIERARCHY,
    songListInfoVisibility: SongListInfoVisibility = SongListInfoVisibility(),
    browseListInfoVisibility: BrowseListInfoVisibility = BrowseListInfoVisibility(),
    browseSongs: () -> List<Song> = { mergedBrowseSongs(library.songs, remoteSongs) },
): LibraryStatsBarModel? {
    if (section == HomeSection.Settings) {
        return null
    }

    val scanSegments = libraryScanSegments(context, library)

    return when (section) {
        HomeSection.Songs -> LibraryStatsBarModel(
            segments = buildSongListSegments(context, library, songListInfoVisibility),
            isScanning = library.isUserVisibleScanning,
            scanProgressLabel = library.scanProgressLabel,
            scanError = library.lastScanError,
            showSortAction = true,
            showRescanAction = true,
        )
        HomeSection.Remote -> LibraryStatsBarModel(
            segments = listOfNotNull(
                if (remoteSongs.isEmpty()) {
                    context.getString(R.string.stats_no_remote_songs)
                } else {
                    context.resources.getQuantityString(R.plurals.track_count_short, remoteSongs.size, remoteSongs.size)
                },
                formatSortLabel(context, remoteSortField, remoteSortDirection).takeIf { remoteSongs.isNotEmpty() },
            ),
            showSortAction = remoteSongs.isNotEmpty(),
        )
        HomeSection.Recent -> {
            val count = recentSongCount ?: library.recentSongs().size
            LibraryStatsBarModel(
                segments = listOfNotNull(
                    if (count == 0) {
                        context.getString(R.string.home_empty_recent)
                    } else {
                        context.resources.getQuantityString(R.plurals.track_count_short, count, count)
                    },
                    if (count > 0) context.getString(R.string.stats_sorted_by_recent) else null,
                ),
            )
        }
        HomeSection.LibraryAnalysis -> {
            val count = library.songs.size
            LibraryStatsBarModel(
                segments = when {
                    count == 0 -> listOf(context.getString(R.string.stats_no_library_data))
                    else -> listOfNotNull(
                        songCountLabel(context, count, library.lastScanAtMs),
                        formatSize(library.totalSizeMb),
                    ) + libraryScanSegments(context, library)
                },
            )
        }
        HomeSection.Playlist -> {
            if (activePlaylistId == null) return null
            LibraryStatsBarModel(
                segments = listOfNotNull(
                    if (playlistSongCount == 0) {
                        context.getString(R.string.stats_playlist_empty)
                    } else {
                        context.resources.getQuantityString(R.plurals.track_count_short, playlistSongCount, playlistSongCount)
                    },
                    if (playlistSongCount > 0 && playlistSortField != null && playlistSortDirection != null) {
                        formatSortLabel(context, playlistSortField, playlistSortDirection)
                    } else {
                        null
                    },
                ),
                showSortAction = playlistSongCount > 0,
                showDeletePlaylistAction = true,
            )
        }
        HomeSection.Artists -> when (browseDestination) {
            BrowseDestination.Root -> LibraryStatsBarModel(
                segments = listOfNotNull(
                    if (browseListInfoVisibility.showArtistCount) {
                        val count = artistGroupCount(library, browseSongs(), remoteSongs.isEmpty(), artistSortField, artistSortDirection)
                        context.resources.getQuantityString(R.plurals.artist_count, count, count)
                    } else {
                        null
                    },
                    formatBrowseSortLabel(context, artistSortField, artistSortDirection)
                        .takeIf { browseListInfoVisibility.showArtistSortOrder },
                    formatGridColumnsLabel(context, artistGridColumns)
                        .takeIf { browseListInfoVisibility.showArtistGridColumns },
                    browseListInfoVisibility.artistCustomText.trim()
                        .takeIf { browseListInfoVisibility.showArtistCustomText && it.isNotEmpty() },
                ) + browseScanSegments(context, library, browseListInfoVisibility.showArtistLastScanTime),
                isScanning = library.isUserVisibleScanning,
                scanProgressLabel = library.scanProgressLabel,
                scanError = library.lastScanError,
                showSortAction = true,
                showRescanAction = true,
            )
            is BrowseDestination.Artist -> null
            else -> null
        }
        HomeSection.Albums -> when (browseDestination) {
            BrowseDestination.Root -> LibraryStatsBarModel(
                segments = listOfNotNull(
                    if (browseListInfoVisibility.showAlbumCount) {
                        val count = albumGroupCount(library, browseSongs(), remoteSongs.isEmpty(), albumSortField, albumSortDirection)
                        context.resources.getQuantityString(R.plurals.album_count, count, count)
                    } else {
                        null
                    },
                    formatBrowseSortLabel(context, albumSortField, albumSortDirection)
                        .takeIf { browseListInfoVisibility.showAlbumSortOrder },
                    formatGridColumnsLabel(context, albumGridColumns)
                        .takeIf { browseListInfoVisibility.showAlbumGridColumns },
                    browseListInfoVisibility.albumCustomText.trim()
                        .takeIf { browseListInfoVisibility.showAlbumCustomText && it.isNotEmpty() },
                ) + browseScanSegments(context, library, browseListInfoVisibility.showAlbumLastScanTime),
                isScanning = library.isUserVisibleScanning,
                scanProgressLabel = library.scanProgressLabel,
                scanError = library.lastScanError,
                showSortAction = true,
                showRescanAction = true,
            )
            is BrowseDestination.Album -> null
            else -> null
        }
        HomeSection.Folders -> when (browseDestination) {
            BrowseDestination.Root -> LibraryStatsBarModel(
                segments = listOfNotNull(
                    folderRootCountLabel(context, library, folderBrowseMode),
                    context.getString(folderBrowseMode.labelRes),
                ) + scanSegments,
                isScanning = library.isUserVisibleScanning,
                scanProgressLabel = library.scanProgressLabel,
                scanError = library.lastScanError,
                showFolderModeAction = true,
                showRescanAction = true,
            )
            is BrowseDestination.Folder -> {
                val scope = browseDestination.scopePathSegments
                if (scope.isEmpty()) {
                    return LibraryStatsBarModel(
                        segments = listOf(
                            folderRootCountLabel(context, library, folderBrowseMode),
                            context.getString(folderBrowseMode.labelRes),
                        ) + scanSegments,
                        isScanning = library.isUserVisibleScanning,
                        scanProgressLabel = library.scanProgressLabel,
                        scanError = library.lastScanError,
                        showFolderModeAction = true,
                        showRescanAction = true,
                    )
                }
                if (folderBrowseMode == FolderBrowseMode.MUSIC_FOLDERS) {
                    return LibraryStatsBarModel(
                        segments = listOf(scope.joinToString(" / ")),
                        showRescanAction = true,
                    )
                }
                val groups = library.folderGroupsAtDepth(browseDestination.depth, scope)
                val songs = library.songsForFolder(scope)
                if (groups.isEmpty() && songs.isNotEmpty()) {
                    subsetStats(context, songs, library)
                } else {
                    LibraryStatsBarModel(
                        segments = listOfNotNull(
                            context.resources.getQuantityString(R.plurals.folder_count, groups.size, groups.size),
                            context.resources.getQuantityString(R.plurals.track_count_full, songs.size, songs.size),
                        ),
                        showRescanAction = true,
                    )
                }
            }
            else -> null
        }
        else -> null
    }
}

private fun artistGroupCount(
    library: MusicLibrary,
    songs: List<Song>,
    useLibraryPresentationCache: Boolean,
    field: ArtistBrowseSortField,
    direction: SortDirection,
): Int = if (useLibraryPresentationCache) {
    library.artistGroupPresentation(field, direction).groups.size
} else {
    LibraryBrowse.artistGroupPresentation(songs, field, direction).groups.size
}

private fun albumGroupCount(
    library: MusicLibrary,
    songs: List<Song>,
    useLibraryPresentationCache: Boolean,
    field: AlbumBrowseSortField,
    direction: SortDirection,
): Int = if (useLibraryPresentationCache) {
    library.albumGroupPresentation(field, direction).groups.size
} else {
    LibraryBrowse.albumGroupPresentation(songs, field, direction).groups.size
}
private fun folderRootCountLabel(context: Context, library: MusicLibrary, mode: FolderBrowseMode): String {
    val count = when (mode) {
        FolderBrowseMode.HIERARCHY -> library.folderGroupsAtDepth(0).size
        FolderBrowseMode.MUSIC_FOLDERS -> library.musicFolderGroups().size
    }
    return context.resources.getQuantityString(R.plurals.folder_count, count, count)
}

private fun buildSongListSegments(
    context: Context,
    library: MusicLibrary,
    visibility: SongListInfoVisibility,
): List<String> {
    val segments = mutableListOf<String>()
    if (visibility.showSongCount) {
        segments += songCountLabel(context, library.songs.size, library.lastScanAtMs)
    }
    if (visibility.showLibrarySize) {
        segments += formatSize(library.totalSizeMb)
    }
    if (visibility.showSortOrder) {
        segments += sortSegment(context, library)
    }
    segments += songListScanSegments(context, library, visibility.showLastScanTime)
    if (visibility.showCustomText) {
        visibility.customText.trim().takeIf { it.isNotEmpty() }?.let { segments += it }
    }
    return segments
}

private fun songListScanSegments(context: Context, library: MusicLibrary, showLastScanTime: Boolean): List<String> =
    when {
        library.isUserVisibleScanning -> listOf(context.getString(R.string.stats_scanning))
        !library.scanProgressLabel.isNullOrBlank() -> listOf(library.scanProgressLabel!!)
        showLastScanTime && library.lastScanAtMs != null -> listOf(formatLastScan(context, library.lastScanAtMs))
        else -> emptyList()
    }

private fun subsetStats(context: Context, songs: List<Song>, library: MusicLibrary): LibraryStatsBarModel {
    val sizeMb = songs.totalSizeMb()
    return LibraryStatsBarModel(
        segments = listOfNotNull(
            context.resources.getQuantityString(R.plurals.track_count_full, songs.size, songs.size),
            if (sizeMb > 0) formatSize(sizeMb) else null,
            if (songs.isNotEmpty()) sortSegment(context, library) else null,
        ),
        showSortAction = songs.isNotEmpty(),
    )
}

private fun libraryScanSegments(context: Context, library: MusicLibrary): List<String> =
    when {
        library.isUserVisibleScanning -> listOf(context.getString(R.string.stats_scanning))
        !library.scanProgressLabel.isNullOrBlank() -> listOf(library.scanProgressLabel!!)
        library.lastScanAtMs != null -> listOf(formatLastScan(context, library.lastScanAtMs))
        else -> emptyList()
    }

private fun browseScanSegments(context: Context, library: MusicLibrary, showLastScanTime: Boolean): List<String> =
    when {
        library.isUserVisibleScanning -> listOf(context.getString(R.string.stats_scanning))
        !library.scanProgressLabel.isNullOrBlank() -> listOf(library.scanProgressLabel!!)
        showLastScanTime && library.lastScanAtMs != null -> listOf(formatLastScan(context, library.lastScanAtMs))
        else -> emptyList()
    }

private fun formatBrowseSortLabel(
    context: Context,
    field: ArtistBrowseSortField,
    direction: SortDirection,
): String = listOf(
    context.getString(field.labelRes),
    context.getString(direction.labelRes),
).joinToString(" · ")

private fun formatBrowseSortLabel(
    context: Context,
    field: AlbumBrowseSortField?,
    direction: SortDirection,
): String = listOf(
    context.getString(field?.labelRes ?: R.string.sort_field_title),
    context.getString(direction.labelRes),
).joinToString(" · ")

private fun formatGridColumnsLabel(context: Context, columns: Int): String =
    context.getString(R.string.grid_columns_option, columns.coerceIn(1, 4))

private fun songCountLabel(context: Context, count: Int, lastScanAtMs: Long?): String =
    if (count == 0 && lastScanAtMs == null) {
        context.getString(R.string.stats_not_scanned)
    } else {
        context.resources.getQuantityString(R.plurals.track_count_full, count, count)
    }

private fun List<Song>.totalSizeMb(): Int =
    (sumOf { it.sizeBytes.coerceAtLeast(0L) } / (1024 * 1024)).toInt().coerceAtLeast(0)

private fun formatSize(totalMb: Int): String = when {
    totalMb <= 0 -> "0 MB"
    totalMb < 1024 -> "$totalMb MB"
    else -> "%.1f GB".format(totalMb / 1024f)
}

private fun formatLastScan(context: Context, scanAtMs: Long?): String {
    if (scanAtMs == null) return context.getString(R.string.stats_not_scanned)
    val mins = (System.currentTimeMillis() - scanAtMs) / 60_000
    return when {
        mins < 1L -> context.getString(R.string.stats_scanned_just_now)
        mins < 60L -> {
            val value = mins.toInt()
            context.resources.getQuantityString(R.plurals.stats_scanned_minutes_ago, value, value)
        }
        mins < 24L * 60L -> {
            val value = (mins / 60L).toInt()
            context.resources.getQuantityString(R.plurals.stats_scanned_hours_ago, value, value)
        }
        else -> {
            val value = (mins / (24L * 60L)).toInt()
            context.resources.getQuantityString(R.plurals.stats_scanned_days_ago, value, value)
        }
    }
}
