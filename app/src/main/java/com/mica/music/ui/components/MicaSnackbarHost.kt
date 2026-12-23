package com.mica.music.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mica.music.R
import com.mica.music.actions.DeleteSongResult
import com.mica.music.ui.theme.HifiPalette
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.MicaTheme

internal enum class MicaSnackbarKind(@get:StringRes val titleRes: Int) {
    ScanComplete(R.string.snackbar_title_scan_complete),
    SleepActive(R.string.snackbar_title_sleep_active),
    SleepEnded(R.string.snackbar_title_sleep_ended),
    SleepOff(R.string.snackbar_title_sleep_off),
    Error(R.string.snackbar_title_error),
    Partial(R.string.snackbar_title_partial),
    Info(R.string.snackbar_title_info),
}

// Titles are selected by the operation, never by translated text or user-provided names.
internal data class MicaSnackbarVisuals(
    override val message: String,
    val kind: MicaSnackbarKind = MicaSnackbarKind.Info,
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

internal val DeleteSongResult.snackbarKind: MicaSnackbarKind
    get() = when {
        !fileDeleted && !libraryRemoved -> MicaSnackbarKind.Error
        !fileDeleted || !libraryRemoved || !playlistCleanupSucceeded -> MicaSnackbarKind.Partial
        else -> MicaSnackbarKind.Info
    }

internal suspend fun SnackbarHostState.showMicaSnackbar(message: String, kind: MicaSnackbarKind) =
    showSnackbar(MicaSnackbarVisuals(message, kind))

@Composable
fun MicaSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        MicaSnackbar(data)
    }
}

@Composable
private fun MicaSnackbar(data: SnackbarData) {
    val kind = (data.visuals as? MicaSnackbarVisuals)?.kind ?: MicaSnackbarKind.Info
    val colors = MicaTheme.colors
    val accent = when (kind) {
        MicaSnackbarKind.ScanComplete -> HifiPalette.SuccessGreen
        MicaSnackbarKind.SleepActive, MicaSnackbarKind.SleepEnded, MicaSnackbarKind.SleepOff -> colors.accent
        MicaSnackbarKind.Error, MicaSnackbarKind.Partial -> HifiPalette.LikeRed
        MicaSnackbarKind.Info -> colors.accent
    }
    val title = stringResource(kind.titleRes)
    val detail = data.visuals.message
    val icon = when (kind) {
        MicaSnackbarKind.ScanComplete -> Icons.Outlined.LibraryMusic
        MicaSnackbarKind.SleepActive, MicaSnackbarKind.SleepEnded, MicaSnackbarKind.SleepOff -> Icons.Outlined.Bedtime
        MicaSnackbarKind.Error, MicaSnackbarKind.Partial -> Icons.Outlined.ErrorOutline
        MicaSnackbarKind.Info -> Icons.Outlined.Info
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .shadow(elevation = 12.dp, shape = RectangleShape)
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RectangleShape,
        color = colors.surfaceCard.copy(alpha = if (colors.isDark) 0.96f else 0.94f),
        contentColor = colors.textPrimary,
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(accent.copy(alpha = 0.14f), RectangleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(HifiSize.iconMd),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = title,
                    style = MicaTheme.typography.titleSm,
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MicaTheme.typography.bodySm,
                        color = colors.textSecondary,
                        maxLines = if (kind == MicaSnackbarKind.Error || kind == MicaSnackbarKind.Partial) 4 else 2,
                    )
                }
            }
            IconButton(
                onClick = data::dismiss,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.snackbar_dismiss_cd),
                    tint = colors.textTertiary,
                    modifier = Modifier.size(HifiSize.iconSm),
                )
            }
        }
    }
}
