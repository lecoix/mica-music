package com.mica.music

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mica.music.data.AppUiSettings
import com.mica.music.data.PlayHistoryStore
import com.mica.music.playback.LibraryPlaybackQueueCoordinator
import com.mica.music.data.MusicLibrary
import com.mica.music.data.Song
import com.mica.music.data.remote.RemoteCatalogPresentation
import com.mica.music.data.remote.RemoteSongList
import com.mica.music.data.remote.toPlaybackSong
import com.mica.music.playback.asLibraryPlaybackQueueTarget
import com.mica.music.playback.toLibraryQueueSyncInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 横竖屏等配置变更时保留界面状态并复用进程级音乐库与播放控制器，避免重复绑定 MediaSession 或双写 Room。 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MicaApp
    val library: MusicLibrary = app.musicLibrary
    val playerController = app.playerController
    val playlistStore = app.playlistStore
    private val transientPlaybackCatalog = app.transientPlaybackCatalog
    val uiSettings = AppUiSettings(application)
    val sleepTimer = app.sleepTimer
    private val playbackStatistics = app.playbackStatistics
    private val remoteCatalogRepository = app.remoteCatalogRepository
    private val remotePresentation = RemoteCatalogPresentation(
        readHistory = { ids -> withContext(Dispatchers.IO) { PlayHistoryStore.snapshotStats(application, ids) } },
        refreshQueue = playerController::refreshRemoteQueueMetadata,
    )
    val remoteSongs = remotePresentation.songs
    val selectedSongs = remoteCatalogRepository.observePlaylistSelections()
        .map { rows -> RemoteSongList.from(rows.map { it.toPlaybackSong() }) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RemoteSongList.Empty)
    private val libraryPlaybackQueueSync = LibraryPlaybackQueueCoordinator()

    init {
        playbackStatistics.attachPresentationSink(this, remotePresentation::applyLive)
        viewModelScope.launch {
            remoteCatalogRepository.observeTracksForEnabledSources()
                .flowOn(Dispatchers.Default)
                .collectLatest(remotePresentation::replace)
        }
        app.ensureLibraryInitialized()
    }

    suspend fun syncPlaybackQueueWithLibrarySongs(reason: String = "libraryIds") {
        libraryPlaybackQueueSync.sync(
            reason = reason,
            library = library.toLibraryQueueSyncInput(::resolveSong),
            player = playerController.asLibraryPlaybackQueueTarget(),
        )
    }

    fun consumeLibraryFollowups() {
        app.consumeLibraryFollowups()
    }

    fun onPlaybackCurrentChanged() {
        libraryPlaybackQueueSync.onPlaybackCurrentChanged(
            playerController.asLibraryPlaybackQueueTarget(),
        )
        library.onPlaybackIoLeaseChanged()
    }

    fun resolveSong(id: String): Song? =
        transientPlaybackCatalog.songById(id) ?: library.songById(id)

    fun refreshSongMetadataAfterTagEditor(songId: String) {
        library.launchRefreshSongMetadata(songId)
    }

    override fun onCleared() {
        playbackStatistics.detachPresentationSink(this)
        remotePresentation.close()
        super.onCleared()
    }
}
