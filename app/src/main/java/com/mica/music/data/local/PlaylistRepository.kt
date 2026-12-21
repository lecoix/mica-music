package com.mica.music.data.local

import androidx.room.withTransaction
import com.mica.music.data.SortDirection
import com.mica.music.data.SongSortField
import com.mica.music.data.UserPlaylist
import com.mica.music.data.library.LibraryConfirmedMissingFollowup
import com.mica.music.data.library.LibraryFollowupOutboxItem
import com.mica.music.data.library.LibraryFollowupProtocol
import com.mica.music.data.library.MembershipRemovalReason

internal data class PlaylistStorageSnapshot(
    val playlists: List<UserPlaylist>,
    val revision: Long,
)

internal class PlaylistRepository(
    private val database: MicaDatabase,
) {
    private val dao = database.playlistDao()
    private val followupDao = database.libraryFollowupOutboxDao()
    private val membershipEvidenceDao = database.libraryMembershipEvidenceDao()
    private val songDao = database.songDao()
    private val libraryStateDao = database.libraryStateDao()

    suspend fun load(): List<UserPlaylist> = loadSnapshot().playlists

    suspend fun loadSnapshot(): PlaylistStorageSnapshot = database.withTransaction {
        PlaylistStorageSnapshot(
            playlists = loadPlaylistsInTransaction(),
            revision = currentRevisionInTransaction(),
        )
    }

    suspend fun currentRevision(): Long = database.withTransaction {
        currentRevisionInTransaction()
    }

    suspend fun insertPlaylist(playlist: UserPlaylist, position: Int): Long =
        database.withTransaction {
            dao.replacePlaylist(playlist.toEntity(position), playlist.toSongEntities())
            bumpRevisionInTransaction()
        }

    suspend fun updatePlaylistMetadata(playlist: UserPlaylist, position: Int): Long =
        database.withTransaction {
            dao.updatePlaylist(playlist.toEntity(position))
            bumpRevisionInTransaction()
        }

    suspend fun replacePlaylist(playlist: UserPlaylist, position: Int): Long =
        database.withTransaction {
            dao.replacePlaylist(playlist.toEntity(position), playlist.toSongEntities())
            bumpRevisionInTransaction()
        }

    suspend fun addSong(playlistId: String, songId: String, position: Int): Long =
        database.withTransaction {
            dao.insertSongs(listOf(PlaylistSongEntity(playlistId, songId, position)))
            bumpRevisionInTransaction()
        }

    suspend fun deletePlaylist(playlistId: String): Long =
        database.withTransaction {
            dao.deletePlaylist(playlistId)
            bumpRevisionInTransaction()
        }

    suspend fun moveSong(
        playlist: UserPlaylist,
        playlistPosition: Int,
        songId: String,
        fromIndex: Int,
        toIndex: Int,
    ): Long = database.withTransaction {
            dao.moveSongAndUpdatePlaylist(
                playlist.toEntity(playlistPosition),
                songId,
                fromIndex,
                toIndex,
            )
            bumpRevisionInTransaction()
        }

    suspend fun removeSong(
        playlist: UserPlaylist,
        playlistPosition: Int,
        songId: String,
        removedIndex: Int,
    ): Long = database.withTransaction {
            dao.removeSongAndUpdatePlaylist(
                playlist.toEntity(playlistPosition),
                songId,
                removedIndex,
            )
            bumpRevisionInTransaction()
        }

    // The library can republish this ID while the immediate cleanup waits for a
    // playlist writer. Check membership in the same transaction as the deletion.
    suspend fun removeSongEverywhereIfAbsent(songId: String): Long? = database.withTransaction {
        if (songDao.getIdsByIds(listOf(songId)).isNotEmpty()) return@withTransaction null
        dao.removeSongEverywhere(songId)
        bumpRevisionInTransaction()
    }

    suspend fun consumeConfirmedMissingFollowup(
        expected: LibraryFollowupOutboxItem,
        songId: String,
    ): PlaylistFollowupConsumeOutcome {
        val batch = consumeConfirmedMissingFollowups(
            listOf(LibraryConfirmedMissingFollowup(expected, songId)),
        )
        val disposition = batch.dispositions[expected.eventId]
            ?: PlaylistFollowupDisposition.REJECTED
        return PlaylistFollowupConsumeOutcome(
            acknowledged = disposition != PlaylistFollowupDisposition.REJECTED,
            disposition = disposition,
            playlistRevision = batch.playlistRevision,
            playlists = batch.playlists,
        )
    }

    /**
     * Validates and consumes one bounded outbox batch in a single Room transaction.
     *
     * APPLIED events are coalesced into one playlist mutation: every affected playlist is compacted
     * once, playlist revision is bumped once, and the post-commit snapshot is materialized once.
     * OBSOLETE/ALREADY_CONSUMED/REJECTED events never force a playlist snapshot read.
     */
    suspend fun consumeConfirmedMissingFollowups(
        requests: List<LibraryConfirmedMissingFollowup>,
    ): PlaylistFollowupBatchOutcome = database.withTransaction {
        if (requests.isEmpty()) return@withTransaction PlaylistFollowupBatchOutcome(emptyMap())

        val distinctRequests = requests.distinctBy { it.item.eventId }
        val persistedByEventId = followupDao.getByIds(
            distinctRequests.map { it.item.eventId },
        ).associateBy(LibraryFollowupOutboxEntity::eventId)
        val persistedState = libraryStateDao.get()?.toModel()
        val dispositions = linkedMapOf<String, PlaylistFollowupDisposition>()
        val validated = linkedMapOf<String, Pair<LibraryConfirmedMissingFollowup, LibraryFollowupOutboxItem>>()

        distinctRequests.forEach { request ->
            val expected = request.item
            val persistedEntity = persistedByEventId[expected.eventId]
            if (persistedEntity == null) {
                dispositions[expected.eventId] = PlaylistFollowupDisposition.ALREADY_CONSUMED
                return@forEach
            }
            val persisted = persistedEntity.toModel()
            val validConfirmedMissing =
                persisted.action == LibraryFollowupProtocol.PLAYLIST_REMOVE_CONFIRMED_MISSING &&
                    persisted.removalReason == MembershipRemovalReason.CONFIRMED_MISSING
            val validManualDelete =
                persisted.action == LibraryFollowupProtocol.PLAYLIST_REMOVE_MANUAL_DELETE &&
                    (persisted.removalReason == MembershipRemovalReason.CONFIRMED_MISSING ||
                        persisted.removalReason == MembershipRemovalReason.USER_EXCLUDED)
            if (
                persisted != expected ||
                (!validConfirmedMissing && !validManualDelete) ||
                persisted.evidenceRevision.isBlank() ||
                persistedState == null
            ) {
                dispositions[expected.eventId] = PlaylistFollowupDisposition.REJECTED
                return@forEach
            }
            validated[expected.eventId] = request to persisted
        }

        val activeSourceIdentity = persistedState?.sourceState?.active?.sourceIdentity
        val activeObjectKeys = validated.values.flatMap { (request, persisted) ->
            if (persisted.sourceIdentity == activeSourceIdentity) {
                listOf(persisted.stableObjectKey, request.songId)
            } else {
                emptyList()
            }
        }.distinct()
        val presentActiveObjectKeys = if (activeObjectKeys.isEmpty()) {
            emptySet()
        } else {
            songDao.getIdsByIds(activeObjectKeys).toHashSet()
        }

        val evidenceByIdentity = buildMap {
            validated.values
                .filter { (_, persisted) ->
                    persisted.action == LibraryFollowupProtocol.PLAYLIST_REMOVE_CONFIRMED_MISSING
                }
                .groupBy { (_, persisted) -> persisted.sourceIdentity }
                .forEach { (sourceIdentity, group) ->
                    membershipEvidenceDao.getBySourceObjectKeys(
                        source = sourceIdentity.source.storageValue,
                        stableIdentity = sourceIdentity.stableIdentity,
                        stableObjectKeys = group.map { (_, persisted) -> persisted.stableObjectKey }.distinct(),
                    ).forEach { evidence ->
                        put(
                            Triple(evidence.source, evidence.stableIdentity, evidence.stableObjectKey),
                            evidence,
                        )
                    }
                }
        }

        val obsoleteEventIds = mutableListOf<String>()
        val appliedEventIds = mutableListOf<String>()
        val appliedSongIds = mutableListOf<String>()
        validated.forEach { (eventId, pair) ->
            val (request, persisted) = pair
            val objectIsPresentAgain =
                persisted.sourceIdentity == activeSourceIdentity &&
                    (persisted.stableObjectKey in presentActiveObjectKeys ||
                        request.songId in presentActiveObjectKeys)
            val removalEvidenceStillCurrent = when (persisted.action) {
                LibraryFollowupProtocol.PLAYLIST_REMOVE_MANUAL_DELETE -> true
                else -> {
                    val currentEvidence = evidenceByIdentity[
                        Triple(
                            persisted.sourceIdentity.source.storageValue,
                            persisted.sourceIdentity.stableIdentity,
                            persisted.stableObjectKey,
                        )
                    ]
                    currentEvidence?.removalReason == MembershipRemovalReason.CONFIRMED_MISSING.name &&
                        currentEvidence.evidenceRevision == persisted.evidenceRevision &&
                        currentEvidence.songId == request.songId
                }
            }

            if (objectIsPresentAgain || !removalEvidenceStillCurrent) {
                dispositions[eventId] = PlaylistFollowupDisposition.OBSOLETE
                obsoleteEventIds += eventId
            } else {
                dispositions[eventId] = PlaylistFollowupDisposition.APPLIED
                appliedEventIds += eventId
                appliedSongIds += request.songId
            }
        }

        val acknowledgedEventIds = obsoleteEventIds + appliedEventIds
        if (appliedEventIds.isEmpty()) {
            if (acknowledgedEventIds.isNotEmpty()) {
                check(followupDao.deleteByIds(acknowledgedEventIds) == acknowledgedEventIds.size) {
                    "followup batch acknowledgement mismatch"
                }
            }
            return@withTransaction PlaylistFollowupBatchOutcome(dispositions = dispositions)
        }

        dao.removeSongsEverywhere(appliedSongIds)
        val playlistRevision = bumpRevisionInTransaction()
        check(followupDao.deleteByIds(acknowledgedEventIds) == acknowledgedEventIds.size) {
            "followup batch acknowledgement mismatch"
        }
        PlaylistFollowupBatchOutcome(
            dispositions = dispositions,
            playlistRevision = playlistRevision,
            playlists = loadPlaylistsInTransaction(),
        )
    }

    private suspend fun loadPlaylistsInTransaction(): List<UserPlaylist> {
        val playlists = dao.getPlaylists()
        val songsByPlaylist = dao.getSongs().groupBy(PlaylistSongEntity::playlistId)
        return playlists.map { entity ->
            UserPlaylist(
                id = entity.id,
                name = entity.name,
                songIds = songsByPlaylist[entity.id].orEmpty().map(PlaylistSongEntity::songId),
                sortField = SongSortField.fromStorage(entity.sortField),
                sortDirection = SortDirection.fromStorage(entity.sortDirection),
                coverSongId = entity.coverSongId,
                customCoverPath = entity.customCoverPath,
            )
        }
    }

    private suspend fun currentRevisionInTransaction(): Long {
        dao.ensureState(PlaylistStateEntity())
        return requireNotNull(dao.getRevision())
    }

    private suspend fun bumpRevisionInTransaction(): Long {
        dao.ensureState(PlaylistStateEntity())
        check(dao.incrementRevision() == 1) { "playlist_state revision row missing" }
        return requireNotNull(dao.getRevision())
    }

    suspend fun replaceAll(playlists: List<UserPlaylist>): Long = database.withTransaction {
            dao.replaceAll(
                playlists = playlists.mapIndexed { index, playlist -> playlist.toEntity(index) },
                songs = playlists.flatMap { it.toSongEntities() },
            )
            bumpRevisionInTransaction()
        }

    suspend fun migrateSongIds(mapping: Map<String, String>): PlaylistStorageSnapshot {
        if (mapping.isEmpty()) return loadSnapshot()
        return database.withTransaction {
            val migrated = loadPlaylistsInTransaction().map { playlist ->
                playlist.copy(
                    songIds = playlist.songIds.map { mapping[it] ?: it }.distinct(),
                    coverSongId = playlist.coverSongId?.let { mapping[it] ?: it },
                )
            }
            dao.replaceAll(
                playlists = migrated.mapIndexed { index, playlist -> playlist.toEntity(index) },
                songs = migrated.flatMap { it.toSongEntities() },
            )
            val nextRevision = bumpRevisionInTransaction()
            PlaylistStorageSnapshot(
                playlists = migrated,
                revision = nextRevision,
            )
        }
    }
}

internal enum class PlaylistFollowupDisposition {
    APPLIED,
    OBSOLETE,
    ALREADY_CONSUMED,
    REJECTED,
}

internal data class PlaylistFollowupConsumeOutcome(
    val acknowledged: Boolean,
    val disposition: PlaylistFollowupDisposition,
    val playlistRevision: Long?,
    /** Durable playlists at [playlistRevision]; only present when the disposition is APPLIED. */
    val playlists: List<UserPlaylist>? = null,
)

internal data class PlaylistFollowupBatchOutcome(
    val dispositions: Map<String, PlaylistFollowupDisposition>,
    val playlistRevision: Long? = null,
    /** Durable playlists at [playlistRevision]; materialized at most once per APPLIED batch. */
    val playlists: List<UserPlaylist>? = null,
) {
    val acknowledgedCount: Int
        get() = dispositions.values.count { it != PlaylistFollowupDisposition.REJECTED }
}

private fun UserPlaylist.toEntity(position: Int): PlaylistEntity = PlaylistEntity(
    id = id,
    name = name,
    sortField = sortField.storageValue,
    sortDirection = sortDirection.storageValue,
    coverSongId = coverSongId,
    customCoverPath = customCoverPath,
    position = position,
)

private fun UserPlaylist.toSongEntities(): List<PlaylistSongEntity> =
    songIds.mapIndexed { index, songId -> PlaylistSongEntity(id, songId, index) }
