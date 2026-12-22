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
import com.mica.music.data.SortDirection
import com.mica.music.data.AppUiSettings
import com.mica.music.ui.theme.HifiPalette
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BrowseGroupDisplaySheet(
    sortFieldLabels: List<String>,
    selectedSortFieldIndex: Int,
    currentDirection: SortDirection,
    currentColumns: Int,
    onDismiss: () -> Unit,
    onSortFieldSelected: (Int) -> Unit,
    onDirectionSelected: (SortDirection) -> Unit,
    onColumnsSelected: (Int) -> Unit,
    uiSettings: AppUiSettings,
    isArtist: Boolean,
) {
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
                text = stringResource(R.string.sort_and_display_title),
                style = MicaTheme.typography.titleMd,
                color = MicaTheme.colors.textPrimary,
            )
            if (sortFieldLabels.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.sort_by_label),
                    style = MicaTheme.typography.caption,
                    color = MicaTheme.colors.textSecondary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                ) {
                    sortFieldLabels.forEachIndexed { index, label ->
                        AccentTextChoice(
                            label = label,
                            selected = index == selectedSortFieldIndex,
                            onClick = { onSortFieldSelected(index) },
                        )
                    }
                }
            }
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
                        onClick = { onDirectionSelected(direction) },
                    )
                }
            }
            Text(
                text = stringResource(R.string.grid_columns_label),
                style = MicaTheme.typography.caption,
                color = MicaTheme.colors.textSecondary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
            ) {
                (1..4).forEach { columns ->
                    AccentTextChoice(
                        label = stringResource(R.string.grid_columns_option, columns),
                        selected = columns == currentColumns,
                        onClick = { onColumnsSelected(columns) },
                    )
                }
            }
            val info = uiSettings.browseListInfoVisibility
            fun update(transform: (com.mica.music.data.BrowseListInfoVisibility) -> com.mica.music.data.BrowseListInfoVisibility) {
                uiSettings.updateBrowseListInfoVisibility(transform(uiSettings.browseListInfoVisibility))
            }
            val customEnabled = if (isArtist) info.showArtistCustomText else info.showAlbumCustomText
            Text(stringResource(R.string.info_row_content_label), style = MicaTheme.typography.caption, color = MicaTheme.colors.textSecondary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
            ) {
                val selections = if (isArtist) {
                    listOf(
                        R.string.info_item_artist_count to info.showArtistCount,
                        R.string.info_item_sort_order to info.showArtistSortOrder,
                        R.string.info_item_grid_columns to info.showArtistGridColumns,
                        R.string.info_item_last_scan_time to info.showArtistLastScanTime,
                        R.string.info_item_custom_text to info.showArtistCustomText,
                    )
                } else {
                    listOf(
                        R.string.info_item_album_count to info.showAlbumCount,
                        R.string.info_item_sort_order to info.showAlbumSortOrder,
                        R.string.info_item_grid_columns to info.showAlbumGridColumns,
                        R.string.info_item_last_scan_time to info.showAlbumLastScanTime,
                        R.string.info_item_custom_text to info.showAlbumCustomText,
                    )
                }
                selections.forEach { (labelRes, selected) ->
                    AccentTextChoice(stringResource(labelRes), selected, onClick = {
                        update {
                            if (isArtist) when (labelRes) {
                                R.string.info_item_artist_count -> it.copy(showArtistCount = !selected)
                                R.string.info_item_sort_order -> it.copy(showArtistSortOrder = !selected)
                                R.string.info_item_grid_columns -> it.copy(showArtistGridColumns = !selected)
                                R.string.info_item_last_scan_time -> it.copy(showArtistLastScanTime = !selected)
                                else -> it.copy(showArtistCustomText = !selected)
                            } else when (labelRes) {
                                R.string.info_item_album_count -> it.copy(showAlbumCount = !selected)
                                R.string.info_item_sort_order -> it.copy(showAlbumSortOrder = !selected)
                                R.string.info_item_grid_columns -> it.copy(showAlbumGridColumns = !selected)
                                R.string.info_item_last_scan_time -> it.copy(showAlbumLastScanTime = !selected)
                                else -> it.copy(showAlbumCustomText = !selected)
                            }
                        }
                    })
                }
            }
            SettingsTextFieldRow(
                value = if (isArtist) info.artistCustomText else info.albumCustomText,
                onValueChange = { text -> update { if (isArtist) it.copy(artistCustomText = text) else it.copy(albumCustomText = text) } },
                placeholder = stringResource(R.string.custom_text_placeholder),
                enabled = customEnabled,
            )
            if (!isArtist) {
                Text(stringResource(R.string.album_subtitle_label), style = MicaTheme.typography.caption, color = MicaTheme.colors.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(HifiSpacing.sm),
                ) {
                    listOf(
                        R.string.subtitle_item_artist to info.showAlbumSubtitleArtist,
                        R.string.subtitle_item_release_date to info.showAlbumSubtitleReleaseDate,
                        R.string.info_item_song_count to info.showAlbumSubtitleSongCount,
                    ).forEach { (labelRes, selected) ->
                        AccentTextChoice(stringResource(labelRes), selected, onClick = {
                            update {
                                when (labelRes) {
                                    R.string.subtitle_item_artist -> it.copy(showAlbumSubtitleArtist = !selected)
                                    R.string.subtitle_item_release_date -> it.copy(showAlbumSubtitleReleaseDate = !selected)
                                    else -> it.copy(showAlbumSubtitleSongCount = !selected)
                                }
                            }
                        })
                    }
                }
            }
        }
    }
}
