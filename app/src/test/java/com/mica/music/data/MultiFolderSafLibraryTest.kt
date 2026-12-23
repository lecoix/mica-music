package com.mica.music.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mica.music.R
import com.mica.music.data.library.LibraryUserExclusion
import com.mica.music.data.library.SourceIdentityKey
import com.mica.music.data.local.CachedLibrary
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.local.LibrarySyncResult
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.preferences.LibraryScanSettings
import com.mica.music.data.preferences.MicaSettingsStore
import com.mica.music.data.preferences.PreferencesTestFixtures
import com.mica.music.data.scanner.DiscoveryCompleteness
import com.mica.music.data.scanner.DiscoveryPartitionStatus
import com.mica.music.data.scanner.DiscoveryPartitions
import com.mica.music.data.scanner.DiscoveryReport
import com.mica.music.data.scanner.FolderScanner
import com.mica.music.data.scanner.ScanOptions
import com.mica.music.data.scanner.ScanResult
import org.robolectric.shadows.ShadowContentResolver
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MultiFolderSafLibraryTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferencesTestFixtures.clearMicaSettings(context)
    }

    @Test
    fun folderSetDeduplicatesAndHandlesParentChildOverlap() {
        val music = LibraryFolderEntry(URI_MUSIC, "Music")
        val jazz = LibraryFolderEntry(URI_MUSIC_JAZZ, "Jazz")
        val download = LibraryFolderEntry(URI_DOWNLOAD, "Download")

        val addedSecond = LibraryFolderSet.add(listOf(music), download)
        assertEquals(LibraryFolderAddOutcome.ADDED, addedSecond.outcome)
        assertEquals(listOf(music, download), addedSecond.folders)

        val duplicate = LibraryFolderSet.add(addedSecond.folders, music)
        assertEquals(LibraryFolderAddOutcome.ALREADY_PRESENT, duplicate.outcome)
        assertEquals(listOf(music, download), duplicate.folders)

        val coveredChild = LibraryFolderSet.add(addedSecond.folders, jazz)
        assertEquals(LibraryFolderAddOutcome.COVERED_BY_EXISTING, coveredChild.outcome)
        assertEquals("Music", coveredChild.coveringParentLabel)
        assertEquals(listOf(music, download), coveredChild.folders)

        val replacedByParent = LibraryFolderSet.add(listOf(jazz, download), music)
        assertEquals(LibraryFolderAddOutcome.REPLACED_SUBFOLDERS, replacedByParent.outcome)
        assertEquals(listOf(download, music), replacedByParent.folders)
    }

    @Test
    fun folderSetFormatsLabelsAndDisambiguatesDuplicateRootNames() {
        assertNull(LibraryFolderSet.formatLabel(emptyList()))
        assertEquals("Music", LibraryFolderSet.formatLabel(listOf(LibraryFolderEntry(URI_MUSIC, "Music"))))
        assertEquals(
            "Music, Download",
            LibraryFolderSet.formatLabel(
                listOf(
                    LibraryFolderEntry(URI_MUSIC, "Music"),
                    LibraryFolderEntry(URI_DOWNLOAD, "Download"),
                ),
            ),
        )
        assertEquals(
            "Music, Download (3 folders total)",
            LibraryFolderSet.formatLabel(
                listOf(
                    LibraryFolderEntry(URI_MUSIC, "Music"),
                    LibraryFolderEntry(URI_DOWNLOAD, "Download"),
                    LibraryFolderEntry(URI_NETEASE, "Netease"),
                ),
            ),
        )
        assertEquals(listOf(""), LibraryFolderSet.disambiguateRootLabels(listOf("Music")))
        assertEquals(
            listOf("Music", "Download", "Music (2)"),
            LibraryFolderSet.disambiguateRootLabels(listOf("Music", "Download", "Music")),
        )
    }

    @Test
    fun rootPrefixesDisambiguateDuplicateNamesIndependentlyOfInputOrder() {
        val providerA = "content://com.example.provider.a/tree/root-1"
        val providerZ = "content://com.example.provider.z/tree/root-2"

        val manualOrder = LibraryFolderSet.disambiguateRootLabelsByKey(
            listOf(providerZ to "Music", providerA to "Music"),
        )
        val autoOrder = LibraryFolderSet.disambiguateRootLabelsByKey(
            listOf(providerA to "Music", providerZ to "Music"),
        )

        assertEquals(listOf("Music (2)", "Music"), manualOrder)
        assertEquals(listOf("Music", "Music (2)"), autoOrder)
        assertEquals(
            mapOf(providerZ to manualOrder[0], providerA to manualOrder[1]),
            mapOf(providerA to autoOrder[0], providerZ to autoOrder[1]),
        )
    }

    @Test
    fun excludedDirectoriesMigrateAcrossSingleMultiAndDisambiguatedTransitions() {
        val singleToMulti = LibraryFolderSet.migrateExcludedDirectoriesWithPrefixes(
            excludedDirectories = listOf("Private", "Voice/Temp", "Download/Noise"),
            previousTreeUris = listOf(URI_MUSIC),
            previousPrefixes = listOf(""),
            nextTreeUris = listOf(URI_MUSIC, URI_DOWNLOAD),
            nextPrefixes = listOf("Music", "Download"),
        )
        assertEquals(
            listOf("Music/Private", "Music/Voice/Temp", "Download/Noise"),
            singleToMulti,
        )

        val multiToSingle = LibraryFolderSet.migrateExcludedDirectoriesWithPrefixes(
            excludedDirectories = singleToMulti,
            previousTreeUris = listOf(URI_MUSIC, URI_DOWNLOAD),
            previousPrefixes = listOf("Music", "Download"),
            nextTreeUris = listOf(URI_MUSIC),
            nextPrefixes = listOf(""),
        )
        assertEquals(
            listOf("Private", "Voice/Temp", "Download/Noise"),
            multiToSingle,
        )

        val providerA = "content://com.example.provider.a/tree/root-1"
        val providerB = "content://com.example.provider.b/tree/root-2"
        val providerC = "content://com.example.provider.c/tree/root-3"
        val disambiguationShift = LibraryFolderSet.migrateExcludedDirectoriesWithPrefixes(
            excludedDirectories = listOf("Music (2)/Private", "Other/Keep"),
            previousTreeUris = listOf(providerA, providerB, providerC),
            previousPrefixes = listOf("Music", "Music (2)", "Other"),
            nextTreeUris = listOf(providerB, providerC),
            nextPrefixes = listOf("Music", "Other"),
        )
        assertEquals(listOf("Music/Private", "Other/Keep"), disambiguationShift)
    }

    @Test
    fun userExclusionSurvivesSingleToMultiAndMultiToSingleFolderTransitions() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val songA1 = SongFixtures.song("doc_a1")
        val songA2 = SongFixtures.song("doc_a2")
        val songB1 = SongFixtures.song("doc_b1")
        val scanner = MultiTreeTestScanner(
            songsByTree = mapOf(
                URI_MUSIC to listOf(songA1, songA2),
                URI_DOWNLOAD to listOf(songB1),
            ),
        )
        val store = InMemoryLibraryStore()
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = store,
            scanEnvironment = MultiTreeScanEnvironment(mutableSetOf(URI_MUSIC, URI_DOWNLOAD)),
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            ownsCoverColorPersistenceSink = false,
        )

        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
        library.scanLibraryFolder()
        assertEquals(listOf("doc_a1", "doc_a2"), library.songs.map(Song::id))

        assertTrue(library.removeSongFromLibrary(songA1, persistExclusion = true))
        assertEquals(listOf("doc_a2"), library.songs.map(Song::id))

        // Expanding Music -> Music + Download must keep doc_a1 excluded.
        library.setLibraryFolders(
            listOf(
                LibraryFolderEntry(URI_MUSIC, "Music"),
                LibraryFolderEntry(URI_DOWNLOAD, "Download"),
            ),
        )
        library.scanLibraryFolder()
        assertEquals(listOf("doc_a2", "doc_b1"), library.songs.map(Song::id))

        // Removing doc_a2 while in multi-folder mode and shrinking back to single Music must keep both excluded.
        assertTrue(library.removeSongFromLibrary(songA2, persistExclusion = true))
        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
        library.scanLibraryFolder()
        assertEquals(emptyList<String>(), library.songs.map(Song::id))

        library.release()
    }

    @Test
    fun excludedDirectoriesMigrateOnlyOnCommitAndStaleScanCannotCorruptThem() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val songA = SongFixtures.song("doc_a")
        val songB = SongFixtures.song("doc_b")
        val readable = mutableSetOf(URI_MUSIC, URI_DOWNLOAD)
        val observedExcludedByScan = mutableListOf<List<String>?>()
        val oldScanStarted = CompletableDeferred<Unit>()
        val releaseOldScan = CompletableDeferred<Unit>()
        var blockNextSingleScan = false

        val scanner = MultiTreeTestScanner(
            songsByTree = mapOf(
                URI_MUSIC to listOf(songA),
                URI_DOWNLOAD to listOf(songB),
            ),
            onScanTreesWithExcluded = { uris, excludedOverride ->
                observedExcludedByScan += excludedOverride
                if (uris.size == 1 && blockNextSingleScan) {
                    blockNextSingleScan = false
                    oldScanStarted.complete(Unit)
                    releaseOldScan.await()
                }
                val songs = uris.flatMap { uri ->
                    when (uri.toString()) {
                        URI_MUSIC -> listOf(songA)
                        URI_DOWNLOAD -> listOf(songB)
                        else -> emptyList()
                    }
                }
                ScanResult(
                    songs = songs,
                    totalSizeMb = songs.size,
                    discoveryReport = completeSafReport(),
                )
            },
        )
        val store = InMemoryLibraryStore()
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = store,
            scanEnvironment = MultiTreeScanEnvironment(readable),
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            ownsCoverColorPersistenceSink = false,
        )

        LibraryScanSettings.setExcludedScanDirectories(context, listOf("Private"))
        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
        library.scanLibraryFolder()
        assertEquals(listOf("Private"), LibraryScanSettings.excludedScanDirectories(context))

        // Unreadable second folder fails closed and leaves excluded directories untouched.
        library.setLibraryFolders(
            listOf(
                LibraryFolderEntry(URI_MUSIC, "Music"),
                LibraryFolderEntry(URI_NETEASE, "Netease"),
            ),
        )
        library.scanLibraryFolder()
        assertEquals(listOf("Private"), LibraryScanSettings.excludedScanDirectories(context))

        // Interleave a stale single-folder scan with a newer multi-folder commit.
        blockNextSingleScan = true
        val staleJob = async(dispatcher) { library.scanLibraryFolder() }
        runCurrent()
        oldScanStarted.await()

        library.setLibraryFolders(
            listOf(
                LibraryFolderEntry(URI_MUSIC, "Music"),
                LibraryFolderEntry(URI_DOWNLOAD, "Download"),
            ),
        )
        library.launchScanLibraryFolder()
        releaseOldScan.complete(Unit)
        staleJob.await()
        runCurrent()

        assertEquals(listOf("Music/Private"), observedExcludedByScan.last())
        assertEquals(listOf("Music/Private"), LibraryScanSettings.excludedScanDirectories(context))
        assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))

        // Shrinking back to single Music strips the "Music/" prefix cleanly.
        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
        library.scanLibraryFolder()
        assertEquals(listOf("Private"), observedExcludedByScan.last())
        assertEquals(listOf("Private"), LibraryScanSettings.excludedScanDirectories(context))

        library.release()
    }

    @Test
    fun settingsMigratesLegacySingleFolderAndPersistsMultipleFolders() {
        MicaSettingsStore.prefs(context).edit()
            .putString("library_tree_uri", URI_MUSIC)
            .putString("library_folder_label", "Music")
            .commit()

        assertEquals(
            listOf(LibraryFolderEntry(URI_MUSIC, "Music")),
            LibraryScanSettings.libraryFolders(context),
        )

        val multi = listOf(
            LibraryFolderEntry(URI_MUSIC, "Music"),
            LibraryFolderEntry(URI_DOWNLOAD, "Download"),
        )
        LibraryScanSettings.setLibraryFolders(context, multi)

        assertEquals(multi, LibraryScanSettings.libraryFolders(context))
        assertEquals(
            context.getString(R.string.folder_summary_two, "Music", "Download"),
            LibraryScanSettings.libraryFolderLabel(context),
        )
        assertEquals(Uri.parse(URI_MUSIC), LibraryScanSettings.libraryTreeUri(context))
    }

    @Test
    fun sourceIdentityPreservesSingleFolderKeyAndCanonicalizesMultiFolderOrder() {
        val single = SourceIdentityKey.folders(listOf(URI_MUSIC))
        assertEquals(SourceIdentityKey.folder(URI_MUSIC), single)
        assertEquals(listOf(URI_MUSIC), single?.folderTreeUris())

        val multiAB = SourceIdentityKey.folders(listOf(URI_MUSIC, URI_DOWNLOAD))
        val multiBA = SourceIdentityKey.folders(listOf(URI_DOWNLOAD, URI_MUSIC))
        assertNotNull(multiAB)
        assertEquals(multiAB, multiBA)
        assertEquals(listOf(URI_DOWNLOAD, URI_MUSIC).sorted(), multiAB?.folderTreeUris())
    }

    @Test
    fun multiFolderScanMergesSongsAndFailsClosedWhenAnyFolderIsUnreadable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val songA = SongFixtures.song("doc_a")
        val songB = SongFixtures.song("doc_b")
        val readable = mutableSetOf(URI_MUSIC, URI_DOWNLOAD)
        val scanner = MultiTreeTestScanner(
            songsByTree = mapOf(
                URI_MUSIC to listOf(songA),
                URI_DOWNLOAD to listOf(songB),
            ),
        )
        val store = InMemoryLibraryStore()
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = store,
            scanEnvironment = MultiTreeScanEnvironment(readable),
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            ownsCoverColorPersistenceSink = false,
        )

        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
        library.scanLibraryFolder()
        assertEquals(listOf("doc_a"), library.songs.map(Song::id))
        assertEquals("Music", library.libraryFolderLabel)

        // Add second folder and scan both.
        library.setLibraryFolders(
            listOf(
                LibraryFolderEntry(URI_MUSIC, "Music"),
                LibraryFolderEntry(URI_DOWNLOAD, "Download"),
            ),
        )
        library.scanLibraryFolder()
        assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))
        assertEquals(
            context.getString(R.string.folder_summary_two, "Music", "Download"),
            library.libraryFolderLabel,
        )
        assertEquals(2, library.libraryFolders.size)

        // Pending addition with an unreadable folder must fail closed and keep committed [Music, Download].
        library.setLibraryFolders(
            listOf(
                LibraryFolderEntry(URI_MUSIC, "Music"),
                LibraryFolderEntry(URI_DOWNLOAD, "Download"),
                LibraryFolderEntry(URI_NETEASE, "Netease"),
            ),
        )
        library.scanLibraryFolder()
        assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))
        assertEquals(2, library.libraryFolders.size)
        assertEquals(
            context.getString(R.string.folder_summary_two, "Music", "Download"),
            library.scanLibraryFolderLabel,
        )
        assertTrue(library.lastScanError.orEmpty().contains("Netease"))

        library.release()
    }

    @Test
    fun staleSingleFolderScanCannotOverwriteNewerCommittedMultiFolderScan() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val songOld = SongFixtures.song("doc_old")
        val songNewA = SongFixtures.song("doc_new_a")
        val songNewB = SongFixtures.song("doc_new_b")
        val oldScanStarted = CompletableDeferred<Unit>()
        val releaseOldScan = CompletableDeferred<Unit>()
        val scanner = MultiTreeTestScanner(
            songsByTree = mapOf(
                URI_MUSIC to listOf(songOld),
                URI_DOWNLOAD to listOf(songNewB),
            ),
            onScanTrees = { uris ->
                if (uris.size == 1) {
                    oldScanStarted.complete(Unit)
                    releaseOldScan.await()
                    ScanResult(
                        songs = listOf(songOld),
                        totalSizeMb = 1,
                        discoveryReport = completeSafReport(),
                    )
                } else {
                    ScanResult(
                        songs = listOf(songNewA, songNewB),
                        totalSizeMb = 2,
                        discoveryReport = completeSafReport(),
                    )
                }
            },
        )
        val store = InMemoryLibraryStore()
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = store,
            scanEnvironment = MultiTreeScanEnvironment(mutableSetOf(URI_MUSIC, URI_DOWNLOAD)),
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            ownsCoverColorPersistenceSink = false,
        )

        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
        val staleJob = async(dispatcher) { library.scanLibraryFolder() }
        runCurrent()
        oldScanStarted.await()

        // Newer multi-folder selection supersedes stale scan via launchScanLibraryFolder.
        library.setLibraryFolders(
            listOf(
                LibraryFolderEntry(URI_MUSIC, "Music"),
                LibraryFolderEntry(URI_DOWNLOAD, "Download"),
            ),
        )
        library.launchScanLibraryFolder()
        releaseOldScan.complete(Unit)
        staleJob.await()
        runCurrent()

        assertEquals(listOf("doc_new_a", "doc_new_b"), library.songs.map(Song::id))
        assertEquals(listOf("doc_new_a", "doc_new_b"), store.persistedSongs.map(Song::id))
        assertEquals(2, library.libraryFolders.size)
        assertEquals(
            context.getString(R.string.folder_summary_two, "Music", "Download"),
            library.libraryFolderLabel,
        )

        library.release()
    }

    @Test
    fun deviceManualRescanWithNoChangesShowsFolderScanHint() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val existing = SongFixtures.song("ms_1")
        val scanner = MultiTreeTestScanner(deviceSongs = listOf(existing))
        val store = InMemoryLibraryStore()
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = store,
            scanEnvironment = MultiTreeScanEnvironment(mutableSetOf()),
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            ownsCoverColorPersistenceSink = false,
        )

        // First scan populates the library.
        library.scanDeviceWide()
        assertEquals(listOf("ms_1"), library.songs.map(Song::id))
        library.clearScanSyncSummary()

        // Second manual DEVICE rescan finds 0 changes -> surfaces folder-scan hint.
        library.scanDeviceWide()
        val summary = library.lastScanSyncSummary.orEmpty()
        assertEquals(context.getString(R.string.scan_summary_no_new_device_tracks), summary)
        assertFalse(library.hasLibraryFolder())

        library.release()
    }

    @Test
    fun reusedCachedSongUpdatesLocationWhenFolderPrefixChanges() {
        val multiFolderSong = SongFixtures.song("doc_1").copy(
            folderPath = "Music/Albums",
            filePath = "Music/Albums/track.flac",
            fileName = "track.flac",
        )
        val singleFolderDraft = com.mica.music.data.scanner.TrackDraft(
            mediaStoreId = 0L,
            title = "Track",
            artist = "Artist",
            album = "Album",
            albumId = 0L,
            durationSec = 180,
            mimeType = "audio/flac",
            displayName = "track.flac",
            sizeBytes = multiFolderSong.sizeBytes,
            bitrateBpsFromStore = 0,
            mediaUri = multiFolderSong.mediaUri,
            coverColorArgb = multiFolderSong.coverColorArgb,
            folderPath = "Albums",
            filePath = "Albums/track.flac",
            dateModifiedMs = multiFolderSong.dateModifiedMs,
        )

        val updated = with(com.mica.music.data.scanner.FolderScanner) {
            multiFolderSong.withDraftLocation(singleFolderDraft)
        }
        assertEquals("Albums", updated.folderPath)
        assertEquals("Albums/track.flac", updated.filePath)
        assertEquals("track.flac", updated.fileName)
        assertEquals(multiFolderSong.title, updated.title)
    }

    @Test
    fun incompleteSafFullScanPreservesRoomCatalogAndDiscardsStagedLyrics() = runTest {
        SharedLyricsMemoryCache.clear()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val db = Room.inMemoryDatabaseBuilder(context, MicaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = LibraryRepository(db)
            val store = RoomLibraryStore(repo)
            val oldLyrics = SongFixtures.song("old-lyrics").lyricsDocument
            val partialLyrics = SongFixtures.song("partial-lyrics").lyricsDocument
            val songA = SongFixtures.song("doc_a").copy(
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            val songB = SongFixtures.song("doc_b").copy(
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            var scanStage = 0
            val scanner = object : LibraryScanner {
                override suspend fun scanDevice(
                    cachedSongs: List<Song>,
                    onProgress: (Int, Int) -> Unit,
                    forceRefreshLyrics: Boolean,
                    forceRefreshArtwork: Boolean,
                    onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
                ): ScanResult = ScanResult(
                    songs = emptyList(),
                    totalSizeMb = 0,
                    discoveryReport = completeDeviceReport(),
                )

                override suspend fun scanFolder(
                    treeUri: Uri,
                    cachedSongs: List<Song>,
                    onProgress: (Int, Int) -> Unit,
                    forceRefreshLyrics: Boolean,
                    forceRefreshArtwork: Boolean,
                    onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
                ): ScanResult = when (scanStage) {
                    0 -> {
                        onLyricsBatch?.invoke(
                            LyricsScanBatch(
                                completed = listOf(
                                    ScannedSongLyrics(
                                        songId = songA.id,
                                        revision = songA.lyricsCacheRevision,
                                        slots = LyricsSlots(embedded = oldLyrics),
                                    ),
                                ),
                                readFailedCount = 0,
                            ),
                        )
                        ScanResult(
                            songs = listOf(songA, songB),
                            totalSizeMb = 2,
                            discoveryReport = completeSafReport(),
                        )
                    }
                    1 -> {
                        // Active-source incomplete discovery: must fail closed without deleting songB.
                        ScanResult(
                            songs = listOf(songA),
                            totalSizeMb = 1,
                            discoveryReport = DiscoveryReport.of(
                                DiscoveryPartitionStatus(
                                    partitionKey = DiscoveryPartitions.SAF_TREE,
                                    completeness = DiscoveryCompleteness.PARTIAL,
                                    detail = "DocumentsContract query failed",
                                ),
                            ),
                        )
                    }
                    else -> {
                        // Pending-source switch incomplete discovery after staging a lyrics batch:
                        // staged lyrics must be discarded and active Room lyrics preserved.
                        onLyricsBatch?.invoke(
                            LyricsScanBatch(
                                completed = listOf(
                                    ScannedSongLyrics(
                                        songId = songA.id,
                                        revision = songA.lyricsCacheRevision,
                                        slots = LyricsSlots(embedded = partialLyrics),
                                    ),
                                ),
                                readFailedCount = 1,
                            ),
                        )
                        ScanResult(
                            songs = listOf(songA),
                            totalSizeMb = 1,
                            discoveryReport = DiscoveryReport.of(
                                DiscoveryPartitionStatus(
                                    partitionKey = DiscoveryPartitions.SAF_TREE,
                                    completeness = DiscoveryCompleteness.PARTIAL,
                                    detail = "pending tree incomplete",
                                ),
                            ),
                        )
                    }
                }
            }
            val library = MusicLibrary(
                context = context,
                libraryScanner = scanner,
                libraryStore = store,
                scanEnvironment = MultiTreeScanEnvironment(setOf(URI_MUSIC, URI_DOWNLOAD)),
                ioDispatcher = dispatcher,
                mainDispatcher = dispatcher,
                ownsCoverColorPersistenceSink = false,
            )

            library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
            library.scanLibraryFolder()
            assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))
            assertEquals(oldLyrics, store.loadLyrics(songA.id, songA.lyricsCacheRevision))

            // Active-source scan returns only songA with PARTIAL discovery.
            scanStage = 1
            library.scanLibraryFolder()
            assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))
            assertEquals(listOf("doc_a", "doc_b"), repo.loadCached()?.songs?.map(Song::id))
            assertEquals(oldLyrics, store.loadLyrics(songA.id, songA.lyricsCacheRevision))
            assertNotNull(library.lastScanError)
            assertTrue(library.lastScanError!!.contains(context.getString(R.string.scan_error_folder_incomplete)))

            // Pending-source switch stages lyrics then returns PARTIAL discovery.
            scanStage = 2
            library.setLibraryFolders(listOf(LibraryFolderEntry(URI_DOWNLOAD, "Download")))
            library.scanLibraryFolder()
            assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))
            assertEquals(listOf("doc_a", "doc_b"), repo.loadCached()?.songs?.map(Song::id))
            assertEquals(oldLyrics, store.loadLyrics(songA.id, songA.lyricsCacheRevision))
            assertEquals(listOf(URI_MUSIC), library.libraryFolders.map(LibraryFolderEntry::treeUri))
            library.release()
        } finally {
            db.close()
        }
    }

    @Test
    fun unavailablePendingFolderSwitchPreservesActiveFolderAndCatalog() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val songA = SongFixtures.song("doc_a")
        val scanner = MultiTreeTestScanner(
            songsByTree = mapOf(URI_MUSIC to listOf(songA)),
            onScanTrees = { uris ->
                if (uris.singleOrNull()?.toString() == URI_DOWNLOAD) {
                    ScanResult(
                        songs = emptyList(),
                        totalSizeMb = 0,
                        discoveryReport = DiscoveryReport.of(
                            DiscoveryPartitionStatus(
                                partitionKey = DiscoveryPartitions.SAF_TREE,
                                completeness = DiscoveryCompleteness.UNAVAILABLE,
                                detail = "SAF root is not a directory",
                            ),
                        ),
                    )
                } else {
                    ScanResult(
                        songs = listOf(songA),
                        totalSizeMb = 1,
                        discoveryReport = completeSafReport(),
                    )
                }
            },
        )
        val store = InMemoryLibraryStore()
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = store,
            scanEnvironment = MultiTreeScanEnvironment(setOf(URI_MUSIC, URI_DOWNLOAD)),
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
            ownsCoverColorPersistenceSink = false,
        )

        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_MUSIC, "Music")))
        library.scanLibraryFolder()
        assertEquals(listOf("doc_a"), library.songs.map(Song::id))

        // Attempt to switch to URI_DOWNLOAD which reports UNAVAILABLE during discovery.
        library.setLibraryFolders(listOf(LibraryFolderEntry(URI_DOWNLOAD, "Download")))
        library.scanLibraryFolder()

        assertEquals(listOf("doc_a"), library.songs.map(Song::id))
        assertEquals(listOf("doc_a"), store.persistedSongs.map(Song::id))
        assertEquals(listOf(URI_MUSIC), library.libraryFolders.map(LibraryFolderEntry::treeUri))
        assertNotNull(library.lastScanError)
        library.release()
    }

    @Test
    fun safCursorWithExtraLoadingPreservesRoomCatalogOldLyricsAndMemorySongs() = runTest {
        SharedLyricsMemoryCache.clear()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val authority = "com.mica.music.test.loading.saf"
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, "root")
        val treeUriString = treeUri.toString()

        val loadingProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor {
                return if (uri.toString().contains("/children")) {
                    MatrixCursor(
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                            DocumentsContract.Document.COLUMN_SIZE,
                            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                        ),
                    ).apply {
                        addRow(arrayOf("doc_a", "a.flac", "audio/flac", 4096L, 2_000L))
                        extras = Bundle().apply {
                            putBoolean(DocumentsContract.EXTRA_LOADING, true)
                        }
                    }
                } else {
                    val cols = projection?.takeIf { it.isNotEmpty() } ?: arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                    )
                    val values = Array<Any?>(cols.size) { index ->
                        when (cols[index]) {
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID -> "root"
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME -> "Music"
                            DocumentsContract.Document.COLUMN_MIME_TYPE ->
                                DocumentsContract.Document.MIME_TYPE_DIR
                            DocumentsContract.Document.COLUMN_FLAGS -> 0
                            else -> null
                        }
                    }
                    MatrixCursor(cols).apply { addRow(values) }
                }
            }

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int = 0
        }
        loadingProvider.attachInfo(context, null)
        ShadowContentResolver.registerProviderInternal(authority, loadingProvider)

        val db = Room.inMemoryDatabaseBuilder(context, MicaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = LibraryRepository(db)
            val store = RoomLibraryStore(repo)
            val oldLyrics = SongFixtures.song("persisted-old-lyrics").lyricsDocument
            val songA = SongFixtures.song("doc_a").copy(
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            val songB = SongFixtures.song("doc_b").copy(
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )

            var useRealLoadingFolderScanner = false
            var observedDiscoveryReport: DiscoveryReport? = null
            val scanner = object : LibraryScanner {
                override suspend fun scanDevice(
                    cachedSongs: List<Song>,
                    onProgress: (Int, Int) -> Unit,
                    forceRefreshLyrics: Boolean,
                    forceRefreshArtwork: Boolean,
                    onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
                ): ScanResult = ScanResult(
                    songs = emptyList(),
                    totalSizeMb = 0,
                    discoveryReport = completeDeviceReport(),
                )

                override suspend fun scanFolder(
                    treeUri: Uri,
                    cachedSongs: List<Song>,
                    onProgress: (Int, Int) -> Unit,
                    forceRefreshLyrics: Boolean,
                    forceRefreshArtwork: Boolean,
                    onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
                ): ScanResult = if (!useRealLoadingFolderScanner) {
                    onLyricsBatch?.invoke(
                        LyricsScanBatch(
                            completed = listOf(
                                ScannedSongLyrics(
                                    songId = songA.id,
                                    revision = songA.lyricsCacheRevision,
                                    slots = LyricsSlots(embedded = oldLyrics),
                                ),
                            ),
                            readFailedCount = 0,
                        ),
                    )
                    ScanResult(
                        songs = listOf(songA, songB),
                        totalSizeMb = 2,
                        discoveryReport = completeSafReport(),
                    )
                } else {
                    FolderScanner.scan(
                        context = context,
                        treeUri = treeUri,
                        options = ScanOptions(deepMetadataProbe = false),
                        cachedSongs = cachedSongs,
                        onProgress = onProgress,
                        onLyricsBatch = onLyricsBatch,
                    ).also { observedDiscoveryReport = it.discoveryReport }
                }
            }

            val library = MusicLibrary(
                context = context,
                libraryScanner = scanner,
                libraryStore = store,
                scanEnvironment = MultiTreeScanEnvironment(setOf(treeUriString)),
                ioDispatcher = dispatcher,
                mainDispatcher = dispatcher,
                ownsCoverColorPersistenceSink = false,
            )

            library.setLibraryFolders(listOf(LibraryFolderEntry(treeUriString, "Music")))
            library.scanLibraryFolder()
            assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))
            assertEquals(oldLyrics, store.loadLyrics(songA.id, songA.lyricsCacheRevision))

            // Now scan via real FolderScanner.scan against the EXTRA_LOADING=true Cursor.
            useRealLoadingFolderScanner = true
            library.scanLibraryFolder()

            assertEquals(DiscoveryCompleteness.PARTIAL, observedDiscoveryReport?.aggregate)
            assertTrue(
                observedDiscoveryReport?.partitions?.get(DiscoveryPartitions.SAF_TREE)
                    ?.detail.orEmpty().contains("EXTRA_LOADING"),
            )
            assertEquals(listOf("doc_a", "doc_b"), library.songs.map(Song::id))
            assertEquals(listOf("doc_a", "doc_b"), repo.loadCached()?.songs?.map(Song::id))
            assertEquals(oldLyrics, store.loadLyrics(songA.id, songA.lyricsCacheRevision))
            assertNotNull(library.lastScanError)
            assertTrue(library.lastScanError!!.contains(context.getString(R.string.scan_error_folder_incomplete)))
            library.release()
        } finally {
            db.close()
        }
    }

    @Test
    fun safTargetedRefreshWithExtraLoadingSubdirectoryPreservesExistingExternalLrcInRoom() = runTest {
        SharedLyricsMemoryCache.clear()
        val authority = "com.mica.music.test.targeted.loading.saf"
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, "root")

        val partialSubdirProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor {
                val uriText = uri.toString()
                return when {
                    uriText.contains("root/children") -> MatrixCursor(
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                            DocumentsContract.Document.COLUMN_SIZE,
                            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                        ),
                    ).apply {
                        addRow(arrayOf("doc_a", "a.flac", "audio/flac", 4096L, 2_000L))
                        addRow(arrayOf("sub_dir", "Sub", DocumentsContract.Document.MIME_TYPE_DIR, 0L, 2_000L))
                    }
                    uriText.contains("sub_dir/children") -> MatrixCursor(
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                            DocumentsContract.Document.COLUMN_SIZE,
                            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                        ),
                    ).apply {
                        extras = Bundle().apply {
                            putBoolean(DocumentsContract.EXTRA_LOADING, true)
                        }
                    }
                    else -> {
                        val cols = projection?.takeIf { it.isNotEmpty() } ?: arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                        )
                        val values = Array<Any?>(cols.size) { index ->
                            when (cols[index]) {
                                DocumentsContract.Document.COLUMN_DOCUMENT_ID -> "root"
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME -> "Music"
                                DocumentsContract.Document.COLUMN_MIME_TYPE ->
                                    DocumentsContract.Document.MIME_TYPE_DIR
                                else -> null
                            }
                        }
                        MatrixCursor(cols).apply { addRow(values) }
                    }
                }
            }

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int = 0
        }
        partialSubdirProvider.attachInfo(context, null)
        ShadowContentResolver.registerProviderInternal(authority, partialSubdirProvider)

        val db = Room.inMemoryDatabaseBuilder(context, MicaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = LibraryRepository(db)
            val store = RoomLibraryStore(repo)
            val externalLrc = SongFixtures.song("existing-external-lrc").lyricsDocument
            val songA = SongFixtures.song("doc_a").copy(
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            store.save(
                songs = listOf(songA),
                lastScanAtMs = 1_000L,
                lastScanSource = ScanSource.FOLDER,
                totalSizeMb = 1,
            )
            store.applyLyricsBatch(
                listOf(
                    ScannedSongLyrics(
                        songId = songA.id,
                        revision = songA.lyricsCacheRevision,
                        slots = LyricsSlots(externalLrc = externalLrc),
                    ),
                ),
            )
            assertEquals(externalLrc, store.loadLyrics(songA.id, songA.lyricsCacheRevision))

            var lyricsBatchCalls = 0
            val targetedResult = FolderScanner.scan(
                context = context,
                treeUri = treeUri,
                options = ScanOptions(
                    deepMetadataProbe = true,
                    forceRefreshLyrics = true,
                    forceRefreshSongIds = setOf(songA.id),
                ),
                cachedSongs = listOf(songA),
                onLyricsBatch = { batch ->
                    lyricsBatchCalls += 1
                    store.applyLyricsBatch(batch.completed)
                },
            )

            assertEquals(DiscoveryCompleteness.PARTIAL, targetedResult.discoveryReport.aggregate)
            assertTrue(targetedResult.songs.isEmpty())
            assertEquals(0, lyricsBatchCalls)
            assertEquals(externalLrc, store.loadLyrics(songA.id, songA.lyricsCacheRevision))
        } finally {
            db.close()
        }
    }

    private class MultiTreeTestScanner(
        private val songsByTree: Map<String, List<Song>> = emptyMap(),
        private val deviceSongs: List<Song> = emptyList(),
        private val onScanTrees: (suspend (List<Uri>) -> ScanResult)? = null,
        private val onScanTreesWithExcluded: (suspend (List<Uri>, List<String>?) -> ScanResult)? = null,
    ) : LibraryScanner {
        override suspend fun scanDevice(
            cachedSongs: List<Song>,
            onProgress: (Int, Int) -> Unit,
            forceRefreshLyrics: Boolean,
            forceRefreshArtwork: Boolean,
            onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
        ): ScanResult = ScanResult(
            songs = deviceSongs,
            totalSizeMb = deviceSongs.size,
            discoveryReport = completeDeviceReport(),
        )

        override suspend fun scanFolder(
            treeUri: Uri,
            cachedSongs: List<Song>,
            onProgress: (Int, Int) -> Unit,
            forceRefreshLyrics: Boolean,
            forceRefreshArtwork: Boolean,
            onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
        ): ScanResult {
            val songs = songsByTree[treeUri.toString()].orEmpty()
            return ScanResult(
                songs = songs,
                totalSizeMb = songs.size,
                discoveryReport = completeSafReport(),
            )
        }

        override suspend fun scanFolders(
            treeUris: List<Uri>,
            cachedSongs: List<Song>,
            onProgress: (Int, Int) -> Unit,
            forceRefreshLyrics: Boolean,
            forceRefreshArtwork: Boolean,
            onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
        ): ScanResult = onScanTrees?.invoke(treeUris)
            ?: super.scanFolders(
                treeUris = treeUris,
                cachedSongs = cachedSongs,
                onProgress = onProgress,
                forceRefreshLyrics = forceRefreshLyrics,
                forceRefreshArtwork = forceRefreshArtwork,
                onLyricsBatch = onLyricsBatch,
            )

        override suspend fun scanFoldersWithExcludedDirectories(
            treeUris: List<Uri>,
            cachedSongs: List<Song>,
            onProgress: (Int, Int) -> Unit,
            forceRefreshLyrics: Boolean,
            forceRefreshArtwork: Boolean,
            onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
            excludedDirectoriesOverride: List<String>?,
        ): ScanResult = onScanTreesWithExcluded?.invoke(treeUris, excludedDirectoriesOverride)
            ?: scanFolders(
                treeUris = treeUris,
                cachedSongs = cachedSongs,
                onProgress = onProgress,
                forceRefreshLyrics = forceRefreshLyrics,
                forceRefreshArtwork = forceRefreshArtwork,
                onLyricsBatch = onLyricsBatch,
            )
    }

    private class InMemoryLibraryStore : LibraryStore {
        var persistedSongs: List<Song> = emptyList()
        private val exclusions = mutableListOf<LibraryUserExclusion>()

        override suspend fun loadUserExclusions(
            sourceIdentity: SourceIdentityKey,
        ): List<LibraryUserExclusion> = exclusions.filter { existing ->
            sourceIdentity.sharesExclusionScopeWith(existing.sourceIdentity)
        }

        override suspend fun upsertUserExclusion(exclusion: LibraryUserExclusion) {
            exclusions.removeAll {
                it.sourceIdentity == exclusion.sourceIdentity &&
                    it.stableObjectKey == exclusion.stableObjectKey
            }
            exclusions += exclusion
        }

        override suspend fun loadCached(): CachedLibrary? = null

        override suspend fun save(
            songs: List<Song>,
            lastScanAtMs: Long,
            lastScanSource: ScanSource,
            totalSizeMb: Int,
            sortField: SongSortField?,
            sortDirection: SortDirection?,
            fastScrollSectionTargets: Map<String, Int>?,
        ): LibrarySyncResult = syncIncremental(
            songs,
            lastScanAtMs,
            lastScanSource,
            totalSizeMb,
            sortField,
            sortDirection,
            fastScrollSectionTargets,
        )

        override suspend fun syncIncremental(
            songs: List<Song>,
            lastScanAtMs: Long,
            lastScanSource: ScanSource,
            totalSizeMb: Int,
            sortField: SongSortField?,
            sortDirection: SortDirection?,
            fastScrollSectionTargets: Map<String, Int>?,
        ): LibrarySyncResult {
            val previousIds = persistedSongs.mapTo(hashSetOf(), Song::id)
            val nextIds = songs.mapTo(hashSetOf(), Song::id)
            val added = (nextIds - previousIds).size
            val removed = (previousIds - nextIds).size
            val unchanged = (nextIds intersect previousIds).size
            persistedSongs = songs
            return LibrarySyncResult(added = added, updated = 0, removed = removed, unchanged = unchanged)
        }

        override suspend fun updatePresentation(
            songIds: List<String>,
            sortField: SongSortField,
            sortDirection: SortDirection,
            fastScrollSectionTargets: Map<String, Int>?,
        ) = Unit

        override suspend fun clear() {
            persistedSongs = emptyList()
        }
    }

    private class MultiTreeScanEnvironment(
        private val readableUris: Set<String>,
    ) : ScanEnvironment {
        override fun hasAudioReadPermission(): Boolean = true
        override fun canReadTree(treeUri: Uri): Boolean = treeUri.toString() in readableUris
        override fun currentTimeMillis(): Long = 10_000L
        override fun playStats(songId: String): PlayStats = PlayStats(0, 0)
        override fun clearTransientCache() = Unit
        override fun pruneAlbumArtCache(songs: List<Song>) = Unit
        override fun persistLastScanSource(source: ScanSource) = Unit
        override fun lyricsParserVersion(): Int = CURRENT_LYRICS_PARSER_VERSION
        override fun persistLyricsParserVersion(version: Int) = Unit
    }

    private companion object {
        const val URI_MUSIC = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
        const val URI_MUSIC_JAZZ = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FJazz"
        const val URI_DOWNLOAD = "content://com.android.externalstorage.documents/tree/primary%3ADownload"
        const val URI_NETEASE = "content://com.android.externalstorage.documents/tree/primary%3ANetease"

        fun completeSafReport(): DiscoveryReport = DiscoveryReport.of(
            DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.SAF_TREE,
                completeness = DiscoveryCompleteness.COMPLETE,
            ),
        )

        fun completeDeviceReport(): DiscoveryReport = DiscoveryReport.of(
            DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.MEDIASTORE_AUDIO,
                completeness = DiscoveryCompleteness.COMPLETE,
            ),
            DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.MEDIASTORE_FILES_FALLBACK,
                completeness = DiscoveryCompleteness.COMPLETE,
            ),
            DiscoveryPartitionStatus(
                partitionKey = DiscoveryPartitions.MEDIASTORE_LYRICS_SIDECARS,
                completeness = DiscoveryCompleteness.COMPLETE,
            ),
        )
    }
}
