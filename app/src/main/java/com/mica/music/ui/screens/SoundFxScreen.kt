package com.mica.music.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mica.music.R
import com.mica.music.audio.fx.SoundFxSettings
import com.mica.music.audiofx.eq.MicaEqualizerManager
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsSliderRow
import com.mica.music.ui.components.TextToggle
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.ui.theme.micaAppBackground

@Composable
fun SoundFxScreen(
    onBack: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    bottomContentClearance: Dp = 0.dp,
) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val settings = remember(revision) { MicaEqualizerManager.soundFxSettings(context) }

    LaunchedEffect(Unit) { revision++ }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .micaAppBackground()
            .padding(contentPadding),
    ) {
        SoundFxTopBar(
            enabled = settings.enabled,
            onBack = onBack,
            onEnabledChange = { enabled ->
                MicaEqualizerManager.applySoundFx(context, settings.copy(enabled = enabled))
                revision++
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = stringResource(
                    when {
                        settings.isDspActive() -> R.string.sound_fx_status_active
                        settings.enabled -> R.string.sound_fx_status_neutral
                        else -> R.string.sound_fx_status_off
                    },
                ),
                style = MicaTheme.typography.caption,
                color = MicaTheme.colors.textTertiary,
                modifier = Modifier.padding(horizontal = HifiSpacing.lg),
            )

            Spacer(Modifier.height(HifiSpacing.lg))

            SettingsSectionTitle(stringResource(R.string.sound_fx_section_stereo))
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_stereo_width_title),
                subtitle = stringResource(R.string.sound_fx_stereo_width_desc),
                value = settings.stereoWidthPercent,
                valueRange = SoundFxSettings.MIN_WIDTH_PERCENT..SoundFxSettings.MAX_WIDTH_PERCENT,
                suffix = "%",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(
                        context,
                        settings.copy(stereoWidthPercent = value),
                    )
                    revision++
                },
            )

            SettingsSectionTitle(stringResource(R.string.sound_fx_section_tone))
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_bass_title),
                subtitle = stringResource(R.string.sound_fx_bass_desc),
                value = settings.bassDb,
                valueRange = SoundFxSettings.MIN_TONE_DB..SoundFxSettings.MAX_TONE_DB,
                suffix = " dB",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(context, settings.copy(bassDb = value))
                    revision++
                },
            )
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_treble_title),
                subtitle = stringResource(R.string.sound_fx_treble_desc),
                value = settings.trebleDb,
                valueRange = SoundFxSettings.MIN_TONE_DB..SoundFxSettings.MAX_TONE_DB,
                suffix = " dB",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(context, settings.copy(trebleDb = value))
                    revision++
                },
            )

            SettingsSectionTitle(stringResource(R.string.sound_fx_section_reverb))
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_room_size_title),
                subtitle = stringResource(R.string.sound_fx_room_size_desc),
                value = settings.reverbRoomPercent,
                valueRange = SoundFxSettings.MIN_REVERB_PERCENT..SoundFxSettings.MAX_REVERB_PERCENT,
                suffix = "%",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(
                        context,
                        settings.copy(reverbRoomPercent = value),
                    )
                    revision++
                },
            )
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_damping_title),
                subtitle = stringResource(R.string.sound_fx_damping_desc),
                value = settings.reverbDampingPercent,
                valueRange = SoundFxSettings.MIN_REVERB_PERCENT..SoundFxSettings.MAX_REVERB_PERCENT,
                suffix = "%",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(
                        context,
                        settings.copy(reverbDampingPercent = value),
                    )
                    revision++
                },
            )
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_wet_mix_title),
                subtitle = stringResource(R.string.sound_fx_wet_mix_desc),
                value = settings.reverbWetPercent,
                valueRange = SoundFxSettings.MIN_REVERB_PERCENT..SoundFxSettings.MAX_REVERB_PERCENT,
                suffix = "%",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(
                        context,
                        settings.copy(reverbWetPercent = value),
                    )
                    revision++
                },
            )

            SettingsSectionTitle(stringResource(R.string.sound_fx_section_surround))
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_surround_intensity_title),
                subtitle = stringResource(R.string.sound_fx_surround_intensity_desc),
                value = settings.surroundIntensityPercent,
                valueRange = SoundFxSettings.MIN_SURROUND_PERCENT..SoundFxSettings.MAX_SURROUND_PERCENT,
                suffix = "%",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(
                        context,
                        settings.copy(surroundIntensityPercent = value),
                    )
                    revision++
                },
            )
            SettingsSliderRow(
                title = stringResource(R.string.sound_fx_surround_speed_title),
                subtitle = stringResource(R.string.sound_fx_surround_speed_desc),
                value = settings.surroundRotationDegPerSec,
                valueRange = SoundFxSettings.MIN_SURROUND_ROTATION..SoundFxSettings.MAX_SURROUND_ROTATION,
                suffix = " °/s",
                enabled = settings.enabled,
                onValueChange = { value ->
                    MicaEqualizerManager.applySoundFx(
                        context,
                        settings.copy(surroundRotationDegPerSec = value),
                    )
                    revision++
                },
            )

            Spacer(Modifier.height(HifiSpacing.md))
            Text(
                text = stringResource(R.string.sound_fx_reset_defaults),
                style = MicaTheme.typography.bodyMd,
                color = MicaTheme.colors.accent,
                modifier = Modifier
                    .clickable {
                        MicaEqualizerManager.applySoundFx(
                            context,
                            SoundFxSettings(enabled = settings.enabled),
                        )
                        revision++
                    }
                    .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.md),
            )

            Text(
                text = stringResource(R.string.sound_fx_footer_note),
                style = MicaTheme.typography.caption,
                color = MicaTheme.colors.textTertiary,
                modifier = Modifier.padding(horizontal = HifiSpacing.lg),
            )

            Spacer(Modifier.height(HifiSpacing.xxl + bottomContentClearance))
        }
    }
}

@Composable
private fun SoundFxTopBar(
    enabled: Boolean,
    onBack: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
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
            text = stringResource(R.string.sound_fx_title),
            style = MicaTheme.typography.display,
            color = MicaTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        TextToggle(checked = enabled, onCheckedChange = onEnabledChange)
    }
}
