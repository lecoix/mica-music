package com.mica.music.media

import android.os.Handler
import com.mica.music.data.LyricsHydrationCoordinator
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsSlot
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class LyricsLoadSpec(
    val songId: String,
    val lyricsRevision: String,
    val lyricsDataVersion: Int,
    val priority: List<LyricsSlot>,
)

internal sealed interface NotificationLyricsLoadState {
    data class Ready(val song: Song) : NotificationLyricsLoadState
    data object Loading : NotificationLyricsLoadState
    data object Absent : NotificationLyricsLoadState
    data class Failed(val error: Throwable) : NotificationLyricsLoadState
}

private data class LyricsLoadKey(
    val songId: String,
    val lyricsRevision: String,
    val lyricsDataVersion: Int,
)

/**
 * Handler-affine single-flight bridge from [NotificationLyricsCoordinator] on the player looper
 * to the process-level [LyricsHydrationCoordinator].
 *
 * Owns only looper callback coalescing and per-session job cancellation; all source routing,
 * existence checks, and [SharedLyricsMemoryCache] permit management live inside
 * [LyricsHydrationCoordinator].
 */
internal class NotificationLyricsSongCache(
    private val scope: CoroutineScope,
    private val handler: Handler,
    private val hydrator: LyricsHydrationCoordinator,
) {
    constructor(
        scope: CoroutineScope,
        handler: Handler,
        loadSong: suspend (LyricsLoadSpec) -> Song?,
    ) : this(
        scope = scope,
        handler = handler,
        hydrator = LyricsHydrationCoordinator(
            cache = SharedLyricsMemoryCache,
            loadLocalLyricsOrNull = { songId, revision, priority ->
                loadSong(LyricsLoadSpec(songId, revision, 0, priority))?.lyricsDocument
            },
            remoteHydrator = { song, priority, _ ->
                val loaded = loadSong(
                    LyricsLoadSpec(song.id, song.lyricsCacheRevision, 0, priority),
                )
                if (loaded != null) {
                    LyricsHydrationResult.Settled(loaded.lyricsDocument)
                } else {
                    LyricsHydrationResult.TransientUnavailable(null)
                }
            },
        ),
    ) {
        this.legacySpecHydrator = { decoded, spec ->
            val probeSong = decoded.copy(lyricsLoaded = false)
            val coordinator = LyricsHydrationCoordinator(
                cache = SharedLyricsMemoryCache,
                transientSongById = { null },
                localLyricsDataVersion = { spec.lyricsDataVersion },
                loadLocalLyricsOrNull = { _, _, _ ->
                    loadSong(spec)?.lyricsDocument
                },
                remoteHydrator = { _, _, _ ->
                    val loaded = loadSong(spec)
                    if (loaded != null) {
                        LyricsHydrationResult.Settled(loaded.lyricsDocument)
                    } else {
                        LyricsHydrationResult.TransientUnavailable(null)
                    }
                },
            )
            coordinator.hydrate(
                song = probeSong,
                priority = emptyList(),
                localRevisionOverride = spec.lyricsRevision,
                localDataVersionOverride = spec.lyricsDataVersion,
                useCallerDispatcher = true,
            )
        }
    }

    private var legacySpecHydrator: (suspend (Song, LyricsLoadSpec) -> LyricsHydrationResult)? = null
    private val lock = Any()
    private val waiters = mutableMapOf<LyricsLoadKey, MutableList<(NotificationLyricsLoadState) -> Unit>>()
    private val jobs = mutableMapOf<LyricsLoadKey, Job>()

    fun request(
        decoded: Song,
        spec: LyricsLoadSpec,
        onResult: (NotificationLyricsLoadState) -> Unit,
    ): NotificationLyricsLoadState {
        require(decoded.id == spec.songId)
        val probeSong = decoded.copy(lyricsLoaded = false)
        val peekPriority = if (legacySpecHydrator != null) emptyList() else spec.priority
        hydrator.peekCached(
            song = probeSong,
            priority = peekPriority,
            localRevisionOverride = spec.lyricsRevision,
            localDataVersionOverride = spec.lyricsDataVersion,
        )?.let { cached ->
            return cached.toNotificationState(decoded)
        }

        val key = LyricsLoadKey(spec.songId, spec.lyricsRevision, spec.lyricsDataVersion)
        var jobToStart: Job? = null
        synchronized(lock) {
            val existing = waiters[key]
            if (existing == null) {
                waiters[key] = mutableListOf(onResult)
                var launchedJob: Job? = null
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val outcome = legacySpecHydrator?.invoke(decoded, spec)
                            ?: hydrator.hydrate(
                                song = probeSong,
                                priority = spec.priority,
                                isPrefetch = false,
                                localRevisionOverride = spec.lyricsRevision,
                                localDataVersionOverride = spec.lyricsDataVersion,
                                useCallerDispatcher = true,
                            )
                        val result = when (outcome) {
                            is LyricsHydrationResult.Settled -> outcome.toNotificationState(decoded)
                            is LyricsHydrationResult.TransientUnavailable -> {
                                if (outcome.error != null) {
                                    NotificationLyricsLoadState.Failed(outcome.error)
                                } else {
                                    NotificationLyricsLoadState.Absent
                                }
                            }
                        }
                        dispatch(key, result, launchedJob)
                    } catch (error: CancellationException) {
                        synchronized(lock) {
                            if (jobs[key] === launchedJob) {
                                jobs.remove(key)
                                waiters.remove(key)
                            }
                        }
                        throw error
                    } catch (error: Throwable) {
                        dispatch(key, NotificationLyricsLoadState.Failed(error), launchedJob)
                    }
                }
                launchedJob = job
                jobs[key] = job
                jobToStart = job
            } else {
                existing += onResult
            }
        }
        jobToStart?.start()
        return NotificationLyricsLoadState.Loading
    }

    fun songWithLyrics(
        decoded: Song,
        lyricsRevision: String,
        lyricsDataVersion: Int,
        priority: List<LyricsSlot>,
        onLoaded: () -> Unit,
    ): Song {
        return when (val state = request(
            decoded = decoded,
            spec = LyricsLoadSpec(decoded.id, lyricsRevision, lyricsDataVersion, priority.toList()),
        ) { onLoaded() }) {
            is NotificationLyricsLoadState.Ready -> state.song
            else -> decoded
        }
    }

    fun clear() {
        val activeJobs = synchronized(lock) {
            waiters.clear()
            jobs.values.toList().also { jobs.clear() }
        }
        activeJobs.forEach(Job::cancel)
    }

    private fun LyricsHydrationResult.Settled.toNotificationState(
        decoded: Song,
    ): NotificationLyricsLoadState = if (!hasLyrics) {
        NotificationLyricsLoadState.Absent
    } else {
        NotificationLyricsLoadState.Ready(
            decoded.copy(lyricsDocument = document, lyricsLoaded = true),
        )
    }

    private fun dispatch(key: LyricsLoadKey, result: NotificationLyricsLoadState, job: Job?) {
        val callbacks = synchronized(lock) {
            if (jobs[key] !== job) {
                emptyList()
            } else {
                jobs.remove(key)
                waiters.remove(key).orEmpty()
            }
        }
        if (callbacks.isNotEmpty()) handler.post { callbacks.forEach { it(result) } }
    }
}
