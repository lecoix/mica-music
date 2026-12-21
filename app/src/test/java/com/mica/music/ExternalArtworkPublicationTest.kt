package com.mica.music

import com.mica.music.data.*
import com.mica.music.data.scanner.AlbumArtCache
import com.mica.music.testutil.SongFixtures
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExternalArtworkPublicationTest {
    @Test
    fun uncataloguedCoverIsOnlyStoredForTheWinningOpen() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val song = SongFixtures.song("external_fresh").copy(albumArtUri = null)
        val gate = ExternalAudioOpenGenerationGate()
        val old = gate.nextGeneration()
        val bytes = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val uri = AlbumArtCache.buildManagedArtworkUri(context, song.id, AlbumArtCache.contentKeyFor(bytes))
        var winner = old
        ExternalAudioSongResolver.materializeExternalManagedArtwork(
            context, song, storeArtwork = { gate.storeIfCurrent(old, it) },
        ) { _, _ ->
            winner = gate.nextGeneration()
            bytes
        }
        assertNotEquals(old, winner)
        assertFalse(AlbumArtCache.hasResidentThumbnailArtwork(context, uri))
        assertFalse(AlbumArtCache.hasResidentOriginalArtwork(context, uri))
        val saved = ExternalAudioSongResolver.materializeExternalManagedArtwork(
            context, song, storeArtwork = { gate.storeIfCurrent(winner, it) },
        ) { _, _ -> bytes }
        assertEquals(uri, saved)
        assertTrue(AlbumArtCache.hasResidentOriginalArtwork(context, uri))
    }

    @Test fun oldReadShouldNotCreateNewResidentFileAfterNewerCommit() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val gate = ExternalAudioOpenGenerationGate()
        val catalog = TransientPlaybackCatalog()
        val bytes = java.io.ByteArrayOutputStream().also {
           android.graphics.Bitmap.createBitmap(19, 21, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val old = gate.nextGeneration()
        val oldUri = AlbumArtCache.buildManagedArtworkUri(ctx, "external_old", AlbumArtCache.contentKeyFor(bytes))
        val a = SongFixtures.song("external_old").copy(albumArtUri = oldUri, source = SongSource.TRANSIENT_EXTERNAL)
        val b = SongFixtures.song("external_new").copy(source = SongSource.TRANSIENT_EXTERNAL)
        val played = mutableListOf<Song>()
        assertFalse(AlbumArtCache.hasResidentOriginalArtwork(ctx, oldUri))
        ExternalAudioSongResolver.materializeExternalManagedArtwork(
            ctx, a, storeArtwork = { gate.storeIfCurrent(old, it) },
        ) { _, _ ->
           check(gate.commitResolvedIfCurrent(gate.nextGeneration(), b, true, catalog, played::add, {}))
           bytes
        }
        assertFalse(gate.commitResolvedIfCurrent(old, a, false, catalog, played::add, {}))
        assertEquals(listOf(b.id), played.map { it.id })
        assertEquals(b.id, catalog.songForPersistence(b.id)?.id)
        assertFalse(AlbumArtCache.hasResidentThumbnailArtwork(ctx, oldUri))
        val file = AlbumArtCache.fileForManagedArtwork(ctx, oldUri)
        assertFalse("late file contains old artwork bytes", file != null && file.isFile && file.readBytes().contentEquals(bytes))
    }
}
