package com.mica.music.ui.screens.settings

import com.mica.music.R
import com.mica.music.data.preferences.UsbHybridOutputMode
import com.mica.music.usb.UsbPermissionStatus
import com.mica.music.usb.UsbPlaybackMode
import com.mica.music.usb.UsbPlaybackSnapshot
import com.mica.music.util.UiText

object UsbHybridSettingsPresentation {
    fun entrySummary(facts: UsbPlaybackSnapshot, selectedMode: UsbHybridOutputMode): UiText = when {
        facts.activeMode != null ->
            UiText.res(R.string.settings_usb_active_mode_format, modeLabel(facts.activeMode), formatLabel(facts))
        facts.failure != null ->
            UiText.res(R.string.settings_usb_pair_dot, preferenceModeLabel(selectedMode), facts.failure.code)
        facts.permission == UsbPermissionStatus.REQUESTED ->
            UiText.res(R.string.settings_usb_waiting_permission_entry, preferenceModeLabel(selectedMode))
        selectedMode == UsbHybridOutputMode.SharedPcm ->
            UiText.res(R.string.settings_usb_shared_entry)
        else ->
            UiText.res(R.string.settings_usb_inactive_entry, preferenceModeLabel(selectedMode))
    }

    fun statusLabel(facts: UsbPlaybackSnapshot): UiText = when {
        facts.activeMode != null -> UiText.res(R.string.settings_usb_active_mode, modeLabel(facts.activeMode))
        facts.failure != null -> UiText.res(R.string.settings_usb_stopped_code, facts.failure.code)
        facts.permission == UsbPermissionStatus.REQUESTED -> UiText.res(R.string.settings_usb_status_waiting_permission)
        facts.requestedMode == UsbPlaybackMode.SHARED_PCM -> UiText.res(R.string.settings_usb_status_shared)
        facts.permission == UsbPermissionStatus.GRANTED -> UiText.res(R.string.settings_usb_status_granted_inactive)
        facts.permission == UsbPermissionStatus.DENIED -> UiText.res(R.string.settings_usb_status_denied)
        else -> UiText.res(R.string.settings_usb_status_wait_retry)
    }

    fun formatLabel(facts: UsbPlaybackSnapshot): UiText = facts.streamFormat?.let { UiText.dynamic(it) } ?: when (facts.activeMode) {
        UsbPlaybackMode.USB_EXACT_PCM -> UiText.dynamic("PCM")
        UsbPlaybackMode.USB_DOP -> UiText.dynamic("DSD · DoP")
        UsbPlaybackMode.USB_NATIVE_DSD_EXPERIMENTAL -> UiText.dynamic("DSD · Native")
        UsbPlaybackMode.SHARED_PCM -> UiText.res(R.string.settings_usb_mode_off)
        null -> UiText.dynamic("--")
    }

    fun rateLabel(facts: UsbPlaybackSnapshot): String {
        val sampleRate = facts.sampleRate ?: return "--"
        return when {
            sampleRate >= 2_822_400 && sampleRate % 44_100 == 0 -> "DSD${sampleRate / 44_100}"
            sampleRate % 1_000 == 0 -> "${sampleRate / 1_000} kHz"
            sampleRate >= 1_000 -> "${sampleRate / 1_000.0} kHz"
            else -> "$sampleRate Hz"
        }
    }

    fun depthLabel(facts: UsbPlaybackSnapshot): String =
        facts.usbBitResolution?.let { "$it bit" } ?: "--"

    fun channelLabel(facts: UsbPlaybackSnapshot): String =
        facts.channels?.let { "$it ch" } ?: "--"

    fun targetLabel(facts: UsbPlaybackSnapshot): String = facts.identity?.let {
        "0x%04x:0x%04x".format(it.vendorId and 0xffff, it.productId and 0xffff)
    } ?: "--"

    fun permissionLabel(state: UsbPermissionStatus): UiText = when (state) {
        UsbPermissionStatus.NOT_REQUIRED -> UiText.res(R.string.settings_usb_perm_not_required)
        UsbPermissionStatus.REQUESTED -> UiText.res(R.string.settings_usb_perm_requested)
        UsbPermissionStatus.GRANTED -> UiText.res(R.string.settings_usb_perm_granted)
        UsbPermissionStatus.DENIED -> UiText.res(R.string.settings_usb_perm_denied)
    }

    fun yesNo(value: Boolean): UiText =
        UiText.res(if (value) R.string.settings_usb_yes else R.string.settings_usb_no)

    fun transportHealthLabel(facts: UsbPlaybackSnapshot): UiText = when {
        facts.activeMode == null -> UiText.res(R.string.settings_usb_health_standby)
        facts.telemetry?.isoErrorCount?.let { it > 0L } == true -> UiText.res(R.string.settings_usb_health_iso_error)
        facts.telemetry?.pendingOutputUrbs?.let { it > 0L } == true -> UiText.res(R.string.settings_usb_health_stable)
        else -> UiText.res(R.string.settings_usb_health_active)
    }

    fun lines(facts: UsbPlaybackSnapshot): List<UiText> = buildList {
        add(UiText.res(R.string.settings_usb_line_requested, modeLabel(facts.requestedMode)))
        add(
            UiText.res(
                R.string.settings_usb_line_status,
                facts.activeMode?.let { UiText.res(R.string.settings_usb_active_mode, modeLabel(it)) }
                    ?: UiText.res(R.string.settings_usb_inactive),
            ),
        )
        add(UiText.res(R.string.settings_usb_line_permission, permissionLabel(facts.permission)))
        add(UiText.res(R.string.settings_usb_line_claimed, yesNo(facts.claimed)))
        add(UiText.res(R.string.settings_usb_line_exclusive, yesNo(facts.exclusive)))
        add(UiText.res(R.string.settings_usb_line_transport_exact, yesNo(facts.transportExact)))
        add(UiText.res(R.string.settings_usb_line_signal_exact, yesNo(facts.signalExact)))
        if (facts.sampleRate != null && facts.channels != null) {
            add(
                UiText.res(
                    R.string.settings_usb_line_actual_format,
                    facts.streamFormat ?: "unknown",
                    facts.sampleRate,
                    facts.channels,
                    facts.usbBitResolution?.toString() ?: "?",
                ),
            )
        }
        add(UiText.res(R.string.settings_usb_line_epoch_session, facts.requestEpoch, facts.sessionId?.toString() ?: "-"))
        facts.failure?.let { add(UiText.res(R.string.settings_usb_line_failure, it.code, it.message)) }
        if (facts.requestedMode == UsbPlaybackMode.USB_NATIVE_DSD_EXPERIMENTAL ||
            facts.activeMode == UsbPlaybackMode.USB_NATIVE_DSD_EXPERIMENTAL
        ) {
            add(UiText.res(R.string.settings_usb_line_native_dsd_note))
        }
    }

    fun modeLabel(mode: UsbPlaybackMode): UiText = when (mode) {
        UsbPlaybackMode.SHARED_PCM -> UiText.res(R.string.settings_usb_mode_off)
        UsbPlaybackMode.USB_EXACT_PCM -> UiText.dynamic("USB Exact PCM")
        UsbPlaybackMode.USB_DOP -> UiText.dynamic("USB DoP")
        UsbPlaybackMode.USB_NATIVE_DSD_EXPERIMENTAL -> UiText.res(R.string.settings_usb_mode_native_dsd)
    }

    fun preferenceModeLabel(mode: UsbHybridOutputMode): UiText = when (mode) {
        UsbHybridOutputMode.SharedPcm -> UiText.res(R.string.settings_usb_pref_mode_off)
        UsbHybridOutputMode.ExactPcm -> UiText.dynamic("USB Exact PCM")
        UsbHybridOutputMode.Dop -> UiText.dynamic("USB DoP")
        UsbHybridOutputMode.NativeDsdExperimental -> UiText.res(R.string.settings_usb_mode_native_dsd)
    }
}
