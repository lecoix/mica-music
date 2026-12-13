package com.mica.music.media.usbhybrid

import com.mica.music.usb.UsbStableIdentity

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbHybridSessionOwnerTest {
    private val sk02 = UsbStableIdentity(0x262a, 0x1001, 0x0100, "descriptor-a")
    private val runtimeA = UsbRuntimeHandle(11, "/dev/bus/usb/001/011")

    @Test fun failedCleanupOfStaleOpenCannotDisappearFromNextRetirement() {
        val opening = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val effects = RecordingEffects(opening, resume)
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.armAuthorizedTarget(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            val old = owner.requestOpen(epoch, UsbStreamFormat.Pcm(48_000, 2, 16))
            assertTrue(opening.await(2, TimeUnit.SECONDS))
            effects.beforeClose = { error("physical close failed") }
            val retirement = owner.retireExclusiveSession()
            resume.countDown()
            runCatching { retirement.get(2, TimeUnit.SECONDS) }
            assertTrue(old.isCompletedExceptionally)
            assertTrue(retirement.isCompletedExceptionally)
            effects.beforeClose = {}
            owner.retireExclusiveSession().get(2, TimeUnit.SECONDS)
            assertEquals(listOf(71L, 71L, 71L), effects.closedSessionIds)
        }
    }

    @Test fun closeFailureKeepsTheExactSessionForRetry() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.armAuthorizedTarget(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            owner.requestOpen(epoch, UsbStreamFormat.Pcm(48_000, 2, 16)).get()
            effects.beforeClose = { error("injected close failure") }
            val failed = owner.retireExclusiveSession()
            assertTrue(runCatching { failed.get(2, TimeUnit.SECONDS) }.isFailure)
            assertTrue(failed.isCompletedExceptionally)
            effects.beforeClose = {}
            val receipt = owner.retireExclusiveSession().get(2, TimeUnit.SECONDS)
            assertEquals(owner.currentEpoch(), receipt)
            assertEquals(listOf(71L, 71L), effects.closedSessionIds)
        }
    }

    @Test fun lateCloseCannotAcknowledgeAReplacedRequest() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.armAuthorizedTarget(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            val format = UsbStreamFormat.Pcm(48_000, 2, 16)
            owner.requestOpen(epoch, format).get()
            val started = CountDownLatch(1)
            val resume = CountDownLatch(1)
            effects.beforeClose = { started.countDown(); check(resume.await(2, TimeUnit.SECONDS)) }
            val old = owner.retireExclusiveSession()
            assertTrue(started.await(2, TimeUnit.SECONDS))
            assertTrue(runCatching { old.get(1, TimeUnit.MILLISECONDS) }.exceptionOrNull() is java.util.concurrent.TimeoutException)
            val winner = owner.armAuthorizedTarget(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            val next = owner.requestOpen(winner, format)
            assertEquals(1, effects.openCount)
            resume.countDown()
            assertEquals(72L, next.get(2, TimeUnit.SECONDS).sessionId)
            assertTrue(old.isCompletedExceptionally)
            assertEquals(listOf(71L), effects.closedSessionIds)
            assertEquals(winner.value, owner.facts.value.requestEpoch)
        }
    }

    @Test
    fun failedStackRetirementMintsFenceButDoesNotRequestPermission() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.failRequest(
                UsbExclusiveMode.USB_DOP,
                sk02,
                runtimeA,
                UsbFailure("STACK_RELEASE_FAILED", "release timed out"),
            )
            owner.awaitIdle()

            assertEquals(epoch.value, owner.facts.value.requestEpoch)
            assertEquals("STACK_RELEASE_FAILED", owner.facts.value.failure?.code)
            assertEquals(PermissionState.NOT_REQUIRED, owner.facts.value.permission)
            assertEquals(0, effects.permissionRequestCount)
        }
    }

    @Test
    fun oldPermissionResultCannotOpenAfterNewModeRequest() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val oldEpoch = owner.request(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            effects.awaitPermissionRequest()

            val newEpoch = owner.request(UsbExclusiveMode.SHARED_PCM, null, null)
            owner.onPermissionResult(
                UsbPermissionResult(oldEpoch, UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA, granted = true),
            )
            owner.awaitIdle()

            assertTrue(newEpoch.value > oldEpoch.value)
            assertEquals(0, effects.openCount)
            assertEquals(UsbExclusiveMode.SHARED_PCM, owner.facts.value.requestedMode)
            assertNull(owner.facts.value.activeMode)
        }
    }

    @Test
    fun permissionResultFromReplacedRuntimeTargetFailsClosed() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.request(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            effects.awaitPermissionRequest()
            owner.onPermissionResult(
                UsbPermissionResult(
                    epoch,
                    UsbExclusiveMode.USB_EXACT_PCM,
                    sk02.copy(descriptorDigest = "descriptor-replacement"),
                    runtimeA,
                    granted = true,
                ),
            )
            owner.awaitIdle()

            assertEquals("TARGET_CHANGED", owner.facts.value.failure?.code)
            assertEquals(PermissionState.DENIED, owner.facts.value.permission)
            assertEquals(0, effects.openCount)
        }
    }

    @Test
    fun openThatFinishesAfterSupersedeIsClosedWithoutPublishingActiveFacts() {
        val openStarted = CountDownLatch(1)
        val allowOpen = CountDownLatch(1)
        val effects = RecordingEffects(openStarted, allowOpen)
        UsbHybridSessionOwner(effects).use { owner ->
            val oldEpoch = owner.request(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            effects.awaitPermissionRequest()
            owner.onPermissionResult(
                UsbPermissionResult(oldEpoch, UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA, granted = true),
            )
            owner.awaitIdle()
            owner.requestOpen(oldEpoch, UsbStreamFormat.Pcm(96_000, 2, 32))
            assertTrue(openStarted.await(2, TimeUnit.SECONDS))

            owner.request(UsbExclusiveMode.SHARED_PCM, null, null)
            allowOpen.countDown()
            owner.awaitIdle()

            assertEquals(listOf(71L), effects.closedSessionIds)
            assertNull(owner.facts.value.sessionId)
            assertFalse(owner.facts.value.exclusive)
        }
    }

    @Test
    fun unrelatedDetachOnlyAdvancesDiscoveryRevision() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.request(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            effects.awaitPermissionRequest()
            owner.onPermissionResult(
                UsbPermissionResult(epoch, UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA, granted = true),
            )
            owner.awaitIdle()
            owner.requestOpen(epoch, UsbStreamFormat.Pcm(96_000, 2, 32))
            owner.awaitIdle()

            owner.onDetached(UsbRuntimeHandle(99, "/dev/bus/usb/001/099"))
            owner.awaitIdle()

            assertEquals(epoch, owner.currentEpoch())
            assertEquals(1L, owner.currentDiscoveryRevision().value)
            assertEquals(71L, owner.facts.value.sessionId)
        }
    }

    @Test
    fun failedReconfigureRetiresPreviousSessionAndClearsActiveFacts() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.request(UsbExclusiveMode.USB_DOP, sk02, runtimeA)
            effects.awaitPermissionRequest()
            owner.onPermissionResult(
                UsbPermissionResult(epoch, UsbExclusiveMode.USB_DOP, sk02, runtimeA, granted = true),
            )
            owner.awaitIdle()
            owner.requestOpen(epoch, UsbStreamFormat.Dsd(2_822_400, 2, native = false)).get()

            effects.nextOpenResult = UsbOpenResult(
                failure = UsbFailure("DOP_OPEN_FAILED", "DSD256 exceeds the verified DoP limit."),
            )
            val failed = owner.requestOpen(
                epoch,
                UsbStreamFormat.Dsd(11_289_600, 2, native = false),
            ).get()

            assertEquals(listOf(71L), effects.closedSessionIds)
            assertNull(failed.activeMode)
            assertNull(failed.sessionId)
            assertFalse(failed.claimed)
            assertFalse(failed.exclusive)
            assertFalse(failed.transportExact)
            assertFalse(failed.signalExact)
            assertNull(failed.streamFormat)
            assertEquals("DOP_OPEN_FAILED", failed.failure?.code)
        }
    }

    @Test
    fun technicalRetireKeepsEpochAndAuthorizedTargetForFreshDsdSession() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.armAuthorizedTarget(
                UsbExclusiveMode.USB_NATIVE_DSD_EXPERIMENTAL,
                sk02,
                runtimeA,
            )
            owner.awaitIdle()
            val first = owner.requestOpen(
                epoch,
                UsbStreamFormat.Dsd(2_822_400, 2, native = true),
            ).get()
            assertEquals(71L, first.sessionId)
            assertEquals(UsbActiveTransport.NATIVE_DSD, first.activeTransport)

            val retired = owner.retireActiveSessionRetainingEpoch(epoch).get()

            assertEquals(epoch, owner.currentEpoch())
            assertEquals(epoch.value, retired.requestEpoch)
            assertEquals(UsbExclusiveMode.USB_NATIVE_DSD_EXPERIMENTAL, retired.requestedMode)
            assertEquals(PermissionState.GRANTED, retired.permission)
            assertNull(retired.activeMode)
            assertNull(retired.activeTransport)
            assertNull(retired.sessionId)
            assertEquals(listOf(71L), effects.closedSessionIds)

            val reopened = owner.requestOpen(
                epoch,
                UsbStreamFormat.Dsd(2_822_400, 2, native = true),
            ).get()
            assertEquals(epoch, owner.currentEpoch())
            assertEquals(72L, reopened.sessionId)
            assertEquals(UsbExclusiveMode.USB_NATIVE_DSD_EXPERIMENTAL, reopened.activeMode)
            assertEquals(UsbActiveTransport.NATIVE_DSD, reopened.activeTransport)
            assertEquals(2, effects.openCount)
        }
    }

    @Test
    fun nativePolicyPublishesPcmAsActualTransportWhenCurrentStreamIsPcm() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.armAuthorizedTarget(
                UsbExclusiveMode.USB_NATIVE_DSD_EXPERIMENTAL,
                sk02,
                runtimeA,
            )
            owner.awaitIdle()

            val facts = owner.requestOpen(
                epoch,
                UsbStreamFormat.Pcm(44_100, 2, 16),
            ).get()

            assertEquals(UsbExclusiveMode.USB_NATIVE_DSD_EXPERIMENTAL, facts.requestedMode)
            assertEquals(UsbExclusiveMode.USB_NATIVE_DSD_EXPERIMENTAL, facts.activeMode)
            assertEquals(UsbActiveTransport.PCM, facts.activeTransport)
            assertTrue(facts.exclusive)
            assertTrue(facts.transportExact)
        }
    }

    @Test
    fun simultaneousRequestsPublishMonotonicEpochsToNativeAndFacts() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val first = AtomicReference<UsbRequestEpoch>()
            val second = AtomicReference<UsbRequestEpoch>()
            val start = CountDownLatch(1)
            val a = thread { start.await(); first.set(owner.request(UsbExclusiveMode.SHARED_PCM, null, null)) }
            val b = thread { start.await(); second.set(owner.request(UsbExclusiveMode.SHARED_PCM, null, null)) }
            start.countDown()
            a.join()
            b.join()
            owner.awaitIdle()

            assertEquals(listOf(1L, 2L), effects.publishedEpochs)
            assertEquals(2L, owner.facts.value.requestEpoch)
            assertEquals(setOf(1L, 2L), setOf(first.get().value, second.get().value))
        }
    }

    @Test
    fun staleTelemetrySampleCannotPublishAfterNewEpoch() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.request(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            effects.awaitPermissionRequest()
            owner.onPermissionResult(
                UsbPermissionResult(epoch, UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA, true),
            )
            owner.awaitIdle()
            owner.requestOpen(epoch, UsbStreamFormat.Pcm(48_000, 2, 16))
            owner.awaitIdle()

            val sampled = CountDownLatch(1)
            val releaseSample = CountDownLatch(1)
            owner.refreshTelemetry(object : UsbHybridRealtimePort {
                override fun writePcm(sessionId: UsbTransportSessionId, data: ByteArray) = UsbRealtimeResult.Success
                override fun finishPcm(sessionId: UsbTransportSessionId) = UsbRealtimeResult.Success
                override fun resetPcmForSeek(sessionId: UsbTransportSessionId) = Unit
                override fun telemetry(sessionId: UsbTransportSessionId): UsbRealtimeTelemetry {
                    sampled.countDown()
                    releaseSample.await(2, TimeUnit.SECONDS)
                    return UsbRealtimeTelemetry(1, 2, 3, 4)
                }
                override fun writeDsd(sessionId: UsbTransportSessionId, data: ByteArray) = UsbRealtimeResult.Failed("not-used")
                override fun prepareDsdSeek(sessionId: UsbTransportSessionId) = UsbRealtimeResult.Failed("not-used")
                override fun pauseDsd(sessionId: UsbTransportSessionId) = UsbRealtimeResult.Failed("not-used")
                override fun resumeDsd(sessionId: UsbTransportSessionId) = UsbRealtimeResult.Failed("not-used")
                override fun finishDsd(sessionId: UsbTransportSessionId) = UsbRealtimeResult.Failed("not-used")
            })
            assertTrue(sampled.await(2, TimeUnit.SECONDS))
            owner.request(UsbExclusiveMode.SHARED_PCM, null, null)
            releaseSample.countDown()
            owner.awaitIdle()

            assertNull(owner.facts.value.telemetry)
            assertEquals(UsbExclusiveMode.SHARED_PCM, owner.facts.value.requestedMode)
        }
    }

    private class RecordingEffects(
        private val openStarted: CountDownLatch? = null,
        private val allowOpen: CountDownLatch? = null,
    ) : UsbHybridControlEffects {
        private val permissionRequested = CountDownLatch(1)
        val publishedEpochs = mutableListOf<Long>()
        val closedSessionIds = mutableListOf<Long>()
        @Volatile var beforeClose: () -> Unit = {}
        @Volatile var openCount = 0
        @Volatile var permissionRequestCount = 0
        @Volatile var nextOpenResult: UsbOpenResult? = null

        override fun publishActiveEpoch(epoch: UsbRequestEpoch) {
            synchronized(publishedEpochs) { publishedEpochs += epoch.value }
        }

        override fun requestPermission(request: UsbPermissionRequest) {
            permissionRequestCount += 1
            permissionRequested.countDown()
        }

        override fun open(request: UsbOpenRequest): UsbOpenResult {
            openCount += 1
            openStarted?.countDown()
            allowOpen?.await(2, TimeUnit.SECONDS)
            return nextOpenResult?.also { nextOpenResult = null }
                ?: UsbOpenResult(
                    sessionId = UsbTransportSessionId(request.epoch, 70L + openCount),
                    claimed = true,
                    transportExact = true,
                    signalExact = true,
                    streamFormat = "test",
                )
        }

        override fun close(sessionId: UsbTransportSessionId) {
            closedSessionIds += sessionId.nativeId
            beforeClose()
        }


        fun awaitPermissionRequest() {
            assertTrue(permissionRequested.await(2, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `retarget authorized target keeps epoch`() {
        val effects = RecordingEffects()
        UsbHybridSessionOwner(effects).use { owner ->
            val epoch = owner.armAuthorizedTarget(UsbExclusiveMode.USB_EXACT_PCM, sk02, runtimeA)
            owner.awaitIdle()
            val retargeted = owner.retargetAuthorizedTarget(UsbExclusiveMode.USB_DOP, sk02, runtimeA)
            assertEquals(epoch, retargeted)
            assertEquals(epoch, owner.currentEpoch())
            assertEquals(UsbExclusiveMode.USB_DOP, owner.facts.value.requestedMode)
            assertEquals(PermissionState.GRANTED, owner.facts.value.permission)
        }
    }
}
