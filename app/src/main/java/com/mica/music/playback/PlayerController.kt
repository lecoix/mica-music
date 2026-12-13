package com.mica.music.playback

import com.mica.music.data.playback.ServicePlaybackStateStore

import android.content.Context
import android.os.SystemClock
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mica.music.data.*
import com.mica.music.media.InProcessPlaybackBridge
import com.mica.music.media.PlaybackOutputStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

data class PlaybackSurfaceState(
    val currentSong: Song? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playbackError: String? = null,
    val playbackStatus: PlaybackStatus = PlaybackStatus(),
    val playbackQueueMode: PlaybackQueueMode = PlaybackQueueMode.OFF,
    val playbackTuning: PlaybackTuning = PlaybackTuning(),
    val currentIndex: Int = 0,
    val videoState: PlaybackVideoState = PlaybackVideoState(),
)

data class PlaybackProgressState(
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val pendingSeekMs: Int = -1,
    val positionRevision: Long = 0L,
)

data class PlaybackQueueState(
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = 0,
)

/**
 * UI-facing playback facade.
 *
 * PlaybackRuntime owns MediaController lifecycle, Player.Listener semantics and playback
 * application state. This class only projects runtime snapshots into Compose state and preserves
 * the existing user-intent API used by the UI.
 *
 * Queue list mutations ([setQueue], [appendSongs], [removeSongById], etc.) must run on the main
 * thread. Prefer those owner RMW APIs over snapshotting the queue across suspend points.
 */
class PlayerController internal constructor(
    context: Context,
    mediaControllerConnector: MediaControllerConnector,
    sessionStorage: PlaybackSessionStorage,
    songResolver: PlaybackSongResolver,
    inProcessBridge: InProcessPlaybackBridge = InProcessPlaybackBridge.from(context),
    outputStatusFlow: StateFlow<PlaybackOutputStatus> = inProcessBridge.outputStatus.status,
    dispatcher: CoroutineDispatcher,
    queueMirrorDispatcher: CoroutineDispatcher = Dispatchers.Default,
    restoreDispatcher: CoroutineDispatcher = Dispatchers.IO,
    monotonicNowMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    constructor(
        context: Context,
        songResolver: PlaybackSongResolver,
        inProcessBridge: InProcessPlaybackBridge = InProcessPlaybackBridge.from(context),
    ) : this(
        context = context,
        mediaControllerConnector = AndroidMediaControllerConnector(context.applicationContext),
        sessionStorage = PreferencesPlaybackSessionStorage(context.applicationContext),
        songResolver = songResolver,
        inProcessBridge = inProcessBridge,
        dispatcher = Dispatchers.Main.immediate,
    )

    constructor(context: Context) : this(
        context = context,
        songResolver = ProcessPlaybackSongResolver(TransientPlaybackCatalog()),
    )

    internal companion object {
        const val PENDING_SEEK_CONVERGE_TOLERANCE_MS = PlaybackTimelineCoordinator.PENDING_SEEK_CONVERGE_TOLERANCE_MS
        const val PENDING_SEEK_MAX_AGE_MS = PlaybackTimelineCoordinator.PENDING_SEEK_MAX_AGE_MS
        const val PENDING_SEEK_DRIFT_BAILOUT_MIN_AGE_MS = PlaybackTimelineCoordinator.PENDING_SEEK_DRIFT_BAILOUT_MIN_AGE_MS
        const val PENDING_SEEK_AHEAD_DRIFT_MS = PlaybackTimelineCoordinator.PENDING_SEEK_AHEAD_DRIFT_MS
        const val QUEUE_MIRROR_DEBOUNCE_MS = PlaybackRuntime.QUEUE_MIRROR_DEBOUNCE_MS
    }

    /** 寮€濮嬫挱鏀炬煇鏇叉椂鍥炶皟锛堢敤浜庣粺璁℃挱鏀炬鏁帮級銆?*/
    var onSongPlayStarted: ((songId: String) -> Unit)? = null

    var onSongListenSecondsAdded: ((songId: String, seconds: Long) -> Unit)? = null

    private val _trackTransitionEvents = MutableSharedFlow<PlaybackTrackTransition>(extraBufferCapacity = 4)
    internal val trackTransitionEvents: SharedFlow<PlaybackTrackTransition> = _trackTransitionEvents.asSharedFlow()

    var userMessage by mutableStateOf<UserMessage?>(null)
        private set

    var playbackSurfaceState by mutableStateOf(PlaybackSurfaceState())
        private set

    var playbackProgressState by mutableStateOf(PlaybackProgressState())
        private set

    var playbackQueueState by mutableStateOf(PlaybackQueueState())
        private set

    private val runtime = PlaybackRuntime(
        context = context,
        mediaControllerConnector = mediaControllerConnector,
        sessionStorage = sessionStorage,
        songResolver = songResolver,
        inProcessBridge = inProcessBridge,
        outputStatusFlow = outputStatusFlow,
        dispatcher = dispatcher,
        queueMirrorDispatcher = queueMirrorDispatcher,
        restoreDispatcher = restoreDispatcher,
        monotonicNowMs = monotonicNowMs,
        stateSink = ::applyRuntimeSnapshot,
        playStartedSink = { songId -> onSongPlayStarted?.invoke(songId) },
        listenSecondsSink = { songId, seconds -> onSongListenSecondsAdded?.invoke(songId, seconds) },
        trackTransitionSink = { event -> _trackTransitionEvents.tryEmit(event) },
    )

    private fun applyRuntimeSnapshot(snapshot: PlaybackRuntimeSnapshot) {
        playbackSurfaceState = PlaybackSurfaceState(
            currentSong = snapshot.currentSong,
            isPlaying = snapshot.isPlaying,
            isBuffering = snapshot.isBuffering,
            playbackError = snapshot.playbackError,
            playbackStatus = snapshot.playbackStatus,
            playbackQueueMode = snapshot.playbackQueueMode,
            playbackTuning = snapshot.playbackTuning,
            currentIndex = snapshot.currentIndex,
            videoState = snapshot.videoState,
        )
        playbackProgressState = PlaybackProgressState(
            positionMs = snapshot.positionMs,
            durationMs = snapshot.durationMs,
            pendingSeekMs = snapshot.pendingSeekMs,
            positionRevision = snapshot.positionRevision,
        )
        val nextQueueState = PlaybackQueueState(
            queue = snapshot.queue,
            currentIndex = snapshot.currentIndex,
        )
        if (nextQueueState != playbackQueueState) playbackQueueState = nextQueueState
        userMessage = snapshot.userMessage
    }

    fun peekTrackSkipDirection(): TrackSkipDirection? = runtime.peekTrackSkipDirection()

    fun consumeTrackSkipDirection(): TrackSkipDirection? = runtime.consumeTrackSkipDirection()

    fun setSeekUiActive(active: Boolean) = runtime.setSeekUiActive(active)

    @Deprecated("Use setSeekUiActive", ReplaceWith("setSeekUiActive(active)"))
    internal fun setAlacSeekUiActive(active: Boolean) = setSeekUiActive(active)

    internal fun uiPositionMs(): Int = runtime.uiPositionMs()

    internal fun uiDurationMs(): Int = runtime.uiDurationMs()

    internal fun persistPlaybackSessionNow() = runtime.persistPlaybackSessionNow()

    @Deprecated("Use bootstrapQueue(ServicePlaybackStateStore) instead")
    internal fun restoreSession(session: PlaybackSession) = runtime.restoreSession(session)

    @Deprecated("Use bootstrapQueue instead")
    internal fun reconcileRestoredSessionIndex() = runtime.reconcileRestoredSessionIndex()

    internal val isConnected: Boolean
        get() = runtime.isConnected

    fun connectIfNeeded() = runtime.connectIfNeeded()

    fun retryConnect() = runtime.retryConnect()

    suspend fun bootstrapQueue(resolveSong: (String) -> Song?): Boolean = runtime.bootstrapQueue(resolveSong)

    fun syncPlaybackState() = runtime.syncPlaybackState()

    fun setQueue(newQueue: List<Song>) = runtime.setQueue(newQueue)

    fun appendSongs(songs: List<Song>) = runtime.appendSongs(songs)

    fun playQueueSong(newQueue: List<Song>, songId: String) = runtime.playQueueSong(newQueue, songId)

    internal fun refreshRemoteQueueMetadata(changes: Map<String, Song>) = runtime.refreshRemoteQueueMetadata(changes)

    fun refreshQueueMetadata(latestSongs: List<Song>) = runtime.refreshQueueMetadata(latestSongs)

    fun syncPosition() = runtime.syncPosition()

    fun pauseIfPlaying() = runtime.pauseIfPlaying()

    fun setPlaybackVolume(volume: Float) = runtime.setPlaybackVolume(volume)

    val playbackVolume: Float
        get() = runtime.playbackVolume

    fun setPlaybackSpeed(speed: Float) = runtime.setPlaybackSpeed(speed)

    fun setPlaybackPitchSemitones(semitones: Float) = runtime.setPlaybackPitchSemitones(semitones)

    fun resetPlaybackTuning() = runtime.resetPlaybackTuning()

    fun togglePlay() = runtime.togglePlay()

    fun playSongById(songId: String) = runtime.playSongById(songId)

    fun playSingleSong(song: Song) = runtime.playSingleSong(song)

    fun insertPlayNext(song: Song) = runtime.insertPlayNext(song)

    fun moveInQueue(fromIndex: Int, toIndex: Int) = runtime.moveInQueue(fromIndex, toIndex)

    fun removeFromQueue(index: Int) = runtime.removeFromQueue(index)

    fun removeSongById(songId: String): Boolean = runtime.removeSongById(songId)

    fun playSong(index: Int) = runtime.playSong(index)

    fun cyclePlaybackQueueMode() = runtime.cyclePlaybackQueueMode()

    fun manualNextTarget(): Int? = runtime.manualNextTarget()

    fun manualPreviousTarget(): Int? = runtime.manualPreviousTarget()

    fun next() = runtime.next()

    fun previous() = runtime.previous()

    fun seek(seconds: Int) = runtime.seekToMs(seconds * 1000)

    fun seekToMs(targetMs: Int) = runtime.seekToMs(targetMs)

    fun clearUserMessage() = runtime.clearUserMessage()

    fun clearPlaybackError() = runtime.clearPlaybackError()

    fun attachMusicVideoOutput(textureView: TextureView): Long? =
        runtime.attachMusicVideoOutput(textureView)

    fun detachMusicVideoOutput(textureView: TextureView, leaseId: Long) =
        runtime.detachMusicVideoOutput(textureView, leaseId)

    fun release() = runtime.release()
}
