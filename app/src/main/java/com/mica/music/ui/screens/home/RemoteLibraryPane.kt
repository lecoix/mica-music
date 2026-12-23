package com.mica.music.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mica.music.R
import com.mica.music.data.Song
import com.mica.music.data.SongListInfoVisibility
import com.mica.music.data.remote.RemoteSourceManager
import com.mica.music.ui.components.SongRow
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import kotlinx.coroutines.launch

@Composable
internal fun RemoteLibraryPane(
    songs: List<Song>,
    currentSongId: String?,
    isPlaying: Boolean,
    onQueueSongClick: (List<Song>, String) -> Unit,
    onSongOpenMenu: (Song) -> Unit,
    listState: LazyListState,
    selectionMode: Boolean = false,
    selectedSongIds: Set<String> = emptySet(),
    onSelectionToggle: (String) -> Unit = {},
    listBottomPadding: Dp,
    infoVisibility: SongListInfoVisibility = SongListInfoVisibility(),
    locateSongId: String? = null,
    locateRequestKey: Int = 0,
    onLocateConsumed: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    playerOverlayOpen: Boolean = false,
    browsing: Boolean,
    onBrowsingChange: (Boolean) -> Unit,
    browserBackRequestKey: Int,
    browserRefreshRequestKey: Int,
    onBrowserInfoActionsChange: (SmbBrowserInfoActions) -> Unit,
) {
    if (browsing) {
        SmbBrowserPane(
            onPlay = onQueueSongClick,
            bottomPadding = listBottomPadding,
            onBack = { onBrowsingChange(false) },
            modifier = modifier,
            playerOverlayOpen = playerOverlayOpen,
            backRequestKey = browserBackRequestKey,
            refreshRequestKey = browserRefreshRequestKey,
            onInfoActionsChange = onBrowserInfoActionsChange,
        )
        return
    }
    LaunchedEffect(locateRequestKey, locateSongId) {
        if (locateRequestKey > 0 && locateSongId != null) {
            val targetIndex = songs.indexOfFirst { it.id == locateSongId }
            if (targetIndex >= 0) {
                listState.animateScrollToItem(targetIndex)
            }
            onLocateConsumed(locateRequestKey)
        }
    }

    Column(modifier.fillMaxSize()) {
        val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.mica.music.MicaApp
        SmbFolderLoadingStatus(app.smbFolderLibraryLoader)
        RemoteSourceSyncStatusBar(app.remoteSourceManager)
        Box(Modifier.weight(1f)) {
            when {
                songs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                        modifier = Modifier.padding(HifiSpacing.xl),
                    ) {
                        Text(
                            text = stringResource(R.string.remote_empty_title),
                            style = MicaTheme.typography.bodyLg,
                            color = MicaTheme.colors.textPrimary,
                        )
                        Text(
                            text = stringResource(R.string.remote_empty_hint),
                            style = MicaTheme.typography.bodySm,
                            color = MicaTheme.colors.textTertiary,
                        )
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = listBottomPadding),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(
                        items = songs,
                        key = { song -> song.id },
                    ) { song ->
                        val isCurrent = currentSongId == song.id
                        SongRow(
                            song = song,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            selectionMode = selectionMode,
                            isSelected = song.id in selectedSongIds,
                            onClick = {
                                if (selectionMode) {
                                    onSelectionToggle(song.id)
                                } else {
                                    onQueueSongClick(songs, song.id)
                                }
                            },
                            onLongClick = if (selectionMode) null else ({ onSongOpenMenu(song) }),
                            infoVisibility = infoVisibility,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteSourceSyncStatusBar(manager: RemoteSourceManager) {
    val statuses by manager.syncStatuses.collectAsState()
    val active = statuses.values.firstOrNull { it.active } ?: return
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            text = stringResource(
                R.string.remote_sync_status,
                active.displayName,
                active.phase.ifBlank { stringResource(R.string.remote_sync_in_progress) },
            ),
            style = MicaTheme.typography.bodySm,
            color = MicaTheme.colors.textSecondary,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
        )
        TextButton(
            onClick = { scope.launch { manager.cancelSync(active.sourceInstanceId) } },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_stop)) }
    }
}
