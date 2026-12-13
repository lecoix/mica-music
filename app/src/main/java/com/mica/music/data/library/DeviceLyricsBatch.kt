package com.mica.music.data.library

import com.mica.music.data.ScannedSongLyrics
import com.mica.music.data.estimatedRetainedBytes

/** A single oversized track is drained alone. Neither the sink nor the caller queues batches. */
internal class DeviceLyricsBatch(
    private val write: suspend (List<ScannedSongLyrics>) -> Unit,
) {
    private val pending = ArrayList<ScannedSongLyrics>(8)
    private var bytes = 0L

    suspend fun add(row: ScannedSongLyrics) {
        val weight = with(row.slots) {
            256L + (embedded?.estimatedRetainedBytes() ?: 0) +
                (externalLrc?.estimatedRetainedBytes() ?: 0) + (externalTtml?.estimatedRetainedBytes() ?: 0)
        }
        if (bytes + weight > MAX_BYTES) flush()
        pending += row
        bytes += weight
        if (pending.size >= 8 || bytes >= MAX_BYTES) flush()
    }

    suspend fun flush() {
        if (pending.isEmpty()) return
        write(pending.toList())
        pending.clear()
        bytes = 0L
    }

    private companion object {
        const val MAX_BYTES = 1024L * 1024
    }
}
