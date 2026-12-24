package com.mica.music.ui.screens.home

import com.mica.music.ui.screens.HomeBrowseContent
import com.mica.music.ui.screens.HomePlaylistContent
import com.mica.music.ui.screens.LibraryAnalysisContent
import androidx.compose.ui.res.pluralStringResource
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mica.music.R
import com.mica.music.data.AppUiSettings
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsSession
import com.mica.music.data.forDisplay
import com.mica.music.data.LyricsTiming
import com.mica.music.data.MiniPlayerStyle
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaylistCoverImporter
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.data.SongLyricsOffsetStore
import com.mica.music.data.UserPlaylist
import com.mica.music.lyrics.LyricsDisplayOptions
import com.mica.music.lyrics.LyricsDisplayProjection
import com.mica.music.data.preferences.LibraryBrowseSettings
import com.mica.music.ui.components.HomeDrawerPanel
import com.mica.music.ui.components.LibrarySearchPanel
import com.mica.music.ui.components.LocalAlphabetFastScrollGesturesEnabled
import com.mica.music.ui.components.MiniPlayer
import com.mica.music.ui.components.MicaSnackbarHost
import com.mica.music.ui.components.miniPlayerText
import com.mica.music.ui.components.rememberSongWithLyrics
import com.mica.music.ui.components.SongMenuAction
import com.mica.music.ui.components.homeDrawerWidth
import com.mica.music.ui.components.miniPlayerListClearance
import com.mica.music.ui.components.miniPlayerOverlayHeight
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.system.homeStatusBarTopPadding
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.micaAppBackground
import com.mica.music.util.DiagnosticLog
import com.mica.music.util.openAppSettings
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val HomeDrawerSwipeVelocityThreshold = 400.dp
private const val HomeDrawerSwipePositionThreshold = 0.5f

@Composable
fun HomeScreen(
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    remoteSongs: List<Song>,
    selectedRemoteSongs: List<Song> = emptyList(),
    playbackState: HomePlaybackState,
    playbackActions: HomePlaybackActions,
    uiSettings: AppUiSettings,
    onSongClick: (String) -> Unit,
    onQueueSongClick: (List<Song>, String) -> Unit,
    onMiniPlayerExpand: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenSongDetail: (String) -> Unit,
    showMiniPlayer: Boolean = true,
    locateCurrentSongRequest: Int = 0,
    homeNavigationIntent: HomeNavigationIntent? = null,
    onHomeNavigationIntentConsumed: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    playerOverlayOpen: Boolean = false,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscapeWindow = configuration.screenWidthDp > configuration.screenHeightDp
    var uiState by rememberSaveable(stateSaver = HomeUiStateSaver) {
        mutableStateOf(HomeUiState.initial(context))
    }
    var drawerOpen by remember { mutableStateOf(false) }
    var sortSheetOpen by remember { mutableStateOf(false) }
    val preferences = remember(context) { HomeSortPreferences(context) }
    var remoteSort by remember(preferences) { mutableStateOf(preferences.remoteSort()) }
    var overlay by remember { mutableStateOf(HomeOverlayState()) }
    var coverSongPickerPlaylistId by remember { mutableStateOf<String?>(null) }
    var pendingCoverImportPlaylistId by remember { mutableStateOf<String?>(null) }
    var pendingExportPlaylistId by remember { mutableStateOf<String?>(null) }
    var songMultiSelectActive by remember { mutableStateOf(false) }
    var songMultiSelectSection by remember { mutableStateOf<HomeSection?>(null) }
    var songMultiSelectSearch by remember { mutableStateOf(false) }
    var selectedSongIds by remember { mutableStateOf(setOf<String>()) }
    var remoteBrowserOpen by rememberSaveable { mutableStateOf(false) }
    var remoteBrowserInfoActions by remember { mutableStateOf(SmbBrowserInfoActions()) }
    var remoteBrowserBackRequestKey by remember { mutableIntStateOf(0) }
    var remoteBrowserRefreshRequestKey by remember { mutableIntStateOf(0) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val homeController = rememberHomeScreenController(library, playlistStore)
    val locale = Locale.getDefault()
    val remoteMetadataKey: Any =
        (remoteSongs as? com.mica.music.data.remote.RemoteSongList)?.metadataRevision ?: remoteSongs
    val remoteSearchIndex = remember(remoteMetadataKey, locale) {
        RemoteSongSearchIndex(remoteSongs, locale)
    }
    val remoteSortedOrder = remember(remoteMetadataKey, remoteSort) {
        RemoteSortedOrder(remoteSongs, remoteSort)
    }
    val shell = remember(
        library,
        library.songs,
        remoteSongs,
        selectedRemoteSongs,
        library.artistSplitRevision,
        locale,
        remoteSearchIndex,
    ) {
        HomeShellStateHolder(
            library.songs,
            remoteSongs,
            selectedRemoteSongs,
            library::songById,
            library::searchSongs,
            locale,
            remoteSearchIndex,
        )
    }
    val query = if (uiState.searchOpen) uiState.searchQuery else ""
    val searchResults = remember(shell, query) { shell.search(query) }
    val resolvePlaylistSong = remember(shell) { shell::resolvePlaylistSong }
    val activity = context as ComponentActivity
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val appName = stringResource(R.string.app_name)
    val songListState = rememberLazyListState()
    val remoteListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    LaunchedEffect(remoteSort) {
        remoteListState.scrollToItem(0)
    }
    var pendingLocateSongId by remember { mutableStateOf<String?>(null) }
    var pendingLocateRequestKey by remember { mutableStateOf(0) }
    val artistListState = rememberLazyListState()
    val artistGridState = rememberLazyGridState()
    val albumListState = rememberLazyListState()
    val albumGridState = rememberLazyGridState()
    val playlistOverviewListState = rememberSaveable(saver = LazyListState.Saver) {
        LazyListState()
    }

    val coverImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val playlistId = pendingCoverImportPlaylistId
        pendingCoverImportPlaylistId = null
        if (uri == null || playlistId == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                PlaylistCoverImporter.importCover(context, playlistId, uri)
            }
            result.path?.let { path -> playlistStore.setCustomCoverPath(playlistId, path) }
            snackbarHostState.showSnackbar(result.message)
        }
    }

    val playlistImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                } ?: error(context.getString(R.string.playlist_import_unreadable))
                playlistStore.importPlaylistJson(raw, shell.playlistSongs)
            }
            result.fold(
                onSuccess = { imported ->
                    snackbarHostState.showSnackbar(
                        context.getString(
                            R.string.playlist_import_success,
                            imported.playlist.name,
                            imported.importedSongCount,
                            imported.skippedSongCount,
                        ),
                    )
                },
                onFailure = { error ->
                    snackbarHostState.showSnackbar(
                        error.message ?: context.getString(R.string.playlist_import_failed),
                    )
                },
            )
        }
    }

    val playlistExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val playlistId = pendingExportPlaylistId
        pendingExportPlaylistId = null
        if (uri == null || playlistId == null) return@rememberLauncherForActivityResult
        scope.launch {
            val json = playlistStore.exportPlaylistJson(playlistId, resolvePlaylistSong)
            val saved = if (json == null) {
                false
            } else {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: return@withContext false
                    output.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    true
                }
            }
            snackbarHostState.showSnackbar(
                context.getString(
                    if (saved) R.string.playlist_export_success else R.string.playlist_export_failed,
                ),
            )
        }
    }

    fun currentNavigationSnapshot() = uiState.navigationSnapshot(
        songMultiSelectActive = songMultiSelectActive,
        selectedSongIds = selectedSongIds,
    )

    fun applyNavigationSnapshot(snapshot: HomeNavigationSnapshot) {
        val keepSelection =
            snapshot.songMultiSelectActive && songMultiSelectSection == snapshot.section
        uiState = uiState.withNavigationSnapshot(snapshot)
        songMultiSelectActive = keepSelection
        selectedSongIds = if (keepSelection) snapshot.selectedSongIds else emptySet()
        if (!keepSelection) {
            songMultiSelectSection = null
            songMultiSelectSearch = false
        }
    }

    fun openSongActionMenu(song: Song, playlistId: String? = null) {
        overlay = homeController.openActionMenu(overlay, song, playlistId)
    }

    fun applySongMenuOutcome(outcome: SongMenuActionOutcome) {
        outcome.overlay?.let { overlay = it }
        outcome.openSongDetailId?.let { onOpenSongDetail(it) }
        outcome.insertPlayNext?.let { playbackActions.insertPlayNext(it) }
        outcome.snackbarMessage?.let { message ->
            scope.launch { snackbarHostState.showSnackbar(message) }
        }
    }

    fun onSongMenuAction(action: SongMenuAction, song: Song) {
        scope.launch {
            applySongMenuOutcome(
                homeController.handleSongMenuAction(context, overlay, action, song),
            )
        }
    }

    fun confirmDeleteSong(song: Song) {
        scope.launch {
            val message = homeController.deleteSong(
                context = context,
                song = song,
                removeFromQueue = playbackActions.removeSongById,
            )
            snackbarHostState.showSnackbar(message)
            overlay = homeController.clearPendingDeleteSong(overlay)
        }
    }

    fun confirmDeletePlaylist(playlistId: String) {
        scope.launch {
            val outcome = homeController.deletePlaylist(context, playlistId, uiState.section, uiState.activePlaylistId)
            if (outcome.section != null) {
                uiState = uiState.copy(
                    section = outcome.section,
                    activePlaylistId = outcome.activePlaylistId,
                )
            }
            snackbarHostState.showSnackbar(outcome.snackbarMessage)
            overlay = homeController.clearPendingDeletePlaylist(overlay)
        }
    }

    fun createPlaylist(name: String) {
        overlay = homeController.dismissCreatePlaylistDialog(overlay)
        scope.launch {
            val outcome = homeController.createPlaylist(context, name)
            if (outcome.section != null) {
                uiState = uiState.copy(
                    section = outcome.section,
                    activePlaylistId = outcome.activePlaylistId,
                )
            }
            outcome.snackbarMessage?.let { snackbarHostState.showSnackbar(it) }
        }
    }

    fun renamePlaylist(name: String) {
        val playlistId = overlay.renamePlaylistId
        overlay = homeController.clearRenamePlaylist(overlay)
        if (playlistId == null) return
        scope.launch {
            val renamed = runCatching { playlistStore.renamePlaylist(playlistId, name) }
                .getOrDefault(false)
            if (renamed) snackbarHostState.showSnackbar(context.getString(R.string.playlist_renamed_toast))
        }
    }

    fun handlePlaylistAction(playlist: UserPlaylist, action: PlaylistOverviewAction) {
        when (val effect = shell.playlistAction(action, playlist, currentNavigationSnapshot(), overlay)) {
            is PlaylistEffect.Open -> {
                drawerOpen = false
                applyNavigationSnapshot(effect.navigation)
            }
            is PlaylistEffect.Show -> overlay = effect.overlay
            is PlaylistEffect.ChooseCover -> coverSongPickerPlaylistId = effect.id
            is PlaylistEffect.ImportCover -> {
                pendingCoverImportPlaylistId = effect.id
                coverImportLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
            is PlaylistEffect.Export -> {
                pendingExportPlaylistId = effect.id
                playlistExportLauncher.launch(effect.fileName)
            }
        }
    }

    fun exitSongMultiSelect() {
        songMultiSelectActive = false
        songMultiSelectSection = null
        songMultiSelectSearch = false
        selectedSongIds = emptySet()
    }

    fun toggleSongSelection(songId: String) {
        selectedSongIds = if (songId in selectedSongIds) {
            selectedSongIds - songId
        } else {
            selectedSongIds + songId
        }
    }

    fun multiSelectSongs(): List<Song> = if (songMultiSelectSearch) {
        searchResults
    } else {
        songsForMultiSelect(
            section = songMultiSelectSection ?: uiState.section,
            localSongs = library.songs,
            remoteSongs = remoteSongs,
        )
    }

    fun selectAllSongs() {
        selectedSongIds = multiSelectSongs().mapTo(mutableSetOf()) { it.id }
    }

    fun invertSongSelection() {
        selectedSongIds = multiSelectSongs()
            .map { it.id }
            .filterNot { it in selectedSongIds }
            .toSet()
    }

    fun openSongMultiSelect() {
        if ((uiState.section != HomeSection.Songs && uiState.section != HomeSection.Remote) || uiState.searchOpen) return
        songMultiSelectActive = true
        songMultiSelectSection = uiState.section
        songMultiSelectSearch = false
        selectedSongIds = emptySet()
    }

    fun openSearchMultiSelect() {
        if (!uiState.searchOpen || searchResults.isEmpty()) return
        songMultiSelectActive = true
        songMultiSelectSection = null
        songMultiSelectSearch = true
        selectedSongIds = emptySet()
    }

    val browseSort = uiState.browseSort

    fun updateBrowseSort(updated: HomeBrowseSortState) {
        val next = shell.updateBrowseSort(uiState, updated)
        preferences.saveBrowse(uiState.browseSort, next.browseSort)
        uiState = next
    }

    LaunchedEffect(library.lastScanSyncSummary) {
        val summary = library.lastScanSyncSummary ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(summary)
        library.clearScanSyncSummary()
    }

    val statusBarTop = homeStatusBarTopPadding(
        hideStatusBar = uiSettings.statusBarVisibilityMode.hidesOutsidePlayer,
    )

    val libraryAccess = rememberHomeLibraryAccess(
        library = library,
        activity = activity,
        onResumeWithPermission = { granted ->
            if (granted && library.hasScanned) {
                playbackActions.syncPlaybackState()
            }
        },
    )

    fun performNavigateBack() {
        val result = navigateBack(currentNavigationSnapshot())
        applyNavigationSnapshot(result.snapshot)
        if (result.hideKeyboard) keyboardController?.hide()
    }

    fun onDrawerPick(target: HomeSection) {
        drawerOpen = false
        when (target) {
            HomeSection.Settings -> onOpenSettings()
            HomeSection.Playlist -> {
                uiState = uiState.copy(
                    section = HomeSection.Playlist,
                    activePlaylistId = null,
                    browseDestination = BrowseDestination.Root,
                    browseStack = emptyList(),
                    searchOpen = false,
                )
            }
            else -> {
                val nextReturnSection = if (
                    (target == HomeSection.Recent || target == HomeSection.LibraryAnalysis) &&
                    uiState.section != HomeSection.Recent &&
                    uiState.section != HomeSection.LibraryAnalysis
                ) {
                    uiState.section
                } else {
                    uiState.returnSection
                }
                uiState = uiState.copy(
                    section = target,
                    activePlaylistId = null,
                    browseDestination = BrowseDestination.Root,
                    browseStack = emptyList(),
                    returnSection = nextReturnSection,
                )
            }
        }
    }

    fun onDrawerPlaylistPick(playlistId: String) {
        drawerOpen = false
        uiState = uiState.copy(
            section = HomeSection.Playlist,
            activePlaylistId = playlistId,
            browseDestination = BrowseDestination.Root,
            browseStack = emptyList(),
            searchOpen = false,
        )
    }

    fun locateCurrentSong() {
        val song = playbackState.currentSong ?: return
        val targetSection = locateSectionForSong(song.id, library.songs, remoteSongs)
        if (targetSection == null) {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.home_current_song_not_in_list)) }
            return
        }
        drawerOpen = false
        keyboardController?.hide()
        uiState = uiState.copy(
            searchOpen = false,
            searchQuery = "",
            activePlaylistId = null,
            browseDestination = BrowseDestination.Root,
            browseStack = emptyList(),
            section = targetSection,
        )
        pendingLocateSongId = song.id
        pendingLocateRequestKey = (pendingLocateRequestKey + 1).coerceAtLeast(1)
    }

    LaunchedEffect(playlistStore.playlists, uiState.activePlaylistId) {
        val activePlaylistId = uiState.activePlaylistId
        if (uiState.section == HomeSection.Playlist && activePlaylistId != null) {
            if (playlistStore.playlists.none { it.id == activePlaylistId }) {
                uiState = uiState.copy(
                    section = HomeSection.Songs,
                    activePlaylistId = null,
                )
            }
        }
    }

    LaunchedEffect(uiSettings.remoteLibrarySidebarEnabled) {
        if (!uiSettings.remoteLibrarySidebarEnabled && uiState.section == HomeSection.Remote) {
            uiState = uiState.copy(section = HomeSection.Songs)
        }
    }

    LaunchedEffect(uiState.section, uiState.activePlaylistId) {
        when (uiState.section) {
            HomeSection.Songs,
            HomeSection.Artists,
            HomeSection.Albums,
            HomeSection.Folders,
            HomeSection.Remote ->
                LibraryBrowseSettings.setLastHomeLocation(context, uiState.section.name, null)
            HomeSection.Playlist -> LibraryBrowseSettings.setLastHomeLocation(
                context,
                uiState.section.name,
                uiState.activePlaylistId,
            )
            else -> Unit
        }
    }

    LaunchedEffect(locateCurrentSongRequest) {
        if (locateCurrentSongRequest > 0) {
            locateCurrentSong()
        }
    }

    fun openAlbumBrowse(albumKey: AlbumBrowseKey) {
        applyNavigationSnapshot(navigateToAlbum(currentNavigationSnapshot(), albumKey))
        drawerOpen = false
    }

    fun openArtistBrowse(artistName: String) {
        applyNavigationSnapshot(navigateToArtist(currentNavigationSnapshot(), artistName))
        drawerOpen = false
    }

    LaunchedEffect(homeNavigationIntent) {
        val intent = homeNavigationIntent ?: return@LaunchedEffect
        drawerOpen = false
        applyNavigationSnapshot(consumeNavigationIntent(currentNavigationSnapshot(), intent))
        keyboardController?.hide()
        onHomeNavigationIntentConsumed()
    }

    LaunchedEffect(uiState.section, uiState.browseDestination) {
        if (uiState.section == HomeSection.Folders) {
            val folder = uiState.browseDestination as? BrowseDestination.Folder
            uiState = uiState.copy(
                folderVisibleDepth = folder?.depth ?: 0,
                folderVisibleScope = folder?.scopePathSegments.orEmpty(),
            )
        }
    }

    LaunchedEffect(uiState.section, uiState.searchOpen, songMultiSelectSection, songMultiSelectSearch) {
        val shouldClear = if (songMultiSelectSearch) {
            !uiState.searchOpen
        } else {
            shouldClearSongMultiSelect(
                selectionSection = songMultiSelectSection,
                currentSection = uiState.section,
                searchOpen = uiState.searchOpen,
            )
        }
        if (shouldClear) {
            exitSongMultiSelect()
        }
    }

    LaunchedEffect(searchResults, songMultiSelectActive, songMultiSelectSearch) {
        if (songMultiSelectActive && songMultiSelectSearch) {
            val visibleIds = searchResults.mapTo(mutableSetOf()) { it.id }
            selectedSongIds = selectedSongIds.filterTo(mutableSetOf()) { it in visibleIds }
        }
    }

    val canNavigateBack = canNavigateBack(currentNavigationSnapshot())
    val showFolderMenuButton = showFolderMenuButton(uiState.section, uiState.searchOpen)
    val showBackButton = canNavigateBack && !showFolderMenuButton

    LaunchedEffect(
        drawerOpen,
        uiState.section,
        uiState.activePlaylistId,
        uiState.searchOpen,
        uiState.browseDestination,
        songMultiSelectActive,
        canNavigateBack,
        playerOverlayOpen,
    ) {
    }

    BackHandler(enabled = drawerOpen && !playerOverlayOpen) {
        drawerOpen = false
    }
    BackHandler(enabled = canNavigateBack && !drawerOpen && !playerOverlayOpen) {
        performNavigateBack()
    }

    val activePlaylist = uiState.activePlaylistId?.let { id ->
        playlistStore.playlists.find { it.id == id }
    }
    val activePlaylistSongCount = activePlaylist?.songIds?.size ?: 0

    val visibleBrowseDestination = visibleBrowseDestination(
        section = uiState.section,
        browseDestination = uiState.browseDestination,
        folderVisibleDepth = uiState.folderVisibleDepth,
        folderVisibleScope = uiState.folderVisibleScope,
    )

    val topBarTitle = resolveTopBarTitle(
        appName = appName,
        section = uiState.section,
        playlistName = activePlaylist?.name,
        searchOpen = uiState.searchOpen,
        browseDestination = visibleBrowseDestination,
        folderBrowseMode = uiState.browseSort.folderBrowseMode,
    ).asString()

    val statsBarModel = if (uiState.searchOpen) {
        LibraryStatsBarModel(
            segments = listOf(pluralStringResource(R.plurals.track_count_short, searchResults.size, searchResults.size)),
            showMultiSelectAction = searchResults.isNotEmpty(),
        )
    } else {
        rememberLibraryStatsBarModel(
            section = uiState.section,
            browseDestination = visibleBrowseDestination,
            library = library,
            shell = shell,
            remoteSongs = remoteSongs,
            remoteSortField = remoteSort.field,
            remoteSortDirection = remoteSort.direction,
            activePlaylistId = uiState.activePlaylistId,
            playlistSongCount = activePlaylistSongCount,
            playlistSortField = activePlaylist?.sortField,
            playlistSortDirection = activePlaylist?.sortDirection,
            albumSortField = uiState.browseSort.albumSortField,
            albumSortDirection = uiState.browseSort.albumSortDirection,
            albumGridColumns = uiState.browseSort.albumGridColumns,
            artistSortField = uiState.browseSort.artistSortField,
            artistSortDirection = uiState.browseSort.artistSortDirection,
            artistGridColumns = uiState.browseSort.artistGridColumns,
            folderBrowseMode = uiState.browseSort.folderBrowseMode,
            songListInfoVisibility = uiSettings.songListInfoVisibility,
            browseListInfoVisibility = uiSettings.browseListInfoVisibility,
        )
    }
    var statsBarSnapshot by remember { mutableStateOf<LibraryStatsBarModel?>(null) }
    if (statsBarModel != null) {
        statsBarSnapshot = statsBarModel
    }

    val isPlaylistSort = uiState.section == HomeSection.Playlist && uiState.activePlaylistId != null
    val isAlbumRootSort =
        uiState.section == HomeSection.Albums && visibleBrowseDestination == BrowseDestination.Root
    val isArtistRootSort =
        uiState.section == HomeSection.Artists && visibleBrowseDestination == BrowseDestination.Root
    val isFolderRootDisplay =
        uiState.section == HomeSection.Folders &&
            visibleBrowseDestination.let { destination ->
                destination == BrowseDestination.Root ||
                    (destination is BrowseDestination.Folder && destination.scopePathSegments.isEmpty())
            }
    val activePlaylistActions: List<Pair<String, () -> Unit>> = activePlaylist?.let { playlist ->
        listOf(
            stringResource(R.string.playlist_action_import) to {
                playlistImportLauncher.launch(arrayOf("application/json", "text/plain"))
            },
            stringResource(R.string.playlist_action_rename) to { handlePlaylistAction(playlist, PlaylistOverviewAction.RENAME) },
            stringResource(R.string.playlist_action_choose_song_cover) to {
                handlePlaylistAction(playlist, PlaylistOverviewAction.CHOOSE_SONG_COVER)
            },
            stringResource(R.string.playlist_action_import_cover) to { handlePlaylistAction(playlist, PlaylistOverviewAction.IMPORT_COVER) },
            stringResource(R.string.playlist_action_export) to { handlePlaylistAction(playlist, PlaylistOverviewAction.EXPORT) },
            stringResource(R.string.playlist_action_delete) to { handlePlaylistAction(playlist, PlaylistOverviewAction.DELETE) },
        )
    } ?: emptyList()

    val miniPlayerStyle = uiSettings.miniPlayerStyle
    val currentSongSummary = playbackState.currentSong
    val currentQueueIndex = playbackState.queue.indexOfFirst { it.id == currentSongSummary?.id }
    val nextSong = playbackState.queue.getOrNull(currentQueueIndex + 1)
    val currentSong = currentSongSummary?.let {
        rememberSongWithLyrics(library, it, nextSong, uiSettings.lyricsSlotPriority)
    }
    val lyricsOffsetStore = remember(context) { SongLyricsOffsetStore.get(context) }
    val songLyricsOffsetFlow = remember(currentSong?.id, currentSong?.mediaUri, currentSong?.source) {
        currentSong?.let(lyricsOffsetStore::observe) ?: flowOf(0)
    }
    val songLyricsOffsetMs by songLyricsOffsetFlow.collectAsState(initial = 0)
    val effectiveLyricsOffsetMs = LyricsTiming.effectiveOffsetMs(
        uiSettings.globalLyricsOffsetMs,
        songLyricsOffsetMs,
    )
    val infoRowLyricsSession = remember(
        currentSong?.id,
        currentSong?.title,
        currentSong?.artist,
        currentSong?.lyricsDocument,
        uiSettings.hideLyricsMetadataEnabled,
    ) {
        currentSong?.let {
            LyricsSession(
                it.lyricsDocument.forDisplay(
                    hideMetadata = uiSettings.hideLyricsMetadataEnabled,
                    songTitle = it.title,
                    songArtist = it.artist,
                ),
            )
        }
    }
    val lineStartTimesMs = remember(infoRowLyricsSession) {
        infoRowLyricsSession?.lyrics?.map { it.timeMs }?.toIntArray() ?: IntArray(0)
    }
    val lyricsVisible = uiSettings.infoRowLyricsEnabled || uiSettings.miniPlayerLyricsEnabled
    val hasVisibleWordSyncedLyrics = lyricsVisible &&
        infoRowLyricsSession?.document?.lines?.any { it.tokens.isNotEmpty() } == true
    HomeLyricBoundaryScheduler(
        songId = currentSong?.id,
        session = infoRowLyricsSession,
        lineStartTimesMs = lineStartTimesMs,
        positionMsProvider = playbackState.positionMsProvider,
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering,
        playbackSpeed = playbackState.playbackSpeed,
        lyricsVisible = lyricsVisible,
        hasVisibleWordSyncedLyrics = hasVisibleWordSyncedLyrics,
        effectiveLyricsOffsetMs = effectiveLyricsOffsetMs,
        syncPosition = playbackActions.syncPosition,
    )
    val listBottomPadding = if (currentSong != null) {
        miniPlayerListClearance(miniPlayerStyle)
    } else {
        0.dp
    }

    val motionEnabled = rememberMicaMotionEnabled()
    val drawerWidth = homeDrawerWidth()
    val drawerProgress = remember { Animatable(if (drawerOpen) 1f else 0f) }
    val drawerDragProgress = remember { mutableFloatStateOf(drawerProgress.value) }
    var drawerDragging by remember { mutableStateOf(false) }
    val drawerPushTween = MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationMediumMs)
    LaunchedEffect(drawerOpen, drawerDragging, motionEnabled) {
        if (!drawerDragging) {
            drawerProgress.animateTo(
                targetValue = if (drawerOpen) 1f else 0f,
                animationSpec = drawerPushTween,
            )
        }
    }
    val visibleDrawerProgress = if (drawerDragging) {
        drawerDragProgress.floatValue
    } else {
        drawerProgress.value
    }
    val contentOffsetX = drawerWidth * visibleDrawerProgress
    val drawerOffsetX = -drawerWidth * (1f - visibleDrawerProgress)
    val drawerVelocityThresholdPx = with(LocalDensity.current) {
        HomeDrawerSwipeVelocityThreshold.toPx()
    }
    val drawerBottomInset = if (currentSong != null) {
        miniPlayerOverlayHeight(miniPlayerStyle)
    } else {
        0.dp
    }
    CompositionLocalProvider(
        LocalAlphabetFastScrollGesturesEnabled provides !playerOverlayOpen,
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .micaAppBackground(),
    ) {
        HomeDrawerPanel(
            selectedSection = uiState.section,
            activePlaylistId = uiState.activePlaylistId,
            playlists = playlistStore.playlists,
            playlistSidebarStyle = uiSettings.playlistSidebarStyle,
            remoteLibraryEnabled = uiSettings.remoteLibrarySidebarEnabled,
            statusBarTop = statusBarTop,
            bottomInset = drawerBottomInset,
            onSectionSelected = ::onDrawerPick,
            onOpenEqualizer = {
                drawerOpen = false
                onOpenEqualizer()
            },
            onOpenAbout = {
                drawerOpen = false
                onOpenAbout()
            },
            onPlaylistSelected = ::onDrawerPlaylistPick,
            onCreatePlaylist = {
                drawerOpen = false
                overlay = homeController.showCreatePlaylistDialog(overlay)
            },
            modifier = Modifier.offset(x = drawerOffsetX),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset(x = contentOffsetX)
                .homeDrawerSwipe(
                    enabled = !showBackButton && !playerOverlayOpen,
                    drawerWidth = drawerWidth,
                    onProgressChange = { drawerDragProgress.floatValue = it },
                    onDragStarted = {
                        drawerProgress.stop()
                        drawerDragProgress.floatValue = drawerProgress.value
                        drawerDragging = true
                        drawerProgress.value
                    },
                    onDragStopped = { progress, velocity ->
                        drawerProgress.snapTo(progress)
                        drawerOpen = homeDrawerTargetOpen(
                            progress = progress,
                            velocityPxPerSecond = velocity,
                            velocityThresholdPxPerSecond = drawerVelocityThresholdPx,
                        )
                        drawerDragging = false
                    },
                )
                .padding(top = statusBarTop),
        ) {
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            HomeTopBar(
                title = topBarTitle,
                showBack = showBackButton,
                searchOpen = uiState.searchOpen,
                searchQuery = uiState.searchQuery,
                onSearchQueryChange = { query ->
                    uiState = uiState.copy(searchQuery = query)
                },
                motionEnabled = motionEnabled,
                showSearchAction = true,
                onLeadingClick = {
                    when {
                        showFolderMenuButton -> drawerOpen = !drawerOpen
                        canNavigateBack -> performNavigateBack()
                        drawerOpen -> drawerOpen = false
                        else -> drawerOpen = true
                    }
                },
                onSearchClick = {
                    uiState = uiState.copy(searchOpen = true)
                    drawerOpen = false
                },
            )

            if (statsBarModel != null) {
                Spacer(Modifier.height(HifiSpacing.xs))
            }

            AnimatedVisibility(
                visible = statsBarModel != null,
                enter = fadeIn(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs)) +
                    expandVertically(MicaMotion.tweenIntSize(motionEnabled, MicaMotion.DurationShortMs)),
                exit = fadeOut(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs)) +
                    shrinkVertically(MicaMotion.tweenIntSize(motionEnabled, MicaMotion.DurationShortMs)),
            ) {
                statsBarSnapshot?.let { model ->
                    val selectableSongs = multiSelectSongs()
                    Column {
                        if (songMultiSelectActive) {
                            SongMultiSelectStatsRow(
                                selectedCount = selectedSongIds.size,
                                canSelectSongs = selectableSongs.isNotEmpty(),
                                onSelectAll = ::selectAllSongs,
                                onInvertSelection = ::invertSongSelection,
                                onClearSelection = { selectedSongIds = emptySet() },
                                onAddToPlaylist = {
                                    val songs = selectableSongs.filter { it.id in selectedSongIds }
                                    if (songs.isNotEmpty()) {
                                        overlay = overlay.copy(addToPlaylistSongs = songs)
                                    }
                                },
                            )
                        } else {
                            val remoteInfoBar = uiState.section == HomeSection.Remote && !uiState.searchOpen
                            val displayedModel = if (remoteInfoBar && remoteBrowserOpen) {
                                model.copy(showSortAction = false, showMultiSelectAction = false)
                            } else {
                                model
                            }
                            HomeLibraryStatsRowWithLyrics(
                                model = displayedModel,
                                session = infoRowLyricsSession,
                                effectiveLyricsOffsetMs = effectiveLyricsOffsetMs,
                                positionMsProvider = playbackState.positionMsProvider,
                                positionRevisionProvider = playbackState.positionRevisionProvider,
                                isPlaying = playbackState.isPlaying,
                                infoRowLyricsEnabled = uiSettings.infoRowLyricsEnabled,
                                infoRowWordLyricsEnabled = uiSettings.infoRowWordLyricsEnabled,
                                lyricSplitEnabled = uiSettings.lyricSplitEnabled,
                                lyricsBilingualDisplayMode = uiSettings.lyricsBilingualDisplayMode,
                                onSortClick = { sortSheetOpen = true },
                                onFolderModeClick = { sortSheetOpen = true },
                                onRescan = libraryAccess.onRequestRescan,
                                onDeletePlaylist = {
                                    uiState.activePlaylistId?.let { playlistId ->
                                        overlay = homeController.requestDeletePlaylist(overlay, playlistId)
                                    }
                                },
                                onMultiSelectClick = if (uiState.searchOpen) {
                                    ::openSearchMultiSelect
                                } else {
                                    ::openSongMultiSelect
                                },
                                primaryTextAction = when {
                                    !remoteInfoBar -> null
                                    remoteBrowserOpen -> stringResource(remoteBrowserInfoActions.backLabelRes)
                                    else -> stringResource(R.string.smb_browse_folders_action)
                                },
                                onPrimaryTextActionClick = {
                                    if (remoteBrowserOpen) {
                                        remoteBrowserBackRequestKey++
                                    } else {
                                        remoteBrowserInfoActions = SmbBrowserInfoActions()
                                        remoteBrowserBackRequestKey = 0
                                        remoteBrowserRefreshRequestKey = 0
                                        remoteBrowserOpen = true
                                    }
                                },
                                secondaryTextAction = stringResource(R.string.smb_refresh_folder_action).takeIf {
                                    remoteInfoBar && remoteBrowserOpen && remoteBrowserInfoActions.showRefresh
                                },
                                secondaryTextActionEnabled = remoteBrowserInfoActions.refreshEnabled,
                                onSecondaryTextActionClick = { remoteBrowserRefreshRequestKey++ },
                            )
                        }
                        Spacer(Modifier.height(HifiSpacing.md))
                    }
                }
            }

            HomeSortSheets(
                visible = sortSheetOpen,
                section = uiState.section,
                isAlbumRootSort = isAlbumRootSort,
                isArtistRootSort = isArtistRootSort,
                isPlaylistSort = isPlaylistSort,
                isFolderRootDisplay = isFolderRootDisplay,
                browseSort = browseSort,
                onBrowseSortChange = ::updateBrowseSort,
                library = library,
                onSongSortChange = { field, direction ->
                    val id = uiState.activePlaylistId
                    if (isPlaylistSort && id != null) {
                        scope.launch { playlistStore.updateSort(id, field, direction) }
                    } else {
                        shell.customOrderLock(field, library.sortField, library.customSongOrderLocked)
                            ?.let { library.updateCustomSongOrderLocked(it) }
                        library.updateSort(field, direction)
                    }
                },
                playlistSortField = activePlaylist?.sortField,
                playlistSortDirection = activePlaylist?.sortDirection,
                remoteSortField = remoteSort.field,
                remoteSortDirection = remoteSort.direction,
                onRemoteSortChange = { field, direction ->
                    remoteSort = RemoteSongSort(field, direction).also(preferences::saveRemote)
                },
                onDismiss = { sortSheetOpen = false },
                onMultiSelectClick = ::openSongMultiSelect,
                uiSettings = uiSettings,
                playlistActions = activePlaylistActions,
            )

            val paneKey = resolveHomePaneKey(
                searchOpen = uiState.searchOpen,
                section = uiState.section,
                activePlaylistId = uiState.activePlaylistId,
                browseDestination = uiState.browseDestination,
            )
            AnimatedContent(
                targetState = paneKey,
                modifier = Modifier.weight(1f),
                transitionSpec = MicaMotion.homePaneWithSearchTransition(
                    motionEnabled,
                    ::homePaneDepth,
                ) { it is HomePaneKey.Search },
                label = "homePane",
            ) { key ->
                when (key) {
                    HomePaneKey.Search -> LibrarySearchPanel(
                        query = uiState.searchQuery,
                        results = searchResults,
                        library = library,
                        currentSongId = currentSong?.id,
                        isPlaying = playbackState.isPlaying,
                        onQueueSongClick = { songs, songId ->
                            keyboardController?.hide()
                            onQueueSongClick(songs, songId)
                        },
                        onSongOpenMenu = ::openSongActionMenu,
                        listBottomPadding = listBottomPadding,
                        selectionMode = songMultiSelectActive && songMultiSelectSearch,
                        selectedSongIds = selectedSongIds,
                        onSelectionToggle = ::toggleSongSelection,
                        infoVisibility = uiSettings.songListInfoVisibility,
                        modifier = Modifier.fillMaxSize(),
                    )
                    HomePaneKey.Songs -> HomeLibraryPane(
                        library = library,
                        songListInfoVisibility = uiSettings.songListInfoVisibility,
                        currentSongId = currentSong?.id,
                        isPlaying = playbackState.isPlaying,
                        onQueueSongClick = onQueueSongClick,
                        shouldOpenSettings = libraryAccess.shouldOpenSettings,
                        onSongOpenMenu = ::openSongActionMenu,
                        onPickLibraryFolder = libraryAccess.onPickLibraryFolder,
                        onRequestFullScan = libraryAccess.onRequestFullScan,
                        onStartScan = libraryAccess.onStartScan,
                        onRequestRescan = libraryAccess.onRequestRescan,
                        onOpenSettings = { openAppSettings(context) },
                        listState = songListState,
                        listBottomPadding = listBottomPadding,
                        selectionMode = songMultiSelectActive,
                        selectedSongIds = selectedSongIds,
                        onSelectionToggle = ::toggleSongSelection,
                        onMoveSong = { from, to ->
                            library.moveSongInLibrary(from, to)
                        },
                        locateSongId = pendingLocateSongId,
                        locateRequestKey = pendingLocateRequestKey,
                        onLocateConsumed = { requestKey ->
                            if (pendingLocateRequestKey == requestKey) {
                                pendingLocateSongId = null
                                pendingLocateRequestKey = 0
                            }
                        },
                    )
                    HomePaneKey.Remote -> RemoteLibraryPane(
                        playerOverlayOpen = playerOverlayOpen,
                        songs = remember(remoteSongs, remoteSortedOrder) {
                            shell.sortedRemoteSongs(remoteSort, remoteSortedOrder)
                        },
                        currentSongId = currentSong?.id,
                        isPlaying = playbackState.isPlaying,
                        onQueueSongClick = onQueueSongClick,
                        onSongOpenMenu = ::openSongActionMenu,
                        listState = remoteListState,
                        selectionMode = songMultiSelectActive,
                        selectedSongIds = selectedSongIds,
                        onSelectionToggle = ::toggleSongSelection,
                        listBottomPadding = listBottomPadding,
                        infoVisibility = uiSettings.songListInfoVisibility,
                        locateSongId = pendingLocateSongId,
                        locateRequestKey = pendingLocateRequestKey,
                        onLocateConsumed = { requestKey ->
                            if (pendingLocateRequestKey == requestKey) {
                                pendingLocateSongId = null
                                pendingLocateRequestKey = 0
                            }
                        },
                        browsing = remoteBrowserOpen,
                        onBrowsingChange = { remoteBrowserOpen = it },
                        browserBackRequestKey = remoteBrowserBackRequestKey,
                        browserRefreshRequestKey = remoteBrowserRefreshRequestKey,
                        onBrowserInfoActionsChange = { remoteBrowserInfoActions = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                    HomePaneKey.Analysis -> LibraryAnalysisContent(
                        library = library,
                        hiResBadgeAppearance = uiSettings.hiResBadgeAppearance,
                        listBottomPadding = listBottomPadding,
                        modifier = Modifier.fillMaxSize(),
                    )
                    HomePaneKey.PlaylistOverview -> HomePlaylistOverviewContent(
                        playlists = playlistStore.playlists,
                        resolveSong = resolvePlaylistSong,
                        onAction = ::handlePlaylistAction,
                        onCreatePlaylist = {
                            overlay = homeController.showCreatePlaylistDialog(overlay)
                        },
                        onImportPlaylist = {
                            playlistImportLauncher.launch(arrayOf("application/json", "text/plain"))
                        },
                        listState = playlistOverviewListState,
                        listBottomPadding = listBottomPadding,
                        modifier = Modifier.fillMaxSize(),
                    )
                    is HomePaneKey.Playlist -> HomePlaylistContent(
                        playlistId = key.id,
                        playlistStore = playlistStore,
                        library = library,
                        shell = shell,
                        currentSongId = currentSong?.id,
                        isPlaying = playbackState.isPlaying,
                        onQueueSongs = playbackActions.setQueue,
                        onSongClick = onSongClick,
                        onSongOpenMenu = { openSongActionMenu(it, key.id) },
                        onMoveSong = { from, to ->
                            scope.launch { playlistStore.moveSongInPlaylist(key.id, from, to) }
                        },
                        listBottomPadding = listBottomPadding,
                        infoVisibility = uiSettings.songListInfoVisibility,
                        modifier = Modifier.fillMaxSize(),
                    )
                    HomePaneKey.Folders -> HomeBrowseContent(
                        section = HomeSection.Folders,
                        destination = uiState.browseDestination,
                        onDestinationChange = { destination ->
                            uiState = uiState.copy(browseDestination = destination)
                        },
                        onFolderPageChange = { depth, scopePathSegments ->
                            uiState = uiState.copy(
                                folderVisibleDepth = depth,
                                folderVisibleScope = scopePathSegments,
                            )
                        },
                        library = library,
                        shell = shell,
                        currentSongId = currentSong?.id,
                        isPlaying = playbackState.isPlaying,
                        onQueueSongClick = onQueueSongClick,
                        onAppendSongsToQueue = playbackActions.appendToQueue,
                        onAddSongsToPlaylist = { songs ->
                            overlay = overlay.copy(
                                addToPlaylistSongs = songs,
                                addToPlaylistAsCustomOrder = true,
                            )
                        },
                        onSongOpenMenu = ::openSongActionMenu,
                        onAlbumClick = ::openAlbumBrowse,
                        browseSort = browseSort,
                        onBrowseSortChange = ::updateBrowseSort,
                        browseListInfoVisibility = uiSettings.browseListInfoVisibility,
                        songListInfoVisibility = uiSettings.songListInfoVisibility,
                        artistListState = artistListState,
                        artistGridState = artistGridState,
                        albumListState = albumListState,
                        albumGridState = albumGridState,
                        listBottomPadding = listBottomPadding,
                        motionEnabled = motionEnabled,
                        modifier = Modifier.fillMaxSize(),
                    )
                    is HomePaneKey.Browse -> HomeBrowseContent(
                        section = key.section,
                        destination = key.destination,
                        onDestinationChange = { destination ->
                            applyNavigationSnapshot(
                                pushBrowseDestination(currentNavigationSnapshot(), destination),
                            )
                        },
                        library = library,
                        shell = shell,
                        currentSongId = currentSong?.id,
                        isPlaying = playbackState.isPlaying,
                        onQueueSongClick = onQueueSongClick,
                        onAppendSongsToQueue = playbackActions.appendToQueue,
                        onAddSongsToPlaylist = { songs ->
                            overlay = overlay.copy(
                                addToPlaylistSongs = songs,
                                addToPlaylistAsCustomOrder = true,
                            )
                        },
                        onSongOpenMenu = ::openSongActionMenu,
                        onAlbumClick = ::openAlbumBrowse,
                        browseSort = browseSort,
                        onBrowseSortChange = ::updateBrowseSort,
                        browseListInfoVisibility = uiSettings.browseListInfoVisibility,
                        songListInfoVisibility = uiSettings.songListInfoVisibility,
                        artistListState = artistListState,
                        artistGridState = artistGridState,
                        albumListState = albumListState,
                        albumGridState = albumGridState,
                        listBottomPadding = listBottomPadding,
                        motionEnabled = motionEnabled,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

        }
        }

        var miniPlayerSongSnapshot by remember { mutableStateOf<Song?>(null) }
        LaunchedEffect(currentSong) {
            currentSong?.let { miniPlayerSongSnapshot = it }
        }
        val miniPlayerEnter = if (miniPlayerStyle == MiniPlayerStyle.AUDIOPHILE) {
            fadeIn(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs)) +
                slideInVertically(MicaMotion.tweenIntOffset(motionEnabled, MicaMotion.DurationShortMs)) { it }
        } else {
            fadeIn(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs))
        }
        val miniPlayerExit = if (miniPlayerStyle == MiniPlayerStyle.AUDIOPHILE) {
            fadeOut(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs)) +
                slideOutVertically(MicaMotion.tweenIntOffset(motionEnabled, MicaMotion.DurationShortMs)) { it }
        } else {
            fadeOut(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs))
        }
        if (showMiniPlayer) {
            AnimatedVisibility(
                visible = currentSong != null,
                enter = miniPlayerEnter,
                exit = miniPlayerExit,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(1f),
            ) {
                (currentSong ?: miniPlayerSongSnapshot)?.let { song ->
                    HomeMiniPlayerWithLyrics(
                        style = miniPlayerStyle,
                        song = song,
                        session = infoRowLyricsSession,
                        effectiveLyricsOffsetMs = effectiveLyricsOffsetMs,
                        positionMsProvider = playbackState.positionMsProvider,
                        positionRevisionProvider = playbackState.positionRevisionProvider,
                        isPlaying = playbackState.isPlaying,
                        playbackSpeed = playbackState.playbackSpeed,
                        onPlayPause = playbackActions.togglePlay,
                        onPrevious = playbackActions.previous,
                        onNext = playbackActions.next,
                        onExpand = onMiniPlayerExpand,
                        onLongPress = ::locateCurrentSong,
                        miniPlayerLyricsEnabled = uiSettings.miniPlayerLyricsEnabled,
                        miniPlayerWordLyricsEnabled = uiSettings.miniPlayerWordLyricsEnabled,
                        lyricSplitEnabled = uiSettings.lyricSplitEnabled,
                        lyricsBilingualDisplayMode = uiSettings.lyricsBilingualDisplayMode,
                        swipeEnabled = uiSettings.miniPlayerSwipeEnabled,
                        leftSwipeAction = uiSettings.miniPlayerLeftSwipeAction,
                        rightSwipeAction = uiSettings.miniPlayerRightSwipeAction,
                        modifier = if (isLandscapeWindow) {
                            Modifier
                        } else {
                            Modifier.offset(x = contentOffsetX)
                        },
                    )
                }
            }
        }

        val snackbarBottomPadding = if (currentSong != null) {
            miniPlayerOverlayHeight(miniPlayerStyle) + HifiSpacing.xl
        } else {
            contentPadding.calculateBottomPadding() + HifiSpacing.xl
        }
        MicaSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = snackbarBottomPadding),
        )

        HomeOverlays(
            overlay = overlay,
            playlistStore = playlistStore,
            resolveSong = resolvePlaylistSong,
            onDismissActionMenu = {
                overlay = homeController.dismissActionMenu(overlay)
            },
            onSongMenuAction = ::onSongMenuAction,
            onArtistClick = ::openArtistBrowse,
            onAlbumClick = ::openAlbumBrowse,
            onDismissAddToPlaylist = {
                overlay = homeController.dismissAddToPlaylist(overlay)
            },
            onAddToPlaylistCreated = { message ->
                if (songMultiSelectActive) {
                    exitSongMultiSelect()
                }
                overlay = homeController.dismissAddToPlaylist(overlay)
                scope.launch { snackbarHostState.showSnackbar(message) }
            },
            onDismissCreatePlaylist = {
                overlay = homeController.dismissCreatePlaylistDialog(overlay)
            },
            onCreatePlaylist = ::createPlaylist,
            onDismissRenamePlaylist = {
                overlay = homeController.clearRenamePlaylist(overlay)
            },
            onRenamePlaylist = ::renamePlaylist,
            onConfirmDeleteSong = ::confirmDeleteSong,
            onDismissDeleteSong = {
                overlay = homeController.clearPendingDeleteSong(overlay)
            },
            onConfirmDeletePlaylist = ::confirmDeletePlaylist,
            onDismissDeletePlaylist = {
                overlay = homeController.clearPendingDeletePlaylist(overlay)
            },
        )

        coverSongPickerPlaylistId?.let { playlistId ->
            val playlist = playlistStore.playlistById(playlistId)
            if (playlist != null) {
                PlaylistCoverSongSheet(
                    songs = playlistStore.songsForPlaylist(playlistId, resolvePlaylistSong),
                    selectedSongId = playlist.coverSongId,
                    onSelect = { song ->
                        scope.launch {
                            PlaylistCoverImporter.clearCover(context, playlistId)
                            playlistStore.setCoverSong(playlistId, song.id)
                            coverSongPickerPlaylistId = null
                        }
                    },
                    onClear = {
                        scope.launch {
                            PlaylistCoverImporter.clearCover(context, playlistId)
                            playlistStore.clearCover(playlistId)
                            coverSongPickerPlaylistId = null
                        }
                    },
                    onDismiss = { coverSongPickerPlaylistId = null },
                )
            } else {
                coverSongPickerPlaylistId = null
            }
        }
    }
    }
}

@Composable
internal fun Modifier.homeDrawerSwipe(
    enabled: Boolean,
    drawerWidth: Dp,
    onProgressChange: (Float) -> Unit,
    onDragStarted: suspend () -> Float,
    onDragStopped: suspend (progress: Float, velocityPxPerSecond: Float) -> Unit,
): Modifier {
    val drawerWidthPx = with(LocalDensity.current) { drawerWidth.toPx() }.coerceAtLeast(1f)
    val currentDrawerWidthPx by rememberUpdatedState(drawerWidthPx)
    val currentOnProgressChange by rememberUpdatedState(onProgressChange)
    val currentOnDragStarted by rememberUpdatedState(onDragStarted)
    val currentOnDragStopped by rememberUpdatedState(onDragStopped)
    val gestureProgress = remember { mutableFloatStateOf(0f) }
    val draggableState = rememberDraggableState { deltaPx ->
        val updated =
            (gestureProgress.floatValue + deltaPx / currentDrawerWidthPx).coerceIn(0f, 1f)
        gestureProgress.floatValue = updated
        currentOnProgressChange(updated)
    }
    return draggable(
        state = draggableState,
        orientation = Orientation.Horizontal,
        enabled = enabled,
        onDragStarted = {
            gestureProgress.floatValue = currentOnDragStarted()
        },
        onDragStopped = { velocity ->
            currentOnDragStopped(gestureProgress.floatValue, velocity)
        },
    )
}

internal fun homeDrawerTargetOpen(
    progress: Float,
    velocityPxPerSecond: Float,
    velocityThresholdPxPerSecond: Float,
): Boolean = when {
    velocityPxPerSecond >= velocityThresholdPxPerSecond -> true
    velocityPxPerSecond <= -velocityThresholdPxPerSecond -> false
    else -> progress >= HomeDrawerSwipePositionThreshold
}

@Composable
private fun HomeLyricBoundaryScheduler(
    songId: String?,
    session: LyricsSession?,
    lineStartTimesMs: IntArray,
    positionMsProvider: () -> Int,
    isPlaying: Boolean,
    isBuffering: Boolean,
    playbackSpeed: Float,
    lyricsVisible: Boolean,
    hasVisibleWordSyncedLyrics: Boolean,
    effectiveLyricsOffsetMs: Int,
    syncPosition: () -> Unit,
) {
    val positionMs = if (lyricsVisible && isPlaying) positionMsProvider() else 0
    LaunchedEffect(
        songId,
        session,
        positionMs,
        isPlaying,
        isBuffering,
        playbackSpeed,
        lyricsVisible,
        hasVisibleWordSyncedLyrics,
        effectiveLyricsOffsetMs,
    ) {
        awaitNextHomeLyricBoundary(
            lineStartTimesMs = if (lyricsVisible) lineStartTimesMs else IntArray(0),
            positionMs = positionMs,
            playbackSpeed = playbackSpeed,
            isAdvancing = isPlaying && !isBuffering,
            syncPosition = syncPosition,
            effectiveOffsetMs = effectiveLyricsOffsetMs,
            maxPollIntervalMs = if (hasVisibleWordSyncedLyrics) 50L else 500L,
        )
    }
}

@Composable
private fun HomeLibraryStatsRowWithLyrics(
    model: LibraryStatsBarModel,
    session: LyricsSession?,
    effectiveLyricsOffsetMs: Int,
    positionMsProvider: () -> Int,
    positionRevisionProvider: () -> Long,
    isPlaying: Boolean,
    infoRowLyricsEnabled: Boolean,
    infoRowWordLyricsEnabled: Boolean,
    lyricSplitEnabled: Boolean,
    lyricsBilingualDisplayMode: LyricsBilingualDisplayMode,
    onSortClick: () -> Unit,
    onFolderModeClick: () -> Unit,
    onRescan: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onMultiSelectClick: () -> Unit,
    primaryTextAction: String?,
    onPrimaryTextActionClick: () -> Unit,
    secondaryTextAction: String?,
    secondaryTextActionEnabled: Boolean,
    onSecondaryTextActionClick: () -> Unit,
) {
    val active = infoRowLyricsEnabled && isPlaying
    val lyricsPositionMs = if (active) {
        LyricsTiming.effectivePositionMs(positionMsProvider(), effectiveLyricsOffsetMs)
    } else {
        0
    }
    val positionRevision = if (active) positionRevisionProvider() else 0L
    val activeLyricIndex = remember(session, lyricsPositionMs, active) {
        if (!active) -1 else session?.let {
            LyricsDisplayProjection.lyricIndexForPosition(it, lyricsPositionMs)
        } ?: -1
    }
    val activeLyricLine = session
        ?.takeIf { activeLyricIndex >= 0 }
        ?.lyrics
        ?.getOrNull(activeLyricIndex)
    val nextLyricLineTimeMs = session
        ?.lyrics
        ?.getOrNull(activeLyricIndex + 1)
        ?.timeMs
    val infoRowWordActive = active && infoRowWordLyricsEnabled
    val infoRowLyricText = remember(
        session,
        activeLyricIndex,
        active,
        infoRowWordActive,
        lyricSplitEnabled,
        lyricsBilingualDisplayMode,
    ) {
        if (!active || activeLyricIndex < 0) {
            null
        } else {
            session?.let {
                LyricsDisplayProjection.lyricLineText(
                    session = it,
                    index = activeLyricIndex,
                    display = LyricsDisplayOptions(
                        splitEnabled = lyricSplitEnabled,
                        bilingualMode = if (infoRowWordActive) {
                            LyricsBilingualDisplayMode.ORIGINAL
                        } else {
                            lyricsBilingualDisplayMode
                        },
                    ),
                )
            }
        }
    }
    val infoRowKaraokeLine = activeLyricLine?.takeIf {
        infoRowWordActive && it.cues.isNotEmpty()
    }
    LibraryStatsRow(
        model = model,
        lyricText = infoRowLyricText,
        karaokeLine = infoRowKaraokeLine,
        nextLyricLineTimeMs = nextLyricLineTimeMs,
        positionMs = lyricsPositionMs,
        positionRevision = positionRevision,
        isPlaying = isPlaying,
        onSortClick = onSortClick,
        onFolderModeClick = onFolderModeClick,
        onRescan = onRescan,
        onDeletePlaylist = onDeletePlaylist,
        onMultiSelectClick = onMultiSelectClick,
        primaryTextAction = primaryTextAction,
        onPrimaryTextActionClick = onPrimaryTextActionClick,
        secondaryTextAction = secondaryTextAction,
        secondaryTextActionEnabled = secondaryTextActionEnabled,
        onSecondaryTextActionClick = onSecondaryTextActionClick,
    )
}

@Composable
private fun HomeMiniPlayerWithLyrics(
    style: MiniPlayerStyle,
    song: Song,
    session: LyricsSession?,
    effectiveLyricsOffsetMs: Int,
    positionMsProvider: () -> Int,
    positionRevisionProvider: () -> Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onExpand: () -> Unit,
    onLongPress: () -> Unit,
    miniPlayerLyricsEnabled: Boolean,
    miniPlayerWordLyricsEnabled: Boolean,
    lyricSplitEnabled: Boolean,
    lyricsBilingualDisplayMode: LyricsBilingualDisplayMode,
    swipeEnabled: Boolean,
    leftSwipeAction: com.mica.music.data.MiniPlayerSwipeAction,
    rightSwipeAction: com.mica.music.data.MiniPlayerSwipeAction,
    modifier: Modifier = Modifier,
) {
    val active = miniPlayerLyricsEnabled && isPlaying
    val lyricsPositionMs = if (active) {
        LyricsTiming.effectivePositionMs(positionMsProvider(), effectiveLyricsOffsetMs)
    } else {
        0
    }
    val positionRevision = if (active) positionRevisionProvider() else 0L
    val activeLyricIndex = remember(session, lyricsPositionMs, active) {
        if (!active) -1 else session?.let {
            LyricsDisplayProjection.lyricIndexForPosition(it, lyricsPositionMs)
        } ?: -1
    }
    val activeLyricLine = session
        ?.takeIf { activeLyricIndex >= 0 }
        ?.lyrics
        ?.getOrNull(activeLyricIndex)
    val nextLyricLineTimeMs = session
        ?.lyrics
        ?.getOrNull(activeLyricIndex + 1)
        ?.timeMs
    val miniPlayerWordActive = active && miniPlayerWordLyricsEnabled
    val miniPlayerLyricText = remember(
        session,
        activeLyricIndex,
        active,
        miniPlayerWordActive,
        lyricSplitEnabled,
        lyricsBilingualDisplayMode,
    ) {
        if (!active || activeLyricIndex < 0) {
            null
        } else {
            session?.let {
                LyricsDisplayProjection.lyricLineText(
                    session = it,
                    index = activeLyricIndex,
                    display = LyricsDisplayOptions(
                        splitEnabled = lyricSplitEnabled,
                        bilingualMode = if (miniPlayerWordActive) {
                            LyricsBilingualDisplayMode.ORIGINAL
                        } else {
                            lyricsBilingualDisplayMode
                        },
                    ),
                )
            }
        }
    }
    val miniPlayerKaraokeLine = activeLyricLine?.takeIf {
        miniPlayerWordActive && it.cues.isNotEmpty()
    }
    MiniPlayer(
        style = style,
        song = song,
        isPlaying = isPlaying,
        positionMs = lyricsPositionMs,
        positionRevision = positionRevision,
        playbackSpeed = playbackSpeed,
        onPlayPause = onPlayPause,
        onPrevious = onPrevious,
        onNext = onNext,
        onExpand = onExpand,
        onLongPress = onLongPress,
        miniPlayerLyricsEnabled = miniPlayerLyricsEnabled,
        miniPlayerWordLyricsEnabled = miniPlayerWordLyricsEnabled,
        lyricSplitEnabled = lyricSplitEnabled,
        lyricsBilingualDisplayMode = lyricsBilingualDisplayMode,
        swipeEnabled = swipeEnabled,
        leftSwipeAction = leftSwipeAction,
        rightSwipeAction = rightSwipeAction,
        resolvedText = miniPlayerText(
            song = song,
            isPlaying = isPlaying,
            enabled = miniPlayerLyricsEnabled,
            lyricText = miniPlayerLyricText,
        ),
        karaokeLine = miniPlayerKaraokeLine,
        nextLyricLineTimeMs = nextLyricLineTimeMs,
        modifier = modifier,
    )
}
