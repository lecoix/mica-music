package com.mica.music.data.remote.webdav

import com.mica.music.data.remote.RemoteCatalogRepository
import com.mica.music.data.remote.RemoteCredentialMaterial
import com.mica.music.data.remote.RemoteEmbeddedArtworkIdCodec
import com.mica.music.data.remote.RemoteFileArtworkIdCodec
import com.mica.music.data.remote.RemoteLyricsSidecarCandidate
import com.mica.music.data.remote.RemoteLyricsSidecarIndex
import com.mica.music.data.remote.REMOTE_METADATA_PROBE_REVISION
import com.mica.music.data.remote.RemoteOperationSnapshot
import com.mica.music.data.remote.RemoteSidecarArtworkCandidate
import com.mica.music.data.remote.RemoteSidecarArtworkIndex
import com.mica.music.data.remote.RemoteSourceOwner
import com.mica.music.data.remote.RemoteSourceType
import com.mica.music.data.remote.RemoteTrackMetadataProbe
import com.mica.music.data.remote.RemoteTrackRef
import com.mica.music.data.remote.RemoteTrackSummary
import com.mica.music.data.remote.SecureRemoteCredentialStore
import com.mica.music.data.remote.canUseRemoteFolderArtwork
import com.mica.music.data.remote.isRemoteLyricsSidecarFile
import com.mica.music.data.remote.isRemoteSidecarArtworkFile
import com.mica.music.data.remote.remoteArtworkRevisionKey
import com.mica.music.data.remote.remoteTrackLyricsRevision
import com.mica.music.data.remote.selectRemoteFolderSidecarArtwork
import com.mica.music.util.DiagnosticLog
import com.thegrizzlylabs.sardineandroid.DavResource
import com.thegrizzlylabs.sardineandroid.impl.SardineException
import com.thegrizzlylabs.sardineandroid.impl.handler.ResourcesResponseHandler
import java.io.IOException
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal data class WebDavSyncResult(
    val sourceInstanceId: String,
    val configRevision: Long,
    val trackCount: Int,
    val metadataProbedCount: Int = 0,
    val metadataReusedCount: Int = 0,
    val metadataFailedCount: Int = 0,
    val metadataSkippedCount: Int = 0,
    val truncated: Boolean = false,
)

internal sealed interface WebDavSyncProgress {
    data class Discovering(
        val visitedDirectories: Int,
        val discoveredTracks: Int,
    ) : WebDavSyncProgress

    data class EntriesPublished(
        val trackCount: Int,
        val probeTotal: Int,
    ) : WebDavSyncProgress

    data class EnrichingMetadata(
        val trackCount: Int,
        val probedCount: Int,
        val probeTotal: Int,
    ) : WebDavSyncProgress
}

internal enum class WebDavFailureKind {
    AUTH,
    DIRECTORY_BUDGET_EXCEEDED,
    HTTP,
    PROTOCOL,
    RATE_LIMITED,
    STALE_OPERATION,
}

internal class WebDavException(
    val kind: WebDavFailureKind,
    message: String,
    cause: Throwable? = null,
    val httpStatusCode: Int? = null,
    val retryAfterMs: Long? = null,
    val directoryLimit: Int? = null,
) : IOException(message, cause)

/**
 * Source-owned WebDAV listing adapter.
 *
 * Sardine's [ResourcesResponseHandler] owns DAV XML/resource parsing while Mica owns HTTP
 * lifecycle (closing every response), authentication lifetime, redirect policy, same-origin/root
 * containment and the compatibility retry for servers that reject the XML-body PROPFIND.
 */
internal class WebDavCatalogAdapter(
    private val client: OkHttpClient,
) {
    fun list(url: String, depth: Int): List<DavResource> {
        require(depth == 0 || depth == 1) { "WebDAV catalog depth must be 0 or 1" }
        return try {
            executePropfind(url, depth, ALLPROP_XML_BODY)
        } catch (failure: SardineException) {
            if (failure.statusCode != 400) throw classify(failure)
            executeEmptyBodyPropfind(url, depth)
        } catch (failure: IOException) {
            throw WebDavException(WebDavFailureKind.HTTP, "WebDAV listing failed", failure)
        }
    }

    private fun executePropfind(url: String, depth: Int, body: ByteArray): List<DavResource> {
        val request = Request.Builder()
            .url(url)
            .header("Depth", depth.toString())
            .header("Accept", "application/xml, text/xml, */*")
            .method("PROPFIND", body.toRequestBody(PROPFIND_MEDIA_TYPE))
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 429 || response.code == 503) {
                throw WebDavException(
                    kind = WebDavFailureKind.RATE_LIMITED,
                    message = "WebDAV server rate-limited PROPFIND with HTTP ${response.code}",
                    httpStatusCode = response.code,
                    retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                )
            }
            return ResourcesResponseHandler().handleResponse(response)
        }
    }

    private fun executeEmptyBodyPropfind(url: String, depth: Int): List<DavResource> {
        return try {
            executePropfind(url, depth, EMPTY_BODY)
        } catch (failure: WebDavException) {
            throw failure
        } catch (failure: SardineException) {
            throw classify(failure)
        } catch (failure: IOException) {
            throw WebDavException(WebDavFailureKind.HTTP, "WebDAV empty-body PROPFIND failed", failure)
        }
    }

    private fun classify(failure: SardineException): WebDavException = WebDavException(
        kind = when (failure.statusCode) {
            401, 403 -> WebDavFailureKind.AUTH
            429, 503 -> WebDavFailureKind.RATE_LIMITED
            else -> WebDavFailureKind.HTTP
        },
        message = "WebDAV server rejected PROPFIND with HTTP ${failure.statusCode}",
        cause = failure,
        httpStatusCode = failure.statusCode,
    )

    private fun parseRetryAfterMs(header: String?): Long? {
        val seconds = header?.trim()?.toLongOrNull() ?: return null
        return seconds.coerceIn(0L, MAX_RETRY_AFTER_SECONDS) * 1000L
    }

    companion object {
        private val PROPFIND_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()
        private val ALLPROP_XML_BODY =
            """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:allprop/></D:propfind>"""
                .toByteArray(Charsets.UTF_8)
        private val EMPTY_BODY = ByteArray(0)
        private const val MAX_RETRY_AFTER_SECONDS = 10L
    }
}

/**
 * Full source-scoped WebDAV catalog refresh with one coherent operation/credential snapshot.
 *
 * Sync runs in two stages so cloud WebDAV sources (such as high-latency/rate-limited drives) do
 * not stay empty until every song finishes remote TagLib probing:
 * 1. Directory discovery (`PROPFIND Depth: 1`) publishes playable filename entries immediately.
 * 2. Bounded-concurrency metadata enrichment probes uncached tracks and publishes checkpoints
 *    through [RemoteCatalogRepository.publishCatalogIfCurrent], re-checking token currency at
 *    every side-effect boundary.
 */
internal class WebDavSourceSync internal constructor(
    private val catalogRepository: RemoteCatalogRepository,
    private val credentialStore: SecureRemoteCredentialStore,
    private val metadataProbe: RemoteTrackMetadataProbe? = null,
    private val probeCheckpointBatchSize: Int = DEFAULT_PROBE_CHECKPOINT_BATCH_SIZE,
    private val metadataConcurrency: Int = WEBDAV_METADATA_IO_CONCURRENCY,
    private val maxVisitedDirectories: Int = DEFAULT_MAX_VISITED_DIRECTORIES,
    private val maxTracks: Int = DEFAULT_MAX_TRACKS,
    private val maxConsecutiveProbeFailures: Int = DEFAULT_MAX_CONSECUTIVE_PROBE_FAILURES,
    private val rateLimitRetryDelayMs: Long = DEFAULT_RATE_LIMIT_RETRY_DELAY_MS,
) {
    suspend fun testConnection(sourceInstanceId: String) {
        val session = beginSession(sourceInstanceId)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) session.client.dispatcher.cancelAll()
        }
        try {
            listResources(session, session.root.toString(), depth = 0)
            ensureCurrent(session)
        } finally {
            cancelHandle?.dispose()
            session.client.dispatcher.cancelAll()
        }
    }

    suspend fun sync(
        sourceInstanceId: String,
        limit: Int = Int.MAX_VALUE,
        onProgress: (suspend (WebDavSyncProgress) -> Unit)? = null,
    ): WebDavSyncResult = sync(
        sourceInstanceId = sourceInstanceId,
        limit = limit,
        bumpRevisionWhenUnchanged = true,
        onProgress = onProgress,
    )

    suspend fun sync(
        sourceInstanceId: String,
        limit: Int,
        bumpRevisionWhenUnchanged: Boolean,
        expectedRevision: Long? = null,
        onProgress: (suspend (WebDavSyncProgress) -> Unit)? = null,
    ): WebDavSyncResult {
        require(limit >= 0) { "limit must not be negative" }
        val session = beginSession(sourceInstanceId, advanceCatalogRefresh = true)
        check(expectedRevision == null || session.operation.token.configRevision == expectedRevision) {
            "Remote source changed before automatic sync"
        }
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) session.client.dispatcher.cancelAll()
        }
        try {
            val reusableCatalog = catalogRepository.reusableCatalogIfCurrent(session.operation.token).orEmpty()
            ensureCurrent(session)
            if (limit == 0) {
                val published = catalogRepository.publishCatalogIfCurrent(
                    token = session.operation.token,
                    tracks = emptyList(),
                    bumpRevisionWhenUnchanged = bumpRevisionWhenUnchanged,
                )
                if (!published) {
                    throw WebDavException(
                        WebDavFailureKind.STALE_OPERATION,
                        "WebDAV catalog became stale before storage publication",
                    )
                }
                return WebDavSyncResult(
                    sourceInstanceId = sourceInstanceId,
                    configRevision = session.operation.source.configRevision,
                    trackCount = 0,
                )
            }

            val discovery = discover(
                session = session,
                limit = minOf(limit, maxTracks),
                reusableCatalog = reusableCatalog,
                onProgress = onProgress,
            )
            currentCoroutineContext().ensureActive()
            ensureCurrent(session)

            val initialSnapshot = applyDirectoryFolderArtwork(discovery.tracks, discovery.directoryGroups)
            val publishedInitial = catalogRepository.publishCatalogIfCurrent(
                token = session.operation.token,
                tracks = initialSnapshot,
                bumpRevisionWhenUnchanged = bumpRevisionWhenUnchanged,
            )
            if (!publishedInitial) {
                throw WebDavException(
                    WebDavFailureKind.STALE_OPERATION,
                    "WebDAV catalog became stale before storage publication",
                )
            }
            onProgress?.invoke(
                WebDavSyncProgress.EntriesPublished(
                    trackCount = initialSnapshot.size,
                    probeTotal = discovery.probeCandidates.size,
                ),
            )

            if (metadataProbe == null || discovery.probeCandidates.isEmpty()) {
                return WebDavSyncResult(
                    sourceInstanceId = sourceInstanceId,
                    configRevision = session.operation.source.configRevision,
                    trackCount = initialSnapshot.size,
                    metadataProbedCount = 0,
                    metadataReusedCount = discovery.metadataReusedCount,
                    truncated = discovery.truncated,
                )
            }

            val enrichment = enrichMetadataStage(
                session = session,
                initialTracks = initialSnapshot,
                directoryGroups = discovery.directoryGroups,
                candidates = discovery.probeCandidates,
                bumpRevisionWhenUnchanged = bumpRevisionWhenUnchanged,
                onProgress = onProgress,
            )
            return WebDavSyncResult(
                sourceInstanceId = sourceInstanceId,
                configRevision = session.operation.source.configRevision,
                trackCount = enrichment.trackCount,
                metadataProbedCount = enrichment.probedCount,
                metadataReusedCount = discovery.metadataReusedCount,
                metadataFailedCount = enrichment.failedCount,
                metadataSkippedCount = enrichment.skippedCount,
                truncated = discovery.truncated,
            )
        } finally {
            cancelHandle?.dispose()
            session.client.dispatcher.cancelAll()
        }
    }

    private suspend fun beginSession(
        sourceInstanceId: String,
        advanceCatalogRefresh: Boolean = false,
    ): Session {
        val owner = catalogRepository.sourceOwner(sourceInstanceId)
            ?: throw WebDavException(WebDavFailureKind.PROTOCOL, "Unknown WebDAV source")
        val operation = if (advanceCatalogRefresh) {
            owner.beginCatalogRefreshSnapshot()
        } else {
            owner.beginOperationSnapshot()
        }
        val source = operation.source.instance
        if (source.type != RemoteSourceType.WEBDAV) {
            throw WebDavException(WebDavFailureKind.PROTOCOL, "Remote source is not WebDAV")
        }
        if (!source.enabled) {
            throw WebDavException(WebDavFailureKind.PROTOCOL, "WebDAV source is disabled")
        }
        val credential = credentialStore.resolve(source.credentialRef)
            ?: throw WebDavException(WebDavFailureKind.AUTH, "WebDAV credential is unavailable")
        if (!owner.isCurrent(operation.token)) {
            throw WebDavException(WebDavFailureKind.STALE_OPERATION, "WebDAV source changed before listing")
        }
        val clientBuilder = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        when (val material = credential.material) {
            RemoteCredentialMaterial.Anonymous -> Unit
            is RemoteCredentialMaterial.UsernamePassword -> {
                val authenticator = WebDavHttpAuthenticator(
                    origin = WebDavPathCodec.origin(source.endpoint),
                    username = material.username,
                    password = material.password,
                )
                clientBuilder
                    .addInterceptor(authenticator.sessionCacheInterceptor())
                    .authenticator(authenticator)
            }
            is RemoteCredentialMaterial.BearerToken -> throw WebDavException(
                WebDavFailureKind.AUTH,
                "Bearer credentials are not supported for WebDAV",
            )
        }
        val client = clientBuilder
            .addNetworkInterceptor(WebDavStrictRangeInterceptor())
            .build()
        return Session(
            owner = owner,
            operation = operation,
            root = WebDavPathCodec.sourceRoot(source.endpoint),
            client = client,
            adapter = WebDavCatalogAdapter(client),
        )
    }

    private suspend fun discover(
        session: Session,
        limit: Int,
        reusableCatalog: Map<String, RemoteTrackSummary>,
        onProgress: (suspend (WebDavSyncProgress) -> Unit)?,
    ): DiscoveryResult {
        val source = session.operation.source.instance
        val pending = ArrayDeque<String>()
        pending.addLast(session.root.toString())
        val visitedDirectories = linkedSetOf<String>()
        val tracks = ArrayList<RemoteTrackSummary>()
        val probeCandidates = ArrayList<ProbeCandidate>()
        val directoryGroups = ArrayList<DirectoryGroup>()
        var metadataReusedCount = 0
        var truncated = false

        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            ensureCurrent(session)
            val directoryUrl = pending.removeFirst()
            val directoryId = WebDavPathCodec.opaqueResourceId(source.endpoint, directoryUrl)
                ?: throw WebDavException(WebDavFailureKind.PROTOCOL, "WebDAV directory escaped configured root")
            if (directoryId in visitedDirectories) continue
            if (visitedDirectories.size >= maxVisitedDirectories) {
                if (tracks.size >= limit) {
                    truncated = true
                    DiagnosticLog.event(
                        "RemoteMusic",
                        "webdav-discover truncated after limit=$limit at maxVisitedDirectories=$maxVisitedDirectories",
                    )
                    break
                }
                DiagnosticLog.event(
                    "RemoteMusic",
                    "webdav-discover aborted at maxVisitedDirectories=$maxVisitedDirectories tracks=${tracks.size} pending=${pending.size + 1}",
                )
                throw WebDavException(
                    kind = WebDavFailureKind.DIRECTORY_BUDGET_EXCEEDED,
                    directoryLimit = maxVisitedDirectories,
                    message = "WebDAV folder limit exceeded ($maxVisitedDirectories). Point the URL to a specific music subfolder.",
                )
            }
            visitedDirectories.add(directoryId)

            val resources = listResourcesWithRateLimitRetry(session, directoryUrl, depth = 1)
            currentCoroutineContext().ensureActive()
            ensureCurrent(session)
            val resolvedResources = resources.mapNotNull { resource ->
                val href = resource.href?.toString() ?: return@mapNotNull null
                val resolvedUrl = WebDavPathCodec.resolveResourceUrl(
                    endpoint = source.endpoint,
                    baseUrl = directoryUrl,
                    href = href,
                ) ?: return@mapNotNull null
                val resourceId = WebDavPathCodec.opaqueResourceId(source.endpoint, resolvedUrl.toString())
                    ?: return@mapNotNull null
                if (resourceId == directoryId) return@mapNotNull null
                ResolvedResource(resource, resolvedUrl, resourceId)
            }
            val audioResources = resolvedResources.filter { resolved ->
                !resolved.resource.isDirectory && isAudioResource(resolved.resource, resolved.resourceId)
            }
            if (tracks.size >= limit) {
                if (audioResources.isNotEmpty()) {
                    truncated = true
                    break
                }
                resolvedResources
                    .filter { it.resource.isDirectory }
                    .forEach { resolved ->
                        if (resolved.resourceId !in visitedDirectories) {
                            pending.addLast(WebDavPathCodec.asCollectionUrl(resolved.url).toString())
                        }
                    }
                onProgress?.invoke(
                    WebDavSyncProgress.Discovering(
                        visitedDirectories = visitedDirectories.size,
                        discoveredTracks = tracks.size,
                    ),
                )
                continue
            }
            resolvedResources
                .filter { it.resource.isDirectory }
                .forEach { resolved ->
                    if (resolved.resourceId !in visitedDirectories) {
                        pending.addLast(WebDavPathCodec.asCollectionUrl(resolved.url).toString())
                    }
                }
            val artworkCandidates = resolvedResources.mapNotNull { resolved ->
                if (resolved.resource.isDirectory) return@mapNotNull null
                val fileName = resourceFileName(resolved.resource, resolved.resourceId)
                if (!isRemoteSidecarArtworkFile(fileName)) return@mapNotNull null
                val sizeBytes = (resolved.resource.contentLength ?: 0L).coerceAtLeast(0L)
                RemoteSidecarArtworkCandidate(
                    fileName = fileName,
                    resourceId = resolved.resourceId,
                    contentRevision = remoteArtworkRevisionKey(resolved.resource.contentRevision(), sizeBytes),
                    sizeBytes = sizeBytes,
                )
            }
            val lyricsCandidates = resolvedResources.mapNotNull { resolved ->
                if (resolved.resource.isDirectory) return@mapNotNull null
                val fileName = resourceFileName(resolved.resource, resolved.resourceId)
                if (!isRemoteLyricsSidecarFile(fileName)) return@mapNotNull null
                RemoteLyricsSidecarCandidate(
                    fileName = fileName,
                    resourceId = resolved.resourceId,
                    contentRevision = resolved.resource.contentRevision(),
                    sizeBytes = (resolved.resource.contentLength ?: 0L).coerceAtLeast(0L),
                )
            }
            val artworkIndex = RemoteSidecarArtworkIndex.from(artworkCandidates)
            val lyricsIndex = RemoteLyricsSidecarIndex.from(lyricsCandidates)
            val folderArtwork = selectRemoteFolderSidecarArtwork(artworkCandidates)
            val directoryComplete = tracks.size + audioResources.size <= limit
            val directoryStart = tracks.size

            for (resolved in audioResources) {
                if (tracks.size >= limit) {
                    truncated = true
                    break
                }
                val resource = resolved.resource
                val resourceId = resolved.resourceId
                val fileName = resourceFileName(resource, resourceId)
                val artwork = artworkIndex.selectForTrack(fileName)
                val summary = resource.toTrackSummary(source.id, resourceId)
                val base = summary.copy(
                    artworkOpaqueId = artwork?.let { candidate ->
                        RemoteFileArtworkIdCodec.encode(candidate.resourceId, candidate.contentRevision)
                    }.orEmpty(),
                    lyricsRevision = remoteTrackLyricsRevision(
                        fileName = fileName,
                        resourceId = resourceId,
                        contentRevision = summary.contentRevision,
                        sizeBytes = summary.sizeBytes,
                        index = lyricsIndex,
                    ),
                )
                val reusable = reusableCatalog[resourceId]
                val trackIndex = tracks.size
                if (canReuseMetadata(base, reusable)) {
                    tracks += reuseMetadata(base, checkNotNull(reusable))
                    metadataReusedCount++
                } else {
                    tracks += base
                    if (metadataProbe != null && base.sizeBytes > 0L) {
                        probeCandidates += ProbeCandidate(trackIndex, resolved.url, base)
                    }
                }
            }
            if (directoryComplete && folderArtwork != null && tracks.size > directoryStart) {
                directoryGroups += DirectoryGroup(
                    startIndex = directoryStart,
                    endExclusive = tracks.size,
                    folderArtwork = folderArtwork,
                )
            }
            onProgress?.invoke(
                WebDavSyncProgress.Discovering(
                    visitedDirectories = visitedDirectories.size,
                    discoveredTracks = tracks.size,
                ),
            )
            if (truncated) break
        }

        return DiscoveryResult(
            tracks = tracks,
            probeCandidates = probeCandidates,
            directoryGroups = directoryGroups,
            metadataReusedCount = metadataReusedCount,
            truncated = truncated,
        )
    }

    private suspend fun enrichMetadataStage(
        session: Session,
        initialTracks: List<RemoteTrackSummary>,
        directoryGroups: List<DirectoryGroup>,
        candidates: List<ProbeCandidate>,
        bumpRevisionWhenUnchanged: Boolean,
        onProgress: (suspend (WebDavSyncProgress) -> Unit)?,
    ): EnrichmentResult {
        val trackSlots = AtomicReferenceArray<RemoteTrackSummary>(initialTracks.size)
        initialTracks.forEachIndexed { index, track -> trackSlots.set(index, track) }

        val cursor = AtomicInteger(0)
        val attemptedCount = AtomicInteger(0)
        val failedCount = AtomicInteger(0)
        val consecutiveFailures = AtomicInteger(0)
        val completedSinceCheckpoint = AtomicInteger(0)
        val updatedSincePublish = AtomicBoolean(false)
        val probeAborted = AtomicBoolean(false)
        val checkpointMutex = Mutex()
        var lastPublishedTracks = initialTracks
        val workerCount = minOf(metadataConcurrency.coerceAtLeast(1), candidates.size)

        suspend fun publishDeltaLocked(staleMessage: String) {
            val snapshot = snapshotTracks(trackSlots, directoryGroups)
            val delta = ArrayList<IndexedValue<RemoteTrackSummary>>()
            for (index in snapshot.indices) {
                val nextTrack = snapshot[index]
                if (nextTrack != lastPublishedTracks[index]) {
                    delta += IndexedValue(index, nextTrack)
                }
            }
            if (delta.isEmpty()) return
            val published = catalogRepository.publishCatalogEnrichmentIfCurrent(
                token = session.operation.token,
                expectedTrackCount = initialTracks.size,
                updatedTracks = delta,
                bumpRevisionWhenUnchanged = bumpRevisionWhenUnchanged,
            )
            if (!published) {
                throw WebDavException(
                    WebDavFailureKind.STALE_OPERATION,
                    staleMessage,
                )
            }
            lastPublishedTracks = snapshot
        }

        coroutineScope {
            List(workerCount) {
                async(Dispatchers.IO) {
                    while (!probeAborted.get()) {
                        currentCoroutineContext().ensureActive()
                        ensureCurrent(session)
                        val next = cursor.getAndIncrement()
                        if (next >= candidates.size) break
                        val candidate = candidates[next]
                        val outcome = probeTrackWithRetry(session, candidate.url, candidate.base)
                        currentCoroutineContext().ensureActive()
                        ensureCurrent(session)

                        val done = attemptedCount.incrementAndGet()
                        when (outcome) {
                            is ProbeOutcome.Enriched -> {
                                consecutiveFailures.set(0)
                                trackSlots.set(candidate.trackIndex, outcome.track)
                                updatedSincePublish.set(true)
                            }
                            is ProbeOutcome.NoTags -> {
                                consecutiveFailures.set(0)
                            }
                            is ProbeOutcome.Failed -> {
                                failedCount.incrementAndGet()
                                val streak = consecutiveFailures.incrementAndGet()
                                if (outcome.fatalAuth || streak >= maxConsecutiveProbeFailures) {
                                    if (probeAborted.compareAndSet(false, true)) {
                                        DiagnosticLog.event(
                                            "RemoteMetadata",
                                            "webdav-probe circuit-breaker tripped after streak=$streak fatalAuth=${outcome.fatalAuth}",
                                        )
                                    }
                                }
                            }
                        }

                        val sinceCheckpoint = completedSinceCheckpoint.incrementAndGet()
                        if (
                            probeCheckpointBatchSize > 0 &&
                            sinceCheckpoint >= probeCheckpointBatchSize &&
                            done < candidates.size
                        ) {
                            checkpointMutex.withLock {
                                if (completedSinceCheckpoint.get() >= probeCheckpointBatchSize) {
                                    completedSinceCheckpoint.set(0)
                                    currentCoroutineContext().ensureActive()
                                    ensureCurrent(session)
                                    if (updatedSincePublish.compareAndSet(true, false)) {
                                        publishDeltaLocked("WebDAV catalog became stale during metadata checkpoint")
                                    }
                                    onProgress?.invoke(
                                        WebDavSyncProgress.EnrichingMetadata(
                                            trackCount = initialTracks.size,
                                            probedCount = attemptedCount.get(),
                                            probeTotal = candidates.size,
                                        ),
                                    )
                                }
                            }
                        } else if (done < candidates.size && (candidates.size <= 32 || done % 4 == 0)) {
                            onProgress?.invoke(
                                WebDavSyncProgress.EnrichingMetadata(
                                    trackCount = initialTracks.size,
                                    probedCount = done,
                                    probeTotal = candidates.size,
                                ),
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        currentCoroutineContext().ensureActive()
        ensureCurrent(session)
        checkpointMutex.withLock {
            publishDeltaLocked("WebDAV catalog became stale before final metadata publication")
        }
        val probed = attemptedCount.get()
        onProgress?.invoke(
            WebDavSyncProgress.EnrichingMetadata(
                trackCount = initialTracks.size,
                probedCount = probed,
                probeTotal = candidates.size,
            ),
        )
        return EnrichmentResult(
            trackCount = initialTracks.size,
            probedCount = probed,
            failedCount = failedCount.get(),
            skippedCount = (candidates.size - probed).coerceAtLeast(0),
        )
    }

    private suspend fun probeTrackWithRetry(
        session: Session,
        resolvedUrl: HttpUrl,
        base: RemoteTrackSummary,
    ): ProbeOutcome {
        val first = probeTrackOnce(session, resolvedUrl, base)
        if (first !is ProbeOutcome.Failed || !first.rateLimited) return first
        val waitMs = (first.retryAfterMs ?: rateLimitRetryDelayMs).coerceIn(0L, MAX_RATE_LIMIT_WAIT_MS)
        if (waitMs > 0L) delay(waitMs)
        currentCoroutineContext().ensureActive()
        ensureCurrent(session)
        return probeTrackOnce(session, resolvedUrl, base)
    }

    private suspend fun probeTrackOnce(
        session: Session,
        resolvedUrl: HttpUrl,
        base: RemoteTrackSummary,
    ): ProbeOutcome {
        val probe = metadataProbe ?: return ProbeOutcome.NoTags
        if (base.sizeBytes <= 0L) return ProbeOutcome.NoTags
        currentCoroutineContext().ensureActive()
        ensureCurrent(session)
        val attempt = withContext(Dispatchers.IO) {
            runCatching {
                WebDavSeekableByteSource(
                    client = session.client,
                    url = resolvedUrl,
                    sizeBytes = base.sizeBytes,
                ).use { source ->
                    probe.probe(base.fileName, source)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        ensureCurrent(session)
        attempt.exceptionOrNull()?.let { failure ->
            if (failure is CancellationException) throw failure
            val davFailure = failure.findWebDavException()
            DiagnosticLog.event(
                "RemoteMetadata",
                "webdav-probe fallback song=${base.mediaId.takeLast(12)} error=${failure.javaClass.simpleName} kind=${davFailure?.kind}",
            )
            return ProbeOutcome.Failed(
                rateLimited = davFailure?.kind == WebDavFailureKind.RATE_LIMITED,
                fatalAuth = davFailure?.kind == WebDavFailureKind.AUTH,
                retryAfterMs = davFailure?.retryAfterMs,
            )
        }
        val tags = attempt.getOrNull() ?: return ProbeOutcome.NoTags
        val enriched = base.copy(
            title = tags.title.ifBlank { base.title },
            artist = tags.artist,
            album = tags.album,
            albumArtist = tags.albumArtist,
            durationSec = tags.durationSec,
            sampleRateHz = tags.sampleRateHz,
            bitsPerSample = tags.bitsPerSample,
            bitrateKbps = tags.bitrateKbps,
            channelCount = tags.channelCount,
            year = tags.year,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber,
            metadataProbeRevision = REMOTE_METADATA_PROBE_REVISION,
            artworkOpaqueId = base.artworkOpaqueId.ifBlank {
                if (tags.hasEmbeddedArtwork) {
                    RemoteEmbeddedArtworkIdCodec.encode(
                        base.ref.opaqueTrackId,
                        base.contentRevision,
                        base.sizeBytes,
                    )
                } else {
                    ""
                }
            },
        )
        return ProbeOutcome.Enriched(enriched)
    }

    private fun snapshotTracks(
        slots: AtomicReferenceArray<RemoteTrackSummary>,
        directoryGroups: List<DirectoryGroup>,
    ): List<RemoteTrackSummary> {
        val raw = ArrayList<RemoteTrackSummary>(slots.length())
        for (index in 0 until slots.length()) {
            raw += slots.get(index)
        }
        return applyDirectoryFolderArtwork(raw, directoryGroups)
    }

    private fun applyDirectoryFolderArtwork(
        tracks: List<RemoteTrackSummary>,
        directoryGroups: List<DirectoryGroup>,
    ): List<RemoteTrackSummary> {
        if (directoryGroups.isEmpty() || tracks.isEmpty()) return tracks
        val result = ArrayList(tracks)
        for (group in directoryGroups) {
            if (group.startIndex < 0 || group.endExclusive > result.size || group.startIndex >= group.endExclusive) {
                continue
            }
            val directoryTracks = result.subList(group.startIndex, group.endExclusive)
            if (!canUseRemoteFolderArtwork(directoryTracks)) continue
            val artworkId = RemoteFileArtworkIdCodec.encode(
                group.folderArtwork.resourceId,
                group.folderArtwork.contentRevision,
            )
            for (index in group.startIndex until group.endExclusive) {
                if (result[index].artworkOpaqueId.isBlank()) {
                    result[index] = result[index].copy(artworkOpaqueId = artworkId)
                }
            }
        }
        return result
    }

    private fun canReuseMetadata(base: RemoteTrackSummary, previous: RemoteTrackSummary?): Boolean =
        previous != null &&
            base.contentRevision.isNotBlank() &&
            previous.contentRevision == base.contentRevision &&
            previous.sizeBytes == base.sizeBytes &&
            (metadataProbe == null || previous.metadataProbeRevision == REMOTE_METADATA_PROBE_REVISION)

    private fun reuseMetadata(base: RemoteTrackSummary, previous: RemoteTrackSummary): RemoteTrackSummary {
        val artworkId = base.artworkOpaqueId.ifBlank {
            previous.artworkOpaqueId.takeIf { RemoteEmbeddedArtworkIdCodec.decode(it) != null }.orEmpty()
        }
        return previous.copy(
            ref = base.ref,
            mimeTypeHint = base.mimeTypeHint,
            fileName = base.fileName,
            suffix = base.suffix,
            sizeBytes = base.sizeBytes,
            contentRevision = base.contentRevision,
            artworkOpaqueId = artworkId,
            lyricsRevision = base.lyricsRevision,
        )
    }

    private suspend fun listResourcesWithRateLimitRetry(
        session: Session,
        url: String,
        depth: Int,
    ): List<DavResource> {
        return try {
            listResources(session, url, depth)
        } catch (failure: WebDavException) {
            if (failure.kind != WebDavFailureKind.RATE_LIMITED) throw failure
            val waitMs = (failure.retryAfterMs ?: rateLimitRetryDelayMs).coerceIn(0L, MAX_RATE_LIMIT_WAIT_MS)
            if (waitMs > 0L) delay(waitMs)
            currentCoroutineContext().ensureActive()
            ensureCurrent(session)
            listResources(session, url, depth)
        }
    }

    private suspend fun listResources(
        session: Session,
        url: String,
        depth: Int,
    ): List<DavResource> {
        currentCoroutineContext().ensureActive()
        ensureCurrent(session)
        return withContext(Dispatchers.IO) {
            session.adapter.list(url, depth)
        }
    }

    private fun ensureCurrent(session: Session) {
        if (!session.owner.isCurrent(session.operation.token)) {
            throw WebDavException(WebDavFailureKind.STALE_OPERATION, "WebDAV source changed during listing")
        }
    }

    private fun Throwable.findWebDavException(): WebDavException? {
        var current: Throwable? = this
        while (current != null) {
            if (current is WebDavException) return current
            current = current.cause
        }
        return null
    }

    private fun isAudioResource(resource: DavResource, resourceId: String): Boolean {
        val suffix = extension(resourceFileName(resource, resourceId))
        if (suffix in LYRIC_SIDECAR_EXTENSIONS) return false
        val contentType = resource.contentType.orEmpty().lowercase(Locale.US)
        if (contentType.startsWith("audio/")) return true
        return suffix in AUDIO_EXTENSIONS
    }

    private fun DavResource.toTrackSummary(sourceInstanceId: String, resourceId: String): RemoteTrackSummary {
        val fileName = resourceFileName(this, resourceId)
        val suffix = extension(fileName)
        val title = fileName.substringBeforeLast('.', fileName).ifBlank { fileName }
        val mime = contentType.orEmpty().takeIf { it.startsWith("audio/", ignoreCase = true) }
            ?: MIME_BY_EXTENSION[suffix].orEmpty()
        return RemoteTrackSummary(
            ref = RemoteTrackRef(sourceInstanceId, resourceId),
            title = title,
            mimeTypeHint = mime,
            fileName = fileName,
            suffix = suffix,
            sizeBytes = (contentLength ?: 0L).coerceAtLeast(0L),
            contentRevision = contentRevision(),
        )
    }

    private fun DavResource.contentRevision(): String {
        val etagPart = etag?.trim().orEmpty()
        val modifiedPart = modified?.time?.takeIf { it >= 0L }?.toString().orEmpty()
        if (etagPart.isBlank() && modifiedPart.isBlank()) return ""
        return "etag=$etagPart;mtime=$modifiedPart"
    }

    private fun resourceFileName(resource: DavResource, resourceId: String): String =
        resource.name?.takeIf(String::isNotBlank)
            ?: resourceId.substringAfterLast('/').ifBlank { resourceId }

    private fun extension(value: String): String = value
        .substringAfterLast('/')
        .substringAfterLast('.', "")
        .lowercase(Locale.US)

    private data class Session(
        val owner: RemoteSourceOwner,
        val operation: RemoteOperationSnapshot,
        val root: HttpUrl,
        val client: OkHttpClient,
        val adapter: WebDavCatalogAdapter,
    )

    private data class ResolvedResource(
        val resource: DavResource,
        val url: HttpUrl,
        val resourceId: String,
    )

    private data class ProbeCandidate(
        val trackIndex: Int,
        val url: HttpUrl,
        val base: RemoteTrackSummary,
    )

    private data class DirectoryGroup(
        val startIndex: Int,
        val endExclusive: Int,
        val folderArtwork: RemoteSidecarArtworkCandidate,
    )

    private data class DiscoveryResult(
        val tracks: List<RemoteTrackSummary>,
        val probeCandidates: List<ProbeCandidate>,
        val directoryGroups: List<DirectoryGroup>,
        val metadataReusedCount: Int,
        val truncated: Boolean,
    )

    private data class EnrichmentResult(
        val trackCount: Int,
        val probedCount: Int,
        val failedCount: Int,
        val skippedCount: Int,
    )

    private sealed interface ProbeOutcome {
        data class Enriched(val track: RemoteTrackSummary) : ProbeOutcome
        data object NoTags : ProbeOutcome
        data class Failed(
            val rateLimited: Boolean,
            val fatalAuth: Boolean,
            val retryAfterMs: Long?,
        ) : ProbeOutcome
    }

    companion object {
        const val WEBDAV_METADATA_IO_CONCURRENCY = 2
        const val DEFAULT_PROBE_CHECKPOINT_BATCH_SIZE = 24
        const val DEFAULT_MAX_VISITED_DIRECTORIES = 5_000
        const val DEFAULT_MAX_TRACKS = 10_000
        const val DEFAULT_MAX_CONSECUTIVE_PROBE_FAILURES = 5
        private const val DEFAULT_RATE_LIMIT_RETRY_DELAY_MS = 1_500L
        private const val MAX_RATE_LIMIT_WAIT_MS = 3_000L
        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 20L
        private const val WRITE_TIMEOUT_SECONDS = 15L
        private const val CALL_TIMEOUT_SECONDS = 30L
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "ape", "wma", "alac", "aiff", "aif", "dsf",
        )
        private val LYRIC_SIDECAR_EXTENSIONS = setOf("lrc", "ttml")
        private val MIME_BY_EXTENSION = mapOf(
            "mp3" to "audio/mpeg",
            "flac" to "audio/flac",
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "ogg" to "audio/ogg",
            "opus" to "audio/opus",
            "wav" to "audio/wav",
            "ape" to "audio/ape",
            "wma" to "audio/x-ms-wma",
            "alac" to "audio/alac",
            "aiff" to "audio/aiff",
            "aif" to "audio/aiff",
            "dsf" to "audio/dsd",
        )
    }
}
