package com.mica.music.media

import androidx.media3.common.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InProcessPlaybackBridgeTest {

    @Test
    fun isolatedBridgesDoNotLeakNavigationOrderTokensOrOutputStatusAcrossInstances() {
        val bridgeA = InProcessPlaybackBridge()
        val bridgeB = InProcessPlaybackBridge()
        val ids = listOf("a", "b", "c")

        // 1. Pending navigation stays isolated per bridge instance.
        bridgeA.pendingNavigation.prepare(
            targetSongId = "b",
            items = ids.map { id -> MediaItem.Builder().setMediaId(id).build() },
        )
        assertNull(bridgeB.pendingNavigation.consumeNavigationOverride())
        assertEquals("b", bridgeA.pendingNavigation.consumeNavigationOverride()?.targetSongId)
        assertNull(bridgeA.pendingNavigation.consumeNavigationOverride())

        // 2. Order request invalidation on bridgeB cannot invalidate an in-flight request on bridgeA,
        //    while a newer request on bridgeA deterministically fences an older A -> B -> A command.
        val ownerA = ServicePlaybackOrderOwner(bridgeA.orderRequests)
        val fingerprint = PlaybackShuffleSessionCommand.fingerprint(ids)
        val staleTokenA = bridgeA.orderRequests.invalidateRequests()
        val staleRequestA = PlaybackShuffleRequest(
            enabled = true,
            seed = null,
            playbackIndices = listOf(1, 0, 2),
            sourceIndices = listOf(0, 1, 2),
            physicalFingerprint = fingerprint,
            requestId = staleTokenA,
        )
        repeat(5) { bridgeB.orderRequests.invalidateRequests() }
        assertEquals(true, bridgeA.orderRequests.isCurrent(staleTokenA))

        val newestTokenA = bridgeA.orderRequests.invalidateRequests()
        val newestRequestA = PlaybackShuffleRequest(
            enabled = true,
            seed = null,
            playbackIndices = listOf(2, 1, 0),
            sourceIndices = listOf(0, 1, 2),
            physicalFingerprint = fingerprint,
            requestId = newestTokenA,
        )
        assertNotNull(ownerA.accept(newestRequestA, ids, "c"))
        assertNull(ownerA.accept(staleRequestA, ids, "c"))
        assertEquals(listOf("c", "b", "a"), ownerA.project(ids)?.playbackIds)

        // 3. Output status publisher fencing stays isolated per bridge channel.
        val publisherA1 = bridgeA.outputStatus.openPublisher()
        val publisherB1 = bridgeB.outputStatus.openPublisher()
        publisherA1.publish(PlaybackOutputAvailability.SWITCHING, pendingPlayIntent = true)
        publisherB1.publish(PlaybackOutputAvailability.FAILED, pendingPlayIntent = false, failureMessage = "b-error")

        assertEquals(PlaybackOutputAvailability.SWITCHING, bridgeA.outputStatus.status.value.availability)
        assertEquals(PlaybackOutputAvailability.FAILED, bridgeB.outputStatus.status.value.availability)

        val publisherA2 = bridgeA.outputStatus.openPublisher()
        publisherA2.publish(PlaybackOutputAvailability.STABLE, pendingPlayIntent = false)
        val settledA = bridgeA.outputStatus.status.value
        publisherA1.publish(PlaybackOutputAvailability.FAILED, pendingPlayIntent = true, failureMessage = "stale-a")
        assertEquals(settledA, bridgeA.outputStatus.status.value)

        publisherA2.close()
        publisherB1.close()
    }
}
