package com.mica.music.data.local

import android.content.Context
import android.os.SystemClock
import androidx.room.withTransaction
import com.mica.music.data.ArtistNames
import com.mica.music.data.AlbumBrowseSortField
import com.mica.music.data.ArtistBrowseSortField
import com.mica.music.data.BrowseGroup
import com.mica.music.data.DEFAULT_LYRICS_SLOT_PRIORITY
import com.mica.music.data.LibraryBrowse
import com.mica.music.data.LibraryFastScrollIndex
import com.mica.music.data.LibraryAutoSyncStoreDelta
import com.mica.music.data.LoudnessAnalysis
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsFormat
import com.mica.music.data.LyricsOrigin
import com.mica.music.data.LyricsSlot
import com.mica.music.data.LyricsSlots
import com.mica.music.data.ScanSource
import com.mica.music.data.ScannedSongLyrics
import com.mica.music.data.Song
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.data.cacheKey
import com.mica.music.data.library.LibraryAutoSyncStateMutation
import com.mica.music.data.library.LibraryFollowupOutboxCursor
import com.mica.music.data.library.LibraryFollowupOutboxItem
import com.mica.music.data.library.LibraryFollowupOutboxPage
import com.mica.music.data.library.LibraryFollowupProtocol
import com.mica.music.data.library.LibraryFollowupPaging
import com.mica.music.data.library.LibraryRetryCursor
import com.mica.music.data.library.LibraryRetryItem
import com.mica.music.data.library.LibraryRetryKind
import com.mica.music.data.library.LibraryRetryPage
import com.mica.music.data.library.LibraryRetryPaging
import com.mica.music.data.library.LibraryRetryKey
import com.mica.music.data.library.LibrarySyncCheckpoint
import com.mica.music.data.library.MembershipRemovalReason
import com.mica.music.data.library.LyricsStagingMode
import com.mica.music.data.library.LibraryUserExclusion
import com.mica.music.data.library.PersistedLibraryState
import com.mica.music.data.library.SafMassDeletionConfirmationPlanner
import com.mica.music.data.library.SourceIdentityKey
import com.mica.music.util.DiagnosticLog
import org.json.JSONObject

private fun LyricsDocument.partRoleSummary(): String =
    lines.asSequence()
        .flatMap { it.parts.asSequence() }
        .groupingBy { it.role }
        .eachCount()
        .entries
        .sortedBy { it.key.ordinal }
        .joinToString(",") { "${it.key.name}:${it.value}" }
        .ifBlank { "none" }

private fun LyricsDocument.lineRoleShapeSummary(): String {
    val counts = lines.groupingBy { line ->
        line.parts.joinToString("+") { it.role.name }.ifBlank { "EMPTY" }
    }.eachCount()
    return counts.entries
        .sortedByDescending { it.value }
        .take(6)
        .joinToString(",") { "${it.key}:${it.value}" }
        .ifBlank { "none" }
}

private fun LyricsDocument.tokenRoleSummary(): String =
    lines.asSequence()
        .flatMap { it.tokens.asSequence() }
        .groupingBy { it.partRole }
        .eachCount()
        .entries
        .sortedBy { it.key.ordinal }
        .joinToString(",") { "${it.key.name}:${it.value}" }
        .ifBlank { "none" }

data class CachedLibrary(
    val songs: List<Song>,
    val lastScanAtMs: Long,
    val lastScanSource: ScanSource,
    val totalSizeMb: Int,
    val sortField: SongSortField? = null,
    val sortDirection: SortDirection? = null,
    val fastScrollSectionTargets: Map<String, Int>? = null,
    val artistGroups: List<BrowseGroup>? = null,
    val albumGroups: List<BrowseGroup>? = null,
    val browseArtistConfigKey: String = "",
    val artistBrowseSortField: ArtistBrowseSortField? = null,
    val artistBrowseSortDirection: SortDirection? = null,
    val artistBrowseFastScrollSectionTargets: Map<String, Int>? = null,
    val albumBrowseSortField: AlbumBrowseSortField? = null,
    val albumBrowseSortDirection: SortDirection? = null,
    val albumBrowseFastScrollSectionTargets: Map<String, Int>? = null,
)

class LibraryRepository internal constructor(
    private val db: MicaDatabase,
    private val migrationContext: Context? = null,
) {
    constructor(context: Context) : this(MicaDatabase.get(context), context.applicationContext)

    private val songDao = db.songDao()
    private val lyricsDao = db.songLyricsDao()
    private val metaDao = db.libraryMetaDao()
    private val stateDao = db.libraryStateDao()
    private val syncStateDao = db.librarySyncStateDao()
    private val retryItemDao = db.libraryRetryItemDao()
    private val followupOutboxDao = db.libraryFollowupOutboxDao()
    private val membershipEvidenceDao = db.libraryMembershipEvidenceDao()
    private val userExclusionDao = db.libraryUserExclusionDao()
    private val browseGroupDao = db.browseGroupDao()

    suspend fun loadCached(): CachedLibrary? {
        ensureSongIdentityMigration()
        val meta = metaDao.get()
        if (meta == null) {
            return null
        }
        val entities = songDao.getAllSummariesOrdered()
        if (entities.isEmpty()) {
        }
        val songs = entities.map { it.toSong() }
        val artistGroups = browseGroupDao.getArtists().map(BrowseGroupEntity::toBrowseGroup)
        val albumGroups = browseGroupDao.getAlbums().map(BrowseGroupEntity::toBrowseGroup)
        return CachedLibrary(
            songs = songs,
            lastScanAtMs = meta.lastScanAtMs,
            lastScanSource = runCatching {
                ScanSource.valueOf(meta.lastScanSource)
            }.getOrDefault(ScanSource.DEVICE),
            totalSizeMb = meta.totalSizeMb,
            sortField = meta.sortField.takeIf { it.isNotBlank() }?.let(SongSortField::fromStorage),
            sortDirection = meta.sortDirection.takeIf { it.isNotBlank() }?.let(SortDirection::fromStorage),
            fastScrollSectionTargets = decodeSectionTargets(meta.fastScrollSectionsJson),
            artistGroups = artistGroups.takeIf(List<BrowseGroup>::isNotEmpty),
            albumGroups = albumGroups.takeIf(List<BrowseGroup>::isNotEmpty),
            browseArtistConfigKey = meta.browseArtistConfigKey,
            artistBrowseSortField = meta.artistBrowseSortField.takeIf(String::isNotBlank)
                ?.let(ArtistBrowseSortField::fromStorage),
            artistBrowseSortDirection = meta.artistBrowseSortDirection.takeIf(String::isNotBlank)
                ?.let(SortDirection::fromStorage),
            artistBrowseFastScrollSectionTargets = decodeSectionTargets(
                meta.artistBrowseFastScrollSectionsJson,
            ),
            albumBrowseSortField = meta.albumBrowseSortField.takeIf(String::isNotBlank)
                ?.let(AlbumBrowseSortField::fromStorage),
            albumBrowseSortDirection = meta.albumBrowseSortDirection.takeIf(String::isNotBlank)
                ?.let(SortDirection::fromStorage),
            albumBrowseFastScrollSectionTargets = decodeSectionTargets(
                meta.albumBrowseFastScrollSectionsJson,
            ),
        )
    }

    internal suspend fun loadLibraryState(): PersistedLibraryState? =
        stateDao.get()?.toModel()

    internal suspend fun saveLibraryState(state: PersistedLibraryState) {
        stateDao.upsert(state.toEntity())
    }

    internal suspend fun loadSyncCheckpoints(
        sourceIdentity: SourceIdentityKey,
    ): List<LibrarySyncCheckpoint> =
        syncStateDao.getBySource(
            source = sourceIdentity.source.storageValue,
            stableIdentity = sourceIdentity.stableIdentity,
        ).map(LibrarySyncCheckpointEntity::toModel)

    internal suspend fun loadRetryItemsPage(
        sourceIdentity: SourceIdentityKey,
        cursor: LibraryRetryCursor,
        limit: Int,
    ): LibraryRetryPage {
        require(limit in 1..LibraryRetryPaging.PAGE_SIZE)
        val items = retryItemDao.getPage(
            source = sourceIdentity.source.storageValue,
            stableIdentity = sourceIdentity.stableIdentity,
            afterRetryKey = cursor.retryKey,
            limit = limit,
        ).map(LibraryRetryItemEntity::toModel)
        return LibraryRetryPage(
            items = items,
            nextCursor = items.lastOrNull()?.let { LibraryRetryCursor(it.retryKey) },
        )
    }

    internal suspend fun loadDueRetryItems(
        sourceIdentity: SourceIdentityKey,
        retryKind: LibraryRetryKind,
        activationEpoch: Long,
        nowMs: Long,
        limit: Int,
    ): List<LibraryRetryItem> {
        require(limit in 1..LibraryRetryPaging.DUE_WORK_BUDGET)
        return retryItemDao.getDueByKind(
            source = sourceIdentity.source.storageValue,
            stableIdentity = sourceIdentity.stableIdentity,
            retryKind = retryKind.name,
            activationEpoch = activationEpoch,
            nowMs = nowMs,
            limit = limit,
        ).map(LibraryRetryItemEntity::toModel)
    }

    internal suspend fun loadRetryItemsForStableObjectKeys(
        sourceIdentity: SourceIdentityKey,
        stableObjectKeys: Collection<String>,
    ): List<LibraryRetryItem> {
        if (stableObjectKeys.isEmpty()) return emptyList()
        require(stableObjectKeys.size <= LibraryRetryPaging.STABLE_KEY_LOOKUP_BATCH_SIZE)
        val retryKeys = stableObjectKeys
            .asSequence()
            .distinct()
            .flatMap { stableObjectKey ->
                LibraryRetryKey.allForStableObjectKey(stableObjectKey).asSequence()
            }
            .toList()
        return retryItemDao.getByKeys(
            source = sourceIdentity.source.storageValue,
            stableIdentity = sourceIdentity.stableIdentity,
            retryKeys = retryKeys,
        ).map(LibraryRetryItemEntity::toModel)
    }

    internal suspend fun loadNextRetryAtMsAfter(
        sourceIdentity: SourceIdentityKey,
        activationEpoch: Long,
        afterMs: Long,
    ): Long? = retryItemDao.minNextRetryAtAfter(
        source = sourceIdentity.source.storageValue,
        stableIdentity = sourceIdentity.stableIdentity,
        activationEpoch = activationEpoch,
        afterMs = afterMs,
    )

    internal suspend fun applyAutoSyncState(
        mutation: LibraryAutoSyncStateMutation,
        stagedLyricsId: String? = null,
        stagedExternalLyricsId: String? = null,
    ) {
        db.withTransaction {
            applyAutoSyncStateInTransaction(mutation)
            stagedLyricsId?.let { scanId ->
                promoteStagedLyrics(scanId, LyricsStagingMode.FULL_REPLACE)
            }
            stagedExternalLyricsId?.let { scanId ->
                promoteStagedLyrics(scanId, LyricsStagingMode.EXTERNAL_ONLY)
            }
        }
    }

    private suspend fun applyAutoSyncStateInTransaction(mutation: LibraryAutoSyncStateMutation) {
        val source = mutation.sourceIdentity.source.storageValue
        val stableIdentity = mutation.sourceIdentity.stableIdentity
        if (mutation.checkpointDeleteKeys.isNotEmpty()) {
            syncStateDao.deleteByKeys(
                source = source,
                stableIdentity = stableIdentity,
                partitionKeys = mutation.checkpointDeleteKeys.toList(),
            )
        }
        if (mutation.retryDeleteKeys.isNotEmpty()) {
            mutation.retryDeleteKeys
                .chunked(LibraryRetryPaging.DELETE_BATCH_SIZE)
                .forEach { retryKeys ->
                    retryItemDao.deleteByKeys(
                        source = source,
                        stableIdentity = stableIdentity,
                        retryKeys = retryKeys,
                    )
                }
        }
        if (mutation.retryUpserts.isNotEmpty()) {
            retryItemDao.upsertAll(mutation.retryUpserts.map(LibraryRetryItem::toEntity))
        }
        if (mutation.checkpoints.isNotEmpty()) {
            syncStateDao.upsertAll(mutation.checkpoints.map(LibrarySyncCheckpoint::toEntity))
        }
    }

    internal suspend fun loadUserExclusions(
        sourceIdentity: SourceIdentityKey,
    ): List<LibraryUserExclusion> {
        if (sourceIdentity.source != ScanSource.FOLDER) {
            return userExclusionDao.getBySource(
                source = sourceIdentity.source.storageValue,
                stableIdentity = sourceIdentity.stableIdentity,
            ).map(LibraryUserExclusionEntity::toModel)
        }
        val matched = userExclusionDao.getBySourceKind(sourceIdentity.source.storageValue)
            .map(LibraryUserExclusionEntity::toModel)
            .filter { exclusion -> sourceIdentity.sharesExclusionScopeWith(exclusion.sourceIdentity) }
        if (matched.size <= 1) return matched
        val bestByObjectKey = LinkedHashMap<String, LibraryUserExclusion>(matched.size)
        for (exclusion in matched) {
            val current = bestByObjectKey[exclusion.stableObjectKey]
            if (current == null || exclusion.exclusionRevision > current.exclusionRevision) {
                bestByObjectKey[exclusion.stableObjectKey] = exclusion
            }
        }
        return bestByObjectKey.values.toList()
    }

    internal suspend fun upsertUserExclusion(exclusion: LibraryUserExclusion) {
        userExclusionDao.upsert(exclusion.toEntity())
    }

    internal suspend fun removeUserExclusion(
        sourceIdentity: SourceIdentityKey,
        stableObjectKey: String,
    ) {
        if (sourceIdentity.source != ScanSource.FOLDER) {
            userExclusionDao.delete(
                source = sourceIdentity.source.storageValue,
                stableIdentity = sourceIdentity.stableIdentity,
                stableObjectKey = stableObjectKey,
            )
            return
        }
        val overlappingIdentities = userExclusionDao.getBySourceKind(sourceIdentity.source.storageValue)
            .asSequence()
            .filter { it.stableObjectKey == stableObjectKey }
            .map(LibraryUserExclusionEntity::toModel)
            .filter { sourceIdentity.sharesExclusionScopeWith(it.sourceIdentity) }
            .map { it.sourceIdentity.stableIdentity }
            .distinct()
            .toList()
        if (overlappingIdentities.isEmpty()) {
            userExclusionDao.delete(
                source = sourceIdentity.source.storageValue,
                stableIdentity = sourceIdentity.stableIdentity,
                stableObjectKey = stableObjectKey,
            )
        } else {
            overlappingIdentities.forEach { stableIdentity ->
                userExclusionDao.delete(
                    source = sourceIdentity.source.storageValue,
                    stableIdentity = stableIdentity,
                    stableObjectKey = stableObjectKey,
                )
            }
        }
    }

    internal suspend fun loadFollowupOutboxPage(
        cursor: LibraryFollowupOutboxCursor,
        limit: Int,
    ): LibraryFollowupOutboxPage {
        require(limit in 1..LibraryFollowupPaging.PAGE_SIZE)
        val items = followupOutboxDao.getPage(
            afterCreatedAtMs = cursor.createdAtMs,
            afterEventId = cursor.eventId,
            limit = limit,
        ).map(LibraryFollowupOutboxEntity::toModel)
        val nextCursor = items.lastOrNull()?.let { item ->
            LibraryFollowupOutboxCursor(
                createdAtMs = item.createdAtMs,
                eventId = item.eventId,
            )
        }
        return LibraryFollowupOutboxPage(items = items, nextCursor = nextCursor)
    }

    internal suspend fun enqueueFollowupOutbox(item: LibraryFollowupOutboxItem) {
        db.withTransaction {
            persistFollowupAndMembershipEvidence(item)
        }
    }

    internal suspend fun acknowledgeFollowupOutbox(eventId: String): Boolean =
        followupOutboxDao.deleteById(eventId) > 0

    suspend fun songById(
        id: String,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
    ): Song? {
        ensureSongIdentityMigration()
        return songDao.getById(id)?.toSong()?.let { song ->
            song.copy(
                lyricsDocument = lyricsById(id, priority, song.lyricsCacheRevision),
                lyricsLoaded = true,
            )
        }
    }

    /** Lightweight identity lookup for MediaSession item resolution; never loads lyrics. */
    suspend fun songSummariesByIds(ids: List<String>): Map<String, Song> {
        if (ids.isEmpty()) return emptyMap()
        ensureSongIdentityMigration()
        val distinctIds = ids.distinct()
        if (distinctIds.size <= SONG_SUMMARY_QUERY_BATCH_SIZE) {
            return songDao.getSummariesByIds(distinctIds).associate { it.id to it.toSong() }
        }
        // A successful lookup is evidence of absence only if every batch saw the same
        // catalog. Keep the SQL bind limit without mixing snapshots across a scan/clear.
        return db.withTransaction {
            val summaries = LinkedHashMap<String, Song>(distinctIds.size)
            for (batch in distinctIds.asSequence().chunked(SONG_SUMMARY_QUERY_BATCH_SIZE)) {
                for (summary in songDao.getSummariesByIds(batch)) {
                    summaries[summary.id] = summary.toSong()
                }
            }
            summaries
        }
    }

    suspend fun lyricsByIdIfSongExists(
        id: String,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        revision: String? = null,
    ): LyricsDocument? {
        ensureSongIdentityMigration()
        if (songDao.getIdsByIds(listOf(id)).isEmpty()) return null
        return lyricsById(id, priority, revision)
    }

    suspend fun lyricsById(
        id: String,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        revision: String? = null,
    ): LyricsDocument {
        ensureSongIdentityMigration()
        val startedMs = SystemClock.elapsedRealtime()
        var queryMs = 0L
        var queryStartedMs = SystemClock.elapsedRealtime()
        val available = lyricsDao.getSlots(id)
            .mapNotNullTo(mutableSetOf()) { runCatching { LyricsSlot.valueOf(it) }.getOrNull() }
        queryMs += SystemClock.elapsedRealtime() - queryStartedMs
        var jsonChars = 0
        var document = LyricsDocument()
        var selectedSlot: LyricsSlot? = null
        for (slot in priority) {
            if (slot !in available) continue
            queryStartedMs = SystemClock.elapsedRealtime()
            val json = lyricsDao.getLyricsJson(id, slot.name)
            queryMs += SystemClock.elapsedRealtime() - queryStartedMs
            if (json == null) continue
            jsonChars += json.length
            val decoded = LyricsDocumentCodec.decode(json)
            if (decoded.lines.isNotEmpty()) {
                document = decoded
                selectedSlot = slot
                break
            }
        }
        DiagnosticLog.event(
            "LyricsLoad",
            "song=${id.takeLast(12)} queryMs=$queryMs totalMs=${SystemClock.elapsedRealtime() - startedMs} " +
                "available=${available.sorted().joinToString(",")} " +
                "selected=${selectedSlot?.name ?: "NONE"} " +
                "priority=${priority.joinToString(">") { it.name }} " +
                "format=${document.format.name} origin=${document.origin.name} " +
                "lines=${document.lines.size} roles=${document.partRoleSummary()} " +
                "shapes=${document.lineRoleShapeSummary()} tokenRoles=${document.tokenRoleSummary()} " +
                "jsonChars=$jsonChars",
        )
        return document
    }

    private suspend fun ensureSongIdentityMigration() {
        migrationContext?.let { context ->
            SongIdentityMigration.migrate(context, db)
        }
    }

    suspend fun applyLyricsBatch(batch: List<ScannedSongLyrics>) {
        if (batch.isEmpty()) return
        val fullReplaceSongIds = ArrayList<String>(batch.size)
        val partialDeletes = ArrayList<Pair<String, List<String>>>()
        val encoded = ArrayList<SongLyricsEntity>(batch.size)
        for (payload in batch) {
            if (payload.preservedSlots.isEmpty()) {
                fullReplaceSongIds += payload.songId
            } else {
                val replaceable = LyricsSlot.entries
                    .filterNot { it in payload.preservedSlots }
                    .map(LyricsSlot::name)
                if (replaceable.isNotEmpty()) {
                    partialDeletes += payload.songId to replaceable
                }
            }
            payload.slots.entries()
                .filterNot { (slot, _) -> slot in payload.preservedSlots }
                .forEach { (slot, document) ->
                    encoded += SongLyricsEntity(
                        songId = payload.songId,
                        slot = slot.name,
                        revision = payload.revision,
                        lyricsJson = LyricsDocumentCodec.encode(document),
                    )
                }
        }
        db.withTransaction {
            if (fullReplaceSongIds.isNotEmpty()) lyricsDao.deleteBySongIds(fullReplaceSongIds)
            partialDeletes.forEach { (songId, slots) ->
                lyricsDao.deleteBySongIdAndSlots(songId, slots)
            }
            if (encoded.isNotEmpty()) lyricsDao.insertAll(encoded)
        }
    }

    suspend fun stageLyrics(scanId: String, batch: List<ScannedSongLyrics>) {
        if (scanId.isBlank() || batch.isEmpty()) return
        val pending = batch.map { payload ->
            PendingSongLyricsEntity(
                scanId = scanId,
                songId = payload.songId,
                revision = payload.revision,
                embeddedJson = if (LyricsSlot.EMBEDDED in payload.preservedSlots) {
                    PRESERVE_STAGED_LYRICS_SLOT_SENTINEL
                } else {
                    payload.slots.embedded
                        ?.takeIf { it.lines.isNotEmpty() }
                        ?.let(LyricsDocumentCodec::encode)
                },
                externalLrcJson = if (LyricsSlot.EXTERNAL_LRC in payload.preservedSlots) {
                    PRESERVE_STAGED_LYRICS_SLOT_SENTINEL
                } else {
                    payload.slots.externalLrc
                        ?.takeIf { it.lines.isNotEmpty() }
                        ?.let(LyricsDocumentCodec::encode)
                },
                externalTtmlJson = if (LyricsSlot.EXTERNAL_TTML in payload.preservedSlots) {
                    PRESERVE_STAGED_LYRICS_SLOT_SENTINEL
                } else {
                    payload.slots.externalTtml
                        ?.takeIf { it.lines.isNotEmpty() }
                        ?.let(LyricsDocumentCodec::encode)
                },
            )
        }
        lyricsDao.insertPending(pending)
    }

    suspend fun selectPendingLyrics(source: String, target: String, songIds: List<String>) {
        check(lyricsDao.selectPendingLyrics(source, target, songIds) == songIds.size) {
            "Incomplete DEVICE lyrics staging"
        }
    }

    suspend fun discardStagedLyrics(scanId: String) {
        if (scanId.isBlank()) return
        lyricsDao.deletePendingScan(scanId)
    }

    private suspend fun promoteStagedLyrics(
        scanId: String,
        mode: LyricsStagingMode,
    ) {
        when (mode) {
            LyricsStagingMode.FULL_REPLACE -> {
                lyricsDao.deleteEmbeddedLyricsReplacedByPending(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
                lyricsDao.deleteExternalLrcLyricsReplacedByPending(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
                lyricsDao.deleteExternalTtmlLyricsReplacedByPending(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
                lyricsDao.promotePendingEmbedded(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
            }
            LyricsStagingMode.EXTERNAL_ONLY -> {
                lyricsDao.deleteExternalLrcLyricsReplacedByPending(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
                lyricsDao.deleteExternalTtmlLyricsReplacedByPending(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
            }
        }
        lyricsDao.promotePendingExternalLrc(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
        lyricsDao.promotePendingExternalTtml(scanId, PRESERVE_STAGED_LYRICS_SLOT_SENTINEL)
        lyricsDao.deletePendingScan(scanId)
    }

    suspend fun save(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncremental(
        songs,
        lastScanAtMs,
        lastScanSource,
        totalSizeMb,
        sortField,
        sortDirection,
        fastScrollSectionTargets,
    )

    suspend fun syncIncremental(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncrementalInternal(
        songs = songs,
        lastScanAtMs = lastScanAtMs,
        lastScanSource = lastScanSource,
        totalSizeMb = totalSizeMb,
        sortField = sortField,
        sortDirection = sortDirection,
        fastScrollSectionTargets = fastScrollSectionTargets,
    )

    suspend fun commitScan(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncrementalInternal(
        songs = songs,
        lastScanAtMs = lastScanAtMs,
        lastScanSource = lastScanSource,
        totalSizeMb = totalSizeMb,
        sortField = sortField,
        sortDirection = sortDirection,
        fastScrollSectionTargets = fastScrollSectionTargets,
    )

    internal suspend fun commitUserExclusionAuthority(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        exclusion: LibraryUserExclusion,
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncrementalInternal(
        songs = songs,
        lastScanAtMs = lastScanAtMs,
        lastScanSource = lastScanSource,
        totalSizeMb = totalSizeMb,
        sortField = sortField,
        sortDirection = sortDirection,
        fastScrollSectionTargets = fastScrollSectionTargets,
        userExclusion = exclusion,
    )

    internal suspend fun commitManualDeleteAuthority(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        exclusion: LibraryUserExclusion? = null,
        followupOutboxItems: List<LibraryFollowupOutboxItem> = emptyList(),
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncrementalInternal(
        songs = songs,
        lastScanAtMs = lastScanAtMs,
        lastScanSource = lastScanSource,
        totalSizeMb = totalSizeMb,
        sortField = sortField,
        sortDirection = sortDirection,
        fastScrollSectionTargets = fastScrollSectionTargets,
        userExclusion = exclusion,
        followupOutboxItems = followupOutboxItems,
    )

    internal suspend fun commitAutoSyncSnapshotAuthority(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        state: PersistedLibraryState,
        autoSyncStateMutation: LibraryAutoSyncStateMutation,
        followupOutboxItems: List<LibraryFollowupOutboxItem>,
        stagedLyricsId: String? = null,
        stagedLyricsMode: LyricsStagingMode = LyricsStagingMode.FULL_REPLACE,
        stagedExternalLyricsId: String? = null,
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncrementalInternal(
        songs = songs,
        lastScanAtMs = lastScanAtMs,
        lastScanSource = lastScanSource,
        totalSizeMb = totalSizeMb,
        sortField = sortField,
        sortDirection = sortDirection,
        fastScrollSectionTargets = fastScrollSectionTargets,
        authorityState = state,
        stagedLyricsId = stagedLyricsId,
        stagedLyricsMode = stagedLyricsMode,
        stagedExternalLyricsId = stagedExternalLyricsId,
        followupOutboxItems = followupOutboxItems,
        autoSyncStateMutation = autoSyncStateMutation,
    )

    /**
     * AUTO-only canonical delta authority. Presentation order and browse groups are derived cache,
     * so this transaction invalidates their persisted validity markers instead of rebuilding the
     * entire 10k+ catalog under the final publication gate.
     */
    internal suspend fun commitAutoSyncDeltaAuthority(
        delta: LibraryAutoSyncStoreDelta,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        state: PersistedLibraryState,
        autoSyncStateMutation: LibraryAutoSyncStateMutation,
        followupOutboxItems: List<LibraryFollowupOutboxItem>,
        stagedLyricsId: String? = null,
        stagedLyricsMode: LyricsStagingMode = LyricsStagingMode.FULL_REPLACE,
        stagedExternalLyricsId: String? = null,
    ): LibrarySyncResult {
        require(delta.snapshotSongCount >= delta.upsertRows.size - delta.removedCount)
        val upserts = delta.upsertRows.map { row ->
            row.song.copy(lyricsLoaded = false).toEntity(row.queueOrderHint)
        }
        val removeIds = delta.removedSongIds

        db.withTransaction {
            applyAutoSyncStateInTransaction(autoSyncStateMutation)
            obsoleteConfirmedMissingFollowupsForPresentSongs(
                sourceIdentity = state.sourceState.active?.sourceIdentity,
                presentSongIds = upserts.map(SongEntity::id),
            )
            invalidateSafMassDeletionProofForPresentSongs(
                sourceIdentity = state.sourceState.active?.sourceIdentity,
                presentSongIds = upserts.map(SongEntity::id),
            )
            followupOutboxItems.forEach { persistFollowupAndMembershipEvidence(it) }
            if (removeIds.isNotEmpty()) lyricsDao.deleteBySongIds(removeIds)
            stagedLyricsId?.let { scanId ->
                promoteStagedLyrics(scanId, stagedLyricsMode)
            }
            stagedExternalLyricsId?.let { scanId ->
                promoteStagedLyrics(scanId, LyricsStagingMode.EXTERNAL_ONLY)
            }
            if (removeIds.isNotEmpty()) songDao.deleteByIds(removeIds)
            if (upserts.isNotEmpty()) songDao.insertAll(upserts)

            // queueOrder/fast-scroll and browse_groups are not canonical authority. Existing rows
            // may remain as stale cache, but blank validity metadata forces cold-load recompute and
            // prevents those rows from being treated as authoritative after a crash/restart.
            metaDao.upsert(
                LibraryMetaEntity(
                    lastScanAtMs = lastScanAtMs,
                    lastScanSource = lastScanSource.name,
                    totalSizeMb = totalSizeMb,
                    songCount = delta.snapshotSongCount,
                ),
            )
            stateDao.upsert(state.toEntity())
        }
        return LibrarySyncResult(
            added = delta.addedCount,
            updated = delta.updatedCount,
            removed = delta.removedCount,
            unchanged = delta.unchangedCount,
        )
    }

    internal suspend fun commitScanAuthorityWithFollowups(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        state: PersistedLibraryState,
        stagedLyricsId: String? = null,
        followupOutboxItems: List<LibraryFollowupOutboxItem>,
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncrementalInternal(
        songs = songs,
        lastScanAtMs = lastScanAtMs,
        lastScanSource = lastScanSource,
        totalSizeMb = totalSizeMb,
        sortField = sortField,
        sortDirection = sortDirection,
        fastScrollSectionTargets = fastScrollSectionTargets,
        authorityState = state,
        stagedLyricsId = stagedLyricsId,
        followupOutboxItems = followupOutboxItems,
    )

    internal suspend fun commitScanAuthority(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        state: PersistedLibraryState,
        autoSyncStateMutation: LibraryAutoSyncStateMutation? = null,
        stagedLyricsId: String? = null,
        sortField: SongSortField? = null,
        sortDirection: SortDirection? = null,
        fastScrollSectionTargets: Map<String, Int>? = null,
    ): LibrarySyncResult = syncIncrementalInternal(
        songs = songs,
        lastScanAtMs = lastScanAtMs,
        lastScanSource = lastScanSource,
        totalSizeMb = totalSizeMb,
        sortField = sortField,
        sortDirection = sortDirection,
        fastScrollSectionTargets = fastScrollSectionTargets,
        authorityState = state,
        stagedLyricsId = stagedLyricsId,
        autoSyncStateMutation = autoSyncStateMutation,
    )

    private suspend fun syncIncrementalInternal(
        songs: List<Song>,
        lastScanAtMs: Long,
        lastScanSource: ScanSource,
        totalSizeMb: Int,
        sortField: SongSortField?,
        sortDirection: SortDirection?,
        fastScrollSectionTargets: Map<String, Int>?,
        authorityState: PersistedLibraryState? = null,
        stagedLyricsId: String? = null,
        stagedLyricsMode: LyricsStagingMode = LyricsStagingMode.FULL_REPLACE,
        stagedExternalLyricsId: String? = null,
        userExclusion: LibraryUserExclusion? = null,
        followupOutboxItems: List<LibraryFollowupOutboxItem> = emptyList(),
        autoSyncStateMutation: LibraryAutoSyncStateMutation? = null,
    ): LibrarySyncResult {
        val browseGroups = buildBrowseGroupEntities(songs)
        val existing = songDao.getAllSummariesOrdered().associateBy { it.id }
        val incomingIds = songs.mapTo(HashSet(songs.size), Song::id)
        val removeIds = (existing.keys - incomingIds).toList()
        val upserts = ArrayList<SongEntity>()
        val directlyLoadedLyrics = songs.mapNotNull { song ->
            song.lyricsDocument.takeIf { song.lyricsLoaded && it.lines.isNotEmpty() }?.let { document ->
                SongLyricsEntity(
                    songId = song.id,
                    slot = when {
                        document.origin != LyricsOrigin.EXTERNAL -> LyricsSlot.EMBEDDED
                        document.format == LyricsFormat.TTML -> LyricsSlot.EXTERNAL_TTML
                        else -> LyricsSlot.EXTERNAL_LRC
                    }.name,
                    revision = song.lyricsCacheRevision,
                    lyricsJson = LyricsDocumentCodec.encode(document),
                )
            }
        }

        var added = 0
        var updated = 0
        var unchanged = 0
        songs.forEachIndexed { index, song ->
            val old = existing[song.id]
            when {
                old == null -> {
                    added++
                    upserts += song.copy(lyricsLoaded = false).toEntity(index)
                }
                else -> {
                    val oldComparable = old.toSong().toEntity(old.queueOrder, "")
                    val incomingComparable = song.copy(
                        lyricsDocument = LyricsDocument(),
                        lyricsLoaded = false,
                    ).toEntity(index, "")
                    val metadataChanged = oldComparable.copy(queueOrder = 0) !=
                        incomingComparable.copy(queueOrder = 0)
                    val orderChanged = old.queueOrder != index
                    if (metadataChanged) {
                        upserts += song.copy(lyricsLoaded = false).toEntity(index)
                    }
                    if (metadataChanged || orderChanged) updated++ else unchanged++
                }
            }
        }

        db.withTransaction {
            userExclusion?.let { userExclusionDao.upsert(it.toEntity()) }
            autoSyncStateMutation?.let { applyAutoSyncStateInTransaction(it) }
            obsoleteConfirmedMissingFollowupsForPresentSongs(
                sourceIdentity = authorityState?.sourceState?.active?.sourceIdentity,
                presentSongIds = incomingIds,
            )
            invalidateSafMassDeletionProofForPresentSongs(
                sourceIdentity = authorityState?.sourceState?.active?.sourceIdentity,
                presentSongIds = incomingIds,
            )
            followupOutboxItems.forEach { persistFollowupAndMembershipEvidence(it) }
            if (removeIds.isNotEmpty()) lyricsDao.deleteBySongIds(removeIds)
            if (directlyLoadedLyrics.isNotEmpty()) lyricsDao.insertAll(directlyLoadedLyrics)
            stagedLyricsId?.let { scanId ->
                promoteStagedLyrics(scanId, stagedLyricsMode)
            }
            stagedExternalLyricsId?.let { scanId ->
                promoteStagedLyrics(scanId, LyricsStagingMode.EXTERNAL_ONLY)
            }
            songDao.syncIncremental(upserts, removeIds, songs.map(Song::id))
            browseGroupDao.replaceAll(browseGroups.artistGroups, browseGroups.albumGroups)
            lyricsDao.deleteOrphans()
            metaDao.upsert(
                LibraryMetaEntity(
                    lastScanAtMs = lastScanAtMs,
                    lastScanSource = lastScanSource.name,
                    totalSizeMb = totalSizeMb,
                    songCount = songs.size,
                    sortField = sortField?.storageValue.orEmpty(),
                    sortDirection = sortDirection?.storageValue.orEmpty(),
                    fastScrollSectionsJson = encodeSectionTargets(fastScrollSectionTargets),
                    browseArtistConfigKey = browseGroups.artistConfigKey,
                    artistBrowseSortField = ArtistBrowseSortField.TITLE.storageValue,
                    artistBrowseSortDirection = SortDirection.ASC.storageValue,
                    artistBrowseFastScrollSectionsJson = encodeSectionTargets(
                        browseGroups.artistFastScrollSectionTargets,
                    ),
                    albumBrowseSortField = AlbumBrowseSortField.TITLE.storageValue,
                    albumBrowseSortDirection = SortDirection.ASC.storageValue,
                    albumBrowseFastScrollSectionsJson = encodeSectionTargets(
                        browseGroups.albumFastScrollSectionTargets,
                    ),
                ),
            )
            authorityState?.let { stateDao.upsert(it.toEntity()) }
        }
        return LibrarySyncResult(
            added = added,
            updated = updated,
            removed = removeIds.size,
            unchanged = unchanged,
        )
    }

    private suspend fun persistFollowupAndMembershipEvidence(item: LibraryFollowupOutboxItem) {
        if (
            item.action == LibraryFollowupProtocol.PLAYLIST_REMOVE_CONFIRMED_MISSING &&
            item.removalReason == MembershipRemovalReason.CONFIRMED_MISSING &&
            item.evidenceRevision.isNotBlank()
        ) {
            membershipEvidenceDao.upsert(
                LibraryMembershipEvidenceEntity(
                    source = item.sourceIdentity.source.storageValue,
                    stableIdentity = item.sourceIdentity.stableIdentity,
                    stableObjectKey = item.stableObjectKey,
                    songId = LibraryFollowupProtocol.playlistRemovalSongId(item.payload),
                    removalReason = item.removalReason.name,
                    evidenceRevision = item.evidenceRevision,
                    libraryRevision = item.libraryRevision,
                    observedAtMs = item.createdAtMs,
                ),
            )
        }
        followupOutboxDao.upsert(item.toEntity())
    }

    private suspend fun obsoleteConfirmedMissingFollowupsForPresentSongs(
        sourceIdentity: SourceIdentityKey?,
        presentSongIds: Collection<String>,
    ) {
        if (sourceIdentity == null || presentSongIds.isEmpty()) return
        presentSongIds.asSequence()
            .filter(String::isNotBlank)
            .distinct()
            .chunked(FOLLOWUP_OBJECT_KEY_DELETE_BATCH_SIZE)
            .forEach { stableObjectKeys ->
                followupOutboxDao.deleteBySourceObjectKeys(
                    source = sourceIdentity.source.storageValue,
                    stableIdentity = sourceIdentity.stableIdentity,
                    action = LibraryFollowupProtocol.PLAYLIST_REMOVE_CONFIRMED_MISSING,
                    stableObjectKeys = stableObjectKeys,
                )
                followupOutboxDao.deleteBySourceObjectKeys(
                    source = sourceIdentity.source.storageValue,
                    stableIdentity = sourceIdentity.stableIdentity,
                    action = LibraryFollowupProtocol.PLAYLIST_REMOVE_MANUAL_DELETE,
                    stableObjectKeys = stableObjectKeys,
                )
                membershipEvidenceDao.deleteBySourceObjectKeys(
                    source = sourceIdentity.source.storageValue,
                    stableIdentity = sourceIdentity.stableIdentity,
                    stableObjectKeys = stableObjectKeys,
                )
            }
    }

    /**
     * Authority-level proof invalidation. FULL scans do not necessarily pass through the SAF AUTO
     * planner, so every authoritative FOLDER commit also applies the same Present > Missing rule to
     * the durable mass-deletion retry row inside the Room transaction.
     */
    private suspend fun invalidateSafMassDeletionProofForPresentSongs(
        sourceIdentity: SourceIdentityKey?,
        presentSongIds: Collection<String>,
    ) {
        if (sourceIdentity?.source != ScanSource.FOLDER || presentSongIds.isEmpty()) return
        val retryKey = LibraryRetryKey.safMassDeletionVerify()
        val existing = retryItemDao.getByKeys(
            source = sourceIdentity.source.storageValue,
            stableIdentity = sourceIdentity.stableIdentity,
            retryKeys = listOf(retryKey),
        ).firstOrNull()?.toModel() ?: return
        val reconciled = SafMassDeletionConfirmationPlanner.invalidatePresentEvidence(
            existing = existing,
            observedPresentStableObjectKeys = presentSongIds
                .asSequence()
                .filter(String::isNotBlank)
                .toSet(),
        ) ?: return
        if (reconciled != existing) {
            retryItemDao.upsertAll(listOf(reconciled.toEntity()))
        }
    }

    suspend fun updateCoverColorArgb(songId: String, coverColorArgb: Int) {
        songDao.updateCoverColorArgb(songId, coverColorArgb)
    }

    suspend fun updateLoudnessAnalyses(updates: Map<String, LoudnessAnalysis>) {
        if (updates.isEmpty()) return
        db.withTransaction {
            updates.forEach { (songId, analysis) ->
                val current = songDao.getById(songId) ?: return@forEach
                if (!analysis.matchesSource(current.sizeBytes, current.dateModifiedMs)) return@forEach
                songDao.updateLoudnessAnalysis(
                    songId = songId,
                    integratedLufs = analysis.integratedLufs,
                    samplePeak = analysis.samplePeak,
                    trackGainDb = analysis.trackGainDb,
                    sourceSizeBytes = analysis.sourceSizeBytes,
                    sourceModifiedMs = analysis.sourceModifiedMs,
                    analyzerRevision = analysis.analyzerRevision,
                )
            }
        }
    }

    suspend fun updatePresentation(
        songIds: List<String>,
        sortField: SongSortField,
        sortDirection: SortDirection,
        fastScrollSectionTargets: Map<String, Int>?,
    ) {
        db.withTransaction {
            val meta = metaDao.get() ?: return@withTransaction
            songDao.updateQueueOrders(songIds)
            metaDao.upsert(
                meta.copy(
                    sortField = sortField.storageValue,
                    sortDirection = sortDirection.storageValue,
                    fastScrollSectionsJson = encodeSectionTargets(fastScrollSectionTargets),
                ),
            )
        }
    }

    suspend fun updateBrowseGroups(
        artistGroups: List<BrowseGroup>,
        albumGroups: List<BrowseGroup>,
        artistConfigKey: String,
        artistSortField: ArtistBrowseSortField,
        artistSortDirection: SortDirection,
        artistFastScrollSectionTargets: Map<String, Int>?,
        albumSortField: AlbumBrowseSortField,
        albumSortDirection: SortDirection,
        albumFastScrollSectionTargets: Map<String, Int>?,
    ) {
        val artistEntities = artistGroups.mapIndexed { index, group ->
            group.toEntity(BROWSE_GROUP_KIND_ARTIST, index)
        }
        val albumEntities = albumGroups.mapIndexed { index, group ->
            group.toEntity(BROWSE_GROUP_KIND_ALBUM, index)
        }
        db.withTransaction {
            val meta = metaDao.get() ?: return@withTransaction
            browseGroupDao.replaceAll(artistEntities, albumEntities)
            metaDao.upsert(
                meta.copy(
                    browseArtistConfigKey = artistConfigKey,
                    artistBrowseSortField = artistSortField.storageValue,
                    artistBrowseSortDirection = artistSortDirection.storageValue,
                    artistBrowseFastScrollSectionsJson = encodeSectionTargets(artistFastScrollSectionTargets),
                    albumBrowseSortField = albumSortField.storageValue,
                    albumBrowseSortDirection = albumSortDirection.storageValue,
                    albumBrowseFastScrollSectionsJson = encodeSectionTargets(albumFastScrollSectionTargets),
                ),
            )
        }
    }

    internal suspend fun clearAuthority(state: PersistedLibraryState) {
        db.withTransaction {
            lyricsDao.deleteAllPending()
            lyricsDao.deleteAll()
            songDao.deleteAll()
            browseGroupDao.deleteAll()
            metaDao.deleteAll()
            syncStateDao.deleteAll()
            retryItemDao.deleteAll()
            // User exclusions, durable follow-up outbox, and its membership evidence survive user clear by contract.
            stateDao.upsert(state.toEntity())
        }
    }

    suspend fun clear() {
        db.withTransaction {
            lyricsDao.deleteAllPending()
            lyricsDao.deleteAll()
            songDao.deleteAll()
            browseGroupDao.deleteAll()
            metaDao.deleteAll()
            syncStateDao.deleteAll()
            retryItemDao.deleteAll()
            // Do not DELETE ALL exclusions/outbox/membership evidence here; invalidation is action-specific.
        }
    }

    private fun buildBrowseGroupEntities(songs: List<Song>): PersistedBrowseGroups {
        val artists = LibraryBrowse.groupByArtist(songs)
        val albums = LibraryBrowse.groupByAlbum(songs)
        return PersistedBrowseGroups(
            artistGroups = artists.mapIndexed { index, group ->
                group.toEntity(BROWSE_GROUP_KIND_ARTIST, index)
            },
            albumGroups = albums.mapIndexed { index, group ->
                group.toEntity(BROWSE_GROUP_KIND_ALBUM, index)
            },
            artistFastScrollSectionTargets = LibraryFastScrollIndex.sectionTargets(artists.map(BrowseGroup::title)),
            albumFastScrollSectionTargets = LibraryFastScrollIndex.sectionTargets(albums.map(BrowseGroup::title)),
            artistConfigKey = ArtistNames.currentConfig().cacheKey(),
        )
    }

    private fun encodeSectionTargets(targets: Map<String, Int>?): String {
        if (targets.isNullOrEmpty()) return ""
        val json = JSONObject()
        targets.forEach { (section, index) -> json.put(section, index) }
        return json.toString()
    }

    private fun decodeSectionTargets(json: String): Map<String, Int>? {
        if (json.isBlank()) return null
        return runCatching {
            val obj = JSONObject(json)
            buildMap {
                obj.keys().forEach { key ->
                    put(key, obj.getInt(key))
                }
            }
        }.getOrNull()
    }
}

private data class PersistedBrowseGroups(
    val artistGroups: List<BrowseGroupEntity>,
    val albumGroups: List<BrowseGroupEntity>,
    val artistFastScrollSectionTargets: Map<String, Int>,
    val albumFastScrollSectionTargets: Map<String, Int>,
    val artistConfigKey: String,
)

private const val SONG_SUMMARY_QUERY_BATCH_SIZE = 500
private const val FOLLOWUP_OBJECT_KEY_DELETE_BATCH_SIZE = 500
private const val PRESERVE_STAGED_LYRICS_SLOT_SENTINEL = "__MICA_PRESERVE_SLOT__"
