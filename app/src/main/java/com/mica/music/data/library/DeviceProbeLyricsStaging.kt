package com.mica.music.data.library

import com.mica.music.data.ScannedSongLyrics
import java.util.UUID

internal class StaleDeviceLyricsOperation : Exception()

/** Provisional rows cannot be promoted until both sidecar revalidation and catalog merge succeed. */
internal class DeviceProbeLyricsStaging(
    private val backing: MusicLibraryBacking,
    private val token: LibraryOperationToken,
) {
    val id = "${backing.operationStagingId(token)}-probe-${UUID.randomUUID()}"
    private var started = false

    suspend fun write(rows: List<ScannedSongLyrics>) {
        started = true
        val written = backing.storeWriteIfCurrentOperation(token) {
            backing.libraryStore.stageLyrics(id, rows)
        }
        if (!written) throw StaleDeviceLyricsOperation()
    }

    suspend fun discard() {
        if (started) backing.discardOperationStaging(id)
    }
}
