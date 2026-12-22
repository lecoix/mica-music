# Mica Music — 播放

> 2026-11-25 已提交基线复核：`exoplayer-only` HEAD `90bdd12a`（tag **`v0.4.5`** / code 60、`targetSdk 36`、R8 Release 压缩已开启）、Room **v35**（v32 的 SAF mass-deletion 累计确认仍有效，后续 v33–v35 承载 SMB selected tracks/scopes 与迁移）。DEVICE + SAF/FOLDER AUTO 与远端曲库（Navidrome/WebDAV/SMB/Emby）均已在生产代码。扫描/封面修复 owner 为 `LibraryOperationExecutor`（`LibraryScanOrchestrator` 已退役）。未提交工作树修改不视为已提交功能；正式 APK 验收状态以构建与真机证据为准。

Mica 本地音乐播放器的领域语言：曲目与队列、出声路径、播放页 UI 与布局。本文只定义**叫什么**、**指什么**。

## 曲库与曲目

**Song（曲目）**：
曲库中的一首可播放音频，携带元数据、封面、canonical `LyricsDocument` 与媒体 URI。`Song` 不提供第二个可写歌词列表。
_Avoid_: track（除切歌动画 `TrackSkipDirection` 外）、media item

**LyricLine（歌词行）**：
由 `LyricsSession` 从歌词文档派生的兼容歌词行，用于既有同步滚动与行内 seek UI；不得回写扫描或 Room。
_Avoid_: caption、subtitle

**LyricsDocument（歌词文档）**：
渲染器无关的版本化歌词事实来源：格式（`LyricsFormat`）、来源位置（`LyricsOrigin`）、行、原文/读音/译文分段、逐字 token 与行结束时间。parser 只判定格式，reader 只判定来源位置，因此外挂 TTML、内嵌 LRC 等组合可以被准确表达。`LyricTextRole` 含 `ORIGINAL`、`READING`（文件自带罗马音/音译，如 TTML `x-roman` / `x-romanization`、Apple `iTunesMetadata/transliterations`，以及 LRC/SPL 同戳三行中的第 2 行 / 主行后紧邻无戳续行在三轨时的读音行）、`TRANSLATION`、`EXTRA`。LRC/SPL：同戳 2 行→原文+译文；同戳 3 行及以上→原文+读音+译文（对齐网易三轨合并）；主行后紧邻无时间戳行按 SPL 挂为续行（空行断开）。读音默认显示在原文上方，可由 `LyricsPreferences.lyricReadingEnabled` 关闭。LRC/SPL 逐行只丢空、`//`、纯音符、元数据/容器噪声（`LyricsSanitizer.isIgnorableLyricText`）；内嵌字节解码的乱码/可渲染性仍由 `LyricsEncoding` 负责。自数据库 v9 起，v2 对象 JSON 按 `EMBEDDED`、`EXTERNAL_LRC`、`EXTERNAL_TTML` 三槽持久化在 `song_lyrics.lyricsJson`，运行时先读取轻量槽位目录，再按用户优先级只读取并解码第一个有效载荷；损坏载荷回退到下一个已存在槽。`songs.lyricsJson` 仅作为 `MIGRATION_8_9` 的旧数据输入保留，不再是运行时事实来源，并应在后续显式 Room schema migration 中删除。`song_lyrics.revision` 为兼容字段，不作为读取可见性条件；读取失败时旧歌词按稳定 `songId` 保持可见。`lyricsDataVersion` 表示数据库已成功提交的 parser 代次，并参与 UI 与通知歌词的内存缓存键；parser 升级只有在完整扫描零歌词读取失败时才推进。v1 `source` 与历史 `[{t,x,c,e}]` 数组仅由 `LyricsDocumentCodec` 兼容读取。
入库阶段不再用显示分隔符把普通文本改写成 `TRANSLATION`：`splitPartsAtIngest` 只保留源角色，文本分隔只是展示层启发式，且普通未逐字 LRC/PLAIN 的视觉分行开关（`SPLIT`）与语言内容选择（`ALL / ORIGINAL / TRANSLATION`）完全独立，结构化角色与逐字源词尾时间由源文档直接保留（详见 `docs/LYRICS_SLASH_ROLE_CONTRACT.md`）。
_Avoid_: 让 UI 从 `LyricLine.text` 再猜双语结构；把 `songs.lyricsJson` 重新作为运行时歌词事实来源

**Ruby annotation（逐字注音）**：
原文 `LyricTextPart.ruby` 的 UTF-16 范围与读音对应关系，允许一字多音及多字共音。优先保留 TTML Ruby 的明确分组；独立读音轨只在文件实际提供的原文/读音起止时间严格、唯一对应时建立范围，不能使用后续推导的 end。无法完整确定时保留整行读音，不均分、不猜测。范围随可选 JSON 字段持久化；local parser 14 / remote cache 4，旧歌词重扫后补齐。应用内（经典/紧凑/横屏/歌词云/信笺）与桌面/状态栏外部悬浮窗均已合入 `v0.4.5`（明确选「仅原文」时同时隐藏注音、整行读音与译文）；显示、容量与待真机验收边界见 `docs/LYRICS_RUBY_ALIGNMENT.md`。
_Avoid_: 用整行罗马音长度或 token 数量猜对应；把注音拼进原文；用推导出的时间为旧载荷补猜范围

**Lyrics cache coordinator（歌词缓存协调器）**：
进程内共享的有界歌词缓存 owner：成功歌词批次按 `songId` 失效全部优先级缓存，运行时 content generation 防止失效前启动的旧查询重新污染缓存；同 key 请求 single-flight，不同 key 最多并发 2 个真实加载，预取最多占 1 个槽。播放页订阅按歌曲失效事件，通知歌词复用同一缓存。generation 只保留缓存中或加载中的少量歌曲，不随 10,000 首扫描常驻增长。
_Avoid_: 用 parser 版本代替内容失效版本；为全部曲库歌曲常驻 generation；恢复全局加载 mutex 或允许无界并行歌词解码

**Lyrics timeline（歌词时间轴）**：
`LyricsTimelineEngine` 基于 `LyricsDocument` 和播放位置输出行、行间空档、首行前与末行后阶段；当前行索引仍由兼容的 `LyricsSync` 计算，并在 `LyricsRenderState` 集中汇合。
_Avoid_: 每个歌词界面各自计算当前行或空档

**LyricsRenderState（歌词渲染状态）**：
全屏、紧凑与通知歌词共用的渲染输入，包含当前行索引和时间轴快照。歌词 UI 不直接调用 `LyricsSync.indexForPosition()`。

**LyricsSession（歌词会话）**：
一首歌在单个运行时消费链路中的歌词解释模块，直接接收 canonical `LyricsDocument`，持有稳定的兼容行视图、`LyricsTimelineEngine` 与定时歌词判定，并按播放位置产生 `LyricsRenderState`。播放页、迷你播放器与通知协调器复用各自会话；兼容 `LyricLine` 只在此处派生。
_Avoid_: 在 UI 或轮询回调中直接调用 `renderStateAt()` 重建会话；把运行时会话写入 Room
_Avoid_: 在不同显示面各自解释 `lyrics + positionMs`

**前奏进度标尺（intro progress ruler）**：
全屏经典列表在 `LyricsTimelinePhase.BeforeFirstLine` 阶段的极简 0dp 直角纯细线前奏指示器（72dp × 2dp）。仅当存在带时间戳歌词且首句开始时间 `>= 4000ms` 时在首句上方插入，按真实播放进度推进并在开唱前 450ms 平滑收拢淡出；暂停时冻结相位，系统减少动效时静态呈现。开启 `hideLyricsMetadataEnabled` 隐藏开头词曲行后，自然暴露的 `>= 4000ms` 前奏区间会自动触发该指示器。
_Avoid_: 在普通 LRC 的行间使用前奏规则推断中段间奏

**Y 间奏行（Y interlude）**：
全屏歌词中的合成三点间奏。仅当当前 active line id 集合为空、存在 `begin > playbackPositionMs` 的下一句、到下一句的 `delta >= 7000ms`，且上一句具有来源提供的 `endTimeMs` 并已结束时插入；普通 LRC 不得由大时间戳间隔推断间奏。
_Avoid_: 静态地按相邻歌词开始时间插入间奏

**歌词云间奏 / 前奏（lyrics cloud interlude & intro）**：
歌词云对可信长空档的沉浸式表达：中段间奏仅当上一句具有来源提供的 `endTimeMs` 且空档 `>= 7000ms` 时触发；前奏在 `BeforeFirstLine` 且首句开始时间 `>= 4000ms` 时复用同一表达。触发时取消当前句高亮，歌词云轻微退远（`0.92f`），主题色呼吸光团叠在歌词上方，镜头在中段停于前后句之间（前奏停于首句上方偏置处）并在空档末段靠近下一句。暂停或系统关闭动效时保留静态柔光。此视觉状态不改变 Y 间奏行的插入规则。
_Avoid_: 从普通 LRC 的相邻开始时间推断歌词云中段间奏；让光团拦截歌词点击

**Playlist（歌单）**：
用户保存的静态曲目集合；选中后**装入**播放队列，本身不驱动出声。`MicaApp.playlistStore` 是进程内唯一 `PlaylistStore` owner；主页与播放页由装配层接收同一实例。持久化由 Room `playlists` / `playlist_songs`（当前 schema **v35**）承载；首次启动把旧 `mica_playlists` JSON 一次性迁入，之后所有增删改先写 Room 成功再更新内存，写失败不发布内存变更。AUTO `CONFIRMED_MISSING` 的歌单清理经 `library_followup_outbox`（`PLAYLIST_REMOVE_CONFIRMED_MISSING`）异步消费；**手动**删歌在曲库删除的同一 Room 事务中落盘 `PLAYLIST_REMOVE_MANUAL_DELETE` 补偿 outbox（保留原删除来源身份与代次），随后走即时 `removeSongFromAllPlaylists`：成功则立即 ack 该 outbox 事件，失败或在清理前中断/换源则由 `LibraryFollowupConsumer` 后续幂等消费；结果经 `DeleteSongResult.playlistCleanupSucceeded` / `playlistCleanupQueued` 反馈 UI。
_Avoid_: 与「播放队列」混用；在 Composable 内自行构造 `PlaylistStore`；在曲库删除提交后另起事务补写手动删歌 outbox 导致中间态丢失补偿

**Library scan settings（曲库扫描设置）**：
曲库扫描相关偏好的窄门面（`LibraryScanSettings`）：最短时长、纳入非音乐音频、深度元数据探测、排除目录、SAF 曲库目录、上次扫描来源与歌词 parser 版本。与浏览排序、播放页 UI、外观、歌词、EQ 分属不同 preference 门面；物理存储仍为单一 `mica_settings`（经 `MicaSettingsStore`）。
_Avoid_: 把主题、播放页、歌词页、EQ 等非扫描偏好塞进此门面

**Library browse settings（曲库浏览设置）**：
`LibraryBrowseSettings`：歌曲列表排序、专辑/艺术家浏览排序与网格列数。Home 排序 Sheet 与 `LibraryCatalogPublisher` 经此读写。
_Avoid_: 在 Home 或 catalog 内直接读 `SharedPreferences`

**Playback UI preferences（播放页 UI 偏好）**：
`PlaybackUiPreferences`：播放页背景、迷你栏、封面行为、粒子参数、频谱资格相关开关、折叠歌词行数、列表/播放页信息可见性、常亮与沉浸等。也承载少量非 UI 播放行为：`audioFocusEnabled`、`autoPlayOnLaunch`。`AppUiSettings` 的 playback 字段与媒体侧 `SpectrumAnalyzerStateOwner` 经此读取。
_Avoid_: 在 Service 或 Composable 内散落读取 mini player / spectrum key

**Wallpaper viewport state（壁纸视口状态）**：
Activity 窗口生命周期内的瞬时布局坐标，由同一 Activity 的背景与悬浮播放栏两个 Compose root 共享；不属于用户偏好，也不由 `AppUiSettings` / ViewModel 持有。
_Avoid_: 在每个 Compose root 内分别 `remember` viewport；把像素坐标持久化或塞回 AppUiSettings

**Appearance preferences（外观偏好）**：
`AppearancePreferences`：主题模式、隐藏状态栏、强调色、云母背景。`AppUiSettings` 与 `StatusBarController` 经此读写。
_Avoid_: 在 UI 层直接写 theme / accent key

**Lyrics preferences（歌词偏好）**：
`LyricsPreferences`：歌词拆分、双语展示、隐藏首尾作词/作曲元信息（`hideLyricsMetadataEnabled`，默认关闭；仅在运行期经 `LyricsDocument.forDisplay` 投影过滤，不改写 Room `song_lyrics`）、字号与对齐、列表主题逐字动画预设、通知歌词开关与全局歌词偏移等。列表主题逐字动画预设只改变具有真实逐字时间轴的当前行渲染，默认保持音节抬升；`AppUiSettings`、`NotificationLyricsCoordinator` 与 `NotificationLyrics` 经此读写。歌词偏移的正数表示提前，有效值为全局层与 Room 单曲层相加；零偏移不含隐藏提前量，完整决策见 `docs/adr/0003-lyrics-timing-offset.md`。
_Avoid_: 在通知或播放页组件内直接读 lyric key

**Equalizer preferences（均衡器偏好）**：
`EqualizerPreferences`：EQ 开关、预设索引、频段与全局增益。`MicaEqualizerManager`、`EqualizerScreen`、`EqCustomProfileStore` 与 `MicaMediaService` 经此读写；自定义预设命名仍由 `EqCustomProfileStore`（`mica_eq_profiles`）管理。
_Avoid_: 在音频链或 EQ UI 内直接读 equalizer_* key

**Sound effects lab（音效实验室）**：
`SoundFxPreferences`：主开关、立体声宽度、低/高架音色、混响房间/阻尼/湿比、360° 环绕强度/转速。默认湿比与环绕强度为 0。`MicaEqualizerManager`、`SoundFxScreen` 与 `MicaMediaService` 经此读写。DSP 只在「开关打开且宽度/音色/湿比/环绕强度至少一项非中性」时激活，走现有 Shared PCM `SoftwareEqualizer`（EQ → ReplayGain → 声道平衡 → 音色/宽度/混响/环绕 → limiter）。开环绕时不再叠加立体声宽度。不改写 `AudioQualityMode`（那仍是 EQ 开关）。USB Exact / DoP / Native 独占链没有此 processor，保持旁路。算法为独立 RBJ shelf、公开域 Schroeder/Freeverb（含 Jezar 混音映射）与 Woodworth 球形头 ITD/ILD；未复制参考项目代码。旧 `sound_fx_reverb_preset` 不再读取。
_Avoid_: 系统 `AudioEffect`；默认开启；把音效写入 `AudioQualityMode.DSP`；在 USB 独占路径套用；把压缩器/动态 EQ 当作已实现

**Album art repair coordinator（封面缓存修复协调器）**：
根据 `AlbumArtCache.health(...)`、上次扫描来源、SAF 目录可用性和设备音频权限，决定是否启动封面缓存修复以及从设备还是文件夹重扫。封面磁盘缓存分两级：`cache/album_art_thumb`（≤320px WebP，96 MiB 预算，供扫描落盘及列表/队列/搜索/迷你栏/模糊背景直读）与 `cache/album_art`（48 MiB 按需原图 LRU，供播放页高清大图与外部 `AlbumArtContentProvider` 读取），均经 `ManagedArtworkFetcher` 在 `artworkAccessLock` 读锁保护下打开 FD。`health(...)` 只允许做 URI / 文件存在性 / 非空等元数据级检查，**禁止在启动或曲库复用路径全量读取 managed artwork 重新算 SHA-256**；content-addressed SHA 只在写入时，以及实际 Coil/Provider 加载失败后由 `ManagedArtworkRecovery` 按 `contentKey` 单飞校验并重建；managed artwork 不进入 Coil 二级磁盘缓存。协调器只做整库修复计划；`MusicLibrary.launchArtworkCacheRepairIfNeeded` 调用 `plan(...)` 后，将可执行计划交给 `LibraryOperationExecutor.launchArtworkCacheRepair(plan)` 执行（`forceRefreshArtwork=true`、不强制刷新歌词）。
_Avoid_: 在 `MusicLibrary` 或 `LibraryOperationExecutor` 内继续堆封面缓存健康判断和修复来源选择；把 managed artwork 的完整 SHA 校验放回启动、`health()`、扫描复用或每次 `ContentProvider.openFile()` 路径

**MusicLibrary（曲库门面）**：
Compose 可见曲库状态与稳定对外 API：`songs` / `songIds`、浏览查询、文件夹与权限、扫描触发入口。`MusicLibraryBacking` 随可见曲库快照维护 `songId → Song` 索引，`songById` 不得线性扫描曲库；大型歌单解析复用此索引。门面只组合 backing 与深模块并转发，不拥有 browse/search revision cache、歌词 hydration cache，也**不**承载 `performScan`、排序发布或 `scannedSongs` 细节。封面修复在此做 plan + delegate；权限/扫描**决策**仍由 `LibraryAccessCoordinator` 负责。播放统计仅经 `applyPlayStats` 刷新展示，不拥有 `PlayHistoryStore` 写入。
_Avoid_: 在 UI 直接调 `LibraryScanner` / `RoomLibraryStore`；在门面内恢复扫描编排、browse/search cache、歌词 hydration 或 catalog 逻辑；把播放统计持久化绑回 `MusicLibrary.ioScope`

**Library browse coordinator（曲库浏览协调器）**：
`data/library/LibraryBrowseCoordinator` 拥有当前 catalog 的 revision-scoped browse/search projection lifecycle：艺术家拆分 revision、search index + query LRU、艺术家/专辑 presentation cache、folder index、持久化 browse snapshot、冷启动 browse adoption 与 `prewarmBrowseGroupCache`。纯 grouping/sort/search/folder 算法仍在 `LibraryBrowse`；coordinator 负责 cache key、失效、Room browse-cache 写入和 `storeWriteIfCurrentCatalog` → `withCurrentCatalogPublication` 的 stale fencing。`ArtistNames` 仍是进程级拆分规则，但其配置入口与 revision 已收进 coordinator；若未来允许多个并存 `MusicLibrary` 实例，需把 `ArtistNames` 本体也实例化，不能共享全局规则。
_Avoid_: 在 `MusicLibrary` 重新持有 `artistGroupCache` / `searchIndex` / folder index / persisted browse state；在 `LibraryBrowse` 纯算法里加入 Context、Room 或 generation；prewarm 绕过 Backing 的 current-catalog write/publication seam

**LyricsHydrationCoordinator（统一歌词水合协调器）**：
`data/LyricsHydrationCoordinator`（由 `MicaApp.lyricsHydrationCoordinator` 持有进程级唯一实例）统一收口临时外部曲目（`TransientPlaybackCatalog`）、本地持久化曲库（经 `LibraryStore.loadLyricsIfSongExists` 防未落盘/清库 `null` 投毒）与远端曲目（`RemoteLyricsRepository`）的歌词水合、预取、规范缓存键构造与 `SharedLyricsMemoryCache` 并发许可管理。播放页/迷你栏（`rememberSongWithLyrics`，含瞬时 `TransientUnavailable` 有界退避重试）与媒体通知/桌面悬浮窗/状态栏/Lyricon（`NotificationLyricsCoordinator`）均只跨越这一个接缝，不再在 UI 或媒体层手写数据源分支或新建临时 `LibraryRepository`。
_Avoid_: 在 UI 或 `NotificationLyricsCoordinator` 各自判断 `SongSource` / `RemoteMediaIdCodec`、强转 `MicaApp`、手拼缓存键或嵌套重入 `SharedLyricsMemoryCache`

**Library lyrics hydrator（本地歌词 hydration）**：
`data/library/LibraryLyricsHydrator` 为 `MusicLibrary` 内部对 `LyricsHydrationCoordinator` 的窄本地委托，供 `MusicLibrary.songWithLyrics` / `prefetchLyrics` 及独立测试实例复用同一存在性门禁与缓存键规则。
_Avoid_: 在 `MusicLibrary` 或 UI 重新拼 lyrics cache key、直接调无存在性校验的 `LibraryStore.loadLyrics`

**CatalogMergePolicy（本地曲库统一归并策略）**：
`data/library/CatalogMergePolicy` 是 `FULL`、`TARGETED_REFRESH`、`ARTWORK_REPAIR`、`DEVICE AUTO` 与 `SAF AUTO` 五条本地入库管线共用的唯一纯归并策略：统一执行持久化用户排除集过滤、AUTO 阶段常驻 `albumArtUri` 保留、瞬时 `lyricsLoaded` 归一化与持久化列差集判定、最小时长 `FILTERED_OUT` 过滤、封面后台水合目标集推导、定向刷新存储路径身份保留以及并发本地变更 rebase。`MusicLibraryBacking` 的 `scanGeneration` 与各项 authority revision 均封装为 `private set`，仅允许经显式状态转换方法演进（由 `DataLayerDependencyStructureTest` 守卫）。
_Avoid_: 在 `LibraryScanEngine`、`DeviceAutoSyncPublicationPlanner` 或 `SafAutoSyncPublicationPlanner` 内再次各自复制一套封面保留、排除集或差集规则；在 `MusicLibraryBacking` 外部直接自增代际或版本号

**Library operation executor（曲库操作执行器）**：
`data/library/LibraryOperationExecutor`：Full Scan / targeted refresh / artwork repair / AUTO sync 的调度入口与执行分发（经 `LibrarySyncScheduler` + `LibraryScanEngine` / `FullLibraryScanExecutor` / `LibraryAutoSyncExecutor` 等）。歌词探测返回 `NotProbed` / `Complete` / `ReadFailed`：每个有界批次只把 `Complete` 结果用短 Room 事务直接替换到正式 `song_lyrics`，`ReadFailed` 不修改该歌曲任何歌词槽并持久化全局重试标记。批次可以在扫描结束前生效；歌曲摘要、删除、扫描元数据和 Compose 曲库仍仅在完整扫描成功后统一提交和发布。parser 升级或重试标记存在时，所有扫描类型（包括封面修复）都强制重新探测歌词；完整零失败扫描后才清除重试标记并推进 parser 版本。扫描失败不改变旧 snapshot，只设置 `lastScanError`。完整替换协议见 `Library snapshot publication` 与 `docs/adr/0002-library-snapshot-publication.md`。操作代际与 token 由 `LibraryOperationAuthority` 在 begin 时推进 `scanGeneration`。
_Avoid_: 引用已退役的 `LibraryScanOrchestrator`；把 `ReadFailed` 当成空歌词替换正式槽；让歌词批次直接发布 Compose 曲库；把全库歌词留在内存等结束后一次写入；用覆盖整次扫描的长 Room 事务；在 executor 内做封面健康判断、权限 launcher、或 UI 侧扫描决策；失败路径把 `hasScanned` 置 true 或改写旧元数据

**Library snapshot publication（完整曲库快照发布）**：
能替换完整曲库真相的操作只有：cache hydrate、scan commit、clear library，以及 `release` 作废未完成发布。它们共用 `scanGeneration`（语义为 library generation）与 `storeRevision` + `storeSyncMutex`：需要写库时先 Room 成功，再同世代发布内存中的 `songs` 与 `hasScanned` / `lastScanAtMs` / `lastScanSource` / `totalSizeMb`。`storeSyncMutex` 与 store revision recipe 只由 `MusicLibraryBacking` 持有；scan commit / clear 通过完整 snapshot seam 写库。依赖当前内存 catalog 的异步 persist（完整歌曲持久化、presentation、封面色、browse cache）必须经 Backing seam，并统一按 `scanExecutionMutex → storeSyncMutex` 顺序串行；扫描中的歌词 batch 已处于 scan lock 内，继续使用 generation + store seam，不重复获取 scan mutex。`applyPlayStats`、`removeSong`、排序 presentation、扫描中歌词 batch 不是完整替换。
_Avoid_: 先改内存扫描元数据再 `commitScan`；`clear` / `commitScan` 绕过 Backing store seam；在 `MusicLibrary` / catalog / orchestrator / folder binding 手写 store mutex + revision；异步 catalog persist 在拿 scan lock 前捕获可过期的完整 snapshot；cache adopt 前不做 generation 校验

**Library catalog publisher（曲库目录发布器）**：
`data/library/LibraryCatalogPublisher`：私有 `scannedSongs`、排序、`songIds` / `catalogRevision` / `queueMetadataRevision` / fast scroll 发布、async persist、播放统计**展示**写回（`applyPlayStats`）、`removeSong`。外部只读曲库快照及其结构/元数据版本。播放次数权威持久化不在此，见 `PlaybackStatisticsRepository`。
_Avoid_: 在 executor / UI 直接读写 `scannedSongs`；绕过 catalog 改可见列表或排序；在 catalog 内写 `PlayHistoryStore`

**Library browse details（曲库浏览详情模型）**：
专辑 / 艺术家详情页的展示模型与排序规则，例如专辑曲目排序、disc 分组、版权行、艺术家专辑分组。`HomeBrowseContent` 负责渲染和用户动作，不直接承载这些领域展示计算。
_Avoid_: 在 Composable 文件里继续散落专辑排序、disc section、artist album section 计算

**SongActions（歌曲操作流程）**：
`actions/SongActions` 承载主页、播放页等 UI 共享的歌曲动作流程（保持 `util/` 为零 `data/` 依赖的基础工具包）。删除使用 `deleteSongEverywhere(...)`：物理文件删除 → 曲库原子移除并同事务落盘 `PLAYLIST_REMOVE_MANUAL_DELETE` outbox → 即时 `removeSongFromAllPlaylists`（成功即 ack outbox，失败/中断由消费端补偿）→ owner 侧 `removeSongById` / `removeFromQueue(songId)` 修正 live 队列；结果含 `playlistCleanupSucceeded`、`playlistCleanupQueued` 与 `queueChanged`，供 snackbar。不得在入口捕获队列快照、跨 await 后再 `setQueue(filterNot)`。
_Avoid_: 在多个 Composable 内复制删除链路；跨 suspend 持有 `currentQueue` 整表回写

## 播放队列与控制

**Playback queue（播放队列）**：
当前会话中待播与在播的 `Song` 有序列表，含 `currentIndex`；上一曲 / 下一曲、队列 Sheet、封面流邻槽均以此为准。
服务的物理 MediaItem 列表可与有效顺序不同；`ServicePlaybackOrderOwner` 接受明确排列，App 镜像、服务导航与新格式恢复按同一有效顺序投影。seed 只生成首次随机顺序，编辑、游标移动和恢复不得重新以当前曲洗牌。追加保留原顺序，拖动后的排列作为新的源顺序；完整协议与验证边界见 [ADR-0008](docs/adr/0008-playback-effective-order.md)。
_Avoid_: playlist、播放列表（指歌单时）

**Playback queue mutation ownership（队列列表写路径）**：
App 侧队列列表变更的 owner 是 `PlaybackRuntime`（经 `PlayerController`）：`setQueue` / `playQueueSong`（整表替换）、`appendSongs`、`insertPlayNext`、`moveInQueue`、`removeFromQueue(index)`、`removeSongById`、`refreshQueueMetadata`、`bootstrapQueue`。这些 API **必须在主线程**调用（与 MediaController / UI 亲和）；基于当前队列的读改写必须走上述 API，禁止 caller 跨 await 快照后再 `setQueue`。曲库 reconcile 剔除缺失 id 用 `removeSongById`，不用入口 index 快照。
_Avoid_: `setQueue(playbackQueueState.queue + songs)`；删除路径入口 `currentQueue.filterNot`；假定存在跨线程队列写锁（未采用 C 方案 Mutex）

**Library playback queue sync（曲库队列同步）**：
曲库可见列表变化时，将播放队列与曲库对齐的**唯一编排入口**：`MainViewModel.syncPlaybackQueueWithLibrarySongs` → `LibraryPlaybackQueueCoordinator`（执行）+ `LibraryQueueSyncPolicy`（决策：bootstrap / bootstrap-only / 整队替换 / reconcile 按 id 移除 / 仅刷新元数据）。由 `MicaMainActivity` 分别监听结构身份 `MusicLibrary.songIds` 与静态内容版本 `queueMetadataRevision`；后者排除播放次数、收听时长和最近播放时间，避免统计写回触发 MediaItem 刷新。同 ID 静态元数据通过 `replaceMediaItem` 增量写入服务，不重建权威队列。用户主动换队（点专辑、歌单、文件夹、「播放全部」）仍直接 `PlayerController.setQueue`，不经过此路径。追加到队尾用 `appendSongs`。App 内存队列写入服务仍走 `PlayerController` 内 `syncQueueToService`，与曲库同步分层。外部单曲/临时队列只有在 URI 权限可跨进程重启存续（MediaStore authority 或已持久化 grant）时才进入恢复快照；不可存续的临时队列不写 `ServicePlaybackStateStore`。
_Avoid_: 在 Composable / 扫描回调里对全库 `setQueue`、在 `init` 与 `LaunchedEffect` 各调一次 sync、用 `library.songs` 作 sync 触发键；reconcile 时对入口 `currentQueueIds` 快照按 index 删除

**PlaybackQueueMode（播放模式）**：
队列推进策略：顺序（OFF）→ 列表循环（REPEAT_ALL）→ 单曲循环（REPEAT_ONE）→ 随机（SHUFFLE）。
随机模式只消费当前生成的随机顺序一轮，必须与列表循环互斥并保持 Media3 repeat 为 OFF。随机顺序最后一首自然播放完成后进入结束态并停留在该曲，不得自动回绕、重新洗牌、重播当前曲或启动下一轮；用户主动点击“下一首”仍属于显式导航，可以回到当前随机顺序第一首。
_Avoid_: shuffle mode、repeat mode（拆开描述时仍用枚举名）

**PlaybackQueueNavigator**：
根据播放模式计算下一首 / 上一首索引的纯规则；UI 与 `PlayerController` 均不得自行重写跳转逻辑。
_Avoid_: 在业务层手写 `index + 1`

**PlayerController**：
App 侧播放**命令门面** + Compose 状态投影。只保留 UI-facing 命令、`PlaybackSurfaceState` / `PlaybackProgressState` / `PlaybackQueueState` / `UserMessage` 镜像以及进程级统计发布回调；不得重新持有 `MediaController` connection、`Player.Listener`、queue/timeline/tuning/statistics owner 或 pending selection。所有播放 application coordination 委托给单一 `PlaybackRuntime`。
_Avoid_: player view model、media player（指底层引擎时）；把 callback / queue orchestration 重新塞回 facade

**PlaybackRuntime**：
App 侧非 Compose 的播放 application runtime，也是 `PlayerController` 背后的 deep implementation。`PlayerController`、`PlaybackRuntime`、`PlaybackConnectionSession`、queue/timeline/tuning/statistics coordinator 与 MediaController queue sync 均归属顶层 `playback/` application package。Runtime 拥有实际 `Player.Listener` 语义、pending selection、队列 ↔ `MediaController` 同步、seek / tuning / shuffle / transport 命令执行及 App 侧轻量 session/bootstrap 编排；通过单一 `PlaybackRuntimeSnapshot` 向 facade 发布状态。`PlaybackConnectionSession` 继续用连接 generation 拒绝旧回调，陈旧队列镜像继续由请求号、本地 revision 与当前连接校验拒绝。
_Avoid_: 让 Compose state 进入 runtime；为了缩短 runtime 再拆一组只转发 lambda 的 shallow coordinator

**Playback package ownership（播放包依赖方向）**：
顶层包形成严格无环有向图（DAG）：`audio/`、`util/`、`usb/`、`queue/`、`diagnostics/`、`externallyrics/` 为零上层依赖的叶节点包；`data/` 保留曲库、Room、偏好和跨层 domain/value（播放恢复快照持久化归 `data/playback/ServicePlaybackStateStore`）；`audiofx/` 承载跨 `audio/` 与 `data/` 的应用音效/响度端口协调（`MicaEqualizerManager`、`EqualizerSnapshot`、`LoudnessScanPort`），`actions/` 承载歌曲跨层动作流程（`SongActions`）；`media/` 持有 Media3 service、音频管线与 transport implementation；`playback/` 持有 App 侧播放 application coordination。`data/` 禁止反向 import 顶层 `media/` 或 `playback/`，非 `data/` 包禁止直接访问 `MicaDatabase` 或 Room `*Dao`，且全部顶层包零循环依赖均由 `DataLayerDependencyStructureTest` 持续守卫。
_Avoid_: 为消除依赖而造只转发接口；把 transport/runtime 类型重新塞进 data；把真正的共享值对象留在 implementation package

**SleepTimerController（睡眠定时器控制器）**：
`MicaApp` 持有的进程级播放策略；倒计时、淡出和到期暂停必须独立于 `MainViewModel` / Activity 生命周期。启动定时器时保存当前 App 播放增益，淡出只缩放该基线，到期或取消后恢复该基线；到期通知经短生命周期事件流交给当前 UI，不持有 Composable 或 ViewModel 回调。它不持久化倒计时，进程死亡后不恢复。
_Avoid_: 使用 `viewModelScope` 承载播放定时器；取消时固定写回 `1f`；让进程级对象持有 UI 回调

**Playback song resolver（播放曲目解析边界）**：
`PlayerController` 进程级只持有 `TransientPlaybackCatalog` 的解析器；曲库解析器只作为 `bootstrapQueue` 的一次性参数，用于恢复当前服务队列或首次镜像，调用返回后不得留在播放器、协调器或进程单例中。这样 Activity / `MainViewModel` 销毁时不会被播放控制器反向持有，也不会为了解析队列在进程级常驻整套曲库或歌词。
_Avoid_: 在 `PlayerController` 保存 `MusicLibrary` / `MainViewModel` 的 bound method；把全库快照复制到进程级 resolver；用 resolver 缺失接受不可信的 caller metadata

**PlaybackStatisticsTracker（播放统计跟踪器）**：
App 侧运行时统计状态机。用户明确点播/重播仍由 `PlayerController` 的请求加匹配的 seek/transition 证据确认；自然下一首和单曲循环的权威边界来自 Service 所持有的原始 `Player.onPositionDiscontinuity(AUTO_TRANSITION)`，经一次性 `MediaSession` custom command 送到 Controller，避免依赖 `MediaController` 对相同 `PositionInfo` / `MediaItem` 的差分合并。状态机只接受跨 mediaId 的自动边界，或同 mediaId 且位置从后向前回卷的自动边界；Controller 侧 AUTO/REPEAT 回调仅作状态同步，不能自行创建自动播放会话。每个确认边界最多创建一个待发布会话，且只在目标歌曲实际处于 playing 时发布一次；同曲 seek、暂停恢复、连接恢复和通知歌词 `replaceMediaItem` 元数据刷新均不得创建会话。连续收听时长仍按 session 向下取整发布整秒。它不写曲库、不持久化，也不参与出声或队列推进；发布结果由进程级 `PlaybackStatisticsRepository` 消费。
_Avoid_: 在 `PlayerController` callbacks 中重新实现去重、pending target 或收听 session 结算

**PlaybackStatisticsRepository（播放统计仓库）**：
`MicaApp` 持有的进程级播放统计持久化 owner。绑定 `PlayerController.onSongPlayStarted` / `onSongListenSecondsAdded`，经无界 FIFO `Channel` 单消费者串行写入 `PlayHistoryStore`（生产者只 enqueue，避免 play count / listen seconds 的 get-then-edit 竞态）；可选 presentation sink（通常为当前 `MusicLibrary.applyPlayStats`）仅刷新 Compose 曲目展示。Activity/ViewModel 销毁不得取消其写入 scope；sink 缺失或已 `release` 的曲库不得阻塞持久化。冷启动或重新加载曲库时仍经 `withPlayStats()` 从 `PlayHistoryStore` 合并到 `Song`。
_Avoid_: 把统计持久化绑到 `MainViewModel` / `MusicLibrary.ioScope`；对每次事件独立 `launch` 写 prefs；仅靠置空 Controller 回调“修泄漏”而丢掉后台播放统计

**RemoteSourceManager（远端来源管理）**：
应用侧远端来源配置与 catalog 同步入口。同一 `sourceInstanceId` 的 Navidrome / WebDAV / SMB / Emby catalog sync（含手动与 WorkManager 自动）经 per-source mutex **单飞串行**，避免同配置并发 refresh 共用 `RemoteOperationToken` 时后完成的旧 listing 覆盖新结果。`beginOperation` / `beginOperationSnapshot` 仍只快照 `(configRevision, operationGeneration)`，不在每次 begin 推进 generation；generation 仍由源编辑 `replace` 或显式 `invalidateOperations` 推进。Emby 使用 Keystore 加密的 API Key（仅以 `X-Emby-Token` 注入瞬时 HTTP 请求），同步上限 10,000 首，音频内嵌封面与歌词均按需加载而不随 catalog 批量下载。
_Avoid_: 绕过 Manager 直接并发调用各 `*SourceSync.sync`；把每次 artwork/stream `beginOperationSnapshot` 当成会 bump 的 refresh 代际

**Authoritative playback queue（权威播放队列）**：
服务侧 `MicaCompositePlayer.playlistItems`（经 `playbackQueueSnapshot()` 暴露）为唯一真相源；`ServicePlaybackEngineCoordinator` 的 `onEnded` / `startAt` / 失败跳曲均读此快照。App 内 `PendingPlaybackNavigation` 在 binder 延迟时携带切歌意图。
_Avoid_: 在 `PlayerController` 内维护与服务等长的并行队列并驱动出声

**ServicePlaybackStateStore（服务播放状态存储）**：
服务侧权威持久化：完整队列 `songId` 顺序、当前曲 ID、索引、进度毫秒、repeat/shuffle、`playWhenReady`、音质模式等 JSON 快照；由 `ServicePlaybackStateCoordinator` 刷盘。只持久化重启后可恢复的队列：临时外部歌曲必须具有可存续的 URI 权限（MediaStore authority 或已持久化 grant），否则整条临时队列不落盘。冷启动 `PlayerController.bootstrapQueue()` 的**主数据源**（service_wins），Service 恢复后默认**不**自动开始播放。若 `PlaybackUiPreferences.autoPlayOnLaunch` 开启，App 在本次进程首次出现可播当前曲后请求一次 `play()`；外部点播等显式播放意图优先，回到前台不重复触发。
_Avoid_: 在 App 侧另存一套与服务等长的队列并当作恢复真相源

**PlaybackSession（播放会话）** / **PlaybackSessionStore**：
App 侧轻量持久化：当前曲 ID、进度毫秒、shuffle 开关；`PlayerController` 运行中仍会写入。`bootstrapQueue` 仅从中读取 shuffle 等 App 偏好，**不再**承担完整队列恢复。`restoreSession()` 已废弃。
_Avoid_: 把 PlaybackSession 当作冷启动队列恢复的唯一来源、session token、playback state（指 UI 三态时）

**Insert play next（插播下一首）**：
将一首曲插入当前项之后；经 `MediaController` 更新 Exo 播放列表，当前曲不中断，曲终或用户显式切歌时出声到插入项。
_Avoid_: add to queue（未强调「紧挨下一首」时）

## 播放状态（UI 只读输入）

播放页 UI **只读**以下三态；不得绕过它们直接摸 `PlayerController` 内部字段。

**PlaybackSurfaceState**：
表面播放态：当前曲、播放执行态、用户播放意图、输出可用态、播放模式与队列当前下标。三个维度必须正交，禁止再用 `playWhenReady` 同时表示“正在出声”“用户希望恢复播放”和“输出链路可用”。

- `PlaybackExecutionState` 只描述 Media3 实际执行：`UNAVAILABLE / IDLE / PAUSED / PREPARING / BUFFERING / PLAYING / SUPPRESSED / ENDED / ERROR`。
- `PlaybackIntent` 只描述语义播放意图：`PLAY / PAUSE`。USB 输出切换期间以 Coordinator 当前 generation 的 frozen intent 为准，技术性 retire/rebuild 不得改写为用户暂停。
- `PlaybackOutputAvailability` 只描述输出链路：`INACTIVE / STABLE / SWITCHING / WAITING_FOR_PERMISSION / WAITING_FOR_DEVICE / RECONNECT_REQUIRED / FAILED`。USB reducer 的内部 phase 必须在 Coordinator owner 内折叠后发布，不得直接泄漏给播放页。

主播放按钮显示的是可执行动作而不是裸 `playWhenReady`：自然曲尾 `ENDED` 必须显示“播放”，点击后从当前曲 0ms 重启；`BUFFERING / PREPARING / SUPPRESSED` 且仍有 `PLAY` 意图时显示“暂停”，允许取消继续播放。输出切换的详细视觉和禁用策略仍由播放页组件根据 `PlaybackOutputAvailability` 决定，不得反推或覆盖执行态。
_Avoid_: player state（笼统说法）、alacStreamActive

**PlaybackProgressState**：
进度态：当前位置、总时长、`pendingSeekMs`（seek 尚未反映到进度前）。单曲循环回卷由 Service 权威 `AUTO_TRANSITION` 边界重置展示时钟，不能依赖 `MediaController` 对相同 `PositionInfo` / `MediaItem` 的第二次 discontinuity；用户拖动进度时该边界不得覆盖 pending seek。
_Avoid_: timeline、position state

**PlaybackQueueState**：
队列态：完整队列列表与 `currentIndex`。
_Avoid_: queue snapshot（非持久化语境时）

## 播放操作（UI 输出）

**NowPlayingActions**：
播放页对 `PlayerController` / 设置的**唯一**写操作集合：播放控制、seek、队列编辑（含 `removeSongById`）、播放模式、沉浸切换、插播与整队替换。
_Avoid_: 在子组件里散落 `playerController.xxx()` 调用；删除时跨 await 快照队列再 `setQueue`

**Seek UI active（进度 UI 钉住）**：
用户拖动进度条或歌词 seek 期间，进度展示与播放器进度解耦，避免条在手指下跳动。
_Avoid_: scrubbing（文档与 issue 中用中文描述）

## 出声与媒体服务

**MicaMediaService**：
独立于 Activity 的 `MediaSessionService`：持有 `ExoPlayer`、`MediaSession` 与播放协调器，对接通知栏、锁屏、蓝牙与系统媒体控制。
_Avoid_: playback service（无专名时）、background service

**External lyrics overlay（外部歌词悬浮层）**：
`media/DesktopLyricsOverlayState` 是媒体侧唯一歌词投影 owner：`NotificationLyricsCoordinator` 解释歌词并发布受限的桌面/状态栏当前行状态。`externallyrics/ExternalLyricsOverlayControl` 是 media 可见的窄控制 seam；Android `WindowManager`、权限 Intent、`DesktopLyricsOverlayService` 与 Compose 渲染归 `ui/overlay`，由 `MicaApp` composition root 提供控制实现。media 不得 import `ui.*`，presentation 只消费 media projection，不重复解析歌词或自行维护播放 position ticker。
_Avoid_: 在 `MicaMediaService` 直接引用 overlay Service / Compose 组件；把 `MicaTheme`、marquee 等 UI helper 复制进 media；让 overlay 窗口自行重新解释整份歌词

**SpectrumAnalyzerStateOwner（频谱分析状态 owner）**：
媒体生命周期内将 `PlaybackUiPreferences.spectrumTapEnabled` 的派生资格应用到 `MicaSpectrumAnalyzer`：启动恢复不通知管线，三个资格偏好在运行时变化时沿既有 callback 重配 offload 并按需 flush；UI 只写偏好。
_Avoid_: 由 `AppUiSettings` 直接调用 `MicaSpectrumAnalyzer.setEnabled`

**Audio pipeline coordinator（音频管线协调器）**：
媒体生命周期内 EQ、频谱 tap、ReplayGain DSP、声道平衡、音效实验室 DSP、offload 偏好、offload 熔断与输出路由变化的状态转换 owner。所有外部 callback 先投递到 `MicaMediaService.mainHandler`，再由 `AudioPipelineCoordinator` 串行使旧熔断工作失效、推导有效 offload、写入 Exo 配置、持久化音质模式并按事件规则 flush；`AudioOffloadCircuitBreaker` 仍拥有其延迟任务 generation。确认 offload 失速后先回 PCM 并验证播放推进，再按 build fingerprint 记录失败并停用 offload；用户可在设置中手动重试，固件/策略更新会获得一次新尝试。`MicaMediaService` 只装配这些 adapter 与生命周期。音效实验室激活会关 offload 并 latch PCM，但不把 `AudioQualityMode` 改成 DSP。
_Avoid_: 在 `MicaMediaService` 的各 callback 中分别重写 offload 推导、熔断失效或 flush 顺序；把 route monitor、熔断器或 EQ 实现吞进协调器

**Exo playback pipeline（Exo 播放管线）**：
唯一出声路径：`ExoPlayer` → `MicaExtractorsFactory` / `MicaRenderersFactory` → `libffmpegJNI.so`（ALAC、DSD 等扩展）→ `MicaAudioProcessorChain`（DSD 降采样 / 频谱 / EQ）→ `AudioTrack`。
_Avoid_: 软件播、双后端、libmica_ffmpeg

**USB-exclusive output（USB Host 真独占输出）**：
Hybrid 已接入独立 USB Host 输出路径：App 持有目标 USB audio interface，负责权限、claim、格式协商、传输与释放，并绕过系统共享 `AudioTrack`。当前代码范围包含 Shared PCM、Exact PCM、显式 DoP 与实验性 Native DSD，并以 descriptor-first + reviewed/runtime quirk 的方式扩展 DAC 兼容；多设备歧义与无法证明的 framing 继续 fail-closed。当前决策与验证边界见 `docs/adr/0004-usb-exclusive-hybrid.md` 和 `docs/USB_EXCLUSIVE_HYBRID_STATUS.md`；ADR-0001 与 `docs/USB_EXCLUSIVE_AUDIO_STATUS.md` 保留为历史原型/架构证据。

`UsbOutputCoordinator` 是 USB 输出协调层唯一 owner：持有 reducer state、target/probe、shared-route wait、Android topology/permission/audio-device callback、owner facts、telemetry、operation fencing 与 effect 顺序；`MicaMediaService` 只通过 `UsbOutputCoordinator.start/submit/close` 和窄 `UsbOutputPlaybackPort` 参与。三种身份域必须严格分离：模式 `generation` 表示用户输出意图，`UsbOutputOperationId` 表示 probe / permission / timeout 尝试，`UsbRequestEpoch` 只由 `UsbHybridSessionOwner` mint 并表示 native session 所有权；不得用相同 `Long` 在这些域之间转换。Coordinator `close()` 必须先封死 Android/延迟回调并退役播放栈，再关闭 owner 与 Android/native adapter。USB 拔出事件仅在已知 `runtimeHandle` 匹配当前候选或 owner 目标时释放播放；目标未知时保留原有断开处理。USB 插入事件必须携带 `runtimeHandle` 与音频输出相关性；非音频设备不得启动探测，独占权限等待、打开或活动阶段只接受当前目标身份，不能因扩展坞上的无关设备重启独占链路。
_Avoid_: 把 `AudioTrack.setPreferredDevice`、framework direct support 或现有 `UsbDirectPcm` 最小链称为 USB 独占

**Applied ReplayGain（实际 ReplayGain）**：
当前曲目最终传给播放器的 ReplayGain 线性系数；以实际受限后的系数为事实，`1f` 表示未修改信号。TRACK/ALBUM 设置本身不等于已衰减，缺少可用标签时仍为 `1f`。
_Avoid_: 仅从 ReplayGain 设置或标签推测实际增益

**Audio quality consent（音质改动许可）**：
任何可能降低播放保真度的实现（位深/采样率缩减、关闭 float 或 hi-res 直通、全格式共用劣化链路、有损转码、默认 EQ/限幅等）**必须先向用户明确说明影响范围与对象格式**，并**在得到明确允许之前不得实现或默认启用**。Agent 与贡献者均须遵守；细则见 `.cursor/rules/audio-quality-consent.mdc`。
2026-08-30 已允许 **opt-in 音效实验室**（立体声宽度、低/高架、混响房间/阻尼/湿比、360° 环绕强度/转速）：默认关闭；仅 Shared PCM 软件 DSP；USB 独占旁路。未允许压缩器、动态 EQ 或系统 `AudioEffect`。
_Avoid_: 为修单一格式（如 DSD）擅自改动全局 Sink 且不在文档与对话中事先披露对 FLAC 等的影响

**PlaybackRouteDecision**：
对一首 `Song` 判定 Exo 是否可播；`.dsf` 与常规格式为 `Supported`，`.dff` 为 `Unsupported`（可扫描入库，播放时拒绝并提示）。
_Avoid_: codec path、PlaybackBackendKind

## 播放页与壳层

**播放页（Now Playing page）**：
全屏播放界面：封面区、下半屏、队列 Sheet；入口为迷你播放栏展开或 `PlayerSheetHost`。
_Avoid_: player screen（文档用中文）、full player

**PlayerSheetHost**：
迷你栏与播放页之间的展开 / 收起宿主，管理全屏 overlay 与返回键。
_Avoid_: player modal、bottom sheet（指播放页整体时）

**迷你播放栏（MiniPlayer）**：
主页底部的紧凑播放控件；点击展开播放页。样式由 `MiniPlayerStyle` 决定。浮岛卡片的歌名/歌词区仅在文字超出宽度时左右缘渐隐；左对齐且能放下时不渐隐左缘，避免首字被遮罩吃掉。
_Avoid_: mini bar、bottom player、now playing bar

**下半屏（lower panel）**：
播放页封面以下的区域：元数据、歌词、进度与控制区（chrome）。
_Avoid_: bottom sheet、footer

**自定义下半屏布局（custom lower layout）**：
`CUSTOM_STANDARD` 专属的六组件布局：专辑封面、信息行、歌曲标题、紧凑歌词、进度条、播放控制。`PlayerLowerLayoutConfig` 仍保存顺序、`50%..200%` 缩放（进度条的 32dp 触控区与轨道厚度一并缩放；小于 100% 时轨道变短，大于 100% 时长度顶满、只加粗）、显隐、间距、顶部/底部留白、歌词行数，并新增 `freeformEnabled` 与每组件 `elementOffsets`；配置经 `PlaybackUiPreferences` 持久化，读取后统一规范化。竖屏播放页在组件外空白处长按可进入自由布局编辑，设置 → 播放页 → 自定义标准主题中的“进入播放页布局编辑”也可直接展开播放页并发出一次性编辑请求；编辑态以六个现有组件为最小单位，拖动改变二维位置、双指改变大小；元素栏负责选择与显隐，并可在本次编辑会话内拖动（位置不落盘；换选中项时保持当前位置，不回到顶部）。连续手势只修改页面局部草稿，点击“保存”后才写入 `AppUiSettings.updateCustomPlayerLowerLayout`；取消、系统返回、旋转为横屏或切离 `CUSTOM_STANDARD` 会丢弃草稿，“恢复”只重置草稿且仍需保存。保存/显示时，接近原始横轴或纵轴 5‰ 的偏移吸附为零并显示辅助线，组件中心始终限制在可编辑画布内。编辑态会消费组件手势，避免误触切歌、seek、歌词页、播放按钮或队列。封面继续保留标准封面的点击、长按与横向滑动切歌链路；选中封面时元素栏下方可开关“点击封面暂停/播放”和“专辑图阴影”，均默认关闭，与拖动/缩放共用布局草稿，保存后才持久化。阴影复用浮岛迷你栏的 `FloatingIslandShadowHalo`，只作用于竖屏自定义标准封面。旧独立 key `custom_standard_cover_tap_play_pause` / `custom_standard_cover_shadow` 仅在新布局 key 缺失时回退。横屏不提供自由布局编辑入口。
_Avoid_: custom theme（未指封面行为时）、把自由布局编辑理解成无边界/可越过安全画布的任意 XY 画布

**Playback chrome（播放控制区）**：
下半屏中的进度条、播放按钮五件套、频谱与相关间距；与封面区相对。
_Avoid_: controls only、transport

**Playback queue sheet（队列 Sheet）**：
横屏仍是播放页侧栏，用来跳转、排序、删除当前队列。竖屏不再用 Bottom Sheet，而是播放页 `Queue` 场景：封面沿歌词聚焦同一套顶栏缩小，列表填入腾出的空间，底栏进度与五键收起；点选播放不关闭。
_Avoid_: queue dialog、playlist sheet、把竖屏队列理解成独立弹层

## 播放页场景与布局

**PlayerPageScene**：
播放页互斥主场景，优先级为队列 > 歌词 > 沉浸 > 普通（`Queue` > `Lyrics` > `Immersive` > `Normal`）。
_Avoid_: mode、state（与三态 `Playback*State` 混淆时）

**Lyrics focus（歌词聚焦）**：
从普通播放页过渡到全屏歌词页的连续布局动画进度（`lyricsProgress` / `lyricsFocus`）；驱动封面缩小与底栏几何插值。竖屏队列复用同一套封面顶栏几何，由 `headerFocus = max(lyricsProgress, queueProgress)` 驱动，避免歌词与队列切换时封面回弹。
`CUSTOM_STANDARD` 不进入该布局变形，而是复用粒子封面进入歌词云的横向整页滑动；播放页保持正常态，歌词目标页预先挂载。自定义标准打开竖屏队列时，封面从当前布局槽插值到歌词顶栏，不切到标准播放页。粒子封面打开竖屏队列时保持 GLES 层，只把封面槽缩到顶栏，不换成静态 `SongCover`，也不走歌词那种铺满全屏。拍立得打开竖屏队列时 Polaroid View 原位淡出（保持倾角与休息态尺寸），不转正、不飞顶栏；顶栏（含独立淡入的小专辑图）与列表另行淡入，标题留在下半屏原位一起淡出。
_Avoid_: lyrics mode（指布尔 `lyricsExpanded` 时）、歌词页（指动画结束后的稳定态时）

**Lyrics page（歌词页）**：
`lyricsExpanded == true` 时的稳定 UI：全屏歌词列表、专用进度与控制布局。
_Avoid_: expanded lyrics（指组件名时可用「展开歌词」）

**Compact lyrics（紧凑歌词）**：
普通播放页下半屏中的少量歌词行（通常三行），点击可进入歌词页。标准 / 粒子封面 / 平行封面带 / 复古立体封面可通过 `CompactLyricsLineMode`（`PlaybackUiPreferences`，默认自动）固定为一行、三行，或沿用布局引擎按高度自适应；自定义标准仍用布局编辑里的行数。
_Avoid_: inline lyrics、mini lyrics

**Expanded lyrics（展开歌词）**：
歌词页中的全屏可滚动歌词列表，支持自动滚动与行内 seek。
_Avoid_: fullscreen lyrics（与场景名重复时）

**Immersive lower（沉浸模式）**：
隐藏或弱化下半屏 chrome、突出封面的浏览态；由 `playerImmersiveLower` 设置项控制。
_Avoid_: fullscreen mode、cinema mode

**PlayerPageLayoutEngine**：
单帧原子布局计算器：给定冻结后的尺寸与动画 progress，产出整页几何与 alpha。
_Avoid_: 在组件内各自算一套布局

**PlayerPageFrame**：
布局引擎一帧的输出：场景、各 progress、封面区 `CoverFrame`、下半屏 `LowerPanelFrame` 及 `spectrumEnabled` 等。
_Avoid_: layout state（泛指时）

**Layout freeze（布局冻结）**：
模式切换前先快照 `panelHeight`、`layoutMode`、间距等，再算帧、再跑动画；禁止在动画途中用正在变的测量值重算目标。
_Avoid_: debounce layout

**Track skip direction（切歌方向）**：
上一曲 / 下一曲时供封面擦除动画消费的方向信号（`TO_PREVIOUS` / `TO_NEXT`），一次性消费。
_Avoid_: swipe direction（封面手势未切歌时）

**Cover switch guard（切歌保护期）**：
切歌或封面流手势按下起，至回弹 / 切歌动画结束前；此期间关闭频谱，避免旧封面或旧频谱闪帧。
_Avoid_: debounce、loading

## 封面与进度呈现

**PlayerCoverFlowMode（播放页封面行为）**：
封面区交互形态，设置 → 播放页封面行为：
`STANDARD`（标准大封面，横向轻扫切歌）；
`CUSTOM_STANDARD`（以标准大封面为基准，下半屏使用 `PlayerLowerLayoutConfig`，禁止下半屏沉浸，歌词页统一横向整页滑动）；
`PARTICLE_COVER`（粒子封面，封面边缘粒子化与切歌分解动画；现网纯 **GLES** `TextureView` + `ParticleCoverRenderer`；WebView 旧管线 `ThreeParticleCoverHost` / `assets/particle_cover` 已于 `d0d5d56e` 退役；产品说明见 `docs/PARTICLE_COVER_OPENGL_MIGRATION.md` §0）；
`PAUSE_FOLD`（平行封面带）；
`RETRO_3D`（复古立体封面流）；
`PHOTO_STACK`（拍立得回忆，拍立得叠放转场）。
`PARTICLE_COVER`、`PAUSE_FOLD`、`RETRO_3D`、`PHOTO_STACK` 强制裁切填充、忽略「原样比例」；`CUSTOM_STANDARD` 保留标准封面的显示策略。`CUSTOM_STANDARD` 与 `PARTICLE_COVER` 不支持下半屏沉浸。拍立得支持下半屏沉浸，并把歌名/歌手收进前卡白边；可选在播放中用当前歌词替换该白边标题（过长走马灯，有逐字时间轴时填充）。
_Avoid_: carousel（无专名时）、cover flow（小写泛指全部非标准模式时）

**Cover flow（封面流）**：
`PAUSE_FOLD` / `RETRO_3D` 下的邻曲封面带与手势切歌；七轨 `CoverFlowRails` + `CoverFlowCarouselView` View 岛实现。不含粒子封面或拍立得主题。
_Avoid_: 3D cover（未指 RETRO_3D 时）、把粒子/拍立得称作 cover flow

**CoverDisplayMode（封面显示模式）**：
列表 / 迷你栏 / 播放页封面的缩放策略：`CROP_FILL` 或 `FIT_ORIGINAL`（原样比例）。
_Avoid_: aspect mode、fit mode

**Cover edge progress（封面底边进度）**：
进度条叠在封面底边，而非标准进度区；与「标准进度区」互斥显示（交叉淡化）。
_Avoid_: edge seek bar、overlay progress

**Video album cover（视频专辑封面）**：
默认关闭，仅 `PlayerCoverFlowMode.STANDARD` 的全屏播放页生效。文件夹扫描只索引歌曲同目录 `.mp4` 的名称与 URI：文件名精确等于专辑名优先，否则以 NFKC、空白折叠和 `Locale.ROOT` 大小写归一化匹配；不做标点/后缀模糊匹配，空/未知专辑或多候选歧义回退静态封面。独立短生命周期 Media3 播放器禁用音轨，随音乐暂停，后台、锁屏、离页或切歌释放；视频沿用静态封面矩形居中裁切，首帧前及错误时显示静态图或已缓存海报。索引构建为 O(歌曲数 + MP4 数)，文件夹遍历本身不打开视频；选项开启时在曲库发布后对去重后的匹配 URI 单线程后台抽首帧写入海报缓存（命中跳过、新扫描取消旧任务），不阻塞扫库进度。
_Avoid_: 复用主音频播放器、请求视频权限做设备全盘扫描、为匹配同步解析视频、对未匹配 MP4 解码、模糊匹配不同文件夹或同名歧义专辑

**Music video sidecar（音乐 MV sidecar）**：
文件夹曲库内与音乐文件同目录、同基本文件名的一对一 MP4。音乐文件是唯一声音来源；主 Service 的单 ExoPlayer 以 audio-only 音乐源和 video-only MP4 源组成同一时间线。独立 `music_video_enabled` 默认关闭，变化从下一首不同歌曲生效；仅标准封面、前台 RESUMED、非歌词页时启用视频 renderer 和 Surface。画面位于纯黑 1:1 容器内按像素宽高比 Fit，优先级为 MV > 视频专辑封面 > 静态封面。详见 ADR-0005。

_Avoid_: 双播放器同步、播放 MP4 音轨、人工偏移/字幕/PiP/模糊后缀匹配、后台解码、全曲库海报或末帧预取、因 MV 改变采样率/位深/音频 renderer/DSP/USB 输出模式

**Standard progress（标准进度区）**：
下半屏 chrome 中的常规进度条与时间显示；与封面底边进度二选一为主显示。
_Avoid_: normal progress bar（契约外简称）

**Chrome progress alpha（控制区进度透明度）**：
标准进度与封面底边进度交叉淡化用的统一 alpha；切换期间标准进度条保持挂载。
_Avoid_: 用条件挂载 / 卸载切换两套进度

## 2026-10-09 新增领域协议

**Effective playback order（有效播放顺序）**：
服务端已接受的明确 permutation，不等于 Media3 物理队列下标，也不能仅凭 seed + 当前曲推算。由 `PlaybackOrderState` 形成，`ServicePlaybackOrderOwner` 校验并接受；插播、拖动、删除、追加必须更新有效顺序与源顺序。自然切歌/失败跳曲与 UI 镜像使用同一 accepted order；持久化保存逻辑随机标志与游标，旧 seed-only 快照只能降级兼容。跨进程重构不能直接沿用当前同进程 AtomicLong token。参见 ADR-0008。
_Avoid_: 编辑后重新掷 shuffle seed；跨 await 使用过期队列完整覆写；把 native shuffle flag 当作唯一逻辑播放模式

**SMB selected folder publication（SMB 选定范围发布）**：
普通目录浏览只读目录项、不逐首打开音频。用户显式选择文件夹才启动范围完整发现；完成后先原子提交可播放的文件名条目，再按 source token + 独立 folder request identity 有界加载/复用 metadata，第二阶段一次提交标签。取消或进程退出保留已提交条目，刷新同目录可重试；不完整发现和旧请求不能删除或污染已发布曲库。详见 ADR-0007。
_Avoid_: 把浏览写成后台全库扫描；以半成品发现作 missing 证明；把旧阻塞网络调用结果写入新请求；预读全部图片或歌词

## 频谱与视觉设置

**Spectrum（频谱）**：
附着在**当前有效进度布局**上的实时频谱条；是否显示由 `PlayerPageFrame.spectrumEnabled` 统一决定，组件不得自行推导。
_Avoid_: visualizer、频谱模式（暗示独立布局时）

**Spectrum eligibility（频谱资格）**：
组件优先级：歌词切换 > 沉浸 > 切歌保护期 > 稳定播放且设置开启。不满足时频谱必须关闭。
_Avoid_: 根据 `lyricsProgress` 或 `showStandardProgress` 在组件层再判一次

**AppUiSettings**：
界面偏好的 Compose 即时镜像：主题与外观经 `AppearancePreferences`、歌词经 `LyricsPreferences`、播放页 UI 经 `PlaybackUiPreferences` 持久化。播放页只读、经 `NowPlayingActions` 或设置页写入。
_Avoid_: 在 Composable 内直接读 `SharedPreferences` 或绕过门面写 key

**PlayerLowerBackgroundMode（播放页背景）**：
播放页下半屏（及必要时全屏）背景样式，设置 → 播放页背景：
`THEME`（主题色）、`ARTWORK_GRADIENT`（封面渐变）、`COVER_GLOW`（封面模糊）、`DYNAMIC_LIGHT`（动态烟云，设置 UI 暂隐藏，低分辨率封面纹理 + GLES 渲染）、`DYNAMIC_ARTWORK`（流光溢彩，多层封面纹理 + shader 切歌 crossfade）、`STAR_MAP`（星图，连续球面星图与太阳系天体）、`RAIN_GLASS`（雨幕玻璃，静态街景 + 自有 GLES 水滴/湿痕/折射/模糊链）。
与 `PlayerCoverFlowMode` **并列、可任意组合**。
_Avoid_: player theme、background preset、把播放页背景与封面行为混为一项设置

**Shared cover transition（共享封面转场）**：
迷你播放栏与播放页之间同一封面矩形的连续转场（共享元素动画）。
_Avoid_: hero animation（无专名时）

## UI 播放适配层

**Playback UI adapter（播放 UI 适配层）**：
`MicaMainActivity` / `AppNavigation` 中把 `PlayerController`、`AppUiSettings` 等 App 侧对象翻译成页面需要的 state/actions 的装配代码；它可以持有 `PlayerController`，但不承载播放业务规则。
_Avoid_: 把适配层拆成只有一个实现的 interface

**HomePlaybackState**：
主页、曲库浏览、搜索、歌单列表只读的播放摘要：当前 `Song`、播放中状态与当前播放队列。列表 UI 只用它判断高亮、迷你播放栏显示和删除后队列修正。
_Avoid_: 在列表组件里直接读取 `PlayerController.currentSong` / `isPlaying`

**HomePlaybackActions**：
主页输出到播放门面的最小动作集合：同步播放状态、插播下一首、替换播放队列、播放/暂停、下一首。主页子组件通过显式 action 触发播放，不直接接收 `PlayerController`。
_Avoid_: 在 `HomeScreen`、`SongListPanel`、`LibrarySearchPanel`、`HomeBrowseContent` 中散落 `playerController.xxx()`

播放页 UI 以 `PlaybackSurfaceState`、`PlaybackProgressState`、`PlaybackQueueState` 和 `NowPlayingActions` 为接口；主页 UI 以 `HomePlaybackState` 和 `HomePlaybackActions` 为接口。`PlayerSheetHost`、`NowPlayingScreen`、`HomeScreen`、歌曲列表和搜索面板不得直接接收 `PlayerController`；`AppNavigation` 和 `MicaMainActivity` 作为装配层例外。
