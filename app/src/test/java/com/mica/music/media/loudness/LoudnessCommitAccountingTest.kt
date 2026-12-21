package com.mica.music.media.loudness
import com.mica.music.data.*
import com.mica.music.testutil.SongFixtures
import androidx.test.core.app.ApplicationProvider
import androidx.media3.decoder.ffmpeg.OfflineFfmpegPcmDecoder
import io.mockk.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LoudnessCommitAccountingTest {
    @Test fun fullBatchFails() = checkScan(32)
    @Test fun tailFails() = checkScan(33)
    private fun checkScan(n: Int) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val songs = SongFixtures.queue(n).map { it.copy(source = SongSource.LIBRARY, fileName = "song.flac") }
        val library = mockk<MusicLibrary>(relaxed = true)
        every { library.songs } returns songs
        every { library.songById(any()) } answers { songs.single{ it.id == firstArg<String>() } }
        var accepted = 0
        var commits = 0
        coEvery { library.commitLoudnessAnalyses(any(), false) } answers {
            val batch = firstArg<Map<String, LoudnessAnalysis>>()
            commits++
            if (n == 32 || batch.size < 32) throw java.io.IOException("write rejected")
            accepted += batch.size
            batch.keys
        }
        mockkStatic(OfflineFfmpegPcmDecoder::class)
        try {
            val wave = FloatArray(48000) { (0.25*kotlin.math.sin(it*2.0*kotlin.math.PI*440/48000)).toFloat() }
            val decoded = OfflineFfmpegPcmDecoder.Result::class.java.declaredConstructors.first()
                .apply { isAccessible = true }
                .newInstance("fixture", 48000, 1, 48000L) as OfflineFfmpegPcmDecoder.Result
            every { OfflineFfmpegPcmDecoder.decode(any(), any(), any()) } answers {
                val c = thirdArg<OfflineFfmpegPcmDecoder.PcmConsumer>()
                c.onFormat(48000, 1)
                c.onPcm(wave, wave.size)
                decoded
            }
            val m = LoudnessScanManager
            assertTrue(m.startLibraryScan(ctx, library, false))
            val job = m.javaClass.getDeclaredField("libraryJob").apply{isAccessible = true}.get(m) as Job
            // A successful batch notifies the queue on Main. Drain Robolectric's paused looper.
            val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            val deadline = System.nanoTime() + 15_000_000_000L
            while (!job.isCompleted && System.nanoTime() < deadline) {
                main.idle()
                Thread.sleep(5)
            }
            assertTrue(job.isCompleted)
            val state = m.state.value
            assertEquals(if (n == 32) 1 else 2, commits)
            assertEquals(n, state.completed)
            assertEquals(accepted, state.succeeded)
            assertEquals(n - accepted, state.failed)
        } finally { unmockkStatic(OfflineFfmpegPcmDecoder::class) }
    }
}
