package com.mica.music.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.preferences.AudioOffloadDisabledReason
import com.mica.music.data.preferences.AudioOffloadPreferenceState
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsNavigationRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsTipRow
import com.mica.music.ui.components.SettingsToggleRow
import com.mica.music.util.DiagnosticDetailConfig

@Composable
internal fun DiagnosticsSettingsPanel(
    hasSongs: Boolean,
    audioOffloadState: AudioOffloadPreferenceState,
    onAudioOffloadChanged: (Boolean) -> Unit,
    detailedDiagnostics: DiagnosticDetailConfig,
    onDetailedDiagnosticsChanged: (DiagnosticDetailConfig) -> Unit,
    onOpenMetadataDebug: () -> Unit,
    onOpenSpatialAudio: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    SettingsSectionTitle(stringResource(R.string.settings_cat_diagnostics_title))

    SettingsToggleRow(
        title = stringResource(R.string.settings_diag_offload),
        modifier = settingsSearchAnchor("diagnostics.audio-offload"),
        subtitle = stringResource(
            when (audioOffloadState.disabledReason) {
                AudioOffloadDisabledReason.BUILT_IN_DENYLIST -> R.string.settings_diag_offload_denylist
                AudioOffloadDisabledReason.VERIFIED_RUNTIME_FAILURE -> R.string.settings_diag_offload_failure
                null -> if (audioOffloadState.enabled) {
                    R.string.settings_diag_offload_enabled
                } else {
                    R.string.settings_diag_offload_disabled
                }
            },
        ),
        checked = audioOffloadState.enabled,
        onCheckedChange = onAudioOffloadChanged,
    )
    SettingsTipRow(stringResource(R.string.settings_diag_offload_tip))

    SettingsSectionTitle(stringResource(R.string.settings_diag_section_detailed))
    SettingsToggleRow(
        title = stringResource(R.string.settings_diag_detailed_master),
        modifier = settingsSearchAnchor("diagnostics.detailed"),
        subtitle = stringResource(R.string.settings_diag_detailed_master_desc),
        checked = detailedDiagnostics.enabled,
        onCheckedChange = { onDetailedDiagnosticsChanged(detailedDiagnostics.copy(enabled = it)) },
    )
    if (detailedDiagnostics.enabled) {
        SettingsToggleRow(
            title = stringResource(R.string.settings_cat_library_title),
            subtitle = stringResource(R.string.settings_diag_domain_library_desc),
            checked = detailedDiagnostics.libraryScan,
            onCheckedChange = { onDetailedDiagnosticsChanged(detailedDiagnostics.copy(libraryScan = it)) },
        )
        SettingsToggleRow(
            title = stringResource(R.string.settings_diag_domain_playback),
            subtitle = stringResource(R.string.settings_diag_domain_playback_desc),
            checked = detailedDiagnostics.playbackMedia,
            onCheckedChange = { onDetailedDiagnosticsChanged(detailedDiagnostics.copy(playbackMedia = it)) },
        )
        SettingsToggleRow(
            title = stringResource(R.string.settings_diag_domain_audio),
            subtitle = stringResource(R.string.settings_diag_domain_audio_desc),
            checked = detailedDiagnostics.audioPipeline,
            onCheckedChange = { onDetailedDiagnosticsChanged(detailedDiagnostics.copy(audioPipeline = it)) },
        )
        SettingsToggleRow(
            title = stringResource(R.string.settings_diag_domain_usb),
            subtitle = stringResource(R.string.settings_diag_domain_usb_desc),
            checked = detailedDiagnostics.usbDevice,
            onCheckedChange = { onDetailedDiagnosticsChanged(detailedDiagnostics.copy(usbDevice = it)) },
        )
        SettingsToggleRow(
            title = stringResource(R.string.settings_diag_domain_ui),
            subtitle = stringResource(R.string.settings_diag_domain_ui_desc),
            checked = detailedDiagnostics.uiRendering,
            onCheckedChange = { onDetailedDiagnosticsChanged(detailedDiagnostics.copy(uiRendering = it)) },
        )
    }

    SettingsActionRow(
        title = stringResource(R.string.metadata_debug_title),
        modifier = settingsSearchAnchor("diagnostics.metadata"),
        subtitle = stringResource(R.string.settings_diag_metadata_desc),
        onClick = onOpenMetadataDebug,
        enabled = hasSongs,
    )

    SettingsNavigationRow(
        title = stringResource(R.string.settings_diag_spatial_audio),
        modifier = settingsSearchAnchor("diagnostics.spatial-audio"),
        subtitle = stringResource(R.string.settings_diag_spatial_audio_desc),
        onClick = onOpenSpatialAudio,
    )

    SettingsActionRow(
        title = stringResource(R.string.settings_diag_app_settings),
        modifier = settingsSearchAnchor("diagnostics.app-settings"),
        onClick = onOpenAppSettings,
    )
}
