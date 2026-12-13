package com.mica.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface RemoteTrackDao {
    @Query("SELECT opaqueTrackId FROM remote_tracks WHERE sourceInstanceId = :id " +
        "UNION SELECT opaqueTrackId FROM remote_selected_tracks WHERE sourceInstanceId = :id")
    suspend fun mediaTrackIds(id: String): List<String>

    @Query(
        "SELECT * FROM remote_tracks WHERE sourceInstanceId = :sourceInstanceId " +
            "ORDER BY catalogPosition ASC",
    )
    suspend fun getForSource(sourceInstanceId: String): List<RemoteTrackEntity>

    @Query(
        "SELECT * FROM remote_tracks WHERE sourceInstanceId = :sourceInstanceId " +
            "AND opaqueTrackId IN (:opaqueTrackIds)",
    )
    suspend fun getByOpaqueIds(
        sourceInstanceId: String,
        opaqueTrackIds: List<String>,
    ): List<RemoteTrackEntity>

    @Query(
        "SELECT t.* FROM remote_tracks t " +
            "INNER JOIN remote_sources s ON s.id = t.sourceInstanceId " +
            "WHERE s.enabled = 1 " +
            "ORDER BY s.displayName COLLATE NOCASE ASC, s.id ASC, t.catalogPosition ASC",
    )
    suspend fun getForEnabledSources(): List<RemoteTrackEntity>

    @Query(
        "SELECT t.* FROM remote_tracks t " +
            "INNER JOIN remote_sources s ON s.id = t.sourceInstanceId " +
            "WHERE s.enabled = 1 " +
            "ORDER BY s.displayName COLLATE NOCASE ASC, s.id ASC, t.catalogPosition ASC",
    )
    fun observeForEnabledSources(): Flow<List<RemoteTrackEntity>>

    @Query("SELECT COUNT(*) FROM remote_tracks WHERE sourceInstanceId = :sourceInstanceId")
    suspend fun countForSource(sourceInstanceId: String): Int

    @Query(
        "SELECT EXISTS(SELECT 1 FROM remote_tracks WHERE sourceInstanceId = :sourceInstanceId " +
            "AND artworkOpaqueId = :artworkOpaqueId LIMIT 1)",
    )
    suspend fun hasArtworkRef(
        sourceInstanceId: String,
        artworkOpaqueId: String,
    ): Boolean

    @Query(
        "SELECT COALESCE(MAX(catalogPosition), -1) FROM remote_tracks " +
            "WHERE sourceInstanceId = :sourceInstanceId",
    )
    suspend fun maxCatalogPosition(sourceInstanceId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tracks: List<RemoteTrackEntity>)

    @Query(
        "DELETE FROM remote_tracks WHERE sourceInstanceId = :sourceInstanceId " +
            "AND NOT EXISTS (" +
            "SELECT 1 FROM remote_smb_scope_tracks m " +
            "INNER JOIN remote_smb_scopes s ON s.id = m.scopeId " +
            "WHERE s.sourceInstanceId = :sourceInstanceId " +
            "AND m.opaqueTrackId = remote_tracks.opaqueTrackId)",
    )
    suspend fun deleteUnscopedSmbTracks(sourceInstanceId: String): Int

    @Query("DELETE FROM remote_tracks WHERE sourceInstanceId = :sourceInstanceId")
    suspend fun clearSource(sourceInstanceId: String)

    @Transaction
    suspend fun replaceSourceCatalog(
        sourceInstanceId: String,
        tracks: List<RemoteTrackEntity>,
    ) {
        clearSource(sourceInstanceId)
        tracks.chunked(REMOTE_TRACK_INSERT_BATCH_SIZE).forEach { insertAll(it) }
    }
}

private const val REMOTE_TRACK_INSERT_BATCH_SIZE = 500
