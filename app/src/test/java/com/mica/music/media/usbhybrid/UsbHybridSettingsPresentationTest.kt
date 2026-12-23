package com.mica.music.media.usbhybrid

import com.mica.music.R
import com.mica.music.data.preferences.UsbHybridOutputMode
import com.mica.music.ui.screens.settings.UsbHybridSettingsPresentation
import com.mica.music.usb.UsbPermissionStatus
import com.mica.music.usb.UsbPlaybackMode
import com.mica.music.usb.UsbPlaybackSnapshot
import com.mica.music.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbHybridSettingsPresentationTest {
    @Test
    fun requestedModeIsNotPresentedAsActiveWithoutOwnerEvidence() {
        val lines = UsbHybridSettingsPresentation.lines(
            UsbPlaybackSnapshot(
                requestEpoch = 8,
                requestedMode = UsbPlaybackMode.USB_EXACT_PCM,
                permission = UsbPermissionStatus.GRANTED,
            ),
        )

        assertTrue(
            lines.contains(
                UiText.res(R.string.settings_usb_line_status, UiText.res(R.string.settings_usb_inactive)),
            ),
        )
        assertFalse(
            lines.any {
                it is UiText.StringResource &&
                    it.resId == R.string.settings_usb_line_status &&
                    (it.args.firstOrNull() as? UiText.StringResource)?.resId == R.string.settings_usb_active_mode
            },
        )
    }

    @Test
    fun exactnessDimensionsRemainSeparate() {
        val lines = UsbHybridSettingsPresentation.lines(
            UsbPlaybackSnapshot(
                requestEpoch = 9,
                requestedMode = UsbPlaybackMode.USB_EXACT_PCM,
                activeMode = UsbPlaybackMode.USB_EXACT_PCM,
                sessionId = 41,
                permission = UsbPermissionStatus.GRANTED,
                claimed = true,
                exclusive = true,
                transportExact = true,
                signalExact = false,
                sourceEncoding = 4,
                usbBitResolution = 32,
                sampleRate = 96_000,
                channels = 2,
            ),
        )

        assertTrue(lines.contains(UiText.res(R.string.settings_usb_line_exclusive, UiText.res(R.string.settings_usb_yes))))
        assertTrue(lines.contains(UiText.res(R.string.settings_usb_line_transport_exact, UiText.res(R.string.settings_usb_yes))))
        assertTrue(lines.contains(UiText.res(R.string.settings_usb_line_signal_exact, UiText.res(R.string.settings_usb_no))))
    }

    @Test
    fun nativeModeAlwaysDisclosesExperimentalQualification() {
        val lines = UsbHybridSettingsPresentation.lines(
            UsbPlaybackSnapshot(requestedMode = UsbPlaybackMode.USB_NATIVE_DSD_EXPERIMENTAL),
        )

        assertTrue(
            lines.contains(
                UiText.res(R.string.settings_usb_line_requested, UiText.res(R.string.settings_usb_mode_native_dsd)),
            ),
        )
        assertTrue(lines.contains(UiText.res(R.string.settings_usb_line_native_dsd_note)))
    }

    @Test
    fun selectedPreferenceIsNotPresentedAsActiveWithoutOwnerFacts() {
        val summary = UsbHybridSettingsPresentation.entrySummary(
            facts = UsbPlaybackSnapshot(),
            selectedMode = UsbHybridOutputMode.ExactPcm,
        )

        assertEquals(
            UiText.res(R.string.settings_usb_inactive_entry, UiText.dynamic("USB Exact PCM")),
            summary,
        )
    }

    @Test
    fun activeSummaryUsesNegotiatedOwnerFormat() {
        val facts = UsbPlaybackSnapshot(
            requestedMode = UsbPlaybackMode.USB_DOP,
            activeMode = UsbPlaybackMode.USB_DOP,
            streamFormat = "DoP DSD64",
            sampleRate = 2_822_400,
            usbBitResolution = 24,
            channels = 2,
        )

        assertEquals(
            UiText.res(
                R.string.settings_usb_active_mode_format,
                UiText.dynamic("USB DoP"),
                UiText.dynamic("DoP DSD64"),
            ),
            UsbHybridSettingsPresentation.entrySummary(facts, UsbHybridOutputMode.Dop),
        )
        assertEquals("DSD64", UsbHybridSettingsPresentation.rateLabel(facts))
    }

    @Test
    fun transportHealthDoesNotInventTelemetry() {
        assertEquals(
            UiText.res(R.string.settings_usb_health_active),
            UsbHybridSettingsPresentation.transportHealthLabel(
                UsbPlaybackSnapshot(activeMode = UsbPlaybackMode.USB_EXACT_PCM),
            ),
        )
    }
}
