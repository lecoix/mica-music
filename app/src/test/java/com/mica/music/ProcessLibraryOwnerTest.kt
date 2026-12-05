package com.mica.music

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.PlayHistoryStore
import com.mica.music.data.ScanSource
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.data.local.LibraryRepository
import com.mica.music.testutil.SongFixtures
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProcessLibraryOwnerTest {

    @Test
    fun manifestDeclaresSingleTaskLaunchModeForMicaMainActivity() {
        val app = ApplicationProvider.getApplicationContext<MicaApp>()
        @Suppress("DEPRECATION")
        val info = app.packageManager.getActivityInfo(
            ComponentName(app, MicaMainActivity::class.java),
            0,
        )

        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
    }

    @Test
    fun multipleMainViewModelsShareSingleProcessMusicLibraryAndClearDoesNotReleaseIt() {
        val app = ApplicationProvider.getApplicationContext<MicaApp>()
        val storeA = ViewModelStore()
        val storeB = ViewModelStore()
        val factory = ViewModelProvider.AndroidViewModelFactory(app)

        val vmA = ViewModelProvider(storeA, factory)[MainViewModel::class.java]
        val vmB = ViewModelProvider(storeB, factory)[MainViewModel::class.java]

        assertSame(app.musicLibrary, vmA.library)
        assertSame(vmA.library, vmB.library)

        // Clearing the first ViewModel must not release the process-owned MusicLibrary.
        storeA.clear()
        assertSame(app.musicLibrary, vmB.library)
        assertFalse(app.musicLibrary.isReleased)
        vmB.library.updateSort(SongSortField.ARTIST, SortDirection.DESC)
        assertEquals(SongSortField.ARTIST, app.musicLibrary.sortField)
        assertEquals(SortDirection.DESC, app.musicLibrary.sortDirection)
        storeB.clear()
        assertFalse(app.musicLibrary.isReleased)
    }

    @Test
    fun overlappingMainActivityStartStopKeepsForegroundActiveUntilLastActivityStops() {
        val app = ApplicationProvider.getApplicationContext<MicaApp>()
        val activityA = Any()
        val activityB = Any()

        assertFalse(app.desktopLyricsOverlayStateStore.state.value.appInForeground)

        app.onMainActivityStarted(activityA)
        assertTrue(app.desktopLyricsOverlayStateStore.state.value.appInForeground)

        // Overlapping start of a second Activity then stop of the first must stay foreground.
        app.onMainActivityStarted(activityB)
        app.onMainActivityStopped(activityA)
        assertTrue(app.desktopLyricsOverlayStateStore.state.value.appInForeground)

        // Duplicate stop of already-stopped Activity is a no-op.
        app.onMainActivityStopped(activityA)
        assertTrue(app.desktopLyricsOverlayStateStore.state.value.appInForeground)

        // Stopping the final started Activity transitions back to background.
        app.onMainActivityStopped(activityB)
        assertFalse(app.desktopLyricsOverlayStateStore.state.value.appInForeground)
    }

    @Test
    fun singleFlightBootstrapRunsOnceAcrossCallersAndAllowsRetryOnlyAfterFailure() {
        val gate = SingleFlightLibraryBootstrap()

        assertTrue(gate.tryBegin())
        assertFalse(gate.tryBegin())
        assertFalse(gate.isCompleted)

        gate.markFailed()
        assertFalse(gate.isCompleted)
        assertTrue(gate.tryBegin())

        gate.markCompleted()
        assertTrue(gate.isCompleted)
        assertFalse(gate.tryBegin())

        // Failure after completion cannot reset a completed bootstrap.
        gate.markFailed()
        assertTrue(gate.isCompleted)
        assertFalse(gate.tryBegin())
    }

    @Test
    fun localLibraryContinuesReceivingLivePlayStatsAfterMainViewModelAttachAndClear() {
        val app = ApplicationProvider.getApplicationContext<MicaApp>()
        app.getSharedPreferences("mica_play_counts", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        val song = SongFixtures.song("live-stats-local").copy(playCount = 0, totalListenSeconds = 0L)
        runBlocking {
            LibraryRepository(app).save(
                songs = listOf(song),
                lastScanAtMs = 1_000L,
                lastScanSource = ScanSource.DEVICE,
                totalSizeMb = 1,
            )
            app.musicLibrary.loadCachedLibrary()
        }
        assertEquals(0, app.musicLibrary.songById(song.id)?.playCount)

        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            ViewModelProvider.AndroidViewModelFactory(app),
        )[MainViewModel::class.java]
        assertSame(app.musicLibrary, vm.library)

        // Recording playback while MainViewModel is attached must update local MusicLibrary live.
        app.playbackStatistics.recordPlay(song.id)
        app.playbackStatistics.recordListenSeconds(song.id, 42L)
        waitUntil {
            shadowOf(Looper.getMainLooper()).idle()
            val current = app.musicLibrary.songById(song.id)
            current != null && current.playCount >= 1 && current.totalListenSeconds >= 42L
        }
        assertEquals(1, app.musicLibrary.songById(song.id)?.playCount)
        assertEquals(42L, app.musicLibrary.songById(song.id)?.totalListenSeconds)

        // Clearing MainViewModel must not detach the process-lifetime MusicLibrary sink.
        store.clear()
        app.playbackStatistics.recordPlay(song.id)
        waitUntil {
            shadowOf(Looper.getMainLooper()).idle()
            (app.musicLibrary.songById(song.id)?.playCount ?: 0) >= 2
        }
        assertEquals(2, app.musicLibrary.songById(song.id)?.playCount)
        assertEquals(2, PlayHistoryStore.getStats(app, song.id).count)
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            if (predicate()) return
            Thread.sleep(10L)
        }
        assertTrue("Condition did not become true within ${timeoutMs}ms", predicate())
    }
}
