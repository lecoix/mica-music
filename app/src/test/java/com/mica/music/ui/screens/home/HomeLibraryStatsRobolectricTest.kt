package com.mica.music.ui.screens.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mica.music.R
import com.mica.music.data.BrowseListInfoVisibility
import com.mica.music.data.MusicLibrary
import com.mica.music.data.FolderBrowseMode
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.data.formatSortLabel
import com.mica.music.testutil.SongFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeLibraryStatsRobolectricTest {
    @Test
    fun artistAndAlbumRootInfoLinesUseIndependentVisibility() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val library = MusicLibrary(context)
        val visibility = BrowseListInfoVisibility(
            showArtistCount = false,
            showArtistSortOrder = false,
            showArtistGridColumns = false,
            showArtistLastScanTime = false,
            showArtistCustomText = true,
            artistCustomText = "艺术家自定义",
            showAlbumCount = false,
            showAlbumSortOrder = false,
            showAlbumGridColumns = false,
            showAlbumLastScanTime = false,
            showAlbumCustomText = true,
            albumCustomText = "专辑自定义",
        )

        val artist = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Artists,
            browseDestination = BrowseDestination.Root,
            library = library,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
            browseListInfoVisibility = visibility,
        )
        val album = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Albums,
            browseDestination = BrowseDestination.Root,
            library = library,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
            browseListInfoVisibility = visibility,
        )

        assertEquals(listOf("艺术家自定义"), artist?.segments)
        assertEquals(listOf("专辑自定义"), album?.segments)
    }

    @Test
    fun folderRootShowsPersistedDisplayModeActionAndMatchingCountLabel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val library = MusicLibrary(context)

        val hierarchy = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Folders,
            browseDestination = BrowseDestination.Folder(depth = 0),
            library = library,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
            folderBrowseMode = FolderBrowseMode.HIERARCHY,
        )
        val flat = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Folders,
            browseDestination = BrowseDestination.Folder(depth = 0),
            library = library,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
            folderBrowseMode = FolderBrowseMode.MUSIC_FOLDERS,
        )

        assertEquals(
            listOf(
                context.resources.getQuantityString(R.plurals.folder_count, 0, 0),
                context.getString(FolderBrowseMode.HIERARCHY.labelRes),
            ),
            hierarchy?.segments,
        )
        assertEquals(true, hierarchy?.showFolderModeAction)
        assertEquals(
            listOf(
                context.resources.getQuantityString(R.plurals.folder_count, 0, 0),
                context.getString(FolderBrowseMode.MUSIC_FOLDERS.labelRes),
            ),
            flat?.segments,
        )
        assertEquals(true, flat?.showFolderModeAction)
    }

    @Test
    fun recentSectionUsesUnifiedPresentationCountWhenProvided() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val library = MusicLibrary(context)

        val recent = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Recent,
            browseDestination = BrowseDestination.Root,
            library = library,
            recentSongCount = 7,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
        )

        assertEquals(
            listOf(
                context.resources.getQuantityString(R.plurals.track_count_short, 7, 7),
                context.getString(R.string.stats_sorted_by_recent),
            ),
            recent?.segments,
        )
    }

    @Test
    fun remoteSectionShowsCountSortAndMultiSelectActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val library = MusicLibrary(context)

        val remote = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Remote,
            browseDestination = BrowseDestination.Root,
            library = library,
            remoteSongs = listOf(
                SongFixtures.song(id = "remote-1"),
                SongFixtures.song(id = "remote-2"),
            ),
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
        )

        assertEquals(
            listOf(
                context.resources.getQuantityString(R.plurals.track_count_short, 2, 2),
                formatSortLabel(context, SongSortField.TITLE, SortDirection.ASC),
            ),
            remote?.segments,
        )
        assertFalse(remote?.showMultiSelectAction == true)
        assertTrue(remote?.showSortAction == true)
        assertFalse(remote?.showFolderModeAction == true)
        assertFalse(remote?.showRescanAction == true)
        assertFalse(remote?.showDeletePlaylistAction == true)
    }

    @Test
    fun artistAndAlbumRootCountsIncludeRemoteCatalogWhenLocalLibraryIsEmpty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val library = MusicLibrary(context)
        val remoteSongs = listOf(
            SongFixtures.song(id = "remote-a").copy(artist = "Remote Artist A", album = "Remote Album A"),
            SongFixtures.song(id = "remote-b").copy(artist = "Remote Artist B", album = "Remote Album B"),
        )

        val artists = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Artists,
            browseDestination = BrowseDestination.Root,
            library = library,
            remoteSongs = remoteSongs,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
        )
        val albums = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Albums,
            browseDestination = BrowseDestination.Root,
            library = library,
            remoteSongs = remoteSongs,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
        )

        assertTrue(
            artists?.segments?.contains(context.resources.getQuantityString(R.plurals.artist_count, 2, 2)) == true,
        )
        assertTrue(
            albums?.segments?.contains(context.resources.getQuantityString(R.plurals.album_count, 2, 2)) == true,
        )
    }
    @Test
    fun musicFolderDetailUsesDirectSongStatsNotHierarchyGroups() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val library = MusicLibrary(context)

        val detail = resolveLibraryStatsBarModel(
            context = context,
            section = HomeSection.Folders,
            browseDestination = BrowseDestination.Folder(
                depth = 0,
                scopePathSegments = listOf("Music", "Rock"),
            ),
            library = library,
            activePlaylistId = null,
            playlistSongCount = 0,
            playlistSortField = null,
            playlistSortDirection = null,
            folderBrowseMode = FolderBrowseMode.MUSIC_FOLDERS,
        )

        assertEquals(listOf("Music / Rock"), detail?.segments)
        assertEquals(false, detail?.showFolderModeAction)
        assertEquals(false, detail?.showSortAction)
        assertEquals(true, detail?.showRescanAction)
    }
}
