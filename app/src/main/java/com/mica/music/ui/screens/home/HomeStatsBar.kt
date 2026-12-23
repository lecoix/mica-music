package com.mica.music.ui.screens.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.mica.music.R
import com.mica.music.data.LyricLine
import com.mica.music.data.LyricsBilingualDisplayMode
import com.mica.music.data.LyricsSession
import com.mica.music.lyrics.LyricsDisplayOptions
import com.mica.music.lyrics.LyricsDisplayProjection
import com.mica.music.ui.components.NarrowBarSoftKaraokeLyric
import com.mica.music.ui.theme.HifiPalette
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme

@Composable
internal fun SongMultiSelectStatsRow(
    selectedCount: Int,
    canSelectSongs: Boolean,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onClearSelection: () -> Unit,
    onAddToPlaylist: () -> Unit,
) {
    val statsRowMinHeight = HifiSize.iconMd + HifiSpacing.xs * 2

    Row(
        modifier = Modifier
            .padding(horizontal = HifiSpacing.lg)
            .heightIn(min = statsRowMinHeight)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = pluralStringResource(R.plurals.selected_track_count, selectedCount, selectedCount),
            style = MicaTheme.typography.monoSm,
            color = MicaTheme.colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.multi_select_all),
            style = MicaTheme.typography.bodyMd,
            color = if (canSelectSongs) MicaTheme.colors.accent else MicaTheme.colors.textTertiary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clickable(enabled = canSelectSongs, onClick = onSelectAll)
                .padding(HifiSpacing.xs),
        )
        Text(
            text = stringResource(R.string.multi_select_invert),
            style = MicaTheme.typography.bodyMd,
            color = if (canSelectSongs) MicaTheme.colors.accent else MicaTheme.colors.textTertiary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clickable(enabled = canSelectSongs, onClick = onInvertSelection)
                .padding(HifiSpacing.xs),
        )
        Text(
            text = stringResource(R.string.multi_select_clear),
            style = MicaTheme.typography.bodyMd,
            color = if (selectedCount > 0) MicaTheme.colors.accent else MicaTheme.colors.textTertiary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clickable(enabled = selectedCount > 0, onClick = onClearSelection)
                .padding(HifiSpacing.xs),
        )
        Text(
            text = stringResource(R.string.home_action_add_to_playlist),
            style = MicaTheme.typography.bodyMd,
            maxLines = 1,
            softWrap = false,
            color = if (selectedCount > 0) {
                MicaTheme.colors.accent
            } else {
                MicaTheme.colors.textTertiary
            },
            modifier = Modifier
                .clickable(enabled = selectedCount > 0, onClick = onAddToPlaylist)
                .padding(HifiSpacing.xs),
        )
    }
}

internal fun infoRowLyricText(
    enabled: Boolean,
    isPlaying: Boolean,
    lyricsSession: LyricsSession?,
    positionMs: Int,
    lyricSplitEnabled: Boolean,
    lyricsBilingualDisplayMode: LyricsBilingualDisplayMode,
): String? {
    if (!enabled || !isPlaying || lyricsSession == null) return null
    val lyricIndex = LyricsDisplayProjection.lyricIndexForPosition(lyricsSession, positionMs)
    if (lyricIndex < 0) return null
    return LyricsDisplayProjection.lyricLineText(
        session = lyricsSession,
        index = lyricIndex,
        display = LyricsDisplayOptions(
            splitEnabled = lyricSplitEnabled,
            bilingualMode = lyricsBilingualDisplayMode,
        ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryStatsRow(
    model: LibraryStatsBarModel,
    lyricText: String? = null,
    karaokeLine: LyricLine? = null,
    nextLyricLineTimeMs: Int? = null,
    positionMs: Int = 0,
    positionRevision: Long = 0L,
    isPlaying: Boolean = false,
    onSortClick: () -> Unit,
    onFolderModeClick: () -> Unit,
    onRescan: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onMultiSelectClick: () -> Unit = {},
    primaryTextAction: String? = null,
    onPrimaryTextActionClick: () -> Unit = {},
    secondaryTextAction: String? = null,
    secondaryTextActionEnabled: Boolean = true,
    onSecondaryTextActionClick: () -> Unit = {},
) {
    val lineText = model.segments.joinToString(" · ")
    val showKaraoke = karaokeLine != null && karaokeLine.cues.isNotEmpty()
    val showLyric = lyricText != null || showKaraoke

    val statsRowMinHeight = HifiSize.iconMd + HifiSpacing.xs * 2

    Column(modifier = Modifier.padding(horizontal = HifiSpacing.lg)) {
        Row(
            modifier = Modifier.heightIn(min = statsRowMinHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showKaraoke) {
                NarrowBarSoftKaraokeLyric(
                    line = karaokeLine,
                    positionMs = positionMs,
                    positionRevision = positionRevision,
                    isPlaying = isPlaying,
                    nextLineTimeMs = nextLyricLineTimeMs,
                    filledColor = MicaTheme.colors.textSecondary,
                    unfilledColor = MicaTheme.colors.textTertiary,
                    textStyle = MicaTheme.typography.monoMd,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    text = lyricText ?: lineText,
                    style = if (!showLyric) MicaTheme.typography.monoSm else MicaTheme.typography.monoMd,
                    color = MicaTheme.colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .basicMarquee(),
                )
            }
            if (model.showMultiSelectAction) {
                Text(
                    text = stringResource(R.string.action_multi_select),
                    style = MicaTheme.typography.bodyMd,
                    color = MicaTheme.colors.accent,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clickable(onClick = onMultiSelectClick)
                        .padding(HifiSpacing.xs),
                )
            }
            primaryTextAction?.let { label ->
                Text(
                    text = label,
                    style = MicaTheme.typography.bodyMd,
                    color = MicaTheme.colors.accent,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clickable(onClick = onPrimaryTextActionClick)
                        .padding(HifiSpacing.xs),
                )
            }
            secondaryTextAction?.let { label ->
                Text(
                    text = label,
                    style = MicaTheme.typography.bodyMd,
                    maxLines = 1,
                    softWrap = false,
                    color = if (secondaryTextActionEnabled) {
                        MicaTheme.colors.accent
                    } else {
                        MicaTheme.colors.textTertiary
                    },
                    modifier = Modifier
                        .clickable(
                            enabled = secondaryTextActionEnabled,
                            onClick = onSecondaryTextActionClick,
                        )
                        .padding(HifiSpacing.xs),
                )
            }
            if (model.showSortAction) {
                Icon(
                    imageVector = Icons.Outlined.Sort,
                    contentDescription = stringResource(R.string.cd_sort),
                    tint = MicaTheme.colors.textTertiary,
                    modifier = Modifier
                        .clickable(onClick = onSortClick)
                        .padding(HifiSpacing.xs)
                        .size(HifiSize.iconMd),
                )
            }
            if (model.showFolderModeAction) {
                Icon(
                    imageVector = Icons.Outlined.Sort,
                    contentDescription = stringResource(R.string.cd_folder_view_mode),
                    tint = MicaTheme.colors.textTertiary,
                    modifier = Modifier
                        .clickable(onClick = onFolderModeClick)
                        .padding(HifiSpacing.xs)
                        .size(HifiSize.iconMd),
                )
            }
            if (model.showRescanAction) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.cd_scan),
                    tint = MicaTheme.colors.textTertiary,
                    modifier = Modifier
                        .clickable(enabled = !model.isScanning, onClick = onRescan)
                        .padding(HifiSpacing.xs)
                        .size(HifiSize.iconMd),
                )
            }
            if (model.showDeletePlaylistAction) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.cd_delete_playlist),
                    tint = HifiPalette.LikeRed.copy(alpha = 0.85f),
                    modifier = Modifier
                        .clickable(onClick = onDeletePlaylist)
                        .padding(HifiSpacing.xs)
                        .size(HifiSize.iconMd),
                )
            }
        }
        if (!model.scanError.isNullOrBlank()) {
            Spacer(Modifier.height(HifiSpacing.xs))
            Text(
                text = stringResource(R.string.stats_scan_failed, model.scanError),
                style = MicaTheme.typography.caption,
                color = HifiPalette.LikeRed,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
