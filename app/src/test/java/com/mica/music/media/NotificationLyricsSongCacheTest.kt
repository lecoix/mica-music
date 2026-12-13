package com.mica.music.media

import android.os.Handler
import android.os.Looper
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsSlot
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.remote.RemoteMediaIdCodec
import com.mica.music.data.remote.RemoteTrackRef
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class NotificationLyricsSongCacheTest {
    @Before
    fun clearSharedCache() {
        SharedLyricsMemoryCache.clear()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun loadsCurrentSongLyricsOnDemandAndCachesThem() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val song = SongFixtures.song("lyric-song")
        var loadCount = 0
        var callbacks = 0
        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = { spec ->
                loadCount += 1
                song.takeIf { it.id == spec.songId }
            },
        )
        val decoded = song.copy(lyricsDocument = LyricsDocument())

        val first = cache.songWithLyrics(decoded, "revision-1", 1, emptyList()) { callbacks += 1 }
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        val second = cache.songWithLyrics(decoded, "revision-1", 1, emptyList()) { callbacks += 1 }

        assertEquals(LyricsDocument(), first.lyricsDocument)
        assertEquals(song.lyricsDocument, second.lyricsDocument)
        assertEquals(1, loadCount)
        assertEquals(1, callbacks)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun reloadsLyricsWhenRevisionChangesForSameSong() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        var stored = SongFixtures.song("lyric-song")
        var loadCount = 0
        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = {
                loadCount += 1
                stored
            },
        )
        val decoded = stored.copy(lyricsDocument = LyricsDocument())

        cache.songWithLyrics(decoded, "revision-1", 1, emptyList()) {}
        scope.advanceUntilIdle()
        stored = stored.copy(lyricsDocument = LyricsDocument())
        cache.songWithLyrics(decoded, "revision-2", 1, emptyList()) {}
        scope.advanceUntilIdle()

        assertEquals(2, loadCount)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun reloadsLyricsWhenDataVersionChangesForSameRevision() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val song = SongFixtures.song("lyric-song")
        var loadCount = 0
        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = {
                loadCount += 1
                song
            },
        )
        val decoded = song.copy(lyricsDocument = LyricsDocument())

        cache.songWithLyrics(decoded, "same-revision", 1, emptyList()) {}
        scope.advanceUntilIdle()
        cache.songWithLyrics(decoded, "same-revision", 2, emptyList()) {}
        scope.advanceUntilIdle()

        assertEquals(2, loadCount)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun loaderUsesPriorityCapturedByRequest() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val song = SongFixtures.song("priority-song")
        val capturedPriority = listOf(
            LyricsSlot.EMBEDDED,
            LyricsSlot.EXTERNAL_LRC,
            LyricsSlot.EXTERNAL_TTML,
        )
        var loadedPriority: List<LyricsSlot>? = null
        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = { spec ->
                loadedPriority = spec.priority
                song
            },
        )

        cache.request(
            decoded = song.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(song.id, "revision", 1, capturedPriority),
        ) {}
        scope.advanceUntilIdle()

        assertEquals(capturedPriority, loadedPriority)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun reportsLoadFailureInsteadOfTreatingItAsAbsentLyrics() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val song = SongFixtures.song("failure-song")
        var result: NotificationLyricsLoadState? = null
        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = { error("storage unavailable") },
        )

        cache.request(
            decoded = song.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(song.id, "revision", 1, emptyList()),
        ) { result = it }
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(result is NotificationLyricsLoadState.Failed)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun concurrentRemoteNotificationLyricsDoNotDeadlockSharedLyricsCache() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val remoteIdA = RemoteMediaIdCodec.encode(RemoteTrackRef("smb-1", "album/a.flac"))
        val remoteIdB = RemoteMediaIdCodec.encode(RemoteTrackRef("smb-1", "album/b.flac"))
        val songA = SongFixtures.song(remoteIdA)
        val songB = SongFixtures.song(remoteIdB)
        val localSong = SongFixtures.song("local-song")
        val enteredInnerA = CompletableDeferred<Unit>()
        val enteredInnerB = CompletableDeferred<Unit>()
        val releaseRemoteLoads = CompletableDeferred<Unit>()
        var resultA: NotificationLyricsLoadState? = null
        var resultB: NotificationLyricsLoadState? = null
        var resultLocal: NotificationLyricsLoadState? = null

        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = { spec ->
                when (spec.songId) {
                    remoteIdA -> {
                        val doc = SharedLyricsMemoryCache.load(
                            songId = remoteIdA,
                            revision = "remote-lyrics-v2:a",
                            lyricsDataVersion = 4,
                        ) {
                            enteredInnerA.complete(Unit)
                            releaseRemoteLoads.await()
                            songA.lyricsDocument
                        }
                        songA.copy(lyricsDocument = doc, lyricsLoaded = true)
                    }
                    remoteIdB -> {
                        val doc = SharedLyricsMemoryCache.load(
                            songId = remoteIdB,
                            revision = "remote-lyrics-v2:b",
                            lyricsDataVersion = 4,
                        ) {
                            enteredInnerB.complete(Unit)
                            releaseRemoteLoads.await()
                            songB.lyricsDocument
                        }
                        songB.copy(lyricsDocument = doc, lyricsLoaded = true)
                    }
                    else -> localSong
                }
            },
        )

        cache.request(
            decoded = songA.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(remoteIdA, "notif-rev-a", 1, emptyList()),
        ) { resultA = it }
        cache.request(
            decoded = songB.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(remoteIdB, "notif-rev-b", 1, emptyList()),
        ) { resultB = it }
        cache.request(
            decoded = localSong.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(localSong.id, "local-rev", 1, emptyList()),
        ) { resultLocal = it }

        scope.runCurrent()
        // Both remote loads must reach their inner SharedLyricsMemoryCache.load without
        // deadlocking on the 2-permit semaphore.
        assertTrue(enteredInnerA.isCompleted)
        assertTrue(enteredInnerB.isCompleted)

        releaseRemoteLoads.complete(Unit)
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            songA.lyricsDocument,
            (resultA as? NotificationLyricsLoadState.Ready)?.song?.lyricsDocument,
        )
        assertEquals(
            songB.lyricsDocument,
            (resultB as? NotificationLyricsLoadState.Ready)?.song?.lyricsDocument,
        )
        assertEquals(
            localSong.lyricsDocument,
            (resultLocal as? NotificationLyricsLoadState.Ready)?.song?.lyricsDocument,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun clearCancelsInFlightLoadsAndReleasesSharedCachePermits() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val songA = SongFixtures.song("slow-a")
        val songB = SongFixtures.song("slow-b")
        val songC = SongFixtures.song("fast-c")
        val startedA = CompletableDeferred<Unit>()
        val startedB = CompletableDeferred<Unit>()
        val neverCompletes = CompletableDeferred<Unit>()
        var staleCallbackCalled = false
        var resultC: NotificationLyricsLoadState? = null

        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = { spec ->
                when (spec.songId) {
                    songA.id -> {
                        startedA.complete(Unit)
                        neverCompletes.await()
                        songA
                    }
                    songB.id -> {
                        startedB.complete(Unit)
                        neverCompletes.await()
                        songB
                    }
                    else -> songC
                }
            },
        )

        cache.request(
            decoded = songA.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(songA.id, "rev-a", 1, emptyList()),
        ) { staleCallbackCalled = true }
        cache.request(
            decoded = songB.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(songB.id, "rev-b", 1, emptyList()),
        ) { staleCallbackCalled = true }

        scope.runCurrent()
        assertTrue(startedA.isCompleted)
        assertTrue(startedB.isCompleted)

        cache.clear()
        scope.runCurrent()

        cache.request(
            decoded = songC.copy(lyricsDocument = LyricsDocument()),
            spec = LyricsLoadSpec(songC.id, "rev-c", 1, emptyList()),
        ) { resultC = it }
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(staleCallbackCalled)
        assertEquals(
            songC.lyricsDocument,
            (resultC as? NotificationLyricsLoadState.Ready)?.song?.lyricsDocument,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun nullSongLoadDoesNotPoisonSharedLyricsMemoryCache() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val song = SongFixtures.song("null-no-poison")
        var available = false
        var firstResult: NotificationLyricsLoadState? = null
        var secondResult: NotificationLyricsLoadState? = null
        val spec = LyricsLoadSpec(song.id, song.lyricsCacheRevision, 1, emptyList())
        val cache = NotificationLyricsSongCache(
            scope = scope,
            handler = Handler(Looper.getMainLooper()),
            loadSong = { if (available) song else null },
        )

        cache.request(decoded = song.copy(lyricsDocument = LyricsDocument()), spec = spec) {
            firstResult = it
        }
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(firstResult is NotificationLyricsLoadState.Failed)
        assertEquals(
            null,
            SharedLyricsMemoryCache.get(spec.songId, spec.lyricsRevision, spec.lyricsDataVersion),
        )

        available = true
        cache.request(decoded = song.copy(lyricsDocument = LyricsDocument()), spec = spec) {
            secondResult = it
        }
        scope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            song.lyricsDocument,
            (secondResult as? NotificationLyricsLoadState.Ready)?.song?.lyricsDocument,
        )
    }
}
