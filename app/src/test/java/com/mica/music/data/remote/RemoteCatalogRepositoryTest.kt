package com.mica.music.data.remote

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.remote.emby.EmbyJsonTransport
import com.mica.music.data.remote.emby.EmbySourceSync
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteCatalogRepositoryTest {
    private lateinit var database: MicaDatabase
    private lateinit var repository: RemoteCatalogRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MicaDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = RemoteCatalogRepository(database) { 1234L }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun embyImageTagAloneReplacesPublishedArtworkDuringAutomaticRefresh() = runTest {
        val source = source("emby").copy(type = RemoteSourceType.EMBY)
        repository.upsertSource(source)
        val credentials = SecureRemoteCredentialStore {
            RemoteCredentialSnapshot(it, 1L, RemoteCredentialMaterial.BearerToken("", "test"))
        }
        var tag = "v1"
        val sync = EmbySourceSync(repository, credentials, EmbyJsonTransport { _, _ ->
            """{"Items":[{"Id":"a","Type":"Audio","ImageTags":{"Primary":"$tag"}}],"TotalRecordCount":1}"""
        })
        suspend fun refresh(): RemoteArtworkRef {
            sync.sync(source.id, 10_000, false)
            return RemoteArtworkRef(source.id, repository.tracksForSource(source.id).single().artworkOpaqueId)
        }
        val first = refresh()
        assertEquals(first, refresh())
        assertEquals(1L, repository.artworkCatalogRevisionIfPublishedForConfig(first, 1))
        tag = "v2"
        val second = refresh()
        assertTrue(first != second)
        assertNull(repository.artworkCatalogRevisionIfPublishedForConfig(first, 1))
        assertEquals(2L, repository.artworkCatalogRevisionIfPublishedForConfig(second, 1))
    }

    @Test
    fun incompleteEmbyRefreshPreservesRoomCatalogRevisionAndSuccessTime() = runTest {
        val emby = source("emby").copy(type = RemoteSourceType.EMBY)
        repository.upsertSource(emby)
        val old = listOf(track(emby.id, "kept"))
        val token = repository.beginCatalogRefresh(emby.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(token, old, syncedAtMs = 123L))
        val previous = database.remoteSourceDao().getById(emby.id)!!
        val credentials = SecureRemoteCredentialStore {
            RemoteCredentialSnapshot(it, 1L, RemoteCredentialMaterial.BearerToken("", "test"))
        }
        val sync = EmbySourceSync(repository, credentials, EmbyJsonTransport { _, _ ->
            """{"Items":[{"Id":"partial","Type":"Audio"}],"TotalRecordCount":2}"""
        }, pageSize = 1)
        val error = runCatching { sync.sync(emby.id, 10_000, false) }.exceptionOrNull()
        assertTrue(error is java.io.IOException)
        assertEquals(old, repository.tracksForSource(emby.id))
        assertEquals(previous, database.remoteSourceDao().getById(emby.id))
    }

    @Test
    fun duplicateEmbyPaginationAbortsAndPreservesExistingCatalog() = runTest {
        val emby = source("emby-dup").copy(type = RemoteSourceType.EMBY)
        repository.upsertSource(emby)
        val credentials = SecureRemoteCredentialStore {
            RemoteCredentialSnapshot(it, 1L, RemoteCredentialMaterial.BearerToken("", "test-key"))
        }
        val initial = EmbyJsonTransport { _, _ ->
            """{"Items":[{"Id":"A","Type":"Audio"},{"Id":"B","Type":"Audio"},{"Id":"C","Type":"Audio"}],"TotalRecordCount":3}"""
        }
        EmbySourceSync(repository, credentials, initial).sync(emby.id)
        assertEquals(listOf("A", "B", "C"), repository.tracksForSource(emby.id).map { it.ref.opaqueTrackId })
        val before = requireNotNull(database.remoteSourceDao().getById(emby.id))

        var pages = 0
        val repeated = EmbyJsonTransport { _, _ ->
            pages++
            """{"Items":[{"Id":"A","Type":"Audio"}],"TotalRecordCount":5}"""
        }
        val failure = runCatching {
            EmbySourceSync(repository, credentials, repeated, pageSize = 1).sync(emby.id)
        }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals(2, pages)
        assertEquals(listOf("A", "B", "C"), repository.tracksForSource(emby.id).map { it.ref.opaqueTrackId })
        assertEquals(before, database.remoteSourceDao().getById(emby.id))
    }

    @Test
    fun failedEditRollbackFencesPreEditTokenAndKeepsSubsequentFreshTokensPublishable() = runTest {
        val source = source("rollback-nav")
        repository.upsertSource(source)
        val preEditToken = repository.beginOperation(source.id)!!.token
        val preEditRefreshToken = repository.beginCatalogRefresh(source.id)!!.token

        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse_edit BEFORE UPDATE ON remote_sources BEGIN SELECT RAISE(ABORT,'audit failure'); END",
        )
        try {
            assertTrue(runCatching { repository.upsertSource(source.copy(displayName = "changed")) }.isFailure)
        } finally {
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse_edit")
        }

        val persisted = requireNotNull(database.remoteSourceDao().getById(source.id))
        assertEquals(preEditToken.configRevision, persisted.configRevision)
        assertEquals(source.displayName, repository.sourceSnapshot(source.id)?.instance?.displayName)

        // Tokens minted before the failed edit attempt must remain invalidated.
        assertFalse(repository.publishCatalogIfCurrent(preEditToken, listOf(track(source.id, "stale-op"))))
        assertFalse(repository.publishCatalogIfCurrent(preEditRefreshToken, listOf(track(source.id, "stale-refresh"))))

        // Fresh tokens minted after rollback must match Room's configRevision and publish cleanly.
        val freshToken = repository.beginCatalogRefresh(source.id)!!.token
        assertEquals(persisted.configRevision, freshToken.configRevision)
        assertTrue(repository.publishCatalogIfCurrent(freshToken, listOf(track(source.id, "fresh"))))
        assertEquals(listOf("fresh"), repository.tracksForSource(source.id).map { it.ref.opaqueTrackId })
    }

    @Test
    fun sourceAndCatalogRoundTripUsesStableRemoteIdentity() = runTest {
        val source = source("nav-1")
        val sourceSnapshot = repository.upsertSource(source)
        val operation = repository.beginOperation(source.id)
        assertNotNull(operation)

        val track = track(source.id, "song-9", title = "Nine")
        assertTrue(repository.publishCatalogIfCurrent(operation!!.token, listOf(track)))

        assertEquals(1L, sourceSnapshot.configRevision)
        assertEquals(listOf(source), repository.sources())
        assertEquals(listOf(track), repository.tracksForSource(source.id))
        assertEquals(track, repository.find(listOf(track.ref))[track.ref])

        val stored = database.remoteSourceDao().getById(source.id)!!
        assertEquals("credential/nav-1", stored.credentialRef)
        assertEquals(1L, stored.catalogRevision)
        assertEquals(1234L, stored.lastSyncAtMs)
    }

    @Test
    fun staleGenerationCannotReplaceNewerCatalog() = runTest {
        val source = source("nav-1")
        repository.upsertSource(source)
        val first = repository.beginOperation(source.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(first, listOf(track(source.id, "old"))))

        val stale = repository.beginOperation(source.id)!!.token
        repository.invalidateOperations(source.id)
        val current = repository.beginOperation(source.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(current, listOf(track(source.id, "new"))))

        assertFalse(repository.publishCatalogIfCurrent(stale, listOf(track(source.id, "stale"))))
        assertEquals(listOf("new"), repository.tracksForSource(source.id).map { it.ref.opaqueTrackId })
    }

    @Test
    fun staleSameConfigCatalogRefreshCannotOverwriteNewerRefreshPublication() = runTest {
        val source = source("nav-same-config")
        repository.upsertSource(source)

        val readToken = repository.beginOperation(source.id)!!.token
        val staleRefresh = repository.beginCatalogRefresh(source.id)!!.token
        val newerRefresh = repository.beginCatalogRefresh(source.id)!!.token

        assertTrue(repository.publishCatalogIfCurrent(newerRefresh, listOf(track(source.id, "newer"))))
        assertFalse(repository.publishCatalogIfCurrent(staleRefresh, listOf(track(source.id, "stale"))))
        assertEquals(listOf("newer"), repository.tracksForSource(source.id).map { it.ref.opaqueTrackId })
        assertTrue(repository.sourceOwner(source.id)!!.isCurrent(readToken))
    }

    @Test
    fun sourceEditInvalidatesOldOperationWithoutClearingPublishedCatalog() = runTest {
        val source = source("nav-1")
        repository.upsertSource(source)
        val original = repository.beginOperation(source.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(original, listOf(track(source.id, "kept"))))

        val stale = repository.beginOperation(source.id)!!.token
        val edited = source.copy(endpoint = "https://new.example")
        val editedSnapshot = repository.upsertSource(edited)

        assertEquals(2L, editedSnapshot.configRevision)
        assertFalse(repository.publishCatalogIfCurrent(stale, listOf(track(source.id, "wrong"))))
        assertEquals(listOf("kept"), repository.tracksForSource(source.id).map { it.ref.opaqueTrackId })
        assertEquals("https://new.example", repository.source(source.id)?.endpoint)
    }

    @Test
    fun publishingOneSourceDoesNotMutateAnotherSourceSnapshot() = runTest {
        val a = source("a")
        val b = source("b")
        repository.upsertSource(a)
        repository.upsertSource(b)
        val a1 = repository.beginOperation(a.id)!!.token
        val b1 = repository.beginOperation(b.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(a1, listOf(track(a.id, "a-1"))))
        assertTrue(repository.publishCatalogIfCurrent(b1, listOf(track(b.id, "b-1"))))

        val a2 = repository.beginOperation(a.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(a2, listOf(track(a.id, "a-2"))))

        assertEquals(listOf("a-2"), repository.tracksForSource(a.id).map { it.ref.opaqueTrackId })
        assertEquals(listOf("b-1"), repository.tracksForSource(b.id).map { it.ref.opaqueTrackId })
        assertEquals(1L, database.remoteSourceDao().getById(b.id)!!.catalogRevision)
    }

    @Test
    fun enabledSourceAggregateHidesDisabledCatalogAndPreservesSourceOrder() = runTest {
        val zulu = source("zulu").copy(displayName = "Zulu")
        val alpha = source("alpha").copy(displayName = "Alpha")
        val hidden = source("hidden").copy(displayName = "Hidden", enabled = false)
        repository.upsertSource(zulu)
        repository.upsertSource(alpha)
        repository.upsertSource(hidden)
        assertTrue(
            repository.publishCatalogIfCurrent(
                repository.beginOperation(zulu.id)!!.token,
                listOf(track(zulu.id, "z-1"), track(zulu.id, "z-2")),
            ),
        )
        assertTrue(
            repository.publishCatalogIfCurrent(
                repository.beginOperation(alpha.id)!!.token,
                listOf(track(alpha.id, "a-1")),
            ),
        )
        assertTrue(
            repository.publishCatalogIfCurrent(
                repository.beginOperation(hidden.id)!!.token,
                listOf(track(hidden.id, "hidden-1")),
            ),
        )

        assertEquals(
            listOf("a-1", "z-1", "z-2"),
            repository.tracksForEnabledSources().map { it.ref.opaqueTrackId },
        )
    }

    @Test
    fun enabledSourceFlowFollowsCatalogPublicationAndSourceDisable() = runTest {
        val source = source("live")
        repository.upsertSource(source)
        val published = async(start = CoroutineStart.UNDISPATCHED) {
            repository.observeTracksForEnabledSources()
                .map { tracks -> tracks.map { it.ref.opaqueTrackId } }
                .first { it == listOf("song-1") }
        }

        assertTrue(
            repository.publishCatalogIfCurrent(
                repository.beginOperation(source.id)!!.token,
                listOf(track(source.id, "song-1")),
            ),
        )
        assertEquals(listOf("song-1"), published.await())

        val hidden = async(start = CoroutineStart.UNDISPATCHED) {
            repository.observeTracksForEnabledSources()
                .map { tracks -> tracks.map { it.ref.opaqueTrackId } }
                .first { it.isEmpty() }
        }
        repository.upsertSource(source.copy(enabled = false))
        assertEquals(emptyList<String>(), hidden.await())
    }

    @Test
    fun deleteSourceCascadesCatalogAndRejectsStaleOperation() = runTest {
        val source = source("delete")
        repository.upsertSource(source)
        val token = repository.beginOperation(source.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(token, listOf(track(source.id, "song"))))
        val stale = repository.beginOperation(source.id)!!.token
        assertTrue(repository.deleteSource(source.id))
        assertEquals(null, repository.source(source.id))
        assertTrue(repository.tracksForSource(source.id).isEmpty())
        assertFalse(repository.publishCatalogIfCurrent(stale, emptyList()))
        assertFalse(repository.deleteSource(source.id))
    }
    @Test
    fun configRevisionSurvivesRepositoryRecreation() = runTest {
        val source = source("nav-1")
        repository.upsertSource(source)
        repository.upsertSource(source.copy(displayName = "Edited"))

        val recreated = RemoteCatalogRepository(database)
        val snapshot = recreated.sourceSnapshot(source.id)

        assertEquals(2L, snapshot?.configRevision)
        assertEquals("Edited", snapshot?.instance?.displayName)
    }

    @Test
    fun artworkAuthorizationRequiresCurrentPublishedCatalogReference() = runTest {
        val source = source("nav-1")
        repository.upsertSource(source)
        val first = repository.beginOperation(source.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(first, listOf(track(source.id, "song-1"))))

        assertEquals(
            1L,
            repository.artworkCatalogRevisionIfPublishedForConfig(
                RemoteArtworkRef(source.id, "cover-1"),
                sourceConfigRevision = 1L,
            ),
        )
        assertEquals(
            null,
            repository.artworkCatalogRevisionIfPublishedForConfig(
                RemoteArtworkRef(source.id, "not-published"),
                sourceConfigRevision = 1L,
            ),
        )

        repository.upsertSource(source.copy(endpoint = "https://edited.example"))

        assertEquals(
            null,
            repository.artworkCatalogRevisionIfPublishedForConfig(
                RemoteArtworkRef(source.id, "cover-1"),
                sourceConfigRevision = 2L,
            ),
        )
        val second = repository.beginOperation(source.id)!!.token
        assertTrue(repository.publishCatalogIfCurrent(second, listOf(track(source.id, "song-2"))))
        assertEquals(
            2L,
            repository.artworkCatalogRevisionIfPublishedForConfig(
                RemoteArtworkRef(source.id, "cover-1"),
                sourceConfigRevision = 2L,
            ),
        )
    }

    @Test
    fun smbScopedArtworkAuthorizationUsesCurrentScopeMembership() = runTest {
        val source = RemoteSourceInstance(
            id = "smb-art",
            type = RemoteSourceType.SMB,
            displayName = "SMB Art",
            endpoint = "smb://host/share",
            credentialRef = "credential/smb-art",
        )
        repository.upsertSource(source)
        val token = repository.beginOperation(source.id)!!.token
        val scoped = track(source.id, "Album/Song.flac")

        assertTrue(
            repository.replaceSmbFolderScopeIfCurrent(
                token = token,
                relativeDirectory = "Album",
                includeSubdirectories = false,
                tracks = listOf(scoped),
            ),
        )
        assertEquals(
            0L,
            repository.artworkCatalogRevisionIfPublishedForConfig(
                RemoteArtworkRef(source.id, scoped.artworkOpaqueId),
                sourceConfigRevision = token.configRevision,
            ),
        )

        val scope = repository.smbFolderScopes(source.id).single()
        assertTrue(repository.removeSmbFolderScope(source.id, scope.id))
        assertEquals(
            null,
            repository.artworkCatalogRevisionIfPublishedForConfig(
                RemoteArtworkRef(source.id, scoped.artworkOpaqueId),
                sourceConfigRevision = token.configRevision,
            ),
        )
    }

    @Test
    fun backgroundNoOpPublishPreservesCatalogRevisionWhileUpdatingLastSyncTimestamp() = runTest {
        val source = source("nav-auto")
        repository.upsertSource(source)
        val initialToken = repository.beginCatalogRefresh(source.id)!!.token
        val tracks = listOf(track(source.id, "song-1"), track(source.id, "song-2"))

        assertTrue(
            repository.publishCatalogIfCurrent(
                token = initialToken,
                tracks = tracks,
                syncedAtMs = 1_000L,
                bumpRevisionWhenUnchanged = false,
            ),
        )
        val afterFirst = repository.sourceStatus(source.id)!!
        assertEquals(1L, afterFirst.catalogRevision)
        assertEquals(1_000L, afterFirst.lastSyncAtMs)

        // Periodic 6h automatic sync observes exact same tracks: must NOT bump catalogRevision.
        val unchangedToken = repository.beginCatalogRefresh(source.id)!!.token
        assertTrue(
            repository.publishCatalogIfCurrent(
                token = unchangedToken,
                tracks = tracks,
                syncedAtMs = 25_000L,
                bumpRevisionWhenUnchanged = false,
            ),
        )
        val afterNoOp = repository.sourceStatus(source.id)!!
        assertEquals(1L, afterNoOp.catalogRevision)
        assertEquals(25_000L, afterNoOp.lastSyncAtMs)

        // Actual track modification bumps catalogRevision even on automatic sync.
        val changedToken = repository.beginCatalogRefresh(source.id)!!.token
        assertTrue(
            repository.publishCatalogIfCurrent(
                token = changedToken,
                tracks = listOf(track(source.id, "song-1", title = "Retitled"), track(source.id, "song-2")),
                syncedAtMs = 50_000L,
                bumpRevisionWhenUnchanged = false,
            ),
        )
        assertEquals(2L, repository.sourceStatus(source.id)!!.catalogRevision)
    }

    @Test
    fun smbRenameToggleAndCredentialRotationPreserveFolderScopeMetadataAndFenceStaleTokens() = runTest {
        val source = RemoteSourceInstance(
            id = "smb-nas",
            type = RemoteSourceType.SMB,
            displayName = "Living Room NAS",
            endpoint = "smb://192.168.1.10/Music",
            credentialRef = "cred-v1",
        )
        repository.upsertSource(source)
        val initialToken = repository.beginOperation(source.id)!!.token
        val indexedTrack = track(source.id, "Lossless/Track01.flac").copy(contentRevision = "mtime-1")

        assertTrue(
            repository.replaceSmbFolderScopeIfCurrent(
                token = initialToken,
                relativeDirectory = "Lossless",
                includeSubdirectories = true,
                tracks = listOf(indexedTrack),
            ),
        )

        // Rename + disable/re-enable + rotate credentials on the same SMB endpoint.
        repository.upsertSource(source.copy(displayName = "Bedroom NAS"))
        repository.upsertSource(source.copy(displayName = "Bedroom NAS", enabled = false))
        val finalSnapshot = repository.upsertSource(
            source.copy(displayName = "Bedroom NAS", enabled = true, credentialRef = "cred-v2"),
        )
        assertEquals(4L, finalSnapshot.configRevision)

        // Stale token from before edits must still be fenced.
        assertEquals(null, repository.reusableSmbTracksIfCurrent(initialToken, listOf(indexedTrack.ref)))

        // Current token on the same endpoint must retain reusable SMB metadata and artwork authorization.
        val currentToken = repository.beginOperation(source.id)!!.token
        val reusable = repository.reusableSmbTracksIfCurrent(currentToken, listOf(indexedTrack.ref))
        assertEquals(indexedTrack, reusable?.get(indexedTrack.ref.opaqueTrackId))
        assertEquals(
            0L,
            repository.artworkCatalogRevisionIfPublishedForConfig(
                RemoteArtworkRef(source.id, indexedTrack.artworkOpaqueId),
                sourceConfigRevision = currentToken.configRevision,
            ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun catalogPublicationRejectsMixedSourceTracks() = runTest {
        val source = source("nav-1")
        repository.upsertSource(source)
        val token = repository.beginOperation(source.id)!!.token
        repository.publishCatalogIfCurrent(token, listOf(track("other", "bad")))
    }

    private fun source(id: String) = RemoteSourceInstance(
        id = id,
        type = RemoteSourceType.NAVIDROME,
        displayName = "Source $id",
        endpoint = "https://$id.example",
        credentialRef = "credential/$id",
    )

    private fun track(sourceId: String, remoteId: String, title: String = remoteId) = RemoteTrackSummary(
        ref = RemoteTrackRef(sourceId, remoteId),
        title = title,
        artist = "Artist",
        album = "Album",
        albumArtist = "Album Artist",
        durationSec = 123,
        mimeTypeHint = "audio/flac",
        fileName = "$remoteId.flac",
        suffix = "flac",
        sizeBytes = 456L,
        year = 2026,
        trackNumber = 2,
        discNumber = 1,
        albumOpaqueId = "album-1",
        artistOpaqueId = "artist-1",
        artworkOpaqueId = "cover-1",
    )
}
