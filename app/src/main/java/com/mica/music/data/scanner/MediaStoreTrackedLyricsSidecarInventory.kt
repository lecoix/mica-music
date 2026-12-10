package com.mica.music.data.scanner

import android.content.Context

/** Sidecar inventory bounded to lyrics keys owned by the active DEVICE library and current delta. */
internal object MediaStoreTrackedLyricsSidecarInventory {
    fun load(
        context: Context,
        trackedLyricsKeys: Set<String>,
        deltaBatch: DeviceMediaStoreDeltaBatch,
    ): MediaStoreLyricsSidecarInventoryResult {
        val requestedKeys = requestedLyricsKeys(trackedLyricsKeys, deltaBatch)
        return runCatching { loadComplete(context, requestedKeys) }.fold(
            onSuccess = { refs ->
                MediaStoreLyricsSidecarInventoryResult(
                    refsByLyricsKey = refs,
                    status = DiscoveryPartitionStatus(
                        DiscoveryPartitions.MEDIASTORE_LYRICS_SIDECARS,
                        DiscoveryCompleteness.COMPLETE,
                    ),
                )
            },
            onFailure = { error ->
                MediaStoreLyricsSidecarInventoryResult(
                    refsByLyricsKey = emptyMap(),
                    status = DiscoveryPartitionStatus(
                        partitionKey = DiscoveryPartitions.MEDIASTORE_LYRICS_SIDECARS,
                        completeness = DiscoveryCompleteness.PARTIAL,
                        detail = error.message.orEmpty().ifBlank { error.javaClass.simpleName },
                    ),
                )
            },
        )
    }

    internal fun requestedLyricsKeys(
        trackedLyricsKeys: Set<String>,
        deltaBatch: DeviceMediaStoreDeltaBatch,
    ): Set<String> = buildSet {
        addAll(trackedLyricsKeys)
        deltaBatch.rows.mapNotNullTo(this, ::mediaStoreDeltaRowLyricsKey)
    }

    private fun loadComplete(
        context: Context,
        requestedKeys: Set<String>,
    ): Map<String, List<ExternalLyricsRef>> {
        if (requestedKeys.isEmpty()) return emptyMap()
        // Use the same single extension-based query as MediaStoreLyricsSidecarInventory and filter
        // by canonical lyricsKey in Kotlin. SQLite LOWER() is ASCII-only, so LOWER(_display_name)
        // IN (...) missed non-ASCII uppercase filenames (e.g. É/Ü/fullwidth) and trailing spaces,
        // diverging from full rechecks and stalling DEVICE AUTO sync.
        return MediaStoreLyricsSidecarInventory.loadComplete(
            context = context,
            requestedKeys = requestedKeys,
        )
    }
}
