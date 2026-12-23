package com.mica.music.ui.components

import com.mica.music.R
import com.mica.music.actions.DeleteSongResult
import org.junit.Assert.assertEquals
import org.junit.Test

class MicaSnackbarHostTest {
    @Test
    fun playlistNamesCannotChangeTheOperation() {
        for (name in listOf("Trial and Error", "Sleep Timer Disabled", "Scan Complete", "睡眠定时已关闭", "失败")) {
            val message = "Added to “$name”"
            val visuals = MicaSnackbarVisuals(message)
            assertEquals(MicaSnackbarKind.Info, visuals.kind)
            assertEquals(message, visuals.message)
        }
    }

    @Test
    fun titlesComeFromTheEventEvenWhenWordingChanges() {
        val message = "Network unavailable. Please check your connection."
        assertEquals(R.string.snackbar_title_error, MicaSnackbarVisuals(message, MicaSnackbarKind.Error).kind.titleRes)
        assertEquals(R.string.snackbar_title_sleep_ended, MicaSnackbarKind.SleepEnded.titleRes)
        assertEquals(R.string.snackbar_title_scan_complete, MicaSnackbarKind.ScanComplete.titleRes)
    }

    @Test
    fun deletionDistinguishesFailuresAndPendingCleanupFromSuccess() {
        val deleted = DeleteSongResult(true, true, true, true)
        assertEquals(MicaSnackbarKind.Info, deleted.snackbarKind)
        assertEquals(MicaSnackbarKind.Partial, deleted.copy(playlistCleanupSucceeded = false).snackbarKind)
        assertEquals(MicaSnackbarKind.Partial, deleted.copy(playlistCleanupSucceeded = false, playlistCleanupQueued = true).snackbarKind)
        assertEquals(MicaSnackbarKind.Partial, deleted.copy(fileDeleted = false).snackbarKind)
        assertEquals(MicaSnackbarKind.Error, deleted.copy(fileDeleted = false, libraryRemoved = false).snackbarKind)
    }
}
