package com.mica.music.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class LyricsCacheKey(
    val songId: String,
    val revision: String,
    val lyricsDataVersion: Int,
    val contentGeneration: Long = 0L,
)

internal class LyricsDocumentMemoryCache(
    private val maxBytes: Int = MAX_BYTES,
) {
    private val lock = Any()
    private val minimumEntryBytes = (maxBytes / MAX_ENTRIES).coerceAtLeast(1)
    private val entries = LinkedHashMap<LyricsCacheKey, LyricsDocument>(16, 0.75f, true)
    private var currentBytes = 0

    private fun entrySizeBytes(value: LyricsDocument): Int =
        value.estimatedRetainedBytes().coerceAtLeast(minimumEntryBytes)

    fun get(key: LyricsCacheKey): LyricsDocument? = synchronized(lock) {
        entries[key]
    }

    fun put(key: LyricsCacheKey, document: LyricsDocument) = synchronized(lock) {
        entries.remove(key)?.let { previous ->
            currentBytes -= entrySizeBytes(previous)
        }
        val addedBytes = entrySizeBytes(document)
        entries[key] = document
        currentBytes += addedBytes
        while (currentBytes > maxBytes && entries.isNotEmpty()) {
            val eldest = entries.entries.iterator().next()
            entries.remove(eldest.key)
            currentBytes -= entrySizeBytes(eldest.value)
        }
    }

    fun removeSongs(songIds: Set<String>) = synchronized(lock) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key.songId in songIds) {
                currentBytes -= entrySizeBytes(entry.value)
                iterator.remove()
            }
        }
    }

    fun songIds(): Set<String> = synchronized(lock) {
        entries.keys.mapTo(mutableSetOf(), LyricsCacheKey::songId)
    }

    fun clear() = synchronized(lock) {
        entries.clear()
        currentBytes = 0
    }

    internal fun sizeBytes(): Int = synchronized(lock) { currentBytes }

    internal fun entryCount(): Int = synchronized(lock) { entries.size }

    companion object {
        const val MAX_BYTES: Int = 16 * 1024 * 1024
        const val MAX_ENTRIES: Int = 12
    }
}

internal class LyricsCacheCoordinator(
    maxBytes: Int = LyricsDocumentMemoryCache.MAX_BYTES,
    maxConcurrentLoads: Int = 2,
) {
    private sealed interface LoadResult {
        data class Fresh(val document: LyricsDocument) : LoadResult
        data object Uncached : LoadResult
        data object Stale : LoadResult
    }

    private data class LoadDecision(
        val key: LyricsCacheKey? = null,
        val cached: LyricsDocument? = null,
        val deferred: CompletableDeferred<LoadResult>? = null,
        val isLeader: Boolean = false,
    )

    private val lock = Any()
    private val cache = LyricsDocumentMemoryCache(maxBytes)
    private val generations = mutableMapOf<String, Long>()
    private val inFlight = mutableMapOf<LyricsCacheKey, CompletableDeferred<LoadResult>>()
    private class Subscriber {
        val pending = mutableSetOf<String>()
        val signal = Channel<Unit>(Channel.CONFLATED)
    }
    private val subscribers = mutableSetOf<Subscriber>()
    private val loadPermits = Semaphore(maxConcurrentLoads)
    private val prefetchPermits = Semaphore(1)

    // Conflate wakeups only. Each subscriber retains distinct IDs until its next drain.
    val invalidations = flow {
        val subscriber = Subscriber()
        synchronized(lock) { subscribers.add(subscriber) }
        try {
            for (signal in subscriber.signal) {
                val ids = synchronized(lock) {
                    subscriber.pending.toSet().also { subscriber.pending.clear() }
                }
                if (ids.isNotEmpty()) emit(ids)
            }
        } finally {
            synchronized(lock) { subscribers.remove(subscriber) }
            subscriber.signal.close()
        }
    }

    private fun notifyInvalidated(ids: Set<String>) {
        val targets = synchronized(lock) {
            subscribers.onEach { it.pending.addAll(ids) }.toList()
        }
        targets.forEach { it.signal.trySend(Unit) }
    }

    fun get(songId: String, revision: String, lyricsDataVersion: Int): LyricsDocument? = synchronized(lock) {
        cache.get(key(songId, revision, lyricsDataVersion))
    }

    suspend fun load(
        songId: String,
        revision: String,
        lyricsDataVersion: Int,
        isPrefetch: Boolean = false,
        publishIfCurrent: suspend (() -> Unit) -> Unit = { it() },
        loader: suspend () -> LyricsDocument,
    ): LyricsDocument = checkNotNull(
        loadOrNull(
            songId = songId,
            revision = revision,
            lyricsDataVersion = lyricsDataVersion,
            isPrefetch = isPrefetch,
            publishIfCurrent = publishIfCurrent,
            loader = loader,
        ),
    )

    suspend fun loadOrNull(
        songId: String,
        revision: String,
        lyricsDataVersion: Int,
        isPrefetch: Boolean = false,
        publishIfCurrent: suspend (() -> Unit) -> Unit = { it() },
        loader: suspend () -> LyricsDocument?,
    ): LyricsDocument? {
        while (true) {
            val decision = synchronized(lock) {
                val key = key(songId, revision, lyricsDataVersion)
                cache.get(key)?.let { LoadDecision(cached = it) } ?: run {
                    val existing = inFlight[key]
                    if (existing != null) {
                        LoadDecision(deferred = existing)
                    } else {
                        val created = CompletableDeferred<LoadResult>()
                        inFlight[key] = created
                        LoadDecision(key = key, deferred = created, isLeader = true)
                    }
                }
            }
            decision.cached?.let { return it }
            val deferred = checkNotNull(decision.deferred)
            if (!decision.isLeader) {
                when (val result = deferred.await()) {
                    is LoadResult.Fresh -> return result.document
                    LoadResult.Uncached, LoadResult.Stale -> continue
                }
            }
            val key = checkNotNull(decision.key)
            val result = try {
                val document = if (isPrefetch) {
                    prefetchPermits.withPermit { loadPermits.withPermit { loader() } }
                } else {
                    loadPermits.withPermit { loader() }
                }
                if (document == null) {
                    finishUncachedLoad(key, deferred)
                    return null
                }
                var published: LoadResult? = null
                publishIfCurrent { published = finishLoad(key, deferred, document) }
                checkNotNull(published)
            } catch (error: CancellationException) {
                abandonLoad(key, deferred)
                throw error
            } catch (error: Throwable) {
                failLoad(key, deferred, error)
                throw error
            }
            when (result) {
                is LoadResult.Fresh -> return result.document
                LoadResult.Uncached, LoadResult.Stale -> continue
            }
        }
    }

    suspend fun invalidateSongs(songIds: Collection<String>) {
        val affected = songIds.toSet()
        if (affected.isEmpty()) return
        synchronized(lock) {
            val relevant = cache.songIds() + inFlight.keys.map(LyricsCacheKey::songId)
            affected.filterTo(mutableSetOf()) { it in relevant }.forEach { songId ->
                generations[songId] = generations.getOrDefault(songId, 0L) + 1L
            }
            cache.removeSongs(affected)
            pruneGenerations()
        }
        notifyInvalidated(affected)
    }

    fun clear() {
        clearReturningAffected()
    }

    suspend fun clearAndInvalidate(extraSongIds: Collection<String> = emptyList()) {
        val affected = clearReturningAffected() + extraSongIds
        if (affected.isNotEmpty()) {
            notifyInvalidated(affected)
        }
    }

    private fun clearReturningAffected(): Set<String> = synchronized(lock) {
        val affected = (cache.songIds() + inFlight.keys.map(LyricsCacheKey::songId)).toSet()
        affected.forEach { songId ->
            generations[songId] = generations.getOrDefault(songId, 0L) + 1L
        }
        cache.clear()
        pruneGenerations()
        affected
    }

    internal fun sizeBytes(): Int = synchronized(lock) { cache.sizeBytes() }

    internal fun entryCount(): Int = synchronized(lock) { cache.entryCount() }

    private fun key(songId: String, revision: String, lyricsDataVersion: Int) = LyricsCacheKey(
        songId = songId,
        revision = revision,
        lyricsDataVersion = lyricsDataVersion,
        contentGeneration = generations.getOrDefault(songId, 0L),
    )

    private fun finishLoad(
        key: LyricsCacheKey,
        deferred: CompletableDeferred<LoadResult>,
        document: LyricsDocument,
    ): LoadResult = synchronized(lock) {
        inFlight.remove(key)
        val result = if (key.contentGeneration == generations.getOrDefault(key.songId, 0L)) {
            cache.put(key, document)
            LoadResult.Fresh(document)
        } else {
            LoadResult.Stale
        }
        deferred.complete(result)
        pruneGenerations()
        result
    }

    private fun finishUncachedLoad(
        key: LyricsCacheKey,
        deferred: CompletableDeferred<LoadResult>,
    ) = synchronized(lock) {
        inFlight.remove(key)
        deferred.complete(LoadResult.Uncached)
        pruneGenerations()
    }

    private fun failLoad(
        key: LyricsCacheKey,
        deferred: CompletableDeferred<LoadResult>,
        error: Throwable,
    ) = synchronized(lock) {
        inFlight.remove(key)
        deferred.completeExceptionally(error)
        pruneGenerations()
    }

    private fun abandonLoad(
        key: LyricsCacheKey,
        deferred: CompletableDeferred<LoadResult>,
    ) = synchronized(lock) {
        inFlight.remove(key)
        deferred.complete(LoadResult.Stale)
        pruneGenerations()
    }

    private fun pruneGenerations() {
        val retained = cache.songIds() + inFlight.keys.map(LyricsCacheKey::songId)
        generations.keys.retainAll(retained)
    }
}

internal val SharedLyricsMemoryCache = LyricsCacheCoordinator()

internal fun LyricsDocument.estimatedRetainedBytes(): Int {
    var bytes = 256L
    lines.forEach { line ->
        bytes += 128L + line.id.length * 2L
        line.parts.forEach { part ->
            bytes += 64L + part.text.length * 2L
            part.ruby.forEach { ruby -> bytes += 96L + ruby.reading.length * 2L }
        }
        line.tokens.forEach { token -> bytes += 80L + token.text.length * 2L }
    }
    return bytes.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
}
