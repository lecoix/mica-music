package com.mica.music.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mica.music.R
import com.mica.music.data.MusicLibrary
import com.mica.music.data.Song
import com.mica.music.data.SongListInfoVisibility
import com.mica.music.data.preferences.LibraryZoomPage

@Composable
fun LibrarySearchPanel(
    query: String,
    results: List<Song>,
    library: MusicLibrary,
    currentSongId: String?,
    isPlaying: Boolean,
    onQueueSongClick: (List<Song>, String) -> Unit,
    onSongOpenMenu: ((Song) -> Unit)? = null,
    listBottomPadding: Dp = 0.dp,
    selectionMode: Boolean = false,
    selectedSongIds: Set<String> = emptySet(),
    onSelectionToggle: (String) -> Unit = {},
    infoVisibility: SongListInfoVisibility = SongListInfoVisibility(),
    modifier: Modifier = Modifier,
) {
    val emptyMessage = if (query.isBlank()) {
        stringResource(R.string.search_prompt_start)
    } else {
        stringResource(R.string.search_no_results, query)
    }

    SongListPanel(
        songs = results,
        library = library,
        currentSongId = currentSongId,
        isPlaying = isPlaying,
        onSongClick = { songId ->
            onQueueSongClick(results, songId)
        },
        onSongOpenMenu = onSongOpenMenu,
        emptyMessage = emptyMessage,
        listBottomPadding = listBottomPadding,
        selectionMode = selectionMode,
        selectedSongIds = selectedSongIds,
        onSelectionToggle = onSelectionToggle,
        infoVisibility = infoVisibility,
        zoomPage = LibraryZoomPage.SEARCH,
        modifier = modifier.fillMaxSize(),
    )
}
