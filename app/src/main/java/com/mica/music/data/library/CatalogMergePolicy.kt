package com.mica.music.data.library

import com.mica.music.data.ScannedSongLyrics
import com.mica.music.data.Song
import com.mica.music.data.scanner.AutoSyncVisibleDelta

/**
 * Single authoritative merge policy shared across all five local catalog ingestion pipelines
 * (`FULL`, `TARGETED_REFRESH`, `ARTWORK_REPAIR`, `DEVICE AUTO`, and `SAF AUTO`).
 *
 * Consolidating these rules in one pure deep policy guarantees that user exclusions, resident
 * artwork preservation during canonical metadata/relation probes, unloaded-lyrics normalization,
 * minimum-duration `FILTERED_OUT` semantics, artwork hydration eligibility, and concurrent-mutation
 * rebasing cannot drift between manual scans and automatic sync pipelines.
 */
internal object CatalogMergePolicy {

    internal data class AutoSyncMergedCatalog(
        val nextSnapshot: List<Song>,
        val visibleDelta: AutoSyncVisibleDelta,
        val membershipChanges: List<MembershipChange>,
        val artworkHydrationSongIds: Set<String>,
        val eligibleLyricsByStableObjectKey: Map<String, ScannedSongLyrics>,
    )

    /**
     * Merges validated object-level AUTO sync updates (DEVICE or SAF, including optional SAF
     * directory relation rematches) onto [currentSongs].
     */
    fun mergeAutoSyncSnapshot(
        sourceIdentity: SourceIdentityKey,
        currentSongs: List<Song>,
        initialMembershipChanges: List<MembershipChange>,
        primaryResolvedSongs: Map<String, Song>,
        secondaryResolvedSongs: Map<String, Song> = emptyMap(),
        resolvedLyricsByStableObjectKey: Map<String, ScannedSongLyrics> = emptyMap(),
        blockedStableObjectKeys: Set<String> = emptySet(),
        excludedStableObjectKeys: Set<String> = emptySet(),
        minDurationMs: Long = 60_000L,
        treatUnknownFingerprintProbeAsAudioChanged: Boolean = false,
    ): AutoSyncMergedCatalog {
        val membershipChanges = initialMembershipChanges.toMutableList()
        val approvedRemovedKeys = membershipChanges
            .mapTo(linkedSetOf(), MembershipChange::stableObjectKey)

        val currentById = currentSongs.associateBy(Song::id)
        val nextById = LinkedHashMap<String, Song>(currentById)
        approvedRemovedKeys.forEach(nextById::remove)
        if (excludedStableObjectKeys.isNotEmpty()) {
            excludedStableObjectKeys.forEach(nextById::remove)
        }

        primaryResolvedSongs.forEach { (stableKey, candidate) ->
            if (stableKey in approvedRemovedKeys) return@forEach
            if (stableKey in blockedStableObjectKeys) return@forEach
            if (stableKey in excludedStableObjectKeys) return@forEach
            val preservedArtUri = candidate.albumArtUri ?: currentById[stableKey]?.albumArtUri
            nextById[stableKey] = normalizeAutoSyncSong(candidate, preservedArtUri)
        }

        secondaryResolvedSongs.forEach { (stableKey, candidate) ->
            if (stableKey in approvedRemovedKeys) return@forEach
            if (stableKey in excludedStableObjectKeys) return@forEach
            val preservedArtUri = candidate.albumArtUri
                ?: nextById[stableKey]?.albumArtUri
                ?: currentById[stableKey]?.albumArtUri
            nextById[stableKey] = normalizeAutoSyncSong(candidate, preservedArtUri)
        }

        membershipChanges += applyAutoSyncDurationFilter(
            nextById = nextById,
            previousIds = currentById.keys,
            sourceIdentity = sourceIdentity,
            minDurationMs = minDurationMs,
        )
        membershipChanges.mapTo(approvedRemovedKeys, MembershipChange::stableObjectKey)

        val addedIds = nextById.keys
            .filterTo(linkedSetOf()) { it !in currentById }
        val updatedIds = nextById.keys
            .asSequence()
            .filter { it in currentById }
            .filter { key ->
                hasPersistentSongColumnDiff(
                    previous = currentById.getValue(key),
                    next = nextById.getValue(key),
                )
            }
            .toCollection(linkedSetOf())
        val visibleDelta = AutoSyncVisibleDelta(
            addedIds = addedIds,
            updatedIds = updatedIds,
            removedStableObjectKeys = approvedRemovedKeys,
        )

        val artworkHydrationSongIds = buildSet {
            addAll(addedIds)
            updatedIds.forEach { stableKey ->
                val prev = currentById[stableKey] ?: return@forEach
                val next = nextById[stableKey] ?: return@forEach
                val unknownFingerprintProbed = treatUnknownFingerprintProbeAsAudioChanged &&
                    next.sizeBytes <= 0L &&
                    next.dateModifiedMs <= 0L &&
                    stableKey in primaryResolvedSongs
                val audioChanged = next.sizeBytes != prev.sizeBytes ||
                    next.dateModifiedMs != prev.dateModifiedMs ||
                    next.mediaUri != prev.mediaUri ||
                    unknownFingerprintProbed
                if (next.albumArtUri.isNullOrBlank() || audioChanged) {
                    add(stableKey)
                }
            }
        }

        val eligibleLyrics = resolvedLyricsByStableObjectKey
            .asSequence()
            .filter { (stableKey, _) ->
                stableKey in nextById &&
                    stableKey !in approvedRemovedKeys &&
                    stableKey !in blockedStableObjectKeys &&
                    stableKey !in excludedStableObjectKeys
            }
            .associate { it.key to it.value }

        return AutoSyncMergedCatalog(
            nextSnapshot = nextById.values.toList(),
            visibleDelta = visibleDelta,
            membershipChanges = membershipChanges,
            artworkHydrationSongIds = artworkHydrationSongIds,
            eligibleLyricsByStableObjectKey = eligibleLyrics,
        )
    }

    /**
     * Applies durable user exclusions and merges targeted single-song/subset metadata refreshes
     * onto [previousSongs] while preserving storage location identity on targeted updates.
     */
    fun mergeFullOrTargetedScan(
        scannedSongs: List<Song>,
        previousSongs: List<Song>,
        targetSongIds: Set<String>,
        excludedStableObjectKeys: Set<String>,
    ): List<Song> {
        val afterExclusions = if (excludedStableObjectKeys.isEmpty()) {
            scannedSongs
        } else {
            scannedSongs.filterNot { song ->
                userExclusionStableObjectKey(song) in excludedStableObjectKeys
            }
        }
        if (targetSongIds.isEmpty() || previousSongs.isEmpty()) {
            return afterExclusions
        }
        val scannedById = afterExclusions.associateBy(Song::id)
        return previousSongs.mapNotNull { previous ->
            if (userExclusionStableObjectKey(previous) in excludedStableObjectKeys) {
                return@mapNotNull null
            }
            if (previous.id !in targetSongIds) return@mapNotNull previous
            val fresh = scannedById[previous.id] ?: return@mapNotNull previous
            fresh.copy(
                mediaUri = previous.mediaUri,
                fileName = previous.fileName,
                folderPath = previous.folderPath,
                filePath = previous.filePath,
                dateAddedMs = previous.dateAddedMs,
            )
        }
    }

    /**
     * Rebases an asynchronous scan/AUTO candidate snapshot onto the live [currentCatalog] when
     * in-memory mutations (manual deletions, play-count updates, cover colors, loudness analysis)
     * occurred after [scanStartCatalog] was captured.
     */
    fun rebaseForCurrentCatalog(
        scanned: List<Song>,
        scanStartCatalog: List<Song>,
        currentCatalog: List<Song>,
        catalogChanged: Boolean,
    ): List<Song> {
        if (!catalogChanged) return scanned

        val startIds = scanStartCatalog.mapTo(HashSet(scanStartCatalog.size), Song::id)
        val currentById = currentCatalog.associateBy(Song::id)
        val currentIds = currentById.keys
        val locallyRemovedIds = startIds - currentIds
        val scannerIds = scanned.mapTo(HashSet(scanned.size), Song::id)

        val rebased = ArrayList<Song>(scanned.size + currentCatalog.size)
        scanned.forEach { scannedSong ->
            if (scannedSong.id in locallyRemovedIds) return@forEach
            val current = currentById[scannedSong.id]
            rebased += if (current == null) {
                scannedSong
            } else {
                scannedSong.withCompatibleAttributes(current).copy(
                    playbackUri = current.playbackUri,
                    playCount = current.playCount,
                    totalListenSeconds = current.totalListenSeconds,
                    lastPlayedAtMs = current.lastPlayedAtMs,
                )
            }
        }

        currentCatalog.forEach { current ->
            if (current.id !in startIds && current.id !in scannerIds) {
                rebased += current
            }
        }
        return rebased
    }

    private fun hasPersistentSongColumnDiff(previous: Song, next: Song): Boolean {
        val normalizedPrev = if (previous.lyricsLoaded) previous.copy(lyricsLoaded = false) else previous
        val normalizedNext = if (next.lyricsLoaded) next.copy(lyricsLoaded = false) else next
        return normalizedPrev != normalizedNext
    }

    private fun normalizeAutoSyncSong(
        candidate: Song,
        preservedArtUri: String?,
    ): Song = if (preservedArtUri == candidate.albumArtUri && !candidate.lyricsLoaded) {
        candidate
    } else {
        candidate.copy(
            albumArtUri = preservedArtUri,
            lyricsLoaded = false,
        )
    }
}

internal fun Song.withCompatibleAttributes(current: Song): Song {
    if (source != current.source || mediaUri != current.mediaUri ||
        sizeBytes != current.sizeBytes || dateModifiedMs != current.dateModifiedMs
    ) return this
    val color = if (albumArtUri == current.albumArtUri && !albumArtUri.isNullOrBlank() &&
        com.mica.music.data.scanner.canPersistCoverColor(this, id, albumArtUri, current.coverColorArgb) &&
        current.coverColorArgb != 0
    ) current.coverColorArgb else coverColorArgb
    val analysis = current.loudnessAnalysis.takeIf { it.matches(this) } ?: loudnessAnalysis
    return if (color == coverColorArgb && analysis == loudnessAnalysis) this
    else copy(coverColorArgb = color, loudnessAnalysis = analysis)
}
