package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

enum class PlayerLowerComponent(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    COVER("cover", R.string.player_comp_cover),
    INFO("info", R.string.player_comp_info),
    TITLE("title", R.string.player_comp_title),
    LYRICS("lyrics", R.string.player_comp_lyrics),
    PROGRESS("progress", R.string.player_comp_progress),
    CONTROLS("controls", R.string.player_comp_controls),
    ;

    companion object {
        fun fromStorage(value: String): PlayerLowerComponent? =
            entries.firstOrNull { it.storageValue == value }
    }
}

/** 自定义标准主题里可以独立设置横向对齐的文字位置。 */
enum class PlayerLowerTextTarget(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    TITLE("title", R.string.player_text_target_title),
    SUBTITLE("subtitle", R.string.player_text_target_subtitle),
    LYRICS("lyrics", R.string.player_text_target_lyrics),
    ;

    companion object {
        fun fromStorage(value: String): PlayerLowerTextTarget? =
            entries.firstOrNull { it.storageValue == value }
    }
}

enum class PlayerLowerTextAlign(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    START("start", R.string.align_start),
    CENTER("center", R.string.align_center),
    END("end", R.string.align_end),
    ;

    companion object {
        val Default = CENTER

        fun fromStorage(value: String): PlayerLowerTextAlign? =
            entries.firstOrNull { it.storageValue == value }
    }
}

enum class PlayerTitleSubtitleMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    ARTIST_AND_ALBUM("artist_album", R.string.player_subtitle_artist_album),
    ARTIST_ONLY("artist", R.string.player_subtitle_artist_only),
    HIDDEN("hidden", R.string.player_subtitle_hidden),
    ;

    companion object {
        val Default = ARTIST_AND_ALBUM

        fun fromStorage(value: String): PlayerTitleSubtitleMode? =
            entries.firstOrNull { it.storageValue == value }
    }
}

enum class PlayerProgressTimeMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    ELAPSED_TOTAL("elapsed_total", R.string.player_progress_time_elapsed_total),
    ELAPSED_REMAINING("elapsed_remaining", R.string.player_progress_time_elapsed_remaining),
    HIDDEN("hidden", R.string.player_progress_time_hidden),
    ;

    companion object {
        val Default = ELAPSED_TOTAL

        fun fromStorage(value: String): PlayerProgressTimeMode? =
            entries.firstOrNull { it.storageValue == value }
    }
}

/** 播放控制区的五个按钮，自定义标准主题下可逐个显隐。 */
enum class PlayerControlButton(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    QUEUE_MODE("queue_mode", R.string.player_control_queue_mode),
    PREVIOUS("previous", R.string.player_control_previous),
    PLAY_PAUSE("play_pause", R.string.player_control_play_pause),
    NEXT("next", R.string.player_control_next),
    QUEUE("queue", R.string.player_control_queue),
    ;

    companion object {
        fun fromStorage(value: String): PlayerControlButton? =
            entries.firstOrNull { it.storageValue == value }
    }
}

data class PlayerLowerElementOffset(
    val xPermille: Int = 0,
    val yPermille: Int = 0,
) {
    fun normalized(): PlayerLowerElementOffset = copy(
        xPermille = xPermille.coerceIn(MIN_OFFSET_PERMILLE, MAX_OFFSET_PERMILLE),
        yPermille = yPermille.coerceIn(MIN_OFFSET_PERMILLE, MAX_OFFSET_PERMILLE),
    )

    companion object {
        const val MIN_OFFSET_PERMILLE = -1_000
        const val MAX_OFFSET_PERMILLE = 1_000
        val Zero = PlayerLowerElementOffset()
    }
}

data class PlayerLowerLayoutConfig(
    val order: List<PlayerLowerComponent> = PlayerLowerComponent.entries,
    val hidden: Set<PlayerLowerComponent> = emptySet(),
    val scalePercents: Map<PlayerLowerComponent, Int> = emptyMap(),
    val spacingDp: Int = DEFAULT_SPACING_DP,
    val topPaddingDp: Int = DEFAULT_BOUNDARY_PADDING_DP,
    val bottomPaddingDp: Int = DEFAULT_BOUNDARY_PADDING_DP,
    val lyricsLineCount: Int = DEFAULT_LYRICS_LINE_COUNT,
    val elementOffsets: Map<PlayerLowerComponent, PlayerLowerElementOffset> = emptyMap(),
    val freeformEnabled: Boolean = false,
    val textAligns: Map<PlayerLowerTextTarget, PlayerLowerTextAlign> = emptyMap(),
    val hiddenControls: Set<PlayerControlButton> = emptySet(),
    val redistributeHiddenControls: Boolean = false,
    val coverTapPlayPause: Boolean = false,
    val coverSwipeEnabled: Boolean = true,
    val coverShadow: Boolean = false,
    val coverShadowStrengthPercent: Int = DEFAULT_COVER_SHADOW_STRENGTH_PERCENT,
    val titleSubtitleMode: PlayerTitleSubtitleMode = PlayerTitleSubtitleMode.Default,
    val progressTimeMode: PlayerProgressTimeMode = PlayerProgressTimeMode.Default,
    val progressTrackHeightDp: Int = DEFAULT_PROGRESS_TRACK_HEIGHT_DP,
    val progressSpectrumHeightDp: Int = DEFAULT_PROGRESS_SPECTRUM_HEIGHT_DP,
) {
    fun normalized(): PlayerLowerLayoutConfig {
        val normalizedOrder = order.distinct() + PlayerLowerComponent.entries.filterNot(order::contains)
        return copy(
            order = normalizedOrder,
            hidden = hidden.intersect(PlayerLowerComponent.entries.toSet()),
            scalePercents = scalePercents
                .filterKeys(PlayerLowerComponent.entries::contains)
                .mapValues { (_, percent) -> percent.coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT) },
            spacingDp = spacingDp.coerceIn(MIN_SPACING_DP, MAX_SPACING_DP),
            topPaddingDp = topPaddingDp.coerceIn(MIN_BOUNDARY_PADDING_DP, MAX_BOUNDARY_PADDING_DP),
            bottomPaddingDp = bottomPaddingDp.coerceIn(MIN_BOUNDARY_PADDING_DP, MAX_BOUNDARY_PADDING_DP),
            lyricsLineCount = normalizeLyricsLineCount(lyricsLineCount),
            elementOffsets = elementOffsets
                .filterKeys(PlayerLowerComponent.entries::contains)
                .mapValues { (_, offset) -> offset.normalized() }
                .filterValues { it != PlayerLowerElementOffset.Zero },
            textAligns = textAligns
                .filterKeys(PlayerLowerTextTarget.entries::contains)
                .filterValues { it != PlayerLowerTextAlign.Default },
            hiddenControls = hiddenControls.intersect(PlayerControlButton.entries.toSet()),
            coverShadowStrengthPercent = coverShadowStrengthPercent.coerceIn(
                MIN_COVER_SHADOW_STRENGTH_PERCENT,
                MAX_COVER_SHADOW_STRENGTH_PERCENT,
            ),
            progressTrackHeightDp = progressTrackHeightDp.coerceIn(
                MIN_PROGRESS_TRACK_HEIGHT_DP,
                MAX_PROGRESS_TRACK_HEIGHT_DP,
            ),
            progressSpectrumHeightDp = progressSpectrumHeightDp.coerceIn(
                MIN_PROGRESS_SPECTRUM_HEIGHT_DP,
                MAX_PROGRESS_SPECTRUM_HEIGHT_DP,
            ),
        )
    }

    fun isVisible(component: PlayerLowerComponent): Boolean = component !in hidden

    fun scalePercentOf(component: PlayerLowerComponent): Int =
        scalePercents[component] ?: DEFAULT_SCALE_PERCENT

    fun withVisibility(component: PlayerLowerComponent, visible: Boolean): PlayerLowerLayoutConfig =
        copy(hidden = if (visible) hidden - component else hidden + component)

    fun textAlignOf(target: PlayerLowerTextTarget): PlayerLowerTextAlign =
        textAligns[target] ?: PlayerLowerTextAlign.Default

    fun withTextAlign(
        target: PlayerLowerTextTarget,
        align: PlayerLowerTextAlign,
    ): PlayerLowerLayoutConfig = copy(
        textAligns = if (align == PlayerLowerTextAlign.Default) {
            textAligns - target
        } else {
            textAligns + (target to align)
        },
    )

    fun isControlVisible(button: PlayerControlButton): Boolean = button !in hiddenControls

    fun withControlVisibility(
        button: PlayerControlButton,
        visible: Boolean,
    ): PlayerLowerLayoutConfig = copy(
        hiddenControls = if (visible) hiddenControls - button else hiddenControls + button,
    )

    fun withRedistributeHiddenControls(enabled: Boolean): PlayerLowerLayoutConfig =
        copy(redistributeHiddenControls = enabled)

    fun withCoverTapPlayPause(enabled: Boolean): PlayerLowerLayoutConfig =
        copy(coverTapPlayPause = enabled)

    fun withCoverSwipeEnabled(enabled: Boolean): PlayerLowerLayoutConfig =
        copy(coverSwipeEnabled = enabled)

    fun withCoverShadow(enabled: Boolean): PlayerLowerLayoutConfig =
        copy(coverShadow = enabled)

    fun withCoverShadowStrengthPercent(percent: Int): PlayerLowerLayoutConfig =
        copy(
            coverShadowStrengthPercent = percent.coerceIn(
                MIN_COVER_SHADOW_STRENGTH_PERCENT,
                MAX_COVER_SHADOW_STRENGTH_PERCENT,
            ),
        )

    fun withTitleSubtitleMode(mode: PlayerTitleSubtitleMode): PlayerLowerLayoutConfig =
        copy(titleSubtitleMode = mode)

    fun withProgressTimeMode(mode: PlayerProgressTimeMode): PlayerLowerLayoutConfig =
        copy(progressTimeMode = mode)

    fun withProgressTrackHeightDp(heightDp: Int): PlayerLowerLayoutConfig =
        copy(
            progressTrackHeightDp = heightDp.coerceIn(
                MIN_PROGRESS_TRACK_HEIGHT_DP,
                MAX_PROGRESS_TRACK_HEIGHT_DP,
            ),
        )

    fun withProgressSpectrumHeightDp(heightDp: Int): PlayerLowerLayoutConfig =
        copy(
            progressSpectrumHeightDp = heightDp.coerceIn(
                MIN_PROGRESS_SPECTRUM_HEIGHT_DP,
                MAX_PROGRESS_SPECTRUM_HEIGHT_DP,
            ),
        )

    fun withScalePercent(
        component: PlayerLowerComponent,
        percent: Int,
    ): PlayerLowerLayoutConfig = copy(
        scalePercents = scalePercents +
            (component to percent.coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT)),
    )

    fun withElementOffset(
        component: PlayerLowerComponent,
        offset: PlayerLowerElementOffset,
    ): PlayerLowerLayoutConfig {
        val normalizedOffset = offset.normalized()
        return copy(
            elementOffsets = if (normalizedOffset == PlayerLowerElementOffset.Zero) {
                elementOffsets - component
            } else {
                elementOffsets + (component to normalizedOffset)
            },
        )
    }

    fun offsetOf(component: PlayerLowerComponent): PlayerLowerElementOffset =
        elementOffsets[component] ?: PlayerLowerElementOffset.Zero

    fun move(component: PlayerLowerComponent, delta: Int): PlayerLowerLayoutConfig {
        val current = order.indexOf(component)
        if (current < 0) return normalized()
        val target = (current + delta).coerceIn(order.indices)
        if (target == current) return this
        val updated = order.toMutableList()
        updated.removeAt(current)
        updated.add(target, component)
        return copy(order = updated)
    }

    companion object {
        const val MIN_SPACING_DP = 0
        const val MAX_SPACING_DP = 24
        const val DEFAULT_SPACING_DP = 8
        const val MIN_SCALE_PERCENT = 50
        const val MAX_SCALE_PERCENT = 200
        const val DEFAULT_SCALE_PERCENT = 100
        const val MIN_BOUNDARY_PADDING_DP = 0
        const val MAX_BOUNDARY_PADDING_DP = 120
        const val DEFAULT_BOUNDARY_PADDING_DP = 16
        const val SINGLE_LYRICS_LINE_COUNT = 1
        const val THREE_LYRICS_LINE_COUNT = 3
        const val DEFAULT_LYRICS_LINE_COUNT = THREE_LYRICS_LINE_COUNT
        const val MIN_PROGRESS_TRACK_HEIGHT_DP = 1
        const val MAX_PROGRESS_TRACK_HEIGHT_DP = 8
        const val DEFAULT_PROGRESS_TRACK_HEIGHT_DP = 3
        const val MIN_PROGRESS_SPECTRUM_HEIGHT_DP = 24
        const val MAX_PROGRESS_SPECTRUM_HEIGHT_DP = 96
        const val DEFAULT_PROGRESS_SPECTRUM_HEIGHT_DP = 56
        const val MIN_COVER_SHADOW_STRENGTH_PERCENT = 25
        const val MAX_COVER_SHADOW_STRENGTH_PERCENT = 200
        const val DEFAULT_COVER_SHADOW_STRENGTH_PERCENT = 100
        fun normalizeLyricsLineCount(value: Int): Int =
            if (value == SINGLE_LYRICS_LINE_COUNT) SINGLE_LYRICS_LINE_COUNT else THREE_LYRICS_LINE_COUNT
        val Default = PlayerLowerLayoutConfig()
    }
}
