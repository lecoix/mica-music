package com.mica.music.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mica.music.R
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.ui.theme.micaAppBackground
import com.mica.music.util.SpatialAudioMonitor

@Composable
fun SpatialAudioScreen(
    onBack: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    bottomContentClearance: Dp = 0.dp,
) {
    val state by SpatialAudioMonitor.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .micaAppBackground()
            .padding(contentPadding),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(HifiSize.topBarHeight)
                .padding(horizontal = HifiSpacing.sm),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(HifiSize.touchTarget)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = MicaTheme.colors.textPrimary,
                )
            }
            Text(
                text = stringResource(R.string.spatial_audio_title),
                style = MicaTheme.typography.display,
                color = MicaTheme.colors.textPrimary,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsSectionTitle(stringResource(R.string.spatial_audio_section_status))
            SpatialAudioInfoRow(
                stringResource(R.string.spatial_audio_platform_api),
                stringResource(
                    if (state.apiSupported) {
                        R.string.spatial_audio_api_supported
                    } else {
                        R.string.spatial_audio_api_unsupported
                    },
                ),
            )
            SpatialAudioInfoRow(stringResource(R.string.spatial_audio_device_support), yesNo(state.supported))
            SpatialAudioInfoRow(stringResource(R.string.spatial_audio_output_available), yesNo(state.available))
            SpatialAudioInfoRow(stringResource(R.string.spatial_audio_system_enabled), yesNo(state.enabled))
            SpatialAudioInfoRow(
                stringResource(R.string.spatial_audio_51_spatializable),
                stringResource(
                    when (state.canBeSpatialized) {
                        true -> R.string.spatial_audio_yes
                        false -> R.string.spatial_audio_no
                        null -> R.string.spatial_audio_unknown
                    },
                ),
            )
            SpatialAudioInfoRow(stringResource(R.string.spatial_audio_head_tracking), yesNo(state.headTrackerAvailable))

            SettingsSectionTitle(stringResource(R.string.spatial_audio_section_notes))
            Text(
                text = stringResource(R.string.spatial_audio_notes_body),
                style = MicaTheme.typography.bodyMd,
                color = MicaTheme.colors.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
            )

            Spacer(Modifier.height(HifiSpacing.xxl + bottomContentClearance))
        }
    }
}

@Composable
private fun SpatialAudioInfoRow(
    title: String,
    value: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
    ) {
        Text(
            text = title,
            style = MicaTheme.typography.bodyLg,
            color = MicaTheme.colors.textPrimary,
        )
        Text(
            text = value,
            style = MicaTheme.typography.caption,
            color = MicaTheme.colors.textTertiary,
            modifier = Modifier.padding(top = HifiSpacing.xxs),
        )
    }
}

@Composable
private fun yesNo(value: Boolean): String = stringResource(
    if (value) R.string.spatial_audio_available else R.string.spatial_audio_unavailable,
)
