package com.mica.music.ui.screens.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mica.music.MicaApp
import com.mica.music.R
import com.mica.music.data.Song
import com.mica.music.data.remote.RemoteSourceType
import com.mica.music.data.remote.toPlaybackSong
import com.mica.music.data.remote.smb.*
import com.mica.music.ui.theme.MicaTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Folder rows never mount artwork/lyrics loaders. Only explicit selection reaches persistence. */
@Composable
internal fun SmbBrowserPane(
    onPlay: (List<Song>, String) -> Unit,
    bottomPadding: Dp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialSourceId: String? = null,
    playerOverlayOpen: Boolean = false,
    backRequestKey: Int = 0,
    refreshRequestKey: Int = 0,
    onInfoActionsChange: (SmbBrowserInfoActions) -> Unit = {},
) {
    val app = LocalContext.current.applicationContext as MicaApp
    val browser = remember(app) { SmbDirectoryBrowser(app.remoteCatalogRepository, app.remoteCredentialStore) }
    SmbBrowserContent(
        repo = app.remoteCatalogRepository,
        playlists = app.playlistStore,
        browser = browser,
        onPlay = onPlay,
        bottomPadding = bottomPadding,
        onBack = onBack,
        modifier = modifier,
        initialSourceId = initialSourceId,
        playerOverlayOpen = playerOverlayOpen,
        folderLoader = app.smbFolderLibraryLoader,
        backRequestKey = backRequestKey,
        refreshRequestKey = refreshRequestKey,
        onInfoActionsChange = onInfoActionsChange,
    )
}

internal data class SmbBrowserInfoActions(
    val backLabelRes: Int = R.string.smb_back_to_remote,
    val showRefresh: Boolean = false,
    val refreshEnabled: Boolean = false,
)

@Composable
internal fun SmbBrowserContent(
    repo: com.mica.music.data.remote.RemoteCatalogRepository,
    playlists: com.mica.music.data.PlaylistStore,
    browser: SmbDirectoryBrowser,
    onPlay: (List<Song>, String) -> Unit,
    bottomPadding: Dp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialSourceId: String? = null,
    playerOverlayOpen: Boolean = false,
    folderIndexer: SmbFolderLibraryIndexer? = null,
    folderLoader: SmbFolderLibraryLoader? = null,
    backRequestKey: Int = 0,
    refreshRequestKey: Int = 0,
    onInfoActionsChange: (SmbBrowserInfoActions) -> Unit = {},
) {
    val context = LocalContext.current
    val sources by remember(repo) { repo.observeSources() }.collectAsState(emptyList())
    var sourceId by rememberSaveable { mutableStateOf(initialSourceId) }
    var path by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember(sourceId, path) { mutableStateOf(emptySet<String>()) }
    var choosing by remember { mutableStateOf(false) }
    var selectionRevision by remember { mutableIntStateOf(0) }
    var actionBusy by remember { mutableStateOf(false) }
    val loading by (folderLoader?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow(SmbFolderLoadingState()) }).collectAsState()
    val busy = actionBusy || (loading.active && !loading.entriesReady)
    var pendingImport by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(loading.requestId, loading.entriesReady, pendingImport) {
        if (pendingImport == loading.requestId && loading.entriesReady) {
            pendingImport = null
            onBack()
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    var newPlaylistName by remember { mutableStateOf("") }
    var folderScopes by remember { mutableStateOf(emptyList<SmbFolderScope>()) }
    var libraryRevision by remember { mutableIntStateOf(0) }
    var choosingLibraryMode by remember { mutableStateOf(false) }
    var includeSubdirectories by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val owner = remember(browser, sourceId, context) {
        SmbBrowseOwner(
            publish = { snapshot, action -> repo.publishIfCurrent(snapshot.token, action) },
            fetch = browser::list,
            context = context,
        )
    }
    val state by owner.state.collectAsState()
    val snapshot = state.snapshot
    val source = sources.firstOrNull { it.id == sourceId && it.enabled }
    val currentFolderScope = folderScopes.firstOrNull { it.relativeDirectory == path }
    val scrollPositions = remember { mutableMapOf<String, Pair<Int, Int>>() }
    val scrollKey = "$sourceId/$path"
    val initialScroll = scrollPositions[scrollKey]
    val listState = key(scrollKey) { rememberLazyListState(initialScroll?.first ?: 0, initialScroll?.second ?: 0) }
    DisposableEffect(owner) { onDispose { owner.close() } }
    DisposableEffect(scrollKey) { onDispose {
        if (scrollPositions.size >= 32) scrollPositions.remove(scrollPositions.keys.first())
        scrollPositions[scrollKey] = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
    } }
    LaunchedEffect(sourceId, libraryRevision) {
        folderScopes = sourceId?.let { repo.smbFolderScopes(it) }.orEmpty()
    }
    LaunchedEffect(source, path, refresh) {
        selected = emptySet()
        choosing = false
        choosingLibraryMode = false
        if (source != null) owner.load(source.id, path)
    }
    fun back() {
        choosing = false
        choosingLibraryMode = false
        when {
            path.isNotEmpty() -> path = path.substringBeforeLast('/', "")
            sourceId != null -> sourceId = null
            else -> onBack()
        }
    }
    LaunchedEffect(sourceId, path, state.loading, busy) {
        onInfoActionsChange(
            SmbBrowserInfoActions(
                backLabelRes = if (sourceId == null) R.string.smb_back_to_remote else R.string.smb_back_up,
                showRefresh = source != null,
                refreshEnabled = source != null && !state.loading && !busy,
            ),
        )
    }
    LaunchedEffect(backRequestKey) {
        if (backRequestKey > 0 && !busy) back()
    }
    LaunchedEffect(refreshRequestKey) {
        if (refreshRequestKey > 0 && source != null && !state.loading && !busy) refresh++
    }
    BackHandler(enabled = !playerOverlayOpen && !busy) { back() }

    fun play(all: Boolean, targetPath: String? = null) {
        val captured = snapshot ?: return
        if (!owner.isCurrent(captured) || busy) return
        val tracks = captured.entries.mapNotNull { it.track }.filter { all || it.ref.opaqueTrackId == targetPath }
        if (tracks.isEmpty()) return
        actionBusy = true
        scope.launch {
            try {
                var played = false
                if (repo.registerSelectedTracks(captured.token, tracks)) {
                    val songs = tracks.map { it.toPlaybackSong() }
                    repo.publishIfCurrent(captured.token) {
                        if (owner.isCurrent(captured)) {
                            onPlay(songs, songs.first().id)
                            played = true
                        }
                    }
                }
                if (!played) message = context.getString(R.string.smb_error_changed_retry)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message = context.getString(R.string.smb_error_save_playback_retry)
            } finally { actionBusy = false }
        }
    }

    fun indexCurrentFolder(includeChildren: Boolean) {
        val activeSource = source ?: return
        if (busy || state.loading) return
        if (folderLoader != null) {
            val directory = path
            actionBusy = true
            scope.launch {
                try {
                    pendingImport = folderLoader.start(activeSource.id, directory, includeChildren)
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    message = context.getString(R.string.smb_error_index_failed)
                } finally {
                    actionBusy = false
                    choosingLibraryMode = false
                }
            }
            return
        }
        val indexer = folderIndexer ?: return
        val refreshing = currentFolderScope?.includeSubdirectories == includeChildren
        actionBusy = true
        scope.launch {
            try {
                val result = indexer.index(
                    sourceId = activeSource.id,
                    directory = path,
                    includeSubdirectories = includeChildren,
                )
                message = when {
                    result.published && refreshing -> context.resources.getQuantityString(
                        R.plurals.smb_library_refreshed,
                        result.trackCount,
                        result.trackCount,
                    )
                    result.published -> context.resources.getQuantityString(
                        R.plurals.smb_library_added,
                        result.trackCount,
                        result.trackCount,
                    )
                    !result.complete -> context.getString(R.string.smb_error_incomplete_listing)
                    else -> context.getString(R.string.smb_error_connection_changed)
                }
                if (result.published) libraryRevision++
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message = context.getString(R.string.smb_error_index_failed)
            } finally {
                actionBusy = false
                choosingLibraryMode = false
            }
        }
    }

    fun removeCurrentFolderScope() {
        val activeSource = source ?: return
        val managed = currentFolderScope ?: return
        if (busy) return
        actionBusy = true
        scope.launch {
            try {
                val removed = repo.removeSmbFolderScope(activeSource.id, managed.id)
                message = context.getString(
                    if (removed) R.string.smb_removed_folder_scope else R.string.smb_folder_scope_changed,
                )
                if (removed) libraryRevision++
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message = context.getString(R.string.smb_error_remove_retry)
            } finally {
                actionBusy = false
            }
        }
    }

    suspend fun addToPlaylist(id: String, revision: Int) {
        val captured = snapshot ?: return
        if (!owner.isCurrent(captured)) return
        val tracks = captured.entries.mapNotNull { it.track }.filter { it.ref.opaqueTrackId in selected }
        if (tracks.isEmpty()) return
        actionBusy = true
        try {
            val success = playlists.addRemoteSongsToPlaylist(id, tracks, captured.token, repo, revision)
            message = if (success) {
                context.resources.getQuantityString(
                    R.plurals.smb_playlist_added_count,
                    tracks.size,
                    tracks.size,
                )
            } else {
                context.getString(R.string.smb_playlist_changed_retry)
            }
            choosing = false
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            message = context.getString(R.string.smb_playlist_add_failed)
        } finally { actionBusy = false }
    }

    Column(modifier.fillMaxSize()) {
        if (folderLoader != null) SmbFolderLoadingStatus(folderLoader)
        if (sourceId == null) {
            Text(stringResource(R.string.smb_connections_title), style = MicaTheme.typography.titleMd, modifier = Modifier.padding(16.dp))
            Text(stringResource(R.string.smb_connections_desc),
                style = MicaTheme.typography.bodySm, modifier = Modifier.padding(horizontal = 16.dp))
            val smbSources = sources.filter { it.type == RemoteSourceType.SMB }
            if (smbSources.isEmpty()) Text(stringResource(R.string.smb_connections_empty), modifier = Modifier.padding(16.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = bottomPadding)) {
                items(smbSources, key = { it.id }) { item ->
                    Column(Modifier.fillMaxWidth().clickable(enabled = item.enabled) { sourceId = item.id; path = "" }
                        .heightIn(min = 64.dp).padding(16.dp)) {
                        Text(item.displayName, style = MicaTheme.typography.bodyLg)
                        Text(
                            stringResource(if (item.enabled) R.string.smb_browse_folder_subtitle else R.string.smb_source_disabled),
                            style = MicaTheme.typography.bodySm,
                        )
                    }
                }
            }
        } else if (source == null) {
            Text(stringResource(R.string.smb_source_unavailable), modifier = Modifier.padding(16.dp))
        } else {
            Text("${source.displayName} / $path", style = MicaTheme.typography.bodyLg,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(16.dp))
            if (state.loading) Text(stringResource(R.string.smb_loading_folder), modifier = Modifier.padding(horizontal = 16.dp))
            state.error?.let { Text(it, modifier = Modifier.padding(horizontal = 16.dp)) }
            if (snapshot != null && !snapshot.complete) Text(stringResource(R.string.smb_folder_truncated),
                modifier = Modifier.padding(horizontal = 16.dp))
            Row {
                TextButton(onClick = { play(true) }, enabled = snapshot?.complete == true && !state.loading && !busy) { Text(stringResource(R.string.smb_action_play_folder)) }
                TextButton(onClick = { selected = snapshot?.entries?.mapNotNull { it.track?.ref?.opaqueTrackId }?.toSet().orEmpty() },
                    enabled = snapshot?.complete == true && !state.loading && !busy) { Text(stringResource(R.string.smb_action_select_all_level)) }
            }
            if (folderIndexer != null || folderLoader != null) {
                if (currentFolderScope == null) {
                    TextButton(
                        onClick = {
                            includeSubdirectories = false
                            choosingLibraryMode = true
                        },
                        enabled = !state.loading && !busy,
                    ) { Text(stringResource(R.string.smb_action_add_to_library)) }
                } else {
                    Text(
                        text = stringResource(
                            if (currentFolderScope.includeSubdirectories) {
                                R.string.smb_indexed_with_subdirs
                            } else {
                                R.string.smb_indexed_current_only
                            },
                        ),
                        style = MicaTheme.typography.bodySm,
                        color = MicaTheme.colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Row {
                        TextButton(
                            onClick = { indexCurrentFolder(currentFolderScope.includeSubdirectories) },
                            enabled = !state.loading && !busy,
                        ) { Text(stringResource(R.string.smb_action_refresh_library)) }
                        TextButton(
                            onClick = ::removeCurrentFolderScope,
                            enabled = !busy,
                        ) { Text(stringResource(R.string.smb_action_remove_from_library)) }
                    }
                }
            }
            if (selected.isNotEmpty()) Row {
                TextButton(onClick = { selectionRevision = playlists.revision; choosing = true }, enabled = !busy && !state.loading) {
                    Text(pluralStringResource(R.plurals.smb_action_add_selected_to_playlist, selected.size, selected.size))
                }
                TextButton(onClick = { selected = emptySet() }, enabled = !busy) { Text(stringResource(R.string.smb_action_clear_selection)) }
            }
            message?.let { Text(it, modifier = Modifier.padding(horizontal = 16.dp)) }
            if (snapshot?.entries?.isEmpty() == true && !state.loading && state.error == null) Text(stringResource(R.string.smb_folder_empty), modifier = Modifier.padding(16.dp))
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = bottomPadding), modifier = Modifier.weight(1f)) {
                items(snapshot?.entries.orEmpty(), key = { it.path }) { entry ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = !state.loading && !busy) {
                        if (entry.directory) path = entry.path else play(false, entry.path)
                    }.padding(start = 16.dp, end = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(entry.name, style = MicaTheme.typography.bodyLg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (entry.directory) stringResource(R.string.smb_entry_folder) else "${entry.track?.suffix?.uppercase()} · —",
                                style = MicaTheme.typography.bodySm, color = MicaTheme.colors.textSecondary)
                        }
                        val selectCd = stringResource(R.string.cd_smb_select_entry, entry.name)
                        if (!entry.directory) Checkbox(checked = entry.path in selected, enabled = !state.loading && !busy,
                            modifier = Modifier.semantics { contentDescription = selectCd },
                            onCheckedChange = { checked -> selected = if (checked) selected + entry.path else selected - entry.path })
                    }
                }
            }
        }
    }
    if (choosing) AlertDialog(
        onDismissRequest = { if (!busy) choosing = false }, shape = RectangleShape,
        title = { Text(stringResource(R.string.smb_add_to_playlist_title)) },
        text = {
            Column(Modifier.width(240.dp)) {
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(playlists.playlists, key = { it.id }) { playlist ->
                        TextButton(enabled = !busy, onClick = { scope.launch { addToPlaylist(playlist.id, selectionRevision) } }) { Text(playlist.name) }
                    }
                }
                val newPlaylistLabel = stringResource(R.string.smb_new_playlist_name_label)
                Text(newPlaylistLabel, style = MicaTheme.typography.bodySm)
                OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it },
                    modifier = Modifier.width(240.dp).semantics { contentDescription = newPlaylistLabel },
                    enabled = !busy, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = !busy && newPlaylistName.isNotBlank(), onClick = {
            scope.launch {
                actionBusy = true
                try {
                    val playlist = playlists.createPlaylist(newPlaylistName)
                    addToPlaylist(playlist.id, playlists.revision)
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    message = context.getString(R.string.playlist_create_failed)
                } finally { actionBusy = false }
            }
        }) { Text(stringResource(R.string.playlist_create_and_add)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { choosing = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
    if (choosingLibraryMode) AlertDialog(
        onDismissRequest = { if (!busy) choosingLibraryMode = false },
        shape = RectangleShape,
        title = { Text(stringResource(R.string.smb_add_folder_dialog_title)) },
        text = {
            Column(Modifier.width(260.dp)) {
                Text(
                    stringResource(R.string.smb_add_folder_dialog_desc),
                    style = MicaTheme.typography.bodySm,
                    color = MicaTheme.colors.textSecondary,
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(enabled = !busy) { includeSubdirectories = !includeSubdirectories },
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = includeSubdirectories,
                        onCheckedChange = { includeSubdirectories = it },
                        enabled = !busy,
                    )
                    Text(stringResource(R.string.smb_include_subfolders))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = { indexCurrentFolder(includeSubdirectories) },
            ) { Text(stringResource(R.string.smb_action_add_to_library)) }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = { choosingLibraryMode = false },
            ) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
