package com.mica.music.media

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPersistenceTest {
    @Test fun restartReadsNewClearAfterBlockedFinalSave() = runBlocking {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        var persisted = "prior"
        val caller = Thread.currentThread()
        PlaybackPersistence.write {
            started.countDown()
            check(resume.await(5, TimeUnit.SECONDS))
            persisted = "retired"
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            PlaybackPersistence.write { persisted = "cleared" }
            assertEquals("prior", persisted)
        } finally {
            resume.countDown()
        }
        val read = PlaybackPersistence.read {
            assertNotSame(caller, Thread.currentThread())
            persisted
        }
        assertEquals("cleared", read)
    }

    @Test fun awaitDrainFlushesQueuedWritesAndBoundsTimeoutWhenBlocked() {
        var committed = "initial"
        PlaybackPersistence.write {
            committed = "final-cursor"
        }
        assertTrue(PlaybackPersistence.awaitDrain(timeoutMs = 1_000L))
        assertEquals("final-cursor", committed)

        val blocked = CountDownLatch(1)
        val release = CountDownLatch(1)
        PlaybackPersistence.write {
            blocked.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            committed = "after-unblock"
        }
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS))
            assertFalse(PlaybackPersistence.awaitDrain(timeoutMs = 15L))
        } finally {
            release.countDown()
        }
        assertTrue(PlaybackPersistence.awaitDrain(timeoutMs = 1_000L))
        assertEquals("after-unblock", committed)
    }
}
