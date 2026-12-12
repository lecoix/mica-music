package com.mica.music.data

import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TransientPlaybackCatalogTest {
    @Test
    fun lateStartupRestoreCannotReplaceNewExternalSongOrResurrectClearedCatalog() = runTest {
        for (clear in listOf(false, true)) {
            val catalog = TransientPlaybackCatalog()
            val loaded = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val old = SongFixtures.song("external_old")
            val restore = launch {
                catalog.restoreAtStartup {
                    loaded.complete(Unit)
                    release.await()
                    listOf(old)
                }
            }
            loaded.await()
            val current = SongFixtures.song("external_new")
            val expected = if (clear) {
                catalog.clear()
                null
            } else {
                catalog.replace(current).also { catalog.markRestorable(it.id) }
            }
            release.complete(Unit)
            restore.join()

            assertNull(catalog.songById(old.id))
            assertNull(catalog.songForPersistence(old.id))
            assertEquals(expected, catalog.songById(current.id))
            assertEquals(expected, catalog.songForPersistence(current.id))
        }
    }

    @Test
    fun startupRestorePublishesRestorableExternalSongs() = runTest {
        val catalog = TransientPlaybackCatalog()
        val saved = SongFixtures.song("external_saved")
        catalog.restoreAtStartup { listOf(saved) }

        assertEquals(SongSource.TRANSIENT_EXTERNAL, catalog.songById(saved.id)?.source)
        assertEquals(catalog.songById(saved.id), catalog.songForPersistence(saved.id))
    }

    @Test
    fun replacementKeepsOnlyCurrentExternalSong() {
        val catalog = TransientPlaybackCatalog()
        val first = catalog.replace(SongFixtures.song("external-1"))
        val second = catalog.replace(SongFixtures.song("external-2"))

        assertEquals(SongSource.TRANSIENT_EXTERNAL, first.source)
        assertNull(catalog.songById(first.id))
        assertEquals(second, catalog.songById(second.id))
    }

    @Test
    fun catalogClearRemovesSessionOnlySong() {
        val catalog = TransientPlaybackCatalog()
        val song = catalog.replace(SongFixtures.song("external"))

        catalog.clear()

        assertNull(catalog.songById(song.id))
        assertNull(catalog.songForPersistence(song.id))
    }

    @Test
    fun onlyExplicitlyRestorableSongsAreExposedForPersistence() {
        val catalog = TransientPlaybackCatalog()
        val song = catalog.replace(SongFixtures.song("external"))

        assertNull(catalog.songForPersistence(song.id))

        catalog.markRestorable(song.id)

        assertEquals(song, catalog.songForPersistence(song.id))
    }
}
