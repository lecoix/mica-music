package com.mica.music.ui.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.ui.components.SettingsNavigationRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsTipRow
import com.mica.music.ui.theme.HifiSpacing

@Composable
internal fun SettingsCategoryList(
    query: String,
    onSelectCategory: (SettingsCategory) -> Unit,
    onOpenUsageTutorial: () -> Unit,
    onOpenEqualizer: () -> Unit = {},
    onOpenSearchEntry: ((SettingsIndexEntry) -> Unit)? = null,
) {
    if (query.isBlank()) {
        SettingsSectionTitle(stringResource(R.string.settings_section_browse))
        SettingsCategory.entries.forEach { category ->
            SettingsNavigationRow(
                title = stringResource(category.titleRes),
                subtitle = stringResource(category.subtitleRes),
                onClick = { onSelectCategory(category) },
            )
        }

        Spacer(Modifier.height(HifiSpacing.lg))

        SettingsSectionTitle(stringResource(R.string.settings_section_tips))
        SettingsNavigationRow(
            title = stringResource(R.string.settings_review_tutorial),
            onClick = onOpenUsageTutorial,
        )
    } else {
        val context = LocalContext.current
        val results = remember(query, context) {
            SettingsSearchIndex.searchFromSettingsRoot(query, context::getString)
        }
        if (results.isEmpty()) {
            SettingsTipRow(stringResource(R.string.settings_search_no_results, query))
        } else {
            SettingsSectionTitle(stringResource(R.string.settings_section_search_results))
            results.forEach { entry ->
                SettingsNavigationRow(
                    title = stringResource(entry.titleRes),
                    subtitle = entry.searchSubtitle(),
                    onClick = {
                        if (onOpenSearchEntry != null) onOpenSearchEntry(entry)
                        else entry.navigateFromSettingsRoot(onSelectCategory, onOpenUsageTutorial, onOpenEqualizer)
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsIndexEntry.searchSubtitle(): String = buildList {
    target.category?.let { add(stringResource(it.titleRes)) }
    target.sectionId?.let { sectionId ->
        if (sectionId != SettingsIndexSections.APPEARANCE) add(sectionId.toSearchLabel())
    }
    availabilityRes?.let { add(stringResource(it)) }
    if (isExperimental) add(stringResource(R.string.settings_badge_experimental))
    if (target.surface == SettingsIndexSurface.EQUALIZER && isEmpty()) add(stringResource(R.string.settings_badge_drawer_entry))
}.joinToString(" · ")

@Composable
private fun String.toSearchLabel(): String = when (this) {
    SettingsIndexSections.MINI_PLAYER -> stringResource(R.string.settings_index_sec_mini_player)
    SettingsIndexSections.PLAYBACK_THEME -> stringResource(R.string.settings_index_sec_theme)
    SettingsIndexSections.PLAYBACK_COVER -> stringResource(R.string.settings_index_sec_cover_layout)
    SettingsIndexSections.PLAYBACK_INFO -> stringResource(R.string.settings_index_sec_info_bar)
    SettingsIndexSections.LYRICS_THEME -> stringResource(R.string.settings_index_sec_theme)
    SettingsIndexSections.LYRICS_LETTER -> stringResource(R.string.settings_index_sec_letter_theme)
    SettingsIndexSections.LYRICS_GENERAL -> stringResource(R.string.settings_index_sec_lyrics_display)
    SettingsIndexSections.LYRICS_OUTPUT -> stringResource(R.string.settings_index_sec_lyrics_output)
    SettingsIndexSections.LYRICS_CLASSIC -> stringResource(R.string.settings_index_sec_lyrics_classic)
    SettingsIndexSections.LYRICS_FONT -> stringResource(R.string.settings_index_sec_font)
    SettingsIndexSections.LIBRARY_SOURCE -> stringResource(R.string.settings_index_sec_library_source)
    SettingsIndexSections.LIBRARY_SCAN -> stringResource(R.string.settings_index_sec_scan)
    SettingsIndexSections.LIBRARY_ARTIST -> stringResource(R.string.settings_index_sec_artists)
    SettingsIndexSections.AUDIO -> stringResource(R.string.settings_index_sec_audio)
    SettingsIndexSections.DIAGNOSTICS -> stringResource(R.string.settings_index_sec_diagnostics)
    SettingsIndexSections.TUTORIAL -> stringResource(R.string.settings_section_tips)
    else -> this
}
