package com.mica.music.ui.screens.home

import com.mica.music.data.LibraryBrowse
import com.mica.music.data.Song
import com.mica.music.data.PlayStats
import com.mica.music.data.remote.RemoteSongList
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.testutil.SongFixtures.song
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class RemoteStatisticsOrderTest {
    private fun shell(
        local: List<Song>,
        remote: List<Song> = emptyList(),
        selected: List<Song> = emptyList(),
    ) = HomeShellStateHolder(
        local, remote, selected, local.associateBy { it.id }::get,
        searchLocal = { query ->
            check(query.isNotBlank())
            LibraryBrowse.search(local, query)
        },
        locale = Locale.ROOT,
    )

    @Test fun playCountReorders() = crosses(SongSortField.PLAY_COUNT)
    @Test fun lastPlayedReorders() = crosses(SongSortField.LAST_PLAYED)
    private fun crosses(field: SongSortField) {
        val a = "remote://nav/A"
        val b = "remote://nav/B"
        val old = RemoteSongList.from(listOf(song(a), song(b))).withStats(mapOf(
            a to PlayStats(count = 1, lastPlayedAtMs = 10L),
            b to PlayStats(count = 2, lastPlayedAtMs = 20L)))
        val sort = RemoteSongSort(field, SortDirection.DESC)
        val order = RemoteSortedOrder(old, sort)
        assertEquals(b, shell(emptyList(), old).sortedRemoteSongs(sort, order).first().id)
        val fresh = old.withStats(mapOf(a to PlayStats(count = 3, lastPlayedAtMs = 30L)))
        val view = shell(emptyList(), fresh)
        assertEquals(a, view.sortedRemoteSongs(sort, RemoteSortedOrder(fresh, sort)).first().id)
        val projected = view.sortedRemoteSongs(sort, order)
        assertEquals(3, projected.first { it.id == a }.playCount)
        assertEquals(a, projected.first().id)
    }
}
