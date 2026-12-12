package com.mica.music.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffleRestoreTraceTest {
    @Test fun fingerprintsAreStableAndSensitiveToOrder() {
        val ids = listOf("track/a", "track/b", "track/c")
        assertEquals(ShuffleRestoreTrace.orderKey(ids), ShuffleRestoreTrace.orderKey(ids.toList()))
        assertNotEquals(ShuffleRestoreTrace.orderKey(ids), ShuffleRestoreTrace.orderKey(ids.reversed()))
        assertNotEquals(ShuffleRestoreTrace.orderKey(ids), ShuffleRestoreTrace.orderKey(ids.dropLast(1)))
    }

    @Test fun fingerprintIncludesOnlyCountAndOpaqueDigest() {
        val marker = "private/music/secret-track.flac"
        val key = ShuffleRestoreTrace.orderKey(listOf(marker, "other"))
        assertTrue(key.matches(Regex("2:[0-9a-f]{12}")))
        assertFalse(key.contains(marker))
        assertEquals("0:".length + 12, ShuffleRestoreTrace.orderKey(emptyList()).length)
    }
}
