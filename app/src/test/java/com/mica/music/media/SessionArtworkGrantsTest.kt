package com.mica.music.media

import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionArtworkGrantsTest {
    private val own = "com.mica.music"
    private val car = "test.car"
    private val reads = mutableSetOf<Pair<String, Uri>>()
    private var grants = 0
    private var revokes = 0
    private var lookups = 0
    private fun cover(i: Int) = Uri.parse("content://$own.remoteart/source/a/art/$i")
    private fun owner() = SessionArtworkGrants<String>(own,
        grant = { pkg, uri -> grants++; reads.add(pkg to uri) },
        revoke = { pkg, uri -> revokes++; reads.remove(pkg to uri) },
    )
    private fun at(index: Int): Uri {
        lookups++
        return cover(index)
    }

    @Test fun tenThousandItemReconnectAndTransitionHaveBoundedWork() {
        val owner = owner()
        owner.connect("first", car, true)
        val start = System.nanoTime()
        owner.publish(owner.beginWindow(), artworkWindow(10_000, 5000, 21, 9499, ::at))
        val connected = System.nanoTime()
        assertEquals(3, lookups)
        assertEquals(setOf(21, 5000, 9499).map { car to cover(it) }.toSet(), reads)
        owner.connect("second", car, true)
        owner.disconnect("first")
        val reconnected = System.nanoTime()
        assertEquals(3, grants)
        assertEquals(0, revokes)
        assertEquals(3, lookups)
        owner.publish(owner.beginWindow(), artworkWindow(10_000, 9499, 5000, 42, ::at))
        assertEquals(4, grants)
        assertEquals(1, revokes)
        assertEquals(6, lookups)
        assertTrue(car to cover(42) in reads)
        assertFalse(car to cover(21) in reads)
        owner.disconnect("second")
        assertTrue(reads.isEmpty())
        println("ARTWORK_10K connectUs=${(connected-start)/1000} overlapUs=${(reconnected-connected)/1000} " +
            "lookups=$lookups grants=$grants revokes=$revokes")
    }

    @Test fun staleWindowAfterReplacementOrReleaseCannotRestorePermissions() {
        val owner = owner()
        owner.connect("controller", car, true)
        val delayed = owner.beginWindow()
        val old = artworkWindow(10_000, 300, 299, 301, ::at)
        owner.publish(owner.beginWindow(), artworkWindow(1, 0, -1, -1, ::at))
        owner.publish(delayed, old)
        assertEquals(setOf(car to cover(0)), reads)
        val retiring = owner.beginWindow()
        owner.release()
        owner.publish(retiring, old)
        owner.connect("late", car, true)
        assertTrue(reads.isEmpty())
        assertEquals(1, grants)
        assertEquals(1, revokes)
    }

    @Test fun duplicateArtForeignAuthoritiesAndSharedPackageRespectScope() {
        val owner = owner()
        owner.connect("own", own, true)
        owner.connect("restricted", car, false)
        owner.publish(owner.beginWindow(), artworkWindow(3, 1, 0, 2) {
            when (it) {
                0 -> Uri.parse("content://other.provider/file")
                1 -> cover(1)
                else -> cover(2)
            }
        })
        assertEquals(setOf(car to cover(1)), reads)
        owner.connect("full", car, true)
        assertEquals(setOf(car to cover(1), car to cover(2)), reads)
        owner.disconnect("full")
        assertEquals(setOf(car to cover(1)), reads)
        owner.connect("another", "other.car", true)
        owner.publish(owner.beginWindow(), artworkWindow(3, 0, 2, 1) { cover(3) })
        assertEquals(setOf(car to cover(3), "other.car" to cover(3)), reads)
        owner.publish(owner.beginWindow(), artworkWindow(0, -1, -1, -1) { error("empty") })
        assertTrue(reads.isEmpty())
    }

    @Test fun failedGrantIsRetriedWithoutDuplicatingSuccessfulGrants() {
        var attempts = 0
        val owner = SessionArtworkGrants<String>(own, grant = { _, _ -> ++attempts > 1 }, revoke = { _, _ -> true })
        owner.connect("test", car, true)
        repeat(3) { owner.publish(owner.beginWindow(), artworkWindow(1, 0, 0, 0, ::at)) }
        assertEquals(2, attempts)
        assertEquals(3, lookups)
    }
}
