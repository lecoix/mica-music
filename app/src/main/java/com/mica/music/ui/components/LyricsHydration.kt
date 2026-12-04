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
import com.mica.music.data.LyricsSlot
import com.mica.music.data.MusicLibrary
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import com.mica.music.data.SongSource
import com.mica.music.data.preferences.LyricsPreferences
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.coroutineScope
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

@Composable
internal fun rememberSongWithLyrics(
    library: MusicLibrary,
    song: Song,
    nextSong: Song? = null,
    priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
): Song {
    val lyricsDataVersion = library.lyricsDataVersion
    val context = LocalContext.current.applicationContext
    val app = context as? MicaApp
    val latestSong by rememberUpdatedState(song)
    val latestNextSong by rememberUpdatedState(nextSong)
    var hydratedLyrics by remember(song.id, song.source, song.lyricsCacheRevision, lyricsDataVersion, priority) {
        mutableStateOf<HydratedLyricsPayload?>(null)
    }
    LaunchedEffect(
        song.id,
        song.source,
        song.lyricsCacheRevision,
        lyricsDataVersion,
        priority,
    ) {
        suspend fun hydrate(target: Song): HydratedLyricsPayload {
            val hydrated = when {
                target.source == SongSource.REMOTE && app != null ->
                    app.remoteLyricsRepository.songWithLyrics(target, isPrefetch = false)
                target.source == SongSource.REMOTE -> target
                else -> library.songWithLyrics(target, priority, isPrefetch = false)
            }
            if (target.id == song.id) {
                logLyricsRenderInput(context, hydrated)
            }
            return HydratedLyricsPayload(
                document = hydrated.lyricsDocument,
                loaded = hydrated.lyricsLoaded,
            )
        }

        coroutineScope {
            launch {
                SharedLyricsMemoryCache.invalidations.collect { songIds ->
                    if (song.id in songIds) hydratedLyrics = hydrate(latestSong)
                }
            }
            hydratedLyrics = hydrate(latestSong)
        }
    }
    LaunchedEffect(
        nextSong?.id,
        nextSong?.source,
        nextSong?.lyricsCacheRevision,
        lyricsDataVersion,
        priority,
    ) {
        val upcoming = latestNextSong ?: return@LaunchedEffect
        when {
            upcoming.source == SongSource.REMOTE && app != null ->
                app.remoteLyricsRepository.songWithLyrics(upcoming, isPrefetch = true)
            upcoming.source != SongSource.REMOTE -> library.prefetchLyrics(upcoming, priority)
        }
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
