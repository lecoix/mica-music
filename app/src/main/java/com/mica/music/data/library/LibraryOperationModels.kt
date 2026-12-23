package com.mica.music.data.library

import android.content.Context
import com.mica.music.R
import com.mica.music.data.AlbumArtRepairPlan
import com.mica.music.data.ScanSource

internal enum class LibraryOperationMode {
    FULL,
    AUTO_SYNC,
    TARGETED_REFRESH,
    ARTWORK_REPAIR,
}

internal data class LibraryScanSideEffectPolicy(
    val ownsGlobalLyricsMaintenance: Boolean,
    val publishUserScanMetadata: Boolean,
    val runAlbumArtMaintenance: Boolean,
    val prefetchVideoCoverPosters: Boolean,
    val clearTransientScanCache: Boolean,
) {
    companion object {
        fun forMode(mode: LibraryOperationMode): LibraryScanSideEffectPolicy =
            when (mode) {
                LibraryOperationMode.FULL -> LibraryScanSideEffectPolicy(
                    ownsGlobalLyricsMaintenance = true,
                    publishUserScanMetadata = true,
                    runAlbumArtMaintenance = true,
                    prefetchVideoCoverPosters = true,
                    clearTransientScanCache = true,
                )
                LibraryOperationMode.TARGETED_REFRESH -> LibraryScanSideEffectPolicy(
                    ownsGlobalLyricsMaintenance = false,
                    publishUserScanMetadata = false,
                    runAlbumArtMaintenance = false,
                    prefetchVideoCoverPosters = false,
                    clearTransientScanCache = true,
                )
                LibraryOperationMode.AUTO_SYNC -> LibraryScanSideEffectPolicy(
                    ownsGlobalLyricsMaintenance = false,
                    publishUserScanMetadata = false,
                    runAlbumArtMaintenance = false,
                    prefetchVideoCoverPosters = false,
                    clearTransientScanCache = false,
                )
                LibraryOperationMode.ARTWORK_REPAIR -> LibraryScanSideEffectPolicy(
                    ownsGlobalLyricsMaintenance = false,
                    publishUserScanMetadata = false,
                    runAlbumArtMaintenance = false,
                    prefetchVideoCoverPosters = false,
                    clearTransientScanCache = false,
                )
            }
    }
}

internal enum class LibraryOperationCause {
    INITIAL_SCAN,
    USER_RESCAN,
    SOURCE_SWITCH,
    MEDIASTORE_AUDIO_DIRTY,
    MEDIASTORE_FILES_DIRTY,
    MEDIA_SCANNER_FINISHED,
    STORAGE_CHANGED,
    FOREGROUND_CATCH_UP,
    PLAYBACK_IO_RELEASE,
    DEVICE_RETRY_DUE,
    SAF_TREE_DIRTY,
    SAF_PERIODIC_VERIFY,
    SAF_BUDGET_CONTINUATION,
    SAF_RETRY_DUE,
    TAG_EDITOR_RETURN,
    AUTO_ARTWORK_HYDRATE,
    LOCAL_USER_DELETE,
    ARTWORK_REPAIR,
}

internal enum class LibraryIntentState {
    UNINITIALIZED,
    ACTIVE,
    CLEARED_BY_USER,
}

internal enum class LibraryAccessState {
    AVAILABLE,
    TEMP_UNAVAILABLE,
    PERMISSION_REQUIRED,
}

internal fun safProviderReselectRequiredError(context: Context): String =
    context.getString(R.string.scan_error_saf_provider_reselect)

internal data class SourceIdentityKey(
    val source: ScanSource,
    val stableIdentity: String,
) {
    init {
        require(stableIdentity.isNotBlank())
    }

    fun storageKey(): String = "${source.storageValue}|$stableIdentity"

    fun folderTreeUris(): List<String> {
        if (source != ScanSource.FOLDER) return emptyList()
        return when {
            stableIdentity.startsWith(MULTI_FOLDER_PREFIX) ->
                stableIdentity.removePrefix(MULTI_FOLDER_PREFIX)
                    .split('\n')
                    .map(String::trim)
                    .filter(String::isNotBlank)
            stableIdentity.startsWith(FOLDER_PREFIX) ->
                listOfNotNull(
                    stableIdentity.removePrefix(FOLDER_PREFIX).takeIf(String::isNotBlank),
                )
            else -> emptyList()
        }
    }

    fun folderTreeUriOrNull(): String? = folderTreeUris().firstOrNull()

    /**
     * Whether user exclusions recorded under [other] apply when scanning this source.
     *
     * For DEVICE sources this requires exact identity equality. For SAF FOLDER sources, adding or
     * removing folders or collapsing parent/child trees changes [stableIdentity] while retaining
     * overlapping SAF documents, so any overlapping tree set shares user exclusions while disjoint
     * SAF trees remain isolated.
     */
    fun sharesExclusionScopeWith(other: SourceIdentityKey): Boolean {
        if (source != other.source) return false
        if (stableIdentity == other.stableIdentity) return true
        if (source != ScanSource.FOLDER) return false
        val ours = folderTreeUris()
        val theirs = other.folderTreeUris()
        if (ours.isEmpty() || theirs.isEmpty()) return false
        return ours.any { ourUri ->
            theirs.any { theirUri ->
                ourUri == theirUri ||
                    com.mica.music.data.LibraryFolderSet.coversTree(ourUri, theirUri) ||
                    com.mica.music.data.LibraryFolderSet.coversTree(theirUri, ourUri)
            }
        }
    }

    companion object {
        private const val FOLDER_PREFIX = "saf:"
        private const val MULTI_FOLDER_PREFIX = "saf-multi:"
        private const val DEVICE_STABLE_IDENTITY = "mediastore:external"

        fun device(): SourceIdentityKey =
            SourceIdentityKey(ScanSource.DEVICE, DEVICE_STABLE_IDENTITY)

        fun folder(treeUri: String): SourceIdentityKey =
            SourceIdentityKey(ScanSource.FOLDER, "$FOLDER_PREFIX$treeUri")

        fun folders(treeUris: Collection<String>): SourceIdentityKey? {
            val normalized = treeUris
                .asSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
                .sorted()
                .toList()
            return when (normalized.size) {
                0 -> null
                1 -> folder(normalized.first())
                else -> SourceIdentityKey(
                    ScanSource.FOLDER,
                    "$MULTI_FOLDER_PREFIX${normalized.joinToString("\n")}",
                )
            }
        }
    }
}

internal data class SourceActivation(
    val sourceIdentity: SourceIdentityKey,
    val activationEpoch: Long,
)

internal data class LibrarySourceState(
    val active: SourceActivation? = null,
    val pendingTransition: SourceActivation? = null,
)

internal data class PersistedLibraryState(
    val intent: LibraryIntentState = LibraryIntentState.UNINITIALIZED,
    val access: LibraryAccessState = LibraryAccessState.AVAILABLE,
    val sourceState: LibrarySourceState = LibrarySourceState(),
    val configFingerprint: String = "",
)

internal data class LibraryShadowObservationStamp(
    val libraryGeneration: Int,
    val sourceActivation: SourceActivation,
    val configFingerprint: String,
    val shadowAuthorityRevision: Long,
    val intent: LibraryIntentState,
    val access: LibraryAccessState,
)
internal data class LibraryOperationToken(
    val libraryGeneration: Int,
    val requestSequence: Long,
    val dirtySequenceAtStart: Long,
    val mode: LibraryOperationMode,
    val cause: LibraryOperationCause,
    val sourceIdentity: SourceIdentityKey,
    val activationEpoch: Long,
    val configFingerprint: String,
    val catalogRevisionAtStart: Long,
    val presentationRevisionAtStart: Long,
    val autoSyncGateEnforced: Boolean = false,
)

internal data class ScheduledLibraryOperation(
    val request: LibraryOperationRequest,
    val requestSequence: Long,
    val dirtySequenceAtStart: Long,
)

internal enum class LibraryRetryKind {
    OBJECT_PROBE,
    DISCOVERY_PARTITION,
    UNKNOWN_FINGERPRINT_VERIFY,
}

internal data class LibrarySyncCheckpoint(
    val sourceIdentity: SourceIdentityKey,
    val partitionKey: String,
    val providerVersion: String,
    val generation: Long,
    val configFingerprint: String,
    val lastSuccessfulAutoSyncAtMs: Long,
)

internal data class LibraryRetryItem(
    val sourceIdentity: SourceIdentityKey,
    val retryKey: String,
    val activationEpoch: Long?,
    val stableObjectKey: String,
    val observedFingerprint: String,
    val retryKind: LibraryRetryKind,
    val failureKind: String,
    val attemptCount: Int,
    val nextRetryAtMs: Long,
    val continuationCursor: Int = 0,
    /** Durable object-level missing proof accumulated across confirmation batches. */
    val confirmedMissingKeysPayload: String = "",
) {
    init {
        require(continuationCursor >= 0)
    }
}

internal data class LibraryAutoSyncStateMutation(
    val sourceIdentity: SourceIdentityKey,
    val checkpoints: List<LibrarySyncCheckpoint> = emptyList(),
    val checkpointDeleteKeys: Set<String> = emptySet(),
    val retryUpserts: List<LibraryRetryItem> = emptyList(),
    val retryDeleteKeys: Set<String> = emptySet(),
) {
    init {
        require(checkpoints.all { it.sourceIdentity == sourceIdentity })
        require(retryUpserts.all { it.sourceIdentity == sourceIdentity })
    }
}

internal enum class LyricsStagingMode {
    FULL_REPLACE,
    EXTERNAL_ONLY,
}

internal data class LibraryFollowupOutboxItem(
    val eventId: String,
    val libraryRevision: Long,
    val action: String,
    val sourceIdentity: SourceIdentityKey,
    val activationEpoch: Long?,
    val stableObjectKey: String,
    val evidenceRevision: String,
    val removalReason: MembershipRemovalReason,
    val payload: String,
    val createdAtMs: Long,
)

internal data class LibraryConfirmedMissingFollowup(
    val item: LibraryFollowupOutboxItem,
    val songId: String,
)

internal data class LibraryUserExclusion(
    val sourceIdentity: SourceIdentityKey,
    val stableObjectKey: String,
    val exclusionRevision: Long,
    val createdAtMs: Long,
)

internal enum class MembershipRemovalReason {
    CONFIRMED_MISSING,
    FILTERED_OUT,
    TRASHED,
    SOURCE_REPLACED,
    USER_EXCLUDED,
    UNAVAILABLE,
}

internal data class MembershipChange(
    val stableObjectKey: String,
    val songId: String?,
    val reason: MembershipRemovalReason,
    val evidenceRevision: String,
    val sourceIdentity: SourceIdentityKey,
)

internal data class LibraryChangeSet(
    val libraryRevision: Long,
    val cause: LibraryOperationCause,
    val addedIds: Set<String>,
    val updatedIds: Set<String>,
    val membershipChanges: List<MembershipChange>,
)

internal sealed interface LibraryOperationRequest {
    val mode: LibraryOperationMode
    val cause: LibraryOperationCause

    data object Rescan : LibraryOperationRequest {
        override val mode = LibraryOperationMode.FULL
        override val cause = LibraryOperationCause.USER_RESCAN
    }

    data object ScanDeviceWide : LibraryOperationRequest {
        override val mode = LibraryOperationMode.FULL
        override val cause = LibraryOperationCause.USER_RESCAN
    }

    data object ScanLibraryFolder : LibraryOperationRequest {
        override val mode = LibraryOperationMode.FULL
        override val cause = LibraryOperationCause.USER_RESCAN
    }

    data class TargetedRefresh(
        val songIds: Set<String>,
        override val cause: LibraryOperationCause = LibraryOperationCause.TAG_EDITOR_RETURN,
    ) : LibraryOperationRequest {
        override val mode = LibraryOperationMode.TARGETED_REFRESH
    }

    data class ArtworkRepair(
        val plan: AlbumArtRepairPlan,
    ) : LibraryOperationRequest {
        override val mode = LibraryOperationMode.ARTWORK_REPAIR
        override val cause = LibraryOperationCause.ARTWORK_REPAIR
    }

    data class AutoSync(
        override val cause: LibraryOperationCause,
        val coalescedCauses: Set<LibraryOperationCause> = setOf(cause),
        val mediaStoreUriHints: Set<String> = emptySet(),
        val mediaStoreHintIncomplete: Boolean = false,
    ) : LibraryOperationRequest {
        override val mode = LibraryOperationMode.AUTO_SYNC
    }
}
