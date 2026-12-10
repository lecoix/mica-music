package com.mica.music.media

import android.os.Handler
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsSlot
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import com.mica.music.data.remote.RemoteMediaIdCodec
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

internal class NotificationLyricsSongCache(
    private val scope: CoroutineScope,
    private val handler: Handler,
    private val loadSong: suspend (LyricsLoadSpec) -> Song?,
    private val useSharedMemoryCache: (LyricsLoadSpec) -> Boolean = { spec ->
        RemoteMediaIdCodec.decode(spec.songId) == null
    },
) {
    private val lock = Any()
    private val waiters = mutableMapOf<LyricsLoadKey, MutableList<(NotificationLyricsLoadState) -> Unit>>()
    private val jobs = mutableMapOf<LyricsLoadKey, Job>()

    fun request(
        decoded: Song,
        spec: LyricsLoadSpec,
        onResult: (NotificationLyricsLoadState) -> Unit,
    ): NotificationLyricsLoadState {
        require(decoded.id == spec.songId)
        val shouldUseSharedCache = useSharedMemoryCache(spec)
        if (shouldUseSharedCache) {
            SharedLyricsMemoryCache.get(spec.songId, spec.lyricsRevision, spec.lyricsDataVersion)?.let { document ->
                return if (document.lines.isEmpty()) {
                    NotificationLyricsLoadState.Absent
                } else {
                    NotificationLyricsLoadState.Ready(decoded.copy(lyricsDocument = document, lyricsLoaded = true))
                }
            }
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
                        val document = if (shouldUseSharedCache) {
                            // Never cache an empty document when loadSong returns null (for example
                            // during clear/source switch or before library commit), or UI and
                            // notification lyrics will be poisoned under the shared cache key.
                            SharedLyricsMemoryCache.loadOrNull(
                                spec.songId,
                                spec.lyricsRevision,
                                spec.lyricsDataVersion,
                            ) {
                                loadSong(spec)?.lyricsDocument
                            } ?: LyricsDocument()
                        } else {
                            // Remote lyrics repositories own their canonical SharedLyricsMemoryCache
                            // entry and permit; wrapping them again would re-enter the non-reentrant
                            // load semaphore and deadlock concurrent remote loads.
                            loadSong(spec)?.lyricsDocument ?: LyricsDocument()
                        }
                        val result = if (document.lines.isEmpty()) {
                            NotificationLyricsLoadState.Absent
                        } else {
                            NotificationLyricsLoadState.Ready(
                                decoded.copy(lyricsDocument = document, lyricsLoaded = true),
                            )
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
