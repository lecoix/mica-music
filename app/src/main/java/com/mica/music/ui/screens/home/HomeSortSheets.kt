package com.mica.music.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mica.music.data.AlbumBrowseSortField
import com.mica.music.data.ArtistBrowseSortField
import com.mica.music.data.MusicLibrary
import com.mica.music.data.SongSortField
import com.mica.music.data.REMOTE_SONG_SORT_FIELDS
import com.mica.music.data.SortDirection
import com.mica.music.data.AppUiSettings
import com.mica.music.ui.components.BrowseGroupDisplaySheet
import com.mica.music.ui.components.FolderBrowseModeSheet
import com.mica.music.ui.components.SongSortSheet

@Composable
internal fun HomeSortSheets(
    visible: Boolean,
    section: HomeSection,
    isAlbumRootSort: Boolean,
    isArtistRootSort: Boolean,
    isPlaylistSort: Boolean,
    isFolderRootDisplay: Boolean,
    browseSort: HomeBrowseSortState,
    onBrowseSortChange: (HomeBrowseSortState) -> Unit,
    library: MusicLibrary,
    onSongSortChange: (SongSortField, SortDirection) -> Unit,
    playlistSortField: SongSortField?,
    playlistSortDirection: SortDirection?,
    remoteSortField: SongSortField,
    remoteSortDirection: SortDirection,
    onRemoteSortChange: (SongSortField, SortDirection) -> Unit,
    onDismiss: () -> Unit,
    onMultiSelectClick: (() -> Unit)?,
    uiSettings: AppUiSettings,
    playlistActions: List<Pair<String, () -> Unit>> = emptyList(),
) {
    if (!visible) return

    when {
        isFolderRootDisplay -> {
            FolderBrowseModeSheet(
                currentMode = browseSort.folderBrowseMode,
                onModeSelected = { mode ->
                    onBrowseSortChange(browseSort.copy(folderBrowseMode = mode))
                },
                onDismiss = onDismiss,
            )
        }
        isAlbumRootSort -> {
            val albumSortFields = AlbumBrowseSortField.entries
            BrowseGroupDisplaySheet(
                sortFieldLabels = albumSortFields.map { stringResource(it.labelRes) },
                selectedSortFieldIndex = albumSortFields.indexOf(browseSort.albumSortField),
                currentDirection = browseSort.albumSortDirection,
                currentColumns = browseSort.albumGridColumns,
                onDismiss = onDismiss,
                onSortFieldSelected = { index ->
                    val field = albumSortFields.getOrElse(index) { AlbumBrowseSortField.TITLE }
                    val updated = browseSort.copy(albumSortField = field)
                    onBrowseSortChange(updated)
                },
                onDirectionSelected = { direction ->
                    val updated = browseSort.copy(albumSortDirection = direction)
                    onBrowseSortChange(updated)
                },
                onColumnsSelected = { columns ->
                    onBrowseSortChange(browseSort.copy(albumGridColumns = columns))
                },
                uiSettings = uiSettings,
                isArtist = false,
            )
        }
        isArtistRootSort -> {
            val artistSortFields = ArtistBrowseSortField.entries
            BrowseGroupDisplaySheet(
                sortFieldLabels = artistSortFields.map { stringResource(it.labelRes) },
                selectedSortFieldIndex = artistSortFields.indexOf(browseSort.artistSortField),
                currentDirection = browseSort.artistSortDirection,
                currentColumns = browseSort.artistGridColumns,
                onDismiss = onDismiss,
                onSortFieldSelected = { index ->
                    val field = artistSortFields.getOrElse(index) { ArtistBrowseSortField.TITLE }
                    val updated = browseSort.copy(artistSortField = field)
                    onBrowseSortChange(updated)
                },
                onDirectionSelected = { direction ->
                    val updated = browseSort.copy(artistSortDirection = direction)
                    onBrowseSortChange(updated)
                },
                onColumnsSelected = { columns ->
                    onBrowseSortChange(browseSort.copy(artistGridColumns = columns))
                },
                uiSettings = uiSettings,
                isArtist = true,
            )
        }
        section == HomeSection.Remote -> {
            SongSortSheet(
                currentField = remoteSortField,
                currentDirection = remoteSortDirection,
                availableFields = REMOTE_SONG_SORT_FIELDS,
                onDismiss = onDismiss,
                onApply = { field, direction ->
                    onRemoteSortChange(field, direction)
                    onDismiss()
                },
                onMultiSelectClick = onMultiSelectClick,
            )
        }
        else -> {
            SongSortSheet(
                currentField = if (isPlaylistSort) {
                    playlistSortField ?: library.sortField
                } else {
                    library.sortField
                },
                currentDirection = if (isPlaylistSort) {
                    playlistSortDirection ?: library.sortDirection
                } else {
                    library.sortDirection
                },
                includeCustomSort = isPlaylistSort || section == HomeSection.Songs,
                customSortLocked = !isPlaylistSort && library.customSongOrderLocked,
                onDismiss = onDismiss,
                onApply = { field, direction ->
                    onSongSortChange(field, direction)
                    onDismiss()
                },
                onMultiSelectClick = if (section == HomeSection.Songs && !isPlaylistSort) {
                    onMultiSelectClick
                } else {
                    null
                },
                uiSettings = uiSettings.takeIf { section == HomeSection.Songs && !isPlaylistSort },
                playlistActions = playlistActions,
            )
        }
    }
}
