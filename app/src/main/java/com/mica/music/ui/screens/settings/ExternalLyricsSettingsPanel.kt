package com.mica.music.ui.screens.settings

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.AppUiSettings
import com.mica.music.data.ExternalLyricsColorMode
import com.mica.music.data.ExternalLyricsMode
import com.mica.music.data.ExternalLyricsVisibilityMode
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsPageAlignment
import com.mica.music.data.MAX_EXTERNAL_LYRICS_EFFECT_PERCENT
import com.mica.music.data.MAX_EXTERNAL_LYRICS_WIDTH_PERCENT
import com.mica.music.data.MAX_LYRICS_PAGE_FONT_SIZE_SP
import com.mica.music.data.MAX_STATUS_BAR_LYRICS_HORIZONTAL_OFFSET_DP
import com.mica.music.data.MAX_STATUS_BAR_LYRICS_TOP_OFFSET_DP
import com.mica.music.data.MIN_EXTERNAL_LYRICS_EFFECT_PERCENT
import com.mica.music.data.MIN_EXTERNAL_LYRICS_WIDTH_PERCENT
import com.mica.music.data.MIN_LYRICS_PAGE_FONT_SIZE_SP
import com.mica.music.data.MIN_STATUS_BAR_LYRICS_HORIZONTAL_OFFSET_DP
import com.mica.music.data.MIN_STATUS_BAR_LYRICS_TOP_OFFSET_DP
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsChoiceRow
import com.mica.music.ui.components.SettingsDropdownRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsSliderRow
import com.mica.music.ui.components.SettingsToggleRow
import com.mica.music.ui.overlay.AndroidExternalLyricsOverlayControl
import com.mica.music.ui.screens.settings.color.ExternalLyricsColorDialog

@Composable
internal fun ExternalLyricsSettingsPanel(
    uiSettings: AppUiSettings,
) {
    val context = LocalContext.current
    val overlayControl = remember(context) { AndroidExternalLyricsOverlayControl(context) }
    var showExternalLyricsColors by remember { mutableStateOf(false) }
    var showUnfilledColor by remember { mutableStateOf(false) }

    SettingsSectionTitle(stringResource(R.string.settings_ext_lyrics_section_output))

    SettingsChoiceRow(
        title = stringResource(R.string.settings_ext_lyrics_output),
        choices = ExternalLyricsModeChoices,
        selectedValue = uiSettings.externalLyricsMode.ordinal,
        onSelect = { ordinal ->
            val mode = ExternalLyricsMode.entries[ordinal]
            if (mode != ExternalLyricsMode.OFF && !overlayControl.canDrawOverlays()) {
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_ext_lyrics_overlay_permission_toast),
                    Toast.LENGTH_SHORT,
                ).show()
                overlayControl.openPermissionSettings()
            } else {
                uiSettings.updateExternalLyricsMode(mode)
                overlayControl.sync()
            }
        },
    )

    if (uiSettings.externalLyricsMode == ExternalLyricsMode.DESKTOP) {
        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_desktop_main_size),
            value = uiSettings.desktopLyricsOriginalFontSizeSp,
            valueRange = MIN_LYRICS_PAGE_FONT_SIZE_SP..MAX_LYRICS_PAGE_FONT_SIZE_SP,
            suffix = " sp",
            onValueChange = { uiSettings.updateDesktopLyricsOriginalFontSizeSp(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_desktop_sub_size),
            subtitle = stringResource(R.string.settings_ext_lyrics_desktop_sub_desc),
            value = uiSettings.desktopLyricsTranslationFontSizeSp,
            valueRange = MIN_LYRICS_PAGE_FONT_SIZE_SP..MAX_LYRICS_PAGE_FONT_SIZE_SP,
            suffix = " sp",
            onValueChange = { uiSettings.updateDesktopLyricsTranslationFontSizeSp(it) },
        )

        SettingsChoiceRow(
            title = stringResource(R.string.settings_ext_lyrics_desktop_content),
            subtitle = stringResource(R.string.settings_ext_lyrics_fallback_original),
            choices = ExternalLyricsBilingualDisplayChoices,
            selectedValue = uiSettings.desktopLyricsBilingualDisplayMode.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateDesktopLyricsBilingualDisplayMode(
                    LyricsBilingualDisplayMode.entries[ordinal],
                )
            },
        )

        SettingsToggleRow(
            title = stringResource(R.string.settings_ext_lyrics_desktop_word),
            subtitle = stringResource(R.string.settings_ext_lyrics_fallback_line),
            checked = uiSettings.desktopLyricsWordByWordEnabled,
            onCheckedChange = { uiSettings.updateDesktopLyricsWordByWordEnabled(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_desktop_width),
            subtitle = stringResource(R.string.settings_ext_lyrics_width_desc),
            value = uiSettings.desktopLyricsWidthPercent,
            valueRange = MIN_EXTERNAL_LYRICS_WIDTH_PERCENT..MAX_EXTERNAL_LYRICS_WIDTH_PERCENT,
            suffix = "%",
            onValueChange = {
                uiSettings.updateDesktopLyricsWidthPercent(it)
                overlayControl.refreshSettings()
            },
        )
    }

    if (uiSettings.externalLyricsMode == ExternalLyricsMode.STATUS_BAR) {
        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_status_main_size),
            value = uiSettings.statusBarLyricsOriginalFontSizeSp,
            valueRange = MIN_LYRICS_PAGE_FONT_SIZE_SP..MAX_LYRICS_PAGE_FONT_SIZE_SP,
            suffix = " sp",
            onValueChange = { uiSettings.updateStatusBarLyricsOriginalFontSizeSp(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_status_sub_size),
            value = uiSettings.statusBarLyricsTranslationFontSizeSp,
            valueRange = MIN_LYRICS_PAGE_FONT_SIZE_SP..MAX_LYRICS_PAGE_FONT_SIZE_SP,
            suffix = " sp",
            onValueChange = { uiSettings.updateStatusBarLyricsTranslationFontSizeSp(it) },
        )

        SettingsToggleRow(
            title = stringResource(R.string.settings_ext_lyrics_status_split),
            subtitle = stringResource(R.string.settings_ext_lyrics_status_split_desc),
            checked = uiSettings.statusBarLyricsSplitEnabled,
            onCheckedChange = { uiSettings.updateStatusBarLyricsSplitEnabled(it) },
        )

        SettingsChoiceRow(
            title = stringResource(R.string.settings_ext_lyrics_status_content),
            subtitle = stringResource(R.string.settings_ext_lyrics_fallback_original),
            choices = ExternalLyricsBilingualDisplayChoices,
            selectedValue = uiSettings.statusBarLyricsBilingualDisplayMode.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateStatusBarLyricsBilingualDisplayMode(
                    LyricsBilingualDisplayMode.entries[ordinal],
                )
            },
        )

        SettingsToggleRow(
            title = stringResource(R.string.settings_ext_lyrics_status_word),
            subtitle = stringResource(R.string.settings_ext_lyrics_fallback_line),
            checked = uiSettings.statusBarLyricsWordByWordEnabled,
            onCheckedChange = { uiSettings.updateStatusBarLyricsWordByWordEnabled(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_status_vertical),
            subtitle = stringResource(R.string.settings_ext_lyrics_status_vertical_desc),
            value = uiSettings.statusBarLyricsTopOffsetDp,
            valueRange = MIN_STATUS_BAR_LYRICS_TOP_OFFSET_DP..MAX_STATUS_BAR_LYRICS_TOP_OFFSET_DP,
            suffix = " dp",
            onValueChange = {
                uiSettings.updateStatusBarLyricsTopOffsetDp(it)
                overlayControl.refreshPosition()
            },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_status_horizontal),
            subtitle = stringResource(R.string.settings_ext_lyrics_status_horizontal_desc),
            value = uiSettings.statusBarLyricsHorizontalOffsetDp,
            valueRange = MIN_STATUS_BAR_LYRICS_HORIZONTAL_OFFSET_DP..MAX_STATUS_BAR_LYRICS_HORIZONTAL_OFFSET_DP,
            suffix = " dp",
            onValueChange = {
                uiSettings.updateStatusBarLyricsHorizontalOffsetDp(it)
                overlayControl.refreshPosition()
            },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_status_width),
            subtitle = stringResource(R.string.settings_ext_lyrics_width_desc),
            value = uiSettings.statusBarLyricsWidthPercent,
            valueRange = MIN_EXTERNAL_LYRICS_WIDTH_PERCENT..MAX_EXTERNAL_LYRICS_WIDTH_PERCENT,
            suffix = "%",
            onValueChange = { uiSettings.updateStatusBarLyricsWidthPercent(it) },
        )

        SettingsChoiceRow(
            title = stringResource(R.string.settings_ext_lyrics_status_align),
            choices = StatusBarLyricsTextAlignmentChoices,
            selectedValue = uiSettings.statusBarLyricsTextAlignment.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateStatusBarLyricsTextAlignment(
                    LyricsPageAlignment.entries[ordinal],
                )
            },
        )
    }

    if (uiSettings.externalLyricsMode != ExternalLyricsMode.OFF) {
        SettingsSectionTitle(stringResource(R.string.settings_ext_lyrics_section_style))

        SettingsChoiceRow(
            title = stringResource(R.string.settings_ext_lyrics_visibility),
            subtitle = stringResource(R.string.settings_ext_lyrics_visibility_desc),
            choices = ExternalLyricsVisibilityChoices,
            selectedValue = uiSettings.externalLyricsVisibilityMode.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateExternalLyricsVisibilityMode(
                    ExternalLyricsVisibilityMode.entries[ordinal],
                )
            },
        )

        SettingsChoiceRow(
            title = stringResource(R.string.settings_color_filled_title),
            subtitle = stringResource(R.string.settings_ext_lyrics_filled_color_desc),
            choices = ExternalLyricsColorModeChoices,
            selectedValue = uiSettings.externalLyricsColorMode.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateExternalLyricsColorMode(ExternalLyricsColorMode.entries[ordinal])
            },
        )

        if (uiSettings.externalLyricsColorMode == ExternalLyricsColorMode.GRADIENT) {
            SettingsDropdownRow(
                title = stringResource(R.string.settings_ext_lyrics_gradient_count),
                choices = ExternalLyricsColorCountChoices,
                selectedValue = uiSettings.externalLyricsColorCount,
                onSelect = { uiSettings.updateExternalLyricsColorCount(it) },
            )

            SettingsDropdownRow(
                title = stringResource(R.string.settings_ext_lyrics_gradient_angle),
                choices = ExternalLyricsGradientAngleChoices,
                selectedValue = uiSettings.externalLyricsGradientAngleDegrees,
                onSelect = { uiSettings.updateExternalLyricsGradientAngleDegrees(it) },
            )
        }

        SettingsActionRow(
            title = stringResource(R.string.settings_ext_lyrics_edit_filled),
            subtitle = stringResource(
                R.string.settings_ext_lyrics_current_value,
                uiSettings.externalLyricsColors.take(uiSettings.externalLyricsColorCount).joinToString { formatExternalLyricsHex(it) },
            ),
            onClick = { showExternalLyricsColors = true },
        )

        if (showExternalLyricsColors) {
            ExternalLyricsColorDialog(
                initialColors = uiSettings.externalLyricsColors,
                colorCount = if (uiSettings.externalLyricsColorMode == ExternalLyricsColorMode.SINGLE) {
                    1
                } else {
                    uiSettings.externalLyricsColorCount
                },
                onDismiss = { showExternalLyricsColors = false },
                onConfirm = { colors ->
                    uiSettings.updateExternalLyricsColors(colors)
                    showExternalLyricsColors = false
                },
            )
        }

        SettingsToggleRow(
            title = stringResource(R.string.settings_ext_lyrics_custom_unfilled),
            subtitle = stringResource(
                R.string.settings_ext_lyrics_custom_unfilled_desc,
                uiSettings.externalLyricsUnfilledOpacityPercent,
            ),
            checked = uiSettings.externalLyricsUnfilledColorArgb != null,
            onCheckedChange = { enabled ->
                uiSettings.updateExternalLyricsUnfilledColorArgb(
                    if (enabled) uiSettings.externalLyricsColors.first() else null,
                )
            },
        )

        uiSettings.externalLyricsUnfilledColorArgb?.let { unfilledColor ->
            SettingsActionRow(
                title = stringResource(R.string.settings_ext_lyrics_edit_unfilled),
                subtitle = stringResource(
                    R.string.settings_ext_lyrics_unfilled_current_desc,
                    formatExternalLyricsHex(unfilledColor),
                    uiSettings.externalLyricsUnfilledOpacityPercent,
                ),
                onClick = { showUnfilledColor = true },
            )

            if (showUnfilledColor) {
                var opacityPercent by remember {
                    mutableIntStateOf(uiSettings.externalLyricsUnfilledOpacityPercent)
                }
                ExternalLyricsColorDialog(
                    title = stringResource(R.string.settings_ext_lyrics_unfilled_title),
                    initialColors = listOf(unfilledColor),
                    colorCount = 1,
                    onDismiss = { showUnfilledColor = false },
                    onConfirm = { colors ->
                        uiSettings.updateExternalLyricsUnfilledColorAndOpacity(colors.first(), opacityPercent)
                        showUnfilledColor = false
                    },
                    contentAfterColors = {
                        SettingsSliderRow(
                            title = stringResource(R.string.settings_ext_lyrics_unfilled_opacity),
                            subtitle = stringResource(R.string.settings_ext_lyrics_unfilled_opacity_desc),
                            value = opacityPercent,
                            valueRange = MIN_EXTERNAL_LYRICS_EFFECT_PERCENT..MAX_EXTERNAL_LYRICS_EFFECT_PERCENT,
                            suffix = "%",
                            onValueChange = { opacityPercent = it },
                        )
                    },
                )
            }
        }

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_filled_opacity),
            subtitle = stringResource(R.string.settings_ext_lyrics_filled_opacity_desc),
            value = uiSettings.externalLyricsOpacityPercent,
            valueRange = MIN_EXTERNAL_LYRICS_EFFECT_PERCENT..MAX_EXTERNAL_LYRICS_EFFECT_PERCENT,
            suffix = "%",
            onValueChange = { uiSettings.updateExternalLyricsOpacityPercent(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_shadow),
            value = uiSettings.externalLyricsShadowStrengthPercent,
            valueRange = MIN_EXTERNAL_LYRICS_EFFECT_PERCENT..MAX_EXTERNAL_LYRICS_EFFECT_PERCENT,
            suffix = "%",
            onValueChange = { uiSettings.updateExternalLyricsShadowStrengthPercent(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_ext_lyrics_glow),
            value = uiSettings.externalLyricsGlowStrengthPercent,
            valueRange = MIN_EXTERNAL_LYRICS_EFFECT_PERCENT..MAX_EXTERNAL_LYRICS_EFFECT_PERCENT,
            suffix = "%",
            onValueChange = { uiSettings.updateExternalLyricsGlowStrengthPercent(it) },
        )
    }
}

private fun formatExternalLyricsHex(colorArgb: Int): String =
    "#" + Integer.toUnsignedString(colorArgb, 16).padStart(8, '0').uppercase()
