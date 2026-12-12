package com.mica.music.media

import kotlinx.coroutines.flow.StateFlow

enum class PlaybackOutputAvailability {
    INACTIVE,
    STABLE,
    SWITCHING,
    WAITING_FOR_PERMISSION,
    WAITING_FOR_DEVICE,
    RECONNECT_REQUIRED,
    FAILED,
}

data class PlaybackOutputStatus(
    val revision: Long = 0L,
    val availability: PlaybackOutputAvailability = PlaybackOutputAvailability.INACTIVE,
    val pendingPlayIntent: Boolean = false,
    val failureMessage: String? = null,
)

/**
 * Process-local, read-only projection of output switching state.
 *
 * Production components inject [InProcessPlaybackBridge.outputStatus] via `MicaApp`; this object
 * delegates to [InProcessPlaybackBridge.processDefault] for standalone callers and contract tests.
 */
object PlaybackOutputStatusMonitor {
    val status: StateFlow<PlaybackOutputStatus>
        get() = InProcessPlaybackBridge.processDefault.outputStatus.status

    internal fun openPublisher(): PlaybackOutputStatusPublisher =
        InProcessPlaybackBridge.processDefault.outputStatus.openPublisher()
}

internal class PlaybackOutputStatusPublisher(
    private val channel: PlaybackOutputStatusChannel,
    private val publisherId: Long,
) : AutoCloseable {
    fun publish(
        availability: PlaybackOutputAvailability,
        pendingPlayIntent: Boolean,
        failureMessage: String? = null,
    ) {
        channel.publish(
            publisherId = publisherId,
            availability = availability,
            pendingPlayIntent = pendingPlayIntent,
            failureMessage = failureMessage,
        )
    }

    override fun close() {
        channel.close(publisherId)
    }
}
