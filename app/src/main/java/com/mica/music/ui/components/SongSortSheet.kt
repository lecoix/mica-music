package com.mica.music.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.mica.music.R
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.data.AppUiSettings
import com.mica.music.data.SongTrailingInfo
import com.mica.music.ui.theme.HifiPalette
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SongSortSheet(
    currentField: SongSortField,
    currentDirection: SortDirection,
    onDismiss: () -> Unit,
    onApply: (SongSortField, SortDirection) -> Unit,
    includeCustomSort: Boolean = false,
    customSortLocked: Boolean = false,
    availableFields: List<SongSortField>? = null,
    onMultiSelectClick: (() -> Unit)? = null,
    uiSettings: AppUiSettings? = null,
    playlistActions: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val showDirection = currentField != SongSortField.CUSTOM
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = MicaTheme.colors.isDark
    val sheetBackground = if (isDark) {
        HifiPalette.MicaFogDarkEnd
    } else {
        HifiPalette.MicaFogStart
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBackground,
        scrimColor = Color.Black.copy(alpha = if (isDark) 0.72f else 0.45f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = HifiSpacing.lg)
                .padding(bottom = HifiSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(HifiSpacing.md),
        ) {
            Text(
                text = stringResource(R.string.sort_by_label),
                style = MicaTheme.typography.caption,
                color = MicaTheme.colors.textSecondary,
            )
            SongSortChoices(currentField, currentDirection, includeCustomSort, customSortLocked, availableFields, onApply)
            if (showDirection) {
                Text(
                    text = stringResource(R.string.sort_order_label),
                    style = MicaTheme.typography.caption,
                    color = MicaTheme.colors.textSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                ) {
                    SortDirection.entries.forEach { direction ->
                        AccentTextChoice(
                            label = stringResource(direction.labelRes),
                            selected = direction == currentDirection,
                            onClick = { onApply(currentField, direction) },
                        )
                    }
                }
            }
            if (onMultiSelectClick != null) {
                Text(
                    text = stringResource(R.string.batch_actions_label),
                    style = MicaTheme.typography.caption,
                    color = MicaTheme.colors.textSecondary,
                )
                AccentTextChoice(
                    label = stringResource(R.string.action_multi_select),
                    selected = false,
                    onClick = {
                        onMultiSelectClick()
                        onDismiss()
                    },
                )
            }
            if (playlistActions.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.playlist_actions_label),
                    style = MicaTheme.typography.caption,
                    color = MicaTheme.colors.textSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                ) {
                    playlistActions.forEach { (label, action) ->
                        AccentTextChoice(
                            label = label,
                            selected = false,
                            onClick = {
                                action()
                                onDismiss()
                            },
                        )
                    }
                }
            }
            if (uiSettings != null) {
                val info = uiSettings.songListInfoVisibility
                fun update(transform: (com.mica.music.data.SongListInfoVisibility) -> com.mica.music.data.SongListInfoVisibility) {
                    uiSettings.updateSongListInfoVisibility(transform(uiSettings.songListInfoVisibility))
                }
                Text(stringResource(R.string.info_row_content_label), style = MicaTheme.typography.caption, color = MicaTheme.colors.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                ) {
                    listOf(
                        R.string.info_item_song_count to info.showSongCount,
                        R.string.info_item_library_size to info.showLibrarySize,
                        R.string.info_item_sort_order to info.showSortOrder,
                        R.string.info_item_last_scan_time to info.showLastScanTime,
                        R.string.info_item_custom_text to info.showCustomText,
                    ).forEach { (labelRes, selected) ->
                        AccentTextChoice(stringResource(labelRes), selected, onClick = {
                            update {
                                when (labelRes) {
                                    R.string.info_item_song_count -> it.copy(showSongCount = !selected)
                                    R.string.info_item_library_size -> it.copy(showLibrarySize = !selected)
                                    R.string.info_item_sort_order -> it.copy(showSortOrder = !selected)
                                    R.string.info_item_last_scan_time -> it.copy(showLastScanTime = !selected)
                                    else -> it.copy(showCustomText = !selected)
                                }
                            }
                        })
                    }
                }
                SettingsTextFieldRow(
                    value = info.customText,
                    onValueChange = { text -> update { it.copy(customText = text) } },
                    placeholder = stringResource(R.string.custom_text_placeholder),
                    enabled = info.showCustomText,
                )
                Text(stringResource(R.string.song_subtitle_label), style = MicaTheme.typography.caption, color = MicaTheme.colors.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                ) {
                    listOf(
                        R.string.subtitle_item_artist to info.showSongArtist,
                        R.string.subtitle_item_album to info.showSongAlbum,
                        R.string.subtitle_item_play_count to info.showSongPlayCount,
                        R.string.subtitle_item_duration to info.showSongDuration,
                        R.string.subtitle_item_quality to info.showSongQualityTier,
                    ).forEach { (labelRes, selected) ->
                        AccentTextChoice(stringResource(labelRes), selected, onClick = {
                            update {
                                when (labelRes) {
                                    R.string.subtitle_item_artist -> it.copy(showSongArtist = !selected)
                                    R.string.subtitle_item_album -> it.copy(showSongAlbum = !selected)
                                    R.string.subtitle_item_play_count -> it.copy(showSongPlayCount = !selected)
                                    R.string.subtitle_item_duration -> it.copy(showSongDuration = !selected)
                                    else -> it.copy(showSongQualityTier = !selected)
                                }
                            }
                        })
                    }
                }
                Text(stringResource(R.string.trailing_info_label), style = MicaTheme.typography.caption, color = MicaTheme.colors.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                ) {
                    SongTrailingInfo.entries.forEach { trailing ->
                        AccentTextChoice(stringResource(trailing.labelRes), trailing == info.trailingInfo, onClick = {
                            update { it.copy(trailingInfo = trailing) }
                        })
                    }
                }
            }
        }
    }
}

/** Shared rendering for the real sort sheet and its read-only tutorial demonstration. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SongSortChoices(
    currentField: SongSortField,
    currentDirection: SortDirection,
    includeCustomSort: Boolean,
    customSortLocked: Boolean,
    availableFields: List<SongSortField>? = null,
    onApply: (SongSortField, SortDirection) -> Unit,
) {
    val standardFields = availableFields ?: SongSortField.entries.filter { it != SongSortField.CUSTOM }
    val fields = if (includeCustomSort) {
        listOf(SongSortField.CUSTOM) + standardFields.filter { it != SongSortField.CUSTOM }
    } else {
        standardFields.filter { it != SongSortField.CUSTOM }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
    ) {
        fields.forEach { field ->
            val locked = field == SongSortField.CUSTOM && currentField == SongSortField.CUSTOM && customSortLocked
            val fieldLabel = stringResource(field.labelRes)
            AccentTextChoice(
                label = if (locked) stringResource(R.string.sort_field_locked, fieldLabel) else fieldLabel,
                selected = field == currentField,
                onClick = { onApply(field, if (field == SongSortField.CUSTOM) SortDirection.ASC else currentDirection) },
            )
        }
    }
}
