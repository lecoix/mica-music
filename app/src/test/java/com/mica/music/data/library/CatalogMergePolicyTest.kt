package com.mica.music.data.library

import com.mica.music.data.LyricsSlots
import com.mica.music.data.ScannedSongLyrics
import com.mica.music.testutil.SongFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogMergePolicyTest {

    @Test
    fun autoSyncMergeEnforcesIdenticalArtworkExclusionAndLyricsInvariantsAcrossDeviceAndSaf() {
        val existingKept = SongFixtures.song("kept").copy(
            albumArtUri = "content://com.mica.music.albumart/managed/kept/sha1",
            lyricsLoaded = true,
        )
        val existingExcluded = SongFixtures.song("excluded-from-overlapping-saf").copy(
            albumArtUri = "content://com.mica.music.albumart/managed/excl/sha2",
        )
        val addedNew = SongFixtures.song("added").copy(
            albumArtUri = null,
            lyricsLoaded = true,
        )
        val updatedMetadataOnly = existingKept.copy(
            title = "Updated Title",
            albumArtUri = null, // READ_ONLY_CANONICAL stage-1 probe omits embedded art extraction
            lyricsLoaded = true,
        )
        val relationRematched = updatedMetadataOnly.copy(
            musicVideoUri = "content://provider/mv.mp4",
            albumArtUri = null,
            lyricsLoaded = true,
        )

        val merged = CatalogMergePolicy.mergeAutoSyncSnapshot(
            sourceIdentity = SourceIdentityKey.folder("content://provider/tree/music"),
            currentSongs = listOf(existingKept, existingExcluded),
            initialMembershipChanges = emptyList(),
            primaryResolvedSongs = mapOf(
                existingKept.id to updatedMetadataOnly,
                addedNew.id to addedNew,
                existingExcluded.id to existingExcluded.copy(title = "Must stay excluded"),
            ),
            secondaryResolvedSongs = mapOf(
                existingKept.id to relationRematched,
            ),
            resolvedLyricsByStableObjectKey = mapOf(
                existingKept.id to ScannedSongLyrics(existingKept.id, "rev-k", LyricsSlots()),
                existingExcluded.id to ScannedSongLyrics(existingExcluded.id, "rev-x", LyricsSlots()),
            ),
            excludedStableObjectKeys = setOf(existingExcluded.id),
            minDurationMs = 1_000L,
        )

        assertEquals(setOf(existingKept.id, addedNew.id), merged.nextSnapshot.map { it.id }.toSet())
        val mergedKept = merged.nextSnapshot.single { it.id == existingKept.id }
        assertEquals("Updated Title", mergedKept.title)
        assertEquals("content://provider/mv.mp4", mergedKept.musicVideoUri)
        // Existing managed artwork URI must survive both primary metadata probe and relation rematch.
        assertEquals(existingKept.albumArtUri, mergedKept.albumArtUri)
        // Catalog snapshot must never stay marked lyricsLoaded=true.
        assertTrue(merged.nextSnapshot.none { it.lyricsLoaded })
        // Excluded song lyrics must not enter staging; kept song lyrics remain eligible.
        assertEquals(setOf(existingKept.id), merged.eligibleLyricsByStableObjectKey.keys)
        // Added song without cover requires background artwork hydration; metadata-only update with intact art does not.
        assertEquals(setOf(addedNew.id), merged.artworkHydrationSongIds)
    }

    @Test
    fun fullAndTargetedMergeHonorsExclusionsAndPreservesTargetedStorageLocation() {
        val target = SongFixtures.song("target").copy(
            title = "Before",
            mediaUri = "content://media/external/audio/media/99",
            fileName = "01.flac",
            folderPath = "Album",
            filePath = "Album/01.flac",
            dateAddedMs = 500L,
        )
        val untouched = SongFixtures.song("untouched").copy(title = "Keep Me")
        val excluded = SongFixtures.song("excluded").copy(
            mediaUri = "content://media/external/audio/media/100",
        )
        val exclusionKey = userExclusionStableObjectKey(excluded)

        val targetedResult = CatalogMergePolicy.mergeFullOrTargetedScan(
            scannedSongs = listOf(
                target.copy(
                    title = "After Tag Edit",
                    fileName = "CHANGED.flac",
                    folderPath = "Other",
                    filePath = "Other/CHANGED.flac",
                    dateAddedMs = 999L,
                ),
                untouched.copy(title = "Unexpected Non-Target Mutation"),
                excluded,
            ),
            previousSongs = listOf(target, untouched, excluded),
            targetSongIds = setOf(target.id),
            excludedStableObjectKeys = setOf(exclusionKey),
        )

        assertEquals(listOf(target.id, untouched.id), targetedResult.map { it.id })
        val mergedTarget = targetedResult.first()
        assertEquals("After Tag Edit", mergedTarget.title)
        assertEquals(target.fileName, mergedTarget.fileName)
        assertEquals(target.folderPath, mergedTarget.folderPath)
        assertEquals(target.filePath, mergedTarget.filePath)
        assertEquals(target.dateAddedMs, mergedTarget.dateAddedMs)
        assertEquals("Keep Me", targetedResult[1].title)
        assertFalse(targetedResult.any { it.id == excluded.id })
    }
}
