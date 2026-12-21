package com.mica.music.data.library

import android.os.SystemClock
import com.mica.music.data.preferences.LibraryBrowseSettings
import com.mica.music.data.LibraryPresentationBuilder
import com.mica.music.data.LoudnessAnalysis
import com.mica.music.data.PlayStats
import com.mica.music.data.Song
import com.mica.music.data.SongChangeDiagnostics
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.data.scanner.canPersistCoverColor
import com.mica.music.data.scanner.toDeviceShadowCanonicalSong
import com.mica.music.util.DiagnosticLog
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LibraryCatalogPublisher(
    private val backing: MusicLibraryBacking,
) {
    private var scannedSongs: List<Song> = emptyList()
    private val presentationRequest = AtomicLong()
    private var latestOrderWrite: Job? = null

    // Owner-thread only. Keep at most one small delta per played ID, never a Song or lyrics.
    private val liveStats = mutableMapOf<String, Pair<Long, PlayStats>>()

    fun hasScannedSongs(): Boolean = scannedSongs.isNotEmpty()

    fun scannedSongsSnapshot(): List<Song> = scannedSongs

    // Read only on the catalog owner. A scan owns membership, never an older
    // rendition of a color or analysis for the same physical object.
    private fun withLiveAttributes(song: Song): Song {
        val current = backing.songById(song.id) ?: return song
        return song.withCompatibleAttributes(current)
    }

    fun reconcileForStore(prepared: PreparedLibrarySongs): PreparedLibrarySongs {
        if (backing.catalogRevision == prepared.catalogRevision) return prepared
        val visible = prepared.visible.map(::withLiveAttributes)
        return if (visible == prepared.visible) prepared else prepared.copy(visible = visible)
    }

    fun adoptPrepared(prepared: PreparedLibrarySongs): Boolean {
        // Retire queued order writes for the previous membership, even if a sort was
        // requested earlier in this same scan generation and is already in the snapshot.
        presentationRequest.incrementAndGet()
        latestOrderWrite = null
        // The prepared catalog owns membership and metadata. Only stats received after
        // preparation started can supersede its history snapshot during the Room await.
        val patches = mutableMapOf<String, Song>()
        var statsChanged = false
        if (liveStats.isNotEmpty() || backing.catalogRevision != prepared.catalogRevision) {
            for (song in prepared.scanned) {
                var next = withLiveAttributes(song)
                val update = liveStats[song.id]
                if (update != null && update.first > prepared.catalogRevision) {
                    next = next.withPlayStats(update.second)
                    statsChanged = true
                }
                if (next != song) patches[song.id] = next
            }
        }
        liveStats.clear()
        fun merge(songs: List<Song>) =
            if (patches.isEmpty()) songs else songs.map { patches[it.id] ?: it }

        scannedSongs = merge(prepared.scanned)
        if (statsChanged &&
            (backing.sortField == SongSortField.PLAY_COUNT || backing.sortField == SongSortField.LAST_PLAYED)
        ) {
            backing.recordPresentationMutation()
        }
        return if (backing.presentationRevision == prepared.presentationRevision) {
            publishVisibleSongs(merge(prepared.visible), prepared.fastScrollIndex)
            false
        } else {
            applyCurrentSort(diagnosticReason = "reconcileConcurrentPresentation")
            true
        }
    }

    fun clearCatalog() {
        presentationRequest.incrementAndGet()
        latestOrderWrite = null
        liveStats.clear()
        scannedSongs = emptyList()
        publishVisibleSongs(emptyList())
    }

    fun releaseLoadedLyrics() {
        if (scannedSongs.none(Song::lyricsLoaded)) return
        scannedSongs = scannedSongs.map { song ->
            song.copy(lyricsDocument = com.mica.music.data.LyricsDocument(), lyricsLoaded = false)
        }
        applyCurrentSort()
    }

    fun reloadSortFromPrefs() {
        backing.sortField = LibraryBrowseSettings.songSortField(backing.context)
        backing.sortDirection = LibraryBrowseSettings.songSortDirection(backing.context)
        backing.customSongOrderLocked = LibraryBrowseSettings.customSongOrderLocked(backing.context)
    }

    fun updateSort(field: SongSortField, direction: SortDirection) {
        backing.recordPresentationMutation()
        if (field == SongSortField.CUSTOM && LibraryBrowseSettings.customSongOrderIds(backing.context).isEmpty()) {
            LibraryBrowseSettings.setCustomSongOrderIds(backing.context, backing.songs.map { it.id })
        }
        backing.sortField = field
        backing.sortDirection = if (field == SongSortField.CUSTOM) SortDirection.ASC else direction
        LibraryBrowseSettings.setSongSort(backing.context, field, backing.sortDirection)
        applyCurrentSort()
        persistPresentationAsync()
    }

    fun moveVisibleSong(fromIndex: Int, toIndex: Int): Boolean {
        if (backing.sortField != SongSortField.CUSTOM) return false
        if (backing.customSongOrderLocked) return false
        val reordered = backing.songs.toMutableList()
        if (fromIndex !in reordered.indices || toIndex !in reordered.indices || fromIndex == toIndex) return false
        val moved = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moved)
        backing.recordPresentationMutation()
        publishVisibleSongs(reordered)
        LibraryBrowseSettings.setCustomSongOrderIds(backing.context, reordered.map { it.id })
        persistPresentationAsync()
        return true
    }

    fun updateCustomSongOrderLocked(locked: Boolean) {
        if (backing.customSongOrderLocked == locked) return
        backing.recordPresentationMutation()
        backing.customSongOrderLocked = locked
        LibraryBrowseSettings.setCustomSongOrderLocked(backing.context, locked)
    }

    fun publishVisibleSongs(
        list: List<Song>,
        fastScrollIndex: com.mica.music.data.FastScrollIndex? = null,
        shadowAuthorityMutation: Boolean? = null,
    ) {
        val previous = backing.songs
        val catalogChanged = previous != list
        val authorityChanged = if (catalogChanged) {
            shadowAuthorityMutation ?: !previous.hasSameShadowAuthority(list)
        } else {
            false
        }
        val queueMetadataChanged = !previous.hasSameQueueMetadata(list)
        backing.publishVisibleCatalogState(
            list = list,
            fastScrollIndex = fastScrollIndex,
            catalogChanged = catalogChanged,
            shadowAuthorityChanged = authorityChanged,
            queueMetadataChanged = queueMetadataChanged,
        )
    }

    private fun List<Song>.hasSameShadowAuthority(other: List<Song>): Boolean =
        size == other.size && other.associateBy(Song::id).let { byId ->
            all { old ->
                val new = byId[old.id] ?: return@let false
                old.toDeviceShadowCanonicalSong(old.id) ==
                    new.toDeviceShadowCanonicalSong(new.id)
            }
        }

    private fun List<Song>.hasSameQueueMetadata(other: List<Song>): Boolean =
        size == other.size && other.associateBy(Song::id).let { byId ->
            all { old ->
                val new = byId[old.id] ?: return@let false
                old.copy(
                    playCount = new.playCount,
                    totalListenSeconds = new.totalListenSeconds,
                    lastPlayedAtMs = new.lastPlayedAtMs,
                ) == new
            }
        }

    fun applyCurrentSort(diagnosticReason: String? = null) {
        val presentation = LibraryPresentationBuilder.prepare(
            scannedSongs,
            backing.sortField,
            backing.sortDirection,
            customOrderIds = LibraryBrowseSettings.customSongOrderIds(backing.context),
        )
        publishVisibleSongs(presentation.visible, presentation.fastScrollIndex)
        persistCustomOrderIfNeeded(presentation.visible)
    }

    fun persistSongsAsync() {
        if (backing.lastScanAtMs == null) return
        val generation = backing.scanGeneration
        backing.ioScope.launch {
            backing.storeWriteIfCurrentGeneration(generation) {
                val scanAt = backing.lastScanAtMs ?: return@storeWriteIfCurrentGeneration
                backing.libraryStore.save(
                    backing.songs,
                    scanAt,
                    backing.lastScanSource,
                    backing.totalSizeMb,
                    backing.sortField,
                    backing.sortDirection,
                    backing.songFastScrollSectionTargets,
                )
            }
        }
    }

    // Called after both publication locks have been released. A second user sort
    // can supersede the first write while its Room transaction is still running.
    suspend fun awaitPresentation(generation: Int) {
        while (backing.isActiveGeneration(generation)) {
            val pending = latestOrderWrite ?: return
            pending.join()
            if (latestOrderWrite === pending) return
        }
    }

    fun persistPresentationAsync() {
        // A sort made during Room commit may already have queued a write against the
        // previous list. The post-adoption request supersedes it, even for the same sort.
        val request = presentationRequest.incrementAndGet()
        if (scannedSongs.isEmpty() || backing.lastScanAtMs == null) return
        val generation = backing.scanGeneration
        val ids = backing.songIds
        val field = backing.sortField
        val direction = backing.sortDirection
        val sections = backing.songFastScrollSectionTargets
        fun current() = presentationRequest.get() == request && backing.isActiveGeneration(generation)
        latestOrderWrite = backing.ioScope.launch {
            repeat(2) { attempt ->
                if (!current()) return@launch
                try {
                    backing.storeWriteIfCurrentGeneration(generation, isCurrent = ::current) {
                        if (current()) backing.libraryStore.updatePresentation(ids, field, direction, sections)
                    }
                    return@launch
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    DiagnosticLog.important(
                        "LibraryPresentation",
                        "sort write failed attempt=${attempt + 1} generation=$generation",
                        error,
                    )
                }
            }
        }
    }

    fun removeSong(songId: String) {
        val updated = scannedSongs.filterNot { it.id == songId }
        if (updated.size == scannedSongs.size) return
        backing.recordCatalogMutation()
        scannedSongs = updated
        applyCurrentSort()
        if (backing.lastScanAtMs != null) {
            persistSongsAsync()
        }
    }

    fun applyPlayStats(songId: String, stats: PlayStats) {
        val scannedIndex = scannedSongs.indexOfFirst { it.id == songId }
        if (scannedIndex < 0) {
            if (backing.isLoadingCachedLibrary) {
                backing.recordCatalogMutation()
                liveStats[songId] = backing.catalogRevision to stats
            }
            return
        }
        val oldScanned = scannedSongs[scannedIndex]
        val updatedScanned = oldScanned.withPlayStats(stats)
        if (updatedScanned == oldScanned) return
        DiagnosticLog.event(
            "LibraryMutation",
            "diag=play-stats-song-update song=${songId.takeLast(12)} " +
                "fields=${SongChangeDiagnostics.summarizeChangedFields(oldScanned, updatedScanned)} " +
                "count=${oldScanned.playCount}->${updatedScanned.playCount} " +
                "listen=${oldScanned.totalListenSeconds}->${updatedScanned.totalListenSeconds} " +
                "lastPlayed=${oldScanned.lastPlayedAtMs}->${updatedScanned.lastPlayedAtMs} " +
                "sort=${backing.sortField}/${backing.sortDirection} " +
                "visibleIndex=${backing.songs.indexOfFirst { it.id == songId }}",
        )
        backing.recordCatalogMutation()
        liveStats[songId] = backing.catalogRevision to stats
        scannedSongs = scannedSongs.toMutableList().also { it[scannedIndex] = updatedScanned }
        when (backing.sortField) {
            SongSortField.PLAY_COUNT,
            SongSortField.LAST_PLAYED,
            -> {
                val presentation = LibraryPresentationBuilder.prepare(
                    scannedSongs,
                    backing.sortField,
                    backing.sortDirection,
                )
                publishVisibleSongs(
                    presentation.visible,
                    presentation.fastScrollIndex,
                    shadowAuthorityMutation = false,
                )
            }
            else -> {
                val visibleIndex = backing.songs.indexOfFirst { it.id == songId }
                if (visibleIndex >= 0) {
                    backing.replaceSongAt(visibleIndex, updatedScanned)
                }
            }
        }
    }

    fun applyCoverColorArgb(
        songId: String,
        albumArtUri: String?,
        argb: Int,
    ) {
        val scannedIndex = scannedSongs.indexOfFirst { it.id == songId }
        if (scannedIndex < 0) return
        val current = scannedSongs[scannedIndex]
        if (current.coverColorArgb == argb) return
        if (!canPersistCoverColor(current, songId, albumArtUri, argb)) return
        val updated = current.copy(coverColorArgb = argb)
        backing.recordCatalogMutation()
        scannedSongs = scannedSongs.toMutableList().also { it[scannedIndex] = updated }
        val visibleIndex = backing.songs.indexOfFirst { it.id == songId }
        if (visibleIndex >= 0) {
            backing.replaceSongAt(visibleIndex, updated)
        }
    }

    fun matchingLoudnessUpdates(
        updates: Map<String, LoudnessAnalysis>,
    ): Map<String, LoudnessAnalysis> {
        if (updates.isEmpty() || scannedSongs.isEmpty()) return emptyMap()
        return buildMap {
            updates.forEach { (songId, analysis) ->
                val current = backing.songById(songId) ?: return@forEach
                if (analysis.matches(current)) {
                    put(songId, analysis)
                }
            }
        }
    }

    fun applyLoudnessAnalyses(
        updates: Map<String, LoudnessAnalysis>,
        notifyQueueMetadata: Boolean,
    ): Set<String> {
        if (updates.isEmpty() || scannedSongs.isEmpty()) return emptySet()
        val acceptedIds = LinkedHashSet<String>(updates.size)
        val updatedById = LinkedHashMap<String, Song>(updates.size)
        val nextScanned = scannedSongs.map { current ->
            val analysis = updates[current.id]
            if (analysis != null && analysis.matches(current)) {
                acceptedIds += current.id
                val next = current.copy(loudnessAnalysis = analysis)
                if (next != current) {
                    updatedById[current.id] = next
                    next
                } else {
                    current
                }
            } else {
                current
            }
        }
        if (updatedById.isNotEmpty()) {
            scannedSongs = nextScanned
            val visibleChanged = backing.replaceSongsById(updatedById)
            backing.recordCatalogMutation(notifyQueueMetadata = visibleChanged && notifyQueueMetadata)
        }
        return acceptedIds
    }

    fun applyLoudnessAnalysis(
        songId: String,
        analysis: LoudnessAnalysis,
        notifyQueueMetadata: Boolean,
    ) {
        applyLoudnessAnalyses(mapOf(songId to analysis), notifyQueueMetadata)
    }

    fun notifyQueueMetadataChanged() {
        backing.recordQueueMetadataMutation()
    }

    suspend fun prepareLibrarySongs(
        raw: List<Song>,
        field: SongSortField,
        direction: SortDirection,
        diagnosticTag: String,
        diagnosticReason: String,
        useInputOrder: Boolean = false,
        cachedSectionTargets: Map<String, Int>? = null,
        releaseLoadedLyrics: Boolean = false,
    ): PreparedLibrarySongs {
        // Capture all mutable catalog/presentation inputs before leaving the owner dispatcher.
        val authorityRevision = backing.shadowAuthorityRevision
        val catalogRevision = backing.catalogRevision
        val presentationRevision = backing.presentationRevision
        val customOrderIds = LibraryBrowseSettings.customSongOrderIds(backing.context)
        return withContext(backing.ioDispatcher) {
            val statsStartedMs = SystemClock.elapsedRealtime()
            val playStats = backing.scanEnvironment.playStatsSnapshot(raw.map(Song::id))
            val scanned = raw.map { song ->
                val withStats = song.withPlayStats(playStats[song.id])
                if (releaseLoadedLyrics && withStats.lyricsLoaded) {
                    withStats.copy(
                        lyricsDocument = com.mica.music.data.LyricsDocument(),
                        lyricsLoaded = false,
                    )
                } else {
                    withStats
                }
            }
            DiagnosticLog.event(
                diagnosticTag,
                "$diagnosticReason stats durMs=${SystemClock.elapsedRealtime() - statsStartedMs} songs=${scanned.size}",
            )

            val presentationStartedMs = SystemClock.elapsedRealtime()
            val timedPresentation = LibraryPresentationBuilder.prepareTimed(
                scannedSongs = scanned,
                field = field,
                direction = direction,
                useInputOrder = useInputOrder,
                cachedSectionTargets = cachedSectionTargets,
                customOrderIds = customOrderIds,
            )
            val presentation = timedPresentation.presentation
            val proposedCustomOrder = if (field == SongSortField.CUSTOM) {
                presentation.visible.map(Song::id).takeIf { it != customOrderIds }
            } else {
                null
            }
            DiagnosticLog.event(
                diagnosticTag,
                "$diagnosticReason presentation durMs=${SystemClock.elapsedRealtime() - presentationStartedMs} " +
                    "sortMs=${timedPresentation.timing.sortMs} " +
                    "labelsMs=${timedPresentation.timing.labelsMs} " +
                    "sectionsMs=${timedPresentation.timing.sectionsMs} " +
                    "raw=${scanned.size} visible=${presentation.visible.size} sort=$field/$direction " +
                    "cachedOrder=$useInputOrder labels=${presentation.fastScrollIndex?.labels?.size ?: 0} " +
                    "sections=${presentation.fastScrollIndex?.sectionTargets?.size ?: 0} " +
                    "cachedSections=${cachedSectionTargets != null}",
            )

            PreparedLibrarySongs(
                scanned = scanned,
                visible = presentation.visible,
                fastScrollIndex = presentation.fastScrollIndex,
                catalogRevision = catalogRevision,
                authorityRevision = authorityRevision,
                presentationRevision = presentationRevision,
                customOrderIdsToPersist = proposedCustomOrder,
            )
        }
    }

    fun persistPreparedCustomOrderIfCurrent(prepared: PreparedLibrarySongs) {
        val ids = prepared.customOrderIdsToPersist ?: return
        if (backing.presentationRevision != prepared.presentationRevision) return
        LibraryBrowseSettings.setCustomSongOrderIds(backing.context, ids)
    }

    private fun Song.withPlayStats(stats: PlayStats): Song = copy(
        playCount = stats.count,
        totalListenSeconds = stats.totalListenSeconds,
        lastPlayedAtMs = stats.lastPlayedAtMs,
    )

    private fun persistCustomOrderIfNeeded(visible: List<Song>) {
        if (backing.sortField != SongSortField.CUSTOM) return
        val ids = visible.map { it.id }
        if (ids != LibraryBrowseSettings.customSongOrderIds(backing.context)) {
            LibraryBrowseSettings.setCustomSongOrderIds(backing.context, ids)
        }
    }
}
