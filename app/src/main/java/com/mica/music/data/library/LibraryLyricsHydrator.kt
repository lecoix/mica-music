package com.mica.music.data.library

import com.mica.music.data.DEFAULT_LYRICS_SLOT_PRIORITY
import com.mica.music.data.LyricsHydrationCoordinator
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsSlot
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song

internal class LibraryLyricsHydrator(
    private val backing: MusicLibraryBacking,
) {
    val coordinator = LyricsHydrationCoordinator(
        cache = SharedLyricsMemoryCache,
        localLyricsDataVersion = { backing.lyricsDataVersion },
        loadLocalLyricsOrNull = { songId, revision, priority ->
            if (backing.released) null
            else backing.libraryStore.loadLyricsIfSongExists(songId, revision, priority)
        },
        ioDispatcher = backing.ioDispatcher,
        prefetchScope = backing.ioScope,
    )

    suspend fun hydrateOutcome(
        song: Song,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        isPrefetch: Boolean = false,
        localRevisionOverride: String? = null,
        localDataVersionOverride: Int? = null,
    ): LyricsHydrationResult = coordinator.hydrate(
        song = song,
        priority = priority,
        isPrefetch = isPrefetch,
        localRevisionOverride = localRevisionOverride,
        localDataVersionOverride = localDataVersionOverride,
    )

    suspend fun hydrate(
        song: Song,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        isPrefetch: Boolean = false,
    ): Song = coordinator.songWithLyrics(song, priority, isPrefetch)

    fun prefetch(
        song: Song?,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
    ) = coordinator.prefetch(song, priority)
}
