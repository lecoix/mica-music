package com.mica.music.ui.screens.home

import com.mica.music.data.FolderBrowseMode
import com.mica.music.data.LibraryBrowse
import com.mica.music.data.LyricLineNode
import com.mica.music.data.LyricsDocument
import com.mica.music.data.Song
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.data.UserPlaylist
import com.mica.music.testutil.SongFixtures.song
import com.mica.music.ui.navigation.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Locale

class HomeShellStateHolderTest {
    private fun shell(
        local: List<Song>,
        remote: List<Song> = emptyList(),
        selected: List<Song> = emptyList(),
    ) = HomeShellStateHolder(
        local, remote, selected, local.associateBy { it.id }::get,
        searchLocal = { query ->
            check(query.isNotBlank())
            LibraryBrowse.search(local, query)
        },
        locale = Locale.ROOT,
    )

    @Test fun mergeAndSearchPreferLocalAndKeepSelectedDescriptionsOutOfCatalog() {
        val local = song("a", "Mix local")
        val remote = song("b").copy(artist = "Mix remote")
        val selected = song("c", "Mix selected")
        val holder = shell(
            listOf(local), listOf(song("a", "Mix duplicate"), remote),
            listOf(selected, song("b", "description")),
        )
        assertEquals(listOf(local, remote), holder.browseSongs)
        assertEquals(listOf(local, remote, selected), holder.playlistSongs)
        assertSame(local, holder.resolvePlaylistSong("a"))
        assertSame(remote, holder.resolvePlaylistSong("b"))
        assertSame(selected, holder.resolvePlaylistSong("c"))
        assertNull(holder.resolvePlaylistSong("missing-local"))
        assertEquals(emptyList<Song>(), holder.search("   "))
        assertEquals(listOf(local, remote), holder.search("  mIX  "))
        assertEquals(listOf(remote), holder.search("B.FLAC"))
    }

    @Test fun remoteSortIsValidatedAndDoesNotMutateCatalogOrder() {
        val remote = listOf(song("a", durationSec = 10), song("b", durationSec = 30))
        val holder = shell(emptyList(), remote)
        val desc = RemoteSongSort(SongSortField.DURATION, SortDirection.DESC)
        assertEquals(remote.reversed(), holder.sortedRemoteSongs(desc))
        assertEquals(remote, holder.sortedRemoteSongs(desc.copy(direction = SortDirection.ASC)))
        assertEquals("a", remote.first().id)
        assertThrows(IllegalArgumentException::class.java) { desc.copy(field = SongSortField.CUSTOM) }
    }

    @Test fun changingFolderModeResetsOnlyFolderNavigationAndNormalizesGridColumns() {
        val holder = shell(emptyList())
        val state = HomeUiState(
            section = HomeSection.Folders,
            browseDestination = BrowseDestination.Folder(1, listOf("root")),
            folderVisibleDepth = 1,
            folderVisibleScope = listOf("root"),
        )
        val grid = holder.updateBrowseSort(state, state.browseSort.copy(albumGridColumns = 6, artistGridColumns = 0))
        assertEquals(state.browseDestination, grid.browseDestination)
        assertEquals(4, grid.browseSort.albumGridColumns)
        assertEquals(1, grid.browseSort.artistGridColumns)
        val flat = holder.updateBrowseSort(grid, grid.browseSort.copy(folderBrowseMode = FolderBrowseMode.MUSIC_FOLDERS))
        assertEquals(BrowseDestination.Root, flat.browseDestination)
        assertEquals(0, flat.folderVisibleDepth)
        assertEquals(emptyList<String>(), flat.folderVisibleScope)
        assertEquals(false, holder.customOrderLock(SongSortField.CUSTOM, SongSortField.TITLE, true))
        assertEquals(true, holder.customOrderLock(SongSortField.CUSTOM, SongSortField.CUSTOM, false))
        assertNull(holder.customOrderLock(SongSortField.YEAR, SongSortField.CUSTOM, true))
    }

    @Test fun playlistCommandsKeepIdentityAndReturnToOverview() {
        val holder = shell(emptyList())
        val playlist = UserPlaylist("p", "mix", listOf("s"))
        val overview = HomeNavigationSnapshot(HomeSection.Playlist)
        fun effect(action: PlaylistOverviewAction) =
            holder.playlistAction(action, playlist, overview, HomeOverlayState())

        val opened = effect(PlaylistOverviewAction.OPEN) as PlaylistEffect.Open
        assertEquals("p", opened.navigation.activePlaylistId)
        assertEquals(overview, navigateBack(opened.navigation).snapshot)
        assertEquals(PlaylistEffect.Export("p", "mix.json"), effect(PlaylistOverviewAction.EXPORT))
        assertEquals(PlaylistEffect.ChooseCover("p"), effect(PlaylistOverviewAction.CHOOSE_SONG_COVER))
        assertEquals(PlaylistEffect.ImportCover("p"), effect(PlaylistOverviewAction.IMPORT_COVER))
        assertEquals("p", (effect(PlaylistOverviewAction.DELETE) as PlaylistEffect.Show).overlay.pendingDeletePlaylistId)
        assertEquals("p", (effect(PlaylistOverviewAction.RENAME) as PlaylistEffect.Show).overlay.renamePlaylistId)
    }

    @Test fun smbRouteUsesRegisteredPatternAndOneEncodedPathSegment() {
        assertNull(HomeShellStateHolder.smbRoute("  "))
        assertEquals(
            Routes.SmbBrowser.replace("{sourceId}", "a%2Fb%20%2B%3F%23%25%E6%9B%B2"),
            HomeShellStateHolder.smbRoute("a/b +?#%曲"),
        )
    }

    @Test fun tenThousandHydratedSongsOnlyRequireMetadataAndReferenceLists() {
        val trap = object : AbstractList<LyricLineNode>() {
            override val size = 200
            override fun get(index: Int): LyricLineNode = error("Accessed lyrics at $index")
        }
        val template = song().copy(lyricsDocument = LyricsDocument(lines = trap), lyricsLoaded = true)
        val songs = List(10_000) { i ->
            template.copy(id = "s$i", title = "Track $i", durationSec = i, lastPlayedAtMs = i.toLong())
        }
        val local = songs.subList(0, 5_000)
        assertSame(local, shell(local).browseSongs)
        val holder = shell(local, songs.subList(5_000, songs.size))
        assertSame(holder.browseSongs, holder.playlistSongs)
        val found = holder.search("track")
        assertEquals(10_000, found.size)
        songs.indices.forEach { i -> assertSame(songs[i], found[i]) }
        assertEquals(500, holder.recentSongs.size)
        assertSame(songs.last(), holder.recentSongs.first())
        assertSame(songs.last(), holder.sortedRemoteSongs(RemoteSongSort(SongSortField.DURATION, SortDirection.DESC)).first())
        assertSame(songs.last(), holder.resolvePlaylistSong("s9999"))
    }

    @Test fun prebuiltRemoteSearchIndexSurvivesPlayStatsTicksAndProjectsLatestStats() {
        val initialRemote = com.mica.music.data.remote.RemoteSongList.from(
            listOf(
                song("remote://nav/1", "Starlight").copy(playCount = 1, totalListenSeconds = 10),
                song("remote://nav/2", "Moonbeam").copy(playCount = 0, totalListenSeconds = 0),
            ),
        )
        val sharedIndex = RemoteSongSearchIndex(initialRemote, Locale.ROOT)
        val updatedRemote = initialRemote.withStats(
            mapOf("remote://nav/1" to com.mica.music.data.PlayStats(count = 5, lastPlayedAtMs = 999L, totalListenSeconds = 180L)),
        )
        assertEquals(initialRemote.metadataRevision, updatedRemote.metadataRevision)
        assertSame(updatedRemote, mergedBrowseSongs(emptyList(), updatedRemote))

        val holderAfterStatTick = HomeShellStateHolder(
            localSongs = emptyList(),
            remoteSongs = updatedRemote,
            selectedRemoteSongs = emptyList(),
            localById = { null },
            searchLocal = { emptyList() },
            locale = Locale.ROOT,
            prebuiltRemoteIndex = sharedIndex,
        )

        val matched = holderAfterStatTick.search("starlight").single()
        assertEquals(5, matched.playCount)
        assertEquals(180L, matched.totalListenSeconds)
        assertEquals(999L, matched.lastPlayedAtMs)
    }

    @Test fun prebuiltRemoteSortedOrderSurvivesPlayStatsTicksOnTenThousandSongsWithoutResorting() {
        val initialRemote = com.mica.music.data.remote.RemoteSongList.from(
            List(10_000) { i ->
                song("remote://nav/$i", "Track %05d".format(Locale.US, i), durationSec = i + 1)
            },
        )
        val sort = RemoteSongSort(SongSortField.DURATION, SortDirection.DESC)
        val cachedOrder = RemoteSortedOrder(initialRemote, sort)
        val updatedRemote = initialRemote.withStats(
            mapOf(
                "remote://nav/9999" to com.mica.music.data.PlayStats(
                    count = 11,
                    lastPlayedAtMs = 42_000L,
                    totalListenSeconds = 330L,
                ),
            ),
        )
        assertEquals(initialRemote.metadataRevision, updatedRemote.metadataRevision)

        val holderAfterStatTick = HomeShellStateHolder(
            localSongs = emptyList(),
            remoteSongs = updatedRemote,
            selectedRemoteSongs = emptyList(),
            localById = { null },
            searchLocal = { emptyList() },
            locale = Locale.ROOT,
        )
        val projected = holderAfterStatTick.sortedRemoteSongs(sort, cachedOrder)
        assertEquals(10_000, projected.size)
        assertEquals("remote://nav/9999", projected.first().id)
        assertEquals(11, projected.first().playCount)
        assertEquals(330L, projected.first().totalListenSeconds)
        assertEquals(42_000L, projected.first().lastPlayedAtMs)
        assertEquals("remote://nav/0", projected.last().id)
    }
}
