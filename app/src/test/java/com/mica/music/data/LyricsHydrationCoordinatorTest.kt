package com.mica.music.data

import com.mica.music.data.remote.RemoteMediaIdCodec
import com.mica.music.data.remote.RemoteTrackRef
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsHydrationCoordinatorTest {

    @Test
    fun unifiesTransientLocalAndRemoteRoutingThroughSingleCacheSeam() = runTest {
        val cache = LyricsCacheCoordinator()
        val transientLyrics = SongFixtures.song("transient-doc").lyricsDocument
        val localLyrics = SongFixtures.song("local-doc").lyricsDocument
        val remoteLyrics = SongFixtures.song("remote-doc").lyricsDocument

        val transientSong = SongFixtures.song("external_1").copy(
            source = SongSource.TRANSIENT_EXTERNAL,
            lyricsDocument = transientLyrics,
            lyricsLoaded = true,
        )
        var localLoads = 0
        var remoteLoads = 0
        var lastRemotePriority: List<LyricsSlot>? = null

        val coordinator = LyricsHydrationCoordinator(
            cache = cache,
            transientSongById = { id -> transientSong.takeIf { it.id == id } },
            localLyricsDataVersion = { 14 },
            loadLocalLyricsOrNull = { _, _, _ ->
                localLoads += 1
                localLyrics
            },
            remoteHydrator = { song, priority, _ ->
                remoteLoads += 1
                lastRemotePriority = priority
                val cached = cache.load(song.id, "remote-rev:${priority.joinToString(",")}", 4) {
                    remoteLyrics
                }
                LyricsHydrationResult.Settled(cached)
            },
            ioDispatcher = Dispatchers.Unconfined,
        )

        // 1. Decoded transient MediaItem (lyricsLoaded=false) resolves from TransientPlaybackCatalog.
        val decodedTransient = transientSong.copy(lyricsDocument = LyricsDocument(), lyricsLoaded = false)
        val transientOutcome = coordinator.hydrate(decodedTransient)
        assertEquals(LyricsHydrationResult.Settled(transientLyrics), transientOutcome)

        // 2. Local song caches canonical revision and serves synchronous peekCached on repeat reads.
        val localSong = SongFixtures.song("local-1").copy(lyricsDocument = LyricsDocument(), lyricsLoaded = false)
        val firstLocal = coordinator.hydrate(localSong)
        val peekedLocal = coordinator.peekCached(localSong)
        assertEquals(LyricsHydrationResult.Settled(localLyrics), firstLocal)
        assertEquals(LyricsHydrationResult.Settled(localLyrics), peekedLocal)
        assertEquals(1, localLoads)

        // 3. Remote song forwards user slot priority without re-entering cache permits.
        val remoteId = RemoteMediaIdCodec.encode(RemoteTrackRef("smb-1", "album/track.flac"))
        val remoteSong = SongFixtures.song(remoteId).copy(
            source = SongSource.REMOTE,
            lyricsDocument = LyricsDocument(),
            lyricsLoaded = false,
        )
        val customPriority = listOf(LyricsSlot.EMBEDDED, LyricsSlot.EXTERNAL_LRC, LyricsSlot.EXTERNAL_TTML)
        val remoteOutcome = coordinator.hydrate(remoteSong, priority = customPriority)
        assertEquals(LyricsHydrationResult.Settled(remoteLyrics), remoteOutcome)
        assertEquals(customPriority, lastRemotePriority)
        assertEquals(1, remoteLoads)
    }

    @Test
    fun staleInFlightLoadInvalidatedBeforeReturnCannotPoisonUpdatedLyrics() = runTest {
        val cache = LyricsCacheCoordinator()
        val oldLyrics = SongFixtures.song("old-lyrics").lyricsDocument
        val freshLyrics = SongFixtures.song("fresh-lyrics").lyricsDocument
        val firstLoadEntered = CompletableDeferred<Unit>()
        val releaseFirstLoad = CompletableDeferred<Unit>()
        var committedDocument: LyricsDocument? = oldLyrics

        val coordinator = LyricsHydrationCoordinator(
            cache = cache,
            localLyricsDataVersion = { 14 },
            loadLocalLyricsOrNull = { _, _, _ ->
                if (!firstLoadEntered.isCompleted) {
                    firstLoadEntered.complete(Unit)
                    releaseFirstLoad.await()
                    oldLyrics
                } else {
                    committedDocument
                }
            },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val song = SongFixtures.song("interleaved-song").copy(
            lyricsDocument = LyricsDocument(),
            lyricsLoaded = false,
        )

        val staleJob = async {
            coordinator.hydrate(song, useCallerDispatcher = true)
        }
        firstLoadEntered.await()

        // Newer lyrics batch commits and invalidates the song while the old load is paused at IO boundary.
        committedDocument = freshLyrics
        cache.invalidateSongs(listOf(song.id))

        // Release old IO: coordinator must discard stale generation and reload the fresh committed lyrics.
        releaseFirstLoad.complete(Unit)
        val finalOutcome = staleJob.await()

        assertEquals(LyricsHydrationResult.Settled(freshLyrics), finalOutcome)
        assertEquals(LyricsHydrationResult.Settled(freshLyrics), coordinator.peekCached(song))
    }

    @Test
    fun uncommittedNullLocalSongDoesNotPoisonCacheBeforeCommitCompletes() = runTest {
        val cache = LyricsCacheCoordinator()
        val committedLyrics = SongFixtures.song("committed-lyrics").lyricsDocument
        var songExistsInStore = false
        val coordinator = LyricsHydrationCoordinator(
            cache = cache,
            localLyricsDataVersion = { 14 },
            loadLocalLyricsOrNull = { _, _, _ ->
                if (songExistsInStore) committedLyrics else null
            },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val song = SongFixtures.song("pending-commit").copy(
            lyricsDocument = LyricsDocument(),
            lyricsLoaded = false,
        )

        val beforeCommit = coordinator.hydrate(song, useCallerDispatcher = true)
        assertTrue(beforeCommit is LyricsHydrationResult.TransientUnavailable)
        assertNull(coordinator.peekCached(song))

        songExistsInStore = true
        val afterCommit = coordinator.hydrate(song, useCallerDispatcher = true)
        assertEquals(LyricsHydrationResult.Settled(committedLyrics), afterCommit)
        assertEquals(LyricsHydrationResult.Settled(committedLyrics), coordinator.peekCached(song))
    }
}
