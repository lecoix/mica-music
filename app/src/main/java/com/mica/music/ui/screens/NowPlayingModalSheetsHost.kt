package com.mica.music.ui.screens

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.DsdSupport
import com.mica.music.data.LyricsUiSettings
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.data.SongLyricsOffsetStore
import com.mica.music.playback.PlaybackQueueState
import com.mica.music.playback.PlaybackSurfaceState
import com.mica.music.playback.SleepTimerController
import com.mica.music.ui.components.AddToPlaylistSheet
import com.mica.music.ui.components.LyricsOffsetSheet
import com.mica.music.ui.components.MicaConfirmDialog
import com.mica.music.ui.components.MicaSnackbarKind
import com.mica.music.ui.components.PlaybackQueueSheet
import com.mica.music.ui.components.PlaybackTuningSheet
import com.mica.music.ui.components.SleepTimerSheet
import com.mica.music.ui.components.SongActionMenuSheet
import com.mica.music.ui.components.SongMenuAction
import com.mica.music.ui.components.formatPlaybackTuningMenuLabel
import com.mica.music.ui.components.showMicaSnackbar
import com.mica.music.ui.components.snackbarKind
import com.mica.music.ui.theme.PlayerContentColors
import com.mica.music.util.MetadataSentinels
import com.mica.music.actions.deleteSongEverywhere
import com.mica.music.actions.openSongInTagEditor
import com.mica.music.actions.shareSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Stable
internal class NowPlayingModalState {
    var actionMenuSong by mutableStateOf<Song?>(null)
    var addToPlaylistSong by mutableStateOf<Song?>(null)
    var pendingDeleteSong by mutableStateOf<Song?>(null)
    var sleepTimerSheetOpen by mutableStateOf(false)
    var playbackTuningSheetOpen by mutableStateOf(false)
    var lyricsOffsetSheetOpen by mutableStateOf(false)

    val hasOpenModal: Boolean
        get() = actionMenuSong != null ||
            addToPlaylistSong != null ||
            sleepTimerSheetOpen ||
            playbackTuningSheetOpen ||
            lyricsOffsetSheetOpen

    fun openActionMenu(target: Song) {
        actionMenuSong = target
    }

    fun dismissAllForOrientationChange() {
        actionMenuSong = null
        addToPlaylistSong = null
        pendingDeleteSong = null
        sleepTimerSheetOpen = false
        playbackTuningSheetOpen = false
        lyricsOffsetSheetOpen = false
    }
}

@Composable
internal fun rememberNowPlayingModalState(): NowPlayingModalState =
    remember { NowPlayingModalState() }

/**
 * Isolates all modal sheets, action menus, and 1 Hz [SleepTimerController.displayTick] reads
 * into a dedicated Compose restart scope so active sleep timers or sheet interactions never
 * recompose the main Now Playing cover/lyrics layout tree.
 */
@Composable
internal fun NowPlayingModalSheetsHost(
    song: Song,
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    surfaceState: PlaybackSurfaceState,
    queueState: PlaybackQueueState,
    queueSheetOpen: Boolean,
    onDismissQueueSheet: () -> Unit,
    queueListState: LazyListState,
    sleepTimer: SleepTimerController,
    actions: NowPlayingActions,
    lyricsSettings: LyricsUiSettings,
    lyricsOffsetStore: SongLyricsOffsetStore,
    songLyricsOffsetMs: Int,
    playerUiColors: PlayerContentColors,
    isLandscapeWindow: Boolean,
    modalState: NowPlayingModalState,
    snackbarHostState: SnackbarHostState,
    onOpenSongDetail: (String) -> Unit,
    onBrowseArtist: (String) -> Unit,
    onBrowseAlbum: (AlbumBrowseKey) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playbackTuningAvailable = !DsdSupport.isDsdSong(song)

    LaunchedEffect(playbackTuningAvailable) {
        if (!playbackTuningAvailable) {
            modalState.playbackTuningSheetOpen = false
        }
    }

    if (queueSheetOpen && isLandscapeWindow) {
        key(isLandscapeWindow) {
            PlaybackQueueSheet(
                queue = queueState.queue,
                currentIndex = queueState.currentIndex,
                isPlaying = surfaceState.isPlaying,
                contentColors = playerUiColors,
                onDismiss = onDismissQueueSheet,
                onPlayAt = actions.playQueueIndex,
                onMove = actions.moveQueueItem,
                onRemove = actions.removeQueueItem,
                landscape = true,
                listState = queueListState,
            )
        }
    }

    modalState.actionMenuSong?.let { menuSong ->
        val sleepTimerActive = sleepTimer.isActive
        val sleepTimerMenuLabel = if (sleepTimerActive) {
            sleepTimer.displayTick
            sleepTimer.menuLabel(context)
        } else {
            context.getString(com.mica.music.R.string.sleep_timer_menu_title)
        }
        SongActionMenuSheet(
            song = menuSong,
            onDismiss = { modalState.actionMenuSong = null },
            onAction = { menuAction ->
                handleNowPlayingSongMenuAction(
                    action = menuAction,
                    target = menuSong,
                    context = context,
                    scope = scope,
                    library = library,
                    actions = actions,
                    modalState = modalState,
                    snackbarHostState = snackbarHostState,
                    onOpenSongDetail = onOpenSongDetail,
                )
            },
            onArtistClick = { artistName ->
                modalState.actionMenuSong = null
                onBrowseArtist(artistName)
            },
            onAlbumClick = { albumTitle ->
                modalState.actionMenuSong = null
                onBrowseAlbum(albumTitle)
            },
            showSleepTimer = true,
            sleepTimerLabel = sleepTimerMenuLabel,
            onSleepTimerClick = {
                modalState.actionMenuSong = null
                modalState.sleepTimerSheetOpen = true
            },
            showPlaybackTuning = playbackTuningAvailable,
            showLyricsOffset = true,
            playbackTuningLabel = formatPlaybackTuningMenuLabel(context, surfaceState.playbackTuning),
            onPlaybackTuningClick = {
                modalState.actionMenuSong = null
                modalState.playbackTuningSheetOpen = true
            },
            showLibraryActions = !menuSong.isTransient,
            showFileActions = !menuSong.isRemote && !menuSong.isTransient,
            landscape = isLandscapeWindow,
        )
    }

    if (modalState.sleepTimerSheetOpen) {
        val sleepTimerActive = sleepTimer.isActive
        val sleepTimerRemainingLabel = if (sleepTimerActive) {
            sleepTimer.displayTick
            sleepTimer.formatRemaining()
        } else {
            null
        }
        val sleepTimerWaitingForTrackEnd = sleepTimer.isWaitingForTrackEnd
        val sleepTimerExtendToTrackEnd =
            sleepTimer.state?.extendToTrackEnd ?: sleepTimer.lastExtendToTrackEnd
        SleepTimerSheet(
            isActive = sleepTimerActive,
            activeRemainingLabel = sleepTimerRemainingLabel,
            waitingForTrackEnd = sleepTimerWaitingForTrackEnd,
            initialMinutes = sleepTimer.lastDurationMinutes,
            initialExtendToTrackEnd = sleepTimerExtendToTrackEnd,
            onDismiss = { modalState.sleepTimerSheetOpen = false },
            onSelectMinutes = { minutes, extendToTrackEnd ->
                sleepTimer.start(minutes, extendToTrackEnd)
                modalState.sleepTimerSheetOpen = false
                scope.launch {
                    val label = SleepTimerController.presetLabel(context, minutes)
                    val message = if (extendToTrackEnd) {
                        context.getString(R.string.sleep_timer_set_extend_toast, label)
                    } else {
                        context.getString(R.string.sleep_timer_set_toast, label)
                    }
                    snackbarHostState.showMicaSnackbar(message, MicaSnackbarKind.SleepActive)
                }
            },
            onCancel = {
                sleepTimer.cancel()
                scope.launch {
                    snackbarHostState.showMicaSnackbar("", MicaSnackbarKind.SleepOff)
                }
            },
            landscape = isLandscapeWindow,
        )
    }

    if (modalState.playbackTuningSheetOpen) {
        PlaybackTuningSheet(
            tuning = surfaceState.playbackTuning,
            onDismiss = { modalState.playbackTuningSheetOpen = false },
            onSpeedChange = actions.setPlaybackSpeed,
            onPitchSemitonesChange = actions.setPlaybackPitchSemitones,
            onReset = actions.resetPlaybackTuning,
            landscape = isLandscapeWindow,
        )
    }

    if (modalState.lyricsOffsetSheetOpen) {
        LyricsOffsetSheet(
            globalOffsetMs = lyricsSettings.globalLyricsOffsetMs,
            songOffsetMs = songLyricsOffsetMs,
            onSongOffsetChange = { lyricsOffsetStore.requestSet(song, it) },
            onDismiss = { modalState.lyricsOffsetSheetOpen = false },
        )
    }

    modalState.addToPlaylistSong?.let { playlistSong ->
        AddToPlaylistSheet(
            songs = listOf(playlistSong),
            playlistStore = playlistStore,
            onDismiss = { modalState.addToPlaylistSong = null },
            onCreated = { message ->
                scope.launch { snackbarHostState.showMicaSnackbar(message, MicaSnackbarKind.Info) }
            },
            landscape = isLandscapeWindow,
        )
    }

    modalState.pendingDeleteSong?.let { deleteSong ->
        MicaConfirmDialog(
            visible = true,
            title = stringResource(R.string.song_menu_delete_track),
            message = stringResource(R.string.confirm_delete_song_message, MetadataSentinels.displayTitle(deleteSong.title)),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                performNowPlayingSongDelete(
                    target = deleteSong,
                    context = context,
                    scope = scope,
                    library = library,
                    playlistStore = playlistStore,
                    actions = actions,
                    snackbarHostState = snackbarHostState,
                )
                modalState.pendingDeleteSong = null
            },
            onDismiss = { modalState.pendingDeleteSong = null },
        )
    }
}

private fun handleNowPlayingSongMenuAction(
    action: SongMenuAction,
    target: Song,
    context: Context,
    scope: CoroutineScope,
    library: MusicLibrary,
    actions: NowPlayingActions,
    modalState: NowPlayingModalState,
    snackbarHostState: SnackbarHostState,
    onOpenSongDetail: (String) -> Unit,
) {
    if (target.isTransient && action != SongMenuAction.Share && action != SongMenuAction.LyricsOffset) {
        modalState.actionMenuSong = null
        return
    }
    when (action) {
        SongMenuAction.AddToPlaylist -> {
            modalState.actionMenuSong = null
            modalState.addToPlaylistSong = target
        }
        SongMenuAction.PlayNext -> {
            (if (target.isRemote) target else library.songById(target.id))?.let { actions.insertPlayNext(it) }
            modalState.actionMenuSong = null
        }
        SongMenuAction.Share -> {
            if (!shareSong(context, target)) {
                scope.launch { snackbarHostState.showMicaSnackbar(context.getString(R.string.home_share_song_failed), MicaSnackbarKind.Error) }
            }
            modalState.actionMenuSong = null
        }
        SongMenuAction.EditTags -> {
            if (!openSongInTagEditor(context, target)) {
                scope.launch { snackbarHostState.showMicaSnackbar(context.getString(R.string.home_tag_editor_not_found), MicaSnackbarKind.Error) }
            }
            modalState.actionMenuSong = null
        }
        SongMenuAction.SongInfo -> {
            modalState.actionMenuSong = null
            onOpenSongDetail(target.id)
        }
        SongMenuAction.LyricsOffset -> {
            modalState.actionMenuSong = null
            modalState.lyricsOffsetSheetOpen = true
        }
        SongMenuAction.RemoveFromPlaylist -> modalState.actionMenuSong = null
        SongMenuAction.Delete -> {
            modalState.actionMenuSong = null
            modalState.pendingDeleteSong = target
        }
    }
}

private fun performNowPlayingSongDelete(
    target: Song,
    context: Context,
    scope: CoroutineScope,
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    actions: NowPlayingActions,
    snackbarHostState: SnackbarHostState,
) {
    scope.launch {
        val result = deleteSongEverywhere(
            context = context,
            song = target,
            target = library.deletionTarget(target),
            removeFromLibrary = library::removeSongFromLibrary,
            removeFromAllPlaylists = playlistStore::removeSongFromAllPlaylists,
            removeFromQueue = actions.removeSongById,
            enqueuePlaylistCleanupFollowup = library::enqueueManualDeletePlaylistCleanup,
            removeFromLibraryWithFollowup = library::removeSongFromLibraryWithFollowup,
            acknowledgePlaylistCleanupFollowup = library::acknowledgeFollowupOutbox,
        )
        snackbarHostState.showMicaSnackbar(result.message(context), result.snackbarKind)
    }
}
