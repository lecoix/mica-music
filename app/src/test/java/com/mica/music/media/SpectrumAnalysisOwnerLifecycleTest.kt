package com.mica.music.media

import org.junit.After
import org.junit.Before
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumAnalysisOwnerLifecycleTest {
    private val first = Any()
    private val second = Any()

    @Before
    fun setUp() {
        MicaSpectrumAnalyzer.resetAnalysisOwnersForTest()
    }

    @After
    fun tearDown() {
        MicaSpectrumAnalyzer.setPlaybackAdvancing(false)
        MicaSpectrumAnalyzer.resetAnalysisOwnersForTest()
        MicaSpectrumAnalyzer.setEnabled(false, notifyPipeline = false)
    }

    @Test
    fun olderActivityStoppingDoesNotDisableNewerStartedActivity() {
        MicaSpectrumAnalyzer.setEnabled(true, notifyPipeline = false)

        MicaSpectrumAnalyzer.setAnalysisActive(first, true)
        MicaSpectrumAnalyzer.setAnalysisActive(second, true)
        MicaSpectrumAnalyzer.setAnalysisActive(first, false)

        assertTrue(MicaSpectrumAnalyzer.isAnalysisActive())

        MicaSpectrumAnalyzer.setAnalysisActive(second, false)
        assertFalse(MicaSpectrumAnalyzer.isAnalysisActive())
    }

    @Test
    fun scheduledTickerRunsOnlyWhileEnabledVisibleAndAdvancing() {
        MicaSpectrumAnalyzer.setPlaybackAdvancing(false)
        assertFalse(MicaSpectrumAnalyzer.isTickerScheduledForTest())

        MicaSpectrumAnalyzer.setEnabled(true, notifyPipeline = false)
        assertFalse(MicaSpectrumAnalyzer.isTickerScheduledForTest())

        MicaSpectrumAnalyzer.setAnalysisActive(first, true)
        assertFalse(MicaSpectrumAnalyzer.isTickerScheduledForTest())

        MicaSpectrumAnalyzer.setPlaybackAdvancing(true)
        assertTrue(MicaSpectrumAnalyzer.isTickerScheduledForTest())

        MicaSpectrumAnalyzer.setPlaybackAdvancing(false)
        assertFalse(MicaSpectrumAnalyzer.isTickerScheduledForTest())

        MicaSpectrumAnalyzer.setPlaybackAdvancing(true)
        assertTrue(MicaSpectrumAnalyzer.isTickerScheduledForTest())

        MicaSpectrumAnalyzer.setAnalysisActive(first, false)
        assertFalse(MicaSpectrumAnalyzer.isTickerScheduledForTest())
    }
}