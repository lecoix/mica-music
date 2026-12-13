package com.mica.music.media

import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** A service or stack replacement must never overtake its predecessor's final write or clear. */
internal object PlaybackPersistence {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mica-playback-state").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val revision = AtomicLong()

    fun nextRevision(previous: Long): Long = revision.updateAndGet { maxOf(it, previous) + 1 }

    fun write(action: () -> Unit) = executor.execute(action)

    suspend fun <T> read(action: () -> T): T = withContext(dispatcher) { action() }

    /** Tests can await durability without blocking the service looper. */
    fun barrier(): Future<*> = executor.submit {}

    /**
     * Flushes queued final cursor/clear commits during service teardown within a bounded budget so
     * aggressive OEM task-swipe process kills do not truncate the daemon writer mid-commit.
     */
    fun awaitDrain(timeoutMs: Long = 250L): Boolean = runCatching {
        barrier().get(timeoutMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        true
    }.getOrDefault(false)
}
