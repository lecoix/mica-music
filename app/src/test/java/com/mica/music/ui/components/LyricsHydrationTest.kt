package com.mica.music.ui.components

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.CURRENT_LYRICS_PARSER_VERSION
import com.mica.music.data.LibraryScanner
import com.mica.music.data.LibraryStore
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsHydrationCoordinator
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsScanBatch
import com.mica.music.data.LyricsSlot
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlayStats
import com.mica.music.data.ScanEnvironment
import com.mica.music.data.ScanSource
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import com.mica.music.data.SongSortField
import com.mica.music.data.SongSource
import com.mica.music.data.SortDirection
import com.mica.music.data.local.CachedLibrary
import com.mica.music.data.local.LibrarySyncResult
import com.mica.music.data.scanner.ScanResult
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LyricsHydrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        SharedLyricsMemoryCache.clear()
    }

    @Test
    fun applyHydratedLyricsPreservesLatestMetadataFields() {
        val loadedLyrics = SongFixtures.song("hydrated-doc").lyricsDocument
        val base = SongFixtures.song("track-1")
        val enriched = base.copy(
            title = "Enriched Title",
            artist = "Enriched Artist",
            album = "Enriched Album",
            albumArtUri = "content://com.mica.music.remoteart/cover/1",
            coverColorArgb = 0xFF335577.toInt(),
            metadata = base.metadata.copy(
                sampleRateHz = 96_000,
                bitsPerSample = 24,
                bitrateKbps = 2_800,
            ),
            lyricsDocument = LyricsDocument(),
            lyricsLoaded = false,
        )

        val result = applyHydratedLyrics(
            latestSong = enriched,
            hydrated = HydratedLyricsPayload(document = loadedLyrics, loaded = true),
        )

        assertEquals("Enriched Title", result.title)
        assertEquals("Enriched Artist", result.artist)
        assertEquals("Enriched Album", result.album)
        assertEquals("content://com.mica.music.remoteart/cover/1", result.albumArtUri)
        assertEquals(0xFF335577.toInt(), result.coverColorArgb)
        assertEquals(96_000, result.metadata.sampleRateHz)
        assertEquals(24, result.metadata.bitsPerSample)
        assertEquals(2_800, result.metadata.bitrateKbps)
        assertEquals(loadedLyrics, result.lyricsDocument)
        assertTrue(result.lyricsLoaded)
    }

    @Test
    fun rememberSongWithLyricsPreservesAsyncMetadataEnrichmentAfterHydrationWithoutReloading() {
        val loadedLyrics = SongFixtures.song("lyrics-source").lyricsDocument
        val store = ControlledLyricsStore(document = loadedLyrics)
        val library = testLibrary(store)
        try {
            val base = SongFixtures.song("same-id")
            val placeholder = base.copy(
                title = "track01.flac",
                artist = "未知艺人",
                album = "未知专辑",
                albumArtUri = null,
                metadata = base.metadata.copy(sampleRateHz = 0, bitsPerSample = null, bitrateKbps = 0),
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            val enriched = placeholder.copy(
                title = "Real SMB Title",
                artist = "Real Artist",
                album = "Real Album",
                albumArtUri = "content://com.mica.music.remoteart/smb/1",
                coverColorArgb = 0xFF123456.toInt(),
                metadata = base.metadata.copy(sampleRateHz = 192_000, bitsPerSample = 24, bitrateKbps = 4_600),
            )

            var inputSong by mutableStateOf(placeholder)
            var observed: Song? = null

            composeRule.setContent {
                observed = rememberSongWithLyrics(library = library, song = inputSong)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                observed?.lyricsLoaded == true
            }
            assertEquals(loadedLyrics, observed?.lyricsDocument)
            assertEquals(1, store.loadCount)

            // Async playback metadata enrichment arrives with same song ID and lyrics revision.
            composeRule.runOnUiThread {
                inputSong = enriched
            }
            composeRule.waitForIdle()

            assertEquals("Real SMB Title", observed?.title)
            assertEquals("Real Artist", observed?.artist)
            assertEquals("Real Album", observed?.album)
            assertEquals("content://com.mica.music.remoteart/smb/1", observed?.albumArtUri)
            assertEquals(0xFF123456.toInt(), observed?.coverColorArgb)
            assertEquals(192_000, observed?.metadata?.sampleRateHz)
            assertEquals(24, observed?.metadata?.bitsPerSample)
            assertEquals(loadedLyrics, observed?.lyricsDocument)
            assertTrue(observed?.lyricsLoaded == true)
            assertEquals(1, store.loadCount)
        } finally {
            library.release()
        }
    }

    @Test
    fun rememberSongWithLyricsPreservesMetadataEnrichmentArrivingWhileHydrationIsInFlight() {
        val loadedLyrics = SongFixtures.song("in-flight-lyrics").lyricsDocument
        val loadStarted = CompletableDeferred<Unit>()
        val releaseLoad = CompletableDeferred<Unit>()
        val store = ControlledLyricsStore(
            document = loadedLyrics,
            onLoadStarted = { loadStarted.complete(Unit) },
            loadGate = releaseLoad,
        )
        val library = testLibrary(store)
        try {
            val base = SongFixtures.song("interleaved-id")
            val placeholder = base.copy(
                title = "01.flac",
                artist = "未知艺人",
                album = "未知专辑",
                metadata = base.metadata.copy(sampleRateHz = 0, bitsPerSample = null),
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            val enriched = placeholder.copy(
                title = "Backfilled Title",
                artist = "Backfilled Artist",
                album = "Backfilled Album",
                metadata = base.metadata.copy(sampleRateHz = 96_000, bitsPerSample = 24),
            )

            var inputSong by mutableStateOf(placeholder)
            var observed: Song? = null

            composeRule.setContent {
                observed = rememberSongWithLyrics(library = library, song = inputSong)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                loadStarted.isCompleted
            }

            // Enriched metadata arrives BEFORE the in-flight lyrics hydration finishes.
            composeRule.runOnUiThread {
                inputSong = enriched
            }
            composeRule.waitForIdle()
            assertEquals("Backfilled Title", observed?.title)

            // Release the in-flight lyrics load started from placeholder; it must not revert metadata.
            releaseLoad.complete(Unit)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                observed?.lyricsLoaded == true
            }

            assertEquals("Backfilled Title", observed?.title)
            assertEquals("Backfilled Artist", observed?.artist)
            assertEquals("Backfilled Album", observed?.album)
            assertEquals(96_000, observed?.metadata?.sampleRateHz)
            assertEquals(24, observed?.metadata?.bitsPerSample)
            assertEquals(loadedLyrics, observed?.lyricsDocument)
            assertTrue(observed?.lyricsLoaded == true)
        } finally {
            library.release()
        }
    }

    @Test
    fun rememberSongWithLyricsRetriesTransientRemoteUnavailableAndRecovers() {
        val loadedLyrics = SongFixtures.song("recovered-remote-lyrics").lyricsDocument
        val library = testLibrary(ControlledLyricsStore(document = LyricsDocument()))
        try {
            var attempts = 0
            val hydrator = LyricsHydrationCoordinator(
                loadLocalLyricsOrNull = { _, _, _ -> null },
                remoteHydrator = { _, _, _ ->
                    attempts += 1
                    if (attempts < 2) {
                        LyricsHydrationResult.TransientUnavailable(IllegalStateException("SMB buffering"))
                    } else {
                        LyricsHydrationResult.Settled(loadedLyrics)
                    }
                },
            )
            val remoteSong = SongFixtures.song("mica-remote-v1:smb-1:track").copy(
                source = SongSource.REMOTE,
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            var observed: Song? = null

            composeRule.setContent {
                observed = rememberSongWithLyrics(
                    library = library,
                    song = remoteSong,
                    hydratorOverride = hydrator,
                    retryDelaysMs = longArrayOf(30L, 60L),
                )
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                observed?.lyricsLoaded == true
            }

            assertEquals(2, attempts)
            assertEquals(loadedLyrics, observed?.lyricsDocument)
            assertTrue(observed?.lyricsLoaded == true)
        } finally {
            library.release()
        }
    }

    private fun testLibrary(store: LibraryStore): MusicLibrary {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return MusicLibrary(
            context = context,
            libraryScanner = NoopScanner,
            libraryStore = store,
            scanEnvironment = NoopScanEnvironment,
            mainDispatcher = Dispatchers.Main.immediate,
            ioDispatcher = Dispatchers.IO,
            ownsCoverColorPersistenceSink = false,
        )
    }

    private class ControlledLyricsStore(
        private val document: LyricsDocument,
        private val onLoadStarted: (() -> Unit)? = null,
        private val loadGate: CompletableDeferred<Unit>? = null,
    ) : LibraryStore {
        var loadCount = 0

        override suspend fun loadCached(): CachedLibrary? = null

        override suspend fun loadLyrics(
            songId: String,
            revision: String,
            priority: List<LyricsSlot>,
        ): LyricsDocument {
            loadCount += 1
            onLoadStarted?.invoke()
            loadGate?.await()
            return document
        }

        override suspend fun save(
            songs: List<Song>,
            lastScanAtMs: Long,
            lastScanSource: ScanSource,
            totalSizeMb: Int,
            sortField: SongSortField?,
            sortDirection: SortDirection?,
            fastScrollSectionTargets: Map<String, Int>?,
        ): LibrarySyncResult = LibrarySyncResult(0, 0, 0, songs.size)

        override suspend fun syncIncremental(
            songs: List<Song>,
            lastScanAtMs: Long,
            lastScanSource: ScanSource,
            totalSizeMb: Int,
            sortField: SongSortField?,
            sortDirection: SortDirection?,
            fastScrollSectionTargets: Map<String, Int>?,
        ): LibrarySyncResult = LibrarySyncResult(0, 0, 0, songs.size)

        override suspend fun updatePresentation(
            songIds: List<String>,
            sortField: SongSortField,
            sortDirection: SortDirection,
            fastScrollSectionTargets: Map<String, Int>?,
        ) = Unit

        override suspend fun clear() = Unit
    }

    private object NoopScanner : LibraryScanner {
        override suspend fun scanDevice(
            cachedSongs: List<Song>,
            onProgress: (Int, Int) -> Unit,
            forceRefreshLyrics: Boolean,
            forceRefreshArtwork: Boolean,
            onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
        ): ScanResult = ScanResult(emptyList(), 0)

        override suspend fun scanFolder(
            treeUri: Uri,
            cachedSongs: List<Song>,
            onProgress: (Int, Int) -> Unit,
            forceRefreshLyrics: Boolean,
            forceRefreshArtwork: Boolean,
            onLyricsBatch: (suspend (LyricsScanBatch) -> Unit)?,
        ): ScanResult = ScanResult(emptyList(), 0)
    }

    private object NoopScanEnvironment : ScanEnvironment {
        override fun hasAudioReadPermission(): Boolean = true
        override fun canReadTree(treeUri: Uri): Boolean = true
        override fun currentTimeMillis(): Long = 1_000L
        override fun playStats(songId: String): PlayStats = PlayStats(0, 0)
        override fun clearTransientCache() = Unit
        override fun pruneAlbumArtCache(songs: List<Song>) = Unit
        override fun persistLastScanSource(source: ScanSource) = Unit
        override fun lyricsParserVersion(): Int = CURRENT_LYRICS_PARSER_VERSION
        override fun persistLyricsParserVersion(version: Int) = Unit
    }
}
