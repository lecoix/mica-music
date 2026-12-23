package com.mica.music.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.AppAccentColor
import com.mica.music.data.AppLauncherIcon
import com.mica.music.data.AppThemeMode
import com.mica.music.data.AppUiSettings
import com.mica.music.data.MiniPlayerStyle
import com.mica.music.data.MiniPlayerSwipeAction
import com.mica.music.data.PlaylistSidebarStyle
import com.mica.music.data.StatusBarVisibilityMode
import com.mica.music.ui.components.SettingsNavigationRow
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsChoiceRow
import com.mica.music.ui.components.SettingsPairedDropdownRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsSliderRow
import com.mica.music.ui.screens.settings.color.formatAccentHex
import com.mica.music.ui.system.LauncherIconController
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaPreset
import kotlinx.coroutines.launch

@Composable
internal fun AppearanceSettingsPanel(
    uiSettings: AppUiSettings,
    onShowCustomAccentDialog: () -> Unit,
    onShowCustomMicaDialog: () -> Unit,
    onOpenWallpaper: () -> Unit,
    onOpenMiniPlayer: () -> Unit,
) {
    SettingsSectionTitle(stringResource(R.string.settings_appearance_section_theme))

    SettingsChoiceRow(
        title = stringResource(R.string.settings_appearance_theme),
        modifier = settingsSearchAnchor("appearance.theme"),
        choices = ThemeChoices,
        selectedValue = uiSettings.themeMode.ordinal,
        onSelect = { ordinal ->
            val mode = AppThemeMode.entries[ordinal]
            uiSettings.updateThemeMode(mode)
        },
    )

    SettingsChoiceRow(
        title = stringResource(R.string.settings_appearance_accent),
        modifier = settingsSearchAnchor("appearance.accent"),
        subtitle = if (uiSettings.accentColor == AppAccentColor.CUSTOM) {
            stringResource(R.string.settings_appearance_custom_value, formatAccentHex(uiSettings.customAccentColorArgb))
        } else {
            stringResource(R.string.settings_appearance_dynamic_accent_desc)
        },
        choices = AccentColorChoices,
        selectedValue = uiSettings.accentColor.ordinal,
        onSelect = { ordinal ->
            val accent = AppAccentColor.entries[ordinal]
            if (accent == AppAccentColor.CUSTOM) {
                onShowCustomAccentDialog()
            } else {
                uiSettings.updateAccentColor(accent)
            }
        },
    )

    LauncherIconSettingRow()

    SettingsChoiceRow(
        title = stringResource(R.string.settings_appearance_mica_bg),
        modifier = settingsSearchAnchor("appearance.mica-background"),
        subtitle = when {
            uiSettings.micaBackgroundPreset == MicaPreset.CUSTOM && uiSettings.customMicaSingleColor -> {
                stringResource(R.string.settings_appearance_custom_value, formatAccentHex(uiSettings.customMicaStartArgb))
            }
            uiSettings.micaBackgroundPreset == MicaPreset.CUSTOM -> {
                stringResource(
                    R.string.settings_appearance_custom_gradient,
                    formatAccentHex(uiSettings.customMicaStartArgb),
                    formatAccentHex(uiSettings.customMicaEndArgb),
                )
            }
            else -> stringResource(R.string.settings_appearance_mica_bg_desc)
        },
        choices = MicaBackgroundChoices,
        selectedValue = uiSettings.micaBackgroundPreset.ordinal,
        onSelect = { ordinal ->
            val preset = MicaPreset.entries[ordinal]
            if (preset == MicaPreset.CUSTOM) {
                onShowCustomMicaDialog()
            } else {
                uiSettings.updateMicaBackgroundPreset(preset)
            }
        },
    )

    SettingsNavigationRow(
        title = stringResource(R.string.settings_detail_wallpaper),
        subtitle = stringResource(
            if (uiSettings.customWallpaperPath == null) R.string.settings_appearance_wallpaper_default
            else R.string.settings_appearance_wallpaper_custom_summary,
        ),
        onClick = onOpenWallpaper,
    )

    SettingsChoiceRow(
        title = stringResource(R.string.settings_appearance_sidebar_playlists),
        modifier = settingsSearchAnchor("appearance.playlist-sidebar-style"),
        subtitle = stringResource(R.string.settings_appearance_sidebar_playlists_desc),
        choices = PlaylistSidebarStyleChoices,
        selectedValue = uiSettings.playlistSidebarStyle.ordinal,
        onSelect = { ordinal ->
            uiSettings.updatePlaylistSidebarStyle(PlaylistSidebarStyle.entries[ordinal])
        },
    )

    SettingsChoiceRow(
        title = stringResource(R.string.settings_appearance_hide_status_bar),
        modifier = settingsSearchAnchor("appearance.hide-status-bar"),
        subtitle = stringResource(R.string.settings_appearance_hide_status_bar_desc),
        choices = StatusBarVisibilityModeChoices,
        selectedValue = uiSettings.statusBarVisibilityMode.ordinal,
        onSelect = { ordinal ->
            uiSettings.updateStatusBarVisibilityMode(StatusBarVisibilityMode.entries[ordinal])
        },
    )

    SettingsNavigationRow(
        title = stringResource(R.string.settings_detail_mini_player),
        subtitle = stringResource(
            R.string.settings_appearance_mini_player_summary,
            stringResource(uiSettings.miniPlayerStyle.settingsLabelRes),
        ),
        onClick = onOpenMiniPlayer,
    )
}

@Composable
private fun LauncherIconSettingRow() {
    val context = LocalContext.current
    var currentIcon by remember { mutableStateOf(LauncherIconController.current(context)) }
    var pendingIcon by remember { mutableStateOf<AppLauncherIcon?>(null) }

    SettingsChoiceRow(
        title = stringResource(R.string.settings_appearance_app_icon),
        modifier = settingsSearchAnchor("appearance.launcher-icon"),
        subtitle = stringResource(R.string.settings_appearance_app_icon_desc),
        choices = LauncherIconChoices,
        selectedValue = currentIcon.ordinal,
        onSelect = { ordinal ->
            val icon = AppLauncherIcon.entries[ordinal]
            if (icon != currentIcon) pendingIcon = icon
        },
    )

    pendingIcon?.let { icon ->
        AlertDialog(
            onDismissRequest = { pendingIcon = null },
            shape = RectangleShape,
            title = {
                Text(
                    stringResource(
                        R.string.settings_appearance_icon_dialog_title,
                        stringResource(icon.settingsLabelRes),
                    ),
                )
            },
            text = {
                Text(stringResource(R.string.settings_appearance_icon_dialog_body))
            },
            dismissButton = {
                TextButton(onClick = { pendingIcon = null }) { Text(stringResource(R.string.action_cancel)) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        LauncherIconController.apply(context, icon)
                        currentIcon = LauncherIconController.current(context)
                        pendingIcon = null
                    },
                ) { Text(stringResource(R.string.settings_action_change)) }
            },
        )
    }
}

@Composable
internal fun WallpaperSettingsPanel(
    uiSettings: AppUiSettings,
    onShowCustomWallpaperCrop: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = uiSettings.prepareCustomWallpaper(uri)
            if (result.applied) {
                onShowCustomWallpaperCrop()
            }
            if (result.message.isNotEmpty()) {
                Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    SettingsActionRow(
        title = stringResource(R.string.settings_wallpaper_custom_title),
        modifier = settingsSearchAnchor("appearance.wallpaper"),
        subtitle = stringResource(
            if (uiSettings.customWallpaperPath == null) R.string.settings_wallpaper_pick_and_crop
            else R.string.settings_wallpaper_enabled_desc,
        ),
        onClick = {
            wallpaperPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
    )

    if (uiSettings.customWallpaperPath != null) {
        SettingsSliderRow(
            title = stringResource(R.string.settings_wallpaper_overlay_title),
            modifier = settingsSearchAnchor("appearance.wallpaper-overlay"),
            subtitle = stringResource(R.string.settings_wallpaper_overlay_desc),
            value = uiSettings.customWallpaperOverlayPercent,
            valueRange = 0..100,
            suffix = "%",
            onValueChange = uiSettings::updateCustomWallpaperOverlayPercent,
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_wallpaper_blur_title),
            modifier = settingsSearchAnchor("appearance.wallpaper-blur"),
            subtitle = stringResource(R.string.settings_wallpaper_blur_desc),
            value = uiSettings.customWallpaperBlurDp,
            valueRange = 0..32,
            suffix = "dp",
            onValueChange = uiSettings::updateCustomWallpaperBlurDp,
        )

        SettingsActionRow(
            title = stringResource(R.string.settings_wallpaper_crop_title),
            modifier = settingsSearchAnchor("appearance.wallpaper-crop"),
            subtitle = stringResource(R.string.settings_wallpaper_crop_desc),
            onClick = onShowCustomWallpaperCrop,
        )
    }

    SettingsActionRow(
        title = stringResource(R.string.settings_wallpaper_restore_title),
        modifier = settingsSearchAnchor("appearance.restore-wallpaper"),
        enabled = uiSettings.customWallpaperPath != null,
        onClick = {
            scope.launch {
                uiSettings.clearCustomWallpaper()
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_wallpaper_restored_toast),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
    )

}

@Composable
internal fun MiniPlayerSettingsPanel(uiSettings: AppUiSettings) {
    Spacer(Modifier.height(HifiSpacing.lg))

    SettingsSectionTitle(stringResource(R.string.settings_index_sec_mini_player))

    SettingsChoiceRow(
        title = stringResource(R.string.settings_detail_mini_player),
        modifier = settingsSearchAnchor("appearance.mini-player-style"),
        choices = MiniPlayerStyleChoices,
        selectedValue = uiSettings.miniPlayerStyle.ordinal,
        onSelect = { ordinal ->
            uiSettings.updateMiniPlayerStyle(MiniPlayerStyle.entries[ordinal])
        },
    )

    val miniLyricsMode = when {
        !uiSettings.miniPlayerLyricsEnabled -> 0
        uiSettings.miniPlayerWordLyricsEnabled -> 2
        else -> 1
    }
    SettingsChoiceRow(
        title = stringResource(R.string.settings_mini_player_lyrics_title),
        modifier = settingsSearchAnchor("appearance.mini-player-lyrics"),
        subtitle = if (miniLyricsMode == 2) stringResource(R.string.settings_lyrics_word_fallback_desc) else null,
        choices = MiniPlayerLyricsModeChoices,
        selectedValue = miniLyricsMode,
        onSelect = { mode ->
            uiSettings.updateMiniPlayerLyricsEnabled(mode != 0)
            uiSettings.updateMiniPlayerWordLyricsEnabled(mode == 2)
        },
    )

    val effectiveLeftSwipeAction = if (uiSettings.miniPlayerSwipeEnabled) {
        uiSettings.miniPlayerLeftSwipeAction
    } else {
        MiniPlayerSwipeAction.NONE
    }
    val effectiveRightSwipeAction = if (uiSettings.miniPlayerSwipeEnabled) {
        uiSettings.miniPlayerRightSwipeAction
    } else {
        MiniPlayerSwipeAction.NONE
    }
    fun updateSwipeAction(isLeft: Boolean, action: MiniPlayerSwipeAction) {
        val nextLeft = if (isLeft) action else effectiveLeftSwipeAction
        val nextRight = if (isLeft) effectiveRightSwipeAction else action
        uiSettings.updateMiniPlayerLeftSwipeAction(nextLeft)
        uiSettings.updateMiniPlayerRightSwipeAction(nextRight)
        uiSettings.updateMiniPlayerSwipeEnabled(
            nextLeft != MiniPlayerSwipeAction.NONE || nextRight != MiniPlayerSwipeAction.NONE,
        )
    }
    SettingsPairedDropdownRow(
        title = stringResource(R.string.settings_mini_player_swipe_title),
        modifier = settingsSearchAnchor("appearance.mini-player-swipe"),
        choices = MiniPlayerSwipeActionChoices,
        leftTitle = stringResource(R.string.settings_mini_player_swipe_left),
        leftSelectedValue = effectiveLeftSwipeAction.ordinal,
        onLeftSelect = { ordinal ->
            updateSwipeAction(
                isLeft = true,
                action = MiniPlayerSwipeAction.entries[ordinal],
            )
        },
        rightTitle = stringResource(R.string.settings_mini_player_swipe_right),
        rightSelectedValue = effectiveRightSwipeAction.ordinal,
        onRightSelect = { ordinal ->
            updateSwipeAction(
                isLeft = false,
                action = MiniPlayerSwipeAction.entries[ordinal],
            )
        },
    )
}
