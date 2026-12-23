package com.mica.music.data

import com.mica.music.testutil.SongFixtures
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryBrowseTest {

    @Test
    fun searchMatchesIndexedFieldsAndConfiguredArtistParts() {
        val previousConfig = ArtistNames.currentConfig()
        try {
            ArtistNames.configure(
                ArtistSplitConfig(enabledSeparators = setOf(ArtistSeparator.SLASH)),
            )
            val songs = listOf(
                SongFixtures.song("title").copy(title = "Needle in a Haystack"),
                SongFixtures.song("artist").copy(artist = "Alpha / Needle"),
                SongFixtures.song("album").copy(album = "Needle Collection"),
                SongFixtures.song("file").copy(fileName = "needle.flac"),
                SongFixtures.song("other").copy(title = "Unrelated"),
            )

            assertEquals(
                listOf("title", "artist", "album", "file"),
                LibraryBrowse.search(songs, "NEEDLE").map { it.id },
            )
        } finally {
            ArtistNames.configure(previousConfig)
        }
    }

    @Test
    fun albumGroupsExposeArtworkYearAndArtistSummary() {
        val songs = listOf(
            SongFixtures.song(id = "late", queueOrder = 4).copy(
                album = "Kind of Blue",
                artist = "Miles Davis",
                year = 1960,
                releaseDate = "1960-05-01",
                albumArtUri = null,
            ),
            SongFixtures.song(id = "early", queueOrder = 1).copy(
                album = "Kind of Blue",
                artist = "Miles Davis",
                year = 1959,
                releaseDate = "1959-08-17",
                albumArtUri = "file:///kind-of-blue.jpg",
                coverColorArgb = 0xFF010203.toInt(),
            ),
        )

        val album = LibraryBrowse.groupByAlbum(songs).single()

        assertEquals("Kind of Blue", album.title)
        assertEquals("Miles Davis", album.artist)
        assertEquals(1959, album.year)
        assertEquals("1959-08-17", album.releaseDate)
        assertEquals("file:///kind-of-blue.jpg", album.albumArtUri)
        assertEquals(0xFF010203.toInt(), album.coverColorArgb)
        assertEquals(2, album.songCount)
    }

    @Test
    fun manyArtistsSummaryCountsOnlyAdditionalArtists() {
        val songs = listOf("E", "D", "A", "C", "B", "C").mapIndexed { index, artist ->
            SongFixtures.song(id = "track-$index").copy(artist = artist)
        }
        val album = LibraryBrowse.groupByAlbum(songs).single()
        assertEquals("A + 4", album.artist)
        assertEquals(6, album.songCount)
    }

    @Test
    fun albumGroupsKeepSameTitleSeparateByAlbumArtist() {
        val groups = LibraryBrowse.groupByAlbum(
            listOf(
                SongFixtures.song("artist-a").copy(
                    album = "Greatest Hits",
                    albumArtist = "Artist A",
                    artist = "Artist A",
                ),
                SongFixtures.song("artist-b").copy(
                    album = "Greatest Hits",
                    albumArtist = "Artist B",
                    artist = "Artist B",
                ),
            ),
        )

        assertEquals(2, groups.size)
        assertEquals(
            setOf("Artist A", "Artist B"),
            groups.map { it.artist }.toSet(),
        )
        assertEquals(groups.map { it.key }.toSet().size, groups.size)
    }

    @Test
    fun albumGroupsUseFolderWhenAlbumArtistIsMissing() {
        val songs = listOf(
            SongFixtures.song("artist-a").copy(
                album = "Compilation",
                artist = "Artist A",
                albumArtist = "",
                folderPath = "Music/Compilation/",
            ),
            SongFixtures.song("artist-b").copy(
                album = "Compilation",
                artist = "Artist B",
                albumArtist = "",
                folderPath = "Music\\Compilation",
            ),
        )

        val group = LibraryBrowse.groupByAlbum(songs).single()
        val key = AlbumBrowseKey.fromStorageKey(group.key)!!

        assertEquals(2, group.songCount)
        assertEquals(setOf("artist-a", "artist-b"), LibraryBrowse.songsForAlbum(songs, key).map { it.id }.toSet())
        assertEquals(key, AlbumBrowseKey.fromStorageKey(key.storageKey))
    }

    @Test
    fun albumGroupsKeepMissingAlbumArtistSeparateAcrossFolders() {
        val groups = LibraryBrowse.groupByAlbum(
            listOf(
                SongFixtures.song("first").copy(
                    album = "Greatest Hits",
                    artist = "Artist A",
                    albumArtist = "",
                    folderPath = "Music/Artist A/Greatest Hits",
                ),
                SongFixtures.song("second").copy(
                    album = "Greatest Hits",
                    artist = "Artist B",
                    albumArtist = "",
                    folderPath = "Music/Artist B/Greatest Hits",
                ),
            ),
        )

        assertEquals(2, groups.size)
    }

    @Test
    fun albumGroupsFallBackToTrackArtistWithoutAlbumOrFolderIdentity() {
        val sameTitle = listOf(
            SongFixtures.song("first").copy(album = "Shared", artist = "Artist A", albumArtist = "", folderPath = ""),
            SongFixtures.song("second").copy(album = "Shared", artist = "Artist B", albumArtist = "", folderPath = ""),
        )
        val unknownAlbum = listOf(
            SongFixtures.song("unknown-a").copy(album = "", artist = "Artist A", albumArtist = "", folderPath = "Music/Mixed"),
            SongFixtures.song("unknown-b").copy(album = "", artist = "Artist B", albumArtist = "", folderPath = "Music/Mixed"),
        )

        assertEquals(2, LibraryBrowse.groupByAlbum(sameTitle).size)
        assertEquals(2, LibraryBrowse.groupByAlbum(unknownAlbum).size)
    }

    @Test
    fun albumBrowseKeyRoundTripsAndFiltersByTitleAndArtist() {
        val key = AlbumBrowseKey("A: B", "Artist / Guest")
        val songs = listOf(
            SongFixtures.song("match").copy(album = "A: B", albumArtist = "Artist / Guest"),
            SongFixtures.song("other").copy(album = "A: B", albumArtist = "Other Artist"),
        )

        assertEquals(key, AlbumBrowseKey.fromStorageKey(key.storageKey))
        assertEquals(listOf("match"), LibraryBrowse.songsForAlbum(songs, key).map { it.id })
    }

    @Test
    fun legacyTrackArtistAlbumKeyStillMatchesAfterFolderFallbackMigration() {
        val song = SongFixtures.song("legacy").copy(
            album = "Compilation",
            artist = "Artist A",
            albumArtist = "",
            folderPath = "Music/Compilation",
        )
        val oldKey = AlbumBrowseKey("Compilation", "Artist A")

        assertEquals(listOf("legacy"), LibraryBrowse.songsForAlbum(listOf(song), oldKey).map { it.id })
    }

    @Test
    fun albumDateSortKeepsFullDatesBeforeYearOnlyAndUnknownLast() {
        val groups = LibraryBrowse.groupByAlbum(
            listOf(
                SongFixtures.song("year").copy(album = "Year", year = 2024, releaseDate = ""),
                SongFixtures.song("late").copy(album = "Late", year = 2024, releaseDate = "2024-08-16"),
                SongFixtures.song("early").copy(album = "Early", year = 2024, releaseDate = "2024-01-05"),
                SongFixtures.song("unknown").copy(album = "Unknown", year = 0, releaseDate = ""),
            ),
        )

        assertEquals(
            listOf("Early", "Late", "Year", "Unknown"),
            LibraryBrowse.sortAlbumGroups(groups, AlbumBrowseSortField.YEAR, SortDirection.ASC)
                .map { it.title },
        )
        assertEquals(
            listOf("Late", "Early", "Year", "Unknown"),
            LibraryBrowse.sortAlbumGroups(groups, AlbumBrowseSortField.YEAR, SortDirection.DESC)
                .map { it.title },
        )
    }

    @Test
    fun albumGroupsSortByRequestedFieldAndDirection() {
        val groups = LibraryBrowse.groupByAlbum(
            listOf(
                SongFixtures.song(id = "b1").copy(album = "Beta", artist = "Zoo", year = 2020),
                SongFixtures.song(id = "b2").copy(album = "Beta", artist = "Zoo", year = 2020),
                SongFixtures.song(id = "a1").copy(album = "Alpha", artist = "Able", year = 1990),
                SongFixtures.song(id = "u1").copy(album = "Unknown Year", artist = "Able", year = 0),
            ),
        )

        assertEquals(
            listOf("Beta", "Alpha", "Unknown Year"),
            LibraryBrowse.sortAlbumGroups(groups, AlbumBrowseSortField.YEAR, SortDirection.DESC)
                .map { it.title },
        )
        assertEquals(
            listOf("Alpha", "Unknown Year", "Beta"),
            LibraryBrowse.sortAlbumGroups(groups, AlbumBrowseSortField.ARTIST, SortDirection.ASC)
                .map { it.title },
        )
        assertEquals(
            listOf("Beta", "Alpha", "Unknown Year"),
            LibraryBrowse.sortAlbumGroups(groups, AlbumBrowseSortField.SONG_COUNT, SortDirection.DESC)
                .map { it.title },
        )
    }

    @Test
    fun albumArtistSortMixesChineseByPinyinInitial() {
        val groups = LibraryBrowse.groupByAlbum(
            listOf(
                SongFixtures.song(id = "a").copy(album = "A Album", artist = "阿杜"),
                SongFixtures.song(id = "b").copy(album = "B Album", artist = "Beatles"),
                SongFixtures.song(id = "z").copy(album = "Z Album", artist = "Zoo"),
            ),
        )

        assertEquals(
            listOf("A Album", "B Album", "Z Album"),
            LibraryBrowse.sortAlbumGroups(groups, AlbumBrowseSortField.ARTIST, SortDirection.ASC)
                .map { it.title },
        )
    }

    @Test
    fun artistGroupsSortByRequestedFieldAndDirection() {
        val groups = LibraryBrowse.groupByArtist(
            listOf(
                SongFixtures.song(id = "a").copy(artist = "Alpha"),
                SongFixtures.song(id = "b").copy(artist = "Beta"),
                SongFixtures.song(id = "b2").copy(artist = "Beta"),
            ),
        )

        assertEquals(
            listOf("Beta", "Alpha"),
            LibraryBrowse.sortArtistGroups(groups, ArtistBrowseSortField.TITLE, SortDirection.DESC)
                .map { it.title },
        )
        assertEquals(
            listOf("Beta", "Alpha"),
            LibraryBrowse.sortArtistGroups(groups, ArtistBrowseSortField.SONG_COUNT, SortDirection.DESC)
                .map { it.title },
        )
    }

    @Test
    fun unknownArtistAndAlbumStayLastForEveryBrowseSort() {
        val songs = listOf(
            SongFixtures.song(id = "known-a").copy(artist = "Alpha", album = "Alpha Album", year = 1990),
            SongFixtures.song(id = "known-z").copy(artist = "Zulu", album = "Zulu Album", year = 2020),
            SongFixtures.song(id = "unknown-artist-1").copy(artist = "", album = "Known Album 1", year = 2026),
            SongFixtures.song(id = "unknown-artist-2").copy(artist = "", album = "Known Album 2", year = 2026),
            SongFixtures.song(id = "unknown-album-1").copy(
                artist = "Able",
                albumArtist = "Able",
                album = "",
                year = 2026,
            ),
            SongFixtures.song(id = "unknown-album-2").copy(
                artist = "Able",
                albumArtist = "Able",
                album = "",
                year = 2026,
            ),
        )
        val artistGroups = LibraryBrowse.groupByArtist(songs)
        val albumGroups = LibraryBrowse.groupByAlbum(songs)

        assertEquals("未知艺术家", artistGroups.last().title)
        assertEquals("未知专辑", albumGroups.last().title)
        ArtistBrowseSortField.entries.forEach { field ->
            listOf(SortDirection.ASC, SortDirection.DESC).forEach { direction ->
                assertEquals(
                    "artist field=$field direction=$direction",
                    "未知艺术家",
                    LibraryBrowse.sortArtistGroups(artistGroups, field, direction).last().title,
                )
            }
        }
        AlbumBrowseSortField.entries.forEach { field ->
            listOf(SortDirection.ASC, SortDirection.DESC).forEach { direction ->
                assertEquals(
                    "album field=$field direction=$direction",
                    "未知专辑",
                    LibraryBrowse.sortAlbumGroups(albumGroups, field, direction).last().title,
                )
            }
        }
    }

    @Test
    fun scannerUnknownArtistAliasAlsoStaysLast() {
        val groups = LibraryBrowse.groupByArtist(
            listOf(
                SongFixtures.song(id = "known").copy(artist = "Alpha"),
                SongFixtures.song(id = "scanner-unknown").copy(artist = "未知艺人"),
            ),
        )

        ArtistBrowseSortField.entries.forEach { field ->
            listOf(SortDirection.ASC, SortDirection.DESC).forEach { direction ->
                assertEquals(
                    "scanner alias field=$field direction=$direction",
                    "未知艺人",
                    LibraryBrowse.sortArtistGroups(groups, field, direction).last().title,
                )
            }
        }
    }

    @Test
    fun persistedBrowseOrderPinsUnknownGroupsLastAndRefreshesFastScrollIndex() {
        val staleArtistGroups = listOf(
            BrowseGroup(title = "未知艺术家", subtitle = "2 首", songCount = 2),
            BrowseGroup(title = "Alpha", subtitle = "1 首", songCount = 1),
        )
        val staleAlbumGroups = listOf(
            BrowseGroup(title = "未知专辑", subtitle = "Able", songCount = 2),
            BrowseGroup(title = "Alpha Album", subtitle = "Alpha", songCount = 1),
        )

        val artists = LibraryBrowse.artistGroupPresentationFromPersistedOrder(
            staleArtistGroups,
            ArtistBrowseSortField.TITLE,
            sectionTargets = mapOf("stale" to 0),
        )
        val albums = LibraryBrowse.albumGroupPresentationFromPersistedOrder(
            staleAlbumGroups,
            AlbumBrowseSortField.TITLE,
            sectionTargets = mapOf("stale" to 0),
        )

        assertEquals(listOf("Alpha", "未知艺术家"), artists.groups.map { it.title })
        assertEquals(listOf("Alpha Album", "未知专辑"), albums.groups.map { it.title })
        assertEquals(
            LibraryFastScrollIndex.sectionTargets(artists.fastScrollIndex!!.labels),
            artists.fastScrollIndex!!.sectionTargets,
        )
        assertEquals(
            LibraryFastScrollIndex.sectionTargets(albums.fastScrollIndex!!.labels),
            albums.fastScrollIndex!!.sectionTargets,
        )
    }

    @Test
    fun browseGroupPresentationPrecomputesFastScrollIndexWhenAlphabetical() {
        val songs = listOf(
            SongFixtures.song(id = "a").copy(album = "Alpha", artist = "Artist A"),
            SongFixtures.song(id = "b").copy(album = "Beta", artist = "Artist B"),
        )

        val albums = LibraryBrowse.albumGroupPresentation(
            songs,
            AlbumBrowseSortField.TITLE,
            SortDirection.ASC,
        )
        val artists = LibraryBrowse.artistGroupPresentation(
            songs,
            ArtistBrowseSortField.TITLE,
            SortDirection.ASC,
        )

        assertEquals(listOf("Alpha", "Beta"), albums.fastScrollIndex?.labels)
        assertEquals(mapOf("A" to 0, "B" to 1), albums.fastScrollIndex?.sectionTargets)
        assertEquals(listOf("Artist A", "Artist B"), artists.fastScrollIndex?.labels)
        assertEquals(mapOf("A" to 0), artists.fastScrollIndex?.sectionTargets)
    }

    @Test
    fun browseGroupPresentationSkipsFastScrollIndexForCountSorts() {
        val songs = listOf(
            SongFixtures.song(id = "a").copy(album = "Alpha", artist = "Artist A"),
            SongFixtures.song(id = "b").copy(album = "Beta", artist = "Artist B"),
        )

        assertEquals(
            null,
            LibraryBrowse.albumGroupPresentation(
                songs,
                AlbumBrowseSortField.SONG_COUNT,
                SortDirection.ASC,
            ).fastScrollIndex,
        )
        assertEquals(
            null,
            LibraryBrowse.artistGroupPresentation(
                songs,
                ArtistBrowseSortField.SONG_COUNT,
                SortDirection.ASC,
            ).fastScrollIndex,
        )
    }

    @Test
    fun folderGroupsAggregateOneDepthAtATime() {
        val songs = listOf(
            song("queen-1", "Music/Rock/Queen"),
            song("queen-2", "Music/Rock/Queen"),
            song("miles", "Music/Jazz/Miles Davis"),
            song("loose", "Downloads"),
        )

        val root = LibraryBrowse.folderGroups(songs, emptyList())
        assertEquals(listOf("Downloads", "Music"), root.map { it.title })
        assertEquals(3, root.single { it.title == "Music" }.songCount)

        val music = LibraryBrowse.folderGroups(songs, listOf("Music"))
        assertEquals(listOf("Jazz", "Rock"), music.map { it.title })
        assertEquals(listOf("Music", "Rock"), music.single { it.title == "Rock" }.pathSegments)

        val rock = LibraryBrowse.folderGroups(songs, listOf("Music", "Rock"))
        assertEquals(listOf("Queen"), rock.map { it.title })
        assertEquals(2, rock.single().songCount)
    }

    @Test
    fun folderGroupsAtDepthUnifiesDepthButKeepsSameNamePathsSeparate() {
        val songs = listOf(
            song("music-rock", "Music/Rock/Queen"),
            song("download-rock", "Download/Rock/Live"),
            song("jazz", "Music/Jazz/Miles"),
        )

        val secondLayer = LibraryBrowse.folderGroupsAtDepth(songs, depth = 1)

        assertEquals(
            listOf("Jazz:Music", "Rock:Download", "Rock:Music"),
            secondLayer.map { "${it.title}:${it.pathSegments.dropLast(1).joinToString("/")}" },
        )
    }

    @Test
    fun musicFolderGroupsIncludeOnlyDirectoriesWithDirectSongs() {
        val songs = listOf(
            song("rock-direct", "Music/Rock"),
            song("queen-1", "Music/Rock/Queen"),
            song("queen-2", "Music/Rock/Queen"),
            song("live", "Downloads/Rock"),
            song("missing-path", "", filePath = "missing-path.flac"),
        )

        val groups = LibraryBrowse.musicFolderGroups(songs)

        assertEquals(
            listOf(
                "Music/Rock/Queen:2",
                "Downloads/Rock:1",
                "Music/Rock:1",
            ),
            groups.map { "${it.pathSegments.joinToString("/")}:${it.songCount}" },
        )
        assertEquals(
            listOf("Downloads", "Music"),
            groups.filter { it.title == "Rock" }.map { it.pathSegments.dropLast(1).joinToString("/") },
        )
        assertEquals(false, groups.any { it.pathSegments == listOf("Music") })
    }

    @Test
    fun musicFolderGroupsRecoverExactDirectoryFromLegacyFilePath() {
        val songs = listOf(
            song(
                id = "queen",
                folderPath = "Music",
                filePath = "/storage/emulated/0/Music/Rock/Queen/queen.flac",
            ),
        )

        val group = LibraryBrowse.musicFolderGroups(songs).single()

        assertEquals(listOf("Music", "Rock", "Queen"), group.pathSegments)
        assertEquals("1 track", group.subtitle)
    }

    @Test
    fun songsForFolderIncludesDescendants() {
        val songs = listOf(
            song("rock-direct", "Music/Rock"),
            song("queen-1", "Music/Rock/Queen"),
            song("queen-2", "Music/Rock/Queen"),
            song("miles", "Music/Jazz/Miles Davis"),
        )

        assertEquals(
            listOf("rock-direct", "queen-1", "queen-2"),
            LibraryBrowse.songsForFolder(songs, listOf("Music", "Rock")).map { it.id },
        )
        assertEquals(
            listOf("rock-direct"),
            LibraryBrowse.songsInFolder(songs, listOf("Music", "Rock")).map { it.id },
        )
    }

    @Test
    fun folderBrowseKeepsCaseDistinctPathsSeparateWhenScannerDoesNotReconcileThem() {
        val songs = listOf(
            song("upper", "QQmusic/song"),
            song("lower", "qqmusic/song"),
        )

        assertEquals(
            setOf("QQmusic:1", "qqmusic:1"),
            LibraryBrowse.folderGroups(songs, emptyList())
                .map { "${it.title}:${it.songCount}" }
                .toSet(),
        )
        assertEquals(
            setOf("QQmusic/song:1", "qqmusic/song:1"),
            LibraryBrowse.musicFolderGroups(songs)
                .map { "${it.pathSegments.joinToString("/")}:${it.songCount}" }
                .toSet(),
        )
    }

    @Test
    fun folderBrowseUsesFilePathToRecoverOldMediaStoreFolderPaths() {
        val songs = listOf(
            song(
                id = "queen",
                folderPath = "Music",
                filePath = "Music/Rock/Queen/queen.flac",
            ),
            song(
                id = "absolute",
                folderPath = "Music",
                filePath = "/storage/emulated/0/Music/Jazz/Miles/miles.flac",
            ),
        )

        assertEquals(
            listOf("Music"),
            LibraryBrowse.folderGroups(songs, emptyList()).map { it.title },
        )
        assertEquals(
            listOf("Jazz", "Rock"),
            LibraryBrowse.folderGroups(songs, listOf("Music")).map { it.title },
        )
        assertEquals(
            listOf("queen"),
            LibraryBrowse.songsForFolder(songs, listOf("Music", "Rock")).map { it.id },
        )
    }

    private fun song(
        id: String,
        folderPath: String,
        filePath: String = "$folderPath/$id.flac",
    ): Song = SongFixtures.song(id = id).copy(
        folderPath = folderPath,
        filePath = filePath,
    )
}
