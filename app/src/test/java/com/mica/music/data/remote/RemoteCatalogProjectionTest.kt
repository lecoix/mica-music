package com.mica.music.data.remote

import com.mica.music.data.PlayStats
import com.mica.music.data.PlayStatsSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteCatalogProjectionTest {
    private fun row(i: Int) = RemoteTrackSummary(RemoteTrackRef("source", "item-$i"), "Title $i")

    @Test fun lateHistoryCannotReplaceNewCatalogOrQueueAndLiveStatsSurvive() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val a = row(1)
        val b = row(2)
        val queue = mutableListOf<String>()
        val owner = RemoteCatalogPresentation(
            readHistory = { ids ->
                if (a.mediaId in ids) {
                    entered.complete(Unit)
                    release.await()
                }
                PlayStatsSnapshot.from(mapOf(b.mediaId to PlayStats(1, 40, 9)))
            },
            refreshQueue = { queue.addAll(it.keys) },
        )
        val old = async { owner.replace(listOf(a)) }
        entered.await()
        owner.replace(listOf(b))
        owner.applyLive(b.mediaId, PlayStats(4, 99, 3))
        release.complete(Unit)
        old.await()
        val songs = owner.songs.value
        assertEquals(listOf(b.mediaId), queue)
        assertNull(songs.songById(a.mediaId))
        assertEquals(4, songs.single().playCount)
        assertEquals(9L, songs.single().totalListenSeconds)
        assertSame(songs.single(), songs.songById(b.mediaId))
    }

    @Test fun liveUpdateDuringHistoryReadAndReleaseBothFencePublication() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val a = row(1)
        val owner = RemoteCatalogPresentation(readHistory = {
            entered.complete(Unit)
            release.await()
            PlayStatsSnapshot.from(mapOf(a.mediaId to PlayStats(2, 20)))
        })
        val start = async { owner.replace(listOf(a)) }
        entered.await()
        owner.applyLive(a.mediaId, PlayStats(5, 50))
        release.complete(Unit)
        start.await()
        assertEquals(5, owner.songs.value.single().playCount)
        val late = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val closing = RemoteCatalogPresentation(readHistory = {
            late.complete(Unit)
            resume.await()
            PlayStatsSnapshot.from(emptyMap())
        }, refreshQueue = { error("retired owner refreshed the queue") })
        val job = async { closing.replace(listOf(a)) }
        late.await()
        closing.close()
        resume.complete(Unit)
        job.await()
        assertTrue(closing.songs.value.isEmpty())
    }

    @Test fun reorderingAndRemovalReuseSongsWithoutRepublishingMetadata() = runTest {
        val rows = List(4, ::row)
        var conversions = 0
        val writes = mutableListOf<Int>()
        val owner = RemoteCatalogPresentation(
            readHistory = { PlayStatsSnapshot.from(emptyMap()) },
            refreshQueue = { writes += it.size },
            project = { conversions++; it.toPlaybackSong() },
        )
        owner.replace(rows)
        val initial = owner.songs.value
        owner.replace(rows.drop(1).reversed())
        assertEquals(4, conversions)
        assertEquals(listOf(4), writes)
        assertSame(initial.last(), owner.songs.value.first())
        assertNull(owner.songs.value.songById(initial.first().id))
    }

    @Test fun tenThousandSongsReuseProjectionAndPatchOnlyChangedRows() = runTest {
        val rows = List(10_000, ::row)
        val queueSizes = mutableListOf<Int>()
        var conversions = 0
        var historyIds = 0
        val owner = RemoteCatalogPresentation(
            readHistory = { historyIds += it.size; PlayStatsSnapshot.from(emptyMap()) },
            refreshQueue = { queueSizes += it.size },
            project = { conversions++; it.toPlaybackSong() },
        )
        val start = System.nanoTime()
        owner.replace(rows)
        val first = owner.songs.value
        val initialMetadataRevision = first.metadataRevision
        assertTrue(initialMetadataRevision > 0L)
        val loaded = System.nanoTime()
        owner.replace(rows.toList())
        assertSame(first, owner.songs.value)
        val id = first.last().id
        val beforeStat = System.nanoTime()
        owner.applyLive(id, PlayStats(1, 123))
        val stat = owner.songs.value
        val afterStat = System.nanoTime()
        assertEquals(initialMetadataRevision, stat.metadataRevision)
        assertEquals(0, first.last().playCount)
        assertEquals(1, stat.songById(id)!!.playCount)
        assertSame(first.first(), stat.first())
        assertEquals(10_000, conversions)
        val changed = rows.toMutableList()
        changed[9999] = changed.last().copy(title = "Updated")
        val beforeEdit = System.nanoTime()
        owner.replace(changed)
        val afterEdit = System.nanoTime()
        val current = owner.songs.value
        assertTrue(current.metadataRevision > initialMetadataRevision)
        assertEquals("Updated", current.last().title)
        assertEquals(1, current.last().playCount)
        assertSame(first.first(), current.first())
        assertEquals(10_001, conversions)
        assertEquals(10_000, historyIds)
        assertEquals(listOf(10_000, 1), queueSizes)
        assertTrue(current.none { it.lyricsLoaded || it.lyricsDocument.lines.isNotEmpty() })
        println("CATALOG_10K initialUs=${(loaded-start)/1000} statUs=${(afterStat-beforeStat)/1000} " +
            "editUs=${(afterEdit-beforeEdit)/1000} conversions=$conversions historyIds=$historyIds queue=$queueSizes")
    }
}
