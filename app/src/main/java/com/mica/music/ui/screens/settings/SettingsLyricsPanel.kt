package com.mica.music.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.AppFontImporter
import com.mica.music.data.AppFontSelection
import com.mica.music.data.AppFontSource
import com.mica.music.data.AppLetterSealImporter
import com.mica.music.data.AppUiSettings
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsPageAlignment
import com.mica.music.data.LyricsPageTheme
import com.mica.music.data.LyricsWordAnimationPreset
import com.mica.music.data.MAX_LYRICS_PAGE_FONT_SIZE_SP
import com.mica.music.data.MAX_LYRICS_PAGE_LINE_SPACING_DP
import com.mica.music.data.MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.MIN_LYRICS_PAGE_FONT_SIZE_SP
import com.mica.music.data.MIN_LYRICS_PAGE_LINE_SPACING_DP
import com.mica.music.data.MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT
import com.mica.music.data.PlaybackContentColorMode
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsChoiceRow
import com.mica.music.ui.components.SettingsDropdownRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsSliderRow
import com.mica.music.ui.components.LyricsOffsetSheet
import com.mica.music.ui.components.formatLyricsOffset
import com.mica.music.ui.components.SettingsToggleRow
import com.mica.music.ui.theme.HifiSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LyricsSettingsPanel(
    uiSettings: AppUiSettings,
    onOpenExternalLyrics: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showGlobalLyricsOffset by remember { mutableStateOf(false) }
    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                AppFontImporter.importLyricFont(context, uri)
            }
            result.selection?.let(uiSettings::updateLyricFont)
            Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
        }
    }
    val sealImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                AppLetterSealImporter.importSeal(context, uri)
            }
            result.path?.let(uiSettings::updateLetterSealCustomImagePath)
            Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
        }
    }

    SettingsSectionTitle(stringResource(R.string.settings_index_sec_theme))

    SettingsChoiceRow(
        title = stringResource(R.string.settings_lyrics_page_theme),
        modifier = settingsSearchAnchor("lyrics.theme"),
        subtitle = stringResource(R.string.settings_lyrics_page_theme_desc),
        choices = LyricsPageThemeChoices,
        selectedValue = uiSettings.lyricsPageTheme.ordinal,
        onSelect = { ordinal ->
            uiSettings.updateLyricsPageTheme(LyricsPageTheme.entries[ordinal])
        },
    )

    val lyricsPriorityChoices = LyricsPriorityChoices
    SettingsDropdownRow(
        title = stringResource(R.string.settings_lyrics_priority),
        modifier = settingsSearchAnchor("lyrics.priority"),
        subtitle = stringResource(R.string.settings_lyrics_priority_desc),
        choices = lyricsPriorityChoices.mapIndexed { index, (_, label) -> index to label },
        selectedValue = lyricsPriorityChoices.indexOfFirst {
            it.first == uiSettings.lyricsSlotPriority
        }.coerceAtLeast(0),
        onSelect = { index ->
            lyricsPriorityChoices.getOrNull(index)?.first?.let(uiSettings::updateLyricsSlotPriority)
        },
    )

    if (uiSettings.lyricsPageTheme == LyricsPageTheme.LETTER) {
        Spacer(Modifier.height(HifiSpacing.lg))
        SettingsSectionTitle(stringResource(R.string.settings_lyrics_section_seal))

        SettingsActionRow(
            title = stringResource(R.string.settings_lyrics_seal_image),
            modifier = settingsSearchAnchor("lyrics.letter-seal-image"),
            subtitle = stringResource(
                if (uiSettings.letterSealCustomImagePath == null) R.string.settings_lyrics_seal_default_desc
                else R.string.settings_lyrics_seal_custom_desc,
            ),
            onClick = {
                sealImagePicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
        )

        SettingsActionRow(
            title = stringResource(R.string.settings_lyrics_seal_restore),
            modifier = settingsSearchAnchor("lyrics.letter-seal-restore"),
            subtitle = stringResource(R.string.settings_lyrics_seal_restore_desc),
            enabled = uiSettings.letterSealCustomImagePath != null,
            onClick = {
                AppLetterSealImporter.clearSeal(context)
                uiSettings.updateLetterSealCustomImagePath(null)
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_lyrics_seal_restored_toast),
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )

        SettingsDropdownRow(
            title = stringResource(R.string.settings_lyrics_seal_size),
            modifier = settingsSearchAnchor("lyrics.letter-seal-size"),
            choices = LetterSealSizeChoices,
            selectedValue = uiSettings.letterSealSizeDp,
            onSelect = uiSettings::updateLetterSealSizeDp,
        )

        SettingsDropdownRow(
            title = stringResource(R.string.settings_lyrics_seal_opacity),
            modifier = settingsSearchAnchor("lyrics.letter-seal-opacity"),
            choices = LetterSealOpacityChoices,
            selectedValue = uiSettings.letterSealOpacityPercent,
            onSelect = uiSettings::updateLetterSealOpacityPercent,
        )

        SettingsDropdownRow(
            title = stringResource(R.string.settings_lyrics_seal_rotation),
            modifier = settingsSearchAnchor("lyrics.letter-seal-rotation"),
            choices = LetterSealRotationChoices,
            selectedValue = uiSettings.letterSealRotationDegrees,
            onSelect = uiSettings::updateLetterSealRotationDegrees,
        )
    }

    Spacer(Modifier.height(HifiSpacing.lg))

    SettingsSectionTitle(stringResource(R.string.settings_lyrics_section_general))

    SettingsActionRow(
        title = stringResource(R.string.settings_lyrics_global_offset),
        modifier = settingsSearchAnchor("lyrics.global-offset"),
        subtitle = stringResource(
            R.string.settings_lyrics_global_offset_desc,
            formatLyricsOffset(context, uiSettings.globalLyricsOffsetMs),
        ),
        onClick = { showGlobalLyricsOffset = true },
    )

    SettingsToggleRow(
        title = stringResource(R.string.settings_lyrics_auto_split),
        modifier = settingsSearchAnchor("lyrics.split"),
        subtitle = stringResource(R.string.settings_lyrics_auto_split_desc),
        checked = uiSettings.lyricSplitEnabled,
        onCheckedChange = uiSettings::updateLyricSplitEnabled,
    )
    SettingsChoiceRow(
        title = stringResource(R.string.settings_lyrics_display_content),
        modifier = settingsSearchAnchor("lyrics.bilingual"),
        subtitle = stringResource(R.string.settings_lyrics_display_content_desc),
        choices = LyricsLanguageDisplayChoices,
        selectedValue = uiSettings.lyricsBilingualDisplayMode.ordinal,
        onSelect = { ordinal ->
            uiSettings.updateLyricsBilingualDisplayMode(
                LyricsBilingualDisplayMode.entries[ordinal],
            )
        },
    )

    if (showGlobalLyricsOffset) {
        LyricsOffsetSheet(
            globalOffsetMs = uiSettings.globalLyricsOffsetMs,
            onGlobalOffsetChange = uiSettings::updateGlobalLyricsOffsetMs,
            onDismiss = { showGlobalLyricsOffset = false },
        )
    }

    SettingsToggleRow(
        title = stringResource(R.string.settings_lyrics_reading),
        modifier = settingsSearchAnchor("lyrics.reading"),
        subtitle = stringResource(R.string.settings_lyrics_reading_desc),
        checked = uiSettings.lyricReadingEnabled,
        onCheckedChange = { uiSettings.updateLyricReadingEnabled(it) },
    )

    SettingsToggleRow(
        title = stringResource(R.string.settings_lyrics_hide_credits),
        modifier = settingsSearchAnchor("lyrics.hide-metadata"),
        subtitle = stringResource(R.string.settings_lyrics_hide_credits_desc),
        checked = uiSettings.hideLyricsMetadataEnabled,
        onCheckedChange = uiSettings::updateHideLyricsMetadataEnabled,
    )


    SettingsChoiceRow(
        title = stringResource(R.string.settings_lyrics_color),
        modifier = settingsSearchAnchor("lyrics.color"),
        subtitle = stringResource(R.string.settings_lyrics_color_desc),
        choices = LyricsPageTextColorChoices,
        selectedValue = uiSettings.lyricsPageTextColorMode.ordinal,
        onSelect = { ordinal ->
            uiSettings.updateLyricsPageTextColorMode(
                PlaybackContentColorMode.entries[ordinal],
            )
        },
    )

    SettingsSectionTitle(stringResource(R.string.settings_index_sec_lyrics_output))

    val infoRowLyricsMode = when {
        !uiSettings.infoRowLyricsEnabled -> 0
        uiSettings.infoRowWordLyricsEnabled -> 2
        else -> 1
    }
    SettingsChoiceRow(
        title = stringResource(R.string.settings_lyrics_info_bar),
        modifier = settingsSearchAnchor("lyrics.info-row"),
        subtitle = when (infoRowLyricsMode) {
            0 -> null
            2 -> stringResource(R.string.settings_lyrics_word_fallback_desc)
            else -> stringResource(R.string.settings_lyrics_info_bar_desc)
        },
        choices = InfoRowLyricsModeChoices,
        selectedValue = infoRowLyricsMode,
        onSelect = { mode ->
            uiSettings.updateInfoRowLyricsEnabled(mode != 0)
            uiSettings.updateInfoRowWordLyricsEnabled(mode == 2)
        },
    )
    SettingsToggleRow(
        title = stringResource(R.string.settings_lyrics_notification),
        modifier = settingsSearchAnchor("lyrics.notification"),
        subtitle = stringResource(R.string.settings_lyrics_notification_desc),
        checked = uiSettings.notificationLyricsEnabled,
        onCheckedChange = { uiSettings.updateNotificationLyricsEnabled(it) },
    )

    SettingsToggleRow(
        title = stringResource(R.string.settings_lyrics_lyricon),
        modifier = settingsSearchAnchor("lyrics.lyricon"),
        subtitle = stringResource(R.string.settings_lyrics_lyricon_desc),
        checked = uiSettings.lyriconLyricsEnabled,
        onCheckedChange = { uiSettings.updateLyriconLyricsEnabled(it) },
    )

    SettingsActionRow(
        title = stringResource(R.string.settings_detail_external_lyrics),
        modifier = settingsSearchAnchor("lyrics.external"),
        subtitle = stringResource(
            R.string.settings_lyrics_external_summary,
            stringResource(uiSettings.externalLyricsMode.settingsLabelRes),
        ),
        onClick = onOpenExternalLyrics,
    )

    if (uiSettings.lyricsPageTheme == LyricsPageTheme.LIST) {
        Spacer(Modifier.height(HifiSpacing.lg))

        SettingsSectionTitle(stringResource(R.string.settings_index_sec_lyrics_classic))

        SettingsChoiceRow(
            title = stringResource(R.string.settings_lyrics_word_anim),
            modifier = settingsSearchAnchor("lyrics.classic-word-animation"),
            subtitle = stringResource(R.string.settings_lyrics_word_anim_desc),
            choices = LyricsWordAnimationPresetChoices,
            selectedValue = uiSettings.lyricsWordAnimationPreset.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateLyricsWordAnimationPreset(LyricsWordAnimationPreset.entries[ordinal])
            },
        )

        SettingsToggleRow(
            title = stringResource(R.string.settings_lyrics_force_word_style),
            modifier = settingsSearchAnchor("lyrics.classic-line-fill"),
            subtitle = stringResource(R.string.settings_lyrics_force_word_style_desc),
            checked = uiSettings.lyricLineFillEnabled,
            onCheckedChange = { uiSettings.updateLyricLineFillEnabled(it) },
        )

        SettingsChoiceRow(
            title = stringResource(R.string.settings_lyrics_alignment),
            modifier = settingsSearchAnchor("lyrics.classic-alignment"),
            choices = LyricsPageAlignmentChoices,
            selectedValue = uiSettings.lyricsPageAlignment.ordinal,
            onSelect = { ordinal ->
                uiSettings.updateLyricsPageAlignment(LyricsPageAlignment.entries[ordinal])
            },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_lyrics_active_position),
            modifier = settingsSearchAnchor("lyrics.classic-current-line-position"),
            subtitle = stringResource(R.string.settings_lyrics_active_position_desc),
            value = uiSettings.lyricsCurrentLinePositionPercent,
            valueRange = MIN_LYRICS_CURRENT_LINE_POSITION_PERCENT..MAX_LYRICS_CURRENT_LINE_POSITION_PERCENT,
            suffix = " %",
            onValueChange = { uiSettings.updateLyricsCurrentLinePositionPercent(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_lyrics_main_size),
            modifier = settingsSearchAnchor("lyrics.classic-font-size"),
            value = uiSettings.lyricsPageFontSizeSp,
            valueRange = MIN_LYRICS_PAGE_FONT_SIZE_SP..MAX_LYRICS_PAGE_FONT_SIZE_SP,
            suffix = " sp",
            onValueChange = { uiSettings.updateLyricsPageFontSizeSp(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_lyrics_sub_size),
            modifier = settingsSearchAnchor("lyrics.classic-translation-size"),
            value = uiSettings.lyricsPageTranslationFontSizeSp,
            valueRange = MIN_LYRICS_PAGE_FONT_SIZE_SP..MAX_LYRICS_PAGE_FONT_SIZE_SP,
            suffix = " sp",
            onValueChange = { uiSettings.updateLyricsPageTranslationFontSizeSp(it) },
        )

        SettingsSliderRow(
            title = stringResource(R.string.settings_lyrics_line_spacing),
            modifier = settingsSearchAnchor("lyrics.classic-line-spacing"),
            value = uiSettings.lyricsPageLineSpacingDp,
            valueRange = MIN_LYRICS_PAGE_LINE_SPACING_DP..MAX_LYRICS_PAGE_LINE_SPACING_DP,
            suffix = " dp",
            onValueChange = { uiSettings.updateLyricsPageLineSpacingDp(it) },
        )

        SettingsToggleRow(
            title = stringResource(R.string.settings_lyrics_immersive),
            modifier = settingsSearchAnchor("lyrics.classic-immersive"),
            subtitle = stringResource(R.string.settings_lyrics_immersive_desc),
            checked = uiSettings.lyricsPageImmersive,
            onCheckedChange = { uiSettings.updateLyricsPageImmersive(it) },
        )
    }

    Spacer(Modifier.height(HifiSpacing.lg))

    SettingsSectionTitle(stringResource(R.string.settings_index_sec_font))

    SettingsChoiceRow(
        title = stringResource(R.string.settings_lyrics_font),
        modifier = settingsSearchAnchor("lyrics.font"),
        subtitle = if (uiSettings.lyricFont.source == AppFontSource.IMPORTED) {
            stringResource(R.string.settings_lyrics_font_current_desc, uiSettings.lyricFont.settingsLabel(context))
        } else {
            stringResource(R.string.settings_lyrics_font_desc)
        },
        choices = if (uiSettings.lyricFont.source == AppFontSource.IMPORTED) {
            listOf(
                AppFontSource.SYSTEM.ordinal to stringResource(AppFontSource.SYSTEM.settingsLabelRes),
                AppFontSource.IMPORTED.ordinal to stringResource(R.string.settings_font_reimport),
            )
        } else {
            FontSourceChoices
        },
        selectedValue = uiSettings.lyricFont.source.ordinal,
        onSelect = { source ->
            when (AppFontSource.entries[source]) {
                AppFontSource.SYSTEM -> uiSettings.updateLyricFont(AppFontSelection.SystemDefault)
                AppFontSource.IMPORTED -> fontPicker.launch(arrayOf("*/*"))
            }
        },
    )
}
