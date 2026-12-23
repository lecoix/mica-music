package com.mica.music.ui.screens.home

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.PlaylistStore
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.Song
import com.mica.music.ui.components.AddToPlaylistSheet
import com.mica.music.ui.components.MicaConfirmDialog
import com.mica.music.ui.components.MicaTextInputDialog
import com.mica.music.ui.components.SongActionMenuSheet
import com.mica.music.ui.components.SongMenuAction
import com.mica.music.util.MetadataSentinels

@Composable
internal fun HomeOverlays(
    overlay: HomeOverlayState,
    playlistStore: PlaylistStore,
    resolveSong: (String) -> Song?,
    onDismissActionMenu: () -> Unit,
    onSongMenuAction: (SongMenuAction, Song) -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (AlbumBrowseKey) -> Unit,
    onDismissAddToPlaylist: () -> Unit,
    onAddToPlaylistCreated: (String) -> Unit,
    onDismissCreatePlaylist: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDismissRenamePlaylist: () -> Unit,
    onRenamePlaylist: (String) -> Unit,
    onConfirmDeleteSong: (Song) -> Unit,
    onDismissDeleteSong: () -> Unit,
    onConfirmDeletePlaylist: (String) -> Unit,
    onDismissDeletePlaylist: () -> Unit,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    overlay.actionMenuSong?.let { song ->
        SongActionMenuSheet(
            song = song,
            onDismiss = onDismissActionMenu,
            fromPlaylistId = overlay.actionMenuPlaylistId,
            onAction = { onSongMenuAction(it, song) },
            onArtistClick = { artistName ->
                onArtistClick(artistName)
                onDismissActionMenu()
            },
            onAlbumClick = { albumKey ->
                onAlbumClick(albumKey)
                onDismissActionMenu()
            },
            showFileActions = !song.isRemote && !song.isTransient,
            landscape = landscape,
        )
    }

    overlay.addToPlaylistSongs?.let { songs ->
        AddToPlaylistSheet(
            songs = songs,
            playlistStore = playlistStore,
            addAsCustomOrder = overlay.addToPlaylistAsCustomOrder,
            resolveSong = resolveSong,
            onDismiss = onDismissAddToPlaylist,
            onCreated = onAddToPlaylistCreated,
            landscape = landscape,
        )
    }

    MicaTextInputDialog(
        visible = overlay.showCreatePlaylistDialog,
        title = stringResource(R.string.drawer_item_new_playlist),
        hint = stringResource(R.string.playlist_name_hint),
        confirmLabel = stringResource(R.string.playlist_create_confirm),
        onConfirm = onCreatePlaylist,
        onDismiss = onDismissCreatePlaylist,
    )

    overlay.renamePlaylistId?.let { playlistId ->
        val playlist = playlistStore.playlistById(playlistId)
        MicaTextInputDialog(
            visible = playlist != null,
            title = stringResource(R.string.playlist_rename_title),
            hint = stringResource(R.string.playlist_name_hint),
            initialValue = playlist?.name.orEmpty(),
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = onRenamePlaylist,
            onDismiss = onDismissRenamePlaylist,
        )
    }

    overlay.pendingDeleteSong?.let { song ->
        MicaConfirmDialog(
            visible = true,
            title = stringResource(R.string.song_menu_delete_track),
            message = stringResource(R.string.confirm_delete_song_message, MetadataSentinels.displayTitle(song.title)),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = { onConfirmDeleteSong(song) },
            onDismiss = onDismissDeleteSong,
        )
    }

    overlay.pendingDeletePlaylistId?.let { playlistId ->
        val playlistName = playlistStore.playlistById(playlistId)?.name
            ?: stringResource(R.string.playlist_default_name)
        MicaConfirmDialog(
            visible = true,
            title = stringResource(R.string.playlist_action_delete),
            message = stringResource(R.string.confirm_delete_playlist_message, playlistName),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = { onConfirmDeletePlaylist(playlistId) },
            onDismiss = onDismissDeletePlaylist,
        )
    }
}
