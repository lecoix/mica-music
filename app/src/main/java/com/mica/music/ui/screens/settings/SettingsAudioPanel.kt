package com.mica.music.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.AppUiSettings
import com.mica.music.data.MusicLibrary
import com.mica.music.data.ReplayGainMode
import com.mica.music.data.preferences.ChannelBalancePreferences
import com.mica.music.data.preferences.ReplayGainPreferences
import com.mica.music.data.preferences.UsbHybridOutputMode
import com.mica.music.data.preferences.UsbHybridPreferences
import com.mica.music.usb.UsbRuntimeUiProjection
import com.mica.music.audiofx.loudness.LoudnessScanPort
import com.mica.music.audiofx.eq.MicaEqualizerManager
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsChoiceRow
import com.mica.music.ui.components.SettingsNavigationRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsSliderRow
import com.mica.music.ui.components.SettingsToggleRow

@Composable
internal fun AudioSettingsPanel(
    uiSettings: AppUiSettings,
    library: MusicLibrary,
    loudnessScanPort: LoudnessScanPort,
    onOpenUsbExclusive: () -> Unit,
    onOpenSoundFx: () -> Unit,
) {
    val context = LocalContext.current
    var replayGainMode by remember { mutableStateOf(ReplayGainPreferences.mode(context)) }
    var channelBalancePercent by remember {
        mutableStateOf(ChannelBalancePreferences.balancePercent(context))
    }
    var usbMode by remember { mutableStateOf(UsbHybridPreferences.outputMode(context)) }
    val usbFacts by UsbRuntimeUiProjection.facts.collectAsState()
    val loudnessScan by loudnessScanPort.state.collectAsState()

    DisposableEffect(context) {
        val unregister = UsbHybridPreferences.registerChangeListener(context) { mode ->
            usbMode = mode
        }
        onDispose(unregister)
    }

    SettingsSectionTitle(stringResource(R.string.settings_audio_section_normalization))
    SettingsChoiceRow(
        title = "ReplayGain",
        modifier = settingsSearchAnchor("audio.replaygain"),
        subtitle = stringResource(R.string.settings_audio_replaygain_desc),
        choices = ReplayGainChoices,
        selectedValue = replayGainMode.ordinal,
        onSelect = { ordinal ->
            replayGainMode = ReplayGainMode.entries[ordinal]
            ReplayGainPreferences.setMode(context, replayGainMode)
        },
    )
    SettingsActionRow(
        title = stringResource(
            if (loudnessScan.running) {
                R.string.settings_audio_loudness_scanning
            } else {
                R.string.settings_audio_loudness_scan
            },
        ),
        modifier = settingsSearchAnchor("audio.loudness-scan"),
        subtitle = when {
            loudnessScan.running -> if (loudnessScan.currentTitle.isNotBlank()) {
                stringResource(
                    R.string.settings_audio_loudness_running_stats_with_title,
                    loudnessScan.progressLabel,
                    loudnessScan.currentTitle,
                    loudnessScan.succeeded,
                    loudnessScan.skipped,
                    loudnessScan.failed,
                )
            } else {
                stringResource(
                    R.string.settings_audio_loudness_running_stats,
                    loudnessScan.progressLabel,
                    loudnessScan.succeeded,
                    loudnessScan.skipped,
                    loudnessScan.failed,
                )
            }
            loudnessScan.total > 0 -> stringResource(
                R.string.settings_audio_loudness_last_stats,
                loudnessScan.succeeded,
                loudnessScan.skipped,
                loudnessScan.failed,
            )
            else -> stringResource(R.string.settings_audio_loudness_idle_desc)
        },
        onClick = {
            if (!loudnessScan.running) {
                loudnessScanPort.startLibraryScan(library, missingOnly = true)
            }
        },
    )

    SettingsSectionTitle(stringResource(R.string.settings_audio_section_channel))
    SettingsSliderRow(
        title = stringResource(R.string.settings_audio_channel_balance),
        modifier = settingsSearchAnchor("audio.channel-balance"),
        subtitle = stringResource(R.string.settings_audio_channel_balance_desc),
        value = channelBalancePercent,
        valueRange = ChannelBalancePreferences.MIN_PERCENT..ChannelBalancePreferences.MAX_PERCENT,
        suffix = "%",
        onValueChange = { value ->
            channelBalancePercent = value
            MicaEqualizerManager.setChannelBalancePercent(context, value)
        },
    )
    SettingsNavigationRow(
        title = stringResource(R.string.sound_fx_title),
        modifier = settingsSearchAnchor("audio.sound-fx"),
        subtitle = stringResource(R.string.settings_audio_sound_fx_desc),
        onClick = onOpenSoundFx,
    )

    SettingsSectionTitle(stringResource(R.string.settings_audio_section_playback))
    SettingsToggleRow(
        title = stringResource(R.string.settings_audio_auto_play_launch),
        modifier = settingsSearchAnchor("audio.auto-play-on-launch"),
        subtitle = stringResource(R.string.settings_audio_auto_play_launch_desc),
        checked = uiSettings.autoPlayOnLaunch,
        onCheckedChange = uiSettings::updateAutoPlayOnLaunch,
    )
    SettingsToggleRow(
        title = stringResource(R.string.settings_audio_focus),
        modifier = settingsSearchAnchor("audio.focus"),
        subtitle = stringResource(R.string.settings_audio_focus_desc),
        checked = uiSettings.audioFocusEnabled,
        onCheckedChange = { uiSettings.updateAudioFocusEnabled(it) },
    )

    SettingsSectionTitle(stringResource(R.string.settings_audio_section_usb))
    SettingsNavigationRow(
        title = stringResource(R.string.settings_detail_usb),
        modifier = settingsSearchAnchor("audio.usb-exclusive"),
        subtitle = UsbHybridSettingsPresentation.entrySummary(usbFacts, usbMode).asString(),
        onClick = onOpenUsbExclusive,
    )
}
