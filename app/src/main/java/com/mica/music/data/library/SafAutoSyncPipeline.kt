package com.mica.music.data.library

import com.mica.music.data.ScanSource
import com.mica.music.data.Song
import com.mica.music.data.preferences.LibraryScanSettings
import com.mica.music.data.scanner.*
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * SAF/FOLDER-specific AUTO inventory/verify/probe/retry pipeline.
 *
 * R3 is a mechanical ownership extraction. Scheduler callbacks remain intact until R4.
 */
internal class SafAutoSyncPipeline(
    private val backing: MusicLibraryBacking,
    private val publicationAuthority: AutoSyncPublicationAuthority,
    private val safShadowCanonicalProjection: SafShadowCanonicalProjectionTracker,
    private val safShadowVideoInventory: SafShadowVideoInventoryTracker,
    private val safProviderDiscoveryBackoff: SafProviderDiscoveryBackoff,
) {
    suspend fun execute(
        operation: ScheduledLibraryOperation,
        token: LibraryOperationToken,
        scheduleBudgetContinuation: Boolean,
        publishAuthority: Boolean,
    ): AutoSyncPostCommit {
        val postCommit = AutoSyncPostCommitCollector()
        executeInternal(
            operation = operation,
            token = token,
            scheduleBudgetContinuation = scheduleBudgetContinuation,
            publishAuthority = publishAuthority,
            postCommit = postCommit,
        )
        return postCommit.build()
    }

    private suspend fun executeInternal(
        operation: ScheduledLibraryOperation,
        token: LibraryOperationToken,
        scheduleBudgetContinuation: Boolean,
        publishAuthority: Boolean,
        postCommit: AutoSyncPostCommitCollector,
    ) {
        val before = backing.captureShadowObservationStamp(ScanSource.FOLDER) ?: return
        if (!before.matchesOperationToken(token)) return
        val treeUriStrings = token.sourceIdentity.folderTreeUris()
        if (treeUriStrings.isEmpty()) return
        val treeUris = treeUriStrings.map(android.net.Uri::parse)
        val autoRequest = operation.request as? LibraryOperationRequest.AutoSync ?: return
        val targetedHintEligible = SafAutoSyncTargetedHintPolicy.shouldAttempt(autoRequest)
        val nowMs = backing.scanEnvironment.currentTimeMillis()
        val providerScopeKey =
            "${token.sourceIdentity.storageKey()}|" +
                "activation=${token.activationEpoch}|" +
                "config=${token.configFingerprint}"
        when (
            val permit = safProviderDiscoveryBackoff.permit(
                scopeKey = providerScopeKey,
                nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                bypassSlowSuccessCadence =
                    operation.request.cause == LibraryOperationCause.PLAYBACK_IO_RELEASE ||
                        targetedHintEligible,
            )
        ) {
            SafProviderDiscoveryPermit.Allowed -> Unit
            is SafProviderDiscoveryPermit.BackedOff -> {
                requestSafRetryWake(postCommit, token, publishAuthority, permit.remainingMs)
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf shadow discovery-backoff request=${operation.requestSequence} " +
                        "failures=${permit.failureCount} remainingMs=${permit.remainingMs} " +
                        "nextAllowedAt=${permit.nextAllowedAtMs} " +
                        "lastFailure=${permit.lastFailureDetail}",
                )
                return
            }
            is SafProviderDiscoveryPermit.SlowSuccessCadence -> {
                requestSafRetryWake(postCommit, token, publishAuthority, permit.remainingMs)
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf shadow discovery-cadence request=${operation.requestSequence} " +
                        "remainingMs=${permit.remainingMs} " +
                        "nextAllowedAt=${permit.nextAllowedAtMs} " +
                        "lastWalkMs=${permit.lastCompletedWallTimeMs} " +
                        "slowThresholdMs=${permit.slowSuccessThresholdMs} " +
                        "cadenceMs=${permit.cadenceMs}",
                )
                return
            }
        }
        val precheckOutcome = withContext(backing.ioDispatcher) {
            checkSafTreesReadable(treeUris, operation.requestSequence)
        }
        if (!backing.isCurrentOperationToken(token)) return
        if (precheckOutcome is SafTreePrecheckOutcome.Unavailable) {
            val failureDetail = if (precheckOutcome.providerClientUnavailable) {
                "provider-client-unavailable"
            } else {
                "cannot-read-tree"
            }
            val failure = safProviderDiscoveryBackoff.recordFailure(
                scopeKey = providerScopeKey,
                nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                detail = failureDetail,
            )
            if (
                publishAuthority &&
                precheckOutcome.providerClientUnavailable &&
                failure.failureCount >= SAF_PROVIDER_RESELECT_FAILURE_THRESHOLD
            ) {
                backing.lastScanError = safProviderReselectRequiredError(backing.context)
                backing.launchAccessStateUpdate(LibraryAccessState.TEMP_UNAVAILABLE)
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf shadow unavailable request=${operation.requestSequence} " +
                        "reason=$failureDetail failures=${failure.failureCount} " +
                        "recovery=user-reselect-or-resume retryWake=false",
                )
                return
            }
            requestSafRetryWake(postCommit, token, publishAuthority, failure.delayMs)
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow unavailable request=${operation.requestSequence} " +
                    "reason=$failureDetail failures=${failure.failureCount} " +
                    "persistedGrant=${precheckOutcome.persistedGrant} " +
                    "providerAcquired=${precheckOutcome.providerAcquired} " +
                    "backoffMs=${failure.delayMs}",
            )
            return
        }

        val targetedInitialAttempt = tryTargetedInitialDiscovery(
            treeUris = treeUris,
            requestSequence = operation.requestSequence,
            request = autoRequest,
            eligible = targetedHintEligible,
        )
        val targetedInitialFolderPaths = targetedInitialAttempt.folderPaths
        val targetedInitialFallbackReason = targetedInitialAttempt.fallbackReason
        val targetedInitialSnapshot = targetedInitialAttempt.snapshot

        val snapshot = targetedInitialSnapshot ?: try {
            if (targetedInitialFallbackReason != null) {
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf initial-targeted-fallback request=${operation.requestSequence} " +
                        "reason=$targetedInitialFallbackReason",
                )
            }
            withContext(backing.ioDispatcher) {
                backing.libraryScanner.observeFoldersMetadata(treeUris)
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            if (!backing.isCurrentOperationToken(token)) return
            val detail = "metadata-walk:" +
                error.javaClass.simpleName + ":" +
                error.message.orEmpty().ifBlank { "no-message" }
            val failure = safProviderDiscoveryBackoff.recordFailure(
                scopeKey = providerScopeKey,
                nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                detail = detail,
            )
            requestSafRetryWake(postCommit, token, publishAuthority, failure.delayMs)
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow discovery-failed request=${operation.requestSequence} " +
                    "phase=initial failures=${failure.failureCount} " +
                    "backoffMs=${failure.delayMs} detail=$detail",
                error,
            )
            return
        }
        if (!backing.isCurrentOperationToken(token)) return
        executeObservedSnapshot(
            operation = operation,
            token = token,
            scheduleBudgetContinuation = scheduleBudgetContinuation,
            publishAuthority = publishAuthority,
            postCommit = postCommit,
            before = before,
            treeUris = treeUris,
            nowMs = nowMs,
            providerScopeKey = providerScopeKey,
            snapshot = snapshot,
            targetedInitialFolderPaths = targetedInitialFolderPaths,
        )
    }

    private sealed interface SafTreePrecheckOutcome {
        data object Readable : SafTreePrecheckOutcome
        data class Unavailable(
            val persistedGrant: Boolean,
            val providerAcquired: Boolean,
        ) : SafTreePrecheckOutcome {
            val providerClientUnavailable: Boolean
                get() = persistedGrant && !providerAcquired
        }
    }

    private fun checkSafTreesReadable(
        treeUris: List<android.net.Uri>,
        requestSequence: Long,
    ): SafTreePrecheckOutcome {
        for (treeUri in treeUris) {
            if (!backing.scanEnvironment.canReadTree(treeUri)) {
                val persistedGrant = backing.scanEnvironment.hasPersistedTreeReadAccess(treeUri)
                val providerAcquired = persistedGrant &&
                    backing.scanEnvironment.canAcquireTreeProvider(treeUri)
                val recoveredAfterReacquire = providerAcquired &&
                    backing.scanEnvironment.canReadTree(treeUri)
                if (recoveredAfterReacquire) {
                    DiagnosticLog.event(
                        "LibraryAutoSync",
                        "saf provider reacquired request=$requestSequence " +
                            "persistedGrant=true uri=$treeUri",
                    )
                } else {
                    return SafTreePrecheckOutcome.Unavailable(
                        persistedGrant = persistedGrant,
                        providerAcquired = providerAcquired,
                    )
                }
            }
        }
        return SafTreePrecheckOutcome.Readable
    }

    private suspend fun executeObservedSnapshot(
        operation: ScheduledLibraryOperation,
        token: LibraryOperationToken,
        scheduleBudgetContinuation: Boolean,
        publishAuthority: Boolean,
        postCommit: AutoSyncPostCommitCollector,
        before: LibraryShadowObservationStamp,
        treeUris: List<android.net.Uri>,
        nowMs: Long,
        providerScopeKey: String,
        snapshot: SafTreeMetadataSnapshot,
        targetedInitialFolderPaths: Set<String>?,
    ) {
        var providerRetryDelayMs: Long? = null
        val afterMetadataWalk = backing.captureShadowObservationStamp(ScanSource.FOLDER)
        if (afterMetadataWalk != before) {
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow stale-drop request=${operation.requestSequence} " +
                    "dirty=${operation.dirtySequenceAtStart}",
            )
            return
        }
        if (snapshot.discoveryReport.isComplete(DiscoveryPartitions.SAF_TREE)) {
            if (backing.lastScanError == safProviderReselectRequiredError(backing.context)) {
                backing.lastScanError = null
            }
            if (targetedInitialFolderPaths == null) {
                val completeState = safProviderDiscoveryBackoff.recordComplete(
                    scopeKey = providerScopeKey,
                    nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                    wallTimeMs = snapshot.observationStats.wallTimeMs,
                )
                if (completeState.slowSuccess) {
                    DiagnosticLog.event(
                        "LibraryAutoSync",
                        "saf shadow discovery-slow-success request=${operation.requestSequence} " +
                            "phase=initial wallMs=${completeState.wallTimeMs} " +
                            "thresholdMs=${completeState.slowSuccessThresholdMs} " +
                            "cadenceMs=${completeState.cadenceMs} " +
                            "nextAllowedAt=${completeState.nextAllowedAtMs}",
                    )
                }
            }
        } else {
            val failure = safProviderDiscoveryBackoff.recordFailure(
                scopeKey = providerScopeKey,
                nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                detail = "metadata-incomplete:${snapshot.discoveryReport.aggregate}",
            )
            providerRetryDelayMs = earlierRetryDelay(providerRetryDelayMs, failure.delayMs)
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow discovery-incomplete request=${operation.requestSequence} " +
                    "failures=${failure.failureCount} backoffMs=${failure.delayMs} " +
                    "completeness=${snapshot.discoveryReport.aggregate}",
            )
        }

        val excludedStableObjectKeys = withContext(backing.ioDispatcher) {
            backing.libraryStore.loadUserExclusions(token.sourceIdentity)
                .mapTo(linkedSetOf(), LibraryUserExclusion::stableObjectKey)
        }
        val plan = SafFastVerifyPlanner.plan(
            snapshot = snapshot,
            cachedSongs = backing.songs,
            excludedStableObjectKeys = excludedStableObjectKeys,
            cachedSongById = backing::songById,
        )
        val allowUnknownFingerprintVerify = when (operation.request.cause) {
            LibraryOperationCause.SAF_TREE_DIRTY,
            LibraryOperationCause.SAF_PERIODIC_VERIFY,
            LibraryOperationCause.PLAYBACK_IO_RELEASE,
            LibraryOperationCause.SAF_RETRY_DUE,
            -> true
            else -> false
        }
        val alreadyResolvedAudioKeys = safShadowCanonicalProjection.resolvedAudioStableObjectKeys(
            entries = plan.added + plan.changed + plan.unknownFingerprint,
        )
        val unknownCandidatesForRetry = plan.unknownFingerprint.filterNot {
            it.stableObjectKey in alreadyResolvedAudioKeys
        }
        val retryCleanupCandidateKeys = buildSet {
            snapshot.entries.asSequence()
                .filter {
                    it.fingerprintReliability !=
                        com.mica.music.data.scanner.SafFingerprintReliability.UNKNOWN
                }
                .mapTo(this, com.mica.music.data.scanner.SafTreeMetadataEntry::stableObjectKey)
            addAll(plan.removedStableObjectKeys)
        }
        val retryWorkingSet = withContext(backing.ioDispatcher) {
            SafRetryPlanningLoader.load(
                sourceIdentity = token.sourceIdentity,
                activationEpoch = token.activationEpoch,
                nowMs = nowMs,
                unknownCandidates = unknownCandidatesForRetry,
                cleanupCandidateStableObjectKeys = retryCleanupCandidateKeys,
                allowUnknownFingerprintVerify = allowUnknownFingerprintVerify,
                loadDueObjectRetries = { limit ->
                    backing.libraryStore.loadDueRetryItems(
                        sourceIdentity = token.sourceIdentity,
                        retryKind = LibraryRetryKind.OBJECT_PROBE,
                        activationEpoch = token.activationEpoch,
                        nowMs = nowMs,
                        limit = limit,
                    )
                },
                loadByStableObjectKeys = { stableObjectKeys ->
                    backing.libraryStore.loadRetryItemsForStableObjectKeys(
                        token.sourceIdentity,
                        stableObjectKeys,
                    )
                },
            )
        }
        val retryItems = retryWorkingSet.retryItems
        val effectiveProviderAuthority = treeUris.map { it.authority }.distinct().singleOrNull()
        val safPlaybackSnapshotProvider = {
            backing.playbackIoSnapshot().withSafProviderSerialization(effectiveProviderAuthority)
        }
        val mutationBurstHeavyProbeBudget =
            SafAutoProbePlanner.heavyProbeBudgetForMutationBurst(plan)
        val mutationBurstHeavyProbeParallelism =
            SafAutoProbePlanner.heavyProbeParallelismForProvider(effectiveProviderAuthority)
        val probePlan = SafAutoProbePlanner.plan(
            verifyPlan = plan,
            playback = safPlaybackSnapshotProvider(),
            heavyProbeBudget = mutationBurstHeavyProbeBudget,
            heavyProbeParallelism = mutationBurstHeavyProbeParallelism,
            observedEntries = snapshot.entries,
            retryItems = retryItems,
            sourceIdentity = token.sourceIdentity,
            activationEpoch = token.activationEpoch,
            nowMs = nowMs,
            allowUnknownFingerprintVerify = allowUnknownFingerprintVerify,
            alreadyResolvedStableObjectKeys = alreadyResolvedAudioKeys,
            preselectedUnknownFingerprintVerify =
                retryWorkingSet.preselectedUnknownFingerprintVerify,
            unknownFingerprintDueCountOverride = retryWorkingSet.unknownFingerprintDueCount,
        )
        val metadataWorkKeys =
            (plan.added + plan.changed + plan.unknownFingerprint)
                .mapTo(hashSetOf(), com.mica.music.data.scanner.SafTreeMetadataEntry::stableObjectKey)
        val unchangedProbeCount =
            probePlan.objects.count { it.stableObjectKey !in metadataWorkKeys }
        backing.hasPlaybackDeferredAutoWork = probePlan.deferred.isNotEmpty()
        val currentSongs = backing.songs
        val currentRelationFolders = currentSongs.asSequence()
            .filter { it.videoCoverUri != null || it.musicVideoUri != null }
            .mapTo(linkedSetOf(), Song::folderPath)
        val changedVideoFolders = if (targetedInitialFolderPaths != null) {
            safShadowVideoInventory.changedFoldersWithin(
                files = snapshot.videoCovers,
                folderPaths = targetedInitialFolderPaths.orEmpty(),
            )
        } else {
            safShadowVideoInventory.changedFolders(
                files = snapshot.videoCovers,
                conservativeFoldersWhenUnseeded = currentRelationFolders,
            )
        }
        val audioWorkEntries = probePlan.objects.map(SafAutoProbeObjectPlan::entry)
        val observedVideoFolders =
            snapshot.videoCovers.mapTo(linkedSetOf(), com.mica.music.data.scanner.VideoCoverFile::folderPath)
        val relationPotentialFolders = SafShadowRelationRematcher.potentialAffectedFolders(
            currentSongs = currentSongs,
            audioWorkEntries = audioWorkEntries,
            removedStableObjectKeys = plan.removedStableObjectKeys,
            changedVideoFolderPaths = changedVideoFolders,
            observedVideoFolderPaths = observedVideoFolders,
        )

        var execution = SafShadowProbeExecutionResult()
        if (probePlan.ready.isNotEmpty() || probePlan.budgetDeferred.isNotEmpty()) {
            execution = withContext(backing.ioDispatcher) {
                backing.safShadowProbeRuntime.execute(
                    SafShadowProbeRequest(
                        probePlan = probePlan,
                        scanOptions = LibraryScanSettings.scanOptions(backing.context),
                        currentSongs = currentSongs,
                        playbackSnapshotProvider = safPlaybackSnapshotProvider,
                    ),
                )
            }
            if (execution.playbackDeferredKeys.isNotEmpty()) {
                backing.hasPlaybackDeferredAutoWork = true
            }
        }

        val postValidationFolderPaths = buildSet {
            execution.provisionalSongsByStableObjectKey.values
                .mapTo(this, Song::folderPath)
            addAll(relationPotentialFolders)
        }
        val requiresPostValidation = postValidationFolderPaths.isNotEmpty()
        val postSnapshot = if (requiresPostValidation) {
            val observed = try {
                withContext(backing.ioDispatcher) {
                    backing.libraryScanner.observeFoldersMetadataTargets(
                        treeUris = treeUris,
                        folderPaths = postValidationFolderPaths,
                    )
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                val detail = "post-metadata-walk:" +
                    error.javaClass.simpleName + ":" +
                    error.message.orEmpty().ifBlank { "no-message" }
                val failure = safProviderDiscoveryBackoff.recordFailure(
                    scopeKey = providerScopeKey,
                    nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                    detail = detail,
                )
                requestSafRetryWake(postCommit, token, publishAuthority, failure.delayMs)
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf shadow discovery-failed request=${operation.requestSequence} " +
                        "phase=post failures=${failure.failureCount} " +
                        "backoffMs=${failure.delayMs} detail=$detail",
                    error,
                )
                return
            }
            val afterPostValidationWalk =
                backing.captureShadowObservationStamp(ScanSource.FOLDER)
            if (afterPostValidationWalk != before) {
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf shadow stale-drop-post-probe request=${operation.requestSequence} " +
                        "dirty=${operation.dirtySequenceAtStart}",
                )
                return
            }
            if (observed.isComplete) {
                val completeState = safProviderDiscoveryBackoff.recordComplete(
                    scopeKey = providerScopeKey,
                    nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                    wallTimeMs = observed.observationStats.wallTimeMs,
                )
                if (completeState.slowSuccess) {
                    DiagnosticLog.event(
                        "LibraryAutoSync",
                        "saf shadow discovery-slow-success request=${operation.requestSequence} " +
                            "phase=post-targeted wallMs=${completeState.wallTimeMs} " +
                            "thresholdMs=${completeState.slowSuccessThresholdMs} " +
                            "cadenceMs=${completeState.cadenceMs} " +
                            "nextAllowedAt=${completeState.nextAllowedAtMs}",
                    )
                }
            } else {
                val failure = safProviderDiscoveryBackoff.recordFailure(
                    scopeKey = providerScopeKey,
                    nowMs = backing.scanEnvironment.elapsedRealtimeMillis(),
                    detail = "post-targeted-incomplete:${observed.failedFolderPaths.sorted()}",
                )
                providerRetryDelayMs = earlierRetryDelay(providerRetryDelayMs, failure.delayMs)
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf shadow discovery-incomplete request=${operation.requestSequence} " +
                        "phase=post-targeted failures=${failure.failureCount} " +
                        "backoffMs=${failure.delayMs} " +
                        "failedFolders=${observed.failedFolderPaths.size}/" +
                        "${observed.requestedFolderPaths.size}",
                )
            }
            observed
        } else {
            null
        }

        val validation = if (postSnapshot != null) {
            SafShadowPostProbeValidator.validate(
                initialSnapshot = snapshot,
                postSnapshot = postSnapshot,
                execution = execution,
            )
        } else {
            SafShadowPostValidationResult(
                resolvedSongsByStableObjectKey = emptyMap(),
                issues = execution.issues,
            )
        }
        val retryPlanNowMs = backing.scanEnvironment.currentTimeMillis()
        val retryableIssueStableObjectKeys = validation.issues.asSequence()
            .filter { issue ->
                when (issue.kind) {
                    SafShadowProbeIssueKind.DRAFT_UNAVAILABLE,
                    SafShadowProbeIssueKind.PROBE_FAILED,
                    SafShadowProbeIssueKind.POST_OBSERVATION_CHANGED,
                    -> true
                    SafShadowProbeIssueKind.PLAYBACK_DEFERRED,
                    SafShadowProbeIssueKind.UNKNOWN_VERIFY_BUDGET_DEFERRED,
                    SafShadowProbeIssueKind.UNVERIFIABLE_FINGERPRINT,
                    -> false
                }
            }
            .map(SafShadowProbeIssue::stableObjectKey)
            .distinct()
            .take(LibraryRetryPaging.DUE_WORK_BUDGET)
            .toList()
        val retryOutcomeItems = if (retryableIssueStableObjectKeys.isEmpty()) {
            emptyList()
        } else {
            withContext(backing.ioDispatcher) {
                backing.libraryStore.loadRetryItemsForStableObjectKeys(
                    token.sourceIdentity,
                    retryableIssueStableObjectKeys,
                )
            }
        }
        val retryItemsForMutation = linkedMapOf<String, LibraryRetryItem>().apply {
            retryItems.forEach { put(it.retryKey, it) }
            retryOutcomeItems.forEach { put(it.retryKey, it) }
        }.values.toList()
        val shadowRetryPlan = SafShadowRetryPlanner.plan(
            sourceIdentity = token.sourceIdentity,
            activationEpoch = token.activationEpoch,
            nowMs = retryPlanNowMs,
            observedEntries = snapshot.entries,
            existingRetryItems = retryItemsForMutation,
            validation = validation,
            authoritativeRemovedStableObjectKeys = plan.removedStableObjectKeys,
        )
        val unknownDebtPlan = SafUnknownFingerprintDebtPlanner.plan(
            sourceIdentity = token.sourceIdentity,
            activationEpoch = token.activationEpoch,
            nowMs = retryPlanNowMs,
            allObservedEntries = snapshot.entries,
            existingRetryItems = retryItemsForMutation,
            probePlan = probePlan,
            execution = execution,
            validation = validation,
            authoritativeRemovedStableObjectKeys = plan.removedStableObjectKeys,
        )

        val provisionalRelations = SafShadowRelationRematcher.rematch(
            snapshot = snapshot,
            currentSongs = currentSongs,
            audioWorkEntries = audioWorkEntries,
            removedStableObjectKeys = plan.removedStableObjectKeys,
            resolvedAudioSongsByStableObjectKey = validation.resolvedSongsByStableObjectKey,
            affectedFolderPaths = relationPotentialFolders,
        )
        val relationValidation = if (postSnapshot != null) {
            SafShadowRelationPostValidator.validate(
                initialSnapshot = snapshot,
                postSnapshot = postSnapshot,
                provisional = provisionalRelations,
            )
        } else {
            provisionalRelations
        }
        val finalStamp = backing.captureShadowObservationStamp(ScanSource.FOLDER)
        if (finalStamp != before || !before.matchesOperationToken(token)) {
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow stale-drop-pre-publication-plan request=${operation.requestSequence}",
            )
            return
        }
        var publicationPlan = SafAutoSyncPublicationPlanner.plan(
            minDurationMs = LibraryScanSettings.scanOptions(backing.context).minDurationMs,
            sourceIdentity = token.sourceIdentity,
            activationEpoch = token.activationEpoch,
            configFingerprint = token.configFingerprint,
            nowMs = retryPlanNowMs,
            currentSongs = currentSongs,
            snapshot = snapshot,
            verifyPlan = plan,
            probePlan = probePlan,
            validation = validation,
            relationValidation = relationValidation,
            retryPlan = shadowRetryPlan,
            unknownDebtPlan = unknownDebtPlan,
            excludedStableObjectKeys = excludedStableObjectKeys,
        )
        var massDeletionVerification: SafIndependentMissingVerificationResult? = null
        var massDeletionRetryPlan = SafMassDeletionRetryPlan()
        var massDeletionRetryExisting: LibraryRetryItem? = null
        var massDeletionVerificationDue = false
        val massDeletionDiscoveryComplete =
            snapshot.discoveryReport.isComplete(DiscoveryPartitions.SAF_TREE)
        // Every publishing pass evaluates the durable confirmation debt, not only quarantined or
        // RETRY_DUE passes: a pass that observes no quarantine is exactly the evidence that a
        // previously persisted cursor (implicit "confirmed missing" proof) is stale and must go.
        if (publishAuthority) {
            massDeletionRetryExisting = withContext(backing.ioDispatcher) {
                backing.libraryStore.loadRetryItemsForStableObjectKeys(
                    sourceIdentity = token.sourceIdentity,
                    stableObjectKeys = listOf(LibraryRetryKey.SAF_MASS_DELETION_STABLE_OBJECT_KEY),
                )
            }.let(SafMassDeletionConfirmationPlanner::selectExisting)
            val afterRetryLoad = backing.captureShadowObservationStamp(ScanSource.FOLDER)
            if (afterRetryLoad != before || !before.matchesOperationToken(token)) {
                DiagnosticLog.event(
                    "LibraryAutoSync",
                    "saf auto stale-drop-mass-delete-debt-load request=${operation.requestSequence}",
                )
                return
            }
            massDeletionVerificationDue =
                massDeletionDiscoveryComplete &&
                    publicationPlan.quarantineReason != null &&
                    SafMassDeletionConfirmationPlanner.isDueFor(
                        existing = massDeletionRetryExisting,
                        activationEpoch = token.activationEpoch,
                        removedStableObjectKeys = plan.removedStableObjectKeys,
                        nowMs = retryPlanNowMs,
                    )

            if (massDeletionVerificationDue) {
                val removedSongs = currentSongs.filter { song ->
                    song.id in plan.removedStableObjectKeys
                }
                val confirmationCursor = SafMassDeletionConfirmationPlanner.continuationCursor(
                    existing = massDeletionRetryExisting,
                    activationEpoch = token.activationEpoch,
                    removedStableObjectKeys = plan.removedStableObjectKeys,
                )
                massDeletionVerification = withContext(backing.ioDispatcher) {
                    backing.libraryScanner.verifyFoldersObjectsMissing(
                        treeUris = treeUris,
                        songs = removedSongs,
                        startCursor = confirmationCursor,
                        budget = SafMissingVerificationBudget.Default,
                    )
                }
                val afterIndependentVerify = backing.captureShadowObservationStamp(ScanSource.FOLDER)
                if (afterIndependentVerify != before || !before.matchesOperationToken(token)) {
                    DiagnosticLog.event(
                        "LibraryAutoSync",
                        "saf auto stale-drop-mass-delete-verify request=${operation.requestSequence}",
                    )
                    return
                }

                if (massDeletionVerification.batchSucceeded) {
                    val accumulatedConfirmedMissing =
                        SafMassDeletionConfirmationPlanner.accumulateConfirmedMissingKeys(
                            existing = massDeletionRetryExisting,
                            activationEpoch = token.activationEpoch,
                            removedStableObjectKeys = plan.removedStableObjectKeys,
                            batchVerifiedMissingKeys =
                                massDeletionVerification.verifiedMissingStableObjectKeys,
                        )
                    // Open the destructive gate only when every quarantined key has durable
                    // object-level proof from some successful batch — never from cursor alone.
                    if (
                        !massDeletionVerification.hasMore &&
                        accumulatedConfirmedMissing.containsAll(plan.removedStableObjectKeys)
                    ) {
                        publicationPlan = SafAutoSyncPublicationPlanner.plan(
                            minDurationMs = LibraryScanSettings.scanOptions(backing.context).minDurationMs,
                            sourceIdentity = token.sourceIdentity,
                            activationEpoch = token.activationEpoch,
                            configFingerprint = token.configFingerprint,
                            nowMs = retryPlanNowMs,
                            currentSongs = currentSongs,
                            snapshot = snapshot,
                            verifyPlan = plan,
                            probePlan = probePlan,
                            validation = validation,
                            relationValidation = relationValidation,
                            retryPlan = shadowRetryPlan,
                            unknownDebtPlan = unknownDebtPlan,
                            excludedStableObjectKeys = excludedStableObjectKeys,
                            independentlyVerifiedMissingKeys = accumulatedConfirmedMissing,
                        )
                    }
                }
            }

            massDeletionRetryPlan = SafMassDeletionConfirmationPlanner.plan(
                sourceIdentity = token.sourceIdentity,
                activationEpoch = token.activationEpoch,
                nowMs = retryPlanNowMs,
                discoveryComplete = massDeletionDiscoveryComplete,
                quarantineReason = publicationPlan.quarantineReason,
                removedStableObjectKeys = plan.removedStableObjectKeys,
                existing = massDeletionRetryExisting,
                observedPresentStableObjectKeys = snapshot.entries
                    .mapTo(linkedSetOf(), com.mica.music.data.scanner.SafTreeMetadataEntry::stableObjectKey),
                verification = massDeletionVerification,
            )
            publicationPlan = publicationPlan.withMassDeletionRetryPlan(massDeletionRetryPlan)
        }
        val unresolvedAudioResourceKeys = audioWorkEntries.asSequence()
            .filter {
                it.fingerprintReliability ==
                    com.mica.music.data.scanner.SafFingerprintReliability.UNKNOWN
            }
            .mapTo(linkedSetOf(), com.mica.music.data.scanner.SafTreeMetadataEntry::stableObjectKey)

        val publicationResult = if (publishAuthority) {
            publicationAuthority.publishSafPlan(
                token = token,
                scanStartSnapshot = currentSongs,
                plan = publicationPlan,
            )
        } else {
            null
        }
        if (publishAuthority && publicationResult == null) {
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf auto stale-drop-publication request=${operation.requestSequence}",
            )
            return
        }

        val trackersAccepted = backing.withCurrentOperationIfCurrent(token) {
            if (targetedInitialFolderPaths != null) {
                if (changedVideoFolders.isNotEmpty()) {
                    safShadowVideoInventory.acceptFolders(
                        files = snapshot.videoCovers,
                        folderPaths = relationValidation.resolvedFolderPaths,
                    )
                }
            } else if (changedVideoFolders.isEmpty()) {
                safShadowVideoInventory.seedIfAbsent(snapshot.videoCovers)
            } else {
                safShadowVideoInventory.acceptFolders(
                    files = snapshot.videoCovers,
                    folderPaths = relationValidation.resolvedFolderPaths,
                )
            }
            safShadowCanonicalProjection.recordDelta(
                verifyPlan = plan,
                resolvedSongsByStableObjectKey = validation.resolvedSongsByStableObjectKey,
                resolvedRelationSongsByStableObjectKey =
                    relationValidation.resolvedSongsByStableObjectKey,
                unresolvedRelationStableObjectKeys =
                    relationValidation.unresolvedStableObjectKeys,
                unresolvedAudioResourceStableObjectKeys = unresolvedAudioResourceKeys,
                audioWorkEntries = audioWorkEntries,
            )
        }
        if (trackersAccepted == null) {
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf ${if (publishAuthority) "auto" else "shadow"} " +
                    "stale-drop-tracker request=${operation.requestSequence}",
            )
            return
        }

        if (publishAuthority && publicationResult != null) {
            postCommit.requestArtworkHydration(publicationPlan.artworkHydrationSongIds)
        }

        val ledgerRetryDelayMs = if (publishAuthority) {
            withContext(backing.ioDispatcher) {
                backing.libraryStore.loadNextRetryAtMsAfter(
                    sourceIdentity = token.sourceIdentity,
                    activationEpoch = token.activationEpoch,
                    afterMs = retryPlanNowMs,
                )
            }?.let { nextRetryAtMs ->
                (nextRetryAtMs - retryPlanNowMs).coerceAtLeast(0L)
            }
        } else {
            null
        }
        val massDeletionContinuationFallbackDelayMs =
            if (massDeletionRetryPlan.requestBudgetContinuation && !scheduleBudgetContinuation) 0L else null
        val nextRetryWakeDelayMs = earlierRetryDelay(
            earlierRetryDelay(providerRetryDelayMs, ledgerRetryDelayMs),
            massDeletionContinuationFallbackDelayMs,
        )
        val retryWakeRequested = if (publishAuthority) {
            requestSafRetryWake(postCommit, token, publishAuthority = true, delayMs = nextRetryWakeDelayMs)
        } else {
            false
        }
        val retryWakeScheduled = nextRetryWakeDelayMs != null && retryWakeRequested

        val hasNonUnknownBudgetDebt = probePlan.budgetDeferred.any { objectPlan ->
            objectPlan.reasons.any {
                it != SafAutoProbeReason.UNKNOWN_FINGERPRINT_VERIFY
            }
        }
        val pureUnknownContinuationShadowHeld =
            !publishAuthority &&
            probePlan.shouldRequestBudgetContinuation(execution) &&
                !hasNonUnknownBudgetDebt
        val safBudgetContinuationNeeded =
            probePlan.shouldRequestBudgetContinuation(execution) ||
                massDeletionRetryPlan.requestBudgetContinuation
        val budgetContinuationRequested =
            scheduleBudgetContinuation &&
                (publishAuthority || hasNonUnknownBudgetDebt) &&
                safBudgetContinuationNeeded &&
                backing.isCurrentOperationToken(token) &&
                requestSafBudgetContinuation(postCommit)
        val issueKinds = validation.issues
            .groupingBy(SafShadowProbeIssue::kind)
            .eachCount()
            .entries
            .sortedBy { it.key.name }
            .joinToString(",") { (kind, count) -> "${kind.name}:$count" }
            .ifBlank { "none" }
        DiagnosticLog.event(
            "LibraryAutoSync",
            "saf ${if (publishAuthority) "auto" else "shadow"} verify " +
                "request=${operation.requestSequence} " +
                "entries=${snapshot.entries.size} " +
                "added=${plan.added.size} changed=${plan.changed.size} " +
                "unknownFingerprint=${plan.unknownFingerprint.size} " +
                "unknownDue=${probePlan.unknownFingerprintDueCount} " +
                "unknownSelected=${probePlan.unknownFingerprintSelectedCount} " +
                "unknownNotDue=${probePlan.unknownFingerprintNotDueCount} " +
                "unknownSuppressedByCause=${probePlan.unknownFingerprintSuppressedByCauseCount} " +
                "unknownBudgetDeferred=${probePlan.unknownFingerprintDeferredByBudgetCount} " +
                "unknownDebtUpserts=${unknownDebtPlan.retryUpserts.size} " +
                "unknownDebtDeletes=${unknownDebtPlan.retryDeleteKeys.size} " +
                "unknownStrongVerified=${unknownDebtPlan.strongVerifiedCount} " +
                "unknownVerifyWallMs=${execution.unknownVerifyWallTimeMs} " +
                "unknownVerifyWallBudgetMs=$UNKNOWN_VERIFY_WALL_TIME_BUDGET_MS " +
                "unknownDebtShadowOnly=${!publishAuthority} " +
                "probePreviouslyResolved=${alreadyResolvedAudioKeys.size} " +
                "heavyProbeBudget=$mutationBurstHeavyProbeBudget " +
                "heavyProbeBudgetDeferred=${probePlan.budgetDeferred.size} " +
                "dueRetries=${probePlan.dueRetryCount} " +
                "retryMissingObservation=${probePlan.retryMissingObservationCount} " +
                "removed=${plan.removedStableObjectKeys.size} " +
                "removalSuppressed=${plan.removalSuppressedCount} " +
                "unchanged=${plan.unchangedCount} " +
                "probeReady=${probePlan.ready.size} probeDeferred=${probePlan.deferred.size} " +
                "probeAttempted=${execution.attemptedCount} " +
                "probeResolved=${validation.resolvedSongsByStableObjectKey.size} " +
                "probeIssues=${validation.issues.size} issueKinds=$issueKinds " +
                "retryPlanUpserts=${shadowRetryPlan.retryUpserts.size} " +
                "retryPlanDeletes=${shadowRetryPlan.retryDeleteKeys.size} " +
                "retryPlanIgnoredIssues=${shadowRetryPlan.ignoredIssueCount} " +
                "retryPlanShadowOnly=${!publishAuthority} " +
                "retryWakeDelayMs=${nextRetryWakeDelayMs ?: -1L} " +
                "retryWakeScheduled=$retryWakeScheduled " +
                "videoInventoryChangedFolders=${changedVideoFolders.size} " +
                "relationFolders=${relationPotentialFolders.size} " +
                "relationResolved=${relationValidation.resolvedSongsByStableObjectKey.size} " +
                "relationIssues=${relationValidation.issues.size} " +
                "publicationPlanAdded=${publicationPlan.visibleDelta.addedIds.size} " +
                "publicationPlanUpdated=${publicationPlan.visibleDelta.updatedIds.size} " +
                "publicationPlanRemoved=${publicationPlan.visibleDelta.removedStableObjectKeys.size} " +
                "publicationPlanLyrics=${publicationPlan.lyricsToStage.size} " +
                "publicationPlanRetryUpserts=${publicationPlan.autoSyncStateMutation.retryUpserts.size} " +
                "publicationPlanRetryDeletes=${publicationPlan.autoSyncStateMutation.retryDeleteKeys.size} " +
                "publicationPlanCheckpoint=${publicationPlan.checkpointIncluded} " +
                "publicationPlanQuarantine=${publicationPlan.quarantineReason ?: "none"} " +
                "massDeleteVerifyDue=$massDeletionVerificationDue " +
                "massDeleteVerifyMissing=${massDeletionVerification?.verifiedMissingStableObjectKeys?.size ?: 0} " +
                "massDeleteVerifyPresent=${massDeletionVerification?.presentStableObjectKeys?.size ?: 0} " +
                "massDeleteVerifyIndeterminate=${massDeletionVerification?.indeterminateStableObjectKeys?.size ?: 0} " +
                "massDeleteVerifyQueries=${massDeletionVerification?.providerQueryCount ?: 0} " +
                "massDeleteVerifyWallMs=${massDeletionVerification?.wallTimeMs ?: 0L} " +
                "massDeleteVerifyNextCursor=${massDeletionVerification?.nextCursor ?: massDeletionRetryExisting?.continuationCursor ?: 0} " +
                "massDeleteVerifyHasMore=${massDeletionVerification?.hasMore ?: false} " +
                "massDeleteVerifyBudgetExhausted=${massDeletionVerification?.budgetExhausted ?: false} " +
                "massDeleteRetryAttempt=${massDeletionRetryPlan.retryUpserts.singleOrNull()?.attemptCount ?: massDeletionRetryExisting?.attemptCount ?: 0} " +
                "massDeleteRetryCursor=${massDeletionRetryPlan.retryUpserts.singleOrNull()?.continuationCursor ?: massDeletionRetryExisting?.continuationCursor ?: 0} " +
                "massDeleteRetryDelayMs=${massDeletionRetryPlan.nextRetryDelayMs ?: -1L} " +
                "publicationPlanShadowOnly=${!publishAuthority} " +
                "publicationCommitted=${publicationResult != null} " +
                "postWalk=${postSnapshot != null} " +
                "initialTargeted=${targetedInitialFolderPaths != null} " +
                "initialTargetFolders=${targetedInitialFolderPaths?.size ?: 0} " +
                "metadataWalkMs=${snapshot.observationStats.wallTimeMs} " +
                "providerQueries=${snapshot.observationStats.providerQueryCount} " +
                "providerDirectQueries=${snapshot.observationStats.directQueryCount} " +
                "providerFallbackListings=${snapshot.observationStats.fallbackListingCount} " +
                "postMetadataWalkMs=${postSnapshot?.observationStats?.wallTimeMs ?: 0L} " +
                "postProviderQueries=${postSnapshot?.observationStats?.providerQueryCount ?: 0} " +
                "postTargetFolders=${postSnapshot?.requestedFolderPaths?.size ?: 0} " +
                "postFailedFolders=${postSnapshot?.failedFolderPaths?.size ?: 0} " +
                "totalProviderQueries=" +
                "${snapshot.observationStats.providerQueryCount + (postSnapshot?.observationStats?.providerQueryCount ?: 0)} " +
                "unchangedProbeCount=$unchangedProbeCount " +
                "probeParallelism=${probePlan.heavyProbeParallelism} " +
                "budgetContinuationRequested=$budgetContinuationRequested " +
                "pureUnknownContinuationShadowHeld=$pureUnknownContinuationShadowHeld " +
                "completeness=${snapshot.discoveryReport.aggregate} " +
                "metadataNoOp=${plan.isNoOp} probeNoOp=${probePlan.isNoOp}",
        )
    }

    private data class TargetedInitialAttempt(
        val snapshot: SafTreeMetadataSnapshot? = null,
        val folderPaths: Set<String>? = null,
        val fallbackReason: String? = null,
    )

    private suspend fun tryTargetedInitialDiscovery(
        treeUris: List<android.net.Uri>,
        requestSequence: Long,
        request: LibraryOperationRequest.AutoSync,
        eligible: Boolean,
    ): TargetedInitialAttempt {
        if (!eligible) return TargetedInitialAttempt()
        if (!safShadowVideoInventory.hasBaseline()) {
            return TargetedInitialAttempt(fallbackReason = "video-baseline-unseeded")
        }

        val folderPaths = try {
            withContext(backing.ioDispatcher) {
                backing.libraryScanner.resolveFoldersPathsForMediaStoreUris(
                    treeUris = treeUris,
                    mediaStoreUris = request.mediaStoreUriHints,
                )
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            null
        }
        if (folderPaths.isNullOrEmpty()) {
            return TargetedInitialAttempt(fallbackReason = "hint-unresolved")
        }

        val targeted = try {
            withContext(backing.ioDispatcher) {
                backing.libraryScanner.observeFoldersMetadataTargetsForInitialSync(
                    treeUris = treeUris,
                    folderPaths = folderPaths,
                )
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            return TargetedInitialAttempt(
                fallbackReason = "target-observation-${error.javaClass.simpleName}",
            )
        }

        val composed = SafTargetedInitialSnapshotComposer.compose(
            currentSongs = backing.songs,
            targeted = targeted,
            targetFolderPaths = folderPaths,
        ) ?: return TargetedInitialAttempt(fallbackReason = "target-observation-incomplete")

        DiagnosticLog.event(
            "LibraryAutoSync",
            "saf initial-targeted request=$requestSequence " +
                "hints=${request.mediaStoreUriHints.size} " +
                "folders=${folderPaths.size} " +
                "queries=${composed.observationStats.providerQueryCount} " +
                "wallMs=${composed.observationStats.wallTimeMs}",
        )
        return TargetedInitialAttempt(
            snapshot = composed,
            folderPaths = folderPaths,
        )
    }

    private fun requestSafRetryWake(
        postCommit: AutoSyncPostCommitCollector,
        token: LibraryOperationToken,
        publishAuthority: Boolean,
        delayMs: Long?,
    ): Boolean {
        if (!publishAuthority) return false
        postCommit.requestRetryWake(
            cause = LibraryOperationCause.SAF_RETRY_DUE,
            delayMs = delayMs,
            sourceIdentity = token.sourceIdentity,
            activationEpoch = token.activationEpoch,
        )
        return true
    }

    private fun requestSafBudgetContinuation(
        postCommit: AutoSyncPostCommitCollector,
    ): Boolean {
        postCommit.requestAutoContinuation(LibraryOperationCause.SAF_BUDGET_CONTINUATION)
        return true
    }

    private fun earlierRetryDelay(
        first: Long?,
        second: Long?,
    ): Long? = when {
        first == null -> second
        second == null -> first
        else -> minOf(first, second)
    }

}

private const val SAF_PROVIDER_RESELECT_FAILURE_THRESHOLD = 3

internal fun logSafShadowCanonicalProjection(
    requestSequence: Long,
    result: SafShadowCanonicalProjectionGateResult,
) {
    when (result) {
        is SafShadowCanonicalProjectionGateResult.BaselineEstablished ->
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow projection-baseline request=${requestSequence} " +
                    "songs=${result.songCount}",
            )

        is SafShadowCanonicalProjectionGateResult.ContextReset ->
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow projection-context-reset request=${requestSequence} " +
                    "activation=${result.previous.activationEpoch}->${result.current.activationEpoch} " +
                    "sourceChanged=" +
                    "${result.previous.sourceIdentityStorageKey != result.current.sourceIdentityStorageKey} " +
                    "configChanged=" +
                    "${result.previous.configFingerprint != result.current.configFingerprint} " +
                    "songs=${result.songCount}",
            )

        is SafShadowCanonicalProjectionGateResult.Compared -> {
            val equivalence = result.equivalence
            val unresolvedAspects =
                equivalence.projection.unresolvedAspectsByStableObjectKey.values
                    .flatten()
                    .groupingBy { it }
                    .eachCount()
                    .toSortedMap(compareBy { it.name })
                    .entries
                    .joinToString(separator = ",") { (aspect, count) ->
                        "${aspect.name}:$count"
                    }
                    .ifBlank { "none" }
            val diffAspects = equivalence.diff.changes
                .flatMap { it.aspects }
                .groupingBy { it }
                .eachCount()
                .toSortedMap(compareBy { it.name })
                .entries
                .joinToString(separator = ",") { (aspect, count) ->
                    "${aspect.name}:$count"
                }
                .ifBlank { "none" }
            val diffDetails = equivalence.diff.changes.take(4).joinToString(";") { change ->
                val projected = equivalence.projection.snapshot
                    .songsByStableObjectKey[change.stableObjectKey]
                val expected = equivalence.expected
                    .songsByStableObjectKey[change.stableObjectKey]
                "${change.stableObjectKey}:${change.aspects.joinToString("+") { it.name }}:" +
                    "pDateAdded=${projected?.dateAddedMs}:eDateAdded=${expected?.dateAddedMs}"
            }.ifBlank { "none" }
            DiagnosticLog.event(
                "LibraryAutoSync",
                "saf shadow projection-compare request=$requestSequence " +
                    "diff=${equivalence.diff.changes.size} " +
                    "diffAspects=$diffAspects " +
                    "diffDetails=$diffDetails " +
                    "unresolvedObjects=" +
                    "${equivalence.projection.unresolvedAspectsByStableObjectKey.size} " +
                    "fullyEquivalent=${equivalence.fullyEquivalent} " +
                    "unresolvedAspects=$unresolvedAspects",
            )
        }
    }
}
