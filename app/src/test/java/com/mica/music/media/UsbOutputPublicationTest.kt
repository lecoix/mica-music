package com.mica.music.media

import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.mica.music.media.usbhybrid.DesiredUsbOutput
import com.mica.music.media.usbhybrid.FrozenPlaybackIntent
import com.mica.music.media.usbhybrid.UsbDeviceCandidate
import com.mica.music.media.usbhybrid.UsbHybridPlaybackBinding
import com.mica.music.media.usbhybrid.UsbOutputEvent
import com.mica.music.media.usbhybrid.UsbOutputPhase
import com.mica.music.media.usbhybrid.UsbOutputState
import com.mica.music.media.usbhybrid.UsbRuntimeHandle
import com.mica.music.usb.UsbStableIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class UsbOutputPublicationTest {
    private val observed = PlaybackOutputStatusChannel()
    private var during: PlaybackOutputAvailability? = null
    private val dacRuntime = UsbRuntimeHandle(7, "/dev/bus/usb/001/007")
    private val identity = UsbStableIdentity(0x1234, 0x5678, 0x0100, "test-dac")
    private val candidate = UsbDeviceCandidate(
        identity = identity,
        runtimeHandle = dacRuntime,
        manufacturerName = "Test",
        productName = "DAC",
        hasAudioOutput = true,
    )

    @Test fun failedExclusiveBuildCannotRemainOpening() {
        val coordinator = DefaultUsbOutputCoordinator(
            context = ApplicationProvider.getApplicationContext<android.app.Application>(),
            mainHandler = Handler(Looper.getMainLooper()),
            outputStatusChannel = observed,
            playback = FakePlaybackPort(rebuildSharedSucceeded = false),
        )
        try {
            coordinator.setField("state", permissionWaiting().copy(phase = UsbOutputPhase.ExclusiveOpening))
            coordinator.setField("candidate", candidate)
            coordinator.javaClass.getDeclaredMethod("openExclusiveForState").apply {
                isAccessible = true
            }.invoke(coordinator)
            val phase = coordinator.stateForTest().phase
            assertTrue("Unexpected phase $phase", phase is UsbOutputPhase.Failed)
            assertEquals("EXCLUSIVE_STACK_BUILD_FAILED", (phase as UsbOutputPhase.Failed).code)
            assertEquals(PlaybackOutputAvailability.FAILED, observed.status.value.availability)
        } finally {
            coordinator.close()
        }
    }

    @Test fun sharedPlayerRebuildFailureTransitionsToFailedPhaseInsteadOfRemainingSharedActive() {
        val outputStatusChannel = observed
        val application = ApplicationProvider.getApplicationContext<android.app.Application>()
        val coordinator = DefaultUsbOutputCoordinator(
            context = application,
            mainHandler = Handler(Looper.getMainLooper()),
            outputStatusChannel = outputStatusChannel,
            playback = FakePlaybackPort(rebuildSharedSucceeded = false),
        )
        try {
            coordinator.setField("state", routeWaiting())
            coordinator.dispatch(UsbOutputEvent.AndroidSharedRouteReady)

            val phase = coordinator.stateForTest().phase
            assertTrue("Expected Failed phase after shared rebuild failure, got $phase", phase is UsbOutputPhase.Failed)
            assertEquals("SHARED_PLAYER_BUILD_FAILED", (phase as UsbOutputPhase.Failed).code)
            assertEquals(PlaybackOutputAvailability.FAILED, outputStatusChannel.status.value.availability)
            assertEquals(PlaybackOutputAvailability.SWITCHING, during)
        } finally {
            coordinator.close()
        }
    }

    private fun routeWaiting() = UsbOutputState(
        desiredMode = DesiredUsbOutput.Shared,
        phase = UsbOutputPhase.SharedRouteWaiting,
        generation = 4L,
        frozenIntent = FrozenPlaybackIntent(4L, true),
    )

    private fun permissionWaiting() = UsbOutputState(
        desiredMode = DesiredUsbOutput.ExactPcm,
        phase = UsbOutputPhase.PermissionWaiting,
        generation = 6L,
        frozenIntent = FrozenPlaybackIntent(6L, true),
        targetStable = true,
    )

    private inner class FakePlaybackPort(
        private val rebuildSharedSucceeded: Boolean = true,
    ) : UsbOutputPlaybackPort {
        override fun captureHandoff(): PlaybackStackHandoff? = null
        override fun hasPlaybackStack(): Boolean = false
        override fun isSharedOutputActive(): Boolean = true
        override fun currentPlayWhenReady(): Boolean = false
        override fun currentAudioSessionId(): Int? = null
        override fun retireBeforeUsbRequest() = Unit
        override fun rebuildShared(handoff: PlaybackStackHandoff?, reason: String): Boolean {
            during = observed.status.value.availability
            return rebuildSharedSucceeded
        }

        override fun rebuildExclusive(
            mode: DesiredUsbOutput,
            binding: UsbHybridPlaybackBinding,
            handoff: PlaybackStackHandoff?,
            reason: String,
        ) = false
        override fun restorePlaybackIntent(playWhenReady: Boolean) = Unit
    }

    private fun DefaultUsbOutputCoordinator.dispatch(event: UsbOutputEvent) {
        javaClass.getDeclaredMethod("dispatch", UsbOutputEvent::class.java)
            .apply { isAccessible = true }
            .invoke(this, event)
    }

    private fun Any.setField(name: String, value: Any?) {
        javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }
}
