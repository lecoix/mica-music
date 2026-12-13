package com.mica.music.ui.screens.home

import com.mica.music.data.LibraryBrowse
import com.mica.music.data.Song
import com.mica.music.data.remote.RemoteSongList

internal fun mergedBrowseSongs(
    localSongs: List<Song>,
    remoteSongs: List<Song>,
): List<Song> {
    if (remoteSongs.isEmpty()) return localSongs
    if (localSongs.isEmpty() && remoteSongs is RemoteSongList) return remoteSongs
    val seen = HashSet<String>(localSongs.size + remoteSongs.size)
    val merged = ArrayList<Song>(localSongs.size + remoteSongs.size)
    for (song in localSongs) {
        if (seen.add(song.id)) merged.add(song)
    }
    for (song in remoteSongs) {
        if (seen.add(song.id)) merged.add(song)
    }
    return merged
}

internal fun hasRemoteBrowseContent(
    section: HomeSection,
    destination: BrowseDestination,
    remoteSongs: List<Song>,
): Boolean = when {
    remoteSongs.isEmpty() -> false
    section == HomeSection.Artists && destination == BrowseDestination.Root -> true
    section == HomeSection.Albums && destination == BrowseDestination.Root -> true
    section == HomeSection.Artists && destination is BrowseDestination.Artist ->
        LibraryBrowse.songsForArtist(remoteSongs, destination.name).isNotEmpty()
    section == HomeSection.Albums && destination is BrowseDestination.Album ->
        LibraryBrowse.songsForAlbum(remoteSongs, destination.key).isNotEmpty()
    else -> false
}