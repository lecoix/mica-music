package com.mica.music.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import com.mica.music.R
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.data.SongListInfoVisibility
import com.mica.music.data.SongSortField
import com.mica.music.ui.components.PlaylistSongListPanel
import com.mica.music.ui.components.EmptyStatePresets
import com.mica.music.ui.screens.home.HomeShellStateHolder
import com.mica.music.ui.theme.MicaTheme

@Composable
internal fun HomePlaylistContent(
    playlistId: String,
    playlistStore: PlaylistStore,
    library: MusicLibrary,
    shell: HomeShellStateHolder,
    currentSongId: String?,
    isPlaying: Boolean,
    onQueueSongs: (List<Song>) -> Unit,
    onSongClick: (String) -> Unit,
    onSongOpenMenu: (Song) -> Unit,
    onMoveSong: (Int, Int) -> Unit,
    listBottomPadding: Dp = 0.dp,
    infoVisibility: SongListInfoVisibility = SongListInfoVisibility(),
    modifier: Modifier = Modifier,
) {
    val playlist = playlistStore.playlists.find { it.id == playlistId }
    if (playlist == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.playlist_not_found),
                style = MicaTheme.typography.bodyMd,
                color = MicaTheme.colors.textTertiary,
            )
        }
        return
    }

    if (
        library.isLoadingCachedLibrary &&
        library.songs.isEmpty() &&
        playlist.songIds.none(shell::hasRemoteSong)
    ) {
        EmptyStatePresets.Scanning(progressLabel = stringResource(R.string.home_loading_cached_library))
        return
    }

    val songs = remember(playlist, shell, playlistStore.revision) {
        playlistStore.songsForPlaylist(playlistId, shell::resolvePlaylistSong)
    }

    if (songs.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.playlist_empty_hint),
                style = MicaTheme.typography.bodyMd,
                color = MicaTheme.colors.textTertiary,
            )
        }
        return
    }

    PlaylistSongListPanel(
        songs = songs,
        customOrder = playlist.sortField == SongSortField.CUSTOM,
        library = library,
        currentSongId = currentSongId,
        isPlaying = isPlaying,
        onSongClick = { songId ->
            onQueueSongs(songs)
            onSongClick(songId)
        },
        onSongOpenMenu = onSongOpenMenu,
        onMoveSong = onMoveSong,
        sortField = playlist.sortField,
        sortDirection = playlist.sortDirection,
        emptyMessage = stringResource(R.string.stats_playlist_empty),
        listBottomPadding = listBottomPadding,
        infoVisibility = infoVisibility,
        modifier = modifier,
    )
}
