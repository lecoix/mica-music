package com.mica.music.actions

import android.content.Context
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.Song
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SongActionsTest {
    @Test
    fun replacementAfterDeleteCommitKeepsItsQueueAndUnprocessedOutbox() = runTest {
        var current = true
        val result = deleteSongEverywhere(
            ApplicationProvider.getApplicationContext(), SongFixtures.song("reused"),
            removeFromLibrary = { _, _ -> error("expected atomic removal") },
            removeFromLibraryWithFollowup = { _, _ ->
                current = false
                com.mica.music.data.MusicLibrary.ManualLibraryRemovalResult(true, "old-source")
            },
            removeFromAllPlaylists = { error("replacement owns this id") },
            removeFromQueue = { error("replacement owns this id") },
            acknowledgePlaylistCleanupFollowup = { error("not processed") },
            target = com.mica.music.data.MusicLibrary.DeletionTarget({ current }) { it() },
            deleteFile = { _, _ -> true },
        )
        assertFalse(result.playlistCleanupSucceeded)
        assertTrue(result.playlistCleanupQueued)
        assertFalse(result.queueChanged)
    }

    @Test
    fun physicalDeleteRunsOffCallerAndFinishesCleanupAfterCancellation() = runTest {
        val caller = Thread.currentThread()
        var onCaller = true
        var cleaned = false
        val operation = kotlinx.coroutines.Job()
        val song = SongFixtures.song("delete")
        try {
            kotlinx.coroutines.withContext(operation) {
                deleteSongEverywhere(
                    ApplicationProvider.getApplicationContext(), song,
                    removeFromLibrary = { _, _ ->
                        kotlinx.coroutines.yield()
                        cleaned = true
                        true
                    },
                    removeFromAllPlaylists = { true },
                    removeFromQueue = { true },
                    deleteFile = { _, _ ->
                        onCaller = Thread.currentThread() === caller
                        operation.cancel()
                        true
                    },
                )
            }
        } catch (_: kotlinx.coroutines.CancellationException) {
            assertTrue(operation.isCancelled)
        }
        assertFalse(onCaller)
        assertTrue(cleaned)
    }

    @Test
    fun deleteSongEverywhereRemovesCurrentPlayingSongFromQueue() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val current = SongFixtures.song("current")
        val next = SongFixtures.song("next")
        var liveQueue = listOf(current, next)
        var persistExclusion: Boolean? = null

        val result = deleteSongEverywhere(
            context = context,
            song = current,
            removeFromLibrary = { _, persist -> persistExclusion = persist; true },
            removeFromAllPlaylists = { true },
            removeFromQueue = { songId ->
                val before = liveQueue.size
                liveQueue = liveQueue.filterNot { it.id == songId }
                liveQueue.size != before
            },
            deleteFile = { _, _ -> true },
        )

        assertTrue(result.fileDeleted)
        assertFalse(persistExclusion!!)
        assertTrue(result.playlistCleanupSucceeded)
        assertTrue(result.queueChanged)
        assertEquals(com.mica.music.R.string.song_delete_file_and_lib, result.messageRes)
        assertEquals(listOf(next), liveQueue)
    }

    @Test
    fun deleteSongEverywhereRemovesNonCurrentSongFromQueue() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val current = SongFixtures.song("current")
        val middle = SongFixtures.song("middle")
        val tail = SongFixtures.song("tail")
        var liveQueue = listOf(current, middle, tail)

        val result = deleteSongEverywhere(
            context = context,
            song = middle,
            removeFromLibrary = { _, persist -> assertFalse(persist); true },
            removeFromAllPlaylists = { true },
            removeFromQueue = { songId ->
                val before = liveQueue.size
                liveQueue = liveQueue.filterNot { it.id == songId }
                liveQueue.size != before
            },
            deleteFile = { _, _ -> true },
        )

        assertTrue(result.fileDeleted)
        assertTrue(result.queueChanged)
        assertEquals(listOf(current, tail), liveQueue)
    }

    @Test
    fun deleteSongEverywhereTargetsLatestQueueAfterSuspendingCleanup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = SongFixtures.song("target")
        val oldOther = SongFixtures.song("old-other")
        val newlyQueued = SongFixtures.song("newly-queued")
        var liveQueue = listOf(target, oldOther)

        val result = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { _, _ -> true },
            removeFromAllPlaylists = {
                liveQueue = listOf(target, oldOther, newlyQueued)
                true
            },
            removeFromQueue = { songId ->
                val before = liveQueue.size
                liveQueue = liveQueue.filterNot { it.id == songId }
                liveQueue.size != before
            },
            deleteFile = { _, _ -> true },
        )

        assertTrue(result.queueChanged)
        assertEquals(listOf(oldOther, newlyQueued), liveQueue)
    }

    @Test
    fun deleteSongEverywhereRemovesFromLiveQueueAfterConcurrentMutation() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val current = SongFixtures.song("current")
        val target = SongFixtures.song("target")
        val other = SongFixtures.song("other")
        val inserted = SongFixtures.song("inserted")
        var queue = listOf(current, target, other)

        val result = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { _, _ ->
                queue = listOf(current, inserted, target, other)
                true
            },
            removeFromAllPlaylists = { true },
            removeFromQueue = { id ->
                val changed = queue.any { it.id == id }
                queue = queue.filterNot { it.id == id }
                changed
            },
            deleteFile = { _, _ -> true },
        )

        assertTrue(result.queueChanged)
        assertEquals(listOf(current, inserted, other), queue)
    }

    @Test
    fun deleteSongEverywhereKeepsRemovalFlowWhenFileDeleteFails() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = SongFixtures.song("target")
        val other = SongFixtures.song("other")
        var removedFromLibrary: String? = null
        var removedFromPlaylists: String? = null
        var liveQueue = listOf(other, target)

        val result = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { removed, persist ->
                removedFromLibrary = removed.id
                assertTrue(persist)
                true
            },
            removeFromAllPlaylists = { songId -> removedFromPlaylists = songId; true },
            removeFromQueue = { songId ->
                val before = liveQueue.size
                liveQueue = liveQueue.filterNot { it.id == songId }
                liveQueue.size != before
            },
            deleteFile = { _, _ -> false },
        )

        assertFalse(result.fileDeleted)
        assertTrue(result.queueChanged)
        assertEquals(com.mica.music.R.string.song_delete_lib_only, result.messageRes)
        assertEquals("target", removedFromLibrary)
        assertEquals("target", removedFromPlaylists)
        assertEquals(listOf(other), liveQueue)
    }

    @Test
    fun deleteSongEverywhereReportsPlaylistCleanupFailureButStillRemovesQueueReference() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = SongFixtures.song("target")
        var liveQueue = listOf(target)

        val result = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { _, _ -> true },
            removeFromAllPlaylists = { false },
            removeFromQueue = { songId ->
                val before = liveQueue.size
                liveQueue = liveQueue.filterNot { it.id == songId }
                liveQueue.size != before
            },
            deleteFile = { _, _ -> true },
        )

        assertFalse(result.playlistCleanupSucceeded)
        assertFalse(result.playlistCleanupQueued)
        assertTrue(result.queueChanged)
        assertTrue(liveQueue.isEmpty())
        assertEquals(com.mica.music.R.string.song_delete_file_and_lib_playlist_failed, result.messageRes)
    }

    @Test
    fun deleteSongEverywhereEnqueuesPersistentFollowupWhenPlaylistCleanupFails() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = SongFixtures.song("target")
        var liveQueue = listOf(target)
        var queuedSongId: String? = null
        var queuedFileDeleted: Boolean? = null

        val result = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { _, _ -> true },
            removeFromAllPlaylists = { false },
            removeFromQueue = { songId ->
                val before = liveQueue.size
                liveQueue = liveQueue.filterNot { it.id == songId }
                liveQueue.size != before
            },
            deleteFile = { _, _ -> true },
            enqueuePlaylistCleanupFollowup = { song, deleted ->
                queuedSongId = song.id
                queuedFileDeleted = deleted
                true
            },
        )

        assertFalse(result.playlistCleanupSucceeded)
        assertTrue(result.playlistCleanupQueued)
        assertTrue(result.queueChanged)
        assertTrue(liveQueue.isEmpty())
        assertEquals("target", queuedSongId)
        assertEquals(true, queuedFileDeleted)
        assertEquals(com.mica.music.R.string.song_delete_file_and_lib_playlist_queued, result.messageRes)
    }

    @Test
    fun deleteSongEverywhereAcknowledgesAtomicOutboxOnImmediatePlaylistCleanupAndRetainsOnFailure() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = SongFixtures.song("target-atomic")
        val acknowledgedIds = mutableListOf<String>()
        var fallbackEnqueueCalls = 0

        val immediateOk = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { _, _ -> error("atomic path should be used") },
            removeFromLibraryWithFollowup = { _, _ ->
                com.mica.music.data.MusicLibrary.ManualLibraryRemovalResult(
                    removed = true,
                    playlistCleanupEventId = "evt-atomic-ok",
                )
            },
            removeFromAllPlaylists = { true },
            acknowledgePlaylistCleanupFollowup = { id ->
                acknowledgedIds += id
                true
            },
            removeFromQueue = { true },
            deleteFile = { _, _ -> true },
            enqueuePlaylistCleanupFollowup = { _, _ ->
                fallbackEnqueueCalls++
                true
            },
        )
        assertTrue(immediateOk.libraryRemoved)
        assertTrue(immediateOk.playlistCleanupSucceeded)
        assertFalse(immediateOk.playlistCleanupQueued)
        assertEquals(listOf("evt-atomic-ok"), acknowledgedIds)
        assertEquals(0, fallbackEnqueueCalls)

        val immediateFailed = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { _, _ -> error("atomic path should be used") },
            removeFromLibraryWithFollowup = { _, _ ->
                com.mica.music.data.MusicLibrary.ManualLibraryRemovalResult(
                    removed = true,
                    playlistCleanupEventId = "evt-atomic-keep",
                )
            },
            removeFromAllPlaylists = { false },
            acknowledgePlaylistCleanupFollowup = { id ->
                acknowledgedIds += id
                true
            },
            removeFromQueue = { true },
            deleteFile = { _, _ -> true },
            enqueuePlaylistCleanupFollowup = { _, _ ->
                fallbackEnqueueCalls++
                true
            },
        )
        assertTrue(immediateFailed.libraryRemoved)
        assertFalse(immediateFailed.playlistCleanupSucceeded)
        assertTrue(immediateFailed.playlistCleanupQueued)
        assertEquals(listOf("evt-atomic-ok"), acknowledgedIds)
        assertEquals(0, fallbackEnqueueCalls)
        assertEquals(com.mica.music.R.string.song_delete_file_and_lib_playlist_queued, immediateFailed.messageRes)
    }

    @Test
    fun deleteSongEverywhereKeepsReferencesWhenBothDeletePathsFail() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = SongFixtures.song("target")
        var playlistRemovalCalls = 0
        var queueRemovalCalls = 0

        val result = deleteSongEverywhere(
            context = context,
            song = target,
            removeFromLibrary = { _, persist -> assertTrue(persist); false },
            removeFromAllPlaylists = { playlistRemovalCalls++; true },
            removeFromQueue = { queueRemovalCalls++; true },
            deleteFile = { _, _ -> false },
        )

        assertFalse(result.fileDeleted)
        assertFalse(result.libraryRemoved)
        assertTrue(result.playlistCleanupSucceeded)
        assertFalse(result.queueChanged)
        assertEquals(com.mica.music.R.string.song_delete_failed, result.messageRes)
        assertEquals(0, playlistRemovalCalls)
        assertEquals(0, queueRemovalCalls)
    }

    @Test
    @Config(sdk = [34, 36])
    fun lyricoEditTagIntentUsesReadOnlyGrantForMediaStoreUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // ClipData.newUri asks the provider for MIME type; use an existing item.
        val uri = checkNotNull(
            context.contentResolver.insert(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "Track.flac")
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/flac")
                },
            ),
        )

        val intent = buildLyricoEditTagIntent(
            context = context,
            title = "Track",
            uri = uri,
        )

        assertEquals(LYRICO_EDIT_TAG_ACTION, intent.action)
        assertEquals(LYRICO_PACKAGE_NAME, intent.`package`)
        assertEquals(uri, intent.data)
        assertEquals("audio/*", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertFalse(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        assertNotNull(intent.clipData)
        assertEquals(uri, intent.clipData!!.getItemAt(0).uri)
    }

    @Test
    fun lyricoEditTagIntentKeepsWriteGrantForDocumentProviderUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uri = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3AMusic%2FTrack.flac",
        )

        val intent = buildLyricoEditTagIntent(
            context = context,
            title = "Track",
            uri = uri,
        )

        assertEquals(LYRICO_EDIT_TAG_ACTION, intent.action)
        assertEquals(LYRICO_PACKAGE_NAME, intent.`package`)
        assertEquals(uri, intent.data)
        assertEquals("audio/*", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        assertNotNull(intent.clipData)
    }
}
