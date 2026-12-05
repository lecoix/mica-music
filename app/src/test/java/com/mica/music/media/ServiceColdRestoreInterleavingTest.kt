package com.mica.music.media

import android.content.Context
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.mica.music.audio.AudioQualityMode
import com.mica.music.data.ScanSource
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.playback.ServicePlaybackSnapshot
import com.mica.music.data.playback.ServicePlaybackStateStore
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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
        val service = controller.create().get()
        try {
            val player = service.compositePlayerForTest()
            // While Room cold-restore bootstrap is still pending / queued on mainHandler,
            // simulate the user starting a new queue and then clearing it back to empty.
            player.setMediaItems(listOf(SongMediaItemCodec.encode(newSong)), 0, 0L)
            assertEquals(1, player.mediaItemCount)
            player.clearMediaItems()
            assertEquals(0, player.mediaItemCount)

            // Wait for the background Room bootstrap coroutine and drain mainHandler callbacks.
            val deadline = System.nanoTime() + 5_000L * 1_000_000L
            while (System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                if (!service.coldRestoreGateForTest().inFlight &&
                    service.coldRestoreGateForTest().finished
                ) {
                    break
                }
                Thread.sleep(10L)
            }
            repeat(5) {
                shadowOf(Looper.getMainLooper()).idle()
            }

            assertEquals(0, player.mediaItemCount)
            val persistedIds = stateStore.load()?.queueSongIds.orEmpty()
            assertFalse(oldSongA.id in persistedIds)
            assertFalse(oldSongB.id in persistedIds)
        } finally {
            controller.destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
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
        val service = controller.create().get()
        try {
            val player = service.compositePlayerForTest()
            player.repeatMode = Player.REPEAT_MODE_OFF
            // User explicitly submits the same [A, B] queue starting from B at 0ms while cold
            // restore is still pending. Neither Room bootstrap nor ServicePlaybackStateCoordinator
            // may hijack playback back to A / 12s / REPEAT_MODE_ALL.
            player.setMediaItems(
                listOf(SongMediaItemCodec.encode(songA), SongMediaItemCodec.encode(songB)),
                1,
                0L,
            )

            val deadline = System.nanoTime() + 5_000L * 1_000_000L
            while (System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                if (!service.coldRestoreGateForTest().inFlight &&
                    service.coldRestoreGateForTest().finished
                ) {
                    break
                }
                Thread.sleep(10L)
            }
            repeat(5) {
                shadowOf(Looper.getMainLooper()).idle()
            }

            assertEquals(2, player.mediaItemCount)
            assertEquals(1, player.currentMediaItemIndex)
            assertEquals(songB.id, player.currentMediaItem?.mediaId)
            assertTrue("Expected position near 0ms, got ${player.currentPosition}", player.currentPosition < 5_000L)
            assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
        } finally {
            controller.destroy()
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
        val service = controller.create().get()
        val player = service.compositePlayerForTest()
        assertEquals(0, player.mediaItemCount)

        // Directly clear while the player is still empty (no intermediate non-empty queue).
        player.clearMediaItems()

        val deadline = System.nanoTime() + 5_000L * 1_000_000L
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (!service.coldRestoreGateForTest().inFlight &&
                service.coldRestoreGateForTest().finished
            ) {
                break
            }
            Thread.sleep(10L)
        }
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idle()
        }

        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()

        val persistedIds = stateStore.load()?.queueSongIds.orEmpty()
        assertTrue("Expected persisted snapshot to be cleared, got $persistedIds", persistedIds.isEmpty())
    }

    private fun MicaMediaService.compositePlayerForTest(): MicaCompositePlayer {
        val lifecycleField = MicaMediaService::class.java.getDeclaredField("playbackStackLifecycle")
        lifecycleField.isAccessible = true
        val lifecycle = lifecycleField.get(this) as PlaybackStackLifecycleOwner
        return requireNotNull(lifecycle.player)
    }

    private fun MicaMediaService.coldRestoreGateForTest(): ServiceColdRestoreGate {
        val field = MicaMediaService::class.java.getDeclaredField("coldRestoreGate")
        field.isAccessible = true
        return field.get(this) as ServiceColdRestoreGate
    }
}
