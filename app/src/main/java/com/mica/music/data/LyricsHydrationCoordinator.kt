package com.mica.music.data

import com.mica.music.data.remote.RemoteMediaIdCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Authoritative outcome of a single-song lyrics hydration attempt across all playback origins
 * (transient external files, persisted local library songs, and remote music sources).
 */
sealed interface LyricsHydrationResult {
    /**
     * Authoritative settled state: either a non-empty [LyricsDocument] or a confirmed no-lyrics
     * document (`document.lines.isEmpty()`). Safe to treat as settled without polling.
     */
    data class Settled(val document: LyricsDocument) : LyricsHydrationResult {
        val hasLyrics: Boolean get() = document.lines.isNotEmpty()
    }

    /**
     * Lyrics could not be settled right now without risking cache poisoning:
     * - [error] == `null`: song is not yet committed to storage or was cleared during transition;
     * - [error] != `null`: transient I/O, remote transport, or buffering-gate failure.
     */
    data class TransientUnavailable(val error: Throwable? = null) : LyricsHydrationResult
}

/**
 * Process-level deep coordinator for lyrics hydration and prefetching across Now Playing UI,
 * MiniPlayer, media notifications, status-bar / desktop overlays, and Lyricon projection.
 *
 * Centralizes source routing (`TRANSIENT_EXTERNAL` / `LOCAL` / `REMOTE`), canonical cache-key
 * construction, existence-guarded local cache writes, and single-entry semaphore acquisition so
 * callers never need to inspect `SongSource`, downcast `MicaApp`, instantiate ad-hoc repositories,
 * or work around non-reentrant `SharedLyricsMemoryCache` permits.
 */
class LyricsHydrationCoordinator internal constructor(
    private val cache: LyricsCacheCoordinator = SharedLyricsMemoryCache,
    private val transientSongById: (String) -> Song? = { null },
    private val localLyricsDataVersion: () -> Int = { CURRENT_LYRICS_PARSER_VERSION },
    private val loadLocalLyricsOrNull: suspend (
        songId: String,
        revision: String,
        priority: List<LyricsSlot>,
    ) -> LyricsDocument?,
    private val remoteHydrator: (suspend (
        song: Song,
        priority: List<LyricsSlot>,
        isPrefetch: Boolean,
    ) -> LyricsHydrationResult)? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val prefetchScope: CoroutineScope? = null,
) {
    val invalidations: Flow<Set<String>>
        get() = cache.invalidations

    /**
     * Synchronous fast-path peek without launching coroutines or acquiring load permits.
     * Used by Handler-driven surfaces (e.g. `NotificationLyricsCoordinator`) to settle cached
     * lyrics on the current looper tick.
     */
    fun peekCached(
        song: Song,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        localRevisionOverride: String? = null,
        localDataVersionOverride: Int? = null,
    ): LyricsHydrationResult.Settled? {
        if (song.lyricsLoaded && song.lyricsDocument.lines.isNotEmpty() && localRevisionOverride == null) {
            return LyricsHydrationResult.Settled(song.lyricsDocument)
        }
        if (isTransientExternal(song)) {
            val transient = transientSongById(song.id)
            return when {
                transient != null -> LyricsHydrationResult.Settled(transient.lyricsDocument)
                song.lyricsLoaded -> LyricsHydrationResult.Settled(song.lyricsDocument)
                else -> null
            }
        }
        if (isRemote(song)) {
            return null
        }
        val cacheRevision = canonicalLocalCacheRevision(
            rawRevision = localRevisionOverride ?: song.lyricsCacheRevision,
            priority = priority,
        )
        val dataVersion = localDataVersionOverride ?: localLyricsDataVersion()
        return cache.get(song.id, cacheRevision, dataVersion)?.let(LyricsHydrationResult::Settled)
    }

    suspend fun hydrate(
        song: Song,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        isPrefetch: Boolean = false,
        localRevisionOverride: String? = null,
        localDataVersionOverride: Int? = null,
        useCallerDispatcher: Boolean = false,
    ): LyricsHydrationResult {
        if (song.lyricsLoaded && localRevisionOverride == null) {
            return LyricsHydrationResult.Settled(song.lyricsDocument)
        }
        peekCached(
            song = song,
            priority = priority,
            localRevisionOverride = localRevisionOverride,
            localDataVersionOverride = localDataVersionOverride,
        )?.let { return it }

        if (isTransientExternal(song)) {
            val resolved = transientSongById(song.id)
            return when {
                resolved != null -> LyricsHydrationResult.Settled(resolved.lyricsDocument)
                song.lyricsLoaded -> LyricsHydrationResult.Settled(song.lyricsDocument)
                else -> LyricsHydrationResult.TransientUnavailable(null)
            }
        }

        if (isRemote(song)) {
            val remote = remoteHydrator ?: return LyricsHydrationResult.TransientUnavailable(null)
            return try {
                remote(song, priority, isPrefetch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                LyricsHydrationResult.TransientUnavailable(error)
            }
        }

        val rawRevision = localRevisionOverride ?: song.lyricsCacheRevision
        val cacheRevision = canonicalLocalCacheRevision(rawRevision, priority)
        val dataVersion = localDataVersionOverride ?: localLyricsDataVersion()
        suspend fun loadLocalFromCache(): LyricsDocument? = cache.loadOrNull(
            songId = song.id,
            revision = cacheRevision,
            lyricsDataVersion = dataVersion,
            isPrefetch = isPrefetch,
        ) {
            loadLocalLyricsOrNull(song.id, rawRevision, priority)
        }
        return try {
            val document = if (useCallerDispatcher) {
                loadLocalFromCache()
            } else {
                withContext(ioDispatcher) { loadLocalFromCache() }
            }
            if (document != null) {
                LyricsHydrationResult.Settled(document)
            } else {
                LyricsHydrationResult.TransientUnavailable(null)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            LyricsHydrationResult.TransientUnavailable(error)
        }
    }

    suspend fun songWithLyrics(
        song: Song,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        isPrefetch: Boolean = false,
    ): Song = when (val outcome = hydrate(song, priority, isPrefetch)) {
        is LyricsHydrationResult.Settled -> song.copy(
            lyricsDocument = outcome.document,
            lyricsLoaded = true,
        )
        is LyricsHydrationResult.TransientUnavailable -> song
    }

    fun prefetch(
        song: Song?,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
    ) {
        if (song == null || song.lyricsLoaded) return
        val scope = prefetchScope ?: return
        scope.launch {
            hydrate(song = song, priority = priority, isPrefetch = true)
        }
    }

    companion object {
        fun isTransientExternal(song: Song): Boolean =
            song.source == SongSource.TRANSIENT_EXTERNAL ||
                TransientPlaybackCatalog.isTransientId(song.id)

        fun isRemote(song: Song): Boolean =
            song.source == SongSource.REMOTE ||
                RemoteMediaIdCodec.decode(song.id) != null

        fun canonicalLocalCacheRevision(
            rawRevision: String,
            priority: List<LyricsSlot>,
        ): String {
            if (priority.isEmpty()) return rawRevision
            val suffix = ":" + priority.joinToString(separator = ",", transform = LyricsSlot::name)
            return if (rawRevision.endsWith(suffix)) rawRevision else rawRevision + suffix
        }
    }
}

/** Called on the UI dispatcher. Subscribe before starting the first load, including retry waits. */
internal suspend fun Flow<Set<String>>.observeLyricsRefresh(
    songId: String,
    refresh: suspend (current: () -> Boolean) -> Unit,
) = coroutineScope {
    var generation = 0L
    var loading: Job? = null
    fun replace() {
        val request = ++generation
        loading?.cancel()
        loading = launch { refresh { request == generation && isActive } }
    }
    launch(start = CoroutineStart.UNDISPATCHED) {
        collect { ids -> if (songId in ids) replace() }
    }
    replace()
}
