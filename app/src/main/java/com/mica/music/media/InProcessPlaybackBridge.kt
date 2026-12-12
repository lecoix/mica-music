package com.mica.music.media

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Composition-root seam allowing [MicaMediaService] to attach app-widget observers without
 * `com.mica.music.media` depending upward on `com.mica.music.widget`.
 */
fun interface PlaybackWidgetBridgeFactory {
    fun attach(context: Context, player: Player): AutoCloseable
}

/**
 * Implemented by [com.mica.music.MicaApp] so in-process UI/controller and MediaSession service
 * components resolve their shared [InProcessPlaybackBridge] through the composition root instead
 * of reaching into global mutable `object` singletons.
 */
interface InProcessPlaybackBridgeOwner {
    val inProcessPlaybackBridge: InProcessPlaybackBridge
    val playbackWidgetBridgeFactory: PlaybackWidgetBridgeFactory
}

/**
 * Explicit in-process coordination seam between `playback` (`PlayerController` / `PlaybackRuntime`)
 * and `media` (`MicaMediaService` coordinators).
 *
 * Production owns one process instance on `MicaApp`; isolated unit tests may instantiate fresh
 * bridges directly without cross-test static interference.
 */
class InProcessPlaybackBridge {
    internal val pendingNavigation = PendingPlaybackNavigationChannel()
    internal val orderRequests = PlaybackOrderRequestGate()
    val outputStatus = PlaybackOutputStatusChannel()

    internal companion object {
        val processDefault = InProcessPlaybackBridge()

        fun from(context: Context): InProcessPlaybackBridge =
            (context.applicationContext as? InProcessPlaybackBridgeOwner)?.inProcessPlaybackBridge
                ?: processDefault

        fun widgetFactoryFrom(context: Context): PlaybackWidgetBridgeFactory =
            (context.applicationContext as? InProcessPlaybackBridgeOwner)?.playbackWidgetBridgeFactory
                ?: PlaybackWidgetBridgeFactory { _, _ -> AutoCloseable {} }
    }
}

internal class PendingPlaybackNavigationChannel {
    @Volatile
    private var payload: PendingNavigationPayload? = null

    fun prepare(targetSongId: String, items: List<MediaItem>) {
        payload = PendingNavigationPayload(targetSongId, items)
    }

    fun clear() {
        payload = null
    }

    fun consumeNavigationOverride(): PendingPlaybackNavigation.NavigationOverride? {
        val current = payload ?: return null
        payload = null
        return current.toNavigationOverride()
    }
}

internal class PlaybackOrderRequestGate {
    private val requests = AtomicLong()

    fun invalidateRequests(): Long = requests.incrementAndGet()

    fun isCurrent(requestId: Long): Boolean = requestId == requests.get()
}

class PlaybackOutputStatusChannel {
    private val lock = Any()
    private val mutableStatus = MutableStateFlow(PlaybackOutputStatus())
    val status: StateFlow<PlaybackOutputStatus> = mutableStatus.asStateFlow()

    private var nextPublisherId: Long = 0L
    private var activePublisherId: Long? = null
    private var revision: Long = 0L

    internal fun openPublisher(): PlaybackOutputStatusPublisher = synchronized(lock) {
        val publisherId = ++nextPublisherId
        activePublisherId = publisherId
        publishLocked(
            availability = PlaybackOutputAvailability.INACTIVE,
            pendingPlayIntent = false,
            failureMessage = null,
        )
        PlaybackOutputStatusPublisher(this, publisherId)
    }

    internal fun publish(
        publisherId: Long,
        availability: PlaybackOutputAvailability,
        pendingPlayIntent: Boolean,
        failureMessage: String?,
    ) = synchronized(lock) {
        if (activePublisherId != publisherId) return@synchronized
        publishLocked(availability, pendingPlayIntent, failureMessage)
    }

    internal fun close(publisherId: Long) = synchronized(lock) {
        if (activePublisherId != publisherId) return@synchronized
        activePublisherId = null
        publishLocked(
            availability = PlaybackOutputAvailability.INACTIVE,
            pendingPlayIntent = false,
            failureMessage = null,
        )
    }

    private fun publishLocked(
        availability: PlaybackOutputAvailability,
        pendingPlayIntent: Boolean,
        failureMessage: String?,
    ) {
        revision += 1L
        mutableStatus.value = PlaybackOutputStatus(
            revision = revision,
            availability = availability,
            pendingPlayIntent = pendingPlayIntent,
            failureMessage = failureMessage,
        )
    }
}
