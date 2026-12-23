package com.mica.music.data.remote

import android.content.Context
import androidx.annotation.StringRes
import com.mica.music.R
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.remote.emby.EmbySourceSync
import com.mica.music.data.remote.emby.EmbyCatalogClient
import com.mica.music.data.remote.emby.EmbySyncResult
import com.mica.music.data.remote.navidrome.NavidromeException
import com.mica.music.data.remote.navidrome.NavidromeHttpExecutor
import com.mica.music.data.remote.navidrome.NavidromeProtocolCatalogApi
import com.mica.music.data.remote.navidrome.NavidromeRequestFactory
import com.mica.music.data.remote.navidrome.NavidromeSourceSync
import com.mica.music.data.remote.navidrome.NavidromeSyncResult
import com.mica.music.data.remote.webdav.WebDavSourceSync
import com.mica.music.data.remote.webdav.WebDavSyncProgress
import com.mica.music.data.remote.webdav.WebDavSyncResult
import com.mica.music.data.remote.smb.SmbPathCodec
import com.mica.music.data.remote.smb.SmbSourceSync
import com.mica.music.data.remote.smb.SmbSyncResult
import com.mica.music.util.DiagnosticLog
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class RemoteSourceSyncStatus(
    val sourceInstanceId: String,
    val displayName: String,
    val active: Boolean,
    val entriesPublished: Boolean = false,
    val phase: String = "",
    val discoveredTracks: Int = 0,
    val lastMessage: String? = null,
    val isError: Boolean = false,
)

/**
 * Application-facing owner for remote source configuration and explicit synchronization.
 *
 * Credential rotation always writes a brand-new credentialRef before atomically switching the
 * source row to that ref. The currently published source therefore never observes new credential
 * material paired with its old endpoint/config revision.
 *
 * Catalog sync for a given source is single-flight and owner-fenced: overlapping manual and
 * automatic refreshes serialize on one per-source mutex, and each refresh also advances the
 * owner's catalog-refresh generation so stale same-config syncs cannot publish even if invoked
 * concurrently. Source edit / explicit invalidation still advance the broader operation generation.
 */
internal class RemoteSourceManager internal constructor(
    private val catalogRepository: RemoteCatalogRepository,
    private val credentialStore: MutableSecureRemoteCredentialStore,
    private val navidromeExecutor: NavidromeHttpExecutor,
    private val navidromeRequestFactory: NavidromeRequestFactory = NavidromeRequestFactory(),
    private val sourceIdProvider: (RemoteSourceType) -> String = { type -> "${type.name.lowercase()}-${UUID.randomUUID()}" },
    private val credentialRefProvider: (String) -> String = { sourceId ->
        "remote-credential/$sourceId/${UUID.randomUUID()}"
    },
    private val fileMetadataProbe: RemoteTrackMetadataProbe? = null,
    private val automaticSyncRequest: () -> Unit = {},
    private val processScope: CoroutineScope? = null,
    private val context: Context? = null,
) {
    private fun str(@StringRes id: Int, fallback: String, vararg args: Any): String =
        context?.getString(id, *args) ?: fallback

    private class SourceSyncCancelledException(cause: Throwable? = null) :
        CancellationException("Remote source sync cancelled by source lifecycle change") {
        init {
            if (cause != null) initCause(cause)
        }
    }

    private class ActiveSyncRun(
        val runId: Long,
        val job: Job?,
    ) {
        @Volatile
        var cancelledBySource: Boolean = false
    }

    private val sourceSyncLockGuard = Mutex()
    private val sourceSyncLocks = mutableMapOf<String, Mutex>()
    private val syncStateMutex = Mutex()
    private var syncRunSequence = 0L
    private val activeSyncRuns = mutableMapOf<String, ActiveSyncRun>()
    private val mutableSyncStatuses = MutableStateFlow<Map<String, RemoteSourceSyncStatus>>(emptyMap())
    val syncStatuses: StateFlow<Map<String, RemoteSourceSyncStatus>> = mutableSyncStatuses.asStateFlow()

    constructor(
        catalogRepository: RemoteCatalogRepository,
        credentialStore: MutableSecureRemoteCredentialStore,
        fileMetadataProbe: RemoteTrackMetadataProbe? = null,
        automaticSyncRequest: () -> Unit = {},
        processScope: CoroutineScope? = null,
        context: Context? = null,
    ) : this(
        catalogRepository = catalogRepository,
        credentialStore = credentialStore,
        navidromeExecutor = com.mica.music.data.remote.navidrome.UrlConnectionNavidromeHttpExecutor(),
        fileMetadataProbe = fileMetadataProbe,
        automaticSyncRequest = automaticSyncRequest,
        processScope = processScope,
        context = context,
    )

    suspend fun statuses(): List<RemoteSourceStatus> = withContext(Dispatchers.IO) {
        catalogRepository.sourceStatuses().map { status ->
            val missing = try {
                credentialStore.resolve(status.instance.credentialRef) == null
            } catch (error: CancellationException) {
                throw error
            } catch (_: IllegalStateException) {
                true // Legacy backup restored without the corresponding Android Keystore key.
            }
            status.copy(authorizationRequired = missing)
        }
    }

    suspend fun createNavidrome(
        displayName: String,
        endpoint: String,
        username: String,
        password: String,
        enabled: Boolean = true,
    ): RemoteSourceInstance {
        val sourceId = sourceIdProvider(RemoteSourceType.NAVIDROME).trim()
        require(sourceId.isNotBlank()) { "Generated remote source id must not be blank" }
        val credentialRef = credentialRefProvider(sourceId).trim()
        require(credentialRef.isNotBlank()) { "Generated credentialRef must not be blank" }
        val instance = RemoteSourceInstance(
            id = sourceId,
            type = RemoteSourceType.NAVIDROME,
            displayName = normalizeDisplayName(displayName),
            endpoint = normalizeHttpEndpoint(endpoint),
            credentialRef = credentialRef,
            enabled = enabled,
        )
        commitCredential(
            instance,
            RemoteCredentialMaterial.UsernamePassword(
                username = normalizeUsername(username),
                password = normalizePassword(password),
            ),
        )
        if (instance.enabled) automaticSyncRequest()
        return instance
    }

    suspend fun createEmby(
        displayName: String,
        endpoint: String,
        apiKey: String,
        enabled: Boolean = true,
    ): RemoteSourceInstance {
        val sourceId = sourceIdProvider(RemoteSourceType.EMBY).trim()
        require(sourceId.isNotBlank()) { "Generated remote source id must not be blank" }
        val credentialRef = credentialRefProvider(sourceId).trim()
        require(credentialRef.isNotBlank()) { "Generated credentialRef must not be blank" }
        val instance = RemoteSourceInstance(
            id = sourceId,
            type = RemoteSourceType.EMBY,
            displayName = normalizeDisplayName(displayName),
            endpoint = normalizeHttpEndpoint(endpoint),
            credentialRef = credentialRef,
            enabled = enabled,
        )
        commitCredential(instance, RemoteCredentialMaterial.BearerToken("", apiKey.trim().also {
            require(it.isNotBlank()) { "Emby API Key must not be blank" }
        }))
        if (enabled) automaticSyncRequest()
        return instance
    }

    suspend fun rotateEmbyApiKey(sourceInstanceId: String, apiKey: String): RemoteSourceInstance {
        val expected = requireSnapshot(sourceInstanceId)
        require(expected.instance.type == RemoteSourceType.EMBY) { "Source is not Emby" }
        require(apiKey.isNotBlank()) { "Emby API Key must not be blank" }
        return rotateCredential(expected, RemoteCredentialMaterial.BearerToken("", apiKey.trim()))
    }

    suspend fun createWebDav(
        displayName: String,
        endpoint: String,
        username: String,
        password: String,
        enabled: Boolean = true,
    ): RemoteSourceInstance {
        val sourceId = sourceIdProvider(RemoteSourceType.WEBDAV).trim()
        require(sourceId.isNotBlank()) { "Generated remote source id must not be blank" }
        val credentialRef = credentialRefProvider(sourceId).trim()
        require(credentialRef.isNotBlank()) { "Generated credentialRef must not be blank" }
        val instance = RemoteSourceInstance(
            id = sourceId,
            type = RemoteSourceType.WEBDAV,
            displayName = normalizeDisplayName(displayName),
            endpoint = normalizeHttpEndpoint(endpoint),
            credentialRef = credentialRef,
            enabled = enabled,
        )
        commitCredential(
            instance,
            RemoteCredentialMaterial.UsernamePassword(
                username = normalizeUsername(username),
                password = normalizePassword(password),
            ),
        )
        if (instance.enabled) automaticSyncRequest()
        return instance
    }
    suspend fun createSmb(
        displayName: String,
        endpoint: String,
        username: String,
        password: String,
        enabled: Boolean = true,
    ): RemoteSourceInstance {
        val sourceId = sourceIdProvider(RemoteSourceType.SMB).trim()
        require(sourceId.isNotBlank()) { "Generated remote source id must not be blank" }
        val credentialRef = credentialRefProvider(sourceId).trim()
        require(credentialRef.isNotBlank()) { "Generated credentialRef must not be blank" }
        val instance = RemoteSourceInstance(
            id = sourceId,
            type = RemoteSourceType.SMB,
            displayName = normalizeDisplayName(displayName),
            endpoint = SmbPathCodec.normalizeSourceEndpoint(endpoint),
            credentialRef = credentialRef,
            enabled = enabled,
        )
        commitCredential(
            instance,
            if (username.isBlank()) RemoteCredentialMaterial.Anonymous else RemoteCredentialMaterial.UsernamePassword(
                username = normalizeUsername(username),
                password = password,
            ),
        )

        return instance
    }
    suspend fun updateSourceConfig(
        sourceInstanceId: String,
        displayName: String,
        endpoint: String,
        enabled: Boolean,
    ): RemoteSourceInstance {
        val expected = requireSnapshot(sourceInstanceId)
        val current = expected.instance
        require(current.type != RemoteSourceType.SMB || normalizeEndpoint(current.type, endpoint) == current.endpoint) {
            str(
                R.string.remote_error_smb_endpoint_change,
                "To change an SMB address, add a new connection so existing playlist references stay intact.",
            )
        }
        val updated = current.copy(
            displayName = normalizeDisplayName(displayName),
            endpoint = normalizeEndpoint(current.type, endpoint),
            enabled = enabled,
        )
        cancelSync(sourceInstanceId, message = null)
        withContext(NonCancellable) {
            catalogRepository.commitSource(expected, updated)
            invalidateSourceLyrics(sourceInstanceId)
        }
        if (updated.enabled && updated.type != RemoteSourceType.SMB) automaticSyncRequest()
        return updated
    }

    suspend fun setEnabled(sourceInstanceId: String, enabled: Boolean): RemoteSourceInstance {
        val expected = requireSnapshot(sourceInstanceId)
        val current = expected.instance
        if (current.enabled == enabled) return current
        val updated = current.copy(enabled = enabled)
        if (!enabled) cancelSync(sourceInstanceId, message = null)
        withContext(NonCancellable) {
            catalogRepository.commitSource(expected, updated)
            invalidateSourceLyrics(sourceInstanceId)
        }
        if (updated.enabled && updated.type != RemoteSourceType.SMB) automaticSyncRequest()
        return updated
    }

    suspend fun deleteSource(sourceInstanceId: String) {
        val expected = requireSnapshot(sourceInstanceId)
        cancelSync(sourceInstanceId, clearStatus = true)
        withContext(NonCancellable) {
            val mediaIds = catalogRepository.deleteSourceIfCurrent(expected)
            SharedLyricsMemoryCache.invalidateSongs(mediaIds)
            forgetSourceCatalogSyncLock(sourceInstanceId)
            credentialStore.delete(expected.instance.credentialRef)
        }
    }

    suspend fun rotateNavidromeCredentials(
        sourceInstanceId: String,
        username: String,
        password: String,
    ): RemoteSourceInstance {
        val expected = requireSnapshot(sourceInstanceId)
        require(expected.instance.type == RemoteSourceType.NAVIDROME)
        return rotateUsernamePasswordCredentials(expected, username, password)
    }

    suspend fun rotateWebDavCredentials(
        sourceInstanceId: String,
        username: String,
        password: String,
    ): RemoteSourceInstance {
        val expected = requireSnapshot(sourceInstanceId)
        require(expected.instance.type == RemoteSourceType.WEBDAV)
        return rotateUsernamePasswordCredentials(expected, username, password)
    }
    suspend fun rotateSmbCredentials(
        sourceInstanceId: String,
        username: String,
        password: String,
    ): RemoteSourceInstance {
        val expected = requireSnapshot(sourceInstanceId)
        require(expected.instance.type == RemoteSourceType.SMB)
        return rotateUsernamePasswordCredentials(expected, username, password)
    }
    /**
     * Launches a process-scoped manual sync that survives leaving the settings screen.
     * Returns false when a sync (manual or automatic) is already running for [sourceInstanceId],
     * letting the UI attach directly to its live progress instead of queueing a duplicate pass.
     */
    suspend fun startManualSync(sourceInstanceId: String): Boolean {
        val scope = processScope ?: error("RemoteSourceManager processScope is required for manual sync")
        val source = requireSource(sourceInstanceId)
        require(source.enabled) { "Remote source is disabled" }
        require(source.type != RemoteSourceType.SMB) { "SMB uses directory browsing; full-source sync is disabled" }
        val launchedJob = syncStateMutex.withLock {
            val existing = activeSyncRuns[sourceInstanceId]
            if (existing != null && existing.job?.isActive == true) {
                return false
            }
            val placeholderRunId = ++syncRunSequence
            val job = scope.launch(start = CoroutineStart.LAZY) {
                runCatching { syncSource(sourceInstanceId) }
                    .onFailure { failure ->
                        if (failure !is CancellationException) {
                            DiagnosticLog.event(
                                "RemoteMusic",
                                "manual-sync failed sourceId=$sourceInstanceId type=${failure.javaClass.name} message=${failure.message.orEmpty()}",
                            )
                        }
                    }
            }
            activeSyncRuns[sourceInstanceId] = ActiveSyncRun(placeholderRunId, job)
            mutableSyncStatuses.value = mutableSyncStatuses.value + (
                sourceInstanceId to RemoteSourceSyncStatus(
                    sourceInstanceId = sourceInstanceId,
                    displayName = source.displayName,
                    active = true,
                    phase = str(R.string.remote_sync_phase_connecting, "Connecting…"),
                )
            )
            job
        }
        launchedJob.start()
        return true
    }

    suspend fun cancelSync(
        sourceInstanceId: String,
        message: String? = null,
        clearStatus: Boolean = false,
    ) = withContext(NonCancellable) {
        val activeRun = syncStateMutex.withLock {
            val removed = activeSyncRuns.remove(sourceInstanceId)?.also {
                it.cancelledBySource = true
            }
            if (clearStatus) {
                mutableSyncStatuses.value = mutableSyncStatuses.value - sourceInstanceId
            } else {
                val previous = mutableSyncStatuses.value[sourceInstanceId]
                if (previous != null) {
                    val resolvedMessage = message ?: if (previous.active) {
                        if (previous.entriesPublished) {
                            str(
                                R.string.remote_sync_stopped_partial,
                                "Sync stopped. ${previous.discoveredTracks} imported tracks kept; sync again later to finish metadata.",
                                previous.discoveredTracks,
                            )
                        } else {
                            str(R.string.remote_sync_stopped, "Sync stopped")
                        }
                    } else {
                        previous.lastMessage
                    }
                    mutableSyncStatuses.value = mutableSyncStatuses.value + (
                        sourceInstanceId to previous.copy(
                            active = false,
                            phase = "",
                            lastMessage = resolvedMessage,
                            isError = false,
                        )
                    )
                }
            }
            removed
        }
        activeRun?.job?.cancel(SourceSyncCancelledException())
    }

    suspend fun syncSource(sourceInstanceId: String) {
        withSourceCatalogSyncLock(sourceInstanceId) { syncSourceLocked(sourceInstanceId, true) }
    }

    private suspend fun syncSourceLocked(
        sourceInstanceId: String,
        bumpRevisionWhenUnchanged: Boolean,
        expectedRevision: Long? = null,
    ) {
        when (requireSource(sourceInstanceId).type) {
            RemoteSourceType.NAVIDROME -> syncNavidromeLocked(sourceInstanceId, Int.MAX_VALUE, bumpRevisionWhenUnchanged, expectedRevision)
            RemoteSourceType.EMBY -> syncEmbyLocked(sourceInstanceId, EmbySourceSync.MAX_TRACKS, bumpRevisionWhenUnchanged, expectedRevision)
            RemoteSourceType.WEBDAV -> syncWebDavLocked(sourceInstanceId, Int.MAX_VALUE, bumpRevisionWhenUnchanged, expectedRevision)
            RemoteSourceType.SMB -> error("SMB uses directory browsing; full-source sync is disabled")
        }
    }

    suspend fun syncEnabledSourcesIfStale(
        nowMs: Long = System.currentTimeMillis(),
        staleAfterMs: Long,
        only: RemoteSyncTarget? = null,
    ): RemoteAutoSyncResult {
        val candidates = if (only == null) catalogRepository.sourceStatuses()
        else listOfNotNull(catalogRepository.sourceStatus(only.sourceId)).filter { it.syncTarget() == only }
        val failed = mutableListOf<String>()
        val retries = mutableListOf<RemoteSyncTarget>()
        val auth = mutableListOf<String>()
        var attempted = 0
        var succeeded = 0
        for (status in candidates) {
            if (!status.needsAutomaticSync(nowMs, staleAfterMs) || isSyncActive(status.instance.id)) continue
            val target = status.syncTarget()
            val id = target.sourceId
            currentCoroutineContext().ensureActive()
            try {
                withSourceCatalogSyncLock(id) {
                    val latest = catalogRepository.sourceStatus(id)
                    if (latest?.syncTarget() != target || !latest.instance.enabled) return@withSourceCatalogSyncLock
                    attempted++
                    syncSourceLocked(id, bumpRevisionWhenUnchanged = false, expectedRevision = target.configRevision)
                    succeeded++
                }
            } catch (error: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (error !is SourceSyncCancelledException) throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                val latest = catalogRepository.sourceStatus(id)
                if (latest?.syncTarget() != target || !latest.instance.enabled) continue
                when (error.syncFailure()) {
                    SyncFailure.OBSOLETE -> continue
                    SyncFailure.AUTH -> auth += id
                    SyncFailure.TRANSIENT -> retries += target
                    SyncFailure.PERMANENT -> Unit
                }
                failed += id
            }
        }
        return RemoteAutoSyncResult(attempted, succeeded, failed, retries, auth)
    }

    suspend fun testConnection(sourceInstanceId: String) {
        val source = requireSource(sourceInstanceId)
        require(source.enabled) { "Remote source is disabled" }
        when (source.type) {
            RemoteSourceType.NAVIDROME -> {
                val owner = catalogRepository.sourceOwner(sourceInstanceId)
                    ?: error("Remote source disappeared before connection test")
                NavidromeProtocolCatalogApi(
                    sourceOwner = owner,
                    credentialStore = credentialStore,
                    executor = navidromeExecutor,
                    requestFactory = navidromeRequestFactory,
                ).ping()
            }
            RemoteSourceType.EMBY -> {
                val owner = catalogRepository.sourceOwner(sourceInstanceId)
                    ?: error("Remote source disappeared before connection test")
                EmbyCatalogClient(owner, credentialStore).testConnection()
            }
            RemoteSourceType.WEBDAV -> WebDavSourceSync(catalogRepository, credentialStore)
                .testConnection(sourceInstanceId)
            RemoteSourceType.SMB -> SmbSourceSync(catalogRepository, credentialStore).testConnection(sourceInstanceId)
        }
    }

    suspend fun syncNavidrome(
        sourceInstanceId: String,
        limit: Int = Int.MAX_VALUE,
    ): NavidromeSyncResult = withSourceCatalogSyncLock(sourceInstanceId) {
        syncNavidromeLocked(sourceInstanceId, limit, bumpRevisionWhenUnchanged = true)
    }

    private suspend fun syncNavidromeLocked(
        sourceInstanceId: String,
        limit: Int,
        bumpRevisionWhenUnchanged: Boolean,
        expectedRevision: Long? = null,
    ): NavidromeSyncResult {
        val source = requireNavidromeSource(sourceInstanceId)
        require(source.enabled) { "Remote source is disabled" }
        return runTrackedSync(source, initialPhase = str(R.string.remote_sync_phase_library, "Syncing library…")) { _ ->
            val beforeRevision = catalogRepository.sourceStatus(sourceInstanceId)?.catalogRevision
            val previousMediaIds = catalogRepository.mediaIdsForSource(sourceInstanceId)
            val result = NavidromeSourceSync(
                catalogRepository = catalogRepository,
                credentialStore = credentialStore,
                executor = navidromeExecutor,
                requestFactory = navidromeRequestFactory,
            ).sync(sourceInstanceId, limit, bumpRevisionWhenUnchanged, expectedRevision)
            val afterRevision = catalogRepository.sourceStatus(sourceInstanceId)?.catalogRevision
            if (bumpRevisionWhenUnchanged || beforeRevision != afterRevision) {
                invalidateSourceLyrics(sourceInstanceId, previousMediaIds)
            }
            result to str(
                R.string.remote_sync_complete,
                "${source.displayName} sync complete (${result.trackCount} tracks)",
                source.displayName,
                result.trackCount,
            )
        }
    }

    suspend fun syncEmby(
        sourceInstanceId: String,
        limit: Int = EmbySourceSync.MAX_TRACKS,
    ): EmbySyncResult = withSourceCatalogSyncLock(sourceInstanceId) {
        syncEmbyLocked(sourceInstanceId, limit, bumpRevisionWhenUnchanged = true)
    }

    private suspend fun syncEmbyLocked(
        sourceInstanceId: String,
        limit: Int,
        bumpRevisionWhenUnchanged: Boolean,
        expectedRevision: Long? = null,
    ): EmbySyncResult {
        val source = requireSource(sourceInstanceId)
        require(source.type == RemoteSourceType.EMBY && source.enabled) { "Emby source is unavailable" }
        return runTrackedSync(source, initialPhase = str(R.string.remote_sync_phase_library, "Syncing library…")) { _ ->
            val beforeRevision = catalogRepository.sourceStatus(sourceInstanceId)?.catalogRevision
            val previousMediaIds = catalogRepository.mediaIdsForSource(sourceInstanceId)
            val result = EmbySourceSync(catalogRepository, credentialStore)
                .sync(sourceInstanceId, limit, bumpRevisionWhenUnchanged, expectedRevision)
            val afterRevision = catalogRepository.sourceStatus(sourceInstanceId)?.catalogRevision
            if (bumpRevisionWhenUnchanged || beforeRevision != afterRevision) {
                invalidateSourceLyrics(sourceInstanceId, previousMediaIds)
            }
            result to str(
                R.string.remote_sync_complete,
                "${source.displayName} sync complete (${result.trackCount} tracks)",
                source.displayName,
                result.trackCount,
            )
        }
    }

    suspend fun syncWebDav(
        sourceInstanceId: String,
        limit: Int = Int.MAX_VALUE,
    ): WebDavSyncResult = withSourceCatalogSyncLock(sourceInstanceId) {
        syncWebDavLocked(sourceInstanceId, limit, bumpRevisionWhenUnchanged = true)
    }

    private suspend fun syncWebDavLocked(
        sourceInstanceId: String,
        limit: Int,
        bumpRevisionWhenUnchanged: Boolean,
        expectedRevision: Long? = null,
    ): WebDavSyncResult {
        val source = requireWebDavSource(sourceInstanceId)
        require(source.enabled) { "Remote source is disabled" }
        return runTrackedSync(source, initialPhase = str(R.string.remote_sync_phase_scanning_dirs, "Scanning folders…")) { runId ->
            val beforeRevision = catalogRepository.sourceStatus(sourceInstanceId)?.catalogRevision
            val previousMediaIds = catalogRepository.mediaIdsForSource(sourceInstanceId)
            val result = WebDavSourceSync(
                catalogRepository = catalogRepository,
                credentialStore = credentialStore,
                metadataProbe = fileMetadataProbe,
            ).sync(sourceInstanceId, limit, bumpRevisionWhenUnchanged, expectedRevision) { progress ->
                updateTrackedSync(sourceInstanceId, runId) { current ->
                    when (progress) {
                        is WebDavSyncProgress.Discovering -> current.copy(
                            phase = str(
                                R.string.remote_sync_phase_scanning_progress,
                                "Scanning folders (${progress.visitedDirectories} visited, ${progress.discoveredTracks} tracks found)…",
                                progress.visitedDirectories,
                                progress.discoveredTracks,
                            ),
                            discoveredTracks = progress.discoveredTracks,
                        )
                        is WebDavSyncProgress.EntriesPublished -> current.copy(
                            entriesPublished = true,
                            discoveredTracks = progress.trackCount,
                            phase = if (progress.probeTotal > 0) {
                                str(
                                    R.string.remote_sync_phase_probing_start,
                                    "${progress.trackCount} tracks imported, fetching metadata (0/${progress.probeTotal})…",
                                    progress.trackCount,
                                    progress.probeTotal,
                                )
                            } else {
                                str(
                                    R.string.remote_sync_phase_imported,
                                    "${progress.trackCount} tracks imported…",
                                    progress.trackCount,
                                )
                            },
                        )
                        is WebDavSyncProgress.EnrichingMetadata -> current.copy(
                            entriesPublished = true,
                            discoveredTracks = progress.trackCount,
                            phase = str(
                                R.string.remote_sync_phase_probing_progress,
                                "${progress.trackCount} tracks imported, fetching metadata (${progress.probedCount}/${progress.probeTotal})…",
                                progress.trackCount,
                                progress.probedCount,
                                progress.probeTotal,
                            ),
                        )
                    }
                }
            }
            val afterRevision = catalogRepository.sourceStatus(sourceInstanceId)?.catalogRevision
            if (bumpRevisionWhenUnchanged || beforeRevision != afterRevision) {
                invalidateSourceLyrics(sourceInstanceId, previousMediaIds)
            }
            val incompleteMetadata = result.metadataFailedCount + result.metadataSkippedCount
            val message = when {
                incompleteMetadata > 0 && result.truncated ->
                    str(
                        R.string.remote_sync_complete_dir_limit_incomplete,
                        "${source.displayName} imported ${result.trackCount} tracks (folder limit reached, $incompleteMetadata missing metadata; point URL to a specific music subfolder)",
                        source.displayName,
                        result.trackCount,
                        incompleteMetadata,
                    )
                incompleteMetadata > 0 ->
                    str(
                        R.string.remote_sync_complete_incomplete,
                        "${source.displayName} imported ${result.trackCount} tracks ($incompleteMetadata missing metadata; sync again later)",
                        source.displayName,
                        result.trackCount,
                        incompleteMetadata,
                    )
                result.truncated ->
                    str(
                        R.string.remote_sync_complete_dir_limit,
                        "${source.displayName} synced ${result.trackCount} tracks (scan limit reached; point URL to a specific music subfolder)",
                        source.displayName,
                        result.trackCount,
                    )
                else ->
                    str(
                        R.string.remote_sync_complete,
                        "${source.displayName} sync complete (${result.trackCount} tracks)",
                        source.displayName,
                        result.trackCount,
                    )
            }
            result to message
        }
    }

    suspend fun syncSmb(
        sourceInstanceId: String,
        limit: Int = Int.MAX_VALUE,
    ): SmbSyncResult = withSourceCatalogSyncLock(sourceInstanceId) {
        val source = requireSmbSource(sourceInstanceId)
        require(source.enabled) { "Remote source is disabled" }
        val previousMediaIds = catalogRepository.mediaIdsForSource(sourceInstanceId)
        val result = SmbSourceSync(
            catalogRepository = catalogRepository,
            credentialStore = credentialStore,
            metadataProbe = fileMetadataProbe,
        ).sync(sourceInstanceId, limit)
        invalidateSourceLyrics(sourceInstanceId, previousMediaIds)
        result
    }

    private suspend fun isSyncActive(sourceInstanceId: String): Boolean = syncStateMutex.withLock {
        val existing = activeSyncRuns[sourceInstanceId] ?: return@withLock false
        existing.job?.isActive != false
    }

    private suspend fun <T> runTrackedSync(
        source: RemoteSourceInstance,
        initialPhase: String,
        block: suspend (runId: Long) -> Pair<T, String>,
    ): T {
        val parentJob = currentCoroutineContext()[Job]
        val runJob = SupervisorJob(parentJob)
        lateinit var trackedRun: ActiveSyncRun
        val runId = syncStateMutex.withLock {
            val nextId = ++syncRunSequence
            trackedRun = ActiveSyncRun(nextId, runJob)
            activeSyncRuns[source.id] = trackedRun
            mutableSyncStatuses.value = mutableSyncStatuses.value + (
                source.id to RemoteSourceSyncStatus(
                    sourceInstanceId = source.id,
                    displayName = source.displayName,
                    active = true,
                    phase = initialPhase,
                )
            )
            nextId
        }
        return try {
            val (result, completionMessage) = withContext(runJob) { block(runId) }
            withContext(NonCancellable) {
                syncStateMutex.withLock {
                    if (activeSyncRuns[source.id]?.runId == runId) {
                        activeSyncRuns.remove(source.id)
                        val prev = mutableSyncStatuses.value[source.id]
                        mutableSyncStatuses.value = mutableSyncStatuses.value + (
                            source.id to RemoteSourceSyncStatus(
                                sourceInstanceId = source.id,
                                displayName = source.displayName,
                                active = false,
                                entriesPublished = prev?.entriesPublished ?: true,
                                phase = "",
                                discoveredTracks = prev?.discoveredTracks ?: 0,
                                lastMessage = completionMessage,
                                isError = false,
                            )
                        )
                    }
                }
            }
            result
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                syncStateMutex.withLock {
                    if (activeSyncRuns[source.id]?.runId == runId) {
                        activeSyncRuns.remove(source.id)
                        val prev = mutableSyncStatuses.value[source.id]
                        val message = if (failure is CancellationException) {
                            if (prev?.entriesPublished == true) {
                                str(
                                    R.string.remote_sync_stopped_partial,
                                    "Sync stopped. ${prev.discoveredTracks} imported tracks kept; sync again later to finish metadata.",
                                    prev.discoveredTracks,
                                )
                            } else {
                                str(R.string.remote_sync_stopped, "Sync stopped")
                            }
                        } else {
                            val detail = failure.message?.takeIf(String::isNotBlank) ?: failure.javaClass.simpleName
                            if (prev?.entriesPublished == true) {
                                str(
                                    R.string.remote_sync_interrupted,
                                    "${prev.discoveredTracks} tracks imported, metadata fetch interrupted: $detail",
                                    prev.discoveredTracks,
                                    detail,
                                )
                            } else {
                                str(R.string.remote_sync_failed, "Sync failed: $detail", detail)
                            }
                        }
                        mutableSyncStatuses.value = mutableSyncStatuses.value + (
                            source.id to RemoteSourceSyncStatus(
                                sourceInstanceId = source.id,
                                displayName = source.displayName,
                                active = false,
                                entriesPublished = prev?.entriesPublished ?: false,
                                phase = "",
                                discoveredTracks = prev?.discoveredTracks ?: 0,
                                lastMessage = message,
                                isError = failure !is CancellationException,
                            )
                        )
                    }
                }
            }
            if (failure is CancellationException && trackedRun.cancelledBySource && parentJob?.isActive != false) {
                throw SourceSyncCancelledException(failure)
            }
            throw failure
        } finally {
            runJob.complete()
        }
    }

    private suspend fun updateTrackedSync(
        sourceInstanceId: String,
        runId: Long,
        transform: (RemoteSourceSyncStatus) -> RemoteSourceSyncStatus,
    ) {
        syncStateMutex.withLock {
            if (activeSyncRuns[sourceInstanceId]?.runId != runId) return
            val current = mutableSyncStatuses.value[sourceInstanceId] ?: return
            mutableSyncStatuses.value = mutableSyncStatuses.value + (sourceInstanceId to transform(current))
        }
    }

    private suspend fun <T> withSourceCatalogSyncLock(
        sourceInstanceId: String,
        block: suspend () -> T,
    ): T {
        val lock = sourceSyncLockGuard.withLock {
            sourceSyncLocks.getOrPut(sourceInstanceId) { Mutex() }
        }
        return lock.withLock { block() }
    }

    private suspend fun forgetSourceCatalogSyncLock(sourceInstanceId: String) {
        sourceSyncLockGuard.withLock {
            sourceSyncLocks.remove(sourceInstanceId)
        }
    }

    private suspend fun requireSnapshot(id: String) =
        requireNotNull(catalogRepository.sourceSnapshot(id)) { "Unknown remote source" }

    private suspend fun rotateUsernamePasswordCredentials(
        expected: RemoteSourceSnapshot,
        username: String,
        password: String,
    ): RemoteSourceInstance {
        val smb = expected.instance.type == RemoteSourceType.SMB
        val material = if (smb && username.isBlank()) RemoteCredentialMaterial.Anonymous
        else RemoteCredentialMaterial.UsernamePassword(
            normalizeUsername(username), if (smb) password else normalizePassword(password),
        )
        return rotateCredential(expected, material)
    }

    private suspend fun rotateCredential(
        expected: RemoteSourceSnapshot,
        material: RemoteCredentialMaterial,
    ): RemoteSourceInstance {
        val current = expected.instance
        val ref = credentialRefProvider(current.id).trim()
        require(ref.isNotBlank() && ref != current.credentialRef)
        val updated = current.copy(credentialRef = ref)
        cancelSync(current.id, message = null)
        commitCredential(updated, material, expected)
        if (updated.enabled && updated.type != RemoteSourceType.SMB) automaticSyncRequest()
        return updated
    }

    private val credentialWrites = Mutex()

    private suspend fun commitCredential(
        next: RemoteSourceInstance,
        material: RemoteCredentialMaterial,
        expected: RemoteSourceSnapshot? = null,
    ) = credentialWrites.withLock {
        val ref = next.credentialRef
        check(credentialStore.resolve(ref) == null && catalogRepository.sources().none { it.credentialRef == ref })
        var committed = false
        try {
            credentialStore.put(ref, material)
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                catalogRepository.commitSource(expected, next)
                committed = true
                if (expected != null) {
                    try {
                        invalidateSourceLyrics(next.id)
                    } finally {
                        credentialStore.delete(expected.instance.credentialRef)
                    }
                }
            }
        } catch (failure: Throwable) {
            if (!committed) withContext(NonCancellable) {
                runCatching { credentialStore.delete(ref) }.onFailure { failure.addSuppressed(it) }
            }
            throw failure
        }
    }

    private suspend fun invalidateSourceLyrics(
        sourceInstanceId: String,
        additionalMediaIds: Collection<String> = emptyList(),
    ) {
        val mediaIds = additionalMediaIds.toMutableSet()
        mediaIds.addAll(catalogRepository.mediaIdsForSource(sourceInstanceId))
        SharedLyricsMemoryCache.invalidateSongs(mediaIds)
    }

    private suspend fun requireSource(sourceInstanceId: String): RemoteSourceInstance =
        catalogRepository.source(sourceInstanceId)
            ?: throw IllegalArgumentException("Unknown remote source id=$sourceInstanceId")

    private suspend fun requireNavidromeSource(sourceInstanceId: String): RemoteSourceInstance =
        requireSource(sourceInstanceId).also { source ->
            require(source.type == RemoteSourceType.NAVIDROME) {
                "Source $sourceInstanceId is not Navidrome"
            }
        }

    private suspend fun requireWebDavSource(sourceInstanceId: String): RemoteSourceInstance =
        requireSource(sourceInstanceId).also { source ->
            require(source.type == RemoteSourceType.WEBDAV) {
                "Source $sourceInstanceId is not WebDAV"
            }
        }
    private suspend fun requireSmbSource(sourceInstanceId: String): RemoteSourceInstance =
        requireSource(sourceInstanceId).also { source ->
            require(source.type == RemoteSourceType.SMB) {
                "Source $sourceInstanceId is not SMB"
            }
        }
    companion object {
        internal fun normalizeEndpoint(type: RemoteSourceType, raw: String): String = when (type) {
            RemoteSourceType.NAVIDROME,
            RemoteSourceType.EMBY,
            RemoteSourceType.WEBDAV,
            -> normalizeHttpEndpoint(raw)
            RemoteSourceType.SMB -> SmbPathCodec.normalizeSourceEndpoint(raw)
        }

        internal fun normalizeHttpEndpoint(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            require(trimmed.isNotBlank()) { "Server address must not be blank" }
            val uri = runCatching { URI(trimmed) }
                .getOrElse { throw IllegalArgumentException("Invalid server address", it) }
            require(uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) {
                "Server address must start with http:// or https://"
            }
            require(!uri.host.isNullOrBlank()) { "Server address must include a host" }
            require(uri.userInfo == null) { "Server address must not contain username/password" }
            require(uri.rawQuery == null && uri.rawFragment == null) {
                "Server address must not contain query or fragment"
            }
            return trimmed
        }

        private fun normalizeDisplayName(value: String): String =
            value.trim().also { require(it.isNotBlank()) { "Display name must not be blank" } }

        private fun normalizeUsername(value: String): String =
            value.trim().also { require(it.isNotBlank()) { "Username must not be blank" } }

        private fun normalizePassword(value: String): String =
            value.also { require(it.isNotBlank()) { "Password must not be blank" } }
    }
}
