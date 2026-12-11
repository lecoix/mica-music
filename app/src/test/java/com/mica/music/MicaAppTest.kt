package com.mica.music

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsSlots
import com.mica.music.data.ScanSource
import com.mica.music.data.ScannedSongLyrics
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.SongSource
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.scanner.ManagedArtworkRecovery
import com.mica.music.media.PlaybackShuffleSessionCommand
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MicaAppTest {

    @Test
    fun playlistStoreIsSharedAcrossConsumers() = runTest {
        val app = ApplicationProvider.getApplicationContext<MicaApp>()
        app.getSharedPreferences("mica_playlists", Context.MODE_PRIVATE).edit().clear().commit()
        MicaDatabase.resetForTests()
        runBlocking { MicaDatabase.get(app).playlistDao().deleteAll() }

        val homeStore = app.playlistStore
        val playerStore = app.playlistStore
        val playlist = homeStore.createPlaylist("Shared")
        playerStore.addSongToPlaylist(playlist.id, "song")

        assertSame(homeStore, playerStore)
        assertEquals(listOf("song"), homeStore.playlistById(playlist.id)?.songIds)
    }

    @Test
    fun compositionRootWiresSingleLyricsCoordinatorAndTransientArtworkRecoveryAcrossSurfaces() = runTest {
        val app = ApplicationProvider.getApplicationContext<MicaApp>()
        SharedLyricsMemoryCache.clear()

        // 1. UI and Media surfaces share the exact same process-owned LyricsHydrationCoordinator.
        assertSame(app.lyricsHydrationCoordinator, app.lyricsHydrationCoordinatorFor(app.musicLibrary))

        // 2. Transient external playback song is wired to both LyricsHydrationCoordinator and ManagedArtworkRecovery.
        val transientDoc = SongFixtures.song("ext-lyrics").lyricsDocument
        val transientSong = SongFixtures.song("external_root_1").copy(
            source = SongSource.TRANSIENT_EXTERNAL,
            lyricsDocument = transientDoc,
            lyricsLoaded = true,
        )
        app.transientPlaybackCatalog.replace(transientSong)
        try {
            assertSame(
                app.transientPlaybackCatalog.songById(transientSong.id),
                ManagedArtworkRecovery.transientSongLookup?.invoke(transientSong.id),
            )
            val decodedMediaItemSong = transientSong.copy(
                lyricsDocument = LyricsDocument(),
                lyricsLoaded = false,
            )
            assertEquals(
                LyricsHydrationResult.Settled(transientDoc),
                app.lyricsHydrationCoordinator.hydrate(decodedMediaItemSong),
            )
        } finally {
            app.transientPlaybackCatalog.clear()
        }

        // 3. Uncommitted local song does not poison SharedLyricsMemoryCache; once committed, it hydrates cleanly.
        val repository = LibraryRepository(app)
        val pendingSong = SongFixtures.song("composition-root-local").copy(lyricsLoaded = false)
        val expectedLyrics = SongFixtures.song("persisted-slot-lyrics").lyricsDocument
        repository.clear()
        SharedLyricsMemoryCache.clear()

        val beforeCommit = app.lyricsHydrationCoordinator.hydrate(pendingSong)
        assertTrue(beforeCommit is LyricsHydrationResult.TransientUnavailable)
        assertNull(app.lyricsHydrationCoordinator.peekCached(pendingSong))

        repository.save(
            songs = listOf(pendingSong.copy(lyricsDocument = LyricsDocument(), lyricsLoaded = false)),
            lastScanAtMs = 1_000L,
            lastScanSource = ScanSource.DEVICE,
            totalSizeMb = 1,
        )
        repository.applyLyricsBatch(
            listOf(
                ScannedSongLyrics(
                    songId = pendingSong.id,
                    revision = pendingSong.lyricsCacheRevision,
                    slots = LyricsSlots(embedded = expectedLyrics),
                ),
            ),
        )

        val afterCommit = app.lyricsHydrationCoordinator.hydrate(pendingSong)
        assertEquals(LyricsHydrationResult.Settled(expectedLyrics), afterCommit)
        assertEquals(LyricsHydrationResult.Settled(expectedLyrics), app.lyricsHydrationCoordinator.peekCached(pendingSong))
    }

    @Test
    fun shuffleSessionFingerprintPreservesLengthPrefixedBoundaryDeterminism() {
        val first = PlaybackShuffleSessionCommand.fingerprint(listOf("ab", "c"))
        val second = PlaybackShuffleSessionCommand.fingerprint(listOf("a", "bc"))

        assertEquals(64, first.length)
        assertEquals(first, PlaybackShuffleSessionCommand.fingerprint(listOf("ab", "c")))
        assertNotEquals(first, second)
    }
}
