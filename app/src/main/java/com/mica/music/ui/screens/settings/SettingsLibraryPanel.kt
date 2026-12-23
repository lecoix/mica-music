package com.mica.music.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.ArtistSplitConfig
import com.mica.music.data.MusicLibrary
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsChoiceRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsToggleRow

@Composable
internal fun LibraryScanSettingsPanel(
    library: MusicLibrary,
    excludedDirectories: List<String>,
    minDurationSec: Int,
    deepProbe: Boolean,
    artistSplitConfig: ArtistSplitConfig,
    remoteLibrarySidebarEnabled: Boolean,
    onChooseLibraryFolder: () -> Unit,
    onRescan: () -> Unit,
    onScanAllMusic: () -> Unit,
    onDeepProbeChange: (Boolean) -> Unit,
    onEditExcludedDirectories: () -> Unit,
    onMinDurationSelected: (Int) -> Unit,
    onEditArtistSplit: () -> Unit,
    onRemoteLibrarySidebarEnabledChange: (Boolean) -> Unit,
    onOpenRemoteMusic: () -> Unit,
) {
    SettingsSectionTitle(stringResource(R.string.settings_index_sec_library_source))

    SettingsToggleRow(
        title = stringResource(R.string.settings_library_remote_sidebar),
        modifier = settingsSearchAnchor("library.remote-sidebar"),
        subtitle = stringResource(R.string.settings_library_remote_sidebar_desc),
        checked = remoteLibrarySidebarEnabled,
        onCheckedChange = onRemoteLibrarySidebarEnabledChange,
    )

    SettingsActionRow(
        title = stringResource(R.string.settings_detail_remote),
        modifier = settingsSearchAnchor("library.remote"),
        subtitle = "Navidrome / OpenSubsonic, Emby, WebDAV, SMB",
        onClick = onOpenRemoteMusic,
        enabled = !library.isUserVisibleScanning,
    )

    SettingsSectionTitle(stringResource(R.string.settings_library_section_local))

    SettingsActionRow(
        title = stringResource(R.string.settings_library_folders),
        modifier = settingsSearchAnchor("library.folder"),
        subtitle = library.scanLibraryFolderLabel?.let { label ->
            if (library.libraryFolderLabel != null && library.libraryFolderLabel != label) {
                stringResource(R.string.settings_library_folders_pending, label, library.libraryFolderLabel!!)
            } else {
                stringResource(R.string.settings_library_folders_current, label)
            }
        } ?: stringResource(R.string.settings_library_folders_empty),
        onClick = onChooseLibraryFolder,
        enabled = !library.isUserVisibleScanning,
    )

    SettingsActionRow(
        title = stringResource(R.string.settings_library_rescan),
        modifier = settingsSearchAnchor("library.rescan"),
        subtitle = when {
            library.isUserVisibleScanning -> library.scanProgressLabel ?: stringResource(R.string.settings_library_scanning)
            library.hasLibraryFolder() && !library.hasAudioReadPermission() ->
                stringResource(R.string.settings_library_will_scan, library.scanLibraryFolderLabel.orEmpty())
            !library.hasAudioReadPermission() && !library.hasLibraryFolder() ->
                stringResource(R.string.settings_library_need_permission)
            library.lastScanAtMs == null -> stringResource(R.string.settings_library_never_scanned)
            else -> stringResource(
                R.string.settings_library_scan_stats,
                pluralStringResource(R.plurals.track_count_short, library.songs.size, library.songs.size),
                library.totalSizeMb,
            )
        },
        onClick = onRescan,
        enabled = !library.isUserVisibleScanning,
    )

    SettingsActionRow(
        title = stringResource(R.string.settings_library_scan_system),
        modifier = settingsSearchAnchor("library.scan-all"),
        subtitle = stringResource(R.string.settings_library_scan_system_desc),
        onClick = onScanAllMusic,
        enabled = !library.isUserVisibleScanning,
    )

    SettingsActionRow(
        title = stringResource(R.string.settings_library_excluded),
        modifier = settingsSearchAnchor("library.excluded-directories"),
        subtitle = if (excludedDirectories.isEmpty()) {
            stringResource(R.string.settings_library_excluded_empty)
        } else {
            stringResource(R.string.settings_library_excluded_count, excludedDirectories.size)
        },
        onClick = onEditExcludedDirectories,
        enabled = !library.isUserVisibleScanning &&
            (library.songs.isNotEmpty() || excludedDirectories.isNotEmpty()),
    )

    SettingsChoiceRow(
        title = stringResource(R.string.settings_library_min_duration),
        modifier = settingsSearchAnchor("library.min-duration"),
        subtitle = stringResource(R.string.settings_library_min_duration_desc),
        choices = DurationChoices,
        selectedValue = minDurationSec,
        onSelect = onMinDurationSelected,
    )

    SettingsSectionTitle(stringResource(R.string.settings_library_section_scan_behavior))

    SettingsToggleRow(
        title = stringResource(R.string.settings_library_deep_probe),
        modifier = settingsSearchAnchor("library.deep-probe"),
        subtitle = stringResource(R.string.settings_library_deep_probe_desc),
        checked = deepProbe,
        onCheckedChange = onDeepProbeChange,
    )

    SettingsSectionTitle(stringResource(R.string.settings_index_sec_artists))

    SettingsActionRow(
        title = stringResource(R.string.settings_library_artist_split),
        modifier = settingsSearchAnchor("library.artist-split"),
        subtitle = stringResource(
            R.string.settings_library_artist_split_desc,
            artistSplitConfig.enabledSeparators.size,
            artistSplitConfig.whitelist.size,
        ),
        onClick = onEditArtistSplit,
    )
}
