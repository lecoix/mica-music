package com.mica.music.media

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStackArchitectureStructureTest {
    @Test
    fun mediaSessionControllerPolicyLivesOutsideService() {
        val service = source("com/mica/music/media/MicaMediaService.kt")
        val callback = source("com/mica/music/media/MicaMediaSessionCallback.kt")

        assertTrue(service.contains("MicaMediaSessionCallback("))
        assertFalse(service.contains("object : MediaSession.Callback"))
        assertTrue(callback.contains("override fun onConnect("))
        assertTrue(callback.contains("override fun onCustomCommand("))
        assertTrue(callback.contains("override fun onSetMediaItems("))
    }

    @Test
    fun widgetColdStartCommandStateLivesOutsideService() {
        val service = source("com/mica/music/media/MicaMediaService.kt")
        val widget = source("com/mica/music/media/PlaybackWidgetCommandCoordinator.kt")

        assertTrue(service.contains("PlaybackWidgetCommandCoordinator("))
        assertFalse(service.contains("pendingWidgetAction"))
        assertFalse(service.contains("temporaryWidgetForegroundActive"))
        assertTrue(widget.contains("private var pendingAction: String?"))
        assertTrue(widget.contains("private var temporaryForegroundActive"))
    }

    @Test
    fun serviceHasSingleMutablePlaybackStackAuthority() {
        val service = source("com/mica/music/media/MicaMediaService.kt")

        assertTrue(service.contains("private val playbackStackLifecycle = PlaybackStackLifecycleOwner"))
        assertFalse(Regex("private\\s+var\\s+exoPlayer\\b").containsMatchIn(service))
        assertFalse(Regex("private\\s+var\\s+compositePlayer\\b").containsMatchIn(service))
        assertFalse(Regex("\\bexoPlayer\\s*=").containsMatchIn(service))
        assertFalse(Regex("\\bcompositePlayer\\s*=").containsMatchIn(service))
    }

    @Test
    fun usbCoordinatorConsumesPlaybackOwnedHandoffInsteadOfDefiningIt() {
        val lifecycle = source("com/mica/music/media/PlaybackStackLifecycleOwner.kt")
        val usb = source("com/mica/music/media/UsbOutputCoordinator.kt")
        val service = source("com/mica/music/media/MicaMediaService.kt")

        assertTrue(lifecycle.contains("data class PlaybackStackHandoff("))
        assertFalse(usb.contains("data class PlaybackStackHandoff("))
        assertTrue(usb.contains("fun captureHandoff(): PlaybackStackHandoff?"))
        assertTrue(service.contains("playbackStackLifecycle.captureHandoff()"))
    }

    @Test
    fun stackScopedAsyncCallbacksFenceRetiredStackIdentity() {
        val service = source("com/mica/music/media/MicaMediaService.kt")

        assertTrue(service.contains("if (!playbackStackLifecycle.isActive(stack)) return@post"))
        assertTrue(service.contains("if (playbackStackLifecycle.isActive(stack))"))
        assertTrue(service.contains("attachEqualizerSessionListener(stack)"))
    }

    @Test
    fun mediaSessionPlayerPublicationIsOwnedByLifecycleBoundary() {
        val service = source("com/mica/music/media/MicaMediaService.kt")
        val lifecycle = source("com/mica/music/media/PlaybackStackLifecycleOwner.kt")

        val setPlayer = Regex("\\.setPlayer\\(")
        assertEquals(1, setPlayer.findAll(service).count())
        val publicationCallback = service.substringAfter("PlaybackStackLifecycleOwner {", "")
            .substringBefore("private val exoPlayer")
        assertTrue("only the lifecycle callback may replace the session player", setPlayer.containsMatchIn(publicationCallback))
        val attach = lifecycle.indexOf("attachOwners(stack)")
        val publish = lifecycle.indexOf("publishPlayer(stack.compositePlayer)")
        assertTrue("lifecycle must attach all stack owners before MediaSession publication", attach >= 0)
        assertTrue("lifecycle must own the final player publication", publish > attach)
    }

    @Test
    fun playbackAndServiceCoordinatorsUseInjectedInProcessBridgeInsteadOfStaticSingletons() {
        val targets = listOf(
            "com/mica/music/playback/PlayerController.kt",
            "com/mica/music/playback/PlaybackRuntime.kt",
            "com/mica/music/media/MicaMediaService.kt",
            "com/mica/music/media/ServicePlaybackEngineCoordinator.kt",
            "com/mica/music/media/ServicePlaybackOrderOwner.kt",
            "com/mica/music/media/UsbOutputCoordinator.kt",
        )
        val forbiddenStaticCalls = Regex(
            """(PendingPlaybackNavigation\.(prepare|clear|consumeNavigationOverride))|""" +
                """(PlaybackOutputStatusMonitor\.(status|openPublisher))|""" +
                """(PlaybackShuffleSessionCommand\.(invalidateRequests|isCurrent))""",
        )
        val violations = targets.flatMap { path ->
            File(findMainSourceRoot(), path).readLines().asSequence()
                .filter(forbiddenStaticCalls::containsMatchIn)
                .map { line -> "$path: $line" }
        }

        assertTrue(
            "In-process playback/service coordination must flow through injected InProcessPlaybackBridge channels:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    private fun source(relativePath: String): String = File(findMainSourceRoot(), relativePath).readText()

    private fun findMainSourceRoot(): File {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        var current = File(userDir).absoluteFile
        repeat(8) {
            listOf(
                File(current, "app/src/main/java"),
                File(current, "src/main/java"),
            ).firstOrNull { File(it, "com/mica/music/media").isDirectory }?.let { return it }
            current = current.parentFile ?: return@repeat
        }
        error("Unable to locate app/src/main/java from ${System.getProperty("user.dir")}")
    }
}
