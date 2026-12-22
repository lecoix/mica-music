package com.mica.music.media

import com.mica.music.data.ExternalLyricsStyle
import com.mica.music.data.LyricCue
import com.mica.music.data.LyricRuby
import com.mica.music.data.validLyricRuby
import com.mica.music.data.DEFAULT_LYRICS_PAGE_FONT_SIZE_SP
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricTextRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ceil

/** The only lyric payload retained by either external surface: the currently displayed line. */
data class ExternalLyricsText(
    val text: String,
    val cues: List<LyricCue> = emptyList(),
    val ruby: List<LyricRuby> = emptyList(),
)

data class ExternalLyricsRow(
    val role: LyricTextRole,
    val text: ExternalLyricsText,
)

data class ExternalLyricsInterlude(val startMs: Int, val endMs: Int, val visibleFromMs: Int)

data class ExternalLyricsLine(
    val lineIndex: Int,
    val startMs: Int,
    /** Source-provided line end; keep inferred next-line timing separate. */
    val endMs: Int?,
    val rows: List<ExternalLyricsRow> = emptyList(),
    val nextLineTimeMs: Int? = null,
    val interlude: ExternalLyricsInterlude? = null,
) {
    constructor(
        lineIndex: Int,
        startMs: Int,
        endMs: Int?,
        original: ExternalLyricsText? = null,
        translation: ExternalLyricsText? = null,
    ) : this(
        lineIndex = lineIndex,
        startMs = startMs,
        endMs = endMs,
        rows = buildList {
            original?.let { add(ExternalLyricsRow(LyricTextRole.ORIGINAL, it)) }
            translation?.let { add(ExternalLyricsRow(LyricTextRole.TRANSLATION, it)) }
        },
    )

    internal val hasTimedCues: Boolean
        get() = rows.any { it.text.cues.isNotEmpty() }

    val reading: ExternalLyricsText?
        get() = rows.firstOrNull { it.role == LyricTextRole.READING }?.text

    val original: ExternalLyricsText?
        get() = rows.firstOrNull {
            it.role == LyricTextRole.ORIGINAL || it.role == LyricTextRole.EXTRA
        }?.text

    val translation: ExternalLyricsText?
        get() = rows.firstOrNull { it.role == LyricTextRole.TRANSLATION }?.text
}

/** Applies the selected external bilingual mode at the final rendering boundary. */
internal fun ExternalLyricsLine.forExternalDisplay(
    mode: LyricsBilingualDisplayMode,
    readingEnabled: Boolean = true,
): ExternalLyricsLine {
    val visibleLine = if (readingEnabled && mode != LyricsBilingualDisplayMode.ORIGINAL) {
        this
    } else {
        copy(rows = rows.filter { it.role != LyricTextRole.READING }.map {
            if (it.text.ruby.isEmpty()) it else it.copy(text = it.text.copy(ruby = emptyList()))
        })
    }
    val selected = when (mode) {
        LyricsBilingualDisplayMode.ALL -> visibleLine
        LyricsBilingualDisplayMode.ORIGINAL -> if (visibleLine.original != null) {
            visibleLine.copy(rows = visibleLine.rows.filter { it.role != LyricTextRole.TRANSLATION })
        } else {
            visibleLine
        }
        LyricsBilingualDisplayMode.TRANSLATION -> if (visibleLine.translation != null) {
            visibleLine.copy(rows = visibleLine.rows.filter { it.role == LyricTextRole.TRANSLATION })
        } else {
            visibleLine
        }
    }
    val original = selected.original ?: return selected
    if (original.ruby.isEmpty()) return selected
    val reading = selected.reading?.text
    val readingMatches = reading == null || reading.filterNot(Char::isWhitespace) ==
        original.ruby.joinToString("") { it.reading }.filterNot(Char::isWhitespace)
    return if (readingMatches && validLyricRuby(original.text, original.ruby)) {
        selected.copy(rows = selected.rows.filter { it.role != LyricTextRole.READING })
    } else {
        selected.copy(rows = selected.rows.map { it.copy(text = it.text.copy(ruby = emptyList())) })
    }
}

data class ExternalLyricsSurfaceState(
    val line: ExternalLyricsLine? = null,
    val positionMs: Int = 0,
    val isPlaying: Boolean = false,
    val playbackSpeed: Float = 1f,
    val enabled: Boolean = false,
) {
    val visible: Boolean
        get() = enabled && isPlaying && line != null

    val activeInterlude: ExternalLyricsInterlude?
        get() = line?.interlude?.takeIf { visible && positionMs in it.visibleFromMs until it.endMs }
}

/**
 * Process-lifetime projection for the desktop and status-bar lyric surfaces.
 *
 * The media-service coordinator owns lyric interpretation. Both windows observe this bounded
 * snapshot and never parse the library. Cue-timed rendering may extrapolate between these
 * low-frequency playback anchors on the display frame clock.
 */
data class DesktopLyricsOverlayState(
    val desktop: ExternalLyricsSurfaceState = ExternalLyricsSurfaceState(),
    val statusBar: ExternalLyricsSurfaceState = ExternalLyricsSurfaceState(),
    val style: ExternalLyricsStyle = ExternalLyricsStyle(
        desktopOriginalFontSizeSp = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
        desktopTranslationFontSizeSp = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
        statusBarOriginalFontSizeSp = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
        statusBarTranslationFontSizeSp = DEFAULT_LYRICS_PAGE_FONT_SIZE_SP,
    ),
    val appInForeground: Boolean = false,
) {
    /** Compatibility projections retained for existing callers and phase-one tests. */
    val text: String?
        get() = desktop.line?.original?.text ?: desktop.line?.translation?.text
    val lineIndex: Int?
        get() = desktop.line?.lineIndex
    val isPlaying: Boolean
        get() = desktop.isPlaying
    val visible: Boolean
        get() = desktop.visible
}

class DesktopLyricsOverlayStateStore {
    private val _state = MutableStateFlow(DesktopLyricsOverlayState())
    val state: StateFlow<DesktopLyricsOverlayState> = _state.asStateFlow()

    /** Compatibility entry point for the original single-line desktop projection. */
    fun publish(text: String, lineIndex: Int) {
        publish(
            line = ExternalLyricsLine(
                lineIndex = lineIndex,
                startMs = 0,
                endMs = null,
                original = ExternalLyricsText(text),
            ),
            positionMs = 0,
            desktopEnabled = true,
            statusBarEnabled = false,
        )
    }

    fun publish(
        line: ExternalLyricsLine,
        positionMs: Int,
        desktopEnabled: Boolean,
        statusBarEnabled: Boolean,
    ) {
        val current = _state.value
        _state.value = current.copy(
            desktop = current.desktop.copy(
                line = line,
                positionMs = positionMs,
                enabled = desktopEnabled,
            ),
            statusBar = current.statusBar.copy(
                line = line,
                positionMs = positionMs,
                enabled = statusBarEnabled,
            ),
        )
    }

    fun setSurfaceEnabled(desktopEnabled: Boolean, statusBarEnabled: Boolean) {
        val current = _state.value
        _state.value = current.copy(
            desktop = current.desktop.copy(enabled = desktopEnabled),
            statusBar = current.statusBar.copy(enabled = statusBarEnabled),
        )
    }

    fun setPlaying(isPlaying: Boolean) {
        val current = _state.value
        _state.value = current.copy(
            desktop = current.desktop.copy(isPlaying = isPlaying),
            statusBar = current.statusBar.copy(isPlaying = isPlaying),
        )
    }

    fun setPlaybackState(isPlaying: Boolean, playbackSpeed: Float) {
        val safeSpeed = playbackSpeed
            .takeIf { it.isFinite() && it > 0f }
            ?: 1f
        val current = _state.value
        val desktop = current.desktop.copy(
            isPlaying = isPlaying,
            playbackSpeed = safeSpeed,
        )
        val statusBar = current.statusBar.copy(
            isPlaying = isPlaying,
            playbackSpeed = safeSpeed,
        )
        if (desktop != current.desktop || statusBar != current.statusBar) {
            _state.value = current.copy(
                desktop = desktop,
                statusBar = statusBar,
            )
        }
    }

    fun updatePosition(positionMs: Int) {
        val current = _state.value
        val desktop = current.desktop.takeIf { it.tracksPosition() }
            ?.takeUnless { it.positionMs == positionMs }
            ?.copy(positionMs = positionMs)
            ?: current.desktop
        val statusBar = current.statusBar.takeIf { it.tracksPosition() }
            ?.takeUnless { it.positionMs == positionMs }
            ?.copy(positionMs = positionMs)
            ?: current.statusBar
        if (desktop != current.desktop || statusBar != current.statusBar) {
            _state.value = current.copy(desktop = desktop, statusBar = statusBar)
        }
    }

    fun needsPositionUpdates(): Boolean {
        val current = _state.value
        return current.desktop.needsPositionUpdates() || current.statusBar.needsPositionUpdates()
    }

    /** A line without word cues only needs a single wake before the gap starts. */
    internal fun interludeWakeInMs(): Long? {
        val current = _state.value
        val surface = current.desktop.takeIf { it.visible } ?: current.statusBar.takeIf { it.visible } ?: return null
        val startMs = surface.line?.interlude?.visibleFromMs ?: return null
        if (startMs <= surface.positionMs) return null
        return ceil((startMs - surface.positionMs) / surface.playbackSpeed.toDouble()).toLong()
    }

    fun setStyle(style: ExternalLyricsStyle) {
        _state.value = _state.value.copy(style = style)
    }

    fun setAppInForeground(inForeground: Boolean) {
        _state.value = _state.value.copy(appInForeground = inForeground)
    }

    fun clear() {
        val current = _state.value
        _state.value = current.copy(
            desktop = current.desktop.copy(line = null),
            statusBar = current.statusBar.copy(line = null),
        )
    }
}

private fun ExternalLyricsSurfaceState.tracksPosition(): Boolean =
    visible && (line?.interlude != null || line?.hasTimedCues == true)

private fun ExternalLyricsSurfaceState.needsPositionUpdates(): Boolean =
    visible && (activeInterlude != null || line?.hasTimedCues == true)
