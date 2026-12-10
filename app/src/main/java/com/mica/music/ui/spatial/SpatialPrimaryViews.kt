package com.mica.music.ui.spatial

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.AlbumBrowseSortField
import com.mica.music.data.AppUiSettings
import com.mica.music.data.ArtistBrowseSortField
import com.mica.music.data.ArtistNames
import com.mica.music.data.BrowseGroup
import com.mica.music.data.FolderBrowseGroup
import com.mica.music.data.HiResBadgeAppearance
import com.mica.music.data.LibraryBrowse
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.data.SortDirection
import com.mica.music.data.UserPlaylist
import com.mica.music.ui.components.EmptyStatePresets
import com.mica.music.ui.components.rememberLibrarySearchResults
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.screens.LibraryAnalysisContent
import com.mica.music.ui.screens.settings.SettingsCategory
import com.mica.music.ui.theme.MicaTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 一级根视图容器：
 * - 支持左右横滑切表 + 28dp 方向感知微推转场
 * - 二级详情打开时按 [recedeProgress] 同步淡出与兄弟项拨开
 * - 对含歌曲列表的 Tab（歌曲 / 远程 / 最近）实时回报 [ActiveSlotObservation] 给磁吸播放行
 */
@Composable
internal fun SpatialPrimaryViewport(
    tabs: List<SpatialTab>,
    activeTab: SpatialTab,
    detail: SpatialDetail?,
    flipFlying: Boolean,
    recedeProgressProvider: () -> Float,
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    remoteSongs: List<Song>,
    recentSongs: List<Song>,
    currentSong: Song?,
    progressFractionProvider: () -> Float,
    uiSettings: AppUiSettings,
    searchOpen: Boolean,
    searchQuery: String,
    albumSortField: AlbumBrowseSortField,
    albumSortDirection: SortDirection,
    artistSortField: ArtistBrowseSortField,
    artistSortDirection: SortDirection,
    tracksListState: LazyListState,
    remoteListState: LazyListState,
    recentListState: LazyListState,
    bottomClearance: Dp,
    onSwitchTab: (SpatialTab) -> Unit,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenSortSheet: () -> Unit,
    onOpenBrowseSortSheet: () -> Unit,
    onPlayFromQueue: (List<Song>, Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onOpenDetail: (SpatialDetail) -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportPlaylist: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSoundFx: () -> Unit,
    onOpenAbout: () -> Unit,
    onBrowseSmb: () -> Unit,
    onViewportTopInHostMeasured: (Float) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = rememberMicaMotionEnabled()
    val density = LocalDensity.current
    val hostOriginProvider = LocalSpatialHostOrigin.current
    var dragPreviewPx by remember { mutableFloatStateOf(0f) }
    val viewportTopInHostRef = remember { floatArrayOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val localTop = coords.positionInRoot().y - hostOriginProvider().y
                if (kotlin.math.abs(viewportTopInHostRef[0] - localTop) > 0.5f) {
                    viewportTopInHostRef[0] = localTop
                    onViewportTopInHostMeasured(localTop)
                }
            }
            .graphicsLayer {
                val p = recedeProgressProvider().coerceIn(0f, 1f)
                alpha = (1f - p).coerceIn(0f, 1f)
                translationX = dragPreviewPx
            }
            .pointerInput(tabs, activeTab, detail) {
                if (detail != null) return@pointerInput
                var totalDragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDragX = 0f },
                    onDragEnd = {
                        val curIdx = tabs.indexOf(activeTab)
                        val thresholdPx = with(density) { 48.dp.toPx() }
                        if (totalDragX < -thresholdPx && curIdx in 0 until tabs.lastIndex) {
                            onSwitchTab(tabs[curIdx + 1])
                        } else if (totalDragX > thresholdPx && curIdx > 0) {
                            onSwitchTab(tabs[curIdx - 1])
                        }
                        dragPreviewPx = 0f
                        totalDragX = 0f
                    },
                    onDragCancel = {
                        dragPreviewPx = 0f
                        totalDragX = 0f
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        totalDragX += dragAmount
                        val maxPull = with(density) { 40.dp.toPx() }
                        dragPreviewPx = (totalDragX * 0.25f).coerceIn(-maxPull, maxPull)
                    },
                )
            },
    ) {
        val tabIndexOf: (SpatialTab) -> Int = { tab -> tabs.indexOf(tab).coerceAtLeast(0) }
        val shiftInPx = with(density) { 32.dp.roundToPx() }
        val shiftOutPx = with(density) { 28.dp.roundToPx() }

        AnimatedContent(
            targetState = activeTab,
            transitionSpec = {
                val dir = if (tabIndexOf(targetState) >= tabIndexOf(initialState)) 1 else -1
                val enterDur = if (motionEnabled) 260 else 0
                val exitDur = if (motionEnabled) 210 else 0
                (
                    fadeIn(MicaMotion.tweenFloat(motionEnabled, enterDur)) +
                        slideInHorizontally(MicaMotion.tweenIntOffset(motionEnabled, enterDur)) { dir * shiftInPx }
                    ) togetherWith (
                    fadeOut(MicaMotion.tweenFloat(motionEnabled, exitDur)) +
                        slideOutHorizontally(MicaMotion.tweenIntOffset(motionEnabled, exitDur)) { -dir * shiftOutPx }
                    ) using SizeTransform(clip = false)
            },
            label = "spatialPrimaryTab",
        ) { tab ->
            when (tab) {
                SpatialTab.TRACKS -> SpatialTracksTab(
                    library = library,
                    remoteSongs = remoteSongs,
                    currentSong = currentSong,
                    stripParentheses = uiSettings.stripSongTitleParentheses,
                    searchOpen = searchOpen,
                    searchQuery = searchQuery,
                    listState = tracksListState,
                    viewportTopInRootProvider = { viewportTopInHostRef[0] },
                    bottomClearance = bottomClearance,
                    onToggleSearch = onToggleSearch,
                    onSearchQueryChange = onSearchQueryChange,
                    onOpenSortSheet = onOpenSortSheet,
                    onPlaySong = onPlayFromQueue,
                    onSongMoreClick = onSongMoreClick,
                    onSlotSourceChanged = onSlotSourceChanged,
                    onRegisterJumpToPlaying = onRegisterJumpToPlaying,
                )

                SpatialTab.ALBUMS -> {
                    LaunchedEffect(Unit) {
                        onSlotSourceChanged(null)
                        onRegisterJumpToPlaying(null)
                    }
                    SpatialAlbumsTab(
                        library = library,
                        currentSong = currentSong,
                        progressFractionProvider = progressFractionProvider,
                        sortField = albumSortField,
                        sortDirection = albumSortDirection,
                        recedingAlbumKey = (detail as? SpatialDetail.Album)?.key,
                        flipFlying = flipFlying,
                        recedeProgressProvider = recedeProgressProvider,
                        bottomClearance = bottomClearance,
                        onOpenSort = onOpenBrowseSortSheet,
                        onAlbumClick = { group, rect ->
                            val key = AlbumBrowseKey.fromStorageKey(group.key)
                                ?: AlbumBrowseKey.legacyTitleOnly(group.title)
                            onOpenDetail(
                                SpatialDetail.Album(
                                    key = key,
                                    title = group.title,
                                    artist = group.artist,
                                    albumArtUri = group.albumArtUri,
                                    coverColorArgb = group.coverColorArgb,
                                    originRect = rect,
                                ),
                            )
                        },
                    )
                }

                SpatialTab.ARTISTS -> {
                    LaunchedEffect(Unit) {
                        onSlotSourceChanged(null)
                        onRegisterJumpToPlaying(null)
                    }
                    SpatialArtistsTab(
                        library = library,
                        currentSong = currentSong,
                        sortField = artistSortField,
                        sortDirection = artistSortDirection,
                        partAnchorRow = (detail as? SpatialDetail.Artist)?.rowIndex,
                        flipFlying = flipFlying,
                        recedeProgressProvider = recedeProgressProvider,
                        bottomClearance = bottomClearance,
                        onOpenSort = onOpenBrowseSortSheet,
                        onArtistClick = { group, idx, rect ->
                            onOpenDetail(
                                SpatialDetail.Artist(
                                    name = group.title,
                                    rowIndex = idx,
                                    originRect = rect,
                                ),
                            )
                        },
                    )
                }

                SpatialTab.FOLDERS -> {
                    LaunchedEffect(Unit) {
                        onSlotSourceChanged(null)
                        onRegisterJumpToPlaying(null)
                    }
                    SpatialFoldersTab(
                        library = library,
                        currentSong = currentSong,
                        partAnchorRow = (detail as? SpatialDetail.Folder)?.rowIndex,
                        flipFlying = flipFlying,
                        recedeProgressProvider = recedeProgressProvider,
                        bottomClearance = bottomClearance,
                        onFolderClick = { group, idx, rect ->
                            onOpenDetail(
                                SpatialDetail.Folder(
                                    pathSegments = group.pathSegments,
                                    rowIndex = idx,
                                    originRect = rect,
                                ),
                            )
                        },
                    )
                }

                SpatialTab.PLAYLISTS -> {
                    LaunchedEffect(Unit) {
                        onSlotSourceChanged(null)
                        onRegisterJumpToPlaying(null)
                    }
                    SpatialPlaylistsTab(
                        playlists = playlistStore.playlists,
                        library = library,
                        remoteSongs = remoteSongs,
                        currentSong = currentSong,
                        flyingPlaylistId = if (flipFlying) (detail as? SpatialDetail.Playlist)?.id else null,
                        bottomClearance = bottomClearance,
                        onCreatePlaylist = onCreatePlaylist,
                        onImportPlaylist = onImportPlaylist,
                        onPlaylistClick = { playlist, rect ->
                            onOpenDetail(
                                SpatialDetail.Playlist(
                                    id = playlist.id,
                                    originRect = rect,
                                ),
                            )
                        },
                    )
                }

                SpatialTab.REMOTE -> SpatialSimpleSongListTab(
                    songs = remoteSongs,
                    eyebrowLeft = "${remoteSongs.size} REMOTE TRACKS",
                    emptyTitle = "暂无远程曲目",
                    emptySubtitle = "可在「设置 → 曲库与扫描」配置 Navidrome / Emby / WebDAV / SMB",
                    currentSong = currentSong,
                    stripParentheses = uiSettings.stripSongTitleParentheses,
                    listState = remoteListState,
                    viewportTopInRootProvider = { viewportTopInHostRef[0] },
                    bottomClearance = bottomClearance,
                    extraActionLabel = "浏览 SMB",
                    onExtraAction = onBrowseSmb,
                    onPlaySong = onPlayFromQueue,
                    onSongMoreClick = onSongMoreClick,
                    onSlotSourceChanged = onSlotSourceChanged,
                    onRegisterJumpToPlaying = onRegisterJumpToPlaying,
                )

                SpatialTab.RECENT -> SpatialSimpleSongListTab(
                    songs = recentSongs,
                    eyebrowLeft = "${recentSongs.size} RECENTLY PLAYED",
                    emptyTitle = "暂无最近播放记录",
                    emptySubtitle = "播放曲目后将自动按时间归档至此",
                    currentSong = currentSong,
                    stripParentheses = uiSettings.stripSongTitleParentheses,
                    listState = recentListState,
                    viewportTopInRootProvider = { viewportTopInHostRef[0] },
                    bottomClearance = bottomClearance,
                    extraActionLabel = null,
                    onExtraAction = null,
                    onPlaySong = onPlayFromQueue,
                    onSongMoreClick = onSongMoreClick,
                    onSlotSourceChanged = onSlotSourceChanged,
                    onRegisterJumpToPlaying = onRegisterJumpToPlaying,
                )

                SpatialTab.ANALYSIS -> {
                    LaunchedEffect(Unit) {
                        onSlotSourceChanged(null)
                        onRegisterJumpToPlaying(null)
                    }
                    Box(Modifier.fillMaxSize()) {
                        LibraryAnalysisContent(
                            library = library,
                            hiResBadgeAppearance = HiResBadgeAppearance(
                                style = uiSettings.hiResBadgeStyle,
                                customImagePath = uiSettings.hiResBadgeCustomImagePath,
                            ),
                            listBottomPadding = bottomClearance,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }

                SpatialTab.SETTINGS -> {
                    LaunchedEffect(Unit) {
                        onSlotSourceChanged(null)
                        onRegisterJumpToPlaying(null)
                    }
                    SpatialSettingsIndexTab(
                        library = library,
                        uiSettings = uiSettings,
                        partAnchorRow = (detail as? SpatialDetail.Settings)?.rowIndex,
                        flipFlying = flipFlying,
                        recedeProgressProvider = recedeProgressProvider,
                        bottomClearance = bottomClearance,
                        onSelectCategory = { cat, idx, rect ->
                            onOpenDetail(
                                SpatialDetail.Settings(
                                    category = cat,
                                    rowIndex = idx,
                                    originRect = rect,
                                ),
                            )
                        },
                        onOpenEqualizer = onOpenEqualizer,
                        onOpenSoundFx = onOpenSoundFx,
                        onOpenAbout = onOpenAbout,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpatialTracksTab(
    library: MusicLibrary,
    remoteSongs: List<Song>,
    currentSong: Song?,
    stripParentheses: Boolean,
    searchOpen: Boolean,
    searchQuery: String,
    listState: LazyListState,
    viewportTopInRootProvider: () -> Float,
    bottomClearance: Dp,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenSortSheet: () -> Unit,
    onPlaySong: (List<Song>, Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val scope = rememberCoroutineScope()
    val displayedSongs = if (searchOpen && searchQuery.isNotBlank()) {
        rememberLibrarySearchResults(
            query = searchQuery,
            library = library,
            remoteSongs = remoteSongs,
        )
    } else {
        library.songs
    }
    val activeIdx = remember(displayedSongs, currentSong?.id) {
        val id = currentSong?.id ?: return@remember -1
        displayedSongs.indexOfFirst { it.id == id }
    }

    val headerCount = if (searchOpen) 2 else 1
    LaunchedEffect(listState, activeIdx, headerCount) {
        onSlotSourceChanged(
            if (activeIdx >= 0) {
                SpatialScrollSlotSource(
                    listState = listState,
                    activeSongIndex = activeIdx,
                    headerItemCount = headerCount,
                    listTopInRootPxProvider = viewportTopInRootProvider,
                )
            } else {
                null
            },
        )
        if (activeIdx >= 0) {
            onRegisterJumpToPlaying {
                scope.launch {
                    val target = (activeIdx + headerCount - 2).coerceAtLeast(0)
                    listState.animateScrollToItem(target)
                }
            }
        } else {
            onRegisterJumpToPlaying(null)
        }
    }

    if (library.songs.isEmpty() && !searchOpen) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 24.dp, end = 24.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (library.isScanning) "正在扫描曲库…" else "暂无本地曲目",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "可在下方一键扫描设备音乐或在「设置 → 曲库与扫描」指定文件夹",
                fontSize = 12.sp,
                color = palette.textSecondary,
            )
            if (!library.isScanning) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "立即扫描曲库 ›",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.ink,
                    modifier = Modifier
                        .clickable { library.launchRescan() }
                        .padding(8.dp),
                )
            }
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 24.dp),
    ) {
        item(key = "tracks_eyebrow") {
            val sizeMb = library.totalSizeMb
            SpatialEyebrowBar(
                leftLabel = "${displayedSongs.size} TRACKS · $sizeMb MB",
                actions = {
                    SpatialEyebrowAction(
                        label = if (searchOpen) "关闭" else "搜索",
                        highlighted = searchOpen,
                        onClick = onToggleSearch,
                    )
                    SpatialEyebrowAction(
                        label = "排序",
                        onClick = onOpenSortSheet,
                    )
                    if (activeIdx >= 0) {
                        SpatialEyebrowAction(
                            label = "${formatTrackCueIndex(activeIdx)} PLAYING",
                            highlighted = true,
                            onClick = {
                                scope.launch {
                                    listState.animateScrollToItem((activeIdx + headerCount - 2).coerceAtLeast(0))
                                }
                            },
                        )
                    }
                },
            )
        }

        if (searchOpen) {
            item(key = "tracks_search_field") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .background(palette.canvasElevated)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "搜索歌名、艺术家、专辑或文件名…",
                            fontSize = 13.sp,
                            color = palette.textMuted,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.SansSerif,
                        ),
                        cursorBrush = SolidColor(palette.ink),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        itemsIndexed(
            items = displayedSongs,
            key = { _, song -> song.id },
        ) { index, song ->
            SpatialTrackRow(
                song = song,
                cueIndexLabel = formatTrackCueIndex(index),
                stripParentheses = stripParentheses,
                isActiveSlot = index == activeIdx,
                onClick = { onPlaySong(displayedSongs, song) },
                onMoreClick = { onSongMoreClick(song) },
            )
        }
    }
}

@Composable
private fun SpatialSimpleSongListTab(
    songs: List<Song>,
    eyebrowLeft: String,
    emptyTitle: String,
    emptySubtitle: String,
    currentSong: Song?,
    stripParentheses: Boolean,
    listState: LazyListState,
    viewportTopInRootProvider: () -> Float,
    bottomClearance: Dp,
    extraActionLabel: String?,
    onExtraAction: (() -> Unit)?,
    onPlaySong: (List<Song>, Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val scope = rememberCoroutineScope()
    val activeIdx = remember(songs, currentSong?.id) {
        val id = currentSong?.id ?: return@remember -1
        songs.indexOfFirst { it.id == id }
    }
    LaunchedEffect(listState, activeIdx) {
        onSlotSourceChanged(
            if (activeIdx >= 0) {
                SpatialScrollSlotSource(
                    listState = listState,
                    activeSongIndex = activeIdx,
                    headerItemCount = 1,
                    listTopInRootPxProvider = viewportTopInRootProvider,
                )
            } else {
                null
            },
        )
        if (activeIdx >= 0) {
            onRegisterJumpToPlaying {
                scope.launch { listState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0)) }
            }
        } else {
            onRegisterJumpToPlaying(null)
        }
    }

    if (songs.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = emptyTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Spacer(Modifier.height(6.dp))
            Text(text = emptySubtitle, fontSize = 12.sp, color = palette.textSecondary)
            if (extraActionLabel != null && onExtraAction != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = extraActionLabel,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.ink,
                    modifier = Modifier.clickable(onClick = onExtraAction).padding(8.dp),
                )
            }
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 24.dp),
    ) {
        item(key = "simple_eyebrow") {
            SpatialEyebrowBar(
                leftLabel = eyebrowLeft,
                actions = {
                    if (extraActionLabel != null && onExtraAction != null) {
                        SpatialEyebrowAction(label = extraActionLabel, highlighted = true, onClick = onExtraAction)
                    }
                    if (activeIdx >= 0) {
                        SpatialEyebrowAction(
                            label = "${formatTrackCueIndex(activeIdx)} PLAYING",
                            highlighted = true,
                            onClick = {
                                scope.launch { listState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0)) }
                            },
                        )
                    }
                },
            )
        }
        itemsIndexed(items = songs, key = { _, song -> song.id }) { index, song ->
            SpatialTrackRow(
                song = song,
                cueIndexLabel = formatTrackCueIndex(index),
                stripParentheses = stripParentheses,
                isActiveSlot = index == activeIdx,
                onClick = { onPlaySong(songs, song) },
                onMoreClick = { onSongMoreClick(song) },
            )
        }
    }
}

@Composable
private fun SpatialAlbumsTab(
    library: MusicLibrary,
    currentSong: Song?,
    progressFractionProvider: () -> Float,
    sortField: AlbumBrowseSortField,
    sortDirection: SortDirection,
    recedingAlbumKey: AlbumBrowseKey?,
    flipFlying: Boolean,
    recedeProgressProvider: () -> Float,
    bottomClearance: Dp,
    onOpenSort: () -> Unit,
    onAlbumClick: (BrowseGroup, Rect?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val presentation = remember(library.songs, sortField, sortDirection) {
        library.albumGroupPresentation(sortField, sortDirection)
    }
    val currentAlbumKey = remember(currentSong?.id, currentSong?.album, currentSong?.albumArtist) {
        currentSong?.let(AlbumBrowseKey::fromSong)
    }
    // 普通 HashMap 仅在点击时读取，避免 onGloballyPositioned 在滚动时触发 Compose 状态重组风暴
    val cardRects = remember { HashMap<String, Rect>() }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = bottomClearance + 28.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(2) }, key = "albums_eyebrow") {
            SpatialEyebrowBar(
                leftLabel = "${presentation.groups.size} ALBUMS",
                actions = {
                    SpatialEyebrowAction(label = "排序", onClick = onOpenSort)
                },
                modifier = Modifier.padding(horizontal = 0.dp),
            )
        }
        items(items = presentation.groups, key = { it.key }) { group ->
            val groupKey = remember(group.key) {
                AlbumBrowseKey.fromStorageKey(group.key) ?: AlbumBrowseKey.legacyTitleOnly(group.title)
            }
            val isPlayingAlbum = currentAlbumKey != null && groupKey == currentAlbumKey
            val isFlyingOrigin = flipFlying && recedingAlbumKey != null && recedingAlbumKey == groupKey
            val isSiblingFade = recedingAlbumKey != null && recedingAlbumKey != groupKey

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (isSiblingFade) {
                            val p = recedeProgressProvider().coerceIn(0f, 1f)
                            scaleX = 1f - 0.05f * p
                            scaleY = 1f - 0.05f * p
                            alpha = (1f - p).coerceIn(0f, 1f)
                        }
                    }
                    .clickable { onAlbumClick(group, cardRects[group.key]) },
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                SpatialCoverBox(
                    albumArtUri = group.albumArtUri,
                    fallbackColor = Color(group.coverColorArgb),
                    liveProgressProvider = if (isPlayingAlbum) progressFractionProvider else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .alpha(if (isFlyingOrigin) 0f else 1f)
                        .captureHostBounds { cardRects[group.key] = it },
                )
                Text(
                    text = group.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isPlayingAlbum) palette.ink else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val yearPart = if (group.year > 0) " · ${group.year}" else ""
                Text(
                    text = "${group.artist}$yearPart · ${group.songCount}T",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SpatialArtistsTab(
    library: MusicLibrary,
    currentSong: Song?,
    sortField: ArtistBrowseSortField,
    sortDirection: SortDirection,
    partAnchorRow: Int?,
    flipFlying: Boolean,
    recedeProgressProvider: () -> Float,
    bottomClearance: Dp,
    onOpenSort: () -> Unit,
    onArtistClick: (BrowseGroup, Int, Rect?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val density = LocalDensity.current
    val presentation = remember(library.songs, sortField, sortDirection) {
        library.artistGroupPresentation(sortField, sortDirection)
    }
    val currentArtists = remember(currentSong?.artist) {
        currentSong?.artist?.let(ArtistNames::split)?.toSet() ?: emptySet()
    }
    val titleRects = remember { HashMap<String, Rect>() }
    val maxShiftPx = with(density) { 44.dp.toPx() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 28.dp),
    ) {
        item(key = "artists_eyebrow") {
            SpatialEyebrowBar(
                leftLabel = "${presentation.groups.size} ARTISTS",
                actions = {
                    SpatialEyebrowAction(label = "排序", onClick = onOpenSort)
                },
            )
        }
        itemsIndexed(items = presentation.groups, key = { _, g -> g.title }) { index, group ->
            val isPlayingArtist = group.title in currentArtists
            val isFlyingOrigin = flipFlying && partAnchorRow == index

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .graphicsLayer {
                        if (partAnchorRow != null) {
                            val p = recedeProgressProvider().coerceIn(0f, 1f)
                            translationY = siblingPartOffsetPx(index, partAnchorRow, p, maxShiftPx)
                            alpha = if (partAnchorRow != index) (1f - p).coerceIn(0f, 1f) else 1f
                        }
                    }
                    .clickable { onArtistClick(group, index, titleRects[group.title]) },
            ) {
                if (isPlayingArtist) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(palette.ink),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = group.title,
                            style = TextStyle(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isPlayingArtist) palette.ink else palette.textPrimary,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .alpha(if (isFlyingOrigin) 0f else 1f)
                                .captureHostBounds { titleRects[group.title] = it },
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isPlayingArtist) {
                            Text(
                                text = "PLAYING",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = palette.ink,
                            )
                        }
                        Text(
                            text = "${group.songCount} TRK",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            color = palette.textSecondary,
                        )
                    }
                }
                HorizontalDivider(
                    thickness = 1.dp,
                    color = palette.hairline,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@Composable
private fun SpatialFoldersTab(
    library: MusicLibrary,
    currentSong: Song?,
    partAnchorRow: Int?,
    flipFlying: Boolean,
    recedeProgressProvider: () -> Float,
    bottomClearance: Dp,
    onFolderClick: (FolderBrowseGroup, Int, Rect?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val density = LocalDensity.current
    val folders = remember(library.songs) { library.musicFolderGroups() }
    val currentFolderNorm = remember(currentSong?.folderPath) {
        currentSong?.folderPath?.replace('\\', '/')?.trim('/') ?: ""
    }
    val leafRects = remember { HashMap<String, Rect>() }
    val maxShiftPx = with(density) { 44.dp.toPx() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 28.dp),
    ) {
        item(key = "folders_eyebrow") {
            SpatialEyebrowBar(
                leftLabel = "${folders.size} DIRECTORIES",
            )
        }
        itemsIndexed(items = folders, key = { _, f -> f.pathSegments.joinToString("/") }) { index, folder ->
            val folderPath = folder.pathSegments.joinToString("/")
            val isPlayingFolder = currentFolderNorm.isNotEmpty() &&
                (currentFolderNorm == folderPath || currentFolderNorm.startsWith("$folderPath/"))
            val parentPrefix = folder.pathSegments.dropLast(1).joinToString("/").let {
                if (it.isEmpty()) "/" else "/$it/"
            }
            val leaf = folder.title.ifBlank { folder.pathSegments.lastOrNull().orEmpty() }
            val isFlyingOrigin = flipFlying && partAnchorRow == index

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .graphicsLayer {
                        if (partAnchorRow != null) {
                            val p = recedeProgressProvider().coerceIn(0f, 1f)
                            translationY = siblingPartOffsetPx(index, partAnchorRow, p, maxShiftPx)
                            alpha = if (partAnchorRow != index) (1f - p).coerceIn(0f, 1f) else 1f
                        }
                    }
                    .clickable { onFolderClick(folder, index, leafRects[folderPath]) },
            ) {
                if (isPlayingFolder) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(palette.ink),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = parentPrefix,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = leaf,
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isPlayingFolder) palette.ink else palette.textPrimary,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .alpha(if (isFlyingOrigin) 0f else 1f)
                                .captureHostBounds { leafRects[folderPath] = it },
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "${folder.songCount}T",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = palette.textSecondary,
                    )
                }
                HorizontalDivider(
                    thickness = 1.dp,
                    color = palette.hairline,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@Composable
private fun SpatialPlaylistsTab(
    playlists: List<UserPlaylist>,
    library: MusicLibrary,
    remoteSongs: List<Song>,
    currentSong: Song?,
    flyingPlaylistId: String?,
    bottomClearance: Dp,
    onCreatePlaylist: () -> Unit,
    onImportPlaylist: () -> Unit,
    onPlaylistClick: (UserPlaylist, Rect?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val remoteById = remember(remoteSongs) { remoteSongs.associateBy { it.id } }
    val collageRects = remember { HashMap<String, Rect>() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 28.dp),
    ) {
        item(key = "playlists_eyebrow") {
            SpatialEyebrowBar(
                leftLabel = "${playlists.size} PLAYLISTS",
                actions = {
                    SpatialEyebrowAction(label = "+ 新建", highlighted = true, onClick = onCreatePlaylist)
                    SpatialEyebrowAction(label = "导入", onClick = onImportPlaylist)
                },
            )
        }
        itemsIndexed(items = playlists, key = { _, pl -> pl.id }) { _, playlist ->
            val resolvedSongs = remember(playlist.songIds, library.songs, remoteById) {
                playlist.songIds.mapNotNull { id -> library.songById(id) ?: remoteById[id] }
            }
            val totalSec = remember(resolvedSongs) { resolvedSongs.sumOf { it.durationSec.coerceAtLeast(0) } }
            val isPlayingPlaylist = currentSong != null && currentSong.id in playlist.songIds

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .clickable { onPlaylistClick(playlist, collageRects[playlist.id]) },
            ) {
                if (isPlayingPlaylist) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(palette.ink),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpatialCollageCover(
                        songs = resolvedSongs,
                        modifier = Modifier
                            .size(48.dp)
                            .alpha(if (flyingPlaylistId == playlist.id) 0f else 1f)
                            .captureHostBounds { collageRects[playlist.id] = it },
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = playlist.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isPlayingPlaylist) palette.ink else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${resolvedSongs.size} 首曲目",
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "${resolvedSongs.size}T · ${formatSpatialClock(totalSec * 1000)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        color = palette.textSecondary,
                    )
                }
                HorizontalDivider(
                    thickness = 1.dp,
                    color = palette.hairline,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@Composable
private fun SpatialSettingsIndexTab(
    library: MusicLibrary,
    uiSettings: AppUiSettings,
    partAnchorRow: Int?,
    flipFlying: Boolean,
    recedeProgressProvider: () -> Float,
    bottomClearance: Dp,
    onSelectCategory: (SettingsCategory, Int, Rect?) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSoundFx: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val density = LocalDensity.current
    val titleRects = remember { HashMap<SettingsCategory, Rect>() }
    val maxShiftPx = with(density) { 44.dp.toPx() }
    val isDark = uiSettings.isDarkTheme()

    val summaries: Map<SettingsCategory, String> = mapOf(
        SettingsCategory.APPEARANCE to "${if (isDark) "深色暗房" else "浅色棉纸"} · ${uiSettings.spatialAccentSource.settingsLabel}",
        SettingsCategory.PLAYBACK to "${uiSettings.playerCoverFlowMode.settingsLabel} · ${uiSettings.playerLowerBackground.settingsLabel}",
        SettingsCategory.LYRICS to "${uiSettings.lyricsPageAlignment.settingsLabel} · ${uiSettings.lyricsPageTheme.settingsLabel}",
        SettingsCategory.LIBRARY to "${library.songs.size} 曲 · ${library.totalSizeMb} MB",
        SettingsCategory.AUDIO to "USB 独占 · EQ · ReplayGain",
        SettingsCategory.DIAGNOSTICS to "调试 · 权限 · ExoPlayer",
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomClearance + 28.dp),
    ) {
        itemsIndexed(SettingsCategory.entries) { index, category ->
            val idxLabel = (index + 1).toString().padStart(2, '0')
            val isFlyingOrigin = flipFlying && partAnchorRow == index

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .graphicsLayer {
                        if (partAnchorRow != null) {
                            val p = recedeProgressProvider().coerceIn(0f, 1f)
                            translationY = siblingPartOffsetPx(index, partAnchorRow, p, maxShiftPx)
                            alpha = if (partAnchorRow != index) (1f - p).coerceIn(0f, 1f) else 1f
                        }
                    }
                    .clickable { onSelectCategory(category, index, titleRects[category]) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = idxLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            color = palette.textMuted,
                        )
                        Text(
                            text = category.title,
                            style = TextStyle(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            modifier = Modifier
                                .alpha(if (isFlyingOrigin) 0f else 1f)
                                .captureHostBounds { titleRects[category] = it },
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = summaries[category].orEmpty(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "›",
                            fontSize = 14.sp,
                            color = palette.textMuted,
                        )
                    }
                }
                HorizontalDivider(
                    thickness = 1.dp,
                    color = palette.hairline,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        item(key = "settings_quick_tools") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    text = "EQ 均衡器 ›",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.ink,
                    modifier = Modifier.clickable(onClick = onOpenEqualizer).padding(vertical = 4.dp),
                )
                Text(
                    text = "音效实验室 ›",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary,
                    modifier = Modifier.clickable(onClick = onOpenSoundFx).padding(vertical = 4.dp),
                )
                Text(
                    text = "关于 Mica ›",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary,
                    modifier = Modifier.clickable(onClick = onOpenAbout).padding(vertical = 4.dp),
                )
            }
        }

        item(key = "settings_footer") {
            Text(
                text = "MICA · SPATIAL CONTINUITY · PLAN A",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                color = palette.textMuted,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
    }
}
