package com.mica.music.data.remote.emby

import com.mica.music.data.remote.RemoteCatalogRepository
import com.mica.music.data.remote.RemoteOperationToken
import com.mica.music.data.remote.RemoteSourceOwner
import com.mica.music.data.remote.RemoteTrackSummary
import com.mica.music.data.remote.SecureRemoteCredentialStore
import java.io.IOException

internal data class EmbySyncResult(val sourceInstanceId: String, val configRevision: Long, val trackCount: Int)

/**
 * Narrow publication seam: the production adapter keeps RemoteCatalogRepository as authority;
 * JVM tests can verify pagination/stale ownership without an unsupported SQLite native runtime.
 */
internal interface EmbyCatalogStore {
    suspend fun sourceOwner(sourceInstanceId: String): RemoteSourceOwner?
    suspend fun publishCatalogIfCurrent(token: RemoteOperationToken, tracks: List<RemoteTrackSummary>): Boolean
    suspend fun publishCatalogIfCurrent(
        token: RemoteOperationToken,
        tracks: List<RemoteTrackSummary>,
        bumpRevisionWhenUnchanged: Boolean,
    ): Boolean = publishCatalogIfCurrent(token, tracks)
}

private class RepositoryEmbyCatalogStore(
    private val repository: RemoteCatalogRepository,
) : EmbyCatalogStore {
    override suspend fun sourceOwner(sourceInstanceId: String) = repository.sourceOwner(sourceInstanceId)
    override suspend fun publishCatalogIfCurrent(token: RemoteOperationToken, tracks: List<RemoteTrackSummary>) =
        repository.publishCatalogIfCurrent(token, tracks)
    override suspend fun publishCatalogIfCurrent(
        token: RemoteOperationToken,
        tracks: List<RemoteTrackSummary>,
        bumpRevisionWhenUnchanged: Boolean,
    ) = repository.publishCatalogIfCurrent(
        token = token,
        tracks = tracks,
        bumpRevisionWhenUnchanged = bumpRevisionWhenUnchanged,
    )
}

internal class EmbySourceSync(
    private val repository: EmbyCatalogStore,
    private val credentials: SecureRemoteCredentialStore,
    private val transport: EmbyJsonTransport = OkHttpEmbyJsonTransport(),
    private val pageSize: Int = EmbyProtocol.PAGE_SIZE,
) {
    constructor(
        repository: RemoteCatalogRepository,
        credentials: SecureRemoteCredentialStore,
        transport: EmbyJsonTransport = OkHttpEmbyJsonTransport(),
        pageSize: Int = EmbyProtocol.PAGE_SIZE,
    ) : this(RepositoryEmbyCatalogStore(repository), credentials, transport, pageSize)

    init { require(pageSize in 1..EmbyProtocol.PAGE_SIZE) }

    suspend fun sync(sourceInstanceId: String, limit: Int = MAX_TRACKS): EmbySyncResult =
        sync(sourceInstanceId, limit, bumpRevisionWhenUnchanged = true)

    suspend fun sync(
        sourceInstanceId: String,
        limit: Int,
        bumpRevisionWhenUnchanged: Boolean,
        expectedRevision: Long? = null,
    ): EmbySyncResult {
        val owner = repository.sourceOwner(sourceInstanceId) ?: throw IOException("Unknown Emby source")
        val session = EmbyCatalogClient(owner, credentials, transport)
            .beginSession(advanceCatalogRefresh = true)
        check(expectedRevision == null || session.operation.token.configRevision == expectedRevision) {
            "Remote source changed before automatic sync"
        }
        require(limit > 0) { "Emby catalog limit must be positive" }
        val hardCap = minOf(limit, MAX_TRACKS)
        val tracks = ArrayList<RemoteTrackSummary>(minOf(hardCap, pageSize))
        val seen = HashSet<String>()
        var total: Int? = null
        while (tracks.size < hardCap) {
            val requested = minOf(pageSize, hardCap - tracks.size)
            val page = session.page(tracks.size, requested)
            // The query is Audio-only. A skipped or duplicate row leaves an unproven gap
            // even when it occurs in the last page. Never publish that prefix as a snapshot.
            if (total == null) total = page.totalCount
            if (page.totalCount != total || page.rawCount > requested ||
                page.rawCount != page.tracks.size || tracks.size + page.rawCount > total ||
                (page.rawCount == 0 && tracks.size < total)
            ) {
                throw IOException("Incomplete or inconsistent Emby catalog page")
            }
            for (track in page.tracks) {
                if (!seen.add(track.ref.opaqueTrackId)) throw IOException("Repeated Emby catalog item")
                tracks += track
            }
            if (tracks.size == total) break
        }
        if (!repository.publishCatalogIfCurrent(session.operation.token, tracks, bumpRevisionWhenUnchanged)) {
            throw IOException("Emby source changed before catalog publication")
        }
        return EmbySyncResult(sourceInstanceId, session.operation.source.configRevision, tracks.size)
    }

    companion object { const val MAX_TRACKS = EmbyProtocol.MAX_TRACKS }
}
