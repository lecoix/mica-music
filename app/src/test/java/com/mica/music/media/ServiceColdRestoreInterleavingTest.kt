package com.mica.music.media

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.test.core.app.ApplicationProvider
import com.mica.music.audio.AudioQualityMode
import com.mica.music.data.PlaybackSongResolver
import com.mica.music.data.ScanSource
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.playback.ServicePlaybackSnapshot
import com.mica.music.data.playback.ServicePlaybackStateStore
import com.mica.music.data.playback.ServiceRemoteSongSnapshot
import com.mica.music.data.remote.RemoteTrackRef
import com.mica.music.data.remote.RemoteTrackSummary
import com.mica.music.data.remote.toPlaybackSong
import com.mica.music.playback.MediaControllerConnector
import com.mica.music.playback.PlaybackSessionStorage
import com.mica.music.playback.PlayerController
import com.mica.music.testutil.SongFixtures
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class ServiceColdRestoreInterleavingTest {

    @Test
    fun coldRestoreGateFencesConcurrentMutationAndAllowsNormalColdRestore() {
        val normalGate = ServiceColdRestoreGate()
        val normalGen = normalGate.beginSharedRestore(currentItemCount = 0)
        assertEquals(0L, normalGen)
        var appliedCount = 0
        val applied = normalGate.finishSharedRestore(
            capturedGeneration = requireNotNull(normalGen),
            currentItemCount = 0,
            hasBootstrap = true,
        ) {
            appliedCount += 1
            // Self-triggered playlist update during cold restore must not self-invalidate.
            normalGate.onQueueMutated()
        }
        assertTrue(applied)
        assertEquals(1, appliedCount)
        assertTrue(normalGate.isGenerationCurrent(normalGen))

        // Concurrent play -> clear while restore is in flight must reject stale restore even though
        // currentItemCount has returned to 0.
        val racedGate = ServiceColdRestoreGate()
        val racedGen = racedGate.beginSharedRestore(currentItemCount = 0)
        assertEquals(0L, racedGen)
        racedGate.onQueueMutated() // user plays a new queue
        racedGate.onQueueMutated() // user clears the queue (mediaItemCount returns to 0)
        var staleApplied = false
        val appliedAfterClear = racedGate.finishSharedRestore(
            capturedGeneration = requireNotNull(racedGen),
            currentItemCount = 0,
            hasBootstrap = true,
        ) {
            staleApplied = true
        }
        assertFalse(appliedAfterClear)
        assertFalse(staleApplied)
        assertFalse(racedGate.isGenerationCurrent(racedGen))
    }

    @Test
    fun sharedColdStartUsesLoadedQueueAndCursorWithoutAutoplay() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val songs = listOf(SongFixtures.song("cold-normal-a"), SongFixtures.song("cold-normal-b"))
        runBlocking { LibraryRepository(context).save(songs, 1_000L, ScanSource.DEVICE, 2) }
        val ids = songs.map { it.id }
        val store = ServicePlaybackStateStore(context)
        store.save(
            ServicePlaybackSnapshot(
                queueSongIds = ids,
                currentIndex = 1,
                positionMs = 8_000L,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playWhenReady = true,
                qualityMode = AudioQualityMode.HIFI,
                currentSongId = ids[1],
                playbackOrderIds = ids,
                sourceOrderIds = ids,
                queueRevision = 55L,
            ),
        )
        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        try {
            val player = service.startWithPendingRestore()
            service.awaitRestoreCompletion()
            assertEquals(2, player.mediaItemCount)
            assertEquals(ids[1], player.currentMediaItem?.mediaId)
            assertEquals(8_000L, player.currentPosition)
            assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
            assertFalse(player.playWhenReady)
        } finally {
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(ids, store.load()?.queueSongIds)
    }

    @Test
    fun serviceColdRestoreDoesNotResurrectQueueClearedAfterUserPlayedNewQueue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val oldSongA = SongFixtures.song("cold-old-a")
        val oldSongB = SongFixtures.song("cold-old-b")
        val newSong = SongFixtures.song("cold-new-user")

        runBlocking {
            LibraryRepository(context).save(
                songs = listOf(oldSongA, oldSongB),
                lastScanAtMs = 1_000L,
                lastScanSource = ScanSource.DEVICE,
                totalSizeMb = 2,
            )
        }
        val stateStore = ServicePlaybackStateStore(context)
        stateStore.save(
            ServicePlaybackSnapshot(
                queueSongIds = listOf(oldSongA.id, oldSongB.id),
                currentIndex = 0,
                positionMs = 12_000L,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playWhenReady = false,
                qualityMode = AudioQualityMode.HIFI,
                currentSongId = oldSongA.id,
                playbackOrderIds = listOf(oldSongA.id, oldSongB.id),
                sourceOrderIds = listOf(oldSongA.id, oldSongB.id),
            ),
        )

        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        try {
            val player = service.startWithPendingRestore()
            // While Room cold-restore bootstrap is still pending / queued on mainHandler,
            // simulate the user starting a new queue and then clearing it back to empty.
            player.setMediaItems(listOf(SongMediaItemCodec.encode(newSong)), 0, 0L)
            assertEquals(1, player.mediaItemCount)
            player.clearMediaItems()
            assertEquals(0, player.mediaItemCount)

            service.awaitRestoreCompletion()

            assertEquals(0, player.mediaItemCount)
        } finally {
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(stateStore.load()?.queueSongIds.isNullOrEmpty())
    }

    @Test
    fun selectingSongBInSameSavedQueueDuringColdStartDoesNotJumpBackToSavedSongA() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val songA = SongFixtures.song("cold-same-a")
        val songB = SongFixtures.song("cold-same-b")

        runBlocking {
            LibraryRepository(context).save(
                songs = listOf(songA, songB),
                lastScanAtMs = 1_000L,
                lastScanSource = ScanSource.DEVICE,
                totalSizeMb = 2,
            )
        }
        val stateStore = ServicePlaybackStateStore(context)
        stateStore.save(
            ServicePlaybackSnapshot(
                queueSongIds = listOf(songA.id, songB.id),
                currentIndex = 0,
                positionMs = 12_000L,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playWhenReady = false,
                qualityMode = AudioQualityMode.HIFI,
                currentSongId = songA.id,
                playbackOrderIds = listOf(songA.id, songB.id),
                sourceOrderIds = listOf(songA.id, songB.id),
            ),
        )

        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        try {
            val player = service.startWithPendingRestore()
            player.repeatMode = Player.REPEAT_MODE_OFF
            // User explicitly submits the same [A, B] queue starting from B at 0ms while cold
            // restore is still pending. Neither Room bootstrap nor ServicePlaybackStateCoordinator
            // may hijack playback back to A / 12s / REPEAT_MODE_ALL.
            player.setMediaItems(
                listOf(SongMediaItemCodec.encode(songA), SongMediaItemCodec.encode(songB)),
                1,
                0L,
            )

            service.awaitRestoreCompletion()

            assertEquals(2, player.mediaItemCount)
            assertEquals(1, player.currentMediaItemIndex)
            assertEquals(songB.id, player.currentMediaItem?.mediaId)
            assertTrue("Expected position near 0ms, got ${player.currentPosition}", player.currentPosition < 5_000L)
            assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
        } finally {
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun directClearDuringColdStartWipesPersistedSnapshotOnServiceDestroy() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val songA = SongFixtures.song("cold-direct-clear-a")
        val songB = SongFixtures.song("cold-direct-clear-b")

        runBlocking {
            LibraryRepository(context).save(
                songs = listOf(songA, songB),
                lastScanAtMs = 1_000L,
                lastScanSource = ScanSource.DEVICE,
                totalSizeMb = 2,
            )
        }
        val stateStore = ServicePlaybackStateStore(context)
        stateStore.save(
            ServicePlaybackSnapshot(
                queueSongIds = listOf(songA.id, songB.id),
                currentIndex = 0,
                positionMs = 9_000L,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playWhenReady = false,
                qualityMode = AudioQualityMode.HIFI,
                currentSongId = songA.id,
                playbackOrderIds = listOf(songA.id, songB.id),
                sourceOrderIds = listOf(songA.id, songB.id),
            ),
        )

        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        try {
            val player = service.startWithPendingRestore()
            // Clear directly, without an intermediate non-empty queue.
            player.clearMediaItems()
            service.awaitRestoreCompletion()
            assertEquals(0, player.mediaItemCount)
        } finally {
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }

        val persistedIds = stateStore.load()?.queueSongIds.orEmpty()
        assertTrue("Expected persisted snapshot to be cleared, got $persistedIds", persistedIds.isEmpty())
    }

    @Test
    fun appWithUnloadedLibraryDoesNotReplacePendingServiceRestoreWithPartialQueue() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = LibraryRepository(context)
        val local = SongFixtures.song("cold-app-local")
        val remote = RemoteTrackSummary(RemoteTrackRef("server", "item"), "Remote").toPlaybackSong()
        repository.save(listOf(local), 1_000L, ScanSource.DEVICE, 2)
        val ids = listOf(local.id, remote.id)
        val store = ServicePlaybackStateStore(context)
        store.save(
            ServicePlaybackSnapshot(
                queueSongIds = ids, currentIndex = 1, positionMs = 8_000L,
                repeatMode = Player.REPEAT_MODE_ALL, shuffleEnabled = false, playWhenReady = false,
                qualityMode = AudioQualityMode.HIFI, currentSongId = remote.id,
                playbackOrderIds = ids, sourceOrderIds = ids, queueRevision = 55L,
                remoteSongs = listOf(ServiceRemoteSongSnapshot.from(remote)),
            ),
            sync = true,
        )
        val connected = slot<(MediaController) -> Unit>()
        val connector = mockk<MediaControllerConnector>(relaxed = true)
        every { connector.connect(capture(connected), any(), any(), any(), any()) } returns mockk(relaxed = true)
        val storage = mockk<PlaybackSessionStorage>(relaxed = true)
        every { storage.load() } returns null
        val dispatcher = StandardTestDispatcher(testScheduler)
        val app = PlayerController(
            context, connector, storage, PlaybackSongResolver { null },
            dispatcher = dispatcher, queueMirrorDispatcher = dispatcher, restoreDispatcher = dispatcher,
        )
        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        try {
            val real = service.startWithPendingRestore()
            // Only the controller transport is simulated. Forward any replacement to the real stack.
            val bridge = mockk<MediaController>(relaxed = true)
            every { bridge.mediaItemCount } answers { real.mediaItemCount }
            every { bridge.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) } returns true
            every { bridge.setMediaItems(any<List<MediaItem>>(), any(), any()) } answers {
                real.setMediaItems(firstArg(), secondArg(), thirdArg())
            }
            app.connectIfNeeded()
            connected.captured(bridge)
            testScheduler.runCurrent()
            val handled = app.bootstrapQueue { null }
            testScheduler.runCurrent()
            service.awaitRestoreCompletion()
            assertTrue("Do not fall back to replacing the saved queue", handled)
        } finally {
            app.release()
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        val restored = checkNotNull(store.load())
        assertEquals(ids, restored.queueSongIds)
        assertEquals(remote.id, restored.currentSongId)
        assertEquals(8_000L, restored.positionMs)
    }

    @Test
    fun localReadFailurePreservesMixedQueueSnapshotWithoutPublishingPartialRemoteQueue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = LibraryRepository(context)
        val local = SongFixtures.song("cold-read-fail-local")
        val remote = RemoteTrackSummary(RemoteTrackRef("audit-server", "item"), "Remote").toPlaybackSong()
        runBlocking { repository.save(listOf(local), 1_000L, ScanSource.DEVICE, 2) }
        val ids = listOf(local.id, remote.id)
        val store = ServicePlaybackStateStore(context)
        store.save(
            ServicePlaybackSnapshot(
                queueSongIds = ids,
                currentIndex = 1,
                positionMs = 8_000L,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playWhenReady = false,
                qualityMode = AudioQualityMode.HIFI,
                currentSongId = remote.id,
                playbackOrderIds = ids,
                sourceOrderIds = ids,
                queueRevision = 55L,
                remoteSongs = listOf(ServiceRemoteSongSnapshot.from(remote)),
            ),
        )
        assertEquals(ids, store.load()?.queueSongIds)

        val db = MicaDatabase.get(context).openHelper.writableDatabase
        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        db.execSQL("ALTER TABLE songs RENAME TO songs_temporarily_unavailable")
        try {
            assertTrue(runBlocking { runCatching { repository.songSummariesByIds(listOf(local.id)) }.isFailure })
            val player = service.startWithPendingRestore()
            service.awaitRestoreCompletion()
            assertEquals(0, player.mediaItemCount)
        } finally {
            db.execSQL("ALTER TABLE songs_temporarily_unavailable RENAME TO songs")
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }

        assertTrue(runBlocking { repository.songSummariesByIds(listOf(local.id)).containsKey(local.id) })
        assertEquals(ids, store.load()?.queueSongIds)
    }

    @Test
    fun confirmedMissingLocalSongStillRestoresRemainingRemoteItem() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = LibraryRepository(context)
        val deletedLocal = SongFixtures.song("cold-deleted-local")
        val remote = RemoteTrackSummary(RemoteTrackRef("audit-server", "item-2"), "Remote 2").toPlaybackSong()
        runBlocking { repository.save(emptyList(), 1_000L, ScanSource.DEVICE, 0) }
        val ids = listOf(deletedLocal.id, remote.id)
        val store = ServicePlaybackStateStore(context)
        store.save(
            ServicePlaybackSnapshot(
                queueSongIds = ids,
                currentIndex = 1,
                positionMs = 6_000L,
                repeatMode = Player.REPEAT_MODE_ALL,
                shuffleEnabled = false,
                playWhenReady = false,
                qualityMode = AudioQualityMode.HIFI,
                currentSongId = remote.id,
                playbackOrderIds = ids,
                sourceOrderIds = ids,
                queueRevision = 56L,
                remoteSongs = listOf(ServiceRemoteSongSnapshot.from(remote)),
            ),
        )

        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        try {
            val player = service.startWithPendingRestore()
            service.awaitRestoreCompletion()
            assertEquals(1, player.mediaItemCount)
            assertEquals(remote.id, player.currentMediaItem?.mediaId)
        } finally {
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }

        assertEquals(listOf(remote.id), store.load()?.queueSongIds)
    }

    @Test
    fun songSummariesByIdsChunksLargeLocalQueueAboveSqliteVariableLimit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = LibraryRepository(context)
        val songs = (1..1_250).map { index -> SongFixtures.song("cold-chunk-$index") }
        runBlocking {
            repository.save(songs, 1_000L, ScanSource.DEVICE, 25)
            val summaries = repository.songSummariesByIds(songs.map { it.id })
            assertEquals(1_250, summaries.size)
            assertEquals(songs.first().title, summaries[songs.first().id]?.title)
            assertEquals(songs.last().title, summaries[songs.last().id]?.title)
        }
    }

    private fun MicaMediaService.startWithPendingRestore(): MicaCompositePlayer {
        // buildService has attached the service. ServiceController.create() also calls
        // idleIfPaused(), which can publish a fast Room result before the user command.
        onCreate()
        assertTrue("Expected a pending cold restore", coldRestoreGateForTest().inFlight)

        val lifecycleField = MicaMediaService::class.java.getDeclaredField("playbackStackLifecycle")
        lifecycleField.isAccessible = true
        val lifecycle = lifecycleField.get(this) as PlaybackStackLifecycleOwner
        return requireNotNull(lifecycle.player).also { assertEquals(0, it.mediaItemCount) }
    }

    private fun MicaMediaService.awaitRestoreCompletion() {
        val gate = coldRestoreGateForTest()
        val main = shadowOf(Looper.getMainLooper())
        val deadline = System.nanoTime() + 5_000_000_000L
        while (gate.inFlight && System.nanoTime() < deadline) {
            main.idle()
            if (gate.inFlight) Thread.sleep(5)
        }
        assertFalse("Room restore never returned to the service", gate.inFlight)
        assertTrue(gate.finished)
        main.idle()
    }

    private fun MicaMediaService.coldRestoreGateForTest(): ServiceColdRestoreGate {
        val field = MicaMediaService::class.java.getDeclaredField("coldRestoreGate")
        field.isAccessible = true
        return field.get(this) as ServiceColdRestoreGate
    }
}
