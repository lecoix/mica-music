package com.mica.music.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mica.music.data.PlaybackSongResolver
import com.mica.music.data.ScannerDeviceHostRule
import com.mica.music.data.Song
import com.mica.music.data.TrackMetadata
import com.mica.music.data.playback.ServicePlaybackStateStore
import com.mica.music.playback.PlayerController
import com.mica.music.testutil.ContractTestSupport.await
import com.mica.music.testutil.ContractTestSupport.connectMediaService
import com.mica.music.testutil.ContractTestSupport.createSilentWav
import com.mica.music.testutil.ContractTestSupport.onMain
import com.mica.music.testutil.ContractTestSupport.stopMediaServiceAndAwaitDestruction
import com.mica.music.testutil.ContractTestSupport.withLibrarySongs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ServicePlaybackRestorationContractTest {
    @get:Rule val host = ScannerDeviceHostRule()

    @Test
    fun serviceRecreationRestoresCurrentSongPositionAndRepeatWithoutAutoPlay() =
        withRestoreFixture(::verifyRecreation)

    @Test
    fun lateControllerAdoptsNewerServiceQueueAndCursorWithoutWritingBack() =
        withRestoreFixture { context, songs ->
            val store = ServicePlaybackStateStore(context)
            stopMediaServiceAndAwaitDestruction(context)
            store.clear(sync = true)
            val service = connectMediaService(context)
            val app = onMain {
                PlayerController(context, PlaybackSongResolver { id -> songs.firstOrNull { it.id == id } })
            }
            try {
                onMain {
                    service.setMediaItems(songs.map { SongMediaItemCodec.encode(it) }, 1, RESTORED_POSITION_MS)
                    service.prepare()
                    service.pause()
                }
                await("initial cursor persisted") {
                    store.load()?.let { it.queueSongIds.size == 2 && it.positionMs == RESTORED_POSITION_MS } == true
                }
                runBlocking {
                    withContext(Dispatchers.Main) {
                        assertTrue(app.bootstrapQueue { null })
                        assertEquals(songs.map(Song::id), app.playbackQueueState.queue.map(Song::id))
                        app.refreshQueueMetadata(songs.map { it.copy(title = "New " + it.title) })
                        service.seekTo(1, 600L)
                        service.removeMediaItem(0)
                    }
                }
                val remaining = listOf(songs.last().id)
                await("newer service edit persisted before connection") {
                    store.load()?.let { it.queueSongIds == remaining && it.positionMs == 600L } == true
                }
                onMain { app.connectIfNeeded() }
                await("adopt live service after local hydration") {
                    onMain {
                        app.isConnected && app.playbackQueueState.queue.map(Song::id) == remaining &&
                            app.uiPositionMs() == 600 && service.mediaItemCount == 1 &&
                            service.currentPosition == 600L && !service.playWhenReady
                    }
                }
                assertTrue(PlaybackPersistence.awaitDrain(5_000L))
                val finalSnapshot = checkNotNull(store.load())
                assertEquals(remaining, finalSnapshot.queueSongIds)
                assertEquals(600L, finalSnapshot.positionMs)
            } finally {
                onMain { app.release(); service.release() }
                stopMediaServiceAndAwaitDestruction(context)
                store.clear(sync = true)
            }
        }

    private fun withRestoreFixture(block: (Context, List<Song>) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val files = listOf(
            createSilentWav(context.cacheDir, "restore-one", 4),
            createSilentWav(context.cacheDir, "restore-two", 4),
        )
        val songs = files.mapIndexed { index, file -> testSong("restore-$index", file) }
        try {
            withLibrarySongs(context, songs) { block(context, songs) }
        } finally {
            files.forEach(File::delete)
        }
    }

    private fun verifyRecreation(context: Context, songs: List<Song>) {
        val store = ServicePlaybackStateStore(context)
        val items = songs.map { SongMediaItemCodec.encode(it) }
        var first: MediaController? = null
        var restored: MediaController? = null
        try {
            stopMediaServiceAndAwaitDestruction(context)
            store.clear(sync = true)

            val firstController = connectMediaService(context)
            first = firstController
            onMain {
                firstController.setMediaItems(items)
                firstController.repeatMode = Player.REPEAT_MODE_ALL
                firstController.seekTo(1, RESTORED_POSITION_MS)
                firstController.prepare()
                firstController.pause()
            }
            await("service snapshot") {
                store.load()?.let { snapshot ->
                    snapshot.currentSongId == "restore-1" &&
                        snapshot.repeatMode == Player.REPEAT_MODE_ALL &&
                        snapshot.positionMs >= RESTORED_POSITION_MS
                } == true
            }

            onMain { firstController.release() }
            first = null
            stopMediaServiceAndAwaitDestruction(context)

            restored = connectMediaService(context)
            // A second setMediaItems is a new command that resets the cursor. Observe the
            // service's own restore first, without publishing anything from the controller.
            await("restored service state") {
                onMain {
                    restored.mediaItemCount == 2 &&
                        restored.currentMediaItem?.mediaId == "restore-1" &&
                        restored.currentPosition >= RESTORED_POSITION_MS &&
                        restored.repeatMode == Player.REPEAT_MODE_ALL
                }
            }

            onMain {
                assertEquals(1, restored.currentMediaItemIndex)
                assertFalse(restored.playWhenReady)
                assertFalse(restored.isPlaying)
                assertEquals(songs.map(Song::id), List(restored.mediaItemCount) { restored.getMediaItemAt(it).mediaId })
                restored.setMediaItems(items)
            }
            await("explicit queue replacement wins in player and storage") {
                onMain { restored.currentMediaItemIndex == 0 && restored.currentPosition == 0L } &&
                    store.load()?.let { it.currentSongId == songs.first().id && it.positionMs == 0L } == true
            }
        } finally {
            first?.let { onMain { it.release() } }
            restored?.let { onMain { it.release() } }
            stopMediaServiceAndAwaitDestruction(context)
            store.clear(sync = true)
        }
    }

    private fun testSong(id: String, file: File) = Song(
        id = id,
        title = id,
        artist = "Mica",
        album = "Contract",
        durationSec = 4,
        metadata = TrackMetadata(
            containerName = "WAV",
            sampleRateHz = 8_000,
            bitsPerSample = 16,
            bitrateKbps = 128,
            channelCount = 1,
            playbackMimeType = "audio/wav",
        ),
        albumArtUri = null,
        coverColorArgb = 0,
        mediaUri = Uri.fromFile(file).toString(),
        fileName = file.name,
    )

    private companion object {
        const val RESTORED_POSITION_MS = 1_250L
    }
}
