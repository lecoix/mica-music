package com.mica.music.media

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.ExternalLyricsMode
import com.mica.music.data.LyricLine
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsSync
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.preferences.LyricsPreferences
import com.mica.music.data.remote.RemoteMediaIdCodec
import com.mica.music.data.remote.RemoteTrackRef
import com.mica.music.data.toLyricsDocumentCompat
import com.mica.music.lyrics.LyricsDisplayOptions
import com.mica.music.lyrics.LyricsDisplayProjection
import com.mica.music.testutil.SongFixtures
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class NotificationLyricsTest {

    @Test
    fun independentLanguageSettingSurvivesTurningVisualSplitOff() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val beforeSplit=LyricsPreferences.lyricSplitEnabled(context)
        val beforeMode=LyricsPreferences.lyricsBilingualDisplayMode(context)
        try {
            LyricsPreferences.setLyricsBilingualDisplayMode(
                context,LyricsBilingualDisplayMode.TRANSLATION)
            LyricsPreferences.setLyricSplitEnabled(context,false)
            val off=NotificationLyrics.displayOptions(context)
            assertEquals(false,off.splitEnabled)
            assertEquals(LyricsBilingualDisplayMode.TRANSLATION,off.bilingualMode)
            LyricsPreferences.setLyricSplitEnabled(context,true)
            assertEquals(LyricsBilingualDisplayMode.TRANSLATION,
                NotificationLyrics.displayOptions(context).bilingualMode)
        } finally {
            LyricsPreferences.setLyricSplitEnabled(context,beforeSplit)
            LyricsPreferences.setLyricsBilingualDisplayMode(context,beforeMode)
        }
    }

    @Test
    fun subtitleJoinsTitleAndArtist() {
        assertEquals("晴天 - 周杰伦", LyricsDisplayProjection.subtitle("晴天", "周杰伦"))
        assertEquals("晴天", LyricsDisplayProjection.subtitle("晴天", ""))
        assertEquals("周杰伦", LyricsDisplayProjection.subtitle("", "周杰伦"))
    }

    @Test
    fun metadataWithLyricSwapsTitleAndArtist() {
        val song = SongFixtures.song(id = "lyric", title = "晴天").copy(
            artist = "周杰伦",
            lyricsDocument = listOf(
                LyricLine(timeMs = 0, text = "故事的小黄花"),
                LyricLine(timeMs = 5_000, text = "从出生那年就飘着"),
            ).toLyricsDocumentCompat(),
        )
        val base = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .build()

        val metadata = NotificationLyrics.metadataWithLyric(
            song,
            line = "从出生那年就飘着",
            base = base,
        )

        assertEquals("从出生那年就飘着", metadata?.title?.toString())
        assertEquals("从出生那年就飘着", metadata?.displayTitle?.toString())
        assertEquals("晴天 - 周杰伦", metadata?.artist?.toString())
        assertEquals(
            "晴天",
            metadata?.extras?.getString(SongMediaItemCodec.canonicalTitleExtraKey()),
        )
    }

    @Test
    fun defaultPlaybackMetadataRestoresSongFields() {
        val song = SongFixtures.song(id = "restore", title = "晴天").copy(artist = "周杰伦")
        val polluted = MediaMetadata.Builder()
            .setTitle("歌词行")
            .setArtist("晴天 - 周杰伦")
            .build()

        val restored = NotificationLyrics.defaultPlaybackMetadata(song, polluted)

        assertEquals("晴天", restored.title?.toString())
        assertEquals("晴天", restored.displayTitle?.toString())
        assertEquals("周杰伦", restored.artist?.toString())
    }

    @Test
    fun lyricIndexRequiresTimedLyrics() {
        val untimed = listOf(LyricLine(timeMs = 0, text = "纯文本"))
        assertEquals(-1, LyricsDisplayProjection.lyricIndexForPosition(untimed, positionMs = 0))

        val timed = listOf(
            LyricLine(timeMs = 0, text = "第一句"),
            LyricLine(timeMs = 3_000, text = "第二句"),
        )
        val index = LyricsDisplayProjection.lyricIndexForPosition(timed, positionMs = 3_100)
        assertEquals(1, index)
        assertEquals(
            "第二句",
            LyricsDisplayProjection.lyricLineText(
                timed,
                index,
                LyricsDisplayOptions(
                    splitEnabled = true,
                    bilingualMode = LyricsBilingualDisplayMode.ALL,
                ),
            ),
        )
    }

    @Test
    fun lyricLineTextRespectsBilingualDisplayMode() {
        val lyrics = listOf(
            LyricLine(timeMs = 0, text = "hello / world"),
        )
        val display = LyricsDisplayOptions(
            splitEnabled = true,
            bilingualMode = LyricsBilingualDisplayMode.ORIGINAL,
        )
        assertEquals("hello", LyricsDisplayProjection.lyricLineText(lyrics, 0, display))

        val translationOnly = display.copy(bilingualMode = LyricsBilingualDisplayMode.TRANSLATION)
        assertEquals("world", LyricsDisplayProjection.lyricLineText(lyrics, 0, translationOnly))

        val all = display.copy(bilingualMode = LyricsBilingualDisplayMode.ALL)
        assertEquals("hello world", LyricsDisplayProjection.lyricLineText(lyrics, 0, all))
    }

    @Test
    fun lyricLineTextIgnoresBilingualModeWhenSplitDisabled() {
        val lyrics = listOf(LyricLine(timeMs = 0, text = "hello / world"))
        val display = LyricsDisplayOptions(
            splitEnabled = false,
            bilingualMode = LyricsBilingualDisplayMode.ORIGINAL,
        )
        assertEquals("hello / world", LyricsDisplayProjection.lyricLineText(lyrics, 0, display))
    }

    @Test
    fun decodeUsesCanonicalTitleWhenNotificationShowsLyric() {
        val song = SongFixtures.song(id = "codec", title = "晴天").copy(artist = "周杰伦")
        val item = SongMediaItemCodec.encode(song)
        val lyricMetadata = item.mediaMetadata.buildUpon()
            .setTitle("故事的小黄花")
            .setArtist("晴天 - 周杰伦")
            .build()
        val lyricItem = item.buildUpon().setMediaMetadata(lyricMetadata).build()

        assertEquals("晴天", SongMediaItemCodec.decode(lyricItem)?.title)
        assertEquals(
            SongMediaItemCodec.metadataRevision(item),
            SongMediaItemCodec.metadataRevision(lyricItem),
        )
    }

    @Test
    fun metadataWithLyricReturnsNullForBlankLine() {
        val song = SongFixtures.song(id = "blank")
        val base = MediaMetadata.Builder().setTitle(song.title).build()

        assertNull(
            NotificationLyrics.metadataWithLyric(
                song,
                line = "   ",
                base = base,
            ),
        )
    }

    @Test
    fun signatureIncludesDisplayLine() {
        assertEquals("song-a:3:hello world", NotificationLyrics.signature("song-a", 3, "hello world"))
    }

    @Test
    fun lyricIndexUsesExactPositionWithoutHiddenLead() {
        val lyrics = listOf(
            LyricLine(timeMs = 1_000, text = "第一句"),
            LyricLine(timeMs = 5_000, text = "第二句"),
        )
        val index = LyricsDisplayProjection.lyricIndexForPosition(
            lyrics,
            positionMs = 5_000,
        )
        assertEquals(1, index)
    }

    @Test
    fun overlayTokenIdentifiesSelfWriteAndIsRemovedOnRestore() {
        val song = SongFixtures.song(id = "overlay", title = "Song")
        val base = SongMediaItemCodec.encode(song).mediaMetadata

        val overlaid = NotificationLyrics.metadataWithLyric(
            song = song,
            line = "current line",
            base = base,
            overlayToken = "token-7",
        )!!
        val restored = NotificationLyrics.defaultPlaybackMetadata(song, overlaid)

        assertEquals("token-7", NotificationLyrics.overlayToken(overlaid))
        assertNull(NotificationLyrics.overlayToken(restored))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun remoteSongWithAbsentLyricsDoesNotReloadInALoopEvenWhilePaused() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previousMode = LyricsPreferences.externalLyricsMode(context)
        SharedLyricsMemoryCache.clear()
        LyricsPreferences.setExternalLyricsMode(context, ExternalLyricsMode.DESKTOP)

        val remoteId = RemoteMediaIdCodec.encode(RemoteTrackRef("smb-1", "album/no-lyrics.flac"))
        val remoteSong = SongFixtures.song(remoteId).copy(
            lyricsDocument = LyricsDocument(),
            lyricsLoaded = true,
        )
        val item = SongMediaItemCodec.encode(remoteSong)
        val player = mockk<Player>(relaxed = true)
        every { player.applicationLooper } returns Looper.getMainLooper()
        every { player.currentMediaItem } returns item
        every { player.currentPosition } returns 0L
        every { player.duration } returns 180_000L
        every { player.isPlaying } returns false
        every { player.playbackParameters } returns PlaybackParameters.DEFAULT

        var loadCount = 0
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = NotificationLyricsCoordinator(
            context = context,
            player = player,
            handler = Handler(Looper.getMainLooper()),
            desktopLyrics = DesktopLyricsOverlayStateStore(),
            songLoader = {
                loadCount += 1
                remoteSong
            },
            lyricsDispatcher = dispatcher,
        )

        fun drain() {
            repeat(8) {
                testScheduler.runCurrent()
                shadowOf(Looper.getMainLooper()).idle()
            }
        }

        try {
            coordinator.start()
            drain()
            assertEquals(1, loadCount)

            // Repeated idle/reconcile passes while paused must not re-fetch Absent remote lyrics.
            drain()
            assertEquals(1, loadCount)

            // Explicit cache invalidation still forces a single fresh reload and settles again.
            SharedLyricsMemoryCache.invalidateSongs(setOf(remoteId))
            drain()
            assertEquals(2, loadCount)
        } finally {
            coordinator.release()
            LyricsPreferences.setExternalLyricsMode(context, previousMode)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun failedReloadAfterAbsentFollowsBackoffWithoutOneMsSpinLoopWhilePaused() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previousMode = LyricsPreferences.externalLyricsMode(context)
        SharedLyricsMemoryCache.clear()
        LyricsPreferences.setExternalLyricsMode(context, ExternalLyricsMode.DESKTOP)

        val remoteId = RemoteMediaIdCodec.encode(RemoteTrackRef("smb-1", "album/flaky-absent.flac"))
        val remoteSong = SongFixtures.song(remoteId).copy(
            lyricsDocument = LyricsDocument(),
            lyricsLoaded = true,
        )
        val item = SongMediaItemCodec.encode(remoteSong)
        var isPlayingReads = 0
        val player = mockk<Player>(relaxed = true)
        every { player.applicationLooper } returns Looper.getMainLooper()
        every { player.currentMediaItem } returns item
        every { player.currentPosition } returns 0L
        every { player.duration } returns 180_000L
        every { player.isPlaying } answers {
            isPlayingReads += 1
            false
        }
        every { player.playbackParameters } returns PlaybackParameters.DEFAULT

        var loadCount = 0
        var failLoads = false
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = NotificationLyricsCoordinator(
            context = context,
            player = player,
            handler = Handler(Looper.getMainLooper()),
            desktopLyrics = DesktopLyricsOverlayStateStore(),
            songLoader = {
                loadCount += 1
                if (failLoads) throw IOException("network timeout")
                remoteSong
            },
            lyricsDispatcher = dispatcher,
        )

        fun drain() {
            repeat(6) {
                testScheduler.runCurrent()
                shadowOf(Looper.getMainLooper()).idle()
            }
        }

        try {
            // 1. Initial load resolves to Absent.
            coordinator.start()
            drain()
            assertEquals(1, loadCount)

            // 2. Cache invalidation forces a reload that fails with a network error.
            failLoads = true
            SharedLyricsMemoryCache.invalidateSongs(setOf(remoteId))
            drain()
            assertEquals(2, loadCount)

            // 3. Advance past first backoff (5s): must perform retry #1 (loadCount=3), not spin at 1ms.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
            drain()
            assertEquals(3, loadCount)

            // 4. Advance past second backoff (30s): must perform retry #2 (loadCount=4), then stop.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
            drain()
            assertEquals(4, loadCount)

            // 5. After exhausting retries, advancing 10 more seconds while paused must NOT wake up.
            val readsBeforeQuietWindow = isPlayingReads
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
            drain()
            assertEquals(4, loadCount)
            assertTrue(
                "Expected no spin-loop wakeups after backoff exhaustion, got ${isPlayingReads - readsBeforeQuietWindow} reads",
                isPlayingReads == readsBeforeQuietWindow,
            )
        } finally {
            coordinator.release()
            LyricsPreferences.setExternalLyricsMode(context, previousMode)
        }
    }
}
