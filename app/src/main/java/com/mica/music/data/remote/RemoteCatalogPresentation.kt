package com.mica.music.data.remote

import com.mica.music.data.PlayStats
import com.mica.music.data.PlayStatsSnapshot
import com.mica.music.data.Song
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Immutable presentation. Statistics replace a single page and share the catalog's ID index. */
class RemoteSongList private constructor(
    private val pages: List<List<Song>>,
    private val positions: Map<String, Int>,
    override val size: Int,
    val metadataRevision: Long,
) : AbstractList<Song>(), RandomAccess {
    override fun get(index: Int): Song = pages[index / PAGE][index % PAGE]
    internal fun positionOf(id: String): Int? = positions[id]
    fun songById(id: String): Song? = positions[id]?.let(::get)

    // StateFlow and Compose compare successive values. Unchanged pages compare by identity.
    override fun equals(other: Any?): Boolean =
        if (other is RemoteSongList) pages == other.pages else super.equals(other)

    override fun hashCode(): Int = super.hashCode()

    internal fun withStats(updates: Map<String, PlayStats>) =
        patch(updates, advanceMetadataRevision = false) { old, stats -> old.withStats(stats) }

    internal fun withMetadata(updates: Map<String, Song>) =
        patch(updates, advanceMetadataRevision = true) { old, song -> song.withStats(old.stats()) }

    private inline fun <T> patch(
        updates: Map<String, T>,
        advanceMetadataRevision: Boolean,
        transform: (Song, T) -> Song,
    ): RemoteSongList {
        if (updates.isEmpty()) return this
        var copy: MutableList<List<Song>>? = null
        val edited = mutableMapOf<Int, MutableList<Song>>()
        for ((id, change) in updates) {
            val index = positions[id] ?: continue
            val old = get(index)
            val next = transform(old, change)
            if (old === next) continue
            val page = index / PAGE
            val target = copy ?: pages.toMutableList().also { copy = it }
            edited.getOrPut(page) { pages[page].toMutableList().also { target[page] = it } }[index % PAGE] = next
        }
        val nextPages = copy ?: return this
        val nextMetadataRevision = if (advanceMetadataRevision) {
            nextMetadataRevisionCounter.incrementAndGet()
        } else {
            metadataRevision
        }
        return RemoteSongList(nextPages, positions, size, nextMetadataRevision)
    }

    companion object {
        private const val PAGE = 128
        private val nextMetadataRevisionCounter = AtomicLong(0L)
        internal val Empty = RemoteSongList(emptyList(), emptyMap(), 0, metadataRevision = 0L)

        internal fun from(songs: List<Song>): RemoteSongList {
            if (songs.isEmpty()) return Empty
            val positions = HashMap<String, Int>(songs.size)
            songs.forEachIndexed { index, song -> positions[song.id] = index }
            return RemoteSongList(
                pages = songs.chunked(PAGE),
                positions = positions,
                size = songs.size,
                metadataRevision = nextMetadataRevisionCounter.incrementAndGet(),
            )
        }
    }
}

private fun Song.stats() = PlayStats(playCount, lastPlayedAtMs, totalListenSeconds)

private fun Song.withStats(stats: PlayStats): Song {
    val merged = mergePlayStats(stats(), stats)
    if (merged.count == playCount && merged.lastPlayedAtMs == lastPlayedAtMs &&
        merged.totalListenSeconds == totalListenSeconds
    ) return this
    return copy(playCount = merged.count, lastPlayedAtMs = merged.lastPlayedAtMs,
        totalListenSeconds = merged.totalListenSeconds)
}

/**
 * Owned by the ViewModel's main dispatcher. Only immutable inputs cross to the builder.
 * A pending generation records live deltas while the builder reads preferences off main.
 */
internal class RemoteCatalogPresentation(
    private val readHistory: suspend (Collection<String>) -> PlayStatsSnapshot,
    private val refreshQueue: (Map<String, Song>) -> Unit = {},
    private val project: (RemoteTrackSummary) -> Song = { it.toPlaybackSong() },
) {
    private val published = MutableStateFlow(RemoteSongList.Empty)
    val songs = published.asStateFlow()
    private var rows = emptyList<RemoteTrackSummary>()
    private var pending: MutableMap<String, PlayStats>? = mutableMapOf()
    private var generation = 0L
    private var closed = false

    fun close() {
        closed = true
        generation++
        pending = null
    }

    fun applyLive(id: String, stats: PlayStats) {
        if (closed || RemoteMediaIdCodec.decode(id) == null) return
        pending?.let { it[id] = mergePlayStats(it[id], stats) }
        published.value = published.value.withStats(mapOf(id to stats))
    }

    suspend fun replace(incoming: List<RemoteTrackSummary>) {
        if (closed) return
        val request = ++generation
        val updates = pending ?: mutableMapOf<String, PlayStats>()
        pending = updates
        val before = rows
        val previous = published.value
        try {
            val prepared = withContext(Dispatchers.Default) {
                val changed = mutableMapOf<String, Song>()
                if (incoming.size == before.size && incoming.indices.all { incoming[it].ref == before[it].ref }) {
                    incoming.forEachIndexed { i, row ->
                        if (i % 128 == 0) currentCoroutineContext().ensureActive()
                        if (row != before[i]) changed[previous[i].id] = project(row)
                    }
                    if (changed.isEmpty()) return@withContext null
                    return@withContext previous.withMetadata(changed) to changed
                }
                val added = mutableListOf<Int>()
                val next = incoming.mapIndexedTo(ArrayList(incoming.size)) { index, row ->
                    if (index % 128 == 0) currentCoroutineContext().ensureActive()
                    val oldIndex = previous.positionOf(row.mediaId)
                    if (oldIndex != null && row == before[oldIndex]) return@mapIndexedTo previous[oldIndex]
                    val song = project(row)
                    changed[song.id] = song
                    if (oldIndex == null) {
                        added.add(index)
                        song
                    } else song.withStats(previous[oldIndex].stats())
                }
                if (added.isNotEmpty()) {
                    val history = readHistory(added.map { next[it].id })
                    currentCoroutineContext().ensureActive()
                    for (i in added) next[i] = next[i].withStats(history[next[i].id])
                }
                RemoteSongList.from(next) to changed
            } ?: return
            currentCoroutineContext().ensureActive()
            if (generation != request) return
            rows = incoming
            published.value = prepared.first.withStats(updates)
            if (generation == request && prepared.second.isNotEmpty()) refreshQueue(prepared.second)
        } finally {
            if (generation == request) pending = null
        }
    }
}
