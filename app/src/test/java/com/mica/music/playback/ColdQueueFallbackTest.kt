package com.mica.music.playback

import androidx.media3.common.MediaItem
import android.os.Looper
import com.mica.music.media.*
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.ScanSource
import org.junit.Assert.assertFalse
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.test.core.app.ApplicationProvider
import com.mica.music.audio.AudioQualityMode
import com.mica.music.data.PlaybackSession
import com.mica.music.data.PlaybackSongResolver
import com.mica.music.data.playback.ServicePlaybackSnapshot
import com.mica.music.data.playback.ServicePlaybackStateStore
import com.mica.music.media.ConfirmedPlaybackBoundary
import com.mica.music.testutil.SongFixtures
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
@org.robolectric.annotation.LooperMode(org.robolectric.annotation.LooperMode.Mode.PAUSED)
class ColdQueueFallbackTest {
    @Test
    fun confirmedMissingQueueFallsBackToLoadedLibrary() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val local = SongFixtures.song("audit-local")
        val ids = listOf(local.id)
        val store = ServicePlaybackStateStore(context)
        store.save(ServicePlaybackSnapshot(
            queueSongIds = ids, currentIndex = 0, positionMs = 8000L, repeatMode = Player.REPEAT_MODE_ALL,
            shuffleEnabled = false, playWhenReady = false, qualityMode = AudioQualityMode.HIFI,
            currentSongId = local.id, playbackOrderIds = ids, sourceOrderIds = ids, queueRevision = 55L,
            remoteSongs = emptyList()
        ))
        assertEquals(ids, store.load()?.queueSongIds)
        val connector = TestConnector()
        val d = StandardTestDispatcher(testScheduler)
        val app = PlayerController(context, connector, EmptySessionStorage(), PlaybackSongResolver { null },
            dispatcher = d, queueMirrorDispatcher = d, restoreDispatcher = d)
        val player = mockk<MediaController>(relaxed = true)
        every { player.mediaItemCount } returns 0
        every { player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) } returns true
        val repository = LibraryRepository(context)
        val available = listOf(SongFixtures.song("B"), SongFixtures.song("C"))
        repository.save(available, 1000L, ScanSource.DEVICE, 2)
        assertFalse(repository.songSummariesByIds(listOf(local.id)).containsKey(local.id))
        val controller = Robolectric.buildService(MicaMediaService::class.java)
        val service = controller.get()
        val previous = PlaybackPersistence.missingLocalQueueRevision
        val real = service.startWithPendingRestore()
        every { player.mediaItemCount } answers { real.mediaItemCount }
        every { player.setMediaItems(any<List<MediaItem>>(), any(), any()) } answers {
            val items = firstArg<List<MediaItem>>()
            real.setMediaItems(items, secondArg<Int>(), thirdArg<Long>())
        }
        try {
            app.connectIfNeeded()
            connector.connected(player)
            runCurrent()
            service.awaitRestoreCompletion()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(previous + 1, PlaybackPersistence.missingLocalQueueRevision)
            assertTrue(store.load()?.queueSongIds.isNullOrEmpty())
            val sync = LibraryPlaybackQueueCoordinator()
            sync.sync(
                "loaded",
                LibraryQueueSyncInput(available, available.map { it.id }, true, null) { id ->
                    available.find { it.id == id }
                },
                app.asLibraryPlaybackQueueTarget(),
            )
            assertEquals(available.map { it.id }, app.playbackQueueState.queue.map { it.id })
            runCurrent()
            service.awaitRestoreCompletion()
        } finally {
            app.release()
            controller.destroy()
            PlaybackPersistence.barrier().get(5, java.util.concurrent.TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertFalse(repository.songSummariesByIds(listOf(local.id)).containsKey(local.id))
        try {
            assertFalse(store.load()?.queueSongIds == ids)
        } finally {
            store.clear(sync = true)
        }
    }
    private class EmptySessionStorage : PlaybackSessionStorage {
        override fun save(session: PlaybackSession?, sync: Boolean) = Unit
        override fun load(): PlaybackSession? = null
        override fun clear() = Unit
    }

    private class TestConnector : MediaControllerConnector {
        lateinit var connected: (MediaController) -> Unit
        override fun connect(onConnected: (MediaController) -> Unit, onDisconnected: () -> Unit,
            onFailure: (Throwable) -> Unit, onPlaybackBoundary: (ConfirmedPlaybackBoundary) -> Unit,
            onPlaybackStackRebuilt: () -> Unit): MediaControllerConnection {
            connected = onConnected
            return object : MediaControllerConnection { override fun cancel() = Unit }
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