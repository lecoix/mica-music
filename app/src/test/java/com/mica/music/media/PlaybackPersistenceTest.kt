package com.mica.music.media

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
}
