package com.mica.music.ui.spatial

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.mica.music.data.AlbumBrowseSortField
import com.mica.music.data.AppUiSettings
import com.mica.music.data.ArtistBrowseSortField
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaylistStore
import com.mica.music.data.Song
import com.mica.music.data.SongLyricsOffsetStore
import com.mica.music.data.SortDirection
import com.mica.music.data.SpatialAccentSource
import com.mica.music.data.SpatialCanvasMode
import com.mica.music.data.preferences.LibraryBrowseSettings
import com.mica.music.playback.PlaybackProgressState
import com.mica.music.playback.PlaybackQueueState
import com.mica.music.playback.PlaybackSurfaceState
import com.mica.music.playback.SleepTimerController
import com.mica.music.ui.components.AddToPlaylistSheet
import com.mica.music.ui.components.BrowseGroupDisplaySheet
import com.mica.music.ui.components.LyricsOffsetSheet
import com.mica.music.ui.components.MicaConfirmDialog
import com.mica.music.ui.components.MicaTextInputDialog
import com.mica.music.ui.components.PlaybackQueueSheet
import com.mica.music.ui.components.PlaybackTuningSheet
import com.mica.music.ui.components.SleepTimerSheet
import com.mica.music.ui.components.SongActionMenuSheet
import com.mica.music.ui.components.SongMenuAction
import com.mica.music.ui.components.SongSortSheet
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.screens.NowPlayingActions
import com.mica.music.ui.screens.home.HomePlaybackActions
import com.mica.music.ui.screens.home.mergedBrowseSongs
import com.mica.music.ui.screens.home.recentSongsForPresentation
import com.mica.music.ui.system.homeStatusBarTopPadding
import com.mica.music.ui.theme.PlayerContentColors
import com.mica.music.ui.theme.rememberCoverColor
import com.mica.music.util.deleteSongEverywhere
import com.mica.music.util.openSongInTagEditor
import com.mica.music.util.shareSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 全站「瑞士一镜（Spatial Continuity Full-Loop）」一体化主题宿主。
 * 遵循 CONTEXT.md / PLAYER_PAGE_CONTRACT.md 边界：只消费只读状态与显式 actions，不直接依赖 PlayerController。
 */
@Composable
fun SpatialShellHost(
    library: MusicLibrary,
    playlistStore: PlaylistStore,
    remoteSongs: List<Song>,
    selectedRemoteSongs: List<Song>,
    surfaceState: PlaybackSurfaceState,
    progressStateProvider: () -> PlaybackProgressState,
    queueState: PlaybackQueueState,
    sleepTimer: SleepTimerController,
    nowPlayingActions: NowPlayingActions,
    homePlaybackActions: HomePlaybackActions,
    uiSettings: AppUiSettings,
    externalPlayerExpanded: Boolean,
    onExternalPlayerExpandedChange: (Boolean) -> Unit,
    onPlaySongFromList: (List<Song>, Song) -> Unit,
    onOpenFullSettings: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSoundFx: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenSongDetail: (String) -> Unit,
    onBrowseSmb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motionEnabled = rememberMicaMotionEnabled()

    val currentSong = surfaceState.currentSong
    val liveCoverColor = currentSong?.let { rememberCoverColor(it) }
    val isDark = uiSettings.isDarkTheme()

    val tabs = remember(uiSettings.remoteLibrarySidebarEnabled, remoteSongs.isNotEmpty()) {
        resolveSpatialTabs(includeRemote = uiSettings.remoteLibrarySidebarEnabled || remoteSongs.isNotEmpty())
    }
    var activeTab by remember { mutableStateOf(SpatialTab.TRACKS) }
    LaunchedEffect(tabs) {
        if (activeTab !in tabs) activeTab = SpatialTab.TRACKS
    }

    // 二级详情与双向 FLIP 动画进度（0f = 收起, 1f = 展开）
    var activeDetail by remember { mutableStateOf<SpatialDetail?>(null) }
    var detailHeroRect by remember { mutableStateOf<Rect?>(null) }
    val detailAnim = remember { Animatable(0f) }
    var detailPredictiveBack by remember { mutableStateOf<Float?>(null) }
    var isUndockingOnDetailExit by remember { mutableStateOf(false) }

    // 磁吸播放行四大层状态
    var playheadLayer by remember {
        mutableStateOf(if (externalPlayerExpanded) PlayheadLayer.PLAYER else PlayheadLayer.LIST)
    }
    var playerPredictiveBack by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(externalPlayerExpanded) {
        if (externalPlayerExpanded && playheadLayer == PlayheadLayer.LIST && currentSong != null) {
            playheadLayer = PlayheadLayer.PLAYER
        } else if (!externalPlayerExpanded && playheadLayer == PlayheadLayer.PLAYER) {
            playheadLayer = PlayheadLayer.LIST
        }
    }
    LaunchedEffect(playheadLayer) {
        val isPlayerExpanded = playheadLayer != PlayheadLayer.LIST
        if (isPlayerExpanded != externalPlayerExpanded) {
            onExternalPlayerExpandedChange(isPlayerExpanded)
        }
    }

    // 列表滚动与排序/搜索状态
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortSheetOpen by remember { mutableStateOf(false) }
    var browseSortSheetOpen by remember { mutableStateOf(false) }
    var albumSortField by remember { mutableStateOf(LibraryBrowseSettings.albumBrowseSortField(context)) }
    var albumSortDirection by remember { mutableStateOf(LibraryBrowseSettings.albumBrowseSortDirection(context)) }
    var artistSortField by remember { mutableStateOf(LibraryBrowseSettings.artistBrowseSortField(context)) }
    var artistSortDirection by remember { mutableStateOf(LibraryBrowseSettings.artistBrowseSortDirection(context)) }

    val tracksListState = rememberLazyListState()
    val remoteListState = rememberLazyListState()
    val recentListState = rememberLazyListState()

    // 磁吸槽位稳定数据源 + 跳回原位回调（不因滚动写状态，滚动零重组）
    var primarySlotSource by remember { mutableStateOf<SpatialScrollSlotSource?>(null) }
    var detailSlotSource by remember { mutableStateOf<SpatialScrollSlotSource?>(null) }
    var primaryJumpAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var detailJumpAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val hostOriginInRootRef = remember { floatArrayOf(0f, 0f) }
    var primaryViewportTopPx by remember { mutableFloatStateOf(Float.NaN) }
    var detailListTopPx by remember { mutableFloatStateOf(Float.NaN) }

    // 底部弹层 & 选单状态（打开任一弹层时触发磁吸行 YIELD_HIDDEN 下沉避让）
    var pickerRequest by remember { mutableStateOf<SpatialPickerRequest?>(null) }
    var actionMenuSong by remember { mutableStateOf<Song?>(null) }
    var addToPlaylistSongs by remember { mutableStateOf<List<Song>?>(null) }
    var pendingDeleteSong by remember { mutableStateOf<Song?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var queueSheetOpen by remember { mutableStateOf(false) }
    var sleepTimerSheetOpen by remember { mutableStateOf(false) }
    var tuningSheetOpen by remember { mutableStateOf(false) }
    var lyricsOffsetSheetOpen by remember { mutableStateOf(false) }

    // 顶部墨色 Toast
    var toastMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(1750L)
            toastMessage = null
        }
    }
    fun showToast(msg: String) {
        toastMessage = msg
    }

    val availablePlaylistSongs = remember(library.songs, remoteSongs, selectedRemoteSongs) {
        mergedBrowseSongs(library.songs, remoteSongs + selectedRemoteSongs)
    }
    val recentSongs = remember(library.songs, remoteSongs) {
        recentSongsForPresentation(library.songs, remoteSongs)
    }
    val playlistImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                } ?: error("无法读取歌单 JSON")
                playlistStore.importPlaylistJson(raw, availablePlaylistSongs)
            }
            result.fold(
                onSuccess = { imported ->
                    showToast("已导入 ${imported.playlist.name}（${imported.importedSongCount} 首）")
                },
                onFailure = { err ->
                    showToast(err.message ?: "歌单导入失败")
                },
            )
        }
    }

    fun openDetail(target: SpatialDetail) {
        detailHeroRect = null
        detailPredictiveBack = null
        isUndockingOnDetailExit = false
        activeDetail = target
        scope.launch {
            detailAnim.snapTo(0f)
            detailAnim.animateTo(
                targetValue = 1f,
                animationSpec = MicaMotion.tweenFloat(motionEnabled, 340),
            )
        }
    }

    fun closeDetailAnimated() {
        if (activeDetail == null) return
        val wasInFlow = detailSlotSource != null && playheadLayer == PlayheadLayer.LIST
        isUndockingOnDetailExit = wasInFlow
        scope.launch {
            detailAnim.animateTo(
                targetValue = 0f,
                animationSpec = MicaMotion.tweenFloat(motionEnabled, 260),
            )
            activeDetail = null
            detailHeroRect = null
            detailPredictiveBack = null
            isUndockingOnDetailExit = false
        }
    }

    // 1) 0.72× 编辑舞台或歌词页返回
    BackHandler(enabled = playheadLayer == PlayheadLayer.THEME_EDIT || playheadLayer == PlayheadLayer.LYRICS) {
        playheadLayer = when (playheadLayer) {
            PlayheadLayer.LYRICS -> PlayheadLayer.PLAYER
            PlayheadLayer.THEME_EDIT -> PlayheadLayer.LIST
            else -> PlayheadLayer.LIST
        }
    }

    // 2) 全屏播放页对接 Android 原生 PredictiveBackHandler（1:1 跟手收起）
    PredictiveBackHandler(enabled = playheadLayer == PlayheadLayer.PLAYER) { backEvents ->
        try {
            backEvents.collect { event ->
                playerPredictiveBack = event.progress.coerceIn(0f, 1f)
            }
            playheadLayer = PlayheadLayer.LIST
        } catch (_: CancellationException) {
            playheadLayer = PlayheadLayer.PLAYER
        } finally {
            playerPredictiveBack = null
        }
    }

    // 3) 0dp 底部选单返回
    BackHandler(enabled = pickerRequest != null && playheadLayer == PlayheadLayer.LIST) {
        pickerRequest = null
    }

    // 4) 二级详情层对接 Android 原生 PredictiveBackHandler（1:1 逆向 FLIP + 磁吸行离槽归底）
    PredictiveBackHandler(
        enabled = activeDetail != null && playheadLayer == PlayheadLayer.LIST && pickerRequest == null,
    ) { backEvents ->
        val wasEmbedded = detailSlotSource != null
        try {
            backEvents.collect { event ->
                val p = event.progress.coerceIn(0f, 1f)
                detailPredictiveBack = p
                isUndockingOnDetailExit = wasEmbedded && p > 0.15f
            }
            closeDetailAnimated()
        } catch (_: CancellationException) {
            detailPredictiveBack = null
            isUndockingOnDetailExit = false
            scope.launch {
                detailAnim.animateTo(1f, MicaMotion.tweenFloat(motionEnabled, 240))
            }
        }
    }

    // 5) 列表内搜索展开返回关闭搜索
    BackHandler(enabled = searchOpen && activeDetail == null && playheadLayer == PlayheadLayer.LIST) {
        searchOpen = false
        searchQuery = ""
    }

    val statusBarTop = homeStatusBarTopPadding(
        hideStatusBar = uiSettings.statusBarVisibilityMode.hidesOutsidePlayer,
    )
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val effectiveDetailProgressProvider: () -> Float = {
        if (activeDetail != null) {
            detailPredictiveBack?.let { (1f - it).coerceIn(0f, 1f) } ?: detailAnim.value
        } else {
            0f
        }
    }
    val flipFlying by remember(activeDetail, detailHeroRect) {
        derivedStateOf {
            val d = activeDetail ?: return@derivedStateOf false
            val hasOrigin = when (d) {
                is SpatialDetail.Album -> d.originRect != null
                is SpatialDetail.Artist -> d.originRect != null
                is SpatialDetail.Folder -> d.originRect != null
                is SpatialDetail.Playlist -> d.originRect != null
                is SpatialDetail.Settings -> d.originRect != null
            }
            if (!hasOrigin || detailHeroRect == null) return@derivedStateOf false
            val p = effectiveDetailProgressProvider()
            p > 0.005f && p < 0.995f
        }
    }

    val progressFractionProvider: () -> Float = remember(progressStateProvider, currentSong?.durationSec) {
        {
            val p = progressStateProvider()
            val dur = p.durationMs.takeIf { it > 0 }
                ?: ((currentSong?.durationSec ?: 1) * 1000).coerceAtLeast(1)
            (p.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }
    }

    SpatialPaletteProvider(
        coverColor = liveCoverColor,
        isDark = isDark,
        accentSource = uiSettings.spatialAccentSource,
        canvasMode = uiSettings.spatialCanvasMode,
    ) {
        val palette = LocalSpatialPalette.current

        CompositionLocalProvider(
            LocalSpatialHostOrigin provides { Offset(hostOriginInRootRef[0], hostOriginInRootRef[1]) },
        ) {
            BoxWithConstraints(
                modifier = modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        hostOriginInRootRef[0] = pos.x
                        hostOriginInRootRef[1] = pos.y
                    }
                    .background(palette.canvas),
            ) {
                val fullHeightPx = with(density) { maxHeight.toPx() }
                val fallbackHeaderBottomPx = with(density) { (statusBarTop + SpatialHeaderContentHeight + 1.dp).toPx() }
                val fallbackDetailTopEdgePx = with(density) { (statusBarTop + SpatialDetailTopBarHeight + 1.dp).toPx() }
                val headerBottomPx = if (primaryViewportTopPx.isNaN()) fallbackHeaderBottomPx else primaryViewportTopPx
                val detailTopEdgePx = if (detailListTopPx.isNaN()) fallbackDetailTopEdgePx else detailListTopPx
                val rowHeightPx = with(density) { SpatialTrackRowHeight.toPx() }
                val dockBottomYPx = fullHeightPx - with(density) { navBarBottom.toPx() } - rowHeightPx

            val anySheetOpen = pickerRequest != null ||
                sortSheetOpen ||
                browseSortSheetOpen ||
                actionMenuSong != null ||
                addToPlaylistSongs != null ||
                queueSheetOpen ||
                sleepTimerSheetOpen ||
                tuningSheetOpen ||
                lyricsOffsetSheetOpen

            val detailActiveNow = activeDetail != null && !isUndockingOnDetailExit
            val activeSlotSource = if (detailActiveNow) detailSlotSource else primarySlotSource
            val activeTopEdgePx = if (detailActiveNow) detailTopEdgePx else headerBottomPx
            val activeJumpAction = if (detailActiveNow) detailJumpAction else primaryJumpAction

            val bottomListClearance = navBarBottom + if (currentSong != null) SpatialTrackRowHeight else 0.dp
            val statusLabel = currentSong?.let {
                "${it.metadata.formatLabel} · ${it.metadata.sampleRateLabel}"
            } ?: "PLAN A · 瑞士一镜"

            // A) 顶栏（品牌 + 横向可扩展 Tab + 2dp 主墨色游标）
            SpatialAppHeader(
                tabs = tabs,
                activeTab = activeTab,
                statusLabel = statusLabel,
                statusBarTopPadding = statusBarTop,
                recedeProgressProvider = effectiveDetailProgressProvider,
                onSelectTab = { next ->
                    if (activeDetail != null) closeDetailAnimated()
                    activeTab = next
                },
            )

            // B) 一级根视图
            SpatialPrimaryViewport(
                tabs = tabs,
                activeTab = activeTab,
                detail = activeDetail,
                flipFlying = flipFlying,
                recedeProgressProvider = effectiveDetailProgressProvider,
                library = library,
                playlistStore = playlistStore,
                remoteSongs = remoteSongs,
                recentSongs = recentSongs,
                currentSong = currentSong,
                progressFractionProvider = progressFractionProvider,
                uiSettings = uiSettings,
                searchOpen = searchOpen,
                searchQuery = searchQuery,
                albumSortField = albumSortField,
                albumSortDirection = albumSortDirection,
                artistSortField = artistSortField,
                artistSortDirection = artistSortDirection,
                tracksListState = tracksListState,
                remoteListState = remoteListState,
                recentListState = recentListState,
                bottomClearance = bottomListClearance,
                onSwitchTab = { activeTab = it },
                onToggleSearch = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                },
                onSearchQueryChange = { searchQuery = it },
                onOpenSortSheet = { sortSheetOpen = true },
                onOpenBrowseSortSheet = { browseSortSheetOpen = true },
                onPlayFromQueue = { queue, song -> onPlaySongFromList(queue, song) },
                onSongMoreClick = { song -> actionMenuSong = song },
                onOpenDetail = ::openDetail,
                onCreatePlaylist = { showCreatePlaylistDialog = true },
                onImportPlaylist = { playlistImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                onOpenEqualizer = onOpenEqualizer,
                onOpenSoundFx = onOpenSoundFx,
                onOpenAbout = onOpenAbout,
                onBrowseSmb = onBrowseSmb,
                onViewportTopInHostMeasured = { primaryViewportTopPx = it },
                onSlotSourceChanged = { primarySlotSource = it },
                onRegisterJumpToPlaying = { primaryJumpAction = it },
                modifier = Modifier.padding(top = statusBarTop + SpatialHeaderContentHeight + 1.dp),
            )

            // C) 二级详情层（支持 B3 / 艺术家 / 文件夹面包屑 / 歌单 / 设置子页）
            activeDetail?.let { detail ->
                SpatialDetailLayer(
                    detail = detail,
                    openProgressProvider = effectiveDetailProgressProvider,
                    flipFlying = flipFlying,
                    library = library,
                    playlistStore = playlistStore,
                    remoteSongs = remoteSongs,
                    currentSong = currentSong,
                    uiSettings = uiSettings,
                    statusBarTop = statusBarTop,
                    bottomClearance = bottomListClearance,
                    onBack = ::closeDetailAnimated,
                    onNavigateDetail = { next ->
                        detailHeroRect = null
                        activeDetail = next
                    },
                    onPlayFromQueue = { queue, song -> onPlaySongFromList(queue, song) },
                    onAddSongsToPlaylist = { songs -> addToPlaylistSongs = songs },
                    onAppendSongsToQueue = { songs ->
                        homePlaybackActions.appendToQueue(songs)
                        showToast("已追加 ${songs.size} 首曲目至播放队列")
                    },
                    onSongMoreClick = { song -> actionMenuSong = song },
                    onOpenThemeEditStage = {
                        if (currentSong != null) {
                            playheadLayer = PlayheadLayer.THEME_EDIT
                        } else {
                            showToast("请先播放一首歌曲以预览实时编辑舞台")
                        }
                    },
                    onOpenAccentPicker = {
                        pickerRequest = SpatialPickerRequest(
                            title = "墨色来源",
                            options = SpatialAccentSource.entries.map { it.settingsLabel },
                            selectedOption = uiSettings.spatialAccentSource.settingsLabel,
                            onPick = { idx -> uiSettings.updateSpatialAccentSource(SpatialAccentSource.entries[idx]) },
                        )
                    },
                    onOpenCanvasPicker = {
                        pickerRequest = SpatialPickerRequest(
                            title = "画布底色",
                            options = SpatialCanvasMode.entries.map { it.settingsLabel },
                            selectedOption = uiSettings.spatialCanvasMode.settingsLabel,
                            onPick = { idx -> uiSettings.updateSpatialCanvasMode(SpatialCanvasMode.entries[idx]) },
                        )
                    },
                    onOpenFullSettings = onOpenFullSettings,
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenSoundFx = onOpenSoundFx,
                    onShowToast = ::showToast,
                    onHeroRectMeasured = { rect ->
                        val settledAtRest = effectiveDetailProgressProvider() >= 0.99f
                        val cur = detailHeroRect
                        if (cur == null ||
                            (
                                settledAtRest &&
                                    (
                                        kotlin.math.abs(cur.left - rect.left) > 1f ||
                                            kotlin.math.abs(cur.top - rect.top) > 1f ||
                                            kotlin.math.abs(cur.width - rect.width) > 1f ||
                                            kotlin.math.abs(cur.height - rect.height) > 1f
                                        )
                                )
                        ) {
                            detailHeroRect = rect
                        }
                    },
                    onDetailListTopInHostMeasured = { detailListTopPx = it },
                    onSlotSourceChanged = { detailSlotSource = it },
                    onRegisterJumpToPlaying = { detailJumpAction = it },
                )

                // D) 双向 FLIP 跨层共享元素飞行舞台（仅在飞行窗内挂载，零重组 GPU 变换）
                if (flipFlying) {
                    SpatialFlipStageOverlay(
                        detail = detail,
                        heroRect = detailHeroRect,
                        progressProvider = effectiveDetailProgressProvider,
                        library = library,
                        playlistStore = playlistStore,
                        remoteSongs = remoteSongs,
                    )
                }
            }

            // E) 0dp 底部设置选单（弹出时驱动磁吸行 YIELD_HIDDEN）
            SpatialPickerSheetOverlay(
                request = pickerRequest,
                navBarBottom = navBarBottom,
                onDismiss = { pickerRequest = null },
            )

            // F) 全站唯一物理实体：#magnetic-playhead（磁吸行 ↔ 播放页 ↔ 歌词页 ↔ 0.72× 编辑舞台）
            if (currentSong != null && liveCoverColor != null) {
                SpatialMagneticPlayhead(
                    library = library,
                    surfaceState = surfaceState,
                    progressStateProvider = progressStateProvider,
                    queueState = queueState,
                    sleepTimer = sleepTimer,
                    actions = nowPlayingActions,
                    uiSettings = uiSettings,
                    coverColor = liveCoverColor,
                    playheadLayer = playheadLayer,
                    slotSource = activeSlotSource,
                    topEdgePx = activeTopEdgePx,
                    dockBottomYPx = dockBottomYPx,
                    viewportHeightPx = fullHeightPx,
                    pickerOpen = anySheetOpen,
                    forceUndockToBottom = isUndockingOnDetailExit,
                    statusBarTop = statusBarTop,
                    navBarBottom = navBarBottom,
                    predictiveBackProgress = playerPredictiveBack,
                    onJumpBackToSlot = activeJumpAction,
                    onLayerChange = { playheadLayer = it },
                    onOpenQueue = { queueSheetOpen = true },
                    onOpenSleepTimer = { sleepTimerSheetOpen = true },
                    onOpenTuning = { tuningSheetOpen = true },
                    onOpenLyricsOffset = { lyricsOffsetSheetOpen = true },
                    onAddToPlaylist = { song -> addToPlaylistSongs = listOf(song) },
                    onShareSong = { song ->
                        if (!shareSong(context, song)) showToast("无法分享此歌曲")
                    },
                    onOpenSongInfo = { song ->
                        playheadLayer = PlayheadLayer.LIST
                        onOpenSongDetail(song.id)
                    },
                    onEditTags = { song ->
                        if (!openSongInTagEditor(context, song)) showToast("未找到可用的标签编辑应用")
                    },
                    onRequestDeleteSong = { song -> pendingDeleteSong = song },
                )
            }

            // G) 0.72× 外观编辑底部毛玻璃浮层
            SpatialThemeEditDock(
                visible = playheadLayer == PlayheadLayer.THEME_EDIT,
                uiSettings = uiSettings,
                navBarBottom = navBarBottom,
                onDone = { playheadLayer = PlayheadLayer.LIST },
                modifier = Modifier.align(Alignment.BottomCenter),
            )

            // H) 顶部墨色 Toast
            SpatialToastBanner(
                message = toastMessage,
                statusBarTop = statusBarTop,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            }
        }

        // ==================== 复用现网成熟弹窗与 Sheet 业务链路 ====================
        if (sortSheetOpen) {
            SongSortSheet(
                currentField = library.sortField,
                currentDirection = library.sortDirection,
                onDismiss = { sortSheetOpen = false },
                onApply = { field, dir -> library.updateSort(field, dir) },
                uiSettings = uiSettings,
            )
        }

        if (browseSortSheetOpen) {
            val isArtist = activeTab == SpatialTab.ARTISTS
            BrowseGroupDisplaySheet(
                sortFieldLabels = if (isArtist) {
                    ArtistBrowseSortField.entries.map { it.label }
                } else {
                    AlbumBrowseSortField.entries.map { it.label }
                },
                selectedSortFieldIndex = if (isArtist) artistSortField.ordinal else albumSortField.ordinal,
                currentDirection = if (isArtist) artistSortDirection else albumSortDirection,
                currentColumns = 2,
                onDismiss = { browseSortSheetOpen = false },
                onSortFieldSelected = { idx ->
                    if (isArtist) {
                        artistSortField = ArtistBrowseSortField.entries[idx]
                        LibraryBrowseSettings.setArtistBrowseSort(context, artistSortField, artistSortDirection)
                    } else {
                        albumSortField = AlbumBrowseSortField.entries[idx]
                        LibraryBrowseSettings.setAlbumBrowseSort(context, albumSortField, albumSortDirection)
                    }
                },
                onDirectionSelected = { dir ->
                    if (isArtist) {
                        artistSortDirection = dir
                        LibraryBrowseSettings.setArtistBrowseSort(context, artistSortField, artistSortDirection)
                    } else {
                        albumSortDirection = dir
                        LibraryBrowseSettings.setAlbumBrowseSort(context, albumSortField, albumSortDirection)
                    }
                },
                onColumnsSelected = {},
                uiSettings = uiSettings,
                isArtist = isArtist,
            )
        }

        actionMenuSong?.let { menuSong ->
            SongActionMenuSheet(
                song = menuSong,
                onDismiss = { actionMenuSong = null },
                onArtistClick = { artist ->
                    actionMenuSong = null
                    activeTab = SpatialTab.ARTISTS
                    openDetail(SpatialDetail.Artist(name = artist))
                },
                onAlbumClick = { albumKey ->
                    actionMenuSong = null
                    activeTab = SpatialTab.ALBUMS
                    openDetail(
                        SpatialDetail.Album(
                            key = albumKey,
                            title = albumKey.title,
                            artist = menuSong.artist,
                            albumArtUri = menuSong.albumArtUri,
                            coverColorArgb = menuSong.coverColorArgb,
                        ),
                    )
                },
                onAction = { action ->
                    actionMenuSong = null
                    when (action) {
                        SongMenuAction.AddToPlaylist -> addToPlaylistSongs = listOf(menuSong)
                        SongMenuAction.PlayNext -> {
                            homePlaybackActions.insertPlayNext(menuSong)
                            showToast("已设为下一首播放")
                        }
                        SongMenuAction.Share -> {
                            if (!shareSong(context, menuSong)) showToast("无法分享此歌曲")
                        }
                        SongMenuAction.EditTags -> {
                            if (!openSongInTagEditor(context, menuSong)) showToast("未找到可用的标签编辑应用")
                        }
                        SongMenuAction.SongInfo -> onOpenSongDetail(menuSong.id)
                        SongMenuAction.LyricsOffset -> lyricsOffsetSheetOpen = true
                        SongMenuAction.RemoveFromPlaylist -> {
                            val plId = (activeDetail as? SpatialDetail.Playlist)?.id
                            if (plId != null) {
                                scope.launch {
                                    if (playlistStore.removeSongFromPlaylist(plId, menuSong.id)) {
                                        showToast("已从歌单移除")
                                    }
                                }
                            }
                        }
                        SongMenuAction.Delete -> pendingDeleteSong = menuSong
                    }
                },
            )
        }

        addToPlaylistSongs?.let { songsToAdd ->
            AddToPlaylistSheet(
                songs = songsToAdd,
                playlistStore = playlistStore,
                resolveSong = { id -> library.songById(id) },
                onDismiss = { addToPlaylistSongs = null },
                onCreated = { msg -> showToast(msg) },
            )
        }

        if (showCreatePlaylistDialog) {
            MicaTextInputDialog(
                visible = true,
                title = "新建歌单",
                hint = "歌单名称",
                confirmLabel = "创建",
                onConfirm = { name ->
                    showCreatePlaylistDialog = false
                    scope.launch {
                        runCatching { playlistStore.createPlaylist(name) }
                            .onSuccess { showToast("已创建歌单「${it.name}」") }
                            .onFailure { showToast(it.message ?: "创建失败") }
                    }
                },
                onDismiss = { showCreatePlaylistDialog = false },
            )
        }

        if (queueSheetOpen) {
            val queueColors = PlayerContentColors(
                primary = palette.textPrimary,
                secondary = palette.textSecondary,
                tertiary = palette.textMuted,
            )
            PlaybackQueueSheet(
                queue = queueState.queue,
                currentIndex = queueState.currentIndex,
                isPlaying = surfaceState.playbackStatus.showsPauseAction,
                contentColors = queueColors,
                onDismiss = { queueSheetOpen = false },
                onPlayAt = { idx -> nowPlayingActions.playQueueIndex(idx) },
                onMove = { from, to -> nowPlayingActions.moveQueueItem(from, to) },
                onRemove = { idx -> nowPlayingActions.removeQueueItem(idx) },
            )
        }

        if (sleepTimerSheetOpen) {
            val tick = sleepTimer.displayTick
            val remLabel = remember(sleepTimer.isActive, tick) {
                if (!sleepTimer.isActive) null
                else formatSpatialClock(((sleepTimer.remainingMs / 1000L).toInt().coerceAtLeast(0)) * 1000)
            }
            SleepTimerSheet(
                isActive = sleepTimer.isActive,
                activeRemainingLabel = remLabel,
                waitingForTrackEnd = sleepTimer.isWaitingForTrackEnd,
                initialMinutes = sleepTimer.lastDurationMinutes,
                initialExtendToTrackEnd = sleepTimer.lastExtendToTrackEnd,
                onDismiss = { sleepTimerSheetOpen = false },
                onSelectMinutes = { mins, extend ->
                    sleepTimer.start(mins, extend)
                    sleepTimerSheetOpen = false
                    showToast("睡眠定时已设为 $mins 分钟")
                },
                onCancel = {
                    sleepTimer.cancel()
                    sleepTimerSheetOpen = false
                    showToast("睡眠定时已取消")
                },
            )
        }

        if (tuningSheetOpen) {
            PlaybackTuningSheet(
                tuning = surfaceState.playbackTuning,
                onDismiss = { tuningSheetOpen = false },
                onSpeedChange = nowPlayingActions.setPlaybackSpeed,
                onPitchSemitonesChange = nowPlayingActions.setPlaybackPitchSemitones,
                onReset = nowPlayingActions.resetPlaybackTuning,
            )
        }

        if (lyricsOffsetSheetOpen && currentSong != null) {
            val offsetStore = remember(context) { SongLyricsOffsetStore.get(context) }
            val songOffsetMs by remember(currentSong.id, currentSong.mediaUri, currentSong.source) {
                offsetStore.observe(currentSong)
            }.collectAsState(initial = 0)
            LyricsOffsetSheet(
                globalOffsetMs = uiSettings.globalLyricsOffsetMs,
                songOffsetMs = songOffsetMs,
                onGlobalOffsetChange = uiSettings::updateGlobalLyricsOffsetMs,
                onSongOffsetChange = { ms ->
                    offsetStore.requestSet(currentSong, ms)
                },
                onDismiss = { lyricsOffsetSheetOpen = false },
            )
        }

        pendingDeleteSong?.let { targetSong ->
            MicaConfirmDialog(
                visible = true,
                title = "删除歌曲",
                message = "确认删除「${targetSong.title}」？本地音频将按系统安全机制移入回收站或移除。",
                confirmLabel = "删除",
                destructive = true,
                onConfirm = {
                    pendingDeleteSong = null
                    scope.launch {
                        val result = deleteSongEverywhere(
                            context = context,
                            song = targetSong,
                            removeFromLibrary = library::removeSongFromLibrary,
                            removeFromAllPlaylists = playlistStore::removeSongFromAllPlaylists,
                            removeFromQueue = homePlaybackActions.removeSongById,
                            enqueuePlaylistCleanupFollowup = library::enqueueManualDeletePlaylistCleanup,
                            removeFromLibraryWithFollowup = library::removeSongFromLibraryWithFollowup,
                            acknowledgePlaylistCleanupFollowup = library::acknowledgeFollowupOutbox,
                        )
                        showToast(result.message)
                    }
                },
                onDismiss = { pendingDeleteSong = null },
            )
        }
    }
}
