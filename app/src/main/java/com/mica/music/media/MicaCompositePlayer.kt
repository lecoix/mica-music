package com.mica.music.media

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.mica.music.util.DiagnosticLog

data class PlaybackQueueSnapshot(
    val items: List<MediaItem>,
    val currentIndex: Int,
    val revision: Long,
) {
    val currentItem: MediaItem?
        get() = items.getOrNull(currentIndex)
}

/**
 * Thin [ForwardingPlayer] over Exo: queue snapshot for the service coordinator and
 * command routing for play/seek/navigation.
 */
@UnstableApi
class MicaCompositePlayer(
    private val exoPlayer: ExoPlayer,
    private val beforePlaybackStart: () -> Unit = {},
) : ForwardingPlayer(exoPlayer) {

    private var requestedVolume = 1f
    private var replayGainVolume = 1f
    @Volatile private var retiredForReplacement = false

    internal fun retireForReplacement() {
        if (retiredForReplacement) return
        retiredForReplacement = true
        DiagnosticLog.event(
            "PlaybackStack",
            "composite-retired player=${System.identityHashCode(this)}",
        )
    }

    internal fun isRetiredForReplacement(): Boolean = retiredForReplacement

    private fun rejectRetiredCommand(command: String): Boolean {
        if (!retiredForReplacement) return false
        DiagnosticLog.important(
            "PlaybackStack",
            "retired-command-dropped player=${System.identityHashCode(this)} command=$command",
        )
        return true
    }

    override fun setVolume(volume: Float) {
        if (rejectRetiredCommand("setVolume")) return
        requestedVolume = volume.coerceIn(0f, 1f)
        exoPlayer.volume = requestedVolume * replayGainVolume
    }

    override fun getVolume(): Float = requestedVolume

    fun setReplayGainVolume(volume: Float) {
        if (rejectRetiredCommand("setReplayGainVolume")) return
        replayGainVolume = volume.coerceIn(0f, 1f)
        exoPlayer.volume = requestedVolume * replayGainVolume
    }

    internal var playbackCoordinator: ServicePlaybackEngineCoordinator? = null
    internal var onUserPlayIntentChanged: ((Boolean) -> Unit)? = null
    internal var shouldDeferUserPlayIntent: (() -> Boolean)? = null
    internal var onBeforeQueueMutated: ((clearingToEmpty: Boolean) -> Unit)? = null
    internal var onQueueMutated: (() -> Unit)? = null

    private var queueRevision: Long = 0L

    private fun notifyBeforeQueueMutation(clearingToEmpty: Boolean = false) {
        onBeforeQueueMutated?.invoke(clearingToEmpty)
    }

    private fun recordQueueMutation() {
        queueRevision++
        onQueueMutated?.invoke()
    }

    override fun setMediaItem(mediaItem: MediaItem) {
        if (rejectRetiredCommand("setMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.setMediaItem(mediaItem)
        recordQueueMutation()
    }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
        if (rejectRetiredCommand("setMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.setMediaItem(mediaItem, startPositionMs)
        recordQueueMutation()
    }

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
        if (rejectRetiredCommand("setMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.setMediaItem(mediaItem, resetPosition)
        recordQueueMutation()
    }

    override fun setMediaItems(mediaItems: List<MediaItem>) {
        if (rejectRetiredCommand("setMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = mediaItems.isEmpty())
        super.setMediaItems(mediaItems)
        recordQueueMutation()
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
        if (rejectRetiredCommand("setMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = mediaItems.isEmpty())
        super.setMediaItems(mediaItems, resetPosition)
        recordQueueMutation()
    }

    override fun setMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        if (rejectRetiredCommand("setMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = mediaItems.isEmpty())
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
        recordQueueMutation()
    }

    override fun addMediaItem(mediaItem: MediaItem) {
        if (rejectRetiredCommand("addMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.addMediaItem(mediaItem)
        recordQueueMutation()
    }

    override fun addMediaItem(index: Int, mediaItem: MediaItem) {
        if (rejectRetiredCommand("addMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.addMediaItem(index, mediaItem)
        recordQueueMutation()
    }

    override fun addMediaItems(mediaItems: List<MediaItem>) {
        if (rejectRetiredCommand("addMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.addMediaItems(mediaItems)
        recordQueueMutation()
    }

    override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
        if (rejectRetiredCommand("addMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.addMediaItems(index, mediaItems)
        recordQueueMutation()
    }

    override fun moveMediaItem(currentIndex: Int, newIndex: Int) {
        if (rejectRetiredCommand("moveMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.moveMediaItem(currentIndex, newIndex)
        recordQueueMutation()
    }

    override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {
        if (rejectRetiredCommand("moveMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.moveMediaItems(fromIndex, toIndex, newIndex)
        recordQueueMutation()
    }

    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) {
        if (rejectRetiredCommand("replaceMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.replaceMediaItem(index, mediaItem)
        recordQueueMutation()
    }

    override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>) {
        if (rejectRetiredCommand("replaceMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = false)
        super.replaceMediaItems(fromIndex, toIndex, mediaItems)
        recordQueueMutation()
    }

    override fun removeMediaItem(index: Int) {
        if (rejectRetiredCommand("removeMediaItem")) return
        notifyBeforeQueueMutation(clearingToEmpty = mediaItemCount <= 1)
        super.removeMediaItem(index)
        recordQueueMutation()
    }

    override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
        if (rejectRetiredCommand("removeMediaItems")) return
        val removed = (toIndex - fromIndex).coerceAtLeast(0)
        notifyBeforeQueueMutation(clearingToEmpty = mediaItemCount - removed <= 0)
        super.removeMediaItems(fromIndex, toIndex)
        recordQueueMutation()
    }

    override fun clearMediaItems() {
        if (rejectRetiredCommand("clearMediaItems")) return
        notifyBeforeQueueMutation(clearingToEmpty = true)
        super.clearMediaItems()
        recordQueueMutation()
    }

    fun startExoPlayback(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long = 0L,
        playWhenReady: Boolean = true,
    ) {
        if (rejectRetiredCommand("startExoPlayback")) return
        val safeIndex = startIndex.coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0))
        val targetId = mediaItems.getOrNull(safeIndex)?.mediaId
        val switchingItem = targetId != null && targetId != currentMediaItem?.mediaId
        if (switchingItem && exoPlayer.playbackState != Player.STATE_IDLE) {
            exoPlayer.stop()
        }
        beforePlaybackStart()
        notifyBeforeQueueMutation(clearingToEmpty = mediaItems.isEmpty())
        exoPlayer.setMediaItems(mediaItems, safeIndex, startPositionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = playWhenReady
        recordQueueMutation()
    }

    /** Switches within the existing Exo playlist without rebuilding its timeline. */
    fun startExistingItem(
        index: Int,
        positionMs: Long = 0L,
        playWhenReady: Boolean = true,
    ) {
        if (rejectRetiredCommand("startExistingItem")) return
        if (exoPlayer.mediaItemCount == 0) return
        val safeIndex = index.coerceIn(0, exoPlayer.mediaItemCount - 1)
        if (!playWhenReady) exoPlayer.playWhenReady = false
        beforePlaybackStart()
        exoPlayer.seekTo(safeIndex, positionMs.coerceAtLeast(0L))
        if (exoPlayer.playbackState == Player.STATE_IDLE) exoPlayer.prepare()
        exoPlayer.playWhenReady = playWhenReady
    }

    /** Selects an unsupported item already present in Exo without rebuilding the playlist. */
    fun selectExistingWithoutPlayback(index: Int, positionMs: Long = 0L) {
        if (rejectRetiredCommand("selectExistingWithoutPlayback")) return
        if (exoPlayer.mediaItemCount == 0) return
        val safeIndex = index.coerceIn(0, exoPlayer.mediaItemCount - 1)
        exoPlayer.pause()
        if (exoPlayer.playbackState != Player.STATE_IDLE) exoPlayer.stop()
        exoPlayer.seekTo(safeIndex, positionMs.coerceAtLeast(0L))
        exoPlayer.playWhenReady = false
    }

    /** Selects an unsupported item as the current item without preparing or playing it. */
    fun selectWithoutPlayback(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long = 0L,
    ) {
        if (rejectRetiredCommand("selectWithoutPlayback")) return
        if (mediaItems.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, mediaItems.lastIndex)
        exoPlayer.pause()
        if (exoPlayer.playbackState != Player.STATE_IDLE) exoPlayer.stop()
        exoPlayer.setMediaItems(mediaItems, safeIndex, startPositionMs.coerceAtLeast(0L))
        exoPlayer.playWhenReady = false
        recordQueueMutation()
    }

    /** Stops, seeks, and re-prepares playback to flush processor state (does not rebuild the sink). */
    fun flushPlaybackPipeline(positionMs: Long, resumePlayback: Boolean) {
        if (rejectRetiredCommand("flushPlaybackPipeline")) return
        exoPlayer.playWhenReady = false
        exoPlayer.stop()
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = resumePlayback
    }

    fun playbackQueueSnapshot(): PlaybackQueueSnapshot {
        val items = List(exoPlayer.mediaItemCount, exoPlayer::getMediaItemAt)
        val index = if (items.isEmpty()) {
            0
        } else {
            currentMediaItemIndex.coerceIn(0, items.lastIndex)
        }
        return PlaybackQueueSnapshot(items, index, queueRevision)
    }

    fun setPlaylistIndex(index: Int) {
        if (rejectRetiredCommand("setPlaylistIndex")) return
        if (mediaItemCount == 0) return
        val safe = index.coerceIn(0, mediaItemCount - 1)
        if (safe == currentMediaItemIndex) return
        exoPlayer.seekTo(safe, currentPosition)
    }

    fun playExoDirect() {
        if (rejectRetiredCommand("playExoDirect")) return
        if (exoPlayer.playbackState == Player.STATE_IDLE) exoPlayer.prepare()
        exoPlayer.play()
    }

    fun pauseExoDirect() {
        if (rejectRetiredCommand("pauseExoDirect")) return
        exoPlayer.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (rejectRetiredCommand("setPlayWhenReady")) return
        onUserPlayIntentChanged?.invoke(playWhenReady)
        if (shouldDeferUserPlayIntent?.invoke() == true) return
        if (playWhenReady) {
            playbackCoordinator?.playCurrent() ?: super.setPlayWhenReady(true)
        } else {
            super.setPlayWhenReady(false)
        }
    }

    override fun play() {
        if (rejectRetiredCommand("play")) return
        onUserPlayIntentChanged?.invoke(true)
        if (shouldDeferUserPlayIntent?.invoke() == true) return
        playbackCoordinator?.playCurrent() ?: super.play()
    }

    override fun pause() {
        if (rejectRetiredCommand("pause")) return
        onUserPlayIntentChanged?.invoke(false)
        if (shouldDeferUserPlayIntent?.invoke() == true) return
        super.pause()
    }

    override fun prepare() {
        if (rejectRetiredCommand("prepare")) return
        super.prepare()
    }

    override fun stop() {
        if (rejectRetiredCommand("stop")) return
        super.stop()
    }

    override fun setRepeatMode(repeatMode: Int) {
        if (rejectRetiredCommand("setRepeatMode")) return
        super.setRepeatMode(repeatMode)
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (rejectRetiredCommand("setShuffleModeEnabled")) return
        super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        if (rejectRetiredCommand("setPlaybackParameters")) return
        super.setPlaybackParameters(playbackParameters)
    }

    override fun seekTo(positionMs: Long) {
        if (rejectRetiredCommand("seekToPosition")) return
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (rejectRetiredCommand("seekToMediaItem")) return
        playbackCoordinator?.onSelectMediaItem(mediaItemIndex, positionMs)
            ?: super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToNextMediaItem() {
        if (rejectRetiredCommand("seekToNextMediaItem")) return
        playbackCoordinator?.onSkipToNext() ?: super.seekToNextMediaItem()
    }

    override fun seekToPreviousMediaItem() {
        if (rejectRetiredCommand("seekToPreviousMediaItem")) return
        playbackCoordinator?.onSkipToPrevious() ?: super.seekToPreviousMediaItem()
    }

    override fun seekToPrevious() {
        if (rejectRetiredCommand("seekToPrevious")) return
        playbackCoordinator?.onSkipToPrevious() ?: super.seekToPrevious()
    }

    override fun seekToNext() {
        if (rejectRetiredCommand("seekToNext")) return
        playbackCoordinator?.onSkipToNext() ?: super.seekToNext()
    }
}
