package com.mica.music.ui.components

import android.content.Context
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mica.music.R
import com.mica.music.ui.theme.HifiPalette
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.MicaTheme

internal enum class MicaSnackbarKind {
    ScanComplete,
    SleepTimer,
    Error,
    Info,
}

internal data class MicaSnackbarRules(
    val scanCompletePrefix: String = "Scan complete",
    val sleepTimerKeywords: List<String> = listOf("sleep timer", "stop playback", "stop after"),
    val errorKeywords: List<String> = listOf(
        "failed",
        "unable",
        "cannot",
        "error",
        "not supported",
        "unsupported",
        "not found",
    ),
    val sleepEndedKeyword: String = "ended",
    val sleepOffKeywords: List<String> = listOf("turned off", "disabled", "cancelled", "canceled"),
) {
    companion object {
        val Default = MicaSnackbarRules()

        fun fromContext(context: Context): MicaSnackbarRules = MicaSnackbarRules(
            scanCompletePrefix = context.getString(R.string.snackbar_prefix_scan_complete),
            sleepTimerKeywords = context.getString(R.string.snackbar_kw_sleep_timer)
                .split('|').filter { it.isNotBlank() },
            errorKeywords = context.getString(R.string.snackbar_kw_error)
                .split('|').filter { it.isNotBlank() },
            sleepEndedKeyword = context.getString(R.string.snackbar_kw_sleep_ended),
            sleepOffKeywords = context.getString(R.string.snackbar_kw_sleep_off)
                .split('|').filter { it.isNotBlank() },
        )
    }
}

internal data class MicaSnackbarCopy(
    @get:StringRes val titleRes: Int,
    val detail: String,
)

internal fun micaSnackbarKind(
    message: String,
    rules: MicaSnackbarRules = MicaSnackbarRules.Default,
): MicaSnackbarKind = when {
    message.contains(rules.scanCompletePrefix, ignoreCase = true) -> MicaSnackbarKind.ScanComplete
    rules.sleepTimerKeywords.any { message.contains(it, ignoreCase = true) } -> MicaSnackbarKind.SleepTimer
    rules.errorKeywords.any { message.contains(it, ignoreCase = true) } -> MicaSnackbarKind.Error
    else -> MicaSnackbarKind.Info
}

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
    val context = LocalContext.current
    val rules = remember(context) { MicaSnackbarRules.fromContext(context) }
    val kind = micaSnackbarKind(data.visuals.message, rules)
    val colors = MicaTheme.colors
    val accent = when (kind) {
        MicaSnackbarKind.ScanComplete -> HifiPalette.SuccessGreen
        MicaSnackbarKind.SleepTimer -> colors.accent
        MicaSnackbarKind.Error -> HifiPalette.LikeRed
        MicaSnackbarKind.Info -> colors.accent
    }
    val copy = micaSnackbarCopy(data.visuals.message, kind, rules)
    val title = stringResource(copy.titleRes)
    val detail = copy.detail
    val icon = when (kind) {
        MicaSnackbarKind.ScanComplete -> Icons.Outlined.LibraryMusic
        MicaSnackbarKind.SleepTimer -> Icons.Outlined.Bedtime
        MicaSnackbarKind.Error -> Icons.Outlined.ErrorOutline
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
                        maxLines = 2,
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

internal fun micaSnackbarCopy(
    message: String,
    kind: MicaSnackbarKind = micaSnackbarKind(message),
    rules: MicaSnackbarRules = MicaSnackbarRules.Default,
): MicaSnackbarCopy = when (kind) {
    MicaSnackbarKind.ScanComplete -> {
        val stripped = if (message.startsWith(rules.scanCompletePrefix, ignoreCase = true)) {
            message.substring(rules.scanCompletePrefix.length)
        } else {
            message
        }
        MicaSnackbarCopy(
            titleRes = R.string.snackbar_title_scan_complete,
            detail = stripped.trimStart('，', ',', ':', '：', ' '),
        )
    }
    MicaSnackbarKind.SleepTimer -> when {
        message.contains(rules.sleepEndedKeyword, ignoreCase = true) -> {
            val detail = when {
                message.contains('，') -> message.substringAfter('，').trim()
                message.contains(',') -> message.substringAfter(',').trim()
                message.contains(';') -> message.substringAfter(';').trim()
                else -> message
            }
            MicaSnackbarCopy(R.string.snackbar_title_sleep_ended, detail)
        }
        rules.sleepOffKeywords.any { message.contains(it, ignoreCase = true) } ->
            MicaSnackbarCopy(R.string.snackbar_title_sleep_off, "")
        else -> MicaSnackbarCopy(R.string.snackbar_title_sleep_active, message)
    }
    MicaSnackbarKind.Error -> MicaSnackbarCopy(R.string.snackbar_title_error, message)
    MicaSnackbarKind.Info -> MicaSnackbarCopy(R.string.snackbar_title_info, message)
}
