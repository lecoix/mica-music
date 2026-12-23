package com.mica.music.ui.screens.settings

import androidx.annotation.StringRes
import com.mica.music.R
import java.util.Locale

internal enum class SettingsIndexSurface {
    SETTINGS,
    SONG_LIST,
    BROWSE,
    PLAYER_MENU,
    EQUALIZER,
    SOUND_FX,
}

internal data class SettingsIndexTarget(
    val surface: SettingsIndexSurface,
    val category: SettingsCategory? = null,
    val sectionId: String? = null,
)

internal data class SettingsIndexEntry(
    val id: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val keywordsRes: Int,
    val target: SettingsIndexTarget,
    @param:StringRes val availabilityRes: Int? = null,
    val isExperimental: Boolean = false,
) {
    init {
        require(id.isNotBlank()) { "Settings index id must not be blank" }
        require(titleRes != 0) { "Settings index titleRes must be valid" }
        require(keywordsRes != 0) { "Settings index keywordsRes must be valid" }
    }

    internal fun matches(tokens: List<String>, resolveString: (Int) -> String): Boolean {
        val searchableText = buildString {
            append(resolveString(titleRes))
            append(' ')
            append(resolveString(keywordsRes))
            append(' ')
            target.category?.let {
                append(resolveString(it.titleRes))
                append(' ')
                append(it.name)
            }
            append(' ')
            availabilityRes?.let { append(resolveString(it)) }
        }.lowercase(Locale.ROOT)
        return tokens.all(searchableText::contains)
    }
}

internal object SettingsIndexSections {
    const val APPEARANCE = "appearance"
    const val MINI_PLAYER = "mini-player"
    const val PLAYBACK_THEME = "playback-theme"
    const val PLAYBACK_COVER = "playback-cover"
    const val PLAYBACK_INFO = "playback-info"
    const val LYRICS_THEME = "lyrics-theme"
    const val LYRICS_LETTER = "lyrics-letter"
    const val LYRICS_GENERAL = "lyrics-general"
    const val LYRICS_OUTPUT = "lyrics-output"
    const val LYRICS_CLASSIC = "lyrics-classic"
    const val LYRICS_FONT = "lyrics-font"
    const val LIBRARY_SOURCE = "library-source"
    const val LIBRARY_SCAN = "library-scan"
    const val LIBRARY_ARTIST = "library-artist"
    const val AUDIO = "audio"
    const val DIAGNOSTICS = "diagnostics"
    const val TUTORIAL = "tutorial"
}

internal object SettingsSearchIndex {
    val entries: List<SettingsIndexEntry> = listOf(
        setting("appearance.theme", R.string.settings_appearance_theme, R.string.settings_search_kw_appearance_theme),
        setting("appearance.accent", R.string.settings_appearance_accent, R.string.settings_search_kw_appearance_accent),
        setting("appearance.launcher-icon", R.string.settings_appearance_app_icon, R.string.settings_search_kw_appearance_launcher_icon),
        setting("appearance.mica-background", R.string.settings_appearance_mica_bg, R.string.settings_search_kw_appearance_mica_bg),
        setting("appearance.wallpaper", R.string.settings_wallpaper_custom_title, R.string.settings_search_kw_appearance_wallpaper),
        setting("appearance.wallpaper-overlay", R.string.settings_wallpaper_overlay_title, R.string.settings_search_kw_appearance_wallpaper_overlay, availabilityRes = R.string.settings_search_avail_wallpaper),
        setting("appearance.wallpaper-blur", R.string.settings_wallpaper_blur_title, R.string.settings_search_kw_appearance_wallpaper_blur, availabilityRes = R.string.settings_search_avail_wallpaper),
        setting("appearance.wallpaper-crop", R.string.settings_wallpaper_crop_title, R.string.settings_search_kw_appearance_wallpaper_crop, availabilityRes = R.string.settings_search_avail_wallpaper),
        setting("appearance.restore-wallpaper", R.string.settings_wallpaper_restore_title, R.string.settings_search_kw_appearance_restore_wallpaper),
        setting("appearance.hide-status-bar", R.string.settings_appearance_hide_status_bar, R.string.settings_search_kw_appearance_hide_status_bar),
        setting("appearance.mini-player-style", R.string.settings_detail_mini_player, R.string.settings_search_kw_appearance_mini_player_style, section = SettingsIndexSections.MINI_PLAYER),
        setting("appearance.playlist-sidebar-style", R.string.settings_appearance_sidebar_playlists, R.string.settings_search_kw_appearance_playlist_sidebar),
        setting("appearance.mini-player-lyrics", R.string.settings_mini_player_lyrics_title, R.string.settings_search_kw_appearance_mini_player_lyrics, section = SettingsIndexSections.MINI_PLAYER),
        setting("appearance.mini-player-swipe", R.string.settings_mini_player_swipe_title, R.string.settings_search_kw_appearance_mini_player_swipe, section = SettingsIndexSections.MINI_PLAYER),

        setting("playback.theme", R.string.settings_playback_special_theme, R.string.settings_search_kw_playback_theme, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_THEME),
        setting("playback.cover-display", R.string.settings_playback_cover_display, R.string.settings_search_kw_playback_cover_display, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_cover_display),
        setting("playback.lower-background", R.string.settings_playback_bg, R.string.settings_search_kw_playback_lower_bg, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER),
        setting("playback.content-color", R.string.settings_playback_ui_color, R.string.settings_search_kw_playback_content_color, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER),
        setting("playback.music-video", R.string.settings_playback_music_video, R.string.settings_search_kw_playback_music_video, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_music_video),
        setting("playback.video-album-cover", R.string.settings_playback_video_cover, R.string.settings_search_kw_playback_video_cover, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_video_cover),
        setting("playback.custom-layout", R.string.settings_playback_layout_edit, R.string.settings_search_kw_playback_custom_layout, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_custom_layout),
        setting("playback.cover-edge-progress", R.string.settings_playback_cover_edge_progress, R.string.settings_search_kw_playback_cover_edge, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_cover_edge),
        setting("playback.keep-screen-on", R.string.settings_playback_keep_screen_on, R.string.settings_search_kw_playback_keep_screen_on, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER),
        setting("playback.immersive-lower", R.string.settings_playback_immersive, R.string.settings_search_kw_playback_immersive, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_immersive),
        setting("playback.photo-stack-immersive-lyrics", R.string.settings_playback_immersive_lyrics, R.string.settings_search_kw_playback_polaroid_lyrics, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_polaroid_lyrics),
        setting("playback.compact-lyrics", R.string.settings_playback_compact_lyrics_lines, R.string.settings_search_kw_playback_compact_lyrics, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER, availabilityRes = R.string.settings_search_avail_compact_lyrics),
        setting("playback.strip-title-parentheses", R.string.settings_playback_strip_brackets, R.string.settings_search_kw_playback_strip_brackets, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER),
        setting("playback.spectrum", R.string.settings_playback_spectrum, R.string.settings_search_kw_playback_spectrum, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_COVER),
        setting("playback.info-format", R.string.settings_search_title_info_format, R.string.settings_search_kw_playback_info_format, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),
        setting("playback.info-sample-rate", R.string.settings_search_title_info_sample_rate, R.string.settings_search_kw_playback_info_sample_rate, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),
        setting("playback.info-bitrate", R.string.settings_search_title_info_bitrate, R.string.settings_search_kw_playback_info_bitrate, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),
        setting("playback.info-speed", R.string.settings_search_title_info_speed, R.string.settings_search_kw_playback_info_speed, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),
        setting("playback.info-pitch", R.string.settings_search_title_info_pitch, R.string.settings_search_kw_playback_info_pitch, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),
        setting("playback.info-time", R.string.settings_search_title_info_time, R.string.settings_search_kw_playback_info_time, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),
        setting("playback.info-custom-text", R.string.settings_search_title_info_custom_text, R.string.settings_search_kw_playback_info_custom_text, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),
        setting("playback.hires-badge", R.string.settings_playback_hires_badge, R.string.settings_search_kw_playback_hires_badge, category = SettingsCategory.PLAYBACK, section = SettingsIndexSections.PLAYBACK_INFO),

        setting("lyrics.theme", R.string.settings_lyrics_page_theme, R.string.settings_search_kw_lyrics_theme, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_THEME),
        setting("lyrics.priority", R.string.settings_lyrics_priority, R.string.settings_search_kw_lyrics_priority, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_GENERAL),
        setting("lyrics.letter-seal-image", R.string.settings_search_title_letter_seal_image, R.string.settings_search_kw_lyrics_seal_image, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_LETTER, availabilityRes = R.string.settings_search_avail_letter_only),
        setting("lyrics.letter-seal-restore", R.string.settings_lyrics_seal_restore, R.string.settings_search_kw_lyrics_seal_restore, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_LETTER, availabilityRes = R.string.settings_search_avail_letter_custom),
        setting("lyrics.letter-seal-size", R.string.settings_search_title_letter_seal_size, R.string.settings_search_kw_lyrics_seal_size, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_LETTER, availabilityRes = R.string.settings_search_avail_letter_only),
        setting("lyrics.letter-seal-opacity", R.string.settings_search_title_letter_seal_opacity, R.string.settings_search_kw_lyrics_seal_opacity, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_LETTER, availabilityRes = R.string.settings_search_avail_letter_only),
        setting("lyrics.letter-seal-rotation", R.string.settings_search_title_letter_seal_rotation, R.string.settings_search_kw_lyrics_seal_rotation, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_LETTER, availabilityRes = R.string.settings_search_avail_letter_only),
        setting("lyrics.split", R.string.settings_lyrics_auto_split, R.string.settings_search_kw_lyrics_split, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_GENERAL),
        setting("lyrics.bilingual", R.string.settings_lyrics_display_content, R.string.settings_search_kw_lyrics_bilingual, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_GENERAL),
        setting("lyrics.reading", R.string.settings_lyrics_reading, R.string.settings_search_kw_lyrics_reading, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_GENERAL),
        setting("lyrics.hide-metadata", R.string.settings_lyrics_hide_credits, R.string.settings_search_kw_lyrics_hide_metadata, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_GENERAL),
        setting("lyrics.color", R.string.settings_lyrics_color, R.string.settings_search_kw_lyrics_color, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_GENERAL),
        setting("lyrics.info-row", R.string.settings_lyrics_info_bar, R.string.settings_search_kw_lyrics_info_row, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_OUTPUT),
        setting("lyrics.global-offset", R.string.settings_lyrics_global_offset, R.string.settings_search_kw_lyrics_global_offset, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_GENERAL),
        setting("lyrics.lyricon", R.string.settings_lyrics_lyricon, R.string.settings_search_kw_lyrics_lyricon, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_OUTPUT),
        setting("lyrics.notification", R.string.settings_lyrics_notification, R.string.settings_search_kw_lyrics_notification, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_OUTPUT, availabilityRes = R.string.settings_search_avail_notification),
        setting("lyrics.external", R.string.settings_detail_external_lyrics, R.string.settings_search_kw_lyrics_external, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_OUTPUT, availabilityRes = R.string.settings_search_avail_external_lyrics),
        setting("lyrics.classic-word-animation", R.string.settings_search_title_classic_word_anim, R.string.settings_search_kw_lyrics_classic_word_anim, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_word_anim),
        setting("lyrics.classic-line-fill", R.string.settings_lyrics_force_word_style, R.string.settings_search_kw_lyrics_classic_line_fill, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_line_fill),
        setting("lyrics.classic-alignment", R.string.settings_search_title_classic_alignment, R.string.settings_search_kw_lyrics_classic_alignment, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_only),
        setting("lyrics.classic-current-line-position", R.string.settings_search_title_classic_position, R.string.settings_search_kw_lyrics_classic_position, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_only),
        setting("lyrics.classic-font-size", R.string.settings_search_title_classic_font_size, R.string.settings_search_kw_lyrics_classic_font_size, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_only),
        setting("lyrics.classic-translation-size", R.string.settings_search_title_classic_trans_size, R.string.settings_search_kw_lyrics_classic_trans_size, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_only),
        setting("lyrics.classic-line-spacing", R.string.settings_search_title_classic_line_spacing, R.string.settings_search_kw_lyrics_classic_line_spacing, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_only),
        setting("lyrics.classic-immersive", R.string.settings_search_title_classic_immersive, R.string.settings_search_kw_lyrics_classic_immersive, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_CLASSIC, availabilityRes = R.string.settings_search_avail_classic_only),
        setting("lyrics.font", R.string.settings_lyrics_font, R.string.settings_search_kw_lyrics_font, category = SettingsCategory.LYRICS, section = SettingsIndexSections.LYRICS_FONT),

        setting("library.remote", R.string.settings_detail_remote, R.string.settings_search_kw_library_remote, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SOURCE),
        setting("library.remote-sidebar", R.string.settings_library_remote_sidebar, R.string.settings_search_kw_library_remote_sidebar, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SOURCE, availabilityRes = R.string.settings_search_avail_remote_sidebar),
        setting("library.folder", R.string.settings_library_folders, R.string.settings_search_kw_library_folder, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SOURCE),
        setting("library.rescan", R.string.settings_library_rescan, R.string.settings_search_kw_library_rescan, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SOURCE),
        setting("library.scan-all", R.string.settings_library_scan_system, R.string.settings_search_kw_library_scan_all, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SOURCE),
        setting("library.excluded-directories", R.string.settings_library_excluded, R.string.settings_search_kw_library_excluded, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SCAN),
        setting("library.min-duration", R.string.settings_library_min_duration, R.string.settings_search_kw_library_min_duration, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SCAN),
        setting("library.deep-probe", R.string.settings_library_deep_probe, R.string.settings_search_kw_library_deep_probe, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_SCAN, availabilityRes = R.string.settings_search_avail_deep_probe),
        setting("library.artist-split", R.string.settings_library_artist_split, R.string.settings_search_kw_library_artist_split, category = SettingsCategory.LIBRARY, section = SettingsIndexSections.LIBRARY_ARTIST),

        setting("audio.replaygain", R.string.settings_search_title_replaygain, R.string.settings_search_kw_audio_replaygain, category = SettingsCategory.AUDIO, section = SettingsIndexSections.AUDIO, availabilityRes = R.string.settings_search_avail_replaygain),
        setting("audio.loudness-scan", R.string.settings_audio_loudness_scan, R.string.settings_search_kw_audio_loudness_scan, category = SettingsCategory.AUDIO, section = SettingsIndexSections.AUDIO, availabilityRes = R.string.settings_search_avail_loudness_scan),
        setting("audio.channel-balance", R.string.settings_audio_channel_balance, R.string.settings_search_kw_audio_channel_balance, category = SettingsCategory.AUDIO, section = SettingsIndexSections.AUDIO, availabilityRes = R.string.settings_search_avail_channel_balance),
        setting("audio.sound-fx", R.string.sound_fx_title, R.string.settings_search_kw_audio_sound_fx, category = SettingsCategory.AUDIO, section = SettingsIndexSections.AUDIO, availabilityRes = R.string.settings_search_avail_sound_fx),
        setting("audio.auto-play-on-launch", R.string.settings_audio_auto_play_launch, R.string.settings_search_kw_audio_auto_play, category = SettingsCategory.AUDIO, section = SettingsIndexSections.AUDIO, availabilityRes = R.string.settings_search_avail_auto_play),
        setting("audio.focus", R.string.settings_audio_focus, R.string.settings_search_kw_audio_focus, category = SettingsCategory.AUDIO, section = SettingsIndexSections.AUDIO, availabilityRes = R.string.settings_search_avail_audio_focus),
        setting("audio.usb-exclusive", R.string.settings_detail_usb, R.string.settings_search_kw_audio_usb_exclusive, category = SettingsCategory.AUDIO, section = SettingsIndexSections.AUDIO, availabilityRes = R.string.settings_search_avail_usb_exclusive, isExperimental = true),

        setting("diagnostics.metadata", R.string.metadata_debug_title, R.string.settings_search_kw_diag_metadata, category = SettingsCategory.DIAGNOSTICS, section = SettingsIndexSections.DIAGNOSTICS),
        setting("diagnostics.audio-offload", R.string.settings_diag_offload, R.string.settings_search_kw_diag_offload, category = SettingsCategory.DIAGNOSTICS, section = SettingsIndexSections.DIAGNOSTICS),
        setting("diagnostics.detailed", R.string.settings_diag_section_detailed, R.string.settings_search_kw_diag_detailed, category = SettingsCategory.DIAGNOSTICS, section = SettingsIndexSections.DIAGNOSTICS),
        setting("diagnostics.spatial-audio", R.string.settings_diag_spatial_audio, R.string.settings_search_kw_diag_spatial_audio, category = SettingsCategory.DIAGNOSTICS, section = SettingsIndexSections.DIAGNOSTICS),
        setting("diagnostics.app-settings", R.string.settings_diag_app_settings, R.string.settings_search_kw_diag_app_settings, category = SettingsCategory.DIAGNOSTICS, section = SettingsIndexSections.DIAGNOSTICS),

        setting("help.tutorial", R.string.settings_review_tutorial, R.string.settings_search_kw_help_tutorial, category = null, section = SettingsIndexSections.TUTORIAL),

        context("song-list.sort", R.string.settings_search_title_song_list_sort, SettingsIndexSurface.SONG_LIST, R.string.settings_search_kw_ctx_song_list_sort),
        context("song-list.info", R.string.settings_search_title_song_list_info, SettingsIndexSurface.SONG_LIST, R.string.settings_search_kw_ctx_song_list_info),
        context("browse.display", R.string.settings_search_title_browse_display, SettingsIndexSurface.BROWSE, R.string.settings_search_kw_ctx_browse_display),
        context("browse.stats", R.string.settings_search_title_browse_stats, SettingsIndexSurface.BROWSE, R.string.settings_search_kw_ctx_browse_stats),
        context("browse.folder-mode", R.string.settings_search_title_browse_folder_mode, SettingsIndexSurface.BROWSE, R.string.settings_search_kw_ctx_browse_folder_mode),
        context("player-menu.sleep-timer", R.string.sleep_timer_menu_title, SettingsIndexSurface.PLAYER_MENU, R.string.settings_search_kw_ctx_sleep_timer),
        context("equalizer", R.string.drawer_item_equalizer, SettingsIndexSurface.EQUALIZER, R.string.settings_search_kw_ctx_equalizer),
        context("sound-fx", R.string.sound_fx_title, SettingsIndexSurface.SOUND_FX, R.string.settings_search_kw_ctx_sound_fx),
    )

    fun search(
        query: String,
        surface: SettingsIndexSurface? = null,
        resolveString: (Int) -> String,
    ): List<SettingsIndexEntry> {
        val tokens = query.trim()
            .lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter(String::isNotBlank)
        if (tokens.isEmpty()) return emptyList()

        return entries.asSequence()
            .filter { surface == null || it.target.surface == surface }
            .filter { it.matches(tokens, resolveString) }
            .sortedWith(compareBy<SettingsIndexEntry> { resolveString(it.titleRes) }.thenBy { it.id })
            .toList()
    }

    fun searchFromSettingsRoot(
        query: String,
        resolveString: (Int) -> String,
    ): List<SettingsIndexEntry> = search(query, resolveString = resolveString).filter {
        it.target.surface == SettingsIndexSurface.SETTINGS ||
            it.target.surface == SettingsIndexSurface.EQUALIZER
    }

    private fun setting(
        id: String,
        @StringRes titleRes: Int,
        @StringRes keywordsRes: Int,
        category: SettingsCategory? = SettingsCategory.APPEARANCE,
        section: String? = null,
        @StringRes availabilityRes: Int? = null,
        isExperimental: Boolean = false,
    ): SettingsIndexEntry = SettingsIndexEntry(
        id = id,
        titleRes = titleRes,
        keywordsRes = keywordsRes,
        target = SettingsIndexTarget(
            surface = SettingsIndexSurface.SETTINGS,
            category = category,
            sectionId = section ?: SettingsIndexSections.APPEARANCE.takeIf { category == SettingsCategory.APPEARANCE },
        ),
        availabilityRes = availabilityRes,
        isExperimental = isExperimental,
    )

    private fun context(
        id: String,
        @StringRes titleRes: Int,
        surface: SettingsIndexSurface,
        @StringRes keywordsRes: Int,
    ): SettingsIndexEntry = SettingsIndexEntry(
        id = id,
        titleRes = titleRes,
        keywordsRes = keywordsRes,
        target = SettingsIndexTarget(surface = surface),
    )
}
