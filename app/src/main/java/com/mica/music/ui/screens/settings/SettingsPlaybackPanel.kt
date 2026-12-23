package com.mica.music.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.AppHiResBadgeImporter
import com.mica.music.data.AppUiSettings
import com.mica.music.data.CompactLyricsLineMode
import com.mica.music.data.CoverDisplayMode
import com.mica.music.data.HiResBadgeStyle
import com.mica.music.data.PlaybackContentColorMode
import com.mica.music.data.PlayerCoverFlowMode
import com.mica.music.data.PlayerLowerBackgroundMode
import com.mica.music.data.PlayerInfoVisibility
import com.mica.music.data.usesCompactLyricsLinePreference
import com.mica.music.ui.components.SettingsNavigationRow
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsChoiceRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsToggleRow
import com.mica.music.ui.components.SettingsTextFieldRow
import com.mica.music.ui.screens.player.ParticleCoverThemePolicy
import com.mica.music.ui.theme.HifiSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PlaybackSettingsPanel(
    uiSettings: AppUiSettings,
    canOpenCustomPlayerLayoutEditor: Boolean = true,
    onOpenCustomPlayerLayoutEditor: () -> Unit = {},
    onOpenPlayerInfo: () -> Unit = {},
) {
    SettingsSectionTitle(stringResource(R.string.settings_index_sec_theme))

    SettingsChoiceRow(
        title = stringResource(R.string.settings_playback_special_theme),
        modifier = settingsSearchAnchor("playback.theme"),
        choices = PlayerCoverFlowChoices,
        selectedValue = uiSettings.playerCoverFlowMode.ordinal,
        onSelect = { ordinal ->
            uiSettings.updatePlayerCoverFlowMode(PlayerCoverFlowMode.entries[ordinal])
        },
    )

    Spacer(Modifier.height(HifiSpacing.lg))
    SettingsSectionTitle(stringResource(R.string.settings_playback_section_cover))

    if (!ParticleCoverThemePolicy.forcesSquareCrop(uiSettings.playerCoverFlowMode)) {
        SettingsChoiceRow(
            title = stringResource(R.string.settings_playback_cover_display),
            modifier = settingsSearchAnchor("playback.cover-display"),
            subtitle = stringResource(R.string.settings_playback_cover_display_desc),
            choices = CoverDisplayChoices,
            selectedValue = uiSettings.coverDisplayMode.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateCoverDisplayMode(CoverDisplayMode.entries[ordinal])
            },
        )
    }

    SettingsChoiceRow(
        title = stringResource(R.string.settings_playback_bg),
        modifier = settingsSearchAnchor("playback.lower-background"),
        choices = PlayerLowerBgChoices,
        selectedValue = uiSettings.playerLowerBackground.ordinal,
        onSelect = { ordinal ->
            uiSettings.updatePlayerLowerBackground(PlayerLowerBackgroundMode.entries[ordinal])
        },
    )

    SettingsChoiceRow(
        title = stringResource(R.string.settings_playback_ui_color),
        modifier = settingsSearchAnchor("playback.content-color"),
        choices = PlaybackContentColorChoices,
        selectedValue = uiSettings.playerPageTextColorMode.ordinal,
        onSelect = { ordinal ->
            uiSettings.updatePlayerPageTextColorMode(
                PlaybackContentColorMode.entries[ordinal],
            )
        },
    )

    if (uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD) {
        SettingsToggleRow(
            title = stringResource(R.string.settings_playback_music_video),
            modifier = settingsSearchAnchor("playback.music-video"),
            subtitle = stringResource(R.string.settings_playback_music_video_desc),
            checked = uiSettings.musicVideoEnabled,
            onCheckedChange = uiSettings::updateMusicVideoEnabled,
        )
        SettingsToggleRow(
            title = stringResource(R.string.settings_playback_video_cover),
            modifier = settingsSearchAnchor("playback.video-album-cover"),
            subtitle = stringResource(R.string.settings_playback_video_cover_desc),
            checked = uiSettings.videoAlbumCoverEnabled,
            onCheckedChange = uiSettings::updateVideoAlbumCoverEnabled,
        )
    }

    if (uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.CUSTOM_STANDARD) {
        SettingsActionRow(
            title = stringResource(R.string.settings_playback_layout_edit),
            modifier = settingsSearchAnchor("playback.custom-layout"),
            subtitle = stringResource(
                if (canOpenCustomPlayerLayoutEditor) R.string.settings_playback_layout_edit_desc
                else R.string.settings_playback_layout_edit_need_song,
            ),
            enabled = canOpenCustomPlayerLayoutEditor,
            onClick = onOpenCustomPlayerLayoutEditor,
        )
    }

    val coverEdgeProgressAvailable = uiSettings.playerCoverFlowMode != PlayerCoverFlowMode.CUSTOM_STANDARD &&
        !uiSettings.playerCoverFlowMode.usesPhotoStack &&
        (uiSettings.playerCoverFlowMode != PlayerCoverFlowMode.STANDARD ||
            uiSettings.playerLowerBackground.supportsStandardCoverEdgeProgress)
    if (coverEdgeProgressAvailable) {
        SettingsToggleRow(
            title = stringResource(R.string.settings_playback_cover_edge_progress),
            modifier = settingsSearchAnchor("playback.cover-edge-progress"),
            subtitle = stringResource(
                when {
                    uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.PARTICLE_COVER ->
                        R.string.settings_playback_cover_edge_hide_desc
                    uiSettings.playerCoverFlowMode == PlayerCoverFlowMode.STANDARD ->
                        R.string.settings_playback_cover_edge_move_desc
                    else ->
                        R.string.settings_playback_cover_edge_supported_desc
                },
            ),
            checked = uiSettings.coverEdgeProgress,
            onCheckedChange = { uiSettings.updateCoverEdgeProgress(it) },
        )
    }

    SettingsToggleRow(
        title = stringResource(R.string.settings_playback_keep_screen_on),
        modifier = settingsSearchAnchor("playback.keep-screen-on"),
        checked = uiSettings.keepScreenOnWhenPlaying,
        onCheckedChange = { uiSettings.updateKeepScreenOnWhenPlaying(it) },
    )

    if (uiSettings.playerCoverFlowMode.supportsImmersiveLower) {
        SettingsToggleRow(
            title = stringResource(R.string.settings_playback_immersive),
            modifier = settingsSearchAnchor("playback.immersive-lower"),
            subtitle = stringResource(R.string.settings_playback_immersive_desc),
            checked = uiSettings.playerImmersiveLower,
            onCheckedChange = uiSettings::updatePlayerImmersiveLower,
        )
        if (uiSettings.playerCoverFlowMode.usesPhotoStack) {
            SettingsToggleRow(
                title = stringResource(R.string.settings_playback_immersive_lyrics),
                modifier = settingsSearchAnchor("playback.photo-stack-immersive-lyrics"),
                subtitle = stringResource(R.string.settings_playback_immersive_lyrics_desc),
                checked = uiSettings.photoStackImmersiveLyricsEnabled,
                onCheckedChange = uiSettings::updatePhotoStackImmersiveLyricsEnabled,
            )
        }
    }

    if (uiSettings.playerCoverFlowMode.usesCompactLyricsLinePreference()) {
        SettingsChoiceRow(
            title = stringResource(R.string.settings_playback_compact_lyrics_lines),
            modifier = settingsSearchAnchor("playback.compact-lyrics"),
            subtitle = stringResource(R.string.settings_playback_compact_lyrics_lines_desc),
            choices = CompactLyricsLineModeChoices,
            selectedValue = uiSettings.compactLyricsLineMode.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateCompactLyricsLineMode(CompactLyricsLineMode.entries[ordinal])
            },
        )
    }

    SettingsToggleRow(
        title = stringResource(R.string.settings_playback_strip_brackets),
        modifier = settingsSearchAnchor("playback.strip-title-parentheses"),
        subtitle = stringResource(R.string.settings_playback_strip_brackets_desc),
        checked = uiSettings.stripSongTitleParentheses,
        onCheckedChange = { uiSettings.updateStripSongTitleParentheses(it) },
    )

    Spacer(Modifier.height(HifiSpacing.lg))

    SettingsSectionTitle(stringResource(R.string.settings_playback_section_motion))

    SettingsToggleRow(
        title = stringResource(R.string.settings_playback_spectrum),
        modifier = settingsSearchAnchor("playback.spectrum"),
        checked = uiSettings.spectrumEnabled,
        onCheckedChange = { uiSettings.updateSpectrumEnabled(it) },
    )

    Spacer(Modifier.height(HifiSpacing.lg))
    SettingsNavigationRow(
        title = stringResource(R.string.settings_detail_player_info),
        subtitle = playerInfoSummary(uiSettings.playerInfoVisibility),
        onClick = onOpenPlayerInfo,
    )
}

@Composable
internal fun playerInfoSummary(info: PlayerInfoVisibility): String = buildList {
    if (info.showFormat) add(stringResource(R.string.settings_playback_info_format))
    if (info.showSampleRate) add(stringResource(R.string.settings_playback_info_sample_rate))
    if (info.showBitrate) add(stringResource(R.string.settings_playback_info_bitrate))
    if (info.showPlaybackSpeed) add(stringResource(R.string.settings_playback_info_speed))
    if (info.showPlaybackPitch) add(stringResource(R.string.settings_playback_info_pitch))
    if (info.showCurrentTime) add(stringResource(R.string.settings_playback_info_time))
    if (info.showCustomText) add(stringResource(R.string.settings_playback_info_custom_text))
}.joinToString(" · ").ifEmpty { stringResource(R.string.settings_playback_info_empty_summary) }

@Composable
internal fun PlayerInfoSettingsPanel(uiSettings: AppUiSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val badgeImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                AppHiResBadgeImporter.importBadge(context, uri)
            }
            result.path?.let { path ->
                uiSettings.updateHiResBadgeCustomImagePath(path)
                uiSettings.updateHiResBadgeStyle(HiResBadgeStyle.CUSTOM_IMAGE)
            }
            Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
        }
    }

    SettingsSectionTitle(stringResource(R.string.settings_playback_info_section_content))

    val playerInfo = uiSettings.playerInfoVisibility
    fun updatePlayerInfo(transform: (PlayerInfoVisibility) -> PlayerInfoVisibility) {
        uiSettings.updatePlayerInfoVisibility(transform(uiSettings.playerInfoVisibility))
    }
    SettingsToggleRow(
        stringResource(R.string.settings_playback_info_format),
        stringResource(R.string.settings_playback_info_format_desc),
        playerInfo.showFormat,
        { checked ->
        updatePlayerInfo { it.copy(showFormat = checked) }
    }, modifier = settingsSearchAnchor("playback.info-format"))
    SettingsToggleRow(
        stringResource(R.string.settings_playback_info_sample_rate),
        stringResource(R.string.settings_playback_info_sample_rate_desc),
        playerInfo.showSampleRate,
        { checked ->
        updatePlayerInfo { it.copy(showSampleRate = checked) }
    }, modifier = settingsSearchAnchor("playback.info-sample-rate"))
    SettingsToggleRow(
        stringResource(R.string.settings_playback_info_bitrate),
        stringResource(R.string.settings_playback_info_bitrate_desc),
        playerInfo.showBitrate,
        { checked ->
        updatePlayerInfo { it.copy(showBitrate = checked) }
    }, modifier = settingsSearchAnchor("playback.info-bitrate"))
    SettingsToggleRow(
        stringResource(R.string.settings_playback_info_speed),
        stringResource(R.string.settings_playback_info_speed_desc),
        playerInfo.showPlaybackSpeed,
        { checked ->
        updatePlayerInfo { it.copy(showPlaybackSpeed = checked) }
    }, modifier = settingsSearchAnchor("playback.info-speed"))
    SettingsToggleRow(
        stringResource(R.string.settings_playback_info_pitch),
        stringResource(R.string.settings_playback_info_pitch_desc),
        playerInfo.showPlaybackPitch,
        { checked ->
        updatePlayerInfo { it.copy(showPlaybackPitch = checked) }
    }, modifier = settingsSearchAnchor("playback.info-pitch"))
    SettingsToggleRow(
        stringResource(R.string.settings_playback_info_time),
        stringResource(R.string.settings_playback_info_time_desc),
        playerInfo.showCurrentTime,
        { checked ->
        updatePlayerInfo { it.copy(showCurrentTime = checked) }
    }, modifier = settingsSearchAnchor("playback.info-time"))
    SettingsToggleRow(
        stringResource(R.string.settings_playback_info_custom_text),
        stringResource(R.string.settings_playback_info_custom_text_desc),
        playerInfo.showCustomText,
        { checked ->
        updatePlayerInfo { it.copy(showCustomText = checked) }
    }, modifier = settingsSearchAnchor("playback.info-custom-text"))
    if (playerInfo.showCustomText) {
        SettingsTextFieldRow(
            value = playerInfo.customText,
            onValueChange = { text -> updatePlayerInfo { it.copy(customText = text) } },
            placeholder = stringResource(R.string.settings_playback_info_custom_text_placeholder),
            enabled = playerInfo.showCustomText,
        )
    }

    Spacer(Modifier.height(HifiSpacing.lg))
    SettingsChoiceRow(
        title = stringResource(R.string.settings_playback_hires_badge),
        modifier = settingsSearchAnchor("playback.hires-badge"),
        subtitle = if (
            uiSettings.hiResBadgeStyle == HiResBadgeStyle.CUSTOM_IMAGE &&
            uiSettings.hiResBadgeCustomImagePath != null
        ) {
            stringResource(R.string.settings_playback_hires_custom_set)
        } else {
            null
        },
        choices = buildList {
            addAll(HiResBadgeStyleChoices)
            if (uiSettings.hiResBadgeCustomImagePath != null) {
                add(100 to stringResource(R.string.settings_playback_hires_remove))
            }
        },
        selectedValue = uiSettings.hiResBadgeStyle.ordinal,
        onSelect = { value ->
            when (value) {
                100 -> {
                    uiSettings.updateHiResBadgeCustomImagePath(null)
                    uiSettings.updateHiResBadgeStyle(HiResBadgeStyle.DEFAULT)
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_playback_hires_removed_toast),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                HiResBadgeStyle.CUSTOM_IMAGE.ordinal -> {
                    badgeImagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                }
                else -> uiSettings.updateHiResBadgeStyle(HiResBadgeStyle.entries[value])
            }
        },
    )
}
