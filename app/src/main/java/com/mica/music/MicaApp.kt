package com.mica.music

import android.app.Application
import android.net.Uri
import com.mica.music.usb.UsbHybridDiagnosticsPort
import com.mica.music.media.usbhybrid.MediaUsbHybridDiagnosticsPort
import com.mica.music.media.loudness.MediaLoudnessScanPort
import com.mica.music.media.MediaPlaybackCapabilityReportProvider
import com.mica.music.diagnostics.PlaybackCapabilityReportProvider
import com.mica.music.audiofx.loudness.LoudnessScanPort
import com.mica.music.imaging.MicaImageLoaders
import com.mica.music.data.AlphabeticalText
import com.mica.music.data.LyricsHydrationCoordinator
import com.mica.music.data.MusicLibrary
import com.mica.music.data.PlaybackStatisticsRepository
import com.mica.music.data.ProcessPlaybackSongResolver
import com.mica.music.data.PlaylistStore
import com.mica.music.data.StartupBrowseTarget
import com.mica.music.data.library.LibraryPlaybackIoSnapshot
import com.mica.music.data.preferences.LibraryBrowseSettings
import com.mica.music.media.MicaSpectrumAnalyzer
import com.mica.music.playback.PlayerController
import com.mica.music.playback.SleepTimerController
import com.mica.music.data.TransientPlaybackCatalog
import com.mica.music.data.remote.AndroidKeystoreRemoteCredentialStore
import com.mica.music.data.remote.AndroidTagLibRemoteTrackMetadataProbe
import com.mica.music.data.remote.RemoteAutoSyncScheduler
import com.mica.music.data.remote.RemoteCatalogRepository
import com.mica.music.data.remote.RemoteLyricsRepository
import com.mica.music.data.remote.RemoteRuntimeHost
import com.mica.music.data.remote.RemoteRuntimeServices
import com.mica.music.data.remote.RemoteSourceManager
import com.mica.music.data.scanner.ScanCacheManager
import com.mica.music.externallyrics.ExternalLyricsOverlayControl
import com.mica.music.media.DesktopLyricsOverlayStateStore
import com.mica.music.media.InProcessPlaybackBridge
import com.mica.music.media.InProcessPlaybackBridgeOwner
import com.mica.music.media.PlaybackWidgetBridgeFactory
import com.mica.music.data.playback.ServicePlaybackStateStore
import com.mica.music.data.playback.isExternalAudioUriRestorableNow
import com.mica.music.ui.overlay.AndroidExternalLyricsOverlayControl
import com.mica.music.widget.PlaybackWidgetCoordinator
import com.mica.music.util.BluetoothAudioDiagnostics
import com.mica.music.util.DiagnosticLog
import com.mica.music.data.preferences.DetailedDiagnosticsPreferences
import com.mica.music.util.AudioEnvironmentDiagnostics
import com.mica.music.util.SpatialAudioMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.runtime.snapshotFlow
import com.mica.music.data.remote.RemoteMediaIdCodec
import com.mica.music.data.remote.mergePlaybackMetadata
import com.mica.music.data.remote.smb.SmbNowPlayingMetadata
import com.mica.music.data.remote.smb.SmbOptionalIo
import com.mica.music.playback.PlaybackExecutionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.collectLatest

class MicaApp : Application(), InProcessPlaybackBridgeOwner, RemoteRuntimeHost {
    /** Process-lifetime scope for playback behavior that must outlive Activity/ViewModel owners. */
    private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Explicit in-process coordination bridge shared between PlayerController/PlaybackRuntime and MicaMediaService. */
    override val inProcessPlaybackBridge: InProcessPlaybackBridge = InProcessPlaybackBridge.processDefault

    /** Composition-root widget observer factory so `media` never imports `widget`. */
    override val playbackWidgetBridgeFactory: PlaybackWidgetBridgeFactory =
        PlaybackWidgetBridgeFactory { context, player ->
            PlaybackWidgetCoordinator(context, player).also { it.start() }
        }

    /** Process-lifetime catalog for the current external queue. */
    val transientPlaybackCatalog = TransientPlaybackCatalog()
    private var externalRestore: Job? = null

    internal suspend fun awaitExternalRestore() {
        externalRestore?.join()
    }

    /** Persistent public remote-source/catalog state. No credential material is stored here. */
    val remoteCatalogRepository: RemoteCatalogRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RemoteCatalogRepository(this)
    }

    /** Android-Keystore-backed credential material, referenced from remote source rows by opaque ID. */
    val remoteCredentialStore: AndroidKeystoreRemoteCredentialStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidKeystoreRemoteCredentialStore(this)
    }
    internal val smbFolderLibraryLoader by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.mica.music.data.remote.smb.SmbFolderLibraryLoader(
            remoteCatalogRepository,
            com.mica.music.data.remote.smb.SmbFolderLibraryIndexer(
                remoteCatalogRepository, remoteCredentialStore,
                metadataProbe = AndroidTagLibRemoteTrackMetadataProbe(this),
            ),
            processScope,
            context = this,
        )
    }
    internal val remoteSourceManager: RemoteSourceManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RemoteSourceManager(
            remoteCatalogRepository,
            remoteCredentialStore,
            AndroidTagLibRemoteTrackMetadataProbe(this),
            automaticSyncRequest = { RemoteAutoSyncScheduler.requestCatchUp(this) },
            processScope = processScope,
            context = this,
        )
    }

    override val remoteRuntimeServices: RemoteRuntimeServices by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RemoteRuntimeServices(
            catalogRepository = remoteCatalogRepository,
            credentialStore = remoteCredentialStore,
            sourceManager = remoteSourceManager,
        )
    }

    /** Process-lifetime on-demand remote lyric loader; remote sync never fetches lyric payloads. */
    val remoteLyricsRepository: RemoteLyricsRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RemoteLyricsRepository(remoteCatalogRepository, remoteCredentialStore, context = this)
    }

    /**
     * Unified process-lifetime lyrics hydration coordinator shared by Now Playing UI, MiniPlayer,
     * media notifications, desktop/status-bar overlays, and Lyricon projection.
     */
    val lyricsHydrationCoordinator: LyricsHydrationCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        createLyricsHydrationCoordinatorFor { musicLibrary }
    }

    internal fun lyricsHydrationCoordinatorFor(targetLibrary: MusicLibrary): LyricsHydrationCoordinator =
        if (targetLibrary === musicLibrary) {
            lyricsHydrationCoordinator
        } else {
            createLyricsHydrationCoordinatorFor { targetLibrary }
        }

    private fun createLyricsHydrationCoordinatorFor(
        libraryProvider: () -> MusicLibrary,
    ): LyricsHydrationCoordinator = LyricsHydrationCoordinator(
        transientSongById = transientPlaybackCatalog::songById,
        localLyricsDataVersion = { libraryProvider().lyricsDataVersion },
        loadLocalLyricsOrNull = { songId, revision, priority ->
            libraryProvider().loadPersistedLyricsOrNull(songId, revision, priority)
        },
        remoteHydrator = { song, priority, isPrefetch ->
            remoteLyricsRepository.hydrateResult(
                song = song,
                priority = priority,
                isPrefetch = isPrefetch,
            )
        },
        ioDispatcher = Dispatchers.IO,
        prefetchScope = processScope,
    )

    /** Process-lifetime playback lookup; it must not capture a ViewModel or Activity callback. */
    val playbackSongResolver = ProcessPlaybackSongResolver(transientPlaybackCatalog)

    /** UI-facing loudness scan seam; decoding/persistence remains owned by media. */
    val loudnessScanPort: LoudnessScanPort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MediaLoudnessScanPort(this)
    }

    /** UI-facing playback capability report seam. */
    val playbackCapabilityReportProvider: PlaybackCapabilityReportProvider by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MediaPlaybackCapabilityReportProvider(this)
    }

    /** UI-facing USB diagnostics command seam; runtime state is published separately. */
    val usbHybridDiagnosticsPort: UsbHybridDiagnosticsPort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MediaUsbHybridDiagnosticsPort(this)
    }
    /** Process-lifetime lyric snapshot shared by the media service and desktop overlay. */
    val desktopLyricsOverlayStateStore = DesktopLyricsOverlayStateStore()

    /** Android presentation implementation behind the neutral external-lyrics control seam. */
    val externalLyricsOverlayControl: ExternalLyricsOverlayControl by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AndroidExternalLyricsOverlayControl(this)
    }

    /**
     * Process-lifetime playback facade. Activity/ViewModel destruction must never tear down
     * the service-backed playback session.
     */
    val playerController: PlayerController by lazy(LazyThreadSafetyMode.NONE) {
        PlayerController(this, playbackSongResolver, inProcessPlaybackBridge)
    }

    /** Process-lifetime sleep timer; Activity/ViewModel teardown must not cancel active playback policy. */
    val sleepTimer: SleepTimerController by lazy(LazyThreadSafetyMode.NONE) {
        SleepTimerController(processScope, playerController, this)
    }

    /**
     * Process-lifetime play-count / listen-seconds persistence. Must outlive Activity/ViewModel
     * so background playback after the UI is dismissed still records stats.
     */
    val playbackStatistics: PlaybackStatisticsRepository by lazy(LazyThreadSafetyMode.NONE) {
        PlaybackStatisticsRepository(
            context = this,
            isPersistentSong = { !TransientPlaybackCatalog.isTransientId(it) },
        ).also { statistics ->
            playerController.onSongPlayStarted = statistics.playStartedSink
            playerController.onSongListenSecondsAdded = statistics.listenSecondsSink
        }
    }

    val playlistStore: PlaylistStore by lazy(LazyThreadSafetyMode.NONE) {
        PlaylistStore(this, processScope)
    }

    /**
     * Process-lifetime local library authority. ADR-0002 / ADR-0006 require a single writer and
     * scheduler per Room database; Activity/ViewModel recreation must reuse this instance rather
     * than creating competing MusicLibrary owners or releasing it on ViewModel teardown.
     */
    val musicLibrary: MusicLibrary by lazy(LazyThreadSafetyMode.NONE) {
        MusicLibrary(this).also { library ->
            library.setPlaybackIoSnapshotProvider {
                val surface = playerController.playbackSurfaceState
                val current = surface.currentSong
                val activeInstance = current != null && when (surface.playbackStatus.execution) {
                    PlaybackExecutionState.PAUSED,
                    PlaybackExecutionState.PREPARING,
                    PlaybackExecutionState.BUFFERING,
                    PlaybackExecutionState.PLAYING,
                    PlaybackExecutionState.SUPPRESSED,
                    -> true
                    PlaybackExecutionState.UNAVAILABLE,
                    PlaybackExecutionState.IDLE,
                    PlaybackExecutionState.ENDED,
                    PlaybackExecutionState.ERROR,
                    -> false
                }
                LibraryPlaybackIoSnapshot(
                    currentStableObjectKey = current?.id,
                    currentMediaUri = current?.mediaUri,
                    hasActivePlaybackInstance = activeInstance,
                )
            }
            playbackStatistics.attachPresentationSink(library) { songId, stats ->
                library.applyPlayStats(songId, stats)
            }
        }
    }

    private val libraryFollowupConsumer: LibraryFollowupConsumer by lazy(LazyThreadSafetyMode.NONE) {
        LibraryFollowupConsumer(
            loadOutboxPage = musicLibrary::loadFollowupOutboxPage,
            consumeConfirmedMissing = { requests ->
                musicLibrary.consumeConfirmedMissingFollowups(playlistStore, requests)
            },
        )
    }

    private val foregroundTracker = ForegroundActivityTracker()
    private val libraryBootstrap = SingleFlightLibraryBootstrap()

    fun ensureLibraryInitialized() {
        val library = musicLibrary
        if (!libraryBootstrap.tryBegin()) return
        processScope.launch {
            try {
                val startupBrowseTarget = when (LibraryBrowseSettings.lastHomeSection(this@MicaApp)) {
                    "Artists" -> StartupBrowseTarget.ARTISTS
                    "Albums" -> StartupBrowseTarget.ALBUMS
                    else -> StartupBrowseTarget.NONE
                }
                library.loadCachedLibrary(startupBrowseTarget)
                // The identity migration runs inside the library DB load. Refresh the eagerly
                // constructed preference-backed playlist store after that migration completes.
                playlistStore.reloadFromStorage()
                libraryFollowupConsumer.drainToTail()
                library.launchAlbumArtCacheMaintenance()
                if (library.songs.isNotEmpty()) {
                    library.launchArtworkCacheRepairIfNeeded("startup")
                }
                libraryBootstrap.markCompleted()
            } catch (cancelled: CancellationException) {
                libraryBootstrap.markFailed()
                throw cancelled
            } catch (error: Throwable) {
                libraryBootstrap.markFailed()
                throw error
            }
        }
    }

    fun consumeLibraryFollowups() {
        processScope.launch {
            libraryFollowupConsumer.drainToTail()
        }
    }

    fun onMainActivityStarted(activity: Any) {
        if (!foregroundTracker.onStarted(activity)) return
        MicaSpectrumAnalyzer.setAnalysisActive(this, true)
        desktopLyricsOverlayStateStore.setAppInForeground(true)
        musicLibrary.onForegroundChanged(true)
    }

    fun onMainActivityStopped(activity: Any) {
        if (!foregroundTracker.onStopped(activity)) return
        MicaSpectrumAnalyzer.setAnalysisActive(this, false)
        desktopLyricsOverlayStateStore.setAppInForeground(false)
        musicLibrary.onForegroundChanged(false)
        playerController.persistPlaybackSessionNow()
        persistLibrarySortKeyCache()
    }

    fun persistLibrarySortKeyCache() {
        processScope.launch(Dispatchers.IO) { AlphabeticalText.persistPersistentCache() }
    }

    /** Optional SMB work follows the process playback owner, including background track changes. */
    private fun observeSmbPlayback() {
        processScope.launch {
            val metadata by lazy { SmbNowPlayingMetadata(remoteCatalogRepository, remoteCredentialStore, AndroidTagLibRemoteTrackMetadataProbe(this@MicaApp)) }
            snapshotFlow {
                val surface = playerController.playbackSurfaceState
                surface.currentSong?.id to surface.playbackStatus.execution
            }.onEach { (id, execution) ->
                SmbOptionalIo.currentMediaId = id
                val sourceId = id?.let(RemoteMediaIdCodec::decode)?.sourceInstanceId
                SmbOptionalIo.bufferingSourceId = sourceId.takeIf {
                    execution == PlaybackExecutionState.BUFFERING || execution == PlaybackExecutionState.PREPARING
                }
            }.collectLatest { (id, execution) ->
                if (id != null && execution == PlaybackExecutionState.PLAYING) {
                    try {
                        val enriched = metadata.load(id)
                        val current = playerController.playbackSurfaceState.currentSong
                        if (enriched != null && current?.id == id) {
                            playerController.refreshQueueMetadata(listOf(enriched.mergePlaybackMetadata(current)))
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Optional information must never stop playback. */ }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        AlphabeticalText.configurePersistentCache(File(filesDir, "library-sort-keys.bin"))
        processScope.launch(Dispatchers.IO) { AlphabeticalText.preloadPersistentCache() }
        com.mica.music.data.preferences.UsageTutorialPreferences.initialize(this)
        ScanCacheManager.runStartupCacheCleanup(this)
        SpatialAudioMonitor.install(this)
        DiagnosticLog.configureDetailedDiagnostics(DetailedDiagnosticsPreferences.state(this))
        DiagnosticLog.install(this)
        BluetoothAudioDiagnostics.install(this)
        AudioEnvironmentDiagnostics.install(this)
        MicaImageLoaders.init(this)
        com.mica.music.data.scanner.ManagedArtworkRecovery.transientSongLookup =
            transientPlaybackCatalog::songById
        RemoteAutoSyncScheduler.install(this)
        externalRestore = processScope.launch(start = CoroutineStart.UNDISPATCHED) {
            transientPlaybackCatalog.restoreAtStartup {
                withContext(Dispatchers.IO) {
                    ServicePlaybackStateStore(this@MicaApp).loadExternalSongs().mapNotNull { snapshot ->
                        val uri = runCatching { Uri.parse(snapshot.mediaUri) }.getOrNull()
                            ?: return@mapNotNull null
                        if (isExternalAudioUriRestorableNow(this@MicaApp, uri)) snapshot.toSong() else null
                    }
                }
            }
        }
        // Bind stats persistence before any MediaSession playback can publish sessions.
        playbackStatistics
        observeSmbPlayback()
    }
}
