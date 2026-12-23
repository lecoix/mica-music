package com.mica.music.data.library

import android.os.SystemClock
import com.mica.music.R
import com.mica.music.data.CURRENT_LYRICS_PARSER_VERSION
import com.mica.music.data.ScanSource
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import com.mica.music.data.scanner.*
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class ScanProbePolicy(
    val forceRefreshLyrics: Boolean,
    val forceRefreshSongIds: Set<String>,
)

/** Shared FULL/TARGETED scan execution and publication core. */
internal class LibraryScanEngine(
    private val backing: MusicLibraryBacking,
    private val deviceShadowCanonicalCoverage: DeviceShadowCanonicalCoverageTracker,
    private val deviceShadowCanonicalProjection: DeviceShadowCanonicalProjectionTracker,
    private val safShadowCanonicalProjection: SafShadowCanonicalProjectionTracker,
    private val safShadowVideoInventory: SafShadowVideoInventoryTracker,
) {
    private val catalog get() = backing.catalog
    private val folder get() = backing.folder

    internal suspend fun performScan(
        source: ScanSource,
        requestedForceRefreshLyrics: Boolean,
        forceRefreshSongIds: Set<String> = emptySet(),
        userVisible: Boolean = true,
        operation: ScheduledLibraryOperation? = null,
        block: suspend (
            onProgress: (Int, Int) -> Unit,
            cachedSongs: List<com.mica.music.data.Song>,
            onLyricsBatch: suspend (com.mica.music.data.LyricsScanBatch) -> Unit,
            policy: ScanProbePolicy,
        ) -> ScanResult,
    ) = backing.operationExecutionMutex.withLock {
        performScanLocked(
            source = source,
            requestedForceRefreshLyrics = requestedForceRefreshLyrics,
            forceRefreshSongIds = forceRefreshSongIds,
            userVisible = userVisible,
            operation = operation,
            block = block,
        )
    }

    private suspend fun performScanLocked(
        source: ScanSource,
        requestedForceRefreshLyrics: Boolean,
        forceRefreshSongIds: Set<String>,
        userVisible: Boolean,
        operation: ScheduledLibraryOperation?,
        block: suspend (
            onProgress: (Int, Int) -> Unit,
            cachedSongs: List<com.mica.music.data.Song>,
            onLyricsBatch: suspend (com.mica.music.data.LyricsScanBatch) -> Unit,
            policy: ScanProbePolicy,
        ) -> ScanResult,
    ) {
        if (backing.released || backing.releaseRequested) return
        val token = backing.beginOperationToken(
            source = source,
            requestSequence = operation?.requestSequence ?: 0L,
            dirtySequenceAtStart = operation?.dirtySequenceAtStart ?: backing.syncScheduler.dirtySequence,
            mode = operation?.request?.mode ?: if (forceRefreshSongIds.isEmpty()) {
                LibraryOperationMode.FULL
            } else {
                LibraryOperationMode.TARGETED_REFRESH
            },
            cause = operation?.request?.cause ?: LibraryOperationCause.USER_RESCAN,
        ) ?: return
        val generation = token.libraryGeneration
        val sideEffects = LibraryScanSideEffectPolicy.forMode(token.mode)
        val deviceFullAnchorConfigKey = if (
            source == ScanSource.DEVICE &&
            token.mode == LibraryOperationMode.FULL &&
            forceRefreshSongIds.isEmpty()
        ) {
            deviceShadowConfigKey(token.configFingerprint, token.activationEpoch)
        } else {
            null
        }
        val deviceFullScanAnchor = deviceFullAnchorConfigKey?.let { configKey ->
            withContext(backing.ioDispatcher) {
                backing.deviceAutoSyncShadow.captureFullScanAnchor(configKey)
            }
        }
        val isFullCatalogOperation = forceRefreshSongIds.isEmpty()
        val stagedLyricsId = backing.operationStagingId(token)
            .takeIf { backing.isPendingSourceOperation(token) }
        val stagedLyricsSongIds = linkedSetOf<String>()
        var batchLyricsReadFailed = false
        var published = false
        val scanStartedMs = SystemClock.elapsedRealtime()
        val scanStartCatalogSnapshot =
            catalog.scannedSongsSnapshot().takeIf { it.isNotEmpty() } ?: backing.songs
        val metadataRefreshLibrarySnapshot = if (forceRefreshSongIds.isEmpty()) {
            emptyList()
        } else {
            catalog.scannedSongsSnapshot().takeIf { it.isNotEmpty() } ?: backing.songs
        }
        DiagnosticLog.event(
            "LibraryScan",
            "performScan start source=$source generation=$generation " +
                "request=${token.requestSequence} dirtyAtStart=${token.dirtySequenceAtStart} " +
                "activation=${token.activationEpoch} sourceIdentity=${token.sourceIdentity.storageKey()} " +
                "currentSongs=${backing.songs.size} targetRefresh=${forceRefreshSongIds.size}",
        )
        backing.beginScanProgress(userVisible = userVisible)
        if (sideEffects.clearTransientScanCache) {
            backing.scanEnvironment.clearTransientCache()
        }
        try {
            val cacheStartedMs = SystemClock.elapsedRealtime()
            val cachedSongs = if (catalog.hasScannedSongs()) {
                catalog.scannedSongsSnapshot()
            } else {
                withContext(backing.ioDispatcher) {
                    backing.libraryStore.loadCached()?.songs.orEmpty()
                }
            }
            DiagnosticLog.event(
                "LibraryScan",
                "performScan cachedSongs durMs=${SystemClock.elapsedRealtime() - cacheStartedMs} " +
                    "songs=${cachedSongs.size} generation=$generation",
            )
            val lyricsParserUpgrade =
                sideEffects.ownsGlobalLyricsMaintenance &&
                    backing.scanEnvironment.lyricsParserVersion() < CURRENT_LYRICS_PARSER_VERSION
            val globalLyricsRetry =
                sideEffects.ownsGlobalLyricsMaintenance &&
                    backing.scanEnvironment.lyricsRetryRequired()
            val policy = ScanProbePolicy(
                forceRefreshLyrics = requestedForceRefreshLyrics || lyricsParserUpgrade || globalLyricsRetry,
                forceRefreshSongIds = forceRefreshSongIds,
            )
            val result = block(
                { done, total ->
                    if (userVisible && backing.isCurrentOperationToken(token)) {
                        backing.scanProgressLabel = backing.context.getString(
                            R.string.scan_progress_analyzing,
                            done,
                            total,
                        )
                    }
                },
                cachedSongs,
                { batch ->
                    val committed = backing.storeWriteIfCurrentOperation(token) {
                        if (batch.readFailedCount > 0 && sideEffects.ownsGlobalLyricsMaintenance) {
                            backing.scanEnvironment.persistLyricsRetryRequired(true)
                        }
                        if (stagedLyricsId != null) {
                            backing.libraryStore.stageLyrics(stagedLyricsId, batch.completed)
                        } else {
                            backing.libraryStore.applyLyricsBatch(batch.completed)
                        }
                    }
                    if (committed) {
                        if (batch.readFailedCount > 0) {
                            batchLyricsReadFailed = true
                        }
                        if (stagedLyricsId == null) {
                            SharedLyricsMemoryCache.invalidateSongs(batch.completed.map { it.songId })
                        } else {
                            batch.completed.forEach { stagedLyricsSongIds += it.songId }
                        }
                    }
                },
                policy,
            )
            DiagnosticLog.event(
                "LibraryScan",
                "performScan scannerResult durMs=${SystemClock.elapsedRealtime() - scanStartedMs} " +
                    "songs=${result.songs.size} generation=$generation " +
                    "discovery=${result.discoveryReport.aggregate} " +
                    "technicalFailed=${result.probeStats.technicalFailed}",
            )
            if (!backing.isCurrentOperationToken(token)) return
            if (isFullCatalogOperation && result.discoveryReport.aggregate != DiscoveryCompleteness.COMPLETE) {
                val detail = formatIncompleteDiscoveryDetail(result.discoveryReport)
                DiagnosticLog.important(
                    "LibraryScan",
                    "performScan rejected-incomplete-discovery source=$source mode=${token.mode} " +
                        "generation=$generation aggregate=${result.discoveryReport.aggregate} " +
                        "songs=${result.songs.size} detail=$detail",
                )
                if (userVisible) {
                    backing.lastScanError = incompleteDiscoveryUserMessage(source, result.discoveryReport)
                }
                return
            }
            val excludedObjectKeys = withContext(backing.ioDispatcher) {
                backing.libraryStore.loadUserExclusions(token.sourceIdentity)
                    .mapTo(linkedSetOf()) { it.stableObjectKey }
            }
            if (!backing.isCurrentOperationToken(token)) return
            val songsForPublish = CatalogMergePolicy.mergeFullOrTargetedScan(
                scannedSongs = result.songs,
                previousSongs = metadataRefreshLibrarySnapshot,
                targetSongIds = forceRefreshSongIds,
                excludedStableObjectKeys = excludedObjectKeys,
            )
            val totalSizeMbForPublish = if (forceRefreshSongIds.isEmpty()) {
                result.totalSizeMb
            } else {
                (songsForPublish.sumOf { it.sizeBytes.coerceAtLeast(0L) } / (1024L * 1024L)).toInt()
            }
            val lyricsReadFailed = batchLyricsReadFailed || result.probeStats.hasLyricsReadFailures()
            val scanAtMs = backing.scanEnvironment.currentTimeMillis()
            val deviceFullCheckpointMutation =
                (deviceFullScanAnchor as? DeviceFullScanShadowAnchor.Available)?.let { anchor ->
                    val existingCheckpoints = withContext(backing.ioDispatcher) {
                        backing.libraryStore.loadSyncCheckpoints(token.sourceIdentity)
                    }
                    if (!backing.isCurrentOperationToken(token)) return
                    DeviceGenerationCheckpointCodec.replacementMutation(
                        sourceIdentity = token.sourceIdentity,
                        snapshot = anchor.snapshot,
                        configFingerprint = token.configFingerprint,
                        committedAtMs = scanAtMs,
                        existingCheckpoints = existingCheckpoints,
                    )
                }
            val deviceAnchorAdopt = deviceFullAnchorConfigKey?.let { configKey ->
                val anchor = requireNotNull(deviceFullScanAnchor)
                val adopt: () -> Unit = {
                    backing.deviceAutoSyncShadow.acceptFullScanAnchor(
                        anchor = anchor,
                        configKey = configKey,
                    )
                }
                adopt
            }
            if (publishSongs(
                    raw = songsForPublish,
                    token = token,
                    source = source,
                    scanAtMs = scanAtMs,
                    totalSizeMb = totalSizeMbForPublish,
                    stagedLyricsId = stagedLyricsId,
                    scanStartCatalog = scanStartCatalogSnapshot,
                    sideEffects = sideEffects,
                    autoSyncStateMutation = deviceFullCheckpointMutation,
                    afterStoreCommitAdopt = deviceAnchorAdopt,
                ) == null
            ) {
                return
            }
            published = true
            if (stagedLyricsSongIds.isNotEmpty()) {
                SharedLyricsMemoryCache.invalidateSongs(stagedLyricsSongIds)
            }
            if (
                deviceFullScanAnchor != null &&
                backing.isCurrentOperationToken(token)
            ) {
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "device full-anchor accepted request=${token.requestSequence} " +
                        "generation=$generation anchor=$deviceFullScanAnchor",
                )
                if (deviceFullScanAnchor is DeviceFullScanShadowAnchor.Available) {
                    val canonicalSnapshot = DeviceShadowCanonicalCatalog.snapshot(
                        songs = backing.songs,
                        context = DeviceShadowCanonicalContext(
                            sourceIdentityStorageKey = token.sourceIdentity.storageKey(),
                            activationEpoch = token.activationEpoch,
                            configFingerprint = token.configFingerprint,
                            providerIdentityDomain =
                                deviceFullScanAnchor.snapshot.providerIdentityDomainKey(),
                        ),
                    )
                    val canonicalResult =
                        deviceShadowCanonicalCoverage.acceptFullSnapshot(canonicalSnapshot)
                    logDeviceShadowCanonicalCoverage(
                        requestSequence = token.requestSequence,
                        result = canonicalResult,
                    )
                    val projectionResult =
                        deviceShadowCanonicalProjection.acceptFullSnapshot(canonicalSnapshot)
                    logDeviceShadowCanonicalProjection(
                        requestSequence = token.requestSequence,
                        result = projectionResult,
                    )
                }
            }
            if (
                sideEffects.ownsGlobalLyricsMaintenance &&
                backing.isCurrentOperationToken(token)
            ) {
                if (lyricsReadFailed) {
                    backing.scanEnvironment.persistLyricsRetryRequired(true)
                } else {
                    if (lyricsParserUpgrade) {
                        backing.scanEnvironment.persistLyricsParserVersion(CURRENT_LYRICS_PARSER_VERSION)
                        backing.lyricsDataVersion = CURRENT_LYRICS_PARSER_VERSION
                    }
                    backing.scanEnvironment.persistLyricsRetryRequired(false)
                }
            }
            if (source == ScanSource.FOLDER && backing.isCurrentOperationToken(token)) {
                folder.commitPendingFolderIfActivated(token)
                val activeConfigFingerprint =
                    com.mica.music.data.preferences.LibraryScanSettings.configFingerprint(backing.context)
                val safCanonicalSnapshot = SafShadowCanonicalCatalog.snapshot(
                    songs = backing.songs,
                    context = SafShadowCanonicalContext(
                        sourceIdentityStorageKey = token.sourceIdentity.storageKey(),
                        activationEpoch = token.activationEpoch,
                        configFingerprint = activeConfigFingerprint,
                    ),
                )
                logSafShadowCanonicalProjection(
                    requestSequence = token.requestSequence,
                    result = safShadowCanonicalProjection.acceptFullSnapshot(safCanonicalSnapshot),
                )
                safShadowVideoInventory.seed(result.folderVideoFiles)
                if (sideEffects.prefetchVideoCoverPosters) {
                    backing.scanEnvironment.enqueueVideoCoverPosterPrefetch(
                        songsForPublish.mapNotNull { song ->
                            val uri = song.videoCoverUri ?: return@mapNotNull null
                            com.mica.music.data.scanner.VideoCoverPosterRef(
                                uri = uri,
                                revision = song.videoCoverRevision,
                            )
                        },
                    )
                }
            }
            // Finish adoption, lyric invalidation and any folder activation before
            // suspending for a derived write. Cancellation here cannot undo the commit.
            backing.catalog.awaitPresentation(generation)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!backing.isCurrentOperationToken(token)) return
            // Keep the previous complete snapshot; only user-visible operations surface the error.
            if (userVisible) {
                backing.lastScanError = e.message?.takeIf { it.isNotBlank() }
                    ?: backing.context.getString(R.string.scan_error_unknown)
            }
            DiagnosticLog.event("LibraryScan", "performScan failed generation=$generation", e)
        } finally {
            withContext(NonCancellable) {
                stagedLyricsId?.let { backing.discardOperationStaging(it) }
                if (!published) {
                    backing.abandonPendingTransition(token)
                    folder.discardPendingFolderIfMatches(token)
                }
            }
            // Source cleanup may intentionally make the token non-current. Generation
            // ownership is the correct guard for resetting this operation's transient scan state:
            // a newer operation/clear has a newer generation and must not be clobbered.
            if (backing.isActiveGeneration(generation)) {
                backing.endScanProgress(userVisible = userVisible)
                DiagnosticLog.event(
                    "LibraryScan",
                    "performScan end durMs=${SystemClock.elapsedRealtime() - scanStartedMs} " +
                        "generation=$generation songs=${backing.songs.size} error=${backing.lastScanError != null}",
                )
            }
        }
    }

    private fun formatIncompleteDiscoveryDetail(report: DiscoveryReport): String {
        if (report.partitions.isEmpty()) return "missing-discovery-report"
        return report.partitions.values
            .filter { it.completeness != DiscoveryCompleteness.COMPLETE }
            .joinToString("; ") { status ->
                if (status.detail.isBlank()) {
                    "${status.partitionKey}=${status.completeness}"
                } else {
                    "${status.partitionKey}=${status.completeness}(${status.detail})"
                }
            }
            .ifBlank { report.aggregate.name }
    }

    private fun incompleteDiscoveryUserMessage(
        source: ScanSource,
        report: DiscoveryReport,
    ): String {
        val base = when (source) {
            ScanSource.FOLDER -> backing.context.getString(R.string.scan_error_folder_incomplete)
            ScanSource.DEVICE -> backing.context.getString(R.string.scan_error_device_incomplete)
        }
        val detail = report.partitions.values
            .filter { it.completeness != DiscoveryCompleteness.COMPLETE }
            .mapNotNull { it.detail.takeIf(String::isNotBlank) }
            .firstOrNull()
        return if (detail != null) {
            backing.context.getString(R.string.scan_error_incomplete_detail, base, detail)
        } else {
            base
        }
    }

    private suspend fun publishSongs(
        raw: List<com.mica.music.data.Song>,
        token: LibraryOperationToken,
        source: ScanSource,
        scanAtMs: Long,
        totalSizeMb: Int,
        stagedLyricsId: String?,
        scanStartCatalog: List<com.mica.music.data.Song>,
        sideEffects: LibraryScanSideEffectPolicy,
        autoSyncStateMutation: LibraryAutoSyncStateMutation? = null,
        afterStoreCommitAdopt: (() -> Unit)? = null,
    ): com.mica.music.data.local.LibrarySyncResult? {
        val generation = token.libraryGeneration
        val persistedScanAtMs = if (sideEffects.publishUserScanMetadata) {
            scanAtMs
        } else {
            backing.lastScanAtMs ?: scanAtMs
        }
        val persistedScanSource = if (sideEffects.publishUserScanMetadata) {
            source
        } else {
            backing.lastScanSource ?: source
        }
        repeat(MAX_PUBLICATION_REBASE_ATTEMPTS) { attempt ->
            if (!backing.isCurrentOperationToken(token)) return null
            val field = backing.sortField
            val direction = backing.sortDirection
            val publicationRaw = CatalogMergePolicy.rebaseForCurrentCatalog(
                scanned = raw,
                scanStartCatalog = scanStartCatalog,
                currentCatalog = catalog.scannedSongsSnapshot().takeIf { it.isNotEmpty() } ?: backing.songs,
                catalogChanged = backing.catalogRevision != token.catalogRevisionAtStart,
            )
            var prepared = catalog.prepareLibrarySongs(
                raw = publicationRaw,
                field = field,
                direction = direction,
                diagnosticTag = "LibraryScan",
                diagnosticReason = "scanPublish",
                releaseLoadedLyrics = true,
            )
            val syncStartedMs = SystemClock.elapsedRealtime()
            val sync = backing.commitSnapshotAndPublishIfCurrent(
                token = token,
                expectedCatalogRevision = prepared.catalogRevision,
                expectedPresentationRevision = prepared.presentationRevision,
                reconcileAttributes = {
                    if (backing.shadowAuthorityRevision != prepared.authorityRevision) false else {
                        prepared = catalog.reconcileForStore(prepared)
                        true
                    }
                },
                storeBlock = {
                    backing.libraryStore.commitScanAuthority(
                        songs = prepared.visible,
                        lastScanAtMs = persistedScanAtMs,
                        lastScanSource = persistedScanSource,
                        totalSizeMb = totalSizeMb,
                        state = backing.persistedStateAfterActivation(token),
                        autoSyncStateMutation = autoSyncStateMutation,
                        stagedLyricsId = stagedLyricsId,
                        sortField = field,
                        sortDirection = direction,
                        fastScrollSectionTargets = prepared.fastScrollIndex?.sectionTargets,
                    )
                },
                publishBlock = { committed ->
                    val previousPublished = backing.songs
                    backing.activateOperationSourceAfterFinalCommit(token)
                    catalog.adoptPrepared(prepared)
                    afterStoreCommitAdopt?.invoke()
                    publishChangeSet(previousPublished, backing.songs, token)
                    val userScanMeta = if (sideEffects.publishUserScanMetadata) {
                        backing.scanEnvironment.persistLastScanSource(source)
                        val summary = if (
                            source == ScanSource.DEVICE &&
                            !committed.hasChanges &&
                            previousPublished.isNotEmpty() &&
                            token.cause == LibraryOperationCause.USER_RESCAN
                        ) {
                            backing.context.getString(R.string.scan_summary_no_new_device_tracks)
                        } else {
                            committed.toSummary(backing.context)
                        }
                        MusicLibraryBacking.UserScanPublicationMetadata(
                            scanAtMs = scanAtMs,
                            source = source,
                            syncSummary = summary,
                        )
                    } else {
                        null
                    }
                    backing.adoptCommittedScanMetadata(
                        totalSizeMb = totalSizeMb,
                        userScanMetadata = userScanMeta,
                    )
                    catalog.persistPreparedCustomOrderIfCurrent(prepared)
                },
            )
            if (sync != null) {
                DiagnosticLog.event(
                    "LibraryScan",
                    "publishSongs dbSync durMs=${SystemClock.elapsedRealtime() - syncStartedMs} " +
                        "generation=$generation visible=${prepared.visible.size} attempt=$attempt",
                )
                if (sideEffects.runAlbumArtMaintenance) {
                    backing.launchAlbumArtCacheMaintenance()
                }
                return sync
            }
            if (!backing.isCurrentOperationToken(token)) return null
            DiagnosticLog.event(
                "LibraryScan",
                "publishSongs rebase-retry generation=$generation attempt=$attempt " +
                    "catalogRevision=${backing.catalogRevision} " +
                    "presentationRevision=${backing.presentationRevision}",
            )
        }
        DiagnosticLog.important(
            "LibraryScan",
            "publishSongs rebase-exhausted generation=$generation attempts=$MAX_PUBLICATION_REBASE_ATTEMPTS",
        )
        if (backing.isCurrentOperationToken(token)) {
            error(backing.context.getString(R.string.scan_error_library_changed))
        }
        return null
    }

    private fun publishChangeSet(
        previous: List<com.mica.music.data.Song>,
        current: List<com.mica.music.data.Song>,
        token: LibraryOperationToken,
    ) {
        val previousById = previous.associateBy(com.mica.music.data.Song::id)
        val currentById = current.associateBy(com.mica.music.data.Song::id)
        val addedIds = currentById.keys - previousById.keys
        val updatedIds = (currentById.keys intersect previousById.keys)
            .filterTo(linkedSetOf()) { id -> previousById[id] != currentById[id] }

        // S0 deliberately does not infer removal reasons. S1 discovery produces evidence-backed
        // MembershipChange values (CONFIRMED_MISSING/FILTERED_OUT/etc.) before destructive AUTO.
        if (addedIds.isEmpty() && updatedIds.isEmpty() && previousById.keys == currentById.keys) {
            return
        }
        backing.publishLibraryChangeSet(
            cause = token.cause,
            addedIds = addedIds,
            updatedIds = updatedIds,
            membershipChanges = emptyList(),
        )
    }

    private companion object {
    }
}
