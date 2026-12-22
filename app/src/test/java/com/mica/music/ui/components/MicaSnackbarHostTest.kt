package com.mica.music.ui.components

import com.mica.music.R
import org.junit.Assert.assertEquals
import org.junit.Test

class MicaSnackbarHostTest {

    @Test
    fun scanSummaryUsesLibraryCompletionStyle() {
        assertEquals(
            MicaSnackbarKind.ScanComplete,
            micaSnackbarKind("Scan complete: 12 added, 3 updated"),
        )
        assertEquals(
            MicaSnackbarCopy(R.string.snackbar_title_scan_complete, "12 added, 3 updated"),
            micaSnackbarCopy("Scan complete: 12 added, 3 updated"),
        )
    }

    @Test
    fun sleepTimerMessagesUseSleepTimerStyle() {
        assertEquals(
            MicaSnackbarCopy(R.string.snackbar_title_sleep_active, "Will stop playback in 30 min"),
            micaSnackbarCopy("Will stop playback in 30 min"),
        )
        assertEquals(
            MicaSnackbarCopy(R.string.snackbar_title_sleep_ended, "Playback paused"),
            micaSnackbarCopy("Sleep timer ended, Playback paused"),
        )
    }

    @Test
    fun failuresUseErrorStyle() {
        assertEquals(
            MicaSnackbarKind.Error,
            micaSnackbarKind("Unable to share this track"),
        )
    }
}
