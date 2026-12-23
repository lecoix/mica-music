package com.mica.music.media

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ExoPlaybackException
import com.mica.music.R
import com.mica.music.testutil.SongFixtures
import io.mockk.every
import io.mockk.slot
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class ServicePlaybackEngineCoordinatorTest {

    @Test
    fun selectingSecondRemoteItemStartsItsActualExoPlayback() {
        val items = listOf("first.wav", "second.flac").map { name ->
            RemoteMediaItemCodec.encode(
                com.mica.music.data.remote.RemoteTrackSummary(
                    ref = com.mica.music.data.remote.RemoteTrackRef("smb-gate", name),
                    title = name,
                    artist = "",
                    album = "",
                    durationSec = 90,
                    fileName = name,
                    suffix = name.substringAfterLast('.'),
                    mimeTypeHint = if (name.endsWith("flac")) "audio/flac" else "audio/wav",
                ),
            )
        }
        val exo = mockExoWithQueue(items, currentIndex = 0)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = MicaCompositePlayer(exo),
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.onSelectMediaItem(1, 0L)

        verify(exactly = 1) { exo.seekTo(1, 0L) }
        verify { exo.playWhenReady = true }
        coordinator.release()
    }

    @Test
    fun musicVideoErrorRebuildsCurrentItemAsAudioOnlyOnceAtSamePosition() {
        val song = SongFixtures.song("mv").copy(
            musicVideoUri = "content://library/mv.mp4",
            musicVideoRevision = "content://library/mv.mp4|123|456",
        )
        val item = MusicVideoPlaybackPolicyCodec.withEnabled(SongMediaItemCodec.encode(song), true)
        val error = ExoPlaybackException.createForSource(
            IOException("bad video"),
            ExoPlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )
        val exo = mockExoWithQueue(listOf(item), currentIndex = 0, positionMs = 12_345L)
        every { exo.playerError } returns error
        val submitted = slot<List<MediaItem>>()
        every { exo.setMediaItems(capture(submitted), 0, 12_345L) } returns Unit
        val player = MicaCompositePlayer(exo)
        var ordinaryFailure: PlaybackFailure? = null
        var fallbackSongId: String? = null
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.onPlaybackFailure = { ordinaryFailure = it }
        coordinator.onMusicVideoFallback = { fallbackSongId = it.id }
        coordinator.start()
        coordinator.onSelectMediaItem(0, 12_345L)

        coordinator.onPlayerError(error)

        val recovered = submitted.captured.single()
        assertFalse(MusicVideoPlaybackPolicyCodec.isEnabled(recovered))
        assertEquals(song.musicVideoRevision, MusicVideoPlaybackPolicyCodec.fallbackRevision(recovered))
        assertEquals("mv", fallbackSongId)
        assertEquals(null, ordinaryFailure)
        coordinator.release()
    }

    @Test
    fun offloadAudioTrackErrorDelegatesToCircuitBreakerWithoutRecordingOrdinaryFailure() {
        val song = SongFixtures.song("mp3-offload", container = "MP3", mime = "audio/mpeg")
        val items = listOf(
            SongMediaItemCodec.encode(song),
            SongMediaItemCodec.encode(SongFixtures.song("next", container = "MP3", mime = "audio/mpeg")),
        )
        val error = ExoPlaybackException.createForRenderer(
            IllegalStateException("offload init failed"),
            "MediaCodecAudioRenderer",
            0,
            Format.Builder().setSampleMimeType("audio/mpeg").build(),
            C.FORMAT_HANDLED,
            false,
            ExoPlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
        )
        val exo = mockExoWithQueue(items, currentIndex = 0, positionMs = 4_000L)
        every { exo.playerError } returns error
        val player = MicaCompositePlayer(exo)
        var ordinaryFailure: PlaybackFailure? = null
        var offloadFallbackCalls = 0
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.onPlaybackFailure = { ordinaryFailure = it }
        coordinator.onOffloadErrorFallback = {
            offloadFallbackCalls++
            true
        }
        coordinator.start()
        coordinator.onSelectMediaItem(0, 4_000L)

        coordinator.onPlayerError(error)

        assertEquals(1, offloadFallbackCalls)
        assertEquals(null, ordinaryFailure)
        verify(exactly = 0) { exo.setMediaItems(any<List<MediaItem>>(), any(), any()) }
        coordinator.release()
    }

    @Test
    fun sameMusicVideoRevisionTripsCircuitBreakerOnlyOnce() {
        val registry = MusicVideoFailureRegistry()

        assertTrue(registry.tripIfFirst("song", "revision"))
        assertFalse(registry.tripIfFirst("song", "revision"))
        assertTrue(registry.tripIfFirst("song", "new-revision"))
    }

    @Test
    fun playbackStateControlsSpectrumClockWithoutAnActiveRequest() {
        val player = MicaCompositePlayer(mockExoWithQueue(emptyList(), currentIndex = 0))
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )

        try {
            coordinator.onIsPlayingChanged(true)
            assertTrue(MicaSpectrumAnalyzer.isPlaybackAdvancing())

            coordinator.onIsPlayingChanged(false)
            assertFalse(MicaSpectrumAnalyzer.isPlaybackAdvancing())
        } finally {
            MicaSpectrumAnalyzer.setPlaybackAdvancing(false)
        }
    }

    @Test
    fun automaticPositionDiscontinuityPublishesExactPlaybackBoundary() {
        val first = SongMediaItemCodec.encode(SongFixtures.song("first"))
        val second = SongMediaItemCodec.encode(SongFixtures.song("second"))
        val player = MicaCompositePlayer(mockExoWithQueue(listOf(first, second), currentIndex = 1))
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        val boundaries = mutableListOf<ConfirmedPlaybackBoundary>()
        coordinator.onPlaybackBoundary = boundaries::add

        coordinator.onPositionDiscontinuity(
            positionInfo(first, mediaItemIndex = 0, positionMs = 59_900L),
            positionInfo(second, mediaItemIndex = 1, positionMs = 0L),
            Player.DISCONTINUITY_REASON_AUTO_TRANSITION,
        )
        coordinator.onPositionDiscontinuity(
            positionInfo(second, mediaItemIndex = 1, positionMs = 59_900L),
            positionInfo(second, mediaItemIndex = 1, positionMs = 0L),
            Player.DISCONTINUITY_REASON_AUTO_TRANSITION,
        )

        assertEquals(
            listOf(
                ConfirmedPlaybackBoundary("first", "second", 59_900L, 0L),
                ConfirmedPlaybackBoundary("second", "second", 59_900L, 0L),
            ),
            boundaries,
        )
    }

    @Test
    fun seekPositionDiscontinuityDoesNotPublishPlaybackBoundary() {
        val item = SongMediaItemCodec.encode(SongFixtures.song("song"))
        val player = MicaCompositePlayer(mockExoWithQueue(listOf(item), currentIndex = 0))
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        val boundaries = mutableListOf<ConfirmedPlaybackBoundary>()
        coordinator.onPlaybackBoundary = boundaries::add

        coordinator.onPositionDiscontinuity(
            positionInfo(item, mediaItemIndex = 0, positionMs = 59_900L),
            positionInfo(item, mediaItemIndex = 0, positionMs = 0L),
            Player.DISCONTINUITY_REASON_SEEK,
        )

        assertEquals(emptyList<ConfirmedPlaybackBoundary>(), boundaries)
    }

    @Test
    fun positionDiscontinuityClearsBufferedSpectrumPcm() {
        val item = SongMediaItemCodec.encode(SongFixtures.song("song"))
        val player = MicaCompositePlayer(mockExoWithQueue(listOf(item), currentIndex = 0))
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )

        try {
            MicaSpectrumAnalyzer.setEnabled(true)
            MicaSpectrumAnalyzer.setAnalysisActive(true)
            MicaSpectrumAnalyzer.processPcmBuffer(
                buffer = ByteArray(4_096 * 2 * 2),
                offset = 0,
                length = 4_096 * 2 * 2,
                encoding = android.media.AudioFormat.ENCODING_PCM_16BIT,
                sampleRateHz = 44_100,
                channelCount = 2,
            )
            assertTrue(MicaSpectrumAnalyzer.queuedPcmSampleCount() > 0)

            coordinator.onPositionDiscontinuity(
                positionInfo(item, mediaItemIndex = 0, positionMs = 10_000L),
                positionInfo(item, mediaItemIndex = 0, positionMs = 30_000L),
                Player.DISCONTINUITY_REASON_SEEK,
            )

            assertEquals(0, MicaSpectrumAnalyzer.queuedPcmSampleCount())
        } finally {
            MicaSpectrumAnalyzer.setEnabled(false)
        }
    }

    @Test
    fun dffSelectionStopsOldPlaybackAndCannotRestartIt() {
        val dff = SongFixtures.song(
            "dff",
            container = "DSD",
            mime = "audio/x-dsdiff",
            fileExtension = "dff",
        ).copy(fileName = "track.dff")
        val item = SongMediaItemCodec.encode(dff)
        val exo = mockExoWithQueue(listOf(item), currentIndex = 0)
        val player = MicaCompositePlayer(exo)
        var failure: PlaybackFailure? = null
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.onPlaybackFailure = { failure = it }
        coordinator.start()

        coordinator.onSelectMediaItem(0, 0L)

        verify(exactly = 0) { exo.setMediaItems(any<List<MediaItem>>(), any(), any()) }
        verify(exactly = 1) { exo.seekTo(0, 0L) }
        verify(exactly = 1) { exo.pause() }
        verify(exactly = 0) { exo.prepare() }
        assertEquals(
            RuntimeEnvironment.getApplication().getString(R.string.playback_error_dff_unsupported),
            failure?.message,
        )

        coordinator.playCurrent()

        verify(exactly = 0) { exo.play() }
        coordinator.release()
    }

    @Test
    fun indexedSelectionPreservesPausedIntentDuringRestore() {
        val items = listOf(
            SongMediaItemCodec.encode(SongFixtures.song("first")),
            SongMediaItemCodec.encode(SongFixtures.song("second")),
        )
        val exo = mockExoWithQueue(items, currentIndex = 0, playWhenReady = false)
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()

        player.playWhenReady = false
        player.seekTo(1, 12_345L)

        verify(exactly = 0) { exo.setMediaItems(any<List<MediaItem>>(), any(), any()) }
        verify(exactly = 1) { exo.seekTo(1, 12_345L) }
        verify(atLeast = 1) { exo.playWhenReady = false }
        verify(exactly = 0) { exo.play() }
        coordinator.release()
    }

    @Test
    fun supportedSongStartsExoPlayback() {
        val flac = SongFixtures.song("flac", container = "FLAC", mime = "audio/flac")
        val item = SongMediaItemCodec.encode(flac)
        val exo = mockExoWithQueue(listOf(item), currentIndex = 0)
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()

        coordinator.onSelectMediaItem(0, 1_500L)

        verify(exactly = 0) { exo.setMediaItems(any<List<MediaItem>>(), any(), any()) }
        verify(exactly = 1) { exo.seekTo(0, 1_500L) }
        verify(exactly = 0) { exo.prepare() }
        coordinator.release()
    }

    @Test
    fun alignedQueueOverrideReusesExistingExoPlaylist() {
        val first = SongMediaItemCodec.encode(SongFixtures.song("first"))
        val second = SongMediaItemCodec.encode(SongFixtures.song("second"))
        val items = listOf(first, second)
        val exo = mockExoWithQueue(items, currentIndex = 0)
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()
        PendingPlaybackNavigation.prepare("second", items)

        player.seekTo(1, 0L)

        verify(exactly = 0) { exo.setMediaItems(any<List<MediaItem>>(), any(), any()) }
        verify(exactly = 1) { exo.seekTo(1, 0L) }
        coordinator.release()
    }

    @Test
    fun changedQueueOverrideStillRebuildsExoPlaylistOnce() {
        val first = SongMediaItemCodec.encode(SongFixtures.song("first"))
        val second = SongMediaItemCodec.encode(SongFixtures.song("second"))
        val exo = mockExoWithQueue(listOf(first), currentIndex = 0)
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()
        PendingPlaybackNavigation.prepare("second", listOf(first, second))

        player.seekTo(1, 0L)

        verify(exactly = 1) {
            exo.setMediaItems(match { it.map(MediaItem::mediaId) == listOf("first", "second") }, 1, 0L)
        }
        coordinator.release()
    }

    @Test
    fun skipToPreviousSeeksToStartWhenPastThreshold() {
        val song = SongFixtures.song()
        val item = SongMediaItemCodec.encode(song)
        val exo = mockExoWithQueue(listOf(item), currentIndex = 0, positionMs = 5_000L)
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()

        coordinator.onSkipToPrevious()

        verify(exactly = 1) { exo.seekTo(0L) }
        coordinator.release()
    }

    @Test
    fun skipToNextUsesAdjacentPlaylistItem() {
        val items = listOf("first", "second", "third", "fourth")
            .map { SongMediaItemCodec.encode(SongFixtures.song(it)) }
        val exo = mockExoWithQueue(items, currentIndex = 1)
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()

        coordinator.onSkipToNext()

        verify(exactly = 1) { exo.seekTo(2, 0L) }
        coordinator.release()
    }

    @Test
    fun decodeFailureInvokesCallbackAndAutoSkipsWhenPossible() {
        val songs = listOf(
            SongFixtures.song("first", container = "FLAC", mime = "audio/flac"),
            SongFixtures.song("second", container = "FLAC", mime = "audio/flac"),
        )
        val items = songs.map(SongMediaItemCodec::encode)
        val error = ExoPlaybackException.createForRenderer(
            IllegalStateException("Decoder failed"),
            "AudioRenderer",
            0,
            Format.Builder().setSampleMimeType("audio/flac").build(),
            C.FORMAT_HANDLED,
            false,
            ExoPlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        val exo = mockExoWithQueue(items, currentIndex = 0)
        every { exo.playerError } returns error
        val player = MicaCompositePlayer(exo)
        var failure: PlaybackFailure? = null
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.onPlaybackFailure = { failure = it }
        coordinator.start()
        coordinator.onSelectMediaItem(0, 0L)

        coordinator.onPlayerError(error)

        assertNotNull(failure)
        assertEquals(PlaybackFailureKind.DECODE_FAILED, failure?.kind)
        verify(atLeast = 1) {
            exo.setMediaItems(any<List<MediaItem>>(), any(), any())
        }
        coordinator.release()
    }

    @Test
    fun decodeFailureUsesEffectiveShuffleSuccessorInsteadOfPhysicalNeighbor() {
        val songs = listOf(
            SongFixtures.song("first", container = "FLAC", mime = "audio/flac"),
            SongFixtures.song("second", container = "FLAC", mime = "audio/flac"),
            SongFixtures.song("third", container = "FLAC", mime = "audio/flac"),
        )
        val items = songs.map(SongMediaItemCodec::encode)
        val error = ExoPlaybackException.createForRenderer(
            IllegalStateException("Decoder failed"),
            "AudioRenderer",
            0,
            Format.Builder().setSampleMimeType("audio/flac").build(),
            C.FORMAT_HANDLED,
            false,
            ExoPlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        val exo = mockExoWithQueue(items, currentIndex = 0)
        every { exo.playerError } returns error
        every { exo.shuffleModeEnabled } returns true
        every { exo.nextMediaItemIndex } returns 2
        val player = MicaCompositePlayer(exo)
        var failure: PlaybackFailure? = null
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.onPlaybackFailure = { failure = it }
        coordinator.start()
        coordinator.onSelectMediaItem(0, 0L)

        coordinator.onPlayerError(error)

        assertNotNull(failure)
        assertEquals(PlaybackFailureKind.DECODE_FAILED, failure?.kind)
        verify(atLeast = 1) {
            exo.setMediaItems(any<List<MediaItem>>(), 2, any())
        }
        coordinator.release()
    }

    @Test
    fun usbOutputFailureStopsOnCurrentItemInsteadOfAutoSkipping() {
        val songs = listOf(
            SongFixtures.song("first", container = "DSD", mime = "audio/x-dsf").copy(fileName = "first.dsf"),
            SongFixtures.song("second", container = "MP3", mime = "audio/mpeg"),
        )
        val items = songs.map(SongMediaItemCodec::encode)
        val cause = IllegalStateException("DoP alternate setting is unavailable").apply {
            stackTrace = arrayOf(
                StackTraceElement(
                    "com.mica.music.media.usbhybrid.UsbHybridDsdRenderer",
                    "configure",
                    "UsbHybridDsdRenderer.kt",
                    134,
                ),
            )
        }
        val error = ExoPlaybackException.createForRenderer(
            cause,
            "UsbHybridDsdRenderer",
            1,
            Format.Builder().setSampleMimeType("audio/x-dsf").build(),
            C.FORMAT_HANDLED,
            false,
            ExoPlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        )
        val exo = mockExoWithQueue(items, currentIndex = 0)
        every { exo.playerError } returns error
        val player = MicaCompositePlayer(exo)
        var failure: PlaybackFailure? = null
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.onPlaybackFailure = { failure = it }
        coordinator.start()
        coordinator.onSelectMediaItem(0, 0L)

        coordinator.onPlayerError(error)

        assertNotNull(failure)
        assertEquals(PlaybackFailureKind.OUTPUT_FAILED, failure?.kind)
        verify(exactly = 0) {
            exo.setMediaItems(any<List<MediaItem>>(), any(), any())
        }
        coordinator.release()
    }

    @Test
    fun duplicateStartAtIsSkippedOnlyWhenPlaybackIsHealthy() {
        val flac = SongFixtures.song("flac", container = "FLAC", mime = "audio/flac")
        val item = SongMediaItemCodec.encode(flac)
        val exo = mockExoWithQueue(listOf(item), currentIndex = 0, positionMs = 0L)
        every { exo.isPlaying } returns false
        every { exo.playbackState } returns Player.STATE_READY
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()
        coordinator.onSelectMediaItem(0, 0L)
        coordinator.onSelectMediaItem(0, 0L)

        verify(exactly = 0) { exo.setMediaItems(any<List<MediaItem>>(), any(), any()) }
        verify(atLeast = 2) { exo.seekTo(0, 0L) }
        coordinator.release()
    }

    @Test
    fun duplicateStartAtWhilePlayingDoesNotRestartExo() {
        val flac = SongFixtures.song("flac", container = "FLAC", mime = "audio/flac")
        val item = SongMediaItemCodec.encode(flac)
        val exo = mockExoWithQueue(listOf(item), currentIndex = 0, positionMs = 100L)
        every { exo.isPlaying } returns true
        val player = MicaCompositePlayer(exo)
        val coordinator = ServicePlaybackEngineCoordinator(
            player = player,
            context = RuntimeEnvironment.getApplication(),
        )
        coordinator.start()
        coordinator.onSelectMediaItem(0, 100L)
        coordinator.onSelectMediaItem(0, 100L)

        verify(exactly = 0) { exo.setMediaItems(any<List<MediaItem>>(), any(), any()) }
        verify(exactly = 1) { exo.seekTo(0, 100L) }
        coordinator.release()
    }

    private fun mockExoWithQueue(
        items: List<MediaItem>,
        currentIndex: Int,
        positionMs: Long = 0L,
        playWhenReady: Boolean = true,
    ): ExoPlayer {
        val exo = mockk<ExoPlayer>(relaxed = true)
        every { exo.mediaItemCount } returns items.size
        every { exo.getMediaItemAt(any()) } answers { items[firstArg()] }
        every { exo.currentMediaItem } returns items.getOrNull(currentIndex)
        every { exo.currentMediaItemIndex } returns currentIndex
        every { exo.currentPosition } returns positionMs
        every { exo.playbackState } returns Player.STATE_READY
        every { exo.playWhenReady } returns playWhenReady
        return exo
    }

    private fun positionInfo(
        item: MediaItem,
        mediaItemIndex: Int,
        positionMs: Long,
    ) = Player.PositionInfo(
        null,
        mediaItemIndex,
        item,
        null,
        mediaItemIndex,
        positionMs,
        positionMs,
        -1,
        -1,
    )
}
