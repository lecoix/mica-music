package com.mica.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.PlaylistRemove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mica.music.R
import com.mica.music.imaging.CoverDecodeTarget
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.ArtistNames
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.data.UserPlaylist
import com.mica.music.ui.theme.HifiPalette
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.ui.theme.coverColor
import com.mica.music.util.MetadataSentinels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class SongMenuAction {
    AddToPlaylist,
    PlayNext,
    Share,
    EditTags,
    SongInfo,
    LyricsOffset,
    RemoveFromPlaylist,
    Delete,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongActionMenuSheet(
    song: Song,
    onDismiss: () -> Unit,
    onAction: (SongMenuAction) -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (AlbumBrowseKey) -> Unit,
    fromPlaylistId: String? = null,
    showSleepTimer: Boolean = false,
    sleepTimerLabel: String = stringResource(R.string.sleep_timer_menu_title),
    onSleepTimerClick: (() -> Unit)? = null,
    showPlaybackTuning: Boolean = false,
    playbackTuningLabel: String = stringResource(R.string.tuning_title),
    onPlaybackTuningClick: (() -> Unit)? = null,
    showLyricsOffset: Boolean = false,
    showLibraryActions: Boolean = true,
    showFileActions: Boolean = true,
    landscape: Boolean = false,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = MicaTheme.colors.isDark
    val sheetBackground = if (isDark) HifiPalette.MicaFogDarkEnd else HifiPalette.MicaFogStart
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.72f

    if (landscape) {
        PlayerSidePanel(
            onDismiss = onDismiss,
            containerColor = sheetBackground,
            scrimColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.28f),
            paneTitle = stringResource(R.string.song_menu_pane_title),
        ) {
            LandscapeSongActionMenu(
                song = song,
                onDismiss = onDismiss,
                onAction = onAction,
                onArtistClick = onArtistClick,
                onAlbumClick = onAlbumClick,
                fromPlaylistId = fromPlaylistId,
                showSleepTimer = showSleepTimer,
                sleepTimerLabel = sleepTimerLabel,
                onSleepTimerClick = onSleepTimerClick,
                showPlaybackTuning = showPlaybackTuning,
                playbackTuningLabel = playbackTuningLabel,
                onPlaybackTuningClick = onPlaybackTuningClick,
                showLyricsOffset = showLyricsOffset,
                showLibraryActions = showLibraryActions,
                showFileActions = showFileActions,
            )
        }
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBackground,
        scrimColor = Color.Black.copy(alpha = if (isDark) 0.72f else 0.45f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(bottom = HifiSpacing.xl),
        ) {
            SongMenuHeader(
                song = song,
                onArtistClick = onArtistClick,
                onAlbumClick = onAlbumClick,
            )
            HorizontalDivider(color = MicaTheme.colors.divider, thickness = HifiSize.dividerHairline)
            if (showLibraryActions) {
            SongMenuItem(
                icon = Icons.Outlined.PlaylistAdd,
                label = stringResource(R.string.song_menu_add_to_playlist),
                onClick = { onAction(SongMenuAction.AddToPlaylist) },
            )
            SongMenuItem(
                icon = Icons.Outlined.SkipNext,
                label = stringResource(R.string.song_menu_play_next),
                onClick = { onAction(SongMenuAction.PlayNext) },
            )
            if (showSleepTimer && onSleepTimerClick != null) {
                SongMenuItem(
                    icon = Icons.Outlined.Bedtime,
                    label = sleepTimerLabel,
                    onClick = onSleepTimerClick,
                )
            }
            if (showPlaybackTuning && onPlaybackTuningClick != null) {
                SongMenuItem(
                    icon = Icons.Outlined.Speed,
                    label = playbackTuningLabel,
                    onClick = onPlaybackTuningClick,
                )
            }
            if (showLyricsOffset) {
                SongMenuItem(
                    icon = Icons.Outlined.Tune,
                    label = stringResource(R.string.song_menu_lyrics_offset),
                    onClick = { onAction(SongMenuAction.LyricsOffset) },
                )
            }
            SongMenuItem(
                icon = Icons.Outlined.Share,
                label = stringResource(R.string.song_menu_share),
                onClick = { onAction(SongMenuAction.Share) },
            )
            if (showFileActions) {
                SongMenuItem(
                    icon = Icons.Outlined.Edit,
                    label = stringResource(R.string.song_menu_edit_tags_lyrico),
                    onClick = { onAction(SongMenuAction.EditTags) },
                )
            }
            SongMenuItem(
                icon = Icons.Outlined.Info,
                label = stringResource(R.string.song_menu_track_info),
                onClick = { onAction(SongMenuAction.SongInfo) },
            )
            if (fromPlaylistId != null) {
                SongMenuItem(
                    icon = Icons.Outlined.PlaylistRemove,
                    label = stringResource(R.string.song_menu_remove_from_playlist),
                    onClick = { onAction(SongMenuAction.RemoveFromPlaylist) },
                )
            }
            if (showFileActions) {
                SongMenuItem(
                    icon = Icons.Outlined.Delete,
                    label = stringResource(R.string.song_menu_delete_track),
                    tint = MicaTheme.colors.like,
                    onClick = { onAction(SongMenuAction.Delete) },
                )
            }
            }
        }
    }
}

@Composable
internal fun SongMenuHeader(
    song: Song,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (AlbumBrowseKey) -> Unit,
) {
    val artistDisplay = MetadataSentinels.displayArtist(ArtistNames.normalizeDisplay(song.artist))
    val albumDisplay = MetadataSentinels.displayAlbum(song.album)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HifiSpacing.md),
    ) {
        SongCover(
            albumArtUri = song.albumArtUri,
            fallbackColor = song.coverColor,
            contentDescription = MetadataSentinels.displayTitle(song.title),
            decodeTarget = CoverDecodeTarget.forCompactCover(),
            modifier = Modifier.size(HifiSize.coverMd),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = MetadataSentinels.displayTitle(song.title),
                style = MicaTheme.typography.titleMd,
                color = MicaTheme.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = artistDisplay,
                style = MicaTheme.typography.bodyMd,
                color = MicaTheme.colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = HifiSpacing.xxs)
                    .clickable {
                        val name = ArtistNames.split(song.artist).firstOrNull() ?: song.artist
                        onArtistClick(name)
                    },
            )
            Text(
                text = albumDisplay,
                style = MicaTheme.typography.bodySm,
                color = MicaTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = HifiSpacing.xxs)
                    .clickable { onAlbumClick(AlbumBrowseKey.fromSong(song)) },
            )
        }
    }
}

@Composable
internal fun SongMenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = MicaTheme.colors.textPrimary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HifiSpacing.md),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(HifiSize.iconMd),
        )
        Text(
            text = label,
            style = MicaTheme.typography.bodyLg,
            color = tint,
        )
    }
}

private data class LandscapeSongMenuEntry(
    val icon: ImageVector,
    val label: String,
    val tint: Color? = null,
    val onClick: () -> Unit,
)

@Composable
private fun LandscapeSongActionMenu(
    song: Song,
    onDismiss: () -> Unit,
    onAction: (SongMenuAction) -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (AlbumBrowseKey) -> Unit,
    fromPlaylistId: String?,
    showSleepTimer: Boolean,
    sleepTimerLabel: String,
    onSleepTimerClick: (() -> Unit)?,
    showPlaybackTuning: Boolean,
    playbackTuningLabel: String,
    onPlaybackTuningClick: (() -> Unit)?,
    showLyricsOffset: Boolean,
    showLibraryActions: Boolean,
    showFileActions: Boolean,
) {
    val entries = buildList {
        if (!showLibraryActions) {
            add(LandscapeSongMenuEntry(Icons.Outlined.Share, stringResource(R.string.song_menu_share)) {
                onAction(SongMenuAction.Share)
            })
            if (showSleepTimer && onSleepTimerClick != null) {
                add(LandscapeSongMenuEntry(Icons.Outlined.Bedtime, sleepTimerLabel, onClick = onSleepTimerClick))
            }
            if (showPlaybackTuning && onPlaybackTuningClick != null) {
                add(LandscapeSongMenuEntry(Icons.Outlined.Speed, playbackTuningLabel, onClick = onPlaybackTuningClick))
            }
            if (showLyricsOffset) {
                add(LandscapeSongMenuEntry(Icons.Outlined.Tune, stringResource(R.string.song_menu_lyrics_offset)) {
                    onAction(SongMenuAction.LyricsOffset)
                })
            }
        }
        if (showLibraryActions) {
        add(LandscapeSongMenuEntry(Icons.Outlined.PlaylistAdd, stringResource(R.string.song_menu_add_to_playlist)) {
            onAction(SongMenuAction.AddToPlaylist)
        })
        add(LandscapeSongMenuEntry(Icons.Outlined.SkipNext, stringResource(R.string.song_menu_play_next)) {
            onAction(SongMenuAction.PlayNext)
        })
        if (showSleepTimer && onSleepTimerClick != null) {
            add(LandscapeSongMenuEntry(Icons.Outlined.Bedtime, sleepTimerLabel, onClick = onSleepTimerClick))
        }
        if (showPlaybackTuning && onPlaybackTuningClick != null) {
            add(LandscapeSongMenuEntry(Icons.Outlined.Speed, playbackTuningLabel, onClick = onPlaybackTuningClick))
        }
        if (showLyricsOffset) {
            add(LandscapeSongMenuEntry(Icons.Outlined.Tune, stringResource(R.string.song_menu_lyrics_offset)) {
                onAction(SongMenuAction.LyricsOffset)
            })
        }
        add(LandscapeSongMenuEntry(Icons.Outlined.Share, stringResource(R.string.song_menu_share)) {
            onAction(SongMenuAction.Share)
        })
        if (showFileActions) {
            add(LandscapeSongMenuEntry(Icons.Outlined.Edit, stringResource(R.string.song_menu_edit_tags_lyrico)) {
                onAction(SongMenuAction.EditTags)
            })
        }
        add(LandscapeSongMenuEntry(Icons.Outlined.Info, stringResource(R.string.song_menu_track_info)) {
            onAction(SongMenuAction.SongInfo)
        })
        if (fromPlaylistId != null) {
            add(LandscapeSongMenuEntry(Icons.Outlined.PlaylistRemove, stringResource(R.string.song_menu_remove_from_playlist)) {
                onAction(SongMenuAction.RemoveFromPlaylist)
            })
        }
        if (showFileActions) {
            add(LandscapeSongMenuEntry(Icons.Outlined.Delete, stringResource(R.string.song_menu_delete_track), MicaTheme.colors.like) {
                onAction(SongMenuAction.Delete)
            })
        }
        }
    }

    Column(modifier = Modifier.fillMaxHeight()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                SongMenuHeader(
                    song = song,
                    onArtistClick = onArtistClick,
                    onAlbumClick = onAlbumClick,
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.padding(end = HifiSpacing.md),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.song_menu_close_cd),
                    tint = MicaTheme.colors.textSecondary,
                )
            }
        }
        HorizontalDivider(color = MicaTheme.colors.divider, thickness = HifiSize.dividerHairline)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(HifiSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
        ) {
            items(entries.size) { index ->
                LandscapeSongMenuItem(entries[index])
            }
        }
    }
}

@Composable
private fun LandscapeSongMenuItem(entry: LandscapeSongMenuEntry) {
    val tint = entry.tint ?: MicaTheme.colors.textPrimary
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable(onClick = entry.onClick),
        color = MicaTheme.colors.surfaceGlass,
        shape = androidx.compose.ui.graphics.RectangleShape,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = HifiSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
        ) {
            Icon(
                imageVector = entry.icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(HifiSize.iconMd),
            )
            Text(
                text = entry.label,
                style = MicaTheme.typography.bodyMd,
                color = tint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    songs: List<Song>,
    playlistStore: PlaylistStore,
    addAsCustomOrder: Boolean = false,
    resolveSong: (String) -> Song? = { null },
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit,
    landscape: Boolean = false,
) {
    if (songs.isEmpty()) return
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = MicaTheme.colors.isDark
    val sheetBackground = if (isDark) HifiPalette.MicaFogDarkEnd else HifiPalette.MicaFogStart
    var showCreate by remember { mutableStateOf(false) }
    var creatingPlaylist by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val playlists = playlistStore.playlists
    val songIds = songs.map { it.id }
    val subtitle = when (songs.size) {
        1 -> MetadataSentinels.displayTitle(songs.first().title)
        else -> pluralStringResource(R.plurals.selected_track_count, songs.size, songs.size)
    }
    fun addToPlaylist(playlistId: String, playlistName: String) {
        scope.launch {
            if (addAsCustomOrder) {
                val displayedIds = playlistStore.songsForPlaylist(playlistId, resolveSong).map { it.id }
                playlistStore.appendSongsAsCustomOrder(playlistId, displayedIds, songIds)
            } else {
                playlistStore.addSongsToPlaylist(playlistId, songIds)
            }
            val message = if (songs.size == 1) {
                context.getString(R.string.playlist_added_single, playlistName)
            } else {
                context.resources.getQuantityString(
                    R.plurals.playlist_added_multiple,
                    songs.size,
                    songs.size,
                    playlistName,
                )
            }
            onCreated(message)
            onDismiss()
        }
    }

    if (showCreate) {
        MicaTextInputDialog(
            visible = true,
            title = stringResource(R.string.drawer_item_new_playlist),
            hint = stringResource(R.string.playlist_name_hint),
            confirmLabel = stringResource(R.string.playlist_create_and_add),
            saving = creatingPlaylist,
            errorMessage = createError,
            onConfirm = { name ->
                if (!creatingPlaylist) {
                    creatingPlaylist = true
                    createError = null
                    scope.launch {
                        try {
                            val playlist = playlistStore.createPlaylist(name, songIds)
                            onCreated(
                                context.resources.getQuantityString(
                                    R.plurals.playlist_added_multiple,
                                    playlist.songIds.size,
                                    playlist.songIds.size,
                                    playlist.name,
                                ),
                            )
                            onDismiss()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            createError = context.getString(R.string.playlist_create_failed)
                        } finally {
                            creatingPlaylist = false
                        }
                    }
                }
            },
            onDismiss = {
                createError = null
                showCreate = false
            },
        )
        return
    }

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (landscape) Modifier.fillMaxHeight() else Modifier)
                .padding(bottom = HifiSpacing.xl),
        ) {
            if (landscape) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = HifiSpacing.lg, end = HifiSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.song_menu_add_to_playlist),
                            style = MicaTheme.typography.titleMd,
                            color = MicaTheme.colors.textPrimary,
                        )
                        Text(
                            text = subtitle,
                            style = MicaTheme.typography.bodySm,
                            color = MicaTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.playlist_picker_close_cd),
                            tint = MicaTheme.colors.textSecondary,
                        )
                    }
                }
                HorizontalDivider(color = MicaTheme.colors.divider)
            } else {
                Text(
                    text = stringResource(R.string.song_menu_add_to_playlist),
                    style = MicaTheme.typography.titleMd,
                    color = MicaTheme.colors.textPrimary,
                    modifier = Modifier.padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
                )
                Text(
                    text = subtitle,
                    style = MicaTheme.typography.bodySm,
                    color = MicaTheme.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = HifiSpacing.lg),
                )
            }
            SongMenuItem(
                icon = Icons.Outlined.Add,
                label = stringResource(R.string.drawer_item_new_playlist),
                onClick = { showCreate = true },
            )
            if (playlists.isEmpty()) {
                Text(
                    text = stringResource(R.string.playlist_picker_empty),
                    style = MicaTheme.typography.bodyMd,
                    color = MicaTheme.colors.textTertiary,
                    modifier = Modifier.padding(HifiSpacing.lg),
                )
            } else {
                LazyColumn(
                    modifier = if (landscape) Modifier.weight(1f) else Modifier,
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        PlaylistPickRow(
                            playlist = playlist,
                            onClick = { addToPlaylist(playlist.id, playlist.name) },
                        )
                    }
                }
            }
        }
    }

    if (landscape) {
        PlayerSidePanel(
            onDismiss = onDismiss,
            containerColor = sheetBackground,
            scrimColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.28f),
            paneTitle = stringResource(R.string.song_menu_add_to_playlist),
            content = content,
        )
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = sheetBackground,
            scrimColor = Color.Black.copy(alpha = if (isDark) 0.72f else 0.45f),
        ) {
            content()
        }
    }
}

@Composable
private fun PlaylistPickRow(
    playlist: UserPlaylist,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = playlist.name,
            style = MicaTheme.typography.bodyLg,
            color = MicaTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = pluralStringResource(R.plurals.track_count_short, playlist.songIds.size, playlist.songIds.size),
            style = MicaTheme.typography.monoSm,
            color = MicaTheme.colors.textTertiary,
        )
    }
}
