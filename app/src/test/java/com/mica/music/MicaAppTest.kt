package com.mica.music

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.session.MediaSessionService
import androidx.test.core.app.ApplicationProvider
import com.mica.music.audio.AudioQualityMode
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsSlots
import com.mica.music.data.PlayHistoryStore
import com.mica.music.data.ScanSource
import com.mica.music.data.ScannedSongLyrics
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import com.mica.music.data.SongSource
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.playback.ServicePlaybackSnapshot
import com.mica.music.data.playback.ServicePlaybackStateStore
import com.mica.music.data.scanner.AlbumArtCache
import com.mica.music.data.scanner.ManagedArtworkRecovery
import com.mica.music.media.PlaybackShuffleSessionCommand
import com.mica.music.media.SongMediaItemCodec
import com.mica.music.testutil.SongFixtures
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class MicaAppTest {

    private val app get() = ApplicationProvider.getApplicationContext<MicaApp>()

    @Before
    fun setUp() {
        shadowOf(app).declareActionUnbindable(MediaSessionService.SERVICE_INTERFACE)
        // AndroidX AndroidViewModelFactory caches a static singleton holding the first test's Application.
        // Clear it so Robolectric Activities in later tests bind MainViewModel to the current MicaApp.
        ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
            .filter { field ->
                java.lang.reflect.Modifier.isStatic(field.modifiers) &&
                    field.type == ViewModelProvider.AndroidViewModelFactory::class.java
            }
            .forEach { field ->
                field.isAccessible = true
                field.set(null, null)
            }
    }

    @After
    fun tearDown() {
        // Cancel and drain MicaApp.processScope before Robolectric discards this test's PAUSED
        // MainLooper; otherwise an in-flight ensureLibraryInitialized() -> playlistStore.reloadFromStorage()
        // coroutine can remain suspended waiting to resume on the dead MainLooper while holding
        // PlaylistStore's process-global mutationMutex, deadlocking every later PlaylistStore test.
        val scopeField = MicaApp::class.java.getDeclaredField("processScope")
        scopeField.isAccessible = true
        val scope = scopeField.get(app) as CoroutineScope
        val job = scope.coroutineContext[Job]
        job?.cancel()
        if (job != null) {
            awaitMain { job.isCompleted }
        }
        app.transientPlaybackCatalog.clear()
        SharedLyricsMemoryCache.clear()
        MicaDatabase.resetForTests()
    }

    @Test
    fun activityRecreationKeepsProcessPlayStartedSinkAndRecordsBothPlays() {
        val player = app.playerController
        val sink = app.playbackStatistics.playStartedSink
        val id = "root-recreate"
        val firstController = Robolectric.buildActivity(MicaMainActivity::class.java).create().start()
        val first = firstController.get()
        val savedState = Bundle()
        var recreatedController: org.robolectric.android.controller.ActivityController<MicaMainActivity>? = null
        try {
            assertSame(sink, player.onSongPlayStarted)
            requireNotNull(player.onSongPlayStarted)(id)
            awaitMain { PlayHistoryStore.getStats(app, id).count == 1 }
            firstController.saveInstanceState(savedState).stop().destroy()

            val nextController = Robolectric.buildActivity(MicaMainActivity::class.java).create(savedState).start()
            recreatedController = nextController
            assertNotSame(first, nextController.get())
            val factory = ViewModelProvider.AndroidViewModelFactory(app)
            assertSame(player, ViewModelProvider(nextController.get(), factory)[MainViewModel::class.java].playerController)
            assertSame(sink, player.onSongPlayStarted)
            requireNotNull(player.onSongPlayStarted)(id)
            awaitMain { PlayHistoryStore.getStats(app, id).count == 2 }
        } finally {
            recreatedController?.stop()?.destroy()
        }
    }

    @Test
    fun replacingActivityAndClearingOldViewModelPreservesBackgroundListenSeconds() {
        val player = app.playerController
        val sink = app.playbackStatistics.listenSecondsSink
        val id = "root-background"
        val first = Robolectric.buildActivity(MicaMainActivity::class.java).create()
        val second = Robolectric.buildActivity(MicaMainActivity::class.java).create()
        try {
            val factory = ViewModelProvider.AndroidViewModelFactory(app)
            assertNotSame(
                ViewModelProvider(first.get(), factory)[MainViewModel::class.java],
                ViewModelProvider(second.get(), factory)[MainViewModel::class.java],
            )
            first.destroy()
            assertSame(sink, player.onSongListenSecondsAdded)
            requireNotNull(player.onSongListenSecondsAdded)(id, 13L)
        } finally {
            second.destroy()
        }
        assertSame(sink, player.onSongListenSecondsAdded)
        requireNotNull(player.onSongListenSecondsAdded)(id, 7L)
        awaitMain { PlayHistoryStore.getStats(app, id).totalListenSeconds == 20L }
    }

    @Test
    fun coldBootstrapRestoresPersistedSongAndPositionWithoutUserIntent() {
        val saved = SongFixtures.queue(2)
        bootstrap(saved) {}
        assertEquals(saved, app.playerController.playbackQueueState.queue)
        assertEquals(saved.first(), app.playerController.playbackSurfaceState.currentSong)
        assertEquals(12_000, app.playerController.playbackProgressState.positionMs)
    }

    @Test
    fun selectingSecondSongDuringColdBootstrapRejectsOldCursorInSameQueue() {
        val saved = SongFixtures.queue(2)
        bootstrap(saved) {
            app.playerController.playQueueSong(saved, saved.last().id)
        }
        assertEquals(saved, app.playerController.playbackQueueState.queue)
        assertEquals(1, app.playerController.playbackQueueState.currentIndex)
        assertEquals(saved.last(), app.playerController.playbackSurfaceState.currentSong)
        assertEquals(0, app.playerController.playbackProgressState.positionMs)
    }

    @Test
    fun replacingQueueDuringColdBootstrapRejectsStaleQueueAndFallback() {
        val selected = SongFixtures.song("root-user")
        bootstrap(SongFixtures.queue(2)) {
            app.playerController.playQueueSong(listOf(selected), selected.id)
        }
        assertEquals(listOf(selected), app.playerController.playbackQueueState.queue)
        assertEquals(selected, app.playerController.playbackSurfaceState.currentSong)
        assertEquals(0, app.playerController.playbackProgressState.positionMs)
    }

    private fun bootstrap(saved: List<Song>, beforePublication: () -> Unit) = runBlocking {
        val store = ServicePlaybackStateStore(app)
        val ids = saved.map { it.id }
        store.save(
            ServicePlaybackSnapshot(
                queueSongIds = ids,
                currentIndex = 0,
                positionMs = 12_000L,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playWhenReady = false,
                qualityMode = AudioQualityMode.HIFI,
                playbackOrderIds = ids,
                sourceOrderIds = ids,
            ),
            sync = true,
        )
        val resolved = mutableListOf<String>()
        val restore = async(Dispatchers.Main.immediate) {
            app.playerController.bootstrapQueue { id ->
                resolved += id
                // The last synchronous resolver call is after snapshot IO and immediately before
                // PlaybackRuntime checks queueIntentRevision and publishes the queue and cursor.
                if (id == ids.last()) beforePublication()
                saved.single { it.id == id }
            }
        }
        awaitMain { restore.isCompleted }
        assertTrue("Returning false would install the library fallback", restore.await())
        assertEquals(ids, resolved)
    }

    private fun awaitMain(done: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!done()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for process owner" }
            shadowOf(Looper.getMainLooper()).idle()
            if (!done()) Thread.sleep(5)
        }
    }

    @Test
    fun externalResidentCoverIsRekeyedAndLoadedLyricsWinOverCatalog() = runTest {
        val bytes = artwork()
        val original = AlbumArtCache.storeManagedArtwork(app, "library", bytes)
        val external = externalSong(original)
        app.transientPlaybackCatalog.replace(external.copy(lyricsDocument = LyricsDocument()))
        var reads = 0
        val uri = ExternalAudioSongResolver.materializeExternalManagedArtwork(app, external) { _, _ ->
            reads++
            null
        }
        assertEquals(0, reads)
        assertEquals(external.id, AlbumArtCache.parseManagedArtworkUri(app, uri)?.songId)
        assertTrue(ManagedArtworkRecovery.ensureOriginal(app, requireNotNull(uri)))
        assertEquals(LyricsHydrationResult.Settled(external.lyricsDocument), app.lyricsHydrationCoordinator.hydrate(external))
    }

    @Test
    fun externalEmbeddedCoverIsWrittenAndMediaItemLyricsRecoverFromCatalog() = runTest {
        val bytes = artwork()
        val original = AlbumArtCache.storeManagedArtworkForScan(app, "library", bytes)
        val external = externalSong(original)
        assertFalse(AlbumArtCache.hasResidentOriginalArtwork(app, original))
        var probedUri: String? = null
        val uri = ExternalAudioSongResolver.materializeExternalManagedArtwork(app, external) { _, song ->
            probedUri = song.mediaUri
            bytes
        }
        assertEquals(external.mediaUri, probedUri)
        val registered = app.transientPlaybackCatalog.replace(external.copy(albumArtUri = uri))
        val decoded = requireNotNull(SongMediaItemCodec.decode(SongMediaItemCodec.encode(registered)))
        assertFalse(decoded.lyricsLoaded)
        assertEquals(uri, decoded.albumArtUri)
        assertEquals(registered.id, AlbumArtCache.parseManagedArtworkUri(app, uri)?.songId)
        assertEquals(registered, app.playbackSongResolver.resolve(decoded.id))
        assertEquals(registered, ManagedArtworkRecovery.transientSongLookup?.invoke(decoded.id))
        assertArrayEquals(bytes, requireNotNull(AlbumArtCache.fileForManagedArtwork(app, decoded.albumArtUri)).readBytes())
        assertEquals(LyricsHydrationResult.Settled(registered.lyricsDocument), app.lyricsHydrationCoordinator.hydrate(decoded))
    }

    @Test
    fun externalUnreadableCoverAndEvictedLyricsStayRetryableWithoutBorrowingNextSong() = runTest {
        val original = AlbumArtCache.storeManagedArtworkForScan(app, "library", artwork())
        val external = externalSong(original)
        var attempted = false
        val uri = requireNotNull(
            ExternalAudioSongResolver.materializeExternalManagedArtwork(app, external) { _, _ ->
                attempted = true
                throw SecurityException("Expired URI grant")
            },
        )
        assertTrue(attempted)
        assertEquals(external.id, AlbumArtCache.parseManagedArtworkUri(app, uri)?.songId)
        val registered = app.transientPlaybackCatalog.replace(external.copy(albumArtUri = uri))
        val decoded = requireNotNull(SongMediaItemCodec.decode(SongMediaItemCodec.encode(registered)))
        app.transientPlaybackCatalog.replace(SongFixtures.song("external_next"))
        assertNull(app.playbackSongResolver.resolve(decoded.id))
        assertFalse(ManagedArtworkRecovery.ensureOriginal(app, uri))
        assertFalse(AlbumArtCache.hasResidentOriginalArtwork(app, uri))
        assertTrue(app.lyricsHydrationCoordinator.hydrate(decoded) is LyricsHydrationResult.TransientUnavailable)
        assertNull(app.lyricsHydrationCoordinator.peekCached(decoded))
        app.transientPlaybackCatalog.replace(registered)
        assertEquals(LyricsHydrationResult.Settled(registered.lyricsDocument), app.lyricsHydrationCoordinator.hydrate(decoded))
    }

    private fun externalSong(cover: String): Song {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://files/music/42"), "audio/flac")
        val uri = requireNotNull(parseExternalAudioOpenRequest(intent)).uri
        return SongFixtures.song(transientExternalSongId(uri)).copy(
            source = SongSource.TRANSIENT_EXTERNAL,
            mediaUri = uri.toString(),
            albumArtUri = cover,
            lyricsLoaded = true,
        )
    }

    private fun artwork(): ByteArray = ByteArrayOutputStream().use { output ->
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        output.toByteArray()
    }

    @Test
    fun playlistStoreIsSharedAcrossConsumers() = runTest {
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
