package com.mica.music.ui.screens.home

import com.mica.music.data.AlbumBrowseSortField
import com.mica.music.data.ArtistBrowseSortField
import com.mica.music.data.FolderBrowseMode
import com.mica.music.data.LibraryBrowse
import com.mica.music.data.REMOTE_SONG_SORT_FIELDS
import com.mica.music.data.Song
import com.mica.music.data.SongSortField
import com.mica.music.data.SongSorter
import com.mica.music.data.SortDirection
import com.mica.music.data.UserPlaylist
import com.mica.music.data.remote.RemoteSongList
import com.mica.music.data.remote.unavailableRemoteSong
import java.net.URLEncoder
import java.util.Locale

/**
 * One catalog snapshot. Replace on catalog, artist split or locale changes. The local
 * library owns its revision-scoped lookup and search indexes. Only metadata is indexed here.
 */
internal class HomeShellStateHolder(
    private val localSongs: List<Song>,
    private val remoteSongs: List<Song>,
    private val selectedRemoteSongs: List<Song>,
    private val localById: (String) -> Song?,
    private val searchLocal: (String) -> List<Song>,
    private val locale: Locale,
    private val prebuiltRemoteIndex: RemoteSongSearchIndex? = null,
    private val unavailableSong: (String) -> Song? = { unavailableRemoteSong(it) },
) {
    val localOnly: Boolean get() = remoteSongs.isEmpty()
    val browseSongs by lazy { mergedBrowseSongs(localSongs, remoteSongs) }
    val recentSongs by lazy { recentSongsForPresentation(localSongs, remoteSongs) }

    // SMB selections are descriptions, not catalog membership. Prefer live catalog metadata.
    val playlistSongs by lazy { mergedBrowseSongs(browseSongs, selectedRemoteSongs) }
    private fun List<Song>.lookup(id: String): Song? =
        if (this is RemoteSongList) songById(id) else firstOrNull { it.id == id }

    private fun remoteSong(id: String) = remoteSongs.lookup(id) ?: selectedRemoteSongs.lookup(id)

    fun hasRemoteSong(id: String): Boolean = remoteSong(id) != null

    fun resolvePlaylistSong(id: String): Song? =
        localById(id) ?: remoteSong(id) ?: unavailableSong(id)

    fun requiresLocalLibrary(section: HomeSection, destination: BrowseDestination): Boolean =
        section != HomeSection.Recent && !hasRemoteBrowseContent(section, destination, remoteSongs)

    private val remoteIndex by lazy { prebuiltRemoteIndex ?: RemoteSongSearchIndex(remoteSongs, locale) }

    fun search(query: String): List<Song> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val local = searchLocal(trimmed)
        if (localOnly) return local
        val remoteMatches = remoteIndex.search(trimmed).map { matched ->
            remoteSongs.lookup(matched.id) ?: matched
        }
        return mergeLibrarySearchResults(local, remoteMatches)
    }

    fun sortedRemoteSongs(
        sort: RemoteSongSort,
        prebuiltOrder: RemoteSortedOrder? = null,
    ): List<Song> {
        if (prebuiltOrder != null && prebuiltOrder.sort == sort) {
            return prebuiltOrder.project(remoteSongs)
        }
        return SongSorter.sort(remoteSongs, sort.field, sort.direction)
    }

    fun customOrderLock(requested: SongSortField, current: SongSortField, locked: Boolean): Boolean? =
        if (requested == SongSortField.CUSTOM) current == SongSortField.CUSTOM && !locked else null

    fun updateBrowseSort(state: HomeUiState, requested: HomeBrowseSortState): HomeUiState {
        val updated = requested.copy(
            artistGridColumns = requested.artistGridColumns.coerceIn(1, 4),
            albumGridColumns = requested.albumGridColumns.coerceIn(1, 4),
        )
        return if (state.browseSort.folderBrowseMode != updated.folderBrowseMode) {
            state.copy(
                browseSort = updated,
                browseDestination = BrowseDestination.Root,
                folderVisibleDepth = 0,
                folderVisibleScope = emptyList(),
            )
        } else state.copy(browseSort = updated)
    }

    fun playlistAction(
        action: PlaylistOverviewAction,
        playlist: UserPlaylist,
        navigation: HomeNavigationSnapshot,
        overlay: HomeOverlayState,
    ): PlaylistEffect = when (action) {
        PlaylistOverviewAction.OPEN -> PlaylistEffect.Open(navigateToPlaylistFromOverview(navigation, playlist.id))
        PlaylistOverviewAction.RENAME -> PlaylistEffect.Show(overlay.copy(renamePlaylistId = playlist.id))
        PlaylistOverviewAction.DELETE -> PlaylistEffect.Show(overlay.copy(pendingDeletePlaylistId = playlist.id))
        PlaylistOverviewAction.CHOOSE_SONG_COVER -> PlaylistEffect.ChooseCover(playlist.id)
        PlaylistOverviewAction.IMPORT_COVER -> PlaylistEffect.ImportCover(playlist.id)
        PlaylistOverviewAction.EXPORT -> PlaylistEffect.Export(playlist.id, "${playlist.name}.json")
    }

    companion object {
        const val SMB_BROWSER_ROUTE = "smb_browser/{sourceId}"

        /** Source-less browsing stays inside the Remote pane. Only a real ID is a nav route. */
        fun smbRoute(sourceId: String): String? {
            if (sourceId.isBlank()) return null
            val segment = URLEncoder.encode(sourceId, "UTF-8").replace("+", "%20")
            return SMB_BROWSER_ROUTE.replace("{sourceId}", segment)
        }
    }
}

internal sealed interface PlaylistEffect {
    data class Open(val navigation: HomeNavigationSnapshot) : PlaylistEffect
    data class Show(val overlay: HomeOverlayState) : PlaylistEffect
    data class ChooseCover(val id: String) : PlaylistEffect
    data class ImportCover(val id: String) : PlaylistEffect
    data class Export(val id: String, val fileName: String) : PlaylistEffect
}

internal data class RemoteSongSort(val field: SongSortField, val direction: SortDirection) {
    init {
        require(field in REMOTE_SONG_SORT_FIELDS)
    }
}

data class HomeBrowseSortState(
    val albumSortField: AlbumBrowseSortField,
    val albumSortDirection: SortDirection,
    val albumGridColumns: Int,
    val artistSortField: ArtistBrowseSortField,
    val artistSortDirection: SortDirection,
    val artistGridColumns: Int,
    val folderBrowseMode: FolderBrowseMode = FolderBrowseMode.HIERARCHY,
)

internal class RemoteSongSearchIndex(songs: List<Song>, private val locale: Locale) {
    private val index = LibraryBrowse.searchIndex(songs, locale)

    fun search(query: String): List<Song> = LibraryBrowse.search(index, query.trim().lowercase(locale))
}

/**
 * Caches remote catalog sort permutation across play-statistics ticks.
 *
 * Remote sort fields ([REMOTE_SONG_SORT_FIELDS]) depend exclusively on static catalog metadata,
 * never on `playCount` / `lastPlayedAtMs` / `totalListenSeconds`. Keying this order by
 * [RemoteSongList.metadataRevision] + [RemoteSongSort] lets live stats ticks project the updated
 * [RemoteSongList] in `O(1)` without re-running `O(N log N)` `SongSorter.sort` on 10,000 tracks.
 */
internal class RemoteSortedOrder(
    private val songs: List<Song>,
    val sort: RemoteSongSort,
) {
    private val sortedAtBuild: List<Song> = SongSorter.sort(songs, sort.field, sort.direction)
    private val sortedPositions: IntArray? = (songs as? RemoteSongList)?.let { remote ->
        val positions = IntArray(sortedAtBuild.size) { index ->
            remote.positionOf(sortedAtBuild[index].id) ?: -1
        }
        positions.takeIf { arr -> arr.all { it >= 0 } }
    }

    fun project(currentSongs: List<Song>): List<Song> {
        if (currentSongs === songs) return sortedAtBuild
        if (currentSongs.isEmpty()) return emptyList()
        // Stats-only updates share the metadata revision but can change the sort keys.
        if (sort.field == SongSortField.PLAY_COUNT || sort.field == SongSortField.LAST_PLAYED ||
            (currentSongs is RemoteSongList && songs is RemoteSongList &&
                songs.metadataRevision != currentSongs.metadataRevision)
        ) return SongSorter.sort(currentSongs, sort.field, sort.direction)
        val positions = sortedPositions
        if (currentSongs is RemoteSongList && positions != null && currentSongs.size == positions.size) {
            return ProjectedRemoteSongList(currentSongs, positions)
        }
        val byId = currentSongs.associateBy(Song::id)
        if (byId.size != sortedAtBuild.size || sortedAtBuild.any { it.id !in byId }) {
            return SongSorter.sort(currentSongs, sort.field, sort.direction)
        }
        return sortedAtBuild.map { song -> byId[song.id] ?: song }
    }
}

private class ProjectedRemoteSongList(
    private val source: RemoteSongList,
    private val sortedPositions: IntArray,
) : AbstractList<Song>(), RandomAccess {
    override val size: Int get() = sortedPositions.size
    override fun get(index: Int): Song = source[sortedPositions[index]]

    override fun equals(other: Any?): Boolean =
        if (other is ProjectedRemoteSongList) {
            sortedPositions === other.sortedPositions && source == other.source
        } else {
            super.equals(other)
        }

    override fun hashCode(): Int = 31 * System.identityHashCode(sortedPositions) + source.hashCode()
}

internal fun mergeLibrarySearchResults(localResults: List<Song>, remoteResults: List<Song>): List<Song> =
    mergedBrowseSongs(localResults, remoteResults)
