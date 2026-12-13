package com.mica.music.data.remote

import com.mica.music.data.PlayStats
import com.mica.music.data.PlayStatsSnapshot
import org.junit.Assert.assertEquals
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.junit.Assert.assertTrue
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
class RemotePlayStatsPresentationTest {
    @Test
    fun catalogHydrationPublishesPersistedStatsAndPrunesMissingIds() = runTest {
        val first = RemoteTrackSummary(RemoteTrackRef("source", "first"), "A")
        val second = RemoteTrackSummary(RemoteTrackRef("source", "second"), "B")
        val owner = RemoteCatalogPresentation(readHistory = {
            snapshot(first.mediaId to PlayStats(2, 20, 90), second.mediaId to PlayStats(1, 30, 10))
        })
        owner.replace(listOf(first, second))
        assertEquals(2, owner.songs.value.songById(first.mediaId)?.playCount)
        owner.replace(listOf(second))
        assertNull(owner.songs.value.songById(first.mediaId))
        assertEquals(1, owner.songs.value.single().playCount)
    }

    @Test
    fun lateHydrationCannotRollBackNewerLiveRemoteStats() = runTest {
        val track = RemoteTrackSummary(RemoteTrackRef("source", "track"), "A")
        val owner = RemoteCatalogPresentation(readHistory = { snapshot(track.mediaId to PlayStats(3, 300, 100)) })
        owner.applyLive(track.mediaId, PlayStats(4, 400, 120))
        owner.replace(listOf(track))
        val song = owner.songs.value.single()
        assertEquals(PlayStats(4, 400, 120), PlayStats(song.playCount, song.lastPlayedAtMs, song.totalListenSeconds))
    }

    @Test
    fun liveUpdatesIgnoreLocalOrMalformedIds() {
        val owner = RemoteCatalogPresentation(readHistory = { snapshot() })
        owner.applyLive("local-song", PlayStats(1, 1L, 1L))
        owner.applyLive("mica.remote.v1.not-valid", PlayStats(1, 1L, 1L))
        assertTrue(owner.songs.value.isEmpty())
    }

    @Test
    fun mergePlayStatsUsesMonotonicFieldsIndependently() {
        assertEquals(
            PlayStats(count = 5, lastPlayedAtMs = 900L, totalListenSeconds = 300L),
            mergePlayStats(
                PlayStats(count = 5, lastPlayedAtMs = 700L, totalListenSeconds = 200L),
                PlayStats(count = 4, lastPlayedAtMs = 900L, totalListenSeconds = 300L),
            ),
        )
    }

    private fun snapshot(vararg entries: Pair<String, PlayStats>): PlayStatsSnapshot =
        PlayStatsSnapshot.from(mapOf(*entries))
}
