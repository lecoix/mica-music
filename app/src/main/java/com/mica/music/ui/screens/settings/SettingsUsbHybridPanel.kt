package com.mica.music.ui.screens.settings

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import com.afalphy.sylvakru.UsbDacQuirks
import com.mica.music.R
import com.mica.music.data.preferences.UsbHybridOutputMode
import com.mica.music.data.preferences.UsbHybridPreferences
import com.mica.music.data.preferences.UsbHybridVolumeControlMode
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsChoiceRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsTipRow
import com.mica.music.ui.components.SettingsToggleRow
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.usb.UsbHybridDiagnosticsPort
import com.mica.music.usb.UsbPlaybackSnapshot
import com.mica.music.usb.UsbRuntimeUiProjection
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun UsbHybridSettingsPanel(usbDiagnosticsPort: UsbHybridDiagnosticsPort) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var outputMode by remember { mutableStateOf(UsbHybridPreferences.outputMode(context)) }
    var volumeControlMode by remember { mutableStateOf(UsbHybridPreferences.volumeControlMode(context)) }
    var dsdGainCompensationDb by remember { mutableStateOf(UsbHybridPreferences.dsdGainCompensationDb(context)) }
    var volumeSmoothHandoff by remember { mutableStateOf(UsbHybridPreferences.volumeSmoothHandoff(context)) }
    var showNativeConfirmation by remember { mutableStateOf(false) }
    var showQuirkImport by remember { mutableStateOf(false) }
    var quirkJson by remember { mutableStateOf("") }
    var quirkImportMessage by remember { mutableStateOf<String?>(null) }
    val facts by UsbRuntimeUiProjection.facts.collectAsState()

    DisposableEffect(context) {
        val unregister = UsbHybridPreferences.registerChangeListener(context) { mode ->
            outputMode = mode
        }
        onDispose(unregister)
    }

    SettingsSectionTitle(stringResource(R.string.settings_usb_section_dac))
    UsbHybridStatusSummary(facts)

    SettingsSectionTitle(stringResource(R.string.settings_usb_section_mode))
    SettingsChoiceRow(
        title = stringResource(R.string.settings_usb_strategy),
        subtitle = stringResource(outputModeSubtitleRes(outputMode)),
        choices = UsbHybridOutputChoices,
        selectedValue = outputMode.ordinal,
        onSelect = { ordinal ->
            val requested = UsbHybridOutputMode.entries[ordinal]
            if (requested == UsbHybridOutputMode.NativeDsdExperimental &&
                !UsbHybridPreferences.nativeAcknowledged(context)
            ) {
                showNativeConfirmation = true
            } else {
                outputMode = requested
                UsbHybridPreferences.setOutputMode(context, requested)
            }
        },
    )
    SettingsTipRow(stringResource(R.string.settings_usb_tip_single_dac))
    SettingsTipRow(stringResource(R.string.settings_usb_tip_explicit_dsd))
    if (outputMode != UsbHybridOutputMode.SharedPcm) {
        SettingsTipRow(stringResource(R.string.settings_usb_tip_bypass))
    }

    if (outputMode != UsbHybridOutputMode.SharedPcm) {
        SettingsSectionTitle(stringResource(R.string.settings_usb_section_volume))
        SettingsChoiceRow(
            title = stringResource(R.string.settings_usb_volume_control),
            subtitle = stringResource(
                when (volumeControlMode) {
                    UsbHybridVolumeControlMode.Auto -> R.string.settings_usb_vol_auto_desc
                    UsbHybridVolumeControlMode.Dac -> R.string.settings_usb_vol_dac_desc
                    UsbHybridVolumeControlMode.Digital -> R.string.settings_usb_vol_digital_desc
                    UsbHybridVolumeControlMode.Raw -> R.string.settings_usb_vol_raw_desc
                },
            ),
            choices = UsbHybridVolumeControlChoices,
            selectedValue = volumeControlMode.ordinal,
            onSelect = { ordinal ->
                volumeControlMode = UsbHybridVolumeControlMode.entries[ordinal]
                UsbHybridPreferences.setVolumeControlMode(context, volumeControlMode)
                UsbHybridPreferences.requestRetry(context)
            },
        )
        SettingsChoiceRow(
            title = stringResource(R.string.settings_usb_dsd_gain),
            subtitle = stringResource(R.string.settings_usb_dsd_gain_desc),
            choices = UsbHybridDsdGainChoices,
            selectedValue = dsdGainCompensationDb,
            onSelect = { value ->
                dsdGainCompensationDb = value
                UsbHybridPreferences.setDsdGainCompensationDb(context, value)
                UsbHybridPreferences.requestRetry(context)
            },
        )
        SettingsToggleRow(
            title = stringResource(R.string.settings_usb_smooth_handoff),
            subtitle = stringResource(R.string.settings_usb_smooth_handoff_desc),
            checked = volumeSmoothHandoff,
            onCheckedChange = { enabled ->
                volumeSmoothHandoff = enabled
                UsbHybridPreferences.setVolumeSmoothHandoff(context, enabled)
                UsbHybridPreferences.requestRetry(context)
            },
        )
        if (volumeControlMode == UsbHybridVolumeControlMode.Raw) {
            SettingsTipRow(stringResource(R.string.settings_usb_tip_raw_volume))
        }
    }
    SettingsSectionTitle(stringResource(R.string.settings_usb_section_facts))
    UsbMetricRow(
        "PERMISSION" to UsbHybridSettingsPresentation.permissionLabel(facts.permission).asString(),
        "CLAIMED" to UsbHybridSettingsPresentation.yesNo(facts.claimed).asString(),
        "EXCLUSIVE" to UsbHybridSettingsPresentation.yesNo(facts.exclusive).asString(),
    )
    UsbMetricRow(
        "TRANSPORT EXACT" to UsbHybridSettingsPresentation.yesNo(facts.transportExact).asString(),
        "SIGNAL EXACT" to UsbHybridSettingsPresentation.yesNo(facts.signalExact).asString(),
    )
    SettingsTipRow(stringResource(R.string.settings_usb_tip_signal_exact))

    SettingsSectionTitle(stringResource(R.string.settings_usb_section_transport))
    UsbHybridTransportSummary(facts)
    facts.failure?.let { failure ->
        UsbHybridFailureRow("${failure.code} · ${failure.message}")
    }

    SettingsSectionTitle(stringResource(R.string.settings_usb_section_actions))
    if (outputMode != UsbHybridOutputMode.SharedPcm) {
        SettingsActionRow(
            title = stringResource(R.string.settings_usb_action_retry),
            subtitle = stringResource(R.string.settings_usb_action_retry_desc),
            onClick = { UsbHybridPreferences.requestRetry(context) },
        )
        SettingsActionRow(
            title = stringResource(R.string.settings_usb_pref_mode_off),
            onClick = {
                outputMode = UsbHybridOutputMode.SharedPcm
                UsbHybridPreferences.setOutputMode(context, outputMode)
            },
        )
    }
    SettingsActionRow(
        title = stringResource(R.string.settings_usb_action_export),
        subtitle = stringResource(R.string.settings_usb_action_export_desc),
        onClick = {
            scope.launch {
                val section = withContext(Dispatchers.IO) {
                    usbDiagnosticsPort.buildReport()
                }
                DiagnosticLog.shareReport(context, section)
            }
        },
    )
    SettingsActionRow(
        title = stringResource(R.string.settings_usb_action_import_quirk),
        subtitle = stringResource(R.string.settings_usb_action_import_quirk_desc),
        onClick = {
            quirkImportMessage = null
            showQuirkImport = true
        },
    )
    SettingsTipRow(stringResource(R.string.settings_usb_tip_quirk_storage))

    if (showQuirkImport) {
        AlertDialog(
            onDismissRequest = { showQuirkImport = false },
            shape = RectangleShape,
            title = { Text(stringResource(R.string.settings_usb_action_import_quirk)) },
            text = {
                Column {
                    Text(stringResource(R.string.settings_usb_quirk_dialog_body))
                    OutlinedTextField(
                        value = quirkJson,
                        onValueChange = {
                            quirkJson = it
                            quirkImportMessage = null
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = HifiSpacing.md),
                        minLines = 8,
                        maxLines = 16,
                        label = { Text("quirk JSON") },
                    )
                    quirkImportMessage?.let { message ->
                        Text(
                            text = message,
                            style = MicaTheme.typography.caption,
                            color = MicaTheme.colors.textSecondary,
                            modifier = Modifier.padding(top = HifiSpacing.sm),
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuirkImport = false }) { Text(stringResource(R.string.action_cancel)) }
            },
            confirmButton = {
                TextButton(
                    enabled = quirkJson.isNotBlank(),
                    onClick = {
                        val error = UsbDacQuirks.importOverride(context, quirkJson)
                        if (error == null) {
                            quirkImportMessage = context.getString(R.string.settings_usb_quirk_import_success)
                        } else {
                            quirkImportMessage = error
                        }
                    },
                ) { Text(stringResource(R.string.settings_usb_action_import)) }
            },
        )
    }

    if (showNativeConfirmation) {
        AlertDialog(
            onDismissRequest = { showNativeConfirmation = false },
            shape = RectangleShape,
            title = { Text(stringResource(R.string.settings_usb_native_dialog_title)) },
            text = {
                Text(stringResource(R.string.settings_usb_native_dialog_body))
            },
            dismissButton = {
                TextButton(onClick = { showNativeConfirmation = false }) { Text(stringResource(R.string.action_cancel)) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        UsbHybridPreferences.acknowledgeNative(context)
                        outputMode = UsbHybridOutputMode.NativeDsdExperimental
                        UsbHybridPreferences.setOutputMode(context, outputMode)
                        showNativeConfirmation = false
                    },
                ) { Text(stringResource(R.string.settings_usb_native_dialog_confirm)) }
            },
        )
    }
}

@Composable
private fun UsbHybridStatusSummary(facts: UsbPlaybackSnapshot) {
    val status = UsbHybridSettingsPresentation.statusLabel(facts).asString()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { stateDescription = status }
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(HifiSpacing.sm)
                    .background(
                        if (facts.activeMode != null) {
                            MicaTheme.colors.accent
                        } else {
                            MicaTheme.colors.textTertiary
                        },
                    ),
            )
            Spacer(Modifier.width(HifiSpacing.sm))
            Text(
                text = "USB EXCLUSIVE",
                style = MicaTheme.typography.monoSm,
                color = MicaTheme.colors.textTertiary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = status,
                style = MicaTheme.typography.caption,
                color = MicaTheme.colors.textSecondary,
            )
        }
        Text(
            text = facts.identity?.let { "USB DAC · ${UsbHybridSettingsPresentation.targetLabel(facts)}" }
                ?: stringResource(R.string.settings_usb_dac_no_target),
            style = MicaTheme.typography.bodyLg,
            color = MicaTheme.colors.textPrimary,
            modifier = Modifier.padding(top = HifiSpacing.md),
        )
        UsbMetricRow(
            "FORMAT" to UsbHybridSettingsPresentation.formatLabel(facts).asString(),
            "RATE" to UsbHybridSettingsPresentation.rateLabel(facts),
            "DEPTH" to UsbHybridSettingsPresentation.depthLabel(facts),
            outerPadding = false,
        )
        UsbMetricRow(
            "CHANNELS" to UsbHybridSettingsPresentation.channelLabel(facts),
            "USB ID" to UsbHybridSettingsPresentation.targetLabel(facts),
            "EPOCH / SESSION" to "${facts.requestEpoch} / ${facts.sessionId ?: "-"}",
            outerPadding = false,
        )
    }
}

@Composable
private fun UsbHybridTransportSummary(facts: UsbPlaybackSnapshot) {
    val telemetry = facts.telemetry
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = HifiSpacing.xs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
        ) {
            Text(
                text = "usbfs / ISO",
                style = MicaTheme.typography.bodyLg,
                color = MicaTheme.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = UsbHybridSettingsPresentation.transportHealthLabel(facts).asString(),
                style = MicaTheme.typography.caption,
                color = MicaTheme.colors.textSecondary,
            )
        }
        UsbMetricRow(
            "PENDING URB" to (telemetry?.pendingOutputUrbs?.toString() ?: "--"),
            "PENDING ISO" to (telemetry?.pendingIsoPackets?.toString() ?: "--"),
        )
        UsbMetricRow(
            "ISO TOTAL" to (telemetry?.totalIsoPackets?.toString() ?: "--"),
            "ISO ERRORS" to (telemetry?.isoErrorCount?.toString() ?: "--"),
        )
        SettingsTipRow(stringResource(R.string.settings_usb_tip_telemetry))
    }
}

@Composable
private fun UsbMetricRow(
    vararg metrics: Pair<String, String>,
    outerPadding: Boolean = true,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(HifiSpacing.md),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (outerPadding) {
                    Modifier.padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm)
                } else {
                    Modifier.padding(top = HifiSpacing.md)
                },
            ),
    ) {
        metrics.forEach { (label, value) ->
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MicaTheme.typography.monoSm,
                    color = MicaTheme.colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MicaTheme.typography.monoMd,
                    color = MicaTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = HifiSpacing.xxs),
                )
            }
        }
    }
}

@Composable
private fun UsbHybridFailureRow(message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Assertive }
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.md),
    ) {
        Text(
            text = stringResource(R.string.settings_usb_recent_failure),
            style = MicaTheme.typography.monoSm,
            color = MicaTheme.colors.textTertiary,
        )
        Text(
            text = message,
            style = MicaTheme.typography.bodyMd,
            color = MicaTheme.colors.textPrimary,
            modifier = Modifier.padding(top = HifiSpacing.xxs),
        )
    }
}

@StringRes
private fun outputModeSubtitleRes(mode: UsbHybridOutputMode): Int = when (mode) {
    UsbHybridOutputMode.SharedPcm -> R.string.settings_usb_mode_shared_desc
    UsbHybridOutputMode.ExactPcm -> R.string.settings_usb_mode_exact_pcm_desc
    UsbHybridOutputMode.Dop -> R.string.settings_usb_mode_dop_desc
    UsbHybridOutputMode.NativeDsdExperimental -> R.string.settings_usb_mode_native_dsd_desc
}

private val UsbHybridOutputChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        UsbHybridOutputMode.SharedPcm.ordinal to stringResource(R.string.settings_usb_pref_mode_off),
        UsbHybridOutputMode.ExactPcm.ordinal to "USB Exact PCM",
        UsbHybridOutputMode.Dop.ordinal to "USB DoP",
        UsbHybridOutputMode.NativeDsdExperimental.ordinal to stringResource(R.string.settings_usb_mode_native_dsd),
    )

private val UsbHybridVolumeControlChoices: List<Pair<Int, String>>
    @Composable get() = listOf(
        UsbHybridVolumeControlMode.Auto.ordinal to stringResource(R.string.settings_usb_vol_auto),
        UsbHybridVolumeControlMode.Dac.ordinal to stringResource(R.string.settings_usb_vol_dac),
        UsbHybridVolumeControlMode.Digital.ordinal to stringResource(R.string.settings_usb_vol_digital),
        UsbHybridVolumeControlMode.Raw.ordinal to stringResource(R.string.settings_usb_vol_raw),
    )

private val UsbHybridDsdGainChoices = (-12..6).map { value ->
    value to if (value > 0) "+${value} dB" else "${value} dB"
}
