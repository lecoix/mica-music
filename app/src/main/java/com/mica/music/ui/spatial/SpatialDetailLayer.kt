package com.mica.music.ui.spatial

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.util.lerp
import com.mica.music.data.AlbumBrowseKey
import com.mica.music.data.AppShellTheme
import com.mica.music.data.AppThemeMode
import com.mica.music.data.AppUiSettings
import com.mica.music.data.LibraryBrowseDetails
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.data.SpatialDockPolicy
import com.mica.music.ui.screens.settings.SettingsCategory
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val SpatialDetailTopBarHeight = 52.dp

/**
 * 二级详情层：
 * - 专辑 B3 档案头（116dp 封面 + 2×3 声学规格表 + 三列 hairline 工具栏 + 歌曲槽位列表）
 * - 艺术家档案（大标题 + 横滑专辑带 + 歌曲槽位列表）
 * - 文件夹（可点击交互式面包屑 + 子目录 + 歌曲槽位列表）
 * - 歌单（96dp 四宫格 + 工具栏 + 歌曲槽位列表）
 * - 设置子页（瑞士排版流 + 0dp 底部选单触发 + 0.72× 外观编辑舞台入口 + 完整现网设置直达）
 *
 * [openProgress] 0f = 完全收起，1f = 完全展开（由进场 340ms / 退场 260ms / 1:1 Predictive Back 驱动）。
 */
@Composable
internal fun SpatialDetailLayer(
    detail: SpatialDetail,
    openProgressProvider: () -> Float,
    flipFlying: Boolean,
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    remoteSongs: List<Song>,
    currentSong: Song?,
    uiSettings: AppUiSettings,
    statusBarTop: Dp,
    bottomClearance: Dp,
    onBack: () -> Unit,
    onNavigateDetail: (SpatialDetail) -> Unit,
    onPlayFromQueue: (List<Song>, Song) -> Unit,
    onAddSongsToPlaylist: (List<Song>) -> Unit,
    onAppendSongsToQueue: (List<Song>) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onOpenThemeEditStage: () -> Unit,
    onOpenAccentPicker: () -> Unit,
    onOpenCanvasPicker: () -> Unit,
    onOpenFullSettings: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSoundFx: () -> Unit,
    onShowToast: (String) -> Unit,
    onHeroRectMeasured: (Rect) -> Unit,
    onDetailListTopInHostMeasured: (Float) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSpatialPalette.current
    val hostOriginProvider = LocalSpatialHostOrigin.current
    val listTopInHostRef = remember { floatArrayOf(0f) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                // 二级层原地淡入淡出，禁止附加 horizontal translationX，避免首帧偏移所有 FLIP 目标英雄坐标
                alpha = openProgressProvider().coerceIn(0f, 1f)
            }
            .background(palette.canvas)
            .padding(top = statusBarTop),
    ) {
        // 顶栏（返回 + 单行面包屑或上下文等宽标签）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(SpatialDetailTopBarHeight)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = "返回",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
            when (detail) {
                is SpatialDetail.Album -> {
                    val albumSongs = remember(library.songs, detail.key) { library.songsForAlbum(detail.key) }
                    val year = albumSongs.firstOrNull { it.year > 0 }?.year?.toString()
                    DetailTopLabel(if (year != null) "ALBUM · $year" else "ALBUM ARCHIVE")
                }

                is SpatialDetail.Artist -> DetailTopLabel("ARTIST ARCHIVE")

                is SpatialDetail.Folder -> {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "ROOT",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            modifier = Modifier
                                .clickable(onClick = onBack)
                                .padding(horizontal = 3.dp, vertical = 2.dp),
                        )
                        detail.pathSegments.forEachIndexed { idx, seg ->
                            Text(
                                text = "/",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = palette.textMuted.copy(alpha = 0.5f),
                            )
                            val isLeaf = idx == detail.pathSegments.lastIndex
                            Text(
                                text = seg,
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = if (isLeaf) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isLeaf) palette.ink else palette.textMuted,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                                modifier = Modifier
                                    .then(
                                        if (isLeaf) {
                                            Modifier
                                                .padding(horizontal = 3.dp, vertical = 2.dp)
                                                .alpha(if (flipFlying) 0f else 1f)
                                                .captureHostBounds(onHeroRectMeasured)
                                        } else {
                                            Modifier
                                                .clickable {
                                                    onNavigateDetail(
                                                        SpatialDetail.Folder(
                                                            pathSegments = detail.pathSegments.take(idx + 1),
                                                        ),
                                                    )
                                                }
                                                .padding(horizontal = 3.dp, vertical = 2.dp)
                                        },
                                    ),
                            )
                        }
                    }
                }

                is SpatialDetail.Playlist -> {
                    val pl = playlistStore.playlists.firstOrNull { it.id == detail.id }
                    DetailTopLabel("PLAYLIST · ${pl?.songIds?.size ?: 0} TRACKS")
                }

                is SpatialDetail.Settings -> {
                    val idxLabel = (detail.category.ordinal + 1).toString().padStart(2, '0')
                    DetailTopLabel("SETTINGS · $idxLabel")
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    val localTop = coords.positionInRoot().y - hostOriginProvider().y
                    if (kotlin.math.abs(listTopInHostRef[0] - localTop) > 0.5f) {
                        listTopInHostRef[0] = localTop
                        onDetailListTopInHostMeasured(localTop)
                    }
                },
        ) {
            when (detail) {
                is SpatialDetail.Album -> SpatialAlbumB3Detail(
                    detail = detail,
                    flipFlying = flipFlying,
                    library = library,
                    currentSong = currentSong,
                    stripParentheses = uiSettings.stripSongTitleParentheses,
                    listTopInRootProvider = { listTopInHostRef[0] },
                    bottomClearance = bottomClearance,
                    onHeroRectMeasured = onHeroRectMeasured,
                    onPlayFromQueue = onPlayFromQueue,
                    onAddToPlaylist = onAddSongsToPlaylist,
                    onAppendToQueue = onAppendSongsToQueue,
                    onSongMoreClick = onSongMoreClick,
                    onSlotSourceChanged = onSlotSourceChanged,
                    onRegisterJumpToPlaying = onRegisterJumpToPlaying,
                )

                is SpatialDetail.Artist -> SpatialArtistDetail(
                    detail = detail,
                    flipFlying = flipFlying,
                    library = library,
                    currentSong = currentSong,
                    stripParentheses = uiSettings.stripSongTitleParentheses,
                    listTopInRootProvider = { listTopInHostRef[0] },
                    bottomClearance = bottomClearance,
                    onHeroRectMeasured = onHeroRectMeasured,
                    onOpenAlbum = onNavigateDetail,
                    onPlayFromQueue = onPlayFromQueue,
                    onSongMoreClick = onSongMoreClick,
                    onSlotSourceChanged = onSlotSourceChanged,
                    onRegisterJumpToPlaying = onRegisterJumpToPlaying,
                )

                is SpatialDetail.Folder -> SpatialFolderDetail(
                    detail = detail,
                    library = library,
                    currentSong = currentSong,
                    stripParentheses = uiSettings.stripSongTitleParentheses,
                    listTopInRootProvider = { listTopInHostRef[0] },
                    bottomClearance = bottomClearance,
                    onOpenSubFolder = { subPath ->
                        onNavigateDetail(SpatialDetail.Folder(pathSegments = subPath))
                    },
                    onPlayFromQueue = onPlayFromQueue,
                    onSongMoreClick = onSongMoreClick,
                    onSlotSourceChanged = onSlotSourceChanged,
                    onRegisterJumpToPlaying = onRegisterJumpToPlaying,
                )

                is SpatialDetail.Playlist -> SpatialPlaylistDetail(
                    detail = detail,
                    flipFlying = flipFlying,
                    library = library,
                    playlistStore = playlistStore,
                    remoteSongs = remoteSongs,
                    currentSong = currentSong,
                    stripParentheses = uiSettings.stripSongTitleParentheses,
                    listTopInRootProvider = { listTopInHostRef[0] },
                    bottomClearance = bottomClearance,
                    onHeroRectMeasured = onHeroRectMeasured,
                    onPlayFromQueue = onPlayFromQueue,
                    onAppendToQueue = onAppendSongsToQueue,
                    onSongMoreClick = onSongMoreClick,
                    onSlotSourceChanged = onSlotSourceChanged,
                    onRegisterJumpToPlaying = onRegisterJumpToPlaying,
                )

                is SpatialDetail.Settings -> {
                    LaunchedEffect(detail) {
                        onSlotSourceChanged(null)
                        onRegisterJumpToPlaying(null)
                    }
                    SpatialSettingsSubpage(
                        category = detail.category,
                        flipFlying = flipFlying,
                        library = library,
                        uiSettings = uiSettings,
                        bottomClearance = bottomClearance,
                        onHeroRectMeasured = onHeroRectMeasured,
                        onOpenThemeEditStage = onOpenThemeEditStage,
                        onOpenAccentPicker = onOpenAccentPicker,
                        onOpenCanvasPicker = onOpenCanvasPicker,
                        onOpenFullSettings = onOpenFullSettings,
                        onOpenEqualizer = onOpenEqualizer,
                        onOpenSoundFx = onOpenSoundFx,
                        onShowToast = onShowToast,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailTopLabel(text: String) {
    val palette = LocalSpatialPalette.current
    Text(
        text = text,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.5.sp,
        letterSpacing = 0.8.sp,
        color = palette.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SpatialAlbumB3Detail(
    detail: SpatialDetail.Album,
    flipFlying: Boolean,
    library: MusicLibrary,
    currentSong: Song?,
    stripParentheses: Boolean,
    listTopInRootProvider: () -> Float,
    bottomClearance: Dp,
    onHeroRectMeasured: (Rect) -> Unit,
    onPlayFromQueue: (List<Song>, Song) -> Unit,
    onAddToPlaylist: (List<Song>) -> Unit,
    onAppendToQueue: (List<Song>) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val albumSongs = remember(library.songs, detail.key) {
        LibraryBrowseDetails.albumDetail(library.songsForAlbum(detail.key)).orderedSongs
    }
    val metrics = remember(albumSongs) { computeAlbumArchiveMetrics(albumSongs) }
    val activeIdx = remember(albumSongs, currentSong?.id) {
        val id = currentSong?.id ?: return@remember -1
        albumSongs.indexOfFirst { it.id == id }
    }

    LaunchedEffect(listState, activeIdx) {
        onSlotSourceChanged(
            if (activeIdx >= 0) {
                SpatialScrollSlotSource(
                    listState = listState,
                    activeSongIndex = activeIdx,
                    headerItemCount = 2,
                    listTopInRootPxProvider = listTopInRootProvider,
                )
            } else {
                null
            },
        )
        if (activeIdx >= 0) {
            onRegisterJumpToPlaying {
                scope.launch { listState.animateScrollToItem((activeIdx + 1).coerceAtLeast(0)) }
            }
        } else {
            onRegisterJumpToPlaying(null)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 28.dp),
    ) {
        item(key = "album_b3_head") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpatialCoverBox(
                        albumArtUri = detail.albumArtUri ?: albumSongs.firstOrNull()?.albumArtUri,
                        fallbackColor = Color(detail.coverColorArgb),
                        modifier = Modifier
                            .size(116.dp)
                            .alpha(if (flipFlying) 0f else 1f)
                            .captureHostBounds(onHeroRectMeasured),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(116.dp)
                            .background(palette.hairline),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            B3MetaCell("YEAR", metrics.yearLabel, Modifier.weight(1f))
                            B3MetaCell("FORMAT", metrics.formatLabel, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            B3MetaCell("RATE", metrics.sampleRateLabel, Modifier.weight(1f))
                            B3MetaCell("DEPTH", metrics.bitDepthLabel, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            B3MetaCell("LENGTH", metrics.totalDurationLabel, Modifier.weight(1f))
                            B3MetaCell("TRACKS", metrics.trackCountLabel, Modifier.weight(1f))
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = detail.title,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = detail.artist.ifBlank { albumSongs.firstOrNull()?.artist.orEmpty() },
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item(key = "album_b3_toolbar") {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    B3ToolbarButton("播放全部", highlighted = true, Modifier.weight(1f)) {
                        albumSongs.firstOrNull()?.let { onPlayFromQueue(albumSongs, it) }
                    }
                    Box(Modifier.width(1.dp).height(20.dp).background(palette.hairline))
                    B3ToolbarButton("加入歌单", highlighted = false, Modifier.weight(1f)) {
                        if (albumSongs.isNotEmpty()) onAddToPlaylist(albumSongs)
                    }
                    Box(Modifier.width(1.dp).height(20.dp).background(palette.hairline))
                    B3ToolbarButton("加入队列", highlighted = false, Modifier.weight(1f)) {
                        if (albumSongs.isNotEmpty()) onAppendToQueue(albumSongs)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }
        }

        itemsIndexed(items = albumSongs, key = { _, song -> song.id }) { idx, song ->
            SpatialTrackRow(
                song = song,
                cueIndexLabel = formatTrackCueIndex(idx),
                stripParentheses = stripParentheses,
                isActiveSlot = idx == activeIdx,
                onClick = { onPlayFromQueue(albumSongs, song) },
                onMoreClick = { onSongMoreClick(song) },
            )
        }
    }
}

@Composable
private fun B3MetaCell(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalSpatialPalette.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 8.5.sp,
            letterSpacing = 0.8.sp,
            color = palette.textMuted,
        )
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun B3ToolbarButton(
    label: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) palette.ink else palette.textPrimary,
        )
    }
}

@Composable
private fun SpatialArtistDetail(
    detail: SpatialDetail.Artist,
    flipFlying: Boolean,
    library: MusicLibrary,
    currentSong: Song?,
    stripParentheses: Boolean,
    listTopInRootProvider: () -> Float,
    bottomClearance: Dp,
    onHeroRectMeasured: (Rect) -> Unit,
    onOpenAlbum: (SpatialDetail) -> Unit,
    onPlayFromQueue: (List<Song>, Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val artistSongs = remember(library.songs, detail.name) { library.songsForArtist(detail.name) }
    val artistAlbums = remember(artistSongs) { LibraryBrowseDetails.artistAlbumSections(artistSongs) }
    val activeIdx = remember(artistSongs, currentSong?.id) {
        val id = currentSong?.id ?: return@remember -1
        artistSongs.indexOfFirst { it.id == id }
    }

    val headerCount = if (artistAlbums.isNotEmpty()) 2 else 1
    LaunchedEffect(listState, activeIdx, headerCount) {
        onSlotSourceChanged(
            if (activeIdx >= 0) {
                SpatialScrollSlotSource(
                    listState = listState,
                    activeSongIndex = activeIdx,
                    headerItemCount = headerCount,
                    listTopInRootPxProvider = listTopInRootProvider,
                )
            } else {
                null
            },
        )
        if (activeIdx >= 0) {
            onRegisterJumpToPlaying {
                scope.launch { listState.animateScrollToItem((activeIdx + headerCount - 1).coerceAtLeast(0)) }
            }
        } else {
            onRegisterJumpToPlaying(null)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 28.dp),
    ) {
        item(key = "artist_head") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = detail.name,
                    style = TextStyle(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .alpha(if (flipFlying) 0f else 1f)
                        .captureHostBounds(onHeroRectMeasured),
                )
                Text(
                    text = "${artistAlbums.size} ALBUMS · ${artistSongs.size} TRACKS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = palette.textSecondary,
                )
            }
        }

        if (artistAlbums.isNotEmpty()) {
            item(key = "artist_album_strip") {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        artistAlbums.forEach { album ->
                            Column(
                                modifier = Modifier
                                    .width(104.dp)
                                    .clickable {
                                        onOpenAlbum(
                                            SpatialDetail.Album(
                                                key = album.key,
                                                title = album.title,
                                                artist = detail.name,
                                                albumArtUri = album.albumArtUri,
                                                coverColorArgb = album.coverColorArgb,
                                            ),
                                        )
                                    },
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                SpatialCoverBox(
                                    albumArtUri = album.albumArtUri,
                                    fallbackColor = Color(album.coverColorArgb),
                                    modifier = Modifier.size(104.dp),
                                )
                                Text(
                                    text = album.title,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${if (album.year > 0) "${album.year} · " else ""}${album.songs.size}T",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp,
                                    color = palette.textMuted,
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                }
            }
        }

        itemsIndexed(items = artistSongs, key = { _, song -> song.id }) { idx, song ->
            SpatialTrackRow(
                song = song,
                cueIndexLabel = formatTrackCueIndex(idx),
                stripParentheses = stripParentheses,
                isActiveSlot = idx == activeIdx,
                onClick = { onPlayFromQueue(artistSongs, song) },
                onMoreClick = { onSongMoreClick(song) },
            )
        }
    }
}

@Composable
private fun SpatialFolderDetail(
    detail: SpatialDetail.Folder,
    library: MusicLibrary,
    currentSong: Song?,
    stripParentheses: Boolean,
    listTopInRootProvider: () -> Float,
    bottomClearance: Dp,
    onOpenSubFolder: (List<String>) -> Unit,
    onPlayFromQueue: (List<Song>, Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val subFolders = remember(library.songs, detail.pathSegments) {
        library.folderGroups(detail.pathSegments)
    }
    val directSongs = remember(library.songs, detail.pathSegments) {
        library.songsInFolder(detail.pathSegments).ifEmpty { library.songsForFolder(detail.pathSegments) }
    }
    val activeIdx = remember(directSongs, currentSong?.id) {
        val id = currentSong?.id ?: return@remember -1
        directSongs.indexOfFirst { it.id == id }
    }

    LaunchedEffect(listState, activeIdx, subFolders.size) {
        onSlotSourceChanged(
            if (activeIdx >= 0) {
                SpatialScrollSlotSource(
                    listState = listState,
                    activeSongIndex = activeIdx,
                    headerItemCount = subFolders.size,
                    listTopInRootPxProvider = listTopInRootProvider,
                )
            } else {
                null
            },
        )
        if (activeIdx >= 0) {
            onRegisterJumpToPlaying {
                scope.launch { listState.animateScrollToItem((activeIdx + subFolders.size - 1).coerceAtLeast(0)) }
            }
        } else {
            onRegisterJumpToPlaying(null)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 28.dp),
    ) {
        itemsIndexed(items = subFolders, key = { _, sf -> "sf_${sf.pathSegments.joinToString("/")}" }) { _, sf ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clickable { onOpenSubFolder(sf.pathSegments) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "/${sf.title}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "${sf.songCount}T ›",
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

        itemsIndexed(items = directSongs, key = { _, song -> song.id }) { idx, song ->
            SpatialTrackRow(
                song = song,
                cueIndexLabel = formatTrackCueIndex(idx),
                stripParentheses = stripParentheses,
                isActiveSlot = idx == activeIdx,
                onClick = { onPlayFromQueue(directSongs, song) },
                onMoreClick = { onSongMoreClick(song) },
            )
        }
    }
}

@Composable
private fun SpatialPlaylistDetail(
    detail: SpatialDetail.Playlist,
    flipFlying: Boolean,
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    remoteSongs: List<Song>,
    currentSong: Song?,
    stripParentheses: Boolean,
    listTopInRootProvider: () -> Float,
    bottomClearance: Dp,
    onHeroRectMeasured: (Rect) -> Unit,
    onPlayFromQueue: (List<Song>, Song) -> Unit,
    onAppendToQueue: (List<Song>) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onSlotSourceChanged: (SpatialScrollSlotSource?) -> Unit,
    onRegisterJumpToPlaying: ((() -> Unit)?) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val playlist = playlistStore.playlists.firstOrNull { it.id == detail.id }
    val remoteById = remember(remoteSongs) { remoteSongs.associateBy { it.id } }
    val songs = remember(playlist, library.songs, remoteById) {
        playlist?.songIds?.mapNotNull { id -> library.songById(id) ?: remoteById[id] } ?: emptyList()
    }
    val totalSec = remember(songs) { songs.sumOf { it.durationSec.coerceAtLeast(0) } }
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
                    headerItemCount = 2,
                    listTopInRootPxProvider = listTopInRootProvider,
                )
            } else {
                null
            },
        )
        if (activeIdx >= 0) {
            onRegisterJumpToPlaying {
                scope.launch { listState.animateScrollToItem((activeIdx + 1).coerceAtLeast(0)) }
            }
        } else {
            onRegisterJumpToPlaying(null)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 28.dp),
    ) {
        item(key = "pl_head") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpatialCollageCover(
                    songs = songs,
                    modifier = Modifier
                        .size(96.dp)
                        .alpha(if (flipFlying) 0f else 1f)
                        .captureHostBounds(onHeroRectMeasured),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = playlist?.name ?: "歌单",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${songs.size} TRACKS · ${formatSpatialClock(totalSec * 1000)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = palette.ink,
                    )
                }
            }
        }

        item(key = "pl_toolbar") {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    B3ToolbarButton("播放全部", highlighted = true, Modifier.weight(1f)) {
                        songs.firstOrNull()?.let { onPlayFromQueue(songs, it) }
                    }
                    Box(Modifier.width(1.dp).height(20.dp).background(palette.hairline))
                    B3ToolbarButton("加入队列", highlighted = false, Modifier.weight(1f)) {
                        if (songs.isNotEmpty()) onAppendToQueue(songs)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }
        }

        itemsIndexed(items = songs, key = { _, song -> song.id }) { idx, song ->
            SpatialTrackRow(
                song = song,
                cueIndexLabel = formatTrackCueIndex(idx),
                stripParentheses = stripParentheses,
                isActiveSlot = idx == activeIdx,
                onClick = { onPlayFromQueue(songs, song) },
                onMoreClick = { onSongMoreClick(song) },
            )
        }
    }
}

@Composable
private fun SpatialSettingsSubpage(
    category: SettingsCategory,
    flipFlying: Boolean,
    library: MusicLibrary,
    uiSettings: AppUiSettings,
    bottomClearance: Dp,
    onHeroRectMeasured: (Rect) -> Unit,
    onOpenThemeEditStage: () -> Unit,
    onOpenAccentPicker: () -> Unit,
    onOpenCanvasPicker: () -> Unit,
    onOpenFullSettings: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSoundFx: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val palette = LocalSpatialPalette.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomClearance + 32.dp),
    ) {
        item(key = "set_sub_head") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = category.title,
                    style = TextStyle(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .alpha(if (flipFlying) 0f else 1f)
                        .captureHostBounds(onHeroRectMeasured),
                )
                Text(
                    text = category.subtitle,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = palette.textSecondary,
                )
            }
            HorizontalDivider(thickness = 1.dp, color = palette.hairline)
        }

        when (category) {
            SettingsCategory.APPEARANCE -> {
                item(key = "set_group_shell") { SettingsGroupHeader("SHELL & THEME") }
                item(key = "set_shell_mode") {
                    SettingsInlineChoiceRow(
                        title = "界面主题",
                        desc = "可在瑞士一镜与经典云母间随时切换",
                        options = AppShellTheme.entries.map { it.settingsLabel },
                        selectedIndex = uiSettings.appShellTheme.ordinal,
                        onSelect = { uiSettings.updateAppShellTheme(AppShellTheme.entries[it]) },
                    )
                }
                item(key = "set_env_mode") {
                    SettingsInlineChoiceRow(
                        title = "环境主题",
                        desc = "浅色棉纸 / 深色暗房 / 跟随系统",
                        options = listOf("系统", "浅色", "深色"),
                        selectedIndex = uiSettings.themeMode.ordinal,
                        onSelect = { uiSettings.updateThemeMode(AppThemeMode.entries[it]) },
                    )
                }
                item(key = "set_dock_policy") {
                    SettingsInlineChoiceRow(
                        title = "磁吸策略",
                        desc = "双向（顶+底）或单向底吸（单手优先）",
                        options = SpatialDockPolicy.entries.map { it.settingsLabel },
                        selectedIndex = uiSettings.spatialDockPolicy.ordinal,
                        onSelect = { uiSettings.updateSpatialDockPolicy(SpatialDockPolicy.entries[it]) },
                    )
                }
                item(key = "set_accent_picker") {
                    SettingsNavValueRow(
                        title = "墨色来源",
                        desc = "弹出 0dp 底部选单（磁吸行自动下沉避让）",
                        value = "${uiSettings.spatialAccentSource.settingsLabel} ›",
                        highlighted = true,
                        swatchColor = palette.ink,
                        onClick = onOpenAccentPicker,
                    )
                }
                item(key = "set_canvas_picker") {
                    SettingsNavValueRow(
                        title = "画布底色",
                        desc = "全局微染画布或暗房纯黑",
                        value = "${uiSettings.spatialCanvasMode.settingsLabel} ›",
                        highlighted = false,
                        onClick = onOpenCanvasPicker,
                    )
                }
            }

            SettingsCategory.PLAYBACK -> {
                item(key = "set_hero_edit_stage") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.inkSweep)
                            .clickable(onClick = onOpenThemeEditStage)
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "外观与主题",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.ink,
                            )
                            Text(
                                text = "由底端磁吸行原地撑开成 0.72× 实时编辑舞台",
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${uiSettings.playerCoverFlowMode.settingsLabel} · ${uiSettings.playerLowerBackground.settingsLabel} ›",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.ink,
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                }
                item(key = "set_pb_group") { SettingsGroupHeader("BEHAVIOR & MEDIA") }
                item(key = "set_pb_screen_on") {
                    SettingsToggleValueRow(
                        title = "播放时屏幕常亮",
                        checked = uiSettings.keepScreenOnWhenPlaying,
                        onToggle = { uiSettings.updateKeepScreenOnWhenPlaying(!uiSettings.keepScreenOnWhenPlaying) },
                    )
                }
                item(key = "set_pb_brackets") {
                    SettingsToggleValueRow(
                        title = "隐藏歌名括号内容",
                        checked = uiSettings.stripSongTitleParentheses,
                        onToggle = { uiSettings.updateStripSongTitleParentheses(!uiSettings.stripSongTitleParentheses) },
                    )
                }
                item(key = "set_pb_mv") {
                    SettingsToggleValueRow(
                        title = "音乐 MV 与动态封面",
                        checked = uiSettings.musicVideoEnabled,
                        onToggle = { uiSettings.updateMusicVideoEnabled(!uiSettings.musicVideoEnabled) },
                    )
                }
            }

            SettingsCategory.LYRICS -> {
                item(key = "set_lrc_group") { SettingsGroupHeader("LYRICS ENGINE") }
                item(key = "set_lrc_reading") {
                    SettingsToggleValueRow(
                        title = "显示读音 / 逐字注音",
                        checked = uiSettings.lyricReadingEnabled,
                        onToggle = { uiSettings.updateLyricReadingEnabled(!uiSettings.lyricReadingEnabled) },
                    )
                }
                item(key = "set_lrc_split") {
                    SettingsToggleValueRow(
                        title = "普通斜杠双语分行显示",
                        checked = uiSettings.lyricSplitEnabled,
                        onToggle = { uiSettings.updateLyricSplitEnabled(!uiSettings.lyricSplitEnabled) },
                    )
                }
                item(key = "set_lrc_notify") {
                    SettingsToggleValueRow(
                        title = "通知栏 / 外部歌词输出",
                        checked = uiSettings.notificationLyricsEnabled,
                        onToggle = { uiSettings.updateNotificationLyricsEnabled(!uiSettings.notificationLyricsEnabled) },
                    )
                }
            }

            SettingsCategory.LIBRARY -> {
                item(key = "set_lib_group") { SettingsGroupHeader("LIBRARY & SCAN") }
                item(key = "set_lib_rescan") {
                    SettingsNavValueRow(
                        title = "立即重新扫描曲库",
                        desc = "当前共 ${library.songs.size} 首 · ${library.totalSizeMb} MB",
                        value = if (library.isScanning) "扫描中…" else "执行 ›",
                        highlighted = true,
                        onClick = {
                            library.launchRescan()
                            onShowToast("已启动曲库增量/全量扫描")
                        },
                    )
                }
                item(key = "set_lib_remote") {
                    SettingsToggleValueRow(
                        title = "在顶栏显示远程曲库 Tab",
                        checked = uiSettings.remoteLibrarySidebarEnabled,
                        onToggle = { uiSettings.updateRemoteLibrarySidebarEnabled(!uiSettings.remoteLibrarySidebarEnabled) },
                    )
                }
            }

            SettingsCategory.AUDIO -> {
                item(key = "set_aud_group") { SettingsGroupHeader("AUDIO PIPELINE") }
                item(key = "set_aud_eq") {
                    SettingsNavValueRow(
                        title = "参数均衡器（EQ）",
                        desc = "曲线即推子 · 实时调节",
                        value = "打开 ›",
                        highlighted = true,
                        onClick = onOpenEqualizer,
                    )
                }
                item(key = "set_aud_fx") {
                    SettingsNavValueRow(
                        title = "音效实验室",
                        desc = "声场宽度 / 音色 / 混响 / 360°（USB 独占旁路）",
                        value = "打开 ›",
                        highlighted = false,
                        onClick = onOpenSoundFx,
                    )
                }
            }

            SettingsCategory.DIAGNOSTICS -> {
                item(key = "set_diag_group") { SettingsGroupHeader("SYSTEM & DIAGNOSTICS") }
                item(key = "set_diag_info") {
                    SettingsNavValueRow(
                        title = "完整系统与诊断中心",
                        desc = "元数据调试、空间音频、Offload 熔断与权限配置",
                        value = "进入 ›",
                        highlighted = true,
                        onClick = onOpenFullSettings,
                    )
                }
            }
        }

        item(key = "set_open_full_fallback") {
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            SettingsNavValueRow(
                title = "打开全部高级设置项",
                desc = "进入完整设置页（壁纸、USB 独占、远程曲库、外部歌词、排除目录等）",
                value = "全部 ›",
                highlighted = false,
                onClick = onOpenFullSettings,
            )
        }
    }
}

@Composable
private fun SettingsGroupHeader(label: String) {
    val palette = LocalSpatialPalette.current
    Text(
        text = label,
        fontFamily = FontFamily.Monospace,
        fontSize = 9.5.sp,
        letterSpacing = 1.sp,
        color = palette.textMuted,
        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsInlineChoiceRow(
    title: String,
    desc: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            Text(text = desc, fontSize = 11.sp, color = palette.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            options.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                Text(
                    text = label,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) palette.ink else palette.textMuted,
                    modifier = Modifier
                        .clickable { onSelect(idx) }
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsNavValueRow(
    title: String,
    desc: String,
    value: String,
    highlighted: Boolean,
    swatchColor: Color? = null,
    onClick: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            Text(text = desc, fontSize = 11.sp, color = palette.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (swatchColor != null) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(swatchColor),
                )
            }
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                color = if (highlighted) palette.ink else palette.textSecondary,
            )
        }
    }
}

@Composable
private fun SettingsToggleValueRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val palette = LocalSpatialPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
        Text(
            text = if (checked) "开" else "关",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal,
            color = if (checked) palette.ink else palette.textSecondary,
        )
    }
}

/**
 * 双向 FLIP 共享元素飞行舞台（进场 340ms、退场 260ms 及 1:1 Predictive Back 共用同一 GPU 变换引擎）。
 * 全部以固定基准尺寸布局并通过 graphicsLayer(TransformOrigin(0f, 0f)) 做亚像素平移与缩放，
 * 避免每帧重新布局图片/文字导致的掉帧与字体 hinting 抖动。
 */
@Composable
internal fun SpatialFlipStageOverlay(
    detail: SpatialDetail,
    heroRect: Rect?,
    progressProvider: () -> Float,
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    remoteSongs: List<Song>,
    modifier: Modifier = Modifier,
) {
    val originRect = when (detail) {
        is SpatialDetail.Album -> detail.originRect
        is SpatialDetail.Artist -> detail.originRect
        is SpatialDetail.Folder -> detail.originRect
        is SpatialDetail.Playlist -> detail.originRect
        is SpatialDetail.Settings -> detail.originRect
    } ?: return
    val targetRect = heroRect ?: return

    val density = LocalDensity.current
    val palette = LocalSpatialPalette.current

    Box(modifier = modifier.fillMaxSize()) {
        when (detail) {
            is SpatialDetail.Album -> {
                val baseW = maxOf(originRect.width, targetRect.width, 1f)
                val baseH = maxOf(originRect.height, targetRect.height, 1f)
                SpatialCoverBox(
                    albumArtUri = detail.albumArtUri,
                    fallbackColor = Color(detail.coverColorArgb),
                    modifier = Modifier
                        .width(with(density) { baseW.toDp() })
                        .height(with(density) { baseH.toDp() })
                        .graphicsLayer {
                            val p = progressProvider().coerceIn(0f, 1f)
                            val rect = lerpRect(originRect, targetRect, p)
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = rect.left
                            translationY = rect.top
                            scaleX = (rect.width / baseW).coerceAtLeast(0.01f)
                            scaleY = (rect.height / baseH).coerceAtLeast(0.01f)
                        },
                )
            }

            is SpatialDetail.Playlist -> {
                val pl = playlistStore.playlists.firstOrNull { it.id == detail.id }
                val remoteById = remember(remoteSongs) { remoteSongs.associateBy { it.id } }
                val songs = remember(pl, library.songs, remoteById) {
                    pl?.songIds?.mapNotNull { id -> library.songById(id) ?: remoteById[id] } ?: emptyList()
                }
                val baseW = maxOf(originRect.width, targetRect.width, 1f)
                val baseH = maxOf(originRect.height, targetRect.height, 1f)
                SpatialCollageCover(
                    songs = songs,
                    modifier = Modifier
                        .width(with(density) { baseW.toDp() })
                        .height(with(density) { baseH.toDp() })
                        .graphicsLayer {
                            val p = progressProvider().coerceIn(0f, 1f)
                            val rect = lerpRect(originRect, targetRect, p)
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = rect.left
                            translationY = rect.top
                            scaleX = (rect.width / baseW).coerceAtLeast(0.01f)
                            scaleY = (rect.height / baseH).coerceAtLeast(0.01f)
                        },
                )
            }

            is SpatialDetail.Artist -> {
                val startScale = 16f / 26f
                Text(
                    text = detail.name,
                    style = TextStyle(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer {
                        val p = progressProvider().coerceIn(0f, 1f)
                        val rect = lerpRect(originRect, targetRect, p)
                        val s = lerp(startScale, 1f, p)
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = rect.left
                        translationY = rect.top
                        scaleX = s
                        scaleY = s
                    },
                )
            }

            is SpatialDetail.Folder -> {
                val startScale = 12f / 11f
                Text(
                    text = detail.pathSegments.lastOrNull().orEmpty(),
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.ink,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer {
                        val p = progressProvider().coerceIn(0f, 1f)
                        val rect = lerpRect(originRect, targetRect, p)
                        val s = lerp(startScale, 1f, p)
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = rect.left
                        translationY = rect.top
                        scaleX = s
                        scaleY = s
                    },
                )
            }

            is SpatialDetail.Settings -> {
                val startScale = 15f / 26f
                Text(
                    text = detail.category.title,
                    style = TextStyle(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer {
                        val p = progressProvider().coerceIn(0f, 1f)
                        val rect = lerpRect(originRect, targetRect, p)
                        val s = lerp(startScale, 1f, p)
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = rect.left
                        translationY = rect.top
                        scaleX = s
                        scaleY = s
                    },
                )
            }
        }
    }
}
