package com.mica.music.data.remote

import android.content.Context
import androidx.room.withTransaction
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.local.RemoteSourceEntity
import com.mica.music.data.local.RemoteSelectedTrackEntity
import com.mica.music.data.local.RemoteSmbScopeEntity
import com.mica.music.data.local.RemoteSmbScopeTrackEntity
import com.mica.music.data.local.toEntity
import com.mica.music.data.local.toRemoteSourceInstance
import com.mica.music.data.local.toRemoteTrackSummary
import com.mica.music.data.remote.smb.SmbFolderScope
import com.mica.music.data.remote.smb.SmbFolderIndexRequest
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Persistent owner for remote source definitions and source-scoped catalog snapshots.
 *
 * All source edits and catalog publication are serialized through [mutex]. This is intentional:
 * an HTTP/listing operation may finish after a newer refresh or source edit, but it only reaches
 * storage if its [RemoteOperationToken] is still current for the process owner and its persisted
 * config revision still matches inside the Room transaction.
 */
class RemoteCatalogRepository internal constructor(
    private val database: MicaDatabase,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : RemoteTrackSummaryLookup {
    constructor(context: Context) : this(MicaDatabase.get(context))

    private val sourceDao = database.remoteSourceDao()
    private val trackDao = database.remoteTrackDao()
    private val selectedDao = database.remoteSelectedTrackDao()
    private val smbScopeDao = database.remoteSmbScopeDao()
    private val mutex = Mutex()
    private val owners = LinkedHashMap<String, RemoteSourceOwner>()
    private var metadataRequest = 0L
    private var folderRequestSequence = 0L
    private val folderRequests = mutableMapOf<String, SmbFolderIndexRequest>()

    fun observeSources(): Flow<List<RemoteSourceInstance>> = sourceDao.observe().map { rows ->
        rows.map { it.toRemoteSourceInstance() }
    }

    suspend fun sources(enabledOnly: Boolean = false): List<RemoteSourceInstance> =
        if (enabledOnly) sourceDao.getEnabled().map(RemoteSourceEntity::toRemoteSourceInstance)
        else sourceDao.getAll().map(RemoteSourceEntity::toRemoteSourceInstance)

    suspend fun source(sourceInstanceId: String): RemoteSourceInstance? =
        sourceDao.getById(sourceInstanceId)?.toRemoteSourceInstance()

    suspend fun sourceStatuses(): List<RemoteSourceStatus> = sourceDao.getAll().map { entity ->
        RemoteSourceStatus(
            instance = entity.toRemoteSourceInstance(),
            configRevision = entity.configRevision,
            catalogRevision = entity.catalogRevision,
            catalogConfigRevision = entity.catalogConfigRevision,
            lastSyncAtMs = entity.lastSyncAtMs,
            trackCount = trackDao.countForSource(entity.id),
        )
    }

    suspend fun sourceStatus(sourceInstanceId: String): RemoteSourceStatus? =
        sourceDao.getById(sourceInstanceId)?.let { entity ->
            RemoteSourceStatus(
                instance = entity.toRemoteSourceInstance(),
                configRevision = entity.configRevision,
                catalogRevision = entity.catalogRevision,
                catalogConfigRevision = entity.catalogConfigRevision,
                lastSyncAtMs = entity.lastSyncAtMs,
                trackCount = trackDao.countForSource(entity.id),
            )
        }
    suspend fun sourceSnapshot(sourceInstanceId: String): RemoteSourceSnapshot? = mutex.withLock {
        ownerForLocked(sourceInstanceId)?.snapshot()
    }

    internal suspend fun mediaIdsForSource(id: String): Set<String> =
        trackDao.mediaTrackIds(id).mapTo(linkedSetOf()) { RemoteMediaIdCodec.encode(RemoteTrackRef(id, it)) }

    // A null expectation means create-only. Manager edits must never fall back to insertion.
    internal suspend fun commitSource(expected: RemoteSourceSnapshot?, next: RemoteSourceInstance) = mutex.withLock {
        check(ownerForLocked(next.id)?.snapshot() == expected) { "Remote source changed during edit" }
        upsertSourceLocked(next)
    }

    suspend fun upsertSource(instance: RemoteSourceInstance): RemoteSourceSnapshot = mutex.withLock {
        upsertSourceLocked(instance)
    }

    private suspend fun upsertSourceLocked(instance: RemoteSourceInstance): RemoteSourceSnapshot {
        val current = sourceDao.getById(instance.id)
        if (current == null) {
            val entity = instance.toEntity(configRevision = 1L)
            sourceDao.insert(entity)
            return RemoteSourceOwner(instance).also { owners[instance.id] = it }.snapshot()
        }

        require(current.type == instance.type.name) {
            "Remote source type cannot change for existing id=${instance.id}"
        }
        if (current.toRemoteSourceInstance() == instance) {
            return ownerForEntityLocked(current).snapshot()
        }

        val owner = ownerForEntityLocked(current)
        val snapshot = owner.replace(instance)
        val sameRoutingEndpoint = current.endpoint == instance.endpoint
        val nextCatalogConfigRevision = if (
            sameRoutingEndpoint &&
            current.catalogConfigRevision == current.configRevision
        ) {
            snapshot.configRevision
        } else {
            current.catalogConfigRevision
        }
        try {
            withContext(NonCancellable) {
                database.withTransaction {
                    val updated = sourceDao.update(
                        instance.toEntity(
                            configRevision = snapshot.configRevision,
                            catalogRevision = current.catalogRevision,
                            catalogConfigRevision = nextCatalogConfigRevision,
                            lastSyncAtMs = current.lastSyncAtMs,
                        ),
                    )
                    check(updated == 1) { "Remote source disappeared during update" }
                    if (sameRoutingEndpoint) {
                        smbScopeDao.migrateObservedConfigRevision(
                            sourceInstanceId = instance.id,
                            fromRevision = current.configRevision,
                            toRevision = snapshot.configRevision,
                        )
                        selectedDao.migrateObservedConfigRevision(
                            source = instance.id,
                            fromRevision = current.configRevision,
                            toRevision = snapshot.configRevision,
                        )
                    }
                }
            }
        } catch (failure: Throwable) {
            // Fail closed against tokens minted before or during the failed edit while restoring
            // the exact persisted configRevision so subsequent fresh tokens remain publishable.
            owner.restoreAfterFailedCommit(
                persisted = current.toRemoteSourceInstance(),
                persistedConfigRevision = current.configRevision,
            )
            throw failure
        }
        return snapshot
    }

    internal suspend fun deleteSourceIfCurrent(expected: RemoteSourceSnapshot): Set<String> = mutex.withLock {
        val id = expected.instance.id
        check(ownerForLocked(id)?.snapshot() == expected) { "Remote source changed during deletion" }
        val affected = mediaIdsForSource(id)
        check(deleteSourceLocked(id))
        affected
    }

    suspend fun deleteSource(sourceInstanceId: String): Boolean = mutex.withLock {
        deleteSourceLocked(sourceInstanceId)
    }

    private suspend fun deleteSourceLocked(sourceInstanceId: String): Boolean {
        val persisted = sourceDao.getById(sourceInstanceId) ?: run {
            owners.remove(sourceInstanceId)
            return false
        }
        ownerForEntityLocked(persisted).invalidateOperations()
        folderRequests.remove(sourceInstanceId)?.valid = false
        val deleted = database.withTransaction {
            sourceDao.deleteById(sourceInstanceId)
        }
        check(deleted == 1) { "Remote source disappeared during deletion" }
        owners.remove(sourceInstanceId)
        return true
    }

    suspend fun beginOperation(sourceInstanceId: String): RemoteOperationSnapshot? = mutex.withLock {
        ownerForLocked(sourceInstanceId)?.beginOperationSnapshot()
    }

    suspend fun beginCatalogRefresh(sourceInstanceId: String): RemoteOperationSnapshot? = mutex.withLock {
        ownerForLocked(sourceInstanceId)?.beginCatalogRefreshSnapshot()
    }

    /** Folder requests have their own generation; browsing/playback source tokens are unaffected. */
    internal suspend fun beginSmbFolderIndex(sourceInstanceId: String): SmbFolderIndexRequest? = mutex.withLock {
        val owner = ownerForLocked(sourceInstanceId) ?: return@withLock null
        val operation = owner.beginOperationSnapshot()
        if (!operation.source.instance.enabled || operation.source.instance.type != RemoteSourceType.SMB) return@withLock null
        folderRequests.remove(sourceInstanceId)?.valid = false
        SmbFolderIndexRequest(operation, ++folderRequestSequence).also { folderRequests[sourceInstanceId] = it }
    }

    internal suspend fun cancelSmbFolderIndex(request: SmbFolderIndexRequest) = mutex.withLock {
        val id = request.operation.token.sourceInstanceId
        if (folderRequests[id] === request) folderRequests.remove(id)
        request.valid = false
    }

    internal suspend fun publishSmbFolderIndexState(request: SmbFolderIndexRequest, publish: () -> Unit): Boolean = mutex.withLock {
        val token = request.operation.token
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock false
        if (!request.valid || folderRequests[token.sourceInstanceId] !== request || !owner.isCurrent(token)) return@withLock false
        publish()
        true
    }

    internal suspend fun sourceOwner(sourceInstanceId: String): RemoteSourceOwner? = mutex.withLock {
        ownerForLocked(sourceInstanceId)
    }

    suspend fun invalidateOperations(sourceInstanceId: String): RemoteSourceSnapshot? = mutex.withLock {
        ownerForLocked(sourceInstanceId)?.invalidateOperations()
    }

    internal suspend fun publishIfCurrent(token: RemoteOperationToken, publish: () -> Unit): Boolean = mutex.withLock {
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock false
        if (!owner.isCurrent(token) || !owner.snapshot().instance.enabled) return@withLock false
        publish()
        true
    }

    suspend fun publishCatalogIfCurrent(
        token: RemoteOperationToken,
        tracks: List<RemoteTrackSummary>,
        syncedAtMs: Long = nowMs(),
    ): Boolean = publishCatalogIfCurrent(
        token = token,
        tracks = tracks,
        syncedAtMs = syncedAtMs,
        bumpRevisionWhenUnchanged = true,
    )

    suspend fun publishCatalogIfCurrent(
        token: RemoteOperationToken,
        tracks: List<RemoteTrackSummary>,
        bumpRevisionWhenUnchanged: Boolean,
    ): Boolean = publishCatalogIfCurrent(
        token = token,
        tracks = tracks,
        syncedAtMs = nowMs(),
        bumpRevisionWhenUnchanged = bumpRevisionWhenUnchanged,
    )

    suspend fun publishCatalogIfCurrent(
        token: RemoteOperationToken,
        tracks: List<RemoteTrackSummary>,
        syncedAtMs: Long,
        bumpRevisionWhenUnchanged: Boolean,
    ): Boolean = mutex.withLock {
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock false
        if (!owner.isCurrent(token)) return@withLock false
        require(tracks.all { it.ref.sourceInstanceId == token.sourceInstanceId }) {
            "Catalog publication cannot mix source instances"
        }
        require(tracks.map { it.ref.opaqueTrackId }.toSet().size == tracks.size) {
            "Catalog publication contains duplicate opaque track ids"
        }

        database.withTransaction {
            val source = sourceDao.getById(token.sourceInstanceId) ?: return@withTransaction false
            if (source.configRevision != token.configRevision) return@withTransaction false
            if (!owner.isCurrent(token)) return@withTransaction false

            val entities = tracks.mapIndexed { index, track -> track.toEntity(index) }
            val existingEntities = if (
                source.catalogRevision > 0L &&
                source.catalogConfigRevision == token.configRevision
            ) {
                trackDao.getForSource(token.sourceInstanceId)
            } else {
                null
            }
            val catalogChanged = existingEntities == null || existingEntities != entities
            if (catalogChanged) {
                trackDao.replaceSourceCatalog(token.sourceInstanceId, entities)
            }
            val nextCatalogRevision = if (catalogChanged || bumpRevisionWhenUnchanged) {
                source.catalogRevision + 1L
            } else {
                source.catalogRevision
            }
            val updated = sourceDao.updateCatalogRevisionIfConfigCurrent(
                sourceInstanceId = token.sourceInstanceId,
                configRevision = token.configRevision,
                catalogRevision = nextCatalogRevision,
                lastSyncAtMs = syncedAtMs.coerceAtLeast(0L),
            )
            check(updated == 1) { "Remote source changed during catalog publication" }
            true
        }
    }

    internal suspend fun publishCatalogEnrichmentIfCurrent(
        token: RemoteOperationToken,
        expectedTrackCount: Int,
        updatedTracks: List<IndexedValue<RemoteTrackSummary>>,
        bumpRevisionWhenUnchanged: Boolean,
        syncedAtMs: Long = nowMs(),
    ): Boolean = mutex.withLock {
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock false
        if (!owner.isCurrent(token)) return@withLock false
        require(expectedTrackCount >= 0) { "expectedTrackCount must not be negative" }
        require(updatedTracks.all { it.index in 0 until expectedTrackCount }) {
            "Catalog enrichment index out of bounds"
        }
        require(updatedTracks.all { it.value.ref.sourceInstanceId == token.sourceInstanceId }) {
            "Catalog enrichment cannot mix source instances"
        }
        require(updatedTracks.map { it.value.ref.opaqueTrackId }.toSet().size == updatedTracks.size) {
            "Catalog enrichment contains duplicate opaque track ids"
        }

        database.withTransaction {
            val source = sourceDao.getById(token.sourceInstanceId) ?: return@withTransaction false
            if (source.configRevision != token.configRevision) return@withTransaction false
            if (source.catalogRevision <= 0L || source.catalogConfigRevision != token.configRevision) {
                return@withTransaction false
            }
            if (!owner.isCurrent(token)) return@withTransaction false
            if (trackDao.countForSource(token.sourceInstanceId) != expectedTrackCount) {
                return@withTransaction false
            }

            val entities = updatedTracks.map { indexed -> indexed.value.toEntity(indexed.index) }
            if (entities.isNotEmpty()) {
                entities.chunked(500).forEach { batch -> trackDao.insertAll(batch) }
            }
            val nextCatalogRevision = if (entities.isNotEmpty() || bumpRevisionWhenUnchanged) {
                source.catalogRevision + 1L
            } else {
                source.catalogRevision
            }
            val updated = sourceDao.updateCatalogRevisionIfConfigCurrent(
                sourceInstanceId = token.sourceInstanceId,
                configRevision = token.configRevision,
                catalogRevision = nextCatalogRevision,
                lastSyncAtMs = syncedAtMs.coerceAtLeast(0L),
            )
            check(updated == 1) { "Remote source changed during catalog enrichment publication" }
            true
        }
    }

    suspend fun tracksForSource(sourceInstanceId: String): List<RemoteTrackSummary> =
        trackDao.getForSource(sourceInstanceId).map { it.toRemoteTrackSummary() }

    internal suspend fun smbFolderScopes(sourceInstanceId: String): List<SmbFolderScope> =
        smbScopeDao.managedForSource(sourceInstanceId).map { row ->
            SmbFolderScope(
                id = row.id,
                sourceInstanceId = row.sourceInstanceId,
                relativeDirectory = row.relativeDirectory,
                includeSubdirectories = row.includeSubdirectories,
                legacySnapshot = row.kind == "LEGACY",
                observedConfigRevision = row.observedConfigRevision,
                lastCompletedAtMs = row.lastCompletedAtMs,
            )
        }

    /**
     * Metadata reuse for explicit SMB folder indexing is allowed only when the previous track is
     * backed by a scope observed under the exact current source config.
     */
    internal suspend fun reusableSmbTracksIfCurrent(
        token: RemoteOperationToken,
        refs: List<RemoteTrackRef>,
    ): Map<String, RemoteTrackSummary>? = mutex.withLock {
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock null
        val snapshot = owner.snapshot()
        if (!owner.isCurrent(token) || !snapshot.instance.enabled || snapshot.instance.type != RemoteSourceType.SMB) {
            return@withLock null
        }
        require(refs.all { it.sourceInstanceId == token.sourceInstanceId })
        val requested = refs.map(RemoteTrackRef::opaqueTrackId).distinct()
        if (requested.isEmpty()) return@withLock emptyMap()

        val reusableIds = LinkedHashSet<String>()
        requested.chunked(200).forEach { batch ->
            reusableIds += smbScopeDao.trackIdsForConfigRevision(
                sourceInstanceId = token.sourceInstanceId,
                configRevision = token.configRevision,
                opaqueTrackIds = batch,
            )
        }
        if (!owner.isCurrent(token)) return@withLock null

        val found = LinkedHashMap<String, RemoteTrackSummary>(reusableIds.size)
        reusableIds.toList().chunked(200).forEach { batch ->
            trackDao.getByOpaqueIds(token.sourceInstanceId, batch).forEach { row ->
                found[row.opaqueTrackId] = row.toRemoteTrackSummary()
            }
        }
        found
    }

    /**
     * Atomically replaces one explicit SMB folder scope. This is a partial-library publication,
     * not a source catalog sync: it deliberately does not touch lastSyncAt/catalogConfigRevision.
     */
    internal suspend fun replaceSmbFolderScopeIfCurrent(
        token: RemoteOperationToken,
        relativeDirectory: String,
        includeSubdirectories: Boolean,
        tracks: List<RemoteTrackSummary>,
        request: SmbFolderIndexRequest? = null,
    ): Boolean = mutex.withLock {
        if (request != null && (!request.valid || folderRequests[token.sourceInstanceId] !== request || request.operation.token != token)) return@withLock false
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock false
        val snapshot = owner.snapshot()
        if (!owner.isCurrent(token) || !snapshot.instance.enabled || snapshot.instance.type != RemoteSourceType.SMB) {
            return@withLock false
        }
        require(tracks.all { it.ref.sourceInstanceId == token.sourceInstanceId }) {
            "SMB folder scope cannot mix source instances"
        }
        require(tracks.map { it.ref.opaqueTrackId }.toSet().size == tracks.size) {
            "SMB folder scope contains duplicate opaque track ids"
        }
        withContext(NonCancellable) {
            database.withTransaction {
                val source = sourceDao.getById(token.sourceInstanceId) ?: return@withTransaction false
                if (source.configRevision != token.configRevision || !owner.isCurrent(token)) {
                    return@withTransaction false
                }

                // Current-schema tests and newly upgraded installs can both have a historical SMB
                // catalog. Pin it once as LEGACY before the first managed scope so scoped cleanup
                // can never reinterpret that old snapshot as deletion evidence.
                if (smbScopeDao.countForSource(source.id) == 0) {
                    val historical = trackDao.getForSource(source.id)
                    if (historical.isNotEmpty()) {
                        val legacyId = "legacy:" + source.id
                        smbScopeDao.putScope(
                            RemoteSmbScopeEntity(
                                id = legacyId,
                                sourceInstanceId = source.id,
                                relativeDirectory = "",
                                includeSubdirectories = true,
                                kind = "LEGACY",
                                observedConfigRevision = source.configRevision,
                                lastCompletedAtMs = source.lastSyncAtMs.coerceAtLeast(0L),
                            ),
                        )
                        historical.chunked(500).forEach { batch ->
                            smbScopeDao.putMembership(
                                batch.map { RemoteSmbScopeTrackEntity(legacyId, it.opaqueTrackId) },
                            )
                        }
                    }
                }

                val existing = smbScopeDao.findManaged(
                    token.sourceInstanceId,
                    relativeDirectory,
                    includeSubdirectories,
                )
                val scopeId = existing?.id ?: ("smb-scope:" + UUID.randomUUID())
                val scope = RemoteSmbScopeEntity(
                    id = scopeId,
                    sourceInstanceId = token.sourceInstanceId,
                    relativeDirectory = relativeDirectory,
                    includeSubdirectories = includeSubdirectories,
                    kind = "MANAGED",
                    observedConfigRevision = token.configRevision,
                    lastCompletedAtMs = nowMs().coerceAtLeast(0L),
                )

                val incomingIds = tracks.map { it.ref.opaqueTrackId }
                val reusableOldIds = LinkedHashSet<String>()
                incomingIds.chunked(200).forEach { ids ->
                    reusableOldIds += smbScopeDao.trackIdsForConfigRevision(
                        sourceInstanceId = source.id,
                        configRevision = token.configRevision,
                        opaqueTrackIds = ids,
                    )
                }
                val oldRows = LinkedHashMap<String, com.mica.music.data.local.RemoteTrackEntity>()
                incomingIds.chunked(200).forEach { ids ->
                    trackDao.getByOpaqueIds(source.id, ids).forEach { oldRows[it.opaqueTrackId] = it }
                }
                var nextPosition = trackDao.maxCatalogPosition(source.id) + 1
                val entities = tracks.map { track ->
                    val old = oldRows[track.ref.opaqueTrackId]
                    val oldSummary = old?.toRemoteTrackSummary()
                    val stored = if (
                        oldSummary != null &&
                        track.ref.opaqueTrackId in reusableOldIds &&
                        track.contentRevision.isNotBlank() &&
                        oldSummary.contentRevision == track.contentRevision &&
                        oldSummary.sizeBytes == track.sizeBytes
                    ) {
                        if (track.metadataProbeRevision > 0) {
                            track
                        } else {
                            oldSummary.copy(
                                ref = track.ref,
                                mimeTypeHint = track.mimeTypeHint,
                                fileName = track.fileName,
                                suffix = track.suffix,
                                sizeBytes = track.sizeBytes,
                                contentRevision = track.contentRevision,
                                artworkOpaqueId = track.artworkOpaqueId.ifBlank {
                                    oldSummary.artworkOpaqueId.takeIf {
                                        RemoteEmbeddedArtworkIdCodec.decode(it) != null
                                    }.orEmpty()
                                },
                                lyricsRevision = track.lyricsRevision,
                            )
                        }
                    } else {
                        track
                    }
                    stored.toEntity(old?.catalogPosition ?: nextPosition++)
                }
                entities.chunked(500).forEach { trackDao.insertAll(it) }
                smbScopeDao.putScope(scope)
                smbScopeDao.clearMembership(scopeId)
                tracks.chunked(500).forEach { batch ->
                    smbScopeDao.putMembership(
                        batch.map { RemoteSmbScopeTrackEntity(scopeId, it.ref.opaqueTrackId) },
                    )
                }
                trackDao.deleteUnscopedSmbTracks(source.id)
                check(owner.isCurrent(token)) { "Source changed before SMB folder-scope commit" }
                true
            }
        }
    }

    internal suspend fun removeSmbFolderScope(sourceInstanceId: String, scopeId: String): Boolean = mutex.withLock {
        val owner = ownerForLocked(sourceInstanceId) ?: return@withLock false
        val operation = owner.beginOperationSnapshot()
        if (operation.source.instance.type != RemoteSourceType.SMB || !owner.isCurrent(operation.token)) {
            return@withLock false
        }
        withContext(NonCancellable) {
            database.withTransaction {
                val source = sourceDao.getById(sourceInstanceId) ?: return@withTransaction false
                if (
                    source.configRevision != operation.token.configRevision ||
                    !owner.isCurrent(operation.token)
                ) {
                    return@withTransaction false
                }
                val deleted = smbScopeDao.deleteManaged(scopeId, sourceInstanceId)
                if (deleted != 1) return@withTransaction false
                // Removal and invalidation share the publication mutex: an old fill cannot recreate membership.
                folderRequests.remove(sourceInstanceId)?.valid = false
                trackDao.deleteUnscopedSmbTracks(sourceInstanceId)
                check(owner.isCurrent(operation.token)) { "Source changed before SMB folder-scope removal commit" }
                true
            }
        }
    }

    /** Local descriptions for playlist/queue resolution, never published as catalog membership. */
    internal fun observePlaylistSelections(): Flow<List<RemoteTrackSummary>> =
        selectedDao.observePlaylistRemoteIds().map { ids -> database.selectedDescriptions(ids) }

    suspend fun registerSelectedTracks(token: RemoteOperationToken, tracks: List<RemoteTrackSummary>): Boolean =
        commitSelectedTracks(token, tracks) { true } ?: false

    /** Lock order: playlist mutation (if any) -> remote gate -> Room. No network inside this gate. */
    internal suspend fun <T : Any> commitSelectedTracks(
        token: RemoteOperationToken,
        tracks: List<RemoteTrackSummary>,
        commit: suspend () -> T,
    ): T? = mutex.withLock {
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock null
        if (!owner.isCurrent(token) || !owner.snapshot().instance.enabled) return@withLock null
        require(tracks.all { it.ref.sourceInstanceId == token.sourceInstanceId })
        withContext(NonCancellable) {
            database.withTransaction {
                val source = sourceDao.getById(token.sourceInstanceId) ?: return@withTransaction null
                if (source.configRevision != token.configRevision || !owner.isCurrent(token)) return@withTransaction null
                tracks.chunked(200).forEach { batch ->
                    val ids = batch.map { it.ref.opaqueTrackId }
                    val previous = mutableMapOf<String, RemoteTrackSummary>()
                    if (source.catalogConfigRevision == token.configRevision) {
                        trackDao.getByOpaqueIds(source.id, ids).forEach { previous[it.opaqueTrackId] = it.toRemoteTrackSummary() }
                    }
                    selectedDao.find(source.id, ids).filter { it.observedConfigRevision == token.configRevision }
                        .forEach { previous[it.track.opaqueTrackId] = it.track.toRemoteTrackSummary() }
                    check(owner.isCurrent(token)) { "Source changed before selected-track write" }
                    selectedDao.put(batch.map { track ->
                        val old = previous[track.ref.opaqueTrackId]
                        val kept = old?.takeIf { track.contentRevision.isNotEmpty() &&
                            it.contentRevision == track.contentRevision && it.sizeBytes == track.sizeBytes }
                            ?.copy(
                                artworkOpaqueId = track.artworkOpaqueId.ifBlank { old.artworkOpaqueId },
                                lyricsRevision = track.lyricsRevision,
                            ) ?: track
                        RemoteSelectedTrackEntity(kept.toEntity(0), token.configRevision)
                    })
                }
                check(owner.isCurrent(token)) { "Source changed before selection commit" }
                commit()
            }
        }
    }

    internal data class MetadataRequest(val token: RemoteOperationToken, val track: RemoteTrackSummary, val requestId: Long)

    internal suspend fun beginSelectedMetadata(ref: RemoteTrackRef): MetadataRequest? = mutex.withLock {
        val owner = ownerForLocked(ref.sourceInstanceId) ?: return@withLock null
        val operation = owner.beginOperationSnapshot()
        if (!operation.source.instance.enabled || operation.source.instance.type != RemoteSourceType.SMB) return@withLock null
        val row = selectedDao.find(ref.sourceInstanceId, listOf(ref.opaqueTrackId)).singleOrNull() ?: return@withLock null
        if (row.observedConfigRevision != operation.token.configRevision) return@withLock null
        MetadataRequest(operation.token, row.track.toRemoteTrackSummary(), ++metadataRequest)
    }

    internal suspend fun updateSelectedMetadata(request: MetadataRequest, track: RemoteTrackSummary): Boolean = mutex.withLock {
        val owner = ownerForLocked(request.token.sourceInstanceId) ?: return@withLock false
        if (metadataRequest != request.requestId || !owner.isCurrent(request.token)) return@withLock false
        require(track.ref == request.track.ref && track.contentRevision == request.track.contentRevision)
        withContext(NonCancellable) {
            database.withTransaction {
                val row = selectedDao.find(track.ref.sourceInstanceId, listOf(track.ref.opaqueTrackId)).singleOrNull()
                    ?: return@withTransaction false
                if (row.observedConfigRevision != request.token.configRevision ||
                    row.track.contentRevision != request.track.contentRevision || row.track.sizeBytes != request.track.sizeBytes) return@withTransaction false
                if (!owner.isCurrent(request.token)) return@withTransaction false
                selectedDao.put(listOf(RemoteSelectedTrackEntity(track.toEntity(0), request.token.configRevision)))
                true
            }
        }
    }

    /**
     * Artwork provider authorization boundary. A public content URI is readable only while the
     * exact artwork id is referenced by the catalog published for the source's current config.
     */
    internal suspend fun artworkCatalogRevisionIfPublishedForConfig(
        ref: RemoteArtworkRef,
        sourceConfigRevision: Long,
    ): Long? = mutex.withLock { artworkRevisionLocked(ref, sourceConfigRevision) }

    internal suspend fun publishArtwork(key: RemoteArtworkCacheKey, publish: () -> Unit) = mutex.withLock {
        val ref = RemoteArtworkRef(key.sourceInstanceId, key.opaqueArtworkId)
        key.requirePublished(artworkRevisionLocked(ref, key.sourceConfigRevision))
        publish()
    }

    private suspend fun artworkRevisionLocked(ref: RemoteArtworkRef, sourceConfigRevision: Long): Long? {
        val source = sourceDao.getById(ref.sourceInstanceId) ?: return null
        if (
            !source.enabled ||
            source.configRevision != sourceConfigRevision
        ) {
            return null
        }
        val publishedCatalog =
            source.catalogConfigRevision == sourceConfigRevision &&
                trackDao.hasArtworkRef(ref.sourceInstanceId, ref.opaqueArtworkId)
        val managedSmbScope =
            source.type == RemoteSourceType.SMB.name &&
                smbScopeDao.hasManagedArtworkRefForConfigRevision(
                    sourceInstanceId = ref.sourceInstanceId,
                    configRevision = sourceConfigRevision,
                    artworkOpaqueId = ref.opaqueArtworkId,
                )
        val selectedTrack = selectedDao.hasArtwork(
            ref.sourceInstanceId,
            sourceConfigRevision,
            ref.opaqueArtworkId,
        )
        return source.catalogRevision.takeIf { publishedCatalog || managedSmbScope || selectedTrack }
    }

    /**
     * Returns the previously published catalog only when it belongs to the exact config revision
     * represented by [token]. A source edit leaves the old catalog visible but makes it ineligible
     * for metadata reuse until a new catalog is atomically published.
     */
    internal suspend fun reusableCatalogIfCurrent(
        token: RemoteOperationToken,
    ): Map<String, RemoteTrackSummary>? = mutex.withLock {
        val owner = ownerForLocked(token.sourceInstanceId) ?: return@withLock null
        if (!owner.isCurrent(token)) return@withLock null
        val source = sourceDao.getById(token.sourceInstanceId) ?: return@withLock null
        if (source.configRevision != token.configRevision || source.catalogConfigRevision != token.configRevision) {
            return@withLock null
        }
        trackDao.getForSource(token.sourceInstanceId)
            .map { it.toRemoteTrackSummary() }
            .associateBy { it.ref.opaqueTrackId }
    }

    /** Aggregate snapshot for browsing. Disabled source catalogs remain isolated and hidden. */
    suspend fun tracksForEnabledSources(): List<RemoteTrackSummary> =
        trackDao.getForEnabledSources().map { it.toRemoteTrackSummary() }

    /** Live aggregate snapshot used by UI surfaces that must follow catalog publication automatically. */
    fun observeTracksForEnabledSources(): Flow<List<RemoteTrackSummary>> =
        trackDao.observeForEnabledSources().map { entities ->
            entities.map { it.toRemoteTrackSummary() }
        }

    internal suspend fun requireCurrentLyrics(
        status: RemoteSourceStatus,
        ref: RemoteTrackRef,
        expected: RemoteTrackSummary?,
        publish: () -> Unit = {},
    ) = mutex.withLock {
        val source = sourceDao.getById(ref.sourceInstanceId)
        check(source != null && source.enabled && source.configRevision == status.configRevision &&
            source.catalogRevision == status.catalogRevision && source.credentialRef == status.instance.credentialRef
        ) { "Remote lyrics source changed" }
        // Selected SMB items can change without incrementing the full catalog revision.
        check(find(listOf(ref))[ref] == expected) { "Remote lyrics track changed" }
        publish()
    }

    override suspend fun find(refs: List<RemoteTrackRef>): Map<RemoteTrackRef, RemoteTrackSummary> {
        if (refs.isEmpty()) return emptyMap()
        val requested = refs.distinct()
        val found = LinkedHashMap<RemoteTrackRef, RemoteTrackSummary>(requested.size)
        requested.groupBy(RemoteTrackRef::sourceInstanceId).forEach { (sourceId, sourceRefs) ->
            val opaqueIds = sourceRefs.map(RemoteTrackRef::opaqueTrackId).distinct()
            opaqueIds.chunked(200).forEach { batch ->
                trackDao.getByOpaqueIds(sourceId, batch).forEach { entity ->
                    val summary = entity.toRemoteTrackSummary()
                    found[summary.ref] = summary
                }
                selectedDao.find(sourceId, batch).forEach { entity ->
                    val summary = entity.track.toRemoteTrackSummary()
                    found[summary.ref] = summary
                }
            }
        }
        return found
    }

    private suspend fun ownerForLocked(sourceInstanceId: String): RemoteSourceOwner? {
        owners[sourceInstanceId]?.let { return it }
        val entity = sourceDao.getById(sourceInstanceId) ?: return null
        return ownerForEntityLocked(entity)
    }

    private fun ownerForEntityLocked(entity: RemoteSourceEntity): RemoteSourceOwner =
        owners.getOrPut(entity.id) {
            RemoteSourceOwner(
                initial = entity.toRemoteSourceInstance(),
                initialConfigRevision = entity.configRevision,
            )
        }
}

/** A selected description can outlive its source. Never add it to the enabled catalog. */
internal suspend fun MicaDatabase.selectedDescriptions(ids: Collection<String>): List<RemoteTrackSummary> {
    val refs = ids.mapNotNull(RemoteMediaIdCodec::decode).groupBy(RemoteTrackRef::sourceInstanceId)
    if (refs.isEmpty()) return emptyList()
    val dao = remoteSelectedTrackDao()
    return withTransaction {
        buildList {
            for ((source, rows) in refs) {
                for (batch in rows.chunked(200)) {
                    dao.find(source, batch.map(RemoteTrackRef::opaqueTrackId)).forEach {
                        add(it.track.toRemoteTrackSummary())
                    }
                }
            }
        }
    }
}
