package com.mica.music.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.preferences.PreferencesTestFixtures
import com.mica.music.data.scanner.DiscoveryCompleteness
import com.mica.music.data.scanner.DiscoveryPartitionStatus
import com.mica.music.data.scanner.DiscoveryPartitions
import com.mica.music.data.scanner.DiscoveryReport
import com.mica.music.data.scanner.ScanResult
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LoudnessScanFencingTest {
    private lateinit var context: Context
    private lateinit var db: MicaDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferencesTestFixtures.clearMicaSettings(context)
        db = Room.inMemoryDatabaseBuilder(context, MicaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun staleDecodedLoudnessPausedBeforeCommitCannotOverwriteModifiedFileOrClearedLibrary() = runBlocking {
        val songA = SongFixtures.song(id = "song-a", title = "Alpha").copy(
            sizeBytes = 1_000L,
            dateModifiedMs = 100L,
        )
        val songB = SongFixtures.song(id = "song-b", title = "Beta").copy(
            sizeBytes = 2_000L,
            dateModifiedMs = 200L,
        )
        var currentDeviceSongs = listOf(songA, songB)
        val scanner = object : LibraryScanner {
            override suspend fun scanDevice(
                cachedSongs: List<Song>,
                onProgress: (Int, Int) -> Unit,
                forceRefreshLyrics: Boolean,
                forceRefreshArtwork: Boolean,
                onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
            ): ScanResult = ScanResult(
                songs = currentDeviceSongs,
                totalSizeMb = 3,
                discoveryReport = completeDeviceReport(),
            )

            override suspend fun scanFolder(
                treeUri: Uri,
                cachedSongs: List<Song>,
                onProgress: (Int, Int) -> Unit,
                forceRefreshLyrics: Boolean,
                forceRefreshArtwork: Boolean,
                onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
            ): ScanResult = error("unused")
        }
        val repository = LibraryRepository(db)
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = RoomLibraryStore(repository),
            scanEnvironment = TestScanEnvironment(),
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.IO,
        )
        try {
            library.updatePermission(true)
            library.scanDeviceWide()
            assertEquals(listOf("song-a", "song-b"), library.songIds)

            val staleAnalysisA = validAnalysis(sizeBytes = 1_000L, modifiedMs = 100L, lufs = -14.5f)
            val validAnalysisB = validAnalysis(sizeBytes = 2_000L, modifiedMs = 200L, lufs = -16.0f)

            val oldDecodeReady = CompletableDeferred<Unit>()
            val releaseOldCommit = CompletableDeferred<Unit>()
            val oldCommitJob = async(Dispatchers.Default) {
                oldDecodeReady.complete(Unit)
                releaseOldCommit.await()
                library.commitLoudnessAnalyses(
                    updates = mapOf(
                        songA.id to staleAnalysisA,
                        songB.id to validAnalysisB,
                    ),
                    notifyQueueMetadata = false,
                )
            }
            oldDecodeReady.await()

            // While the old decode sits at the commit boundary, song-a is modified and rescanned.
            val modifiedSongA = songA.copy(sizeBytes = 1_250L, dateModifiedMs = 999L)
            currentDeviceSongs = listOf(modifiedSongA, songB)
            library.scanDeviceWide()

            releaseOldCommit.complete(Unit)
            val committedIds = withTimeout(5_000) { oldCommitJob.await() }

            // Modified song-a rejects stale loudness in BOTH memory and Room; unchanged song-b commits cleanly.
            assertEquals(setOf("song-b"), committedIds)
            assertFalse(library.songById("song-a")!!.loudnessAnalysis.isValid)
            assertEquals(validAnalysisB, library.songById("song-b")!!.loudnessAnalysis)
            val persistedA = db.songDao().getById("song-a")!!
            val persistedB = db.songDao().getById("song-b")!!
            assertNull(persistedA.loudnessIntegratedLufs)
            assertEquals(-16.0f, persistedB.loudnessIntegratedLufs)
            val revisionBeforeIdempotentRecommit = library.queueMetadataRevision
            assertTrue(library.commitLoudnessAnalysis(songB.id, validAnalysisB))
            assertEquals(revisionBeforeIdempotentRecommit, library.queueMetadataRevision)
            assertEquals(-16.0f, db.songDao().getById(songB.id)!!.loudnessIntegratedLufs)

            // Pause another stale loudness commit, clear the library, and verify neither Room nor memory resurrects it.
            val beforeClearReady = CompletableDeferred<Unit>()
            val releaseAfterClear = CompletableDeferred<Unit>()
            val staleAnalysisModifiedA = validAnalysis(sizeBytes = 1_250L, modifiedMs = 999L, lufs = -12.0f)
            val postClearJob = async(Dispatchers.Default) {
                beforeClearReady.complete(Unit)
                releaseAfterClear.await()
                library.commitLoudnessAnalysis("song-a", staleAnalysisModifiedA)
            }
            beforeClearReady.await()

            library.clearLibrary()
            awaitCleared(library)
            assertEquals(0, db.songDao().count())

            releaseAfterClear.complete(Unit)
            assertFalse(withTimeout(5_000) { postClearJob.await() })
            assertTrue(library.songs.isEmpty())
            assertEquals(0, db.songDao().count())
        } finally {
            library.release()
        }
    }

    @Test
    fun clearLibrarySerializesBehindInFlightLoudnessStoreWriteWithoutLeavingOrphanState() = runBlocking {
        val song = SongFixtures.song(id = "song-1", title = "One").copy(
            sizeBytes = 4_096L,
            dateModifiedMs = 500L,
        )
        val storeEntered = CompletableDeferred<Unit>()
        val releaseStore = CompletableDeferred<Unit>()
        val backingStore = RoomLibraryStore(LibraryRepository(db))
        val gatedStore = object : LibraryStore by backingStore {
            override suspend fun updateLoudnessAnalyses(updates: Map<String, LoudnessAnalysis>) {
                storeEntered.complete(Unit)
                releaseStore.await()
                backingStore.updateLoudnessAnalyses(updates)
            }
        }
        val scanner = object : LibraryScanner {
            override suspend fun scanDevice(
                cachedSongs: List<Song>,
                onProgress: (Int, Int) -> Unit,
                forceRefreshLyrics: Boolean,
                forceRefreshArtwork: Boolean,
                onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
            ): ScanResult = ScanResult(
                songs = listOf(song),
                totalSizeMb = 1,
                discoveryReport = completeDeviceReport(),
            )

            override suspend fun scanFolder(
                treeUri: Uri,
                cachedSongs: List<Song>,
                onProgress: (Int, Int) -> Unit,
                forceRefreshLyrics: Boolean,
                forceRefreshArtwork: Boolean,
                onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
            ): ScanResult = error("unused")
        }
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = gatedStore,
            scanEnvironment = TestScanEnvironment(),
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.IO,
        )
        try {
            library.updatePermission(true)
            library.scanDeviceWide()

            val analysis = validAnalysis(sizeBytes = 4_096L, modifiedMs = 500L, lufs = -15.0f)
            val loudnessJob = async(Dispatchers.Default) {
                library.commitLoudnessAnalysis(song.id, analysis)
            }
            withTimeout(5_000) { storeEntered.await() }

            // Clear is requested while the Room loudness transaction is paused inside storeSyncMutex.
            // Dispatchers.Unconfined enters publishEmptyLibrarySnapshot() synchronously up to publicationMutex.
            library.clearLibrary()
            releaseStore.complete(Unit)
            withTimeout(5_000) { loudnessJob.await() }
            awaitCleared(library)

            // Final authoritative state belongs to clearLibrary in BOTH Room and memory.
            assertTrue(library.songs.isEmpty())
            assertEquals(0, db.songDao().count())
        } finally {
            releaseStore.complete(Unit)
            library.release()
        }
    }

    @Test
    fun loudnessPublicationDispatchesOnMainDispatcherAndPreservesConcurrentPlayStats() = runBlocking {
        val song = SongFixtures.song(id = "song-stats", title = "Stats").copy(
            sizeBytes = 2_048L,
            dateModifiedMs = 300L,
        )
        val storeEntered = CompletableDeferred<Unit>()
        val releaseStore = CompletableDeferred<Unit>()
        val backingStore = RoomLibraryStore(LibraryRepository(db))
        val gatedStore = object : LibraryStore by backingStore {
            override suspend fun updateLoudnessAnalyses(updates: Map<String, LoudnessAnalysis>) {
                storeEntered.complete(Unit)
                releaseStore.await()
                backingStore.updateLoudnessAnalyses(updates)
            }
        }
        val scanner = object : LibraryScanner {
            override suspend fun scanDevice(
                cachedSongs: List<Song>,
                onProgress: (Int, Int) -> Unit,
                forceRefreshLyrics: Boolean,
                forceRefreshArtwork: Boolean,
                onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
            ): ScanResult = ScanResult(
                songs = listOf(song),
                totalSizeMb = 1,
                discoveryReport = completeDeviceReport(),
            )

            override suspend fun scanFolder(
                treeUri: Uri,
                cachedSongs: List<Song>,
                onProgress: (Int, Int) -> Unit,
                forceRefreshLyrics: Boolean,
                forceRefreshArtwork: Boolean,
                onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
            ): ScanResult = error("unused")
        }
        val singleMainExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-library-main").apply { isDaemon = true }
        }
        val singleMain = singleMainExecutor.asCoroutineDispatcher()
        val library = MusicLibrary(
            context = context,
            libraryScanner = scanner,
            libraryStore = gatedStore,
            scanEnvironment = TestScanEnvironment(),
            mainDispatcher = singleMain,
            ioDispatcher = Dispatchers.IO,
        )
        try {
            kotlinx.coroutines.withContext(singleMain) {
                library.updatePermission(true)
            }
            library.scanDeviceWide()

            val analysis = validAnalysis(sizeBytes = 2_048L, modifiedMs = 300L, lufs = -13.5f)
            val loudnessJob = async(Dispatchers.Default) {
                library.commitLoudnessAnalysis(song.id, analysis)
            }
            withTimeout(5_000) { storeEntered.await() }

            // Play stats update arrives on mainDispatcher while Room loudness write is in flight.
            kotlinx.coroutines.withContext(singleMain) {
                library.applyPlayStats(
                    song.id,
                    PlayStats(count = 7, lastPlayedAtMs = 55_000L, totalListenSeconds = 210L),
                )
            }
            releaseStore.complete(Unit)
            assertTrue(withTimeout(5_000) { loudnessJob.await() })

            val updated = requireNotNull(library.songById(song.id))
            assertEquals(analysis, updated.loudnessAnalysis)
            assertEquals(7, updated.playCount)
            assertEquals(55_000L, updated.lastPlayedAtMs)
            assertEquals(210L, updated.totalListenSeconds)
        } finally {
            releaseStore.complete(Unit)
            library.release()
            singleMain.close()
            singleMainExecutor.shutdown()
        }
    }

    private suspend fun awaitCleared(library: MusicLibrary) {
        withTimeout(5_000) {
            while (library.hasScanned || library.songs.isNotEmpty()) {
                delay(10)
            }
        }
    }

    private fun validAnalysis(sizeBytes: Long, modifiedMs: Long, lufs: Float) = LoudnessAnalysis(
        integratedLufs = lufs,
        samplePeak = 0.85f,
        trackGainDb = LoudnessAnalysis.TARGET_LUFS - lufs,
        sourceSizeBytes = sizeBytes,
        sourceModifiedMs = modifiedMs,
        analyzerRevision = LoudnessAnalysis.CURRENT_ANALYZER_REVISION,
    )

    private class TestScanEnvironment : ScanEnvironment {
        override fun hasAudioReadPermission(): Boolean = true
        override fun canReadTree(treeUri: Uri): Boolean = true
        override fun currentTimeMillis(): Long = 10_000L
        override fun playStats(songId: String): PlayStats = PlayStats(0, 0)
        override fun clearTransientCache() = Unit
        override fun pruneAlbumArtCache(songs: List<Song>) = Unit
        override fun persistLastScanSource(source: ScanSource) = Unit
        override fun lyricsParserVersion(): Int = CURRENT_LYRICS_PARSER_VERSION
        override fun persistLyricsParserVersion(version: Int) = Unit
    }

    private companion object {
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
