package com.mica.music.playback

import androidx.media3.common.PlaybackException
import com.mica.music.R
import com.mica.music.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackErrorMapperTest {

    @Test
    fun unknownRuntimeErrorDoesNotExposeRawExceptionText() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Unexpected runtime error: renderer stack details",
                null,
                PlaybackException.ERROR_CODE_UNSPECIFIED,
            ),
            songTitle = "Test Song",
        )

        assertEquals(UiText.res(R.string.playback_error_generic_inline), presentation.inlineMessage)
        assertNull(presentation.snackbarMessage)
    }

    @Test
    fun permissionErrorProvidesShortInlineAndActionableSnackbarMessages() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "SecurityException: provider denied access",
                null,
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            ),
            songTitle = "Test Song",
        )

        assertEquals(UiText.res(R.string.playback_error_no_permission_inline), presentation.inlineMessage)
        assertEquals(
            UiText.res(
                R.string.playback_error_with_song,
                "Test Song",
                UiText.res(R.string.playback_error_no_permission_snackbar),
            ),
            presentation.snackbarMessage,
        )
    }

    @Test
    fun decoderFailureStaysInlineWithoutSnackbar() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "FFmpeg decoder emitted a long internal error",
                null,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
            ),
            songTitle = "Test Song",
        )

        assertEquals(UiText.res(R.string.playback_error_decode_failed_inline), presentation.inlineMessage)
        assertNull(presentation.snackbarMessage)
    }
    @Test
    fun usbTransportDisconnectIsNotReportedAsFileReadFailure() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "USB DSD write failed: No such device",
                null,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            ),
            songTitle = "Test Song",
        )

        assertEquals(UiText.res(R.string.playback_error_usb_disconnected_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_usb_disconnected_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun usbTransportFailureGetsUsbOutputMessage() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "USB DSD session did not become active",
                null,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            ),
            songTitle = "Test Song",
        )

        assertEquals(UiText.res(R.string.playback_error_usb_output_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_usb_output_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun exactPcmRejectingDsdGetsActionableModeMessage() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "FfmpegAudioRenderer[DsdOnly] error",
                IllegalStateException("USB Exact PCM accepts only integer PCM16/PCM24/PCM32; encoding=4"),
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            ),
            songTitle = "DSD64",
        )

        assertEquals(UiText.res(R.string.playback_error_usb_exact_pcm_inline), presentation.inlineMessage)
        assertEquals(
            UiText.res(R.string.playback_error_usb_exact_pcm_snackbar),
            presentation.snackbarMessage,
        )
    }

    @Test
    fun remoteAuthFailurePointsToCredentialUpdate() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("SMB authentication failed"),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            ),
            songTitle = "AIZO",
            isRemote = true,
        )

        assertEquals(UiText.res(R.string.playback_error_remote_auth_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_remote_auth_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun remoteHttpUnauthorizedIsAuthNotNetworkTimeout() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("Response code: 401"),
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            ),
            songTitle = "AIZO",
            isRemote = true,
        )

        assertEquals(UiText.res(R.string.playback_error_remote_auth_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_remote_auth_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun missingRemoteResolutionIsSourceUnavailable() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("Remote playback request is unavailable"),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            ),
            songTitle = "AIZO",
        )

        assertEquals(UiText.res(R.string.playback_error_remote_unavailable_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_remote_unavailable_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun remoteHttpNotFoundAsksToResync() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("Response code: 404"),
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            ),
            songTitle = "AIZO",
            isRemote = true,
        )

        assertEquals(UiText.res(R.string.playback_error_remote_not_found_inline), presentation.inlineMessage)
        assertEquals(
            UiText.res(
                R.string.playback_error_with_song,
                "AIZO",
                UiText.res(R.string.playback_error_remote_not_found_snackbar),
            ),
            presentation.snackbarMessage,
        )
    }

    @Test
    fun remoteHttpServerErrorIsNotReportedAsTimeout() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("Response code: 500"),
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            ),
            songTitle = "AIZO",
            isRemote = true,
        )

        assertEquals(UiText.res(R.string.playback_error_remote_server_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_remote_server_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun remoteUnspecifiedIoDoesNotUseLocalFileCopy() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("SMB file open failed"),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            ),
            songTitle = "AIZO",
            isRemote = true,
        )

        assertEquals(UiText.res(R.string.playback_error_remote_io_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_remote_io_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun remoteNetworkTimeoutKeepsExistingNetworkCopy() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("failed to connect"),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            ),
            songTitle = "AIZO",
            isRemote = true,
        )

        assertEquals(UiText.res(R.string.playback_error_network_inline), presentation.inlineMessage)
        assertEquals(UiText.res(R.string.playback_error_network_snackbar), presentation.snackbarMessage)
    }

    @Test
    fun localUnspecifiedIoStillUsesFileReadCopy() {
        val presentation = PlaybackErrorMapper.toPresentation(
            PlaybackException(
                "Source error",
                java.io.IOException("read failed"),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            ),
            songTitle = "Local Song",
        )

        assertEquals(UiText.res(R.string.playback_error_io_read_inline), presentation.inlineMessage)
        assertNull(presentation.snackbarMessage)
    }

}
