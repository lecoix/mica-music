package com.mica.music.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.mica.music.data.preferences.LyricsPreferences
import com.mica.music.externallyrics.ExternalLyricsOverlayControl
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Owns MediaSession controller policy and media-item resolution.
 *
 * The service remains the playback-stack lifecycle owner; this callback only translates controller
 * requests into already-defined application capabilities and host operations.
 */
internal class MicaMediaSessionCallback(
    private val context: Context,
    private val mainHandler: Handler,
    private val externalLyricsOverlayControl: ExternalLyricsOverlayControl,
    private val sessionScopeProvider: () -> CoroutineScope?,
    private val trustedMediaItemResolverProvider: () -> TrustedMediaItemResolver?,
    private val decorateResolvedSong: (com.mica.music.data.Song, MediaItem) -> MediaItem,
    private val applyAppShuffleRequest: (PlaybackShuffleRequest) -> Boolean,
    private val updateMediaButtonPreferences: () -> Unit,
    private val playbackOrderSnapshot: () -> Bundle = { Bundle.EMPTY },
) : MediaSession.Callback {

    private data class NotificationConnection(
        val controller: MediaSession.ControllerInfo,
        val sessionCommands: SessionCommands,
        val defaultPlayerCommands: Player.Commands,
        val publishedPlayerCommands: Player.Commands,
    )

    private var notificationConnection: NotificationConnection? = null

    private val ownPackageName: String
        get() = context.packageName

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        val identity = controllerIdentity(controller)
        val capabilities = ControllerCapabilityPolicy.evaluate(identity, ownPackageName)
        DiagnosticLog.event(
            "MediaSession",
            "controller-connect package=${identity.packageName} uid=${identity.uid} " +
                "trusted=${identity.isTrusted} version=${identity.controllerVersion} " +
                "class=${capabilities.controllerClass} " +
                "hints=${identity.connectionHintKeys.sorted().joinToString(",")}",
        )

        // Media3's default callback preserves its standard trusted/untrusted player command rules.
        // Mica-specific capabilities below remain explicit.
        val defaultResult = super.onConnect(session, controller)
        if (!controller.isTrusted && controller.packageName != ownPackageName) {
            registerArtwork(session, controller, defaultResult)
            return defaultResult
        }
        val availableSessionCommands = defaultResult.availableSessionCommands
            .buildUpon()
            .add(ExternalLyricsSessionCommands.toggleDesktopLyrics)
            .add(ExternalLyricsSessionCommands.toggleDesktopLock)
            .add(PlaybackShuffleSessionCommand.command)
            .build()
        val playerCommands = defaultResult.availablePlayerCommands
        val availablePlayerCommands = if (session.isMediaNotificationController(controller)) {
            ControllerCapabilityPolicy.mediaNotificationCommands(playerCommands, session.player.mediaItemCount)
                .also { published ->
                    notificationConnection = NotificationConnection(
                        controller, availableSessionCommands, playerCommands, published,
                    )
                }
        } else {
            playerCommands
        }
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailablePlayerCommands(availablePlayerCommands)
            .setAvailableSessionCommands(availableSessionCommands)
            .setMediaButtonPreferences(
                ExternalLyricsSessionCommands.mediaButtonPreferences(
                    context = context,
                    overlayAvailable = externalLyricsOverlayControl.canDrawOverlays(),
                ),
            )
            .build()
            .also { registerArtwork(session, controller, it) }
    }

    override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (notificationConnection?.controller == controller) notificationConnection = null
        artworkGrants.disconnect(controller)
        if (!artworkGrants.hasControllers) bindArtworkPlayer(null)
    }

    internal fun updateMediaNotificationQueue(session: MediaSession, queueSize: Int) {
        val connection = notificationConnection ?: return
        if (session.mediaNotificationControllerInfo != connection.controller) return
        val commands = ControllerCapabilityPolicy.mediaNotificationCommands(connection.defaultPlayerCommands, queueSize)
        if (commands == connection.publishedPlayerCommands) return
        notificationConnection = connection.copy(publishedPlayerCommands = commands)
        session.setAvailableCommands(connection.controller, connection.sessionCommands, commands)
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: androidx.media3.session.SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        val identity = controllerIdentity(controller)
        if (customCommand.customAction == PlaybackShuffleSessionCommand.ACTION &&
            args.getBoolean(PlaybackShuffleSessionCommand.KEY_QUERY)) {
            if (identity.packageName != ownPackageName) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, playbackOrderSnapshot()))
        }
        PlaybackShuffleSessionCommand.decode(customCommand, args)?.let { request ->
            if (identity.packageName != ownPackageName) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            val result = SettableFuture.create<SessionResult>()
            mainHandler.post {
                val applied = applyAppShuffleRequest(request)
                result.set(SessionResult(if (applied) SessionResult.RESULT_SUCCESS
                    else SessionError.ERROR_BAD_VALUE, if (applied) playbackOrderSnapshot() else Bundle.EMPTY))
            }
            return result
        }
        if (
            customCommand.customAction == ExternalLyricsSessionCommands.TOGGLE_DESKTOP_LYRICS_ACTION &&
            isMediaNotificationController(session, controller)
        ) {
            mainHandler.post {
                val currentMode = LyricsPreferences.externalLyricsMode(context)
                LyricsPreferences.setExternalLyricsMode(
                    context,
                    ExternalLyricsSessionCommands.nextModeAfterDesktopToggle(currentMode),
                )
                externalLyricsOverlayControl.sync()
                updateMediaButtonPreferences()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        if (
            customCommand.customAction == ExternalLyricsSessionCommands.TOGGLE_DESKTOP_LOCK_ACTION &&
            isMediaNotificationController(session, controller)
        ) {
            mainHandler.post {
                if (LyricsPreferences.externalLyricsMode(context) == com.mica.music.data.ExternalLyricsMode.DESKTOP) {
                    LyricsPreferences.setDesktopLyricsLocked(
                        context,
                        !LyricsPreferences.desktopLyricsLocked(context),
                    )
                    externalLyricsOverlayControl.refreshSettings()
                    updateMediaButtonPreferences()
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        if (
            !ControllerCapabilityPolicy.allowsIncomingCustomAction(
                identity = identity,
                ownPackageName = ownPackageName,
                action = customCommand.customAction,
            )
        ) {
            DiagnosticLog.event(
                "MediaSession",
                "custom-command-rejected package=${identity.packageName} action=${customCommand.customAction}",
            )
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
        return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> {
        val identity = controllerIdentity(controller)
        val capabilities = ControllerCapabilityPolicy.evaluate(identity, ownPackageName)
        if (!capabilities.resolveMediaItemsFromCatalog) {
            return Futures.immediateFuture(decorateOwnAppMediaItems(mediaItems))
        }
        return launchSessionFuture {
            val resolved = trustedMediaItemResolverProvider()
                ?.resolve(mediaItems)
                ?.mediaItems.orEmpty()
            resolved.toMutableList()
        }
    }

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val identity = controllerIdentity(controller)
        val capabilities = ControllerCapabilityPolicy.evaluate(identity, ownPackageName)
        if (!capabilities.resolveMediaItemsFromCatalog) {
            val decorated = decorateOwnAppMediaItems(mediaItems)
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    decorated,
                    startIndex.coerceIn(0, (decorated.size - 1).coerceAtLeast(0)),
                    startPositionMs,
                ),
            )
        }
        if (mediaItems.size == 1 && MediaItemRequestPolicy.isEmptyRequest(mediaItems.single())) {
            val current = mediaSession.player.currentMediaItem
            if (current != null) {
                DiagnosticLog.event(
                    "MediaSession",
                    "empty-set-request-preserved-current package=${controller.packageName}",
                )
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(
                        listOf(current),
                        0,
                        startPositionMs,
                    ),
                )
            }
        }
        return launchSessionFuture {
            val resolution = trustedMediaItemResolverProvider()?.resolve(mediaItems, startIndex)
                ?: TrustedMediaItemsResolution(emptyList(), null)
            MediaSession.MediaItemsWithStartPosition(
                resolution.mediaItems.toMutableList(),
                resolution.resolvedStartIndex ?: 0,
                startPositionMs,
            )
        }
    }

    private fun decorateOwnAppMediaItems(mediaItems: MutableList<MediaItem>): MutableList<MediaItem> =
        mediaItems.map { item ->
            SongMediaItemCodec.decode(item)?.let { song -> decorateResolvedSong(song, item) } ?: item
        }.toMutableList()

    private val artworkGrants = SessionArtworkGrants<MediaSession.ControllerInfo>(
        ownPackageName,
        grant = { name, uri -> changeArtworkPermission(name, uri, grant = true) },
        revoke = { name, uri -> changeArtworkPermission(name, uri, grant = false) },
    )
    private var artworkPlayer: Player? = null
    private var artworkListener: Player.Listener? = null

    private fun changeArtworkPermission(name: String, uri: Uri, grant: Boolean): Boolean = try {
        if (grant) context.grantUriPermission(name, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        else context.revokeUriPermission(name, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (error: RuntimeException) {
        DiagnosticLog.important(
            "MediaSession",
            "artwork-permission-failed grant=$grant package=$name error=${error.javaClass.simpleName}",
        )
        false
    }

    private fun registerArtwork(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        result: MediaSession.ConnectionResult,
    ) {
        if (!result.isAccepted || controller.packageName == ownPackageName) return
        val commands = result.availablePlayerCommands
        val timeline = commands.contains(Player.COMMAND_GET_TIMELINE)
        if (!timeline && !commands.contains(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)) return
        artworkGrants.connect(controller, controller.packageName, timeline)
        bindArtworkPlayer(session.player)
    }

    // Only the published player can authorize artwork. Resolver completion on an IO thread
    // never grants speculative access to items a controller might no longer be using.
    internal fun bindArtworkPlayer(player: Player?) {
        if (artworkPlayer === player) return
        artworkListener?.let { artworkPlayer?.removeListener(it) }
        artworkListener = null
        artworkPlayer = null
        if (player == null || !artworkGrants.hasControllers) {
            artworkGrants.publish(artworkGrants.beginWindow(), ArtworkWindow.Empty)
            return
        }
        artworkPlayer = player
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (artworkListener !== this || artworkPlayer !== player) return
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) refreshArtwork(player)
            }
        }
        artworkListener = listener
        player.addListener(listener)
        refreshArtwork(player)
    }

    private fun refreshArtwork(player: Player) {
        val request = artworkGrants.beginWindow()
        val next = artworkWindow(
            player.mediaItemCount, player.currentMediaItemIndex,
            player.previousMediaItemIndex, player.nextMediaItemIndex,
        ) { player.getMediaItemAt(it).mediaMetadata.artworkUri }
        artworkGrants.publish(request, next)
    }

    internal fun releaseArtwork() {
        bindArtworkPlayer(null)
        artworkGrants.release()
    }

    private fun isMediaNotificationController(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): Boolean {
        val notificationController = session.getMediaNotificationControllerInfo() ?: return false
        return notificationController.packageName == controller.packageName &&
            notificationController.uid == controller.uid
    }

    private fun controllerIdentity(controller: MediaSession.ControllerInfo): ControllerIdentity =
        ControllerIdentity(
            packageName = controller.packageName,
            uid = controller.uid,
            isTrusted = controller.isTrusted,
            controllerVersion = controller.controllerVersion,
            connectionHintKeys = controller.connectionHints.keySet(),
        )

    private fun <T> launchSessionFuture(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        val scope = sessionScopeProvider()
        if (scope == null) {
            future.setException(IllegalStateException("MediaSession scope is not active"))
            return future
        }
        scope.launch {
            runCatching { block() }
                .onSuccess(future::set)
                .onFailure(future::setException)
        }
        return future
    }
}
