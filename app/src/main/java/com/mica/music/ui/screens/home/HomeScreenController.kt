package com.mica.music.ui.screens.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.mica.music.R
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.ui.components.SongMenuAction
import com.mica.music.actions.DeleteSongResult
import com.mica.music.actions.deleteSongEverywhere
import com.mica.music.actions.openSongInTagEditor
import com.mica.music.actions.shareSong

data class HomeOverlayState(
    val actionMenuSong: Song? = null,
    val actionMenuPlaylistId: String? = null,
    val addToPlaylistSongs: List<Song>? = null,
    val addToPlaylistAsCustomOrder: Boolean = false,
    val pendingDeleteSong: Song? = null,
    val pendingDeletePlaylistId: String? = null,
    val renamePlaylistId: String? = null,
    val showCreatePlaylistDialog: Boolean = false,
)

data class SongMenuActionOutcome(
    val overlay: HomeOverlayState? = null,
    val snackbarMessage: String? = null,
    val snackbarIsError: Boolean = false,
    val openSongDetailId: String? = null,
    val insertPlayNext: Song? = null,
)

data class PlaylistDeleteOutcome(
    val snackbarMessage: String,
    val section: HomeSection? = null,
    val activePlaylistId: String? = null,
)

data class CreatePlaylistOutcome(
    val section: HomeSection? = null,
    val activePlaylistId: String? = null,
    val snackbarMessage: String? = null,
)

class HomeScreenController(
    private val library: MusicLibrary,
    private val playlistStore: PlaylistStore,
) {
    fun openActionMenu(
        overlay: HomeOverlayState,
        song: Song,
        playlistId: String? = null,
    ): HomeOverlayState =
        overlay.copy(
            actionMenuSong = song,
            actionMenuPlaylistId = playlistId,
        )

    fun dismissActionMenu(overlay: HomeOverlayState): HomeOverlayState =
        overlay.copy(
            actionMenuSong = null,
            actionMenuPlaylistId = null,
        )

    suspend fun handleSongMenuAction(
        context: Context,
        overlay: HomeOverlayState,
        action: SongMenuAction,
        song: Song,
    ): SongMenuActionOutcome {
        val fromPlaylistId = overlay.actionMenuPlaylistId
        return when (action) {
            SongMenuAction.AddToPlaylist -> SongMenuActionOutcome(
                overlay = dismissActionMenu(overlay).copy(addToPlaylistSongs = listOf(song)),
            )
            SongMenuAction.PlayNext -> SongMenuActionOutcome(
                overlay = dismissActionMenu(overlay),
                insertPlayNext = if (song.isRemote) song else library.songById(song.id),
            )
            SongMenuAction.Share -> SongMenuActionOutcome(
                snackbarIsError = true,
                overlay = dismissActionMenu(overlay),
                snackbarMessage = if (shareSong(context, song)) {
                    null
                } else {
                    context.getString(R.string.home_share_song_failed)
                },
            )
            SongMenuAction.EditTags -> SongMenuActionOutcome(
                snackbarIsError = true,
                overlay = dismissActionMenu(overlay),
                snackbarMessage = if (openSongInTagEditor(context, song)) {
                    null
                } else {
                    context.getString(R.string.home_tag_editor_not_found)
                },
            )
            SongMenuAction.SongInfo -> SongMenuActionOutcome(
                overlay = dismissActionMenu(overlay),
                openSongDetailId = song.id,
            )
            SongMenuAction.LyricsOffset -> SongMenuActionOutcome(
                overlay = dismissActionMenu(overlay),
            )
            SongMenuAction.RemoveFromPlaylist -> {
                val removed = fromPlaylistId != null &&
                    playlistStore.removeSongFromPlaylist(fromPlaylistId, song.id)
                SongMenuActionOutcome(
                    overlay = dismissActionMenu(overlay),
                    snackbarMessage = if (removed) {
                        context.getString(R.string.home_removed_from_playlist)
                    } else {
                        null
                    },
                )
            }
            SongMenuAction.Delete -> SongMenuActionOutcome(
                overlay = dismissActionMenu(overlay).copy(pendingDeleteSong = song),
            )
        }
    }

    fun requestDeleteSong(overlay: HomeOverlayState, song: Song): HomeOverlayState =
        overlay.copy(pendingDeleteSong = song)

    fun clearPendingDeleteSong(overlay: HomeOverlayState): HomeOverlayState =
        overlay.copy(pendingDeleteSong = null)

    fun requestDeletePlaylist(overlay: HomeOverlayState, playlistId: String): HomeOverlayState =
        overlay.copy(pendingDeletePlaylistId = playlistId)

    fun clearPendingDeletePlaylist(overlay: HomeOverlayState): HomeOverlayState =
        overlay.copy(pendingDeletePlaylistId = null)

    fun requestRenamePlaylist(overlay: HomeOverlayState, playlistId: String): HomeOverlayState =
        overlay.copy(renamePlaylistId = playlistId)

    fun clearRenamePlaylist(overlay: HomeOverlayState): HomeOverlayState =
        overlay.copy(renamePlaylistId = null)

    fun showCreatePlaylistDialog(overlay: HomeOverlayState): HomeOverlayState =
        overlay.copy(showCreatePlaylistDialog = true)

    fun dismissCreatePlaylistDialog(overlay: HomeOverlayState): HomeOverlayState =
        overlay.copy(showCreatePlaylistDialog = false)

    fun dismissAddToPlaylist(overlay: HomeOverlayState): HomeOverlayState =
        overlay.copy(addToPlaylistSongs = null, addToPlaylistAsCustomOrder = false)

    suspend fun deleteSong(
        context: Context,
        song: Song,
        removeFromQueue: (songId: String) -> Boolean,
    ): DeleteSongResult =
        deleteSongEverywhere(
            context = context,
            song = song,
            target = library.deletionTarget(song),
            removeFromLibrary = library::removeSongFromLibrary,
            removeFromAllPlaylists = playlistStore::removeSongFromAllPlaylists,
            removeFromQueue = removeFromQueue,
            enqueuePlaylistCleanupFollowup = library::enqueueManualDeletePlaylistCleanup,
            removeFromLibraryWithFollowup = library::removeSongFromLibraryWithFollowup,
            acknowledgePlaylistCleanupFollowup = library::acknowledgeFollowupOutbox,
        )

    suspend fun deletePlaylist(
        context: Context,
        playlistId: String,
        section: HomeSection,
        activePlaylistId: String?,
    ): PlaylistDeleteOutcome {
        val name = playlistStore.playlistById(playlistId)?.name
            ?: context.getString(R.string.playlist_default_name)
        playlistStore.deletePlaylist(playlistId)
        val message = context.getString(R.string.playlist_deleted_toast, name)
        return if (section == HomeSection.Playlist && activePlaylistId == playlistId) {
            PlaylistDeleteOutcome(
                snackbarMessage = message,
                section = HomeSection.Songs,
                activePlaylistId = null,
            )
        } else {
            PlaylistDeleteOutcome(snackbarMessage = message)
        }
    }

    suspend fun createPlaylist(context: Context, name: String): CreatePlaylistOutcome =
        runCatching { playlistStore.createPlaylist(name) }
            .fold(
                onSuccess = { playlist ->
                    CreatePlaylistOutcome(
                        section = HomeSection.Playlist,
                        activePlaylistId = playlist.id,
                    )
                },
                onFailure = { error ->
                    CreatePlaylistOutcome(
                        snackbarMessage = error.message
                            ?: context.getString(R.string.playlist_create_failed_short),
                    )
                },
            )
}

@Composable
fun rememberHomeScreenController(
    library: MusicLibrary,
    playlistStore: PlaylistStore,
): HomeScreenController = remember(library, playlistStore) {
    HomeScreenController(library, playlistStore)
}
