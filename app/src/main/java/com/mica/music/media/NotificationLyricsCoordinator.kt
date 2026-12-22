package com.mica.music.media

import com.mica.music.lyrics.LyricsDisplayOptions
import com.mica.music.lyrics.LyricsDisplayProjection
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.mica.music.MicaApp
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsHydrationCoordinator
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsSession
import com.mica.music.data.LyricsSync
import com.mica.music.data.LyricsTiming
import com.mica.music.data.forDisplay
import com.mica.music.data.LyricDisplayRows
import com.mica.music.data.LyricLine
import com.mica.music.data.LyricToken
import com.mica.music.data.LyricTextRole
import com.mica.music.data.lyricRubyAlignment
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.ExternalLyricsMode
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import com.mica.music.data.SongLyricsOffsetStore
import com.mica.music.data.local.LibraryRepository
import com.mica.music.data.preferences.LibraryScanSettings
import com.mica.music.data.preferences.LyricsPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Updates notification metadata and external lyric projections at lyric boundaries. Playback,
 * retry and watchdog deadlines share one replaceable Handler callback, so the coordinator never
 * owns more than one scheduled wake-up.
 */
@UnstableApi
internal class NotificationLyricsCoordinator(
    private val context: Context,
    private val player: Player,
    handler: Handler,
    private val notificationPresentation: NotificationLyricsPresentationSink? = null,
    private val desktopLyrics: DesktopLyricsOverlayStateStore? = null,
    private val lyriconLyrics: LyriconLyricsSink? = null,
    private val transientSongResolver: ((String) -> Song?)? = null,
    private val lyricsHydrator: LyricsHydrationCoordinator? = null,
    private val songLoader: (suspend (LyricsLoadSpec) -> Song?)? = null,
    lyricsDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val playerHandler = if (handler.looper == player.applicationLooper) {
        handler
    } else {
        Handler(player.applicationLooper)
    }
    private val lyricsScope = CoroutineScope(SupervisorJob() + lyricsDispatcher)
    private val fallbackLocalRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LibraryRepository(appContext)
    }
    private val resolvedHydrator: LyricsHydrationCoordinator? = when {
        songLoader != null -> null
        lyricsHydrator != null -> lyricsHydrator
        appContext is MicaApp -> appContext.lyricsHydrationCoordinator
        else -> LyricsHydrationCoordinator(
            cache = SharedLyricsMemoryCache,
            transientSongById = { id -> transientSongResolver?.invoke(id) },
            localLyricsDataVersion = { LibraryScanSettings.lyricsParserVersion(appContext) },
            loadLocalLyricsOrNull = { songId, revision, priority ->
                fallbackLocalRepository.lyricsByIdIfSongExists(songId, priority, revision)
            },
            remoteHydrator = { _, _, _ -> LyricsHydrationResult.TransientUnavailable(null) },
            ioDispatcher = lyricsDispatcher,
        )
    }
    private val songCache = if (songLoader != null) {
        NotificationLyricsSongCache(
            scope = lyricsScope,
            handler = playerHandler,
            loadSong = songLoader,
        )
    } else {
        NotificationLyricsSongCache(
            scope = lyricsScope,
            handler = playerHandler,
            hydrator = checkNotNull(resolvedHydrator),
        )
    }
    private val lyricsOffsetStore = SongLyricsOffsetStore.get(appContext)

    private var started = false
    private var released = false
    private var syncing = false
    private var generation = 0L
    private var trackedSongId: String? = null

    private var activeSpec: LyricsLoadSpec? = null
    private var activeDocument: LyricsDocument? = null
    private var pendingSpec: LyricsLoadSpec? = null
    private var failedSpec: LyricsLoadSpec? = null
    private var loadFailureCount = 0
    private var retryAtRealtimeMs: Long? = null
    private var forceReload = false

    private var sessionDocument: LyricsDocument? = null
    private var sessionSourceDocument: LyricsDocument? = null
    private var sessionHideMetadata: Boolean = false
    private var sessionSongTitle: String? = null
    private var sessionSongArtist: String? = null
    private var lyricsSession: LyricsSession? = null
    private var lineStartTimesMs = IntArray(0)

    private var lastPublishedIndex: Int? = null
    private var lastExternalPublishedIndex: Int? = null
    private var lastPublishedRealtimeMs: Long? = null
    private var lastSignature: String? = null

    private var unregisterPreferenceListener: (() -> Unit)? = null
    private var invalidationJob: Job? = null
    private var offsetInvalidationJob: Job? = null
    private var offsetLoadJob: Job? = null
    private var offsetGeneration = 0L
    private var offsetSongKey: String? = null
    private var songLyricsOffsetMs = 0
    private var lyriconDocumentRevision = 0L

    private val wakeUp = Runnable {
        if (!released) reconcile()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (released || syncing) return
            val schedulingEvent = RECONCILE_EVENTS.any(events::contains)
            if (!schedulingEvent) return

            if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
                lastPublishedIndex = null
                lastSignature = null
            }
            reconcile()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (released || syncing) return
            if (
                reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                lyriconLyrics?.seekTo(
                    positionMs = newPosition.positionMs,
                    playbackState = player.playbackState,
                    isPlaying = player.isPlaying,
                    playbackSpeed = player.playbackParameters.speed,
                )
            }
        }
    }

    fun start() = onPlayerLooper {
        if (started || released) return@onPlayerLooper
        started = true
        player.addListener(listener)
        unregisterPreferenceListener = LyricsPreferences.registerNotificationLyricsChangeListener(appContext) { change ->
            playerHandler.post {
                if (released) return@post
                when (change) {
                    LyricsPreferences.NotificationLyricsChange.DISPLAY -> {
                        lastPublishedIndex = null
                        lastExternalPublishedIndex = null
                        lastSignature = null
                    }
                    LyricsPreferences.NotificationLyricsChange.SOURCE -> resetPendingLoad()
                    LyricsPreferences.NotificationLyricsChange.ENABLED,
                    LyricsPreferences.NotificationLyricsChange.DESKTOP_ENABLED,
                    LyricsPreferences.NotificationLyricsChange.STATUS_BAR_ENABLED,
                    -> {
                        lastPublishedIndex = null
                        lastExternalPublishedIndex = null
                        lastSignature = null
                    }
                    LyricsPreferences.NotificationLyricsChange.LYRICON_ENABLED -> {
                        lyriconLyrics?.setEnabled(LyricsPreferences.lyriconLyricsEnabled(appContext))
                        lastPublishedIndex = null
                        lastSignature = null
                    }
                }
                reconcile()
            }
        }
        invalidationJob = lyricsScope.launch {
            SharedLyricsMemoryCache.invalidations.collect { songIds ->
                if (trackedSongId in songIds) {
                    playerHandler.post {
                        if (!released && trackedSongId in songIds) {
                            resetPendingLoad()
                            reconcile()
                        }
                    }
                }
            }
        }
        offsetInvalidationJob = lyricsScope.launch {
            lyricsOffsetStore.changes.collect { change ->
                if (change.songId == trackedSongId) {
                    playerHandler.post {
                        if (!released && change.songId == trackedSongId) {
                            invalidateOffsetLoad()
                            reconcile()
                        }
                    }
                }
            }
        }
        reconcile()
    }

    fun release() = onPlayerLooper {
        if (released) return@onPlayerLooper
        released = true
        generation += 1
        playerHandler.removeCallbacks(wakeUp)
        if (started) player.removeListener(listener)
        unregisterPreferenceListener?.invoke()
        unregisterPreferenceListener = null
        invalidationJob?.cancel()
        invalidationJob = null
        offsetInvalidationJob?.cancel()
        offsetInvalidationJob = null
        offsetLoadJob?.cancel()
        offsetLoadJob = null
        lyricsScope.cancel()
        songCache.clear()
        desktopLyrics?.clear()
        notificationPresentation?.clear()
    }

    private fun reconcile() {
        if (released || !started || Looper.myLooper() != player.applicationLooper) {
            if (!released && started) playerHandler.post(wakeUp)
            return
        }
        playerHandler.removeCallbacks(wakeUp)
        val nowRealtimeMs = SystemClock.elapsedRealtime()
        val notificationEnabled = LyricsPreferences.notificationLyricsEnabled(appContext)
        val lyriconEnabled = LyricsPreferences.lyriconLyricsEnabled(appContext)
        lyriconLyrics?.setEnabled(lyriconEnabled)
        val externalLyricsMode = LyricsPreferences.externalLyricsMode(appContext)
        val desktopLyricsEnabled = externalLyricsMode == ExternalLyricsMode.DESKTOP
        val statusBarLyricsEnabled = externalLyricsMode == ExternalLyricsMode.STATUS_BAR
        val externalLyricsEnabled = desktopLyricsEnabled || statusBarLyricsEnabled
        desktopLyrics?.setStyle(LyricsPreferences.externalLyricsStyle(appContext))
        desktopLyrics?.setSurfaceEnabled(desktopLyricsEnabled, statusBarLyricsEnabled)
        desktopLyrics?.setPlaybackState(
            isPlaying = player.isPlaying,
            playbackSpeed = player.playbackParameters.speed,
        )
        val item = player.currentMediaItem
        val decoded = item?.let { mediaItem ->
            RemoteMediaItemCodec.decode(mediaItem) ?: SongMediaItemCodec.decode(mediaItem)
        }
        if (item == null || decoded == null) {
            notificationPresentation?.clear()
            desktopLyrics?.clear()
            lyriconLyrics?.clear()
            resetForSong(null)
            return
        }
        if (trackedSongId != decoded.id) resetForSong(decoded.id)
        ensureLyricsOffset(decoded)
        val effectiveLyricsOffsetMs = LyricsTiming.effectiveOffsetMs(
            LyricsPreferences.globalLyricsOffsetMs(appContext),
            songLyricsOffsetMs,
        )

        // Clean up metadata persisted by the previous replaceMediaItem implementation once.
        restoreLegacyNotificationOverlayIfNeeded(decoded, item)
        if (!notificationEnabled) {
            notificationPresentation?.clear()
        }
        val localLyricsEnabled = notificationEnabled || externalLyricsEnabled
        if (!localLyricsEnabled) {
            lastExternalPublishedIndex = null
            desktopLyrics?.clear()
        }
        if (!localLyricsEnabled && !lyriconEnabled) {
            return
        }

        val priority = LyricsPreferences.lyricsSlotPriority(appContext).toList()
        val spec = LyricsLoadSpec(
            songId = decoded.id,
            lyricsRevision = LyricsHydrationCoordinator.canonicalLocalCacheRevision(
                rawRevision = SongMediaItemCodec.lyricsRevision(item),
                priority = priority,
            ),
            lyricsDataVersion = LibraryScanSettings.lyricsParserVersion(appContext),
            priority = priority,
        )
        ensureLyrics(decoded, spec, nowRealtimeMs)

        val rawDocument = activeDocument.takeIf { activeSpec?.songId == decoded.id }
        val hideMetadata = LyricsPreferences.hideLyricsMetadataEnabled(appContext)
        val document = rawDocument?.let {
            effectiveDocumentFor(it, hideMetadata, decoded.title, decoded.artist)
        }
        if (lyriconEnabled) {
            val lyriconSpec = activeSpec.takeIf { document != null } ?: spec
            val lyriconSignature = listOf(
                decoded.id,
                decoded.title,
                decoded.artist,
                decoded.durationSec.toString(),
                lyriconSpec.lyricsRevision,
                lyriconSpec.lyricsDataVersion.toString(),
                effectiveLyricsOffsetMs.toString(),
                lyriconDocumentRevision.toString(),
                hideMetadata.toString(),
                if (document == null) "metadata" else "lyrics",
            ).joinToString(separator = "|")
            lyriconLyrics?.publishSong(
                song = decoded,
                document = document,
                effectiveOffsetMs = effectiveLyricsOffsetMs,
                signature = lyriconSignature,
                positionMs = player.currentPosition,
                playbackState = player.playbackState,
                isPlaying = player.isPlaying,
                playbackSpeed = player.playbackParameters.speed,
            )
        }

        var notificationWakeInMs: Long? = null
        var externalBoundaryWakeInMs: Long? = null
        if (document != null && localLyricsEnabled) {
            val session = sessionFor(document)
            val currentPositionMs = player.currentPosition.coerceAtLeast(0L)

            if (externalLyricsEnabled) {
                val externalPlan = ExternalLyricsBoundaryPlanner.plan(
                    lineStartTimesMs = lineStartTimesMs,
                    positionMs = currentPositionMs,
                    playbackSpeed = player.playbackParameters.speed,
                    isAdvancing = player.isPlaying,
                    effectiveOffsetMs = effectiveLyricsOffsetMs,
                )
                if (
                    externalPlan.activeIndex >= 0 &&
                    externalPlan.activeIndex != lastExternalPublishedIndex
                ) {
                    publishExternalLyrics(
                        session = session,
                        index = externalPlan.activeIndex,
                        desktopLyricsEnabled = desktopLyricsEnabled,
                        statusBarLyricsEnabled = statusBarLyricsEnabled,
                        effectiveLyricsOffsetMs = effectiveLyricsOffsetMs,
                    )
                }
                externalBoundaryWakeInMs = externalPlan.wakeInMs
            } else {
                lastExternalPublishedIndex = null
            }

            if (notificationEnabled) {
                val notificationPlan = NotificationLyricsBoundaryPlanner.plan(
                    lineStartTimesMs = lineStartTimesMs,
                    positionMs = currentPositionMs,
                    playbackSpeed = player.playbackParameters.speed,
                    isAdvancing = player.isPlaying,
                    publishedIndex = lastPublishedIndex,
                    nowRealtimeMs = nowRealtimeMs,
                    lastPublishedRealtimeMs = lastPublishedRealtimeMs,
                    effectiveOffsetMs = effectiveLyricsOffsetMs,
                )
                notificationPlan.publishIndex?.let { index ->
                    publishNotificationLyrics(
                        song = decoded,
                        item = item,
                        spec = activeSpec ?: spec,
                        session = session,
                        index = index,
                        nowRealtimeMs = nowRealtimeMs,
                        effectiveLyricsOffsetMs = effectiveLyricsOffsetMs,
                    )
                }
                notificationWakeInMs = notificationPlan.wakeInMs
            }
        } else {
            if (notificationEnabled) notificationPresentation?.clear()
            lastExternalPublishedIndex = null
            desktopLyrics?.clear()
        }

        val retryWakeInMs = retryAtRealtimeMs
            ?.takeIf { it != Long.MAX_VALUE }
            ?.let { (it - nowRealtimeMs).coerceAtLeast(1L) }
        val watchdogWakeInMs = WATCHDOG_MS.takeIf {
            (localLyricsEnabled && player.isPlaying) || pendingSpec != null || retryWakeInMs != null
        }
        desktopLyrics?.updatePosition(
            LyricsTiming.effectivePositionMs(
                player.currentPosition.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                effectiveLyricsOffsetMs,
            ),
        )
        val externalLyricsWakeInMs = WORD_SYNC_TICK_MS.takeIf {
            player.isPlaying &&
                externalLyricsEnabled &&
                document != null &&
                desktopLyrics?.needsPositionUpdates() == true
        }
        scheduleEarliest(
            notificationWakeInMs,
            externalBoundaryWakeInMs,
            retryWakeInMs,
            watchdogWakeInMs,
            externalLyricsWakeInMs,
            desktopLyrics?.interludeWakeInMs(),
        )
    }

    private fun ensureLyrics(decoded: Song, spec: LyricsLoadSpec, nowRealtimeMs: Long) {
        // activeSpec is only set once a load resolves to Ready (acceptDocument) or Absent
        // (acceptAbsent), and cleared on resetForSong or a failed reload. Treat settled specs as
        // complete unless forceReload or failedSpec backoff requires a retry.
        if (!forceReload && activeSpec == spec && failedSpec != spec) return
        if (pendingSpec == spec) return
        if (failedSpec == spec) {
            val retryAt = retryAtRealtimeMs ?: Long.MAX_VALUE
            if (nowRealtimeMs < retryAt) return
        } else {
            failedSpec = null
            loadFailureCount = 0
            retryAtRealtimeMs = null
        }

        pendingSpec = spec
        forceReload = false
        retryAtRealtimeMs = null
        val requestGeneration = ++generation
        when (val state = songCache.request(decoded, spec) { result ->
            if (released || requestGeneration != generation || pendingSpec != spec) return@request
            pendingSpec = null
            when (result) {
                is NotificationLyricsLoadState.Ready -> acceptDocument(spec, result.song.lyricsDocument)
                NotificationLyricsLoadState.Absent -> acceptAbsent(spec)
                is NotificationLyricsLoadState.Failed -> recordLoadFailure(spec)
                NotificationLyricsLoadState.Loading -> Unit
            }
            reconcile()
        }) {
            is NotificationLyricsLoadState.Ready -> {
                pendingSpec = null
                acceptDocument(spec, state.song.lyricsDocument)
            }
            NotificationLyricsLoadState.Absent -> {
                pendingSpec = null
                acceptAbsent(spec)
            }
            is NotificationLyricsLoadState.Failed -> {
                pendingSpec = null
                recordLoadFailure(spec)
            }
            NotificationLyricsLoadState.Loading -> Unit
        }
    }

    private fun acceptDocument(spec: LyricsLoadSpec, document: LyricsDocument) {
        if (trackedSongId != spec.songId) return
        activeSpec = spec
        activeDocument = document
        lyriconDocumentRevision += 1
        failedSpec = null
        loadFailureCount = 0
        retryAtRealtimeMs = null
        lastPublishedIndex = null
        lastExternalPublishedIndex = null
        lastSignature = null
    }

    private fun acceptAbsent(spec: LyricsLoadSpec) {
        if (trackedSongId != spec.songId) return
        activeSpec = spec
        activeDocument = null
        lyriconDocumentRevision += 1
        sessionDocument = null
        sessionSourceDocument = null
        sessionSongTitle = null
        sessionSongArtist = null
        lyricsSession = null
        lineStartTimesMs = IntArray(0)
        failedSpec = null
        loadFailureCount = 0
        retryAtRealtimeMs = null
        lastPublishedIndex = null
        lastExternalPublishedIndex = null
        lastSignature = null
    }

    private fun recordLoadFailure(spec: LyricsLoadSpec) {
        if (activeSpec == spec) {
            activeSpec = null
        }
        failedSpec = spec
        loadFailureCount += 1
        val delayMs = when (loadFailureCount) {
            1 -> FIRST_RETRY_MS
            2 -> SECOND_RETRY_MS
            else -> Long.MAX_VALUE
        }
        retryAtRealtimeMs = if (delayMs == Long.MAX_VALUE) {
            Long.MAX_VALUE
        } else {
            SystemClock.elapsedRealtime() + delayMs
        }
    }

    private fun publishExternalLyrics(
        session: LyricsSession,
        index: Int,
        desktopLyricsEnabled: Boolean,
        statusBarLyricsEnabled: Boolean,
        effectiveLyricsOffsetMs: Int,
    ) {
        val display = NotificationLyrics.displayOptions(appContext)
        val externalDisplay = when {
            desktopLyricsEnabled -> display.copy(
                bilingualMode = LyricsPreferences.desktopLyricsBilingualDisplayMode(appContext),
                wordByWordEnabled = LyricsPreferences.desktopLyricsWordByWordEnabled(appContext),
                readingEnabled = LyricsPreferences.lyricReadingEnabled(appContext),
            )
            statusBarLyricsEnabled -> display.copy(
                splitEnabled = LyricsPreferences.statusBarLyricsSplitEnabled(appContext),
                bilingualMode = LyricsPreferences.statusBarLyricsBilingualDisplayMode(appContext),
                wordByWordEnabled = LyricsPreferences.statusBarLyricsWordByWordEnabled(appContext),
                hideTranslationWhenWordByWordEnabled = true,
                readingEnabled = LyricsPreferences.lyricReadingEnabled(appContext),
            )
            else -> display
        }
        val externalLine = externalLyricsLine(session.document, session.lyrics, index, externalDisplay)
        if (externalLine != null) {
            desktopLyrics?.publish(
                line = externalLine,
                positionMs = LyricsTiming.effectivePositionMs(
                    player.currentPosition.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    effectiveLyricsOffsetMs,
                ),
                desktopEnabled = desktopLyricsEnabled,
                statusBarEnabled = statusBarLyricsEnabled,
            )
        } else {
            desktopLyrics?.clear()
        }
        lastExternalPublishedIndex = index
    }

    private fun publishNotificationLyrics(
        song: Song,
        item: MediaItem,
        spec: LyricsLoadSpec,
        session: LyricsSession,
        index: Int,
        nowRealtimeMs: Long,
        effectiveLyricsOffsetMs: Int,
    ) {
        val display = NotificationLyrics.displayOptions(appContext)
        val displayLine = LyricsDisplayProjection.lyricLineText(session, index, display)
        if (displayLine == null) {
            // Preserve phase-one behavior: a blank line keeps the previous notification lyric.
            lastPublishedIndex = index
            return
        }
        val inputRevision = listOf(
            SongMediaItemCodec.metadataRevision(item).orEmpty(),
            spec.lyricsRevision,
            spec.lyricsDataVersion.toString(),
            display.splitEnabled.toString(),
            display.bilingualMode.name,
            display.wordByWordEnabled.toString(),
            LyricsPreferences.hideLyricsMetadataEnabled(appContext).toString(),
            effectiveLyricsOffsetMs.toString(),
        ).joinToString("|")
        val signature = NotificationLyrics.signature(song.id, index, "$inputRevision|$displayLine")
        if (signature == lastSignature) {
            lastPublishedIndex = index
            return
        }
        notificationPresentation?.publishLyric(song, displayLine)
        lastPublishedIndex = index
        lastPublishedRealtimeMs = nowRealtimeMs
        lastSignature = signature
    }

    private fun restoreLegacyNotificationOverlayIfNeeded(song: Song, item: MediaItem) {
        if (NotificationLyrics.overlayToken(item.mediaMetadata) == null) return
        val metadata = NotificationLyrics.defaultPlaybackMetadata(song, item.mediaMetadata)
        if (!metadataMatches(item.mediaMetadata, metadata)) replaceCurrentItem(item, metadata)
    }

    private fun replaceCurrentItem(item: MediaItem, metadata: MediaMetadata) {
        if (player.currentMediaItem?.mediaId != item.mediaId) return
        val itemIndex = player.currentMediaItemIndex
        if (itemIndex < 0) return
        syncing = true
        try {
            player.replaceMediaItem(itemIndex, item.buildUpon().setMediaMetadata(metadata).build())
        } finally {
            syncing = false
        }
    }

    private fun effectiveDocumentFor(
        raw: LyricsDocument,
        hideMetadata: Boolean,
        songTitle: String,
        songArtist: String,
    ): LyricsDocument {
        val cached = sessionDocument
        if (
            cached != null &&
            sessionSourceDocument === raw &&
            sessionHideMetadata == hideMetadata &&
            sessionSongTitle == songTitle &&
            sessionSongArtist == songArtist
        ) {
            return cached
        }
        val filtered = raw.forDisplay(
            hideMetadata = hideMetadata,
            songTitle = songTitle,
            songArtist = songArtist,
        )
        sessionSourceDocument = raw
        sessionHideMetadata = hideMetadata
        sessionSongTitle = songTitle
        sessionSongArtist = songArtist
        sessionDocument = filtered
        lyricsSession = LyricsSession(filtered)
        lineStartTimesMs = filtered.lines.map { it.startMs }.toIntArray()
        return filtered
    }

    private fun sessionFor(document: LyricsDocument): LyricsSession {
        if (sessionDocument !== document || lyricsSession == null) {
            sessionDocument = document
            lyricsSession = LyricsSession(document)
            lineStartTimesMs = document.lines.map { it.startMs }.toIntArray()
        }
        return checkNotNull(lyricsSession)
    }

    private fun externalLyricsLine(
        document: LyricsDocument,
        lyrics: List<LyricLine>,
        index: Int,
        display: LyricsDisplayOptions,
    ): ExternalLyricsLine? = buildExternalLyricsLine(document, lyrics, index, display)

    private fun resetPendingLoad() {
        generation += 1
        songCache.clear()
        pendingSpec = null
        failedSpec = null
        loadFailureCount = 0
        retryAtRealtimeMs = null
        forceReload = true
    }

    private fun ensureLyricsOffset(song: Song) {
        val key = "${song.id}|${song.mediaUri}"
        if (offsetSongKey == key) return
        offsetSongKey = key
        songLyricsOffsetMs = 0
        lastPublishedIndex = null
        lastExternalPublishedIndex = null
        lastSignature = null
        offsetLoadJob?.cancel()
        val requestGeneration = ++offsetGeneration
        offsetLoadJob = lyricsScope.launch {
            val loadedOffset = lyricsOffsetStore.offsetFor(song)
            playerHandler.post {
                val currentSong = player.currentMediaItem?.let(SongMediaItemCodec::decode)
                if (
                    released ||
                    requestGeneration != offsetGeneration ||
                    offsetSongKey != key ||
                    currentSong?.id != song.id ||
                    currentSong?.mediaUri != song.mediaUri
                ) {
                    return@post
                }
                songLyricsOffsetMs = loadedOffset
                lastPublishedIndex = null
                lastExternalPublishedIndex = null
                lastSignature = null
                reconcile()
            }
        }
    }

    private fun invalidateOffsetLoad() {
        offsetGeneration += 1
        offsetLoadJob?.cancel()
        offsetLoadJob = null
        offsetSongKey = null
        songLyricsOffsetMs = 0
        lastPublishedIndex = null
        lastExternalPublishedIndex = null
        lastSignature = null
    }

    private fun resetForSong(songId: String?) {
        generation += 1
        songCache.clear()
        invalidateOffsetLoad()
        trackedSongId = songId
        activeSpec = null
        activeDocument = null
        lyriconDocumentRevision += 1
        pendingSpec = null
        failedSpec = null
        loadFailureCount = 0
        retryAtRealtimeMs = null
        forceReload = false
        sessionDocument = null
        sessionSourceDocument = null
        sessionSongTitle = null
        sessionSongArtist = null
        lyricsSession = null
        lineStartTimesMs = IntArray(0)
        lastPublishedIndex = null
        lastExternalPublishedIndex = null
        lastPublishedRealtimeMs = null
        lastSignature = null
        desktopLyrics?.clear()
        notificationPresentation?.clear()
    }

    private fun metadataMatches(current: MediaMetadata, target: MediaMetadata): Boolean =
        current.title?.toString() == target.title?.toString() &&
            current.displayTitle?.toString() == target.displayTitle?.toString() &&
            current.artist?.toString() == target.artist?.toString() &&
            SongMediaItemCodec.metadataRevisionFromMetadata(current) ==
            SongMediaItemCodec.metadataRevisionFromMetadata(target) &&
            NotificationLyrics.overlayToken(current) == NotificationLyrics.overlayToken(target)

    private fun scheduleEarliest(vararg delaysMs: Long?) {
        val delayMs = delaysMs.filterNotNull().minOrNull() ?: return
        playerHandler.postDelayed(wakeUp, delayMs.coerceAtLeast(1L))
    }

    private inline fun onPlayerLooper(crossinline block: () -> Unit) {
        if (Looper.myLooper() == player.applicationLooper) block() else playerHandler.post { block() }
    }

    private companion object {
        const val FIRST_RETRY_MS = 5_000L
        const val SECOND_RETRY_MS = 30_000L
        const val WATCHDOG_MS = 30_000L
        const val WORD_SYNC_TICK_MS = 100L

        val RECONCILE_EVENTS = intArrayOf(
            Player.EVENT_MEDIA_ITEM_TRANSITION,
            Player.EVENT_POSITION_DISCONTINUITY,
            Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
            Player.EVENT_IS_PLAYING_CHANGED,
            Player.EVENT_PLAY_WHEN_READY_CHANGED,
            Player.EVENT_PLAYBACK_STATE_CHANGED,
            Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
            Player.EVENT_PLAYER_ERROR,
            Player.EVENT_MEDIA_METADATA_CHANGED,
            Player.EVENT_REPEAT_MODE_CHANGED,
        )
    }
}

/** Mirror LyricsTimelineEngine's no-active-line rule once per candidate, never per frame. */
private fun LyricsDocument.externalInterludeAfter(index: Int): ExternalLyricsInterlude? {
    val line = lines[index]
    val start = line.endMs ?: return null
    val end = lines.getOrNull(index + 1)?.startMs ?: return null
    if (start < line.startMs || !LyricsTiming.isInterludeGap(start, end)) return null
    var visibleFrom = start
    for (earlier in 0 until index) {
        val earlierEnd = lines[earlier].endMs ?: return null
        visibleFrom = maxOf(visibleFrom, earlierEnd)
        if (visibleFrom >= end) return null
    }
    return ExternalLyricsInterlude(start, end, visibleFrom)
}

internal fun buildExternalLyricsLine(
    document: LyricsDocument,
    lyrics: List<LyricLine>,
    index: Int,
    display: LyricsDisplayOptions,
): ExternalLyricsLine? {
        val node = document.lines.getOrNull(index) ?: return null
        val legacyLine = lyrics.getOrNull(index)
        val rawText = legacyLine?.text?.trim().orEmpty()
        if (rawText.isBlank()) return null

        val readingPart = node.parts
            .filter { it.role == LyricTextRole.READING }
            .joinToString(" ") { it.text.trim() }
            .trim()
        val originalPart = node.parts
            .filter { it.role == LyricTextRole.ORIGINAL || it.role == LyricTextRole.EXTRA }
            .joinToString(" ") { it.text.trim() }
            .trim()
        val translationPart = node.parts
            .filter { it.role == LyricTextRole.TRANSLATION }
            .joinToString(" ") { it.text.trim() }
            .trim()
        val sourceRuby = lyricRubyAlignment(node.parts, node.tokens)
            .takeIf {
                node.parts.singleOrNull { part -> part.role == LyricTextRole.ORIGINAL || part.role == LyricTextRole.EXTRA }
                    ?.text == originalPart && originalPart.length <= 4096 &&
                    !originalPart.contains('\n') && !originalPart.contains('\r')
            }
            .orEmpty()
        fun ExternalLyricsLine.withSourceRuby(): ExternalLyricsLine {
            if (sourceRuby.isEmpty() || originalPart.isEmpty() || display.bilingualMode == LyricsBilingualDisplayMode.ORIGINAL) return this
            return copy(rows = rows.map { row ->
                if (row.role == LyricTextRole.ORIGINAL && row.text.text.length <= 4096 &&
                    !row.text.text.contains('\n') && !row.text.text.contains('\r') &&
                    row.text.text.startsWith(originalPart)
                ) row.copy(text = row.text.copy(ruby = sourceRuby)) else row
            })
        }
        val hasSemanticTranslation = translationPart.isNotBlank()
        val baseOriginalCore = originalPart.ifBlank { rawText }.trim()
        val baseTranslation = translationPart
        val originalCues = externalLyricsWordCues(
            tokens = node.tokens.filter {
                it.partRole == LyricTextRole.ORIGINAL || it.partRole == LyricTextRole.EXTRA
            },
            enabled = display.wordByWordEnabled,
        )
        val readingCues = externalLyricsWordCues(
            tokens = node.tokens.filter { it.partRole == LyricTextRole.READING },
            enabled = display.wordByWordEnabled,
        )
        val translationCues = externalLyricsWordCues(
            tokens = node.tokens.filter { it.partRole == LyricTextRole.TRANSLATION },
            enabled = display.wordByWordEnabled,
        )

        val bilingualMode = if (
            display.wordByWordEnabled && display.hideTranslationWhenWordByWordEnabled
        ) {
            LyricsBilingualDisplayMode.ORIGINAL
        } else {
            // Explicit status-bar/desktop mode is independent of its own split toggle.
            display.bilingualMode
        }
        if (!hasSemanticTranslation) {
            // Legacy separators make visual rows, never semantic translation.
            val plainRows = LyricDisplayRows.rowsForDocumentLine(
                document = document,
                index = index,
                text = rawText,
                enabled = display.splitEnabled,
                mode = bilingualMode,
                readingEnabled = display.readingEnabled,
            )
            val displayTexts = if (display.splitEnabled) {
                // READING is already projected independently; only source-original
                // rows belong on the ORIGINAL external lyric surface.
                plainRows.filter { it.role == LyricTextRole.ORIGINAL || it.role == LyricTextRole.EXTRA }
                    .map { it.text }
            } else {
                listOf(rawText.replace(Regex("\\s+"), " ").trim())
            }
            return ExternalLyricsLine(
                lineIndex = index,
                startMs = node.startMs,
                endMs = node.endMs,
                nextLineTimeMs = document.lines.getOrNull(index + 1)?.startMs,
                interlude = document.externalInterludeAfter(index),
                rows = buildList {
                    if (display.readingEnabled && display.bilingualMode != LyricsBilingualDisplayMode.ORIGINAL && readingPart.isNotBlank() &&
                        bilingualMode != LyricsBilingualDisplayMode.TRANSLATION
                    ) {
                        add(ExternalLyricsRow(LyricTextRole.READING, ExternalLyricsText(readingPart, readingCues)))
                    }
                    displayTexts.filter { it.isNotBlank() }.forEach { text ->
                        add(ExternalLyricsRow(
                            LyricTextRole.ORIGINAL,
                            ExternalLyricsText(
                                text,
                                // Without token source ranges, never misassign a full cue
                                // track to one independently rendered display slice.
                                if (displayTexts.size == 1) originalCues else emptyList(),
                            ),
                        ))
                    }
                },
            ).withSourceRuby()
        }
        // For true semantic TRANSLATION, external surfaces use the same
        // role selection as Compose regardless of the line SPLIT toggle.
        val rows = buildList {
            if (bilingualMode != LyricsBilingualDisplayMode.TRANSLATION) {
                if (display.readingEnabled && display.bilingualMode != LyricsBilingualDisplayMode.ORIGINAL && readingPart.isNotBlank()) {
                    add(ExternalLyricsRow(LyricTextRole.READING, ExternalLyricsText(readingPart, readingCues)))
                }
                baseOriginalCore.takeIf { it.isNotBlank() }?.let {
                    add(ExternalLyricsRow(LyricTextRole.ORIGINAL, ExternalLyricsText(it, originalCues)))
                }
            }
            when (bilingualMode) {
                LyricsBilingualDisplayMode.ORIGINAL -> Unit
                LyricsBilingualDisplayMode.TRANSLATION -> {
                    val text = baseTranslation.ifBlank { baseOriginalCore }
                    text.takeIf { it.isNotBlank() }?.let {
                        val role = if (baseTranslation.isNotBlank()) {
                            LyricTextRole.TRANSLATION
                        } else {
                            LyricTextRole.ORIGINAL
                        }
                        add(
                            ExternalLyricsRow(
                                role,
                                ExternalLyricsText(it, translationCues.ifEmpty { originalCues }),
                            ),
                        )
                    }
                }
                LyricsBilingualDisplayMode.ALL -> baseTranslation.takeIf { it.isNotBlank() }?.let {
                    add(ExternalLyricsRow(LyricTextRole.TRANSLATION, ExternalLyricsText(it, translationCues)))
                }
            }
        }
        if (rows.isEmpty()) return null
        return ExternalLyricsLine(
            lineIndex = index,
            startMs = node.startMs,
            endMs = node.endMs,
            rows = rows,
            nextLineTimeMs = document.lines.getOrNull(index + 1)?.startMs,
            interlude = document.externalInterludeAfter(index),
        ).withSourceRuby()
    }

private fun externalLyricsWordCues(
    tokens: List<LyricToken>,
    enabled: Boolean,
): List<com.mica.music.data.LyricCue> {
    if (!enabled || !LyricsSync.isWordTimedTokens(tokens)) return emptyList()
    return tokens
        .filter { it.text.isNotBlank() }
        .map { token -> com.mica.music.data.LyricCue(token.startMs, token.text, token.endMs) }
}
