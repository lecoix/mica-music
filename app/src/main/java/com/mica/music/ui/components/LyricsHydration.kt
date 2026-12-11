package com.mica.music.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mica.music.MicaApp
import com.mica.music.data.DEFAULT_LYRICS_SLOT_PRIORITY
import com.mica.music.data.LyricDisplayRows
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsHydrationCoordinator
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsSlot
import com.mica.music.data.MusicLibrary
import com.mica.music.data.Song
import com.mica.music.data.preferences.LyricsPreferences
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal data class HydratedLyricsPayload(
    val document: LyricsDocument,
    val loaded: Boolean,
)

/**
 * Overlays only the hydrated lyrics payload onto [latestSong] so async metadata enrichment
 * (e.g., SMB playback metadata backfill or tag-editor refreshes that keep the same song ID
 * and lyrics revision) is never overwritten by a stale Song snapshot captured before hydration.
 */
internal fun applyHydratedLyrics(
    latestSong: Song,
    hydrated: HydratedLyricsPayload?,
): Song = if (hydrated == null) {
    latestSong
} else {
    latestSong.copy(
        lyricsDocument = hydrated.document,
        lyricsLoaded = hydrated.loaded,
    )
}

internal val TRANSIENT_LYRICS_UI_RETRY_DELAYS_MS = longArrayOf(1_500L, 5_000L, 15_000L)

@Composable
internal fun rememberSongWithLyrics(
    library: MusicLibrary,
    song: Song,
    nextSong: Song? = null,
    priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
    hydratorOverride: LyricsHydrationCoordinator? = null,
    retryDelaysMs: LongArray = TRANSIENT_LYRICS_UI_RETRY_DELAYS_MS,
): Song {
    val lyricsDataVersion = library.lyricsDataVersion
    val context = LocalContext.current.applicationContext
    val app = context as? MicaApp
    val hydrator = hydratorOverride ?: remember(library, app) {
        app?.lyricsHydrationCoordinatorFor(library) ?: library.localLyricsHydrationCoordinator
    }
    val latestSong by rememberUpdatedState(song)
    val latestNextSong by rememberUpdatedState(nextSong)
    var hydratedLyrics by remember(song.id, song.source, song.lyricsCacheRevision, lyricsDataVersion, priority) {
        mutableStateOf<HydratedLyricsPayload?>(null)
    }
    LaunchedEffect(
        hydrator,
        song.id,
        song.source,
        song.lyricsCacheRevision,
        lyricsDataVersion,
        priority,
    ) {
        suspend fun hydrateWithRetry(): HydratedLyricsPayload {
            var attempt = 0
            while (true) {
                val target = latestSong
                when (val outcome = hydrator.hydrate(target, priority, isPrefetch = false)) {
                    is LyricsHydrationResult.Settled -> {
                        val hydratedSong = target.copy(
                            lyricsDocument = outcome.document,
                            lyricsLoaded = true,
                        )
                        if (target.id == song.id) {
                            logLyricsRenderInput(context, hydratedSong)
                        }
                        return HydratedLyricsPayload(
                            document = outcome.document,
                            loaded = true,
                        )
                    }
                    is LyricsHydrationResult.TransientUnavailable -> {
                        if (attempt >= retryDelaysMs.size) {
                            return HydratedLyricsPayload(
                                document = LyricsDocument(),
                                loaded = false,
                            )
                        }
                        hydratedLyrics = HydratedLyricsPayload(
                            document = LyricsDocument(),
                            loaded = false,
                        )
                        delay(retryDelaysMs[attempt])
                        attempt += 1
                    }
                }
            }
        }

        coroutineScope {
            launch {
                hydrator.invalidations.collect { songIds ->
                    if (song.id in songIds) hydratedLyrics = hydrateWithRetry()
                }
            }
            hydratedLyrics = hydrateWithRetry()
        }
    }
    LaunchedEffect(
        hydrator,
        nextSong?.id,
        nextSong?.source,
        nextSong?.lyricsCacheRevision,
        lyricsDataVersion,
        priority,
    ) {
        val upcoming = latestNextSong ?: return@LaunchedEffect
        hydrator.hydrate(upcoming, priority, isPrefetch = true)
    }
    return applyHydratedLyrics(song, hydratedLyrics)
}

private fun logLyricsRenderInput(context: Context, song: Song) {
    val document = song.lyricsDocument
    val splitEnabled = LyricsPreferences.lyricSplitEnabled(context)
    val readingEnabled = LyricsPreferences.lyricReadingEnabled(context)
    val bilingualMode = LyricsPreferences.lyricsBilingualDisplayMode(context)
    DiagnosticLog.event(
        "LyricsRenderInput",
        "song=${song.id.takeLast(12)} source=${song.source.name} loaded=${song.lyricsLoaded} " +
            "format=${document.format.name} origin=${document.origin.name} lines=${document.lines.size} " +
            "rawShapes=${document.rawRoleShapeSummary()} " +
            "displayShapes=${document.displayRoleShapeSummary(bilingualMode, readingEnabled, splitEnabled)} " +
            "split=$splitEnabled mode=${bilingualMode.name} reading=$readingEnabled " +
            "fontSp=${LyricsPreferences.lyricsPageFontSizeSp(context)} " +
            "translationFontSp=${LyricsPreferences.lyricsPageTranslationFontSizeSp(context)}",
    )
}

private fun LyricsDocument.rawRoleShapeSummary(): String =
    roleShapeSummary { line ->
        line.parts.joinToString("+") { it.role.name }.ifBlank { "EMPTY" }
    }

private fun LyricsDocument.displayRoleShapeSummary(
    mode: com.mica.music.data.LyricsBilingualDisplayMode,
    readingEnabled: Boolean,
    splitEnabled: Boolean,
): String = roleShapeSummary { line ->
    LyricDisplayRows.rowsFromParts(
        parts = line.parts,
        mode = mode,
        readingEnabled = readingEnabled,
        splitEnabled = splitEnabled,
        authoritativeOriginalOnly = LyricDisplayRows.hasAuthoritativeOriginalRole(format) ||
            com.mica.music.data.LyricsSync.isWordTimedTokens(line.tokens),
    )?.joinToString("+") { it.role.name }
        ?.ifBlank { "EMPTY" }
        ?: "FALLBACK"
}

private inline fun LyricsDocument.roleShapeSummary(
    crossinline shape: (com.mica.music.data.LyricLineNode) -> String,
): String {
    val counts = lines.groupingBy { line -> shape(line) }.eachCount()
    return counts.entries
        .sortedByDescending { it.value }
        .take(6)
        .joinToString(",") { "${it.key}:${it.value}" }
        .ifBlank { "none" }
}
