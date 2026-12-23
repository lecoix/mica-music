package com.mica.music.data.remote

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.LyricsDocument
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.remote.navidrome.NavidromeHttpExecutor
import com.mica.music.data.remote.navidrome.NavidromeRequestFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteSourceManagerTest {
    private lateinit var database: MicaDatabase
    private lateinit var repository: RemoteCatalogRepository
    private lateinit var credentials: FakeCredentialStore
    private var credentialCounter = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MicaDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setQueryExecutor { command -> command.run() }
            .setTransactionExecutor { command -> command.run() }
            .build()
        repository = RemoteCatalogRepository(database) { 9000L }
        credentials = FakeCredentialStore()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun databaseRejectingRotationRestoresOldCredentialAndRemovesNewSecret() = runTest {
        val manager = manager(NavidromeHttpExecutor { error("No network") })
        val source = manager.createEmby("Home", "https://home.example", "original")
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_change BEFORE UPDATE ON remote_sources " +
                "BEGIN SELECT RAISE(ABORT, 'injected failure'); END",
        )
        assertTrue(runCatching { manager.rotateEmbyApiKey(source.id, "new") }.isFailure)
        assertEquals(source, repository.source(source.id))
        assertEquals(source, repository.sourceSnapshot(source.id)!!.instance)
        assertEquals(setOf(source.credentialRef), credentials.refs())
    }

    @Test
    fun mixedBatchSchedulesOnlyTransientFailuresAndTargetedWorkerStopsAtBudget() = runTest {
        val target = RemoteSyncTarget("retry", 1L, 0L)
        val result = RemoteAutoSyncResult(3, 1, listOf("retry", "login"), listOf(target), listOf("login"))
        val scheduled = mutableListOf<RemoteSyncTarget>()
        suspend fun finish(only: RemoteSyncTarget?, attempt: Int) =
            result.workerResult(only, attempt) { scheduled.add(it) }
        assertEquals(androidx.work.ListenableWorker.Result.failure(), finish(null, 0))
        assertEquals(listOf(target), scheduled)
        assertEquals(androidx.work.ListenableWorker.Result.retry(), finish(target, 0))
        assertEquals(androidx.work.ListenableWorker.Result.failure(), finish(target, 1))
        assertEquals(listOf(target), scheduled)
    }

    @Test
    fun automaticRetryOnlyRunsFailedRevisionAndNeverRepeatsAuthOrFreshSource() = runTest {
        val calls = mutableListOf<String>()
        var offline = true
        val manager = manager(NavidromeHttpExecutor { request ->
            val host = java.net.URI(request.url).host
            calls += host
            when {
                host == "auth.example" -> """{"subsonic-response":{"status":"failed","error":{"code":40}}}"""
                host == "retry.example" && offline -> throw java.io.IOException("offline")
                else -> searchResponse()
            }
        })
        for (id in listOf("auth", "retry", "ok")) {
            credentials.put(id, RemoteCredentialMaterial.UsernamePassword("alice", "password"))
            repository.upsertSource(RemoteSourceInstance(
                id = id, type = RemoteSourceType.NAVIDROME, displayName = id,
                endpoint = "https://$id.example", credentialRef = id,
            ))
        }
        val first = manager.syncEnabledSourcesIfStale(10_000, 2_000)
        assertEquals(listOf("auth"), first.authorizationRequiredIds)
        val target = first.retryTargets.single()
        assertEquals("retry", target.sourceId)
        assertEquals(0L, repository.sourceStatus("retry")!!.lastSyncAtMs)
        calls.clear()
        offline = false
        assertEquals(1, manager.syncEnabledSourcesIfStale(10_000, 2_000, target).succeeded)
        assertEquals(listOf("retry.example"), calls)
        assertEquals(0, manager.syncEnabledSourcesIfStale(10_000, 2_000, target).attempted)
        manager.updateSourceConfig("retry", "Changed", "https://new.example", true)
        assertEquals(0, manager.syncEnabledSourcesIfStale(20_000, 2_000, target).attempted)
        assertEquals(listOf("retry.example"), calls)
    }

    @Test
    fun lateFailureAfterDisableIsObsoleteAndCancellationIsNeverRetried() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var cancel = false
        val manager = manager(NavidromeHttpExecutor {
            if (cancel) throw kotlinx.coroutines.CancellationException("stop")
            entered.complete(Unit)
            release.await()
            throw java.io.IOException("offline")
        })
        val source = manager.createNavidrome("Home", "https://home.example", "alice", "password")
        val old = async { manager.syncEnabledSourcesIfStale(10_000, 2_000) }
        entered.await()
        manager.setEnabled(source.id, false)
        release.complete(Unit)
        val result = old.await()
        assertTrue(result.retryTargets.isEmpty())
        assertTrue(result.failedSourceIds.isEmpty())
        assertEquals(0L, repository.sourceStatus(source.id)!!.lastSyncAtMs)
        manager.setEnabled(source.id, true)
        cancel = true
        val error = runCatching { manager.syncEnabledSourcesIfStale(10_000, 2_000) }.exceptionOrNull()
        assertTrue(error is kotlinx.coroutines.CancellationException)
    }

    @Test
    fun restoredSourceRequiresNewCredentialBeforeUse() = runTest {
        val manager = manager(NavidromeHttpExecutor { error("No network") })
        val source = manager.createEmby("Home", "https://home.example", "original")
        credentials.delete(source.credentialRef)
        assertTrue(manager.statuses().single().authorizationRequired)
        manager.rotateEmbyApiKey(source.id, "replacement")
        assertFalse(manager.statuses().single().authorizationRequired)
    }

    @Test
    fun delayedCredentialRotationCannotResurrectDeletedSourceOrLeaveSecrets() = runTest {
        val manager = manager(NavidromeHttpExecutor { okResponse() })
        val source = manager.createNavidrome("Home", "https://home.example", "alice", "password")
        val entered = CompletableDeferred<String>()
        val release = CompletableDeferred<Unit>()
        credentials.onPut = { ref, _ ->
            entered.complete(ref)
            release.await()
        }
        val old = async { runCatching { manager.rotateNavidromeCredentials(source.id, "alice", "new") } }
        val pending = entered.await()
        manager.deleteSource(source.id)
        release.complete(Unit)
        assertTrue(old.await().isFailure)
        assertEquals(null, repository.source(source.id))
        assertEquals(null, credentials.resolve(pending))
        assertEquals(null, credentials.resolve(source.credentialRef))
    }

    @Test
    fun losingRotationKeepsNewEditAndOriginalSecretAndCreationCannotOverwrite() = runTest {
        val manager = manager(NavidromeHttpExecutor { okResponse() })
        val source = manager.createEmby("Home", "https://home.example", "original")
        credentials.onPut = { _, _ -> manager.setEnabled(source.id, false) }
        assertTrue(runCatching { manager.rotateEmbyApiKey(source.id, "rotated") }.isFailure)
        credentials.onPut = null
        assertTrue(runCatching { manager.createEmby("Duplicate", source.endpoint, "duplicate") }.isFailure)
        assertEquals(source.copy(enabled = false), repository.source(source.id))
        assertEquals(setOf(source.credentialRef), credentials.refs())
        assertEquals("original", (credentials.resolve(source.credentialRef)!!.material as RemoteCredentialMaterial.BearerToken).token)
    }

    @Test
    fun selectedOnlySmbLyricsAreInvalidatedWhenCredentialsChange() = runTest {
        val manager = manager(NavidromeHttpExecutor { error("No network") })
        val source = manager.createSmb("Home", "smb://router/music", "", "")
        val track = RemoteTrackSummary(ref = RemoteTrackRef(source.id, "a"), title = "A", artist = "B")
        assertTrue(repository.registerSelectedTracks(repository.beginOperation(source.id)!!.token, listOf(track)))
        SharedLyricsMemoryCache.load(track.mediaId, "v1", 1) { LyricsDocument() }
        manager.rotateSmbCredentials(source.id, "alice", "password")
        assertEquals(null, SharedLyricsMemoryCache.get(track.mediaId, "v1", 1))
    }

    @Test
    fun smbAnonymousConnectionNeverSchedulesFullScan() = runTest {
        var requests = 0
        val manager = manager(NavidromeHttpExecutor { error("No network expected") }) { requests++ }
        val source = manager.createSmb("Router", "smb://router/music", "", "")
        assertEquals(RemoteCredentialMaterial.Anonymous, credentials.resolve(source.credentialRef)!!.material)
        assertEquals(0, requests)
        assertFalse(repository.sourceStatus(source.id)!!.needsAutomaticSync(Long.MAX_VALUE, 0))
    }

    @Test
    fun createNavidromePersistsOnlyOpaqueCredentialReference() = runTest {
        val manager = manager(executor = NavidromeHttpExecutor { okResponse() })

        val source = manager.createNavidrome(
            displayName = " Home ",
            endpoint = "https://music.example/navidrome/",
            username = " alice ",
            password = "secret-password",
        )

        assertEquals("nav-1", source.id)
        assertEquals("Home", source.displayName)
        assertEquals("https://music.example/navidrome", source.endpoint)
        assertEquals("credential/nav-1/1", source.credentialRef)
        val stored = database.remoteSourceDao().getById(source.id)!!
        assertEquals(source.credentialRef, stored.credentialRef)
        val material = credentials.resolve(source.credentialRef)!!.material as RemoteCredentialMaterial.UsernamePassword
        assertEquals("alice", material.username)
        assertEquals("secret-password", material.password)
        val sourceRow = stored.toString()
        assertFalse(sourceRow.contains("alice"))
        assertFalse(sourceRow.contains("secret-password"))
    }

    @Test
    fun credentialRotationAllocatesNewRefBeforeSwitchingSourcePointer() = runTest {
        val manager = manager(executor = NavidromeHttpExecutor { okResponse() })
        val created = manager.createNavidrome("Home", "https://old.example", "alice", "old")
        val oldRef = created.credentialRef
        var sourceRefObservedDuringPut: String? = null
        credentials.onPut = { _, _ ->
            sourceRefObservedDuringPut = repository.source(created.id)?.credentialRef
        }

        val updated = manager.rotateNavidromeCredentials(created.id, "alice", "new")

        assertEquals(oldRef, sourceRefObservedDuringPut)
        assertNotEquals(oldRef, updated.credentialRef)
        assertEquals(updated.credentialRef, repository.source(created.id)?.credentialRef)
        assertEquals(2L, repository.sourceSnapshot(created.id)?.configRevision)
        assertEquals("new", (credentials.resolve(updated.credentialRef)!!.material as RemoteCredentialMaterial.UsernamePassword).password)
        assertEquals(null, credentials.resolve(oldRef))
    }

    @Test
    fun testAndSyncUseConfiguredSourceWithoutPersistingAuthenticatedUrl() = runTest {
        val requests = mutableListOf<String>()
        val executor = NavidromeHttpExecutor { request ->
            requests += request.url
            when {
                request.url.contains("/rest/ping?") -> okResponse()
                request.url.contains("/rest/search3?") -> searchResponse()
                else -> error("Unexpected request ${request.url}")
            }
        }
        val manager = manager(executor)
        val source = manager.createNavidrome("Home", "https://music.example", "alice", "secret")

        manager.testConnection(source.id)
        val sync = manager.syncNavidrome(source.id)

        assertEquals(1, sync.trackCount)
        val statuses = manager.statuses()
        assertEquals(1, statuses.single().trackCount)
        assertEquals(1L, statuses.single().catalogRevision)
        assertEquals(9000L, statuses.single().lastSyncAtMs)
        assertEquals("song-1", repository.tracksForSource(source.id).single().ref.opaqueTrackId)
        assertTrue(requests.any { it.contains("u=alice") && it.contains("t=") && it.contains("s=fixedsalt") })
        val storedTrack = database.remoteTrackDao().getForSource(source.id).single().toString()
        assertFalse(storedTrack.contains("secret"))
        assertFalse(storedTrack.contains("/rest/stream"))
    }

    @Test
    fun successfulSyncInvalidatesRemoteLyricsMemoryForThatSourceIncludingRemovedTracks() = runTest {
        var searchCalls = 0
        val manager = manager(
            NavidromeHttpExecutor { request ->
                when {
                    request.url.contains("/rest/search3?") -> {
                        searchCalls++
                        searchResponse(if (searchCalls == 1) "song-1" else "song-2")
                    }
                    else -> okResponse()
                }
            },
        )
        val source = manager.createNavidrome("Home", "https://music.example", "alice", "secret")
        manager.syncNavidrome(source.id)
        val removedMediaId = repository.tracksForSource(source.id).single().mediaId
        SharedLyricsMemoryCache.load(removedMediaId, "test-revision", 77) { LyricsDocument() }
        assertTrue(SharedLyricsMemoryCache.get(removedMediaId, "test-revision", 77) != null)

        manager.syncNavidrome(source.id)

        assertEquals(null, SharedLyricsMemoryCache.get(removedMediaId, "test-revision", 77))
        assertEquals("song-2", repository.tracksForSource(source.id).single().ref.opaqueTrackId)
    }

    @Test
    fun disablingSourceInvalidatesOldOperationAndBlocksNetworkUse() = runTest {
        var calls = 0
        val manager = manager(NavidromeHttpExecutor { calls += 1; okResponse() })
        val source = manager.createNavidrome("Home", "https://music.example", "alice", "secret")
        val oldToken = repository.beginOperation(source.id)!!.token

        manager.setEnabled(source.id, false)

        assertFalse(repository.publishCatalogIfCurrent(oldToken, emptyList()))
        val error = runCatching { manager.testConnection(source.id) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals(0, calls)
    }

    @Test
    fun webDavSourceUsesIndependentTypeIdentityAndCredentialRotation() = runTest {
        val manager = manager(executor = NavidromeHttpExecutor { okResponse() })
        val source = manager.createWebDav(
            displayName = " Files ",
            endpoint = "https://dav.example/music/",
            username = " alice ",
            password = "old-secret",
        )

        assertEquals(RemoteSourceType.WEBDAV, source.type)
        assertEquals("Files", source.displayName)
        assertEquals("https://dav.example/music", source.endpoint)
        val oldRef = source.credentialRef
        val rotated = manager.rotateWebDavCredentials(source.id, "alice", "new-secret")

        assertNotEquals(oldRef, rotated.credentialRef)
        assertEquals(RemoteSourceType.WEBDAV, repository.source(source.id)?.type)
        assertEquals("new-secret", (credentials.resolve(rotated.credentialRef)!!.material as RemoteCredentialMaterial.UsernamePassword).password)
        assertEquals(null, credentials.resolve(oldRef))
    }
    @Test
    fun smbSourceNormalizesShareEndpointAndRotatesOpaqueCredentialRef() = runTest {
        val manager = manager(executor = NavidromeHttpExecutor { okResponse() })
        val source = manager.createSmb(
            displayName = " NAS ",
            endpoint = " SMB://NAS.local:445/Music/My Albums/ ",
            username = " HOME\\alice ",
            password = "old-secret",
        )

        assertEquals(RemoteSourceType.SMB, source.type)
        assertEquals("NAS", source.displayName)
        assertEquals("smb://nas.local/Music/My%20Albums", source.endpoint)
        val oldRef = source.credentialRef
        val rotated = manager.rotateSmbCredentials(source.id, "HOME\\alice", "new-secret")

        assertNotEquals(oldRef, rotated.credentialRef)
        assertEquals("new-secret", (credentials.resolve(rotated.credentialRef)!!.material as RemoteCredentialMaterial.UsernamePassword).password)
        assertEquals(null, credentials.resolve(oldRef))
        assertTrue(runCatching {
            manager.updateSourceConfig(source.id, "NAS", "smb://NAS.local/Music/Other/", true)
        }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(source.endpoint, repository.source(source.id)!!.endpoint)
    }
    @Test
    fun deletingSourceRemovesCatalogInvalidatesOperationAndDestroysCredential() = runTest {
        val manager = manager(executor = NavidromeHttpExecutor { request ->
            if (request.url.contains("/rest/search3?")) searchResponse() else okResponse()
        })
        val source = manager.createNavidrome("Home", "https://music.example", "alice", "secret")
        manager.syncNavidrome(source.id)
        val stale = repository.beginOperation(source.id)!!.token
        val mediaId = repository.tracksForSource(source.id).single().mediaId
        SharedLyricsMemoryCache.load(mediaId, "delete-test", 99) { LyricsDocument() }

        manager.deleteSource(source.id)

        assertEquals(null, repository.source(source.id))
        assertTrue(repository.tracksForSource(source.id).isEmpty())
        assertFalse(repository.publishCatalogIfCurrent(stale, emptyList()))
        assertEquals(null, credentials.resolve(source.credentialRef))
        assertEquals(null, SharedLyricsMemoryCache.get(mediaId, "delete-test", 99))
    }

    @Test
    fun credentialRotationDeletesPreviousEncryptedCredential() = runTest {
        val manager = manager(executor = NavidromeHttpExecutor { okResponse() })
        val source = manager.createNavidrome("Home", "https://music.example", "alice", "old")
        val oldRef = source.credentialRef

        val rotated = manager.rotateNavidromeCredentials(source.id, "alice", "new")

        assertEquals(null, credentials.resolve(oldRef))
        assertEquals("new", (credentials.resolve(rotated.credentialRef)!!.material as RemoteCredentialMaterial.UsernamePassword).password)
    }
    @Test
    fun sourceChangesRequestAutomaticCatchUpOnlyWhenEnabled() = runTest {
        var requests = 0
        val manager = manager(
            executor = NavidromeHttpExecutor { okResponse() },
            automaticSyncRequest = { requests += 1 },
        )

        val source = manager.createNavidrome("Home", "https://music.example", "alice", "secret")
        assertEquals(1, requests)

        manager.setEnabled(source.id, false)
        assertEquals(1, requests)

        manager.setEnabled(source.id, true)
        assertEquals(2, requests)

        manager.updateSourceConfig(source.id, "Home", "https://new.example", true)
        assertEquals(3, requests)

        manager.rotateNavidromeCredentials(source.id, "alice", "new-secret")
        assertEquals(4, requests)
    }
    @Test
    fun automaticSyncSkipsFreshAndDisabledSourcesAndContinuesAfterOneFailure() = runTest {
        val manager = manager(
            NavidromeHttpExecutor { request ->
                when {
                    request.url.contains("fail.example") -> error("offline")
                    request.url.contains("/rest/search3?") -> searchResponse()
                    else -> okResponse()
                }
            },
        )
        suspend fun addSource(id: String, endpoint: String, enabled: Boolean = true) {
            val credentialRef = "credential/$id"
            credentials.put(
                credentialRef,
                RemoteCredentialMaterial.UsernamePassword("alice", "secret"),
            )
            repository.upsertSource(
                RemoteSourceInstance(
                    id = id,
                    type = RemoteSourceType.NAVIDROME,
                    displayName = id,
                    endpoint = endpoint,
                    credentialRef = credentialRef,
                    enabled = enabled,
                ),
            )
        }
        addSource("good", "https://good.example")
        addSource("fail", "https://fail.example")
        addSource("fresh", "https://fresh.example")
        addSource("disabled", "https://disabled.example", enabled = false)
        manager.syncSource("fresh")

        val result = manager.syncEnabledSourcesIfStale(
            nowMs = 10_000L,
            staleAfterMs = 2_000L,
        )

        assertEquals(2, result.attempted)
        assertEquals(1, result.succeeded)
        assertEquals(listOf("fail"), result.failedSourceIds)
        assertEquals(9000L, repository.sourceStatus("good")?.lastSyncAtMs)
        assertEquals(0L, repository.sourceStatus("fail")?.lastSyncAtMs)
        assertEquals(9000L, repository.sourceStatus("fresh")?.lastSyncAtMs)
        assertEquals(0L, repository.sourceStatus("disabled")?.lastSyncAtMs)
    }

    @Test
    fun concurrentCatalogSyncsForSameSourceRunSerially() = runTest {
        var inFlight = 0
        var maxInFlight = 0
        var searchPasses = 0
        val firstSearchStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val manager = manager(
            NavidromeHttpExecutor { request ->
                when {
                    request.url.contains("/rest/ping?") -> okResponse()
                    request.url.contains("/rest/search3?") -> {
                        searchPasses += 1
                        inFlight += 1
                        maxInFlight = maxOf(maxInFlight, inFlight)
                        try {
                            if (searchPasses == 1) {
                                firstSearchStarted.complete(Unit)
                                releaseFirst.await()
                            }
                            searchResponse("song-$searchPasses")
                        } finally {
                            inFlight -= 1
                        }
                    }
                    else -> error("Unexpected request ${request.url}")
                }
            },
        )
        val source = manager.createNavidrome("Home", "https://music.example", "alice", "secret")

        val first = async { manager.syncNavidrome(source.id) }
        firstSearchStarted.await()
        val second = async { manager.syncNavidrome(source.id) }
        repeat(5) { yield() }
        assertEquals(1, inFlight)
        assertEquals(1, maxInFlight)

        releaseFirst.complete(Unit)
        first.await()
        second.await()

        assertEquals(1, maxInFlight)
        assertEquals(2, searchPasses)
        assertEquals("song-2", repository.tracksForSource(source.id).single().ref.opaqueTrackId)
    }

    @Test
    fun startManualSyncAttachesToActiveSyncWithoutDuplicatePassAndSupportsCancel() = runTest {
        val searchStarted = CompletableDeferred<Unit>()
        val releaseSearch = CompletableDeferred<Unit>()
        var searchPasses = 0
        val manager = RemoteSourceManager(
            catalogRepository = repository,
            credentialStore = credentials,
            navidromeExecutor = NavidromeHttpExecutor { request ->
                when {
                    request.url.contains("/rest/ping?") -> okResponse()
                    request.url.contains("/rest/search3?") -> {
                        searchPasses += 1
                        searchStarted.complete(Unit)
                        releaseSearch.await()
                        searchResponse("song-$searchPasses")
                    }
                    else -> error("Unexpected request ${request.url}")
                }
            },
            navidromeRequestFactory = NavidromeRequestFactory(saltProvider = { "fixedsalt" }),
            sourceIdProvider = { _ -> "nav-1" },
            credentialRefProvider = { sourceId -> "credential/$sourceId/${++credentialCounter}" },
            processScope = this,
        )
        val source = manager.createNavidrome("Home", "https://music.example", "alice", "secret")

        assertTrue(manager.startManualSync(source.id))
        searchStarted.await()
        assertTrue(manager.syncStatuses.value[source.id]?.active == true)
        assertFalse(manager.startManualSync(source.id))
        val autoResult = manager.syncEnabledSourcesIfStale(nowMs = 10_000L, staleAfterMs = 0L)
        assertEquals(0, autoResult.attempted)

        manager.cancelSync(source.id)
        releaseSearch.complete(Unit)
        repeat(5) { yield() }

        assertEquals(1, searchPasses)
        assertFalse(manager.syncStatuses.value[source.id]?.active == true)
        assertEquals("Sync stopped", manager.syncStatuses.value[source.id]?.lastMessage)
    }

    @Test
    fun endpointValidationRejectsEmbeddedCredentialAndQuery() {
        val embedded = runCatching {
            RemoteSourceManager.normalizeHttpEndpoint("https://alice:secret@music.example")
        }.exceptionOrNull()
        val query = runCatching {
            RemoteSourceManager.normalizeHttpEndpoint("https://music.example?token=secret")
        }.exceptionOrNull()
        val badScheme = runCatching {
            RemoteSourceManager.normalizeHttpEndpoint("smb://music.example/share")
        }.exceptionOrNull()

        assertTrue(embedded is IllegalArgumentException)
        assertTrue(query is IllegalArgumentException)
        assertTrue(badScheme is IllegalArgumentException)
        assertEquals(
            "http://192.168.1.2:4533/navidrome",
            RemoteSourceManager.normalizeHttpEndpoint(" http://192.168.1.2:4533/navidrome/ "),
        )
    }

    private fun manager(
        executor: NavidromeHttpExecutor,
        automaticSyncRequest: () -> Unit = {},
    ): RemoteSourceManager = RemoteSourceManager(
        catalogRepository = repository,
        credentialStore = credentials,
        navidromeExecutor = executor,
        navidromeRequestFactory = NavidromeRequestFactory(saltProvider = { "fixedsalt" }),
        sourceIdProvider = { _ -> "nav-1" },
        credentialRefProvider = { sourceId -> "credential/$sourceId/${++credentialCounter}" },
        automaticSyncRequest = automaticSyncRequest,
    )

    private fun okResponse(): String = """{"subsonic-response":{"status":"ok"}}"""

    private fun searchResponse(songId: String = "song-1"): String =
        """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"$songId","title":"One","artist":"Artist","album":"Album","duration":120,"contentType":"audio/flac","suffix":"flac"}]}}}"""

    private class FakeCredentialStore : MutableSecureRemoteCredentialStore {
        private val values = linkedMapOf<String, RemoteCredentialSnapshot>()
        fun refs() = values.keys.toSet()
        var onPut: (suspend (String, RemoteCredentialMaterial) -> Unit)? = null

        override suspend fun resolve(credentialRef: String): RemoteCredentialSnapshot? = values[credentialRef]

        override suspend fun put(
            credentialRef: String,
            material: RemoteCredentialMaterial,
        ): RemoteCredentialSnapshot {
            onPut?.invoke(credentialRef, material)
            val next = RemoteCredentialSnapshot(
                credentialRef = credentialRef,
                revision = (values[credentialRef]?.revision ?: 0L) + 1L,
                material = material,
            )
            values[credentialRef] = next
            return next
        }

        override suspend fun delete(credentialRef: String): Boolean = values.remove(credentialRef) != null
    }
}
