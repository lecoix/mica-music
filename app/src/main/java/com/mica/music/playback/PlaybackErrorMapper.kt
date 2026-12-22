package com.mica.music.playback

import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import com.mica.music.R
import com.mica.music.util.UiText

data class PlaybackErrorPresentation(
    val inlineMessage: UiText,
    val snackbarMessage: UiText? = null,
)

object PlaybackErrorMapper {

    fun toPresentation(
        error: PlaybackException,
        songTitle: String?,
        isRemote: Boolean = false,
    ): PlaybackErrorPresentation {
        usbPresentation(error)?.let { return it }
        remotePresentation(error, songTitle, isRemote)?.let { return it }
        return when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> networkUnavailable()

        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> PlaybackErrorPresentation(
            inlineMessage = UiText.res(R.string.playback_error_file_not_found_inline),
            snackbarMessage = withSong(songTitle, R.string.playback_error_file_not_found_snackbar),
        )

        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> PlaybackErrorPresentation(
            inlineMessage = UiText.res(R.string.playback_error_no_permission_inline),
            snackbarMessage = withSong(songTitle, R.string.playback_error_no_permission_snackbar),
        )

        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        -> PlaybackErrorPresentation(inlineMessage = UiText.res(R.string.playback_error_io_read_inline))

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        -> PlaybackErrorPresentation(
            inlineMessage = UiText.res(R.string.playback_error_format_unsupported_inline),
            snackbarMessage = withSong(songTitle, R.string.playback_error_format_unsupported_snackbar),
        )

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        -> PlaybackErrorPresentation(
            inlineMessage = UiText.res(R.string.playback_error_codec_unsupported_inline),
            snackbarMessage = withSong(songTitle, R.string.playback_error_codec_unsupported_snackbar),
        )

        PlaybackException.ERROR_CODE_DECODING_FAILED ->
            PlaybackErrorPresentation(inlineMessage = UiText.res(R.string.playback_error_decode_failed_inline))

        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        -> PlaybackErrorPresentation(
            inlineMessage = UiText.res(R.string.playback_error_audio_output_inline),
            snackbarMessage = UiText.res(R.string.playback_error_audio_output_snackbar),
        )

        PlaybackException.ERROR_CODE_REMOTE_ERROR -> PlaybackErrorPresentation(
            inlineMessage = UiText.res(R.string.playback_error_service_inline),
            snackbarMessage = UiText.res(R.string.playback_error_service_snackbar),
        )

        else -> PlaybackErrorPresentation(inlineMessage = UiText.res(R.string.playback_error_generic_inline))
        }
    }

    private fun remotePresentation(
        error: PlaybackException,
        songTitle: String?,
        isRemote: Boolean,
    ): PlaybackErrorPresentation? {
        val messages = causeMessages(error)
        val httpCode = httpResponseCode(messages)
        val remoteTransport = isRemote || httpCode != null || messages.any(::looksRemoteTransport)
        if (httpCode == 401 || httpCode == 403 ||
            messages.any { it.contains("authentication failed", ignoreCase = true) } ||
            (isRemote && error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION)
        ) {
            return PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_remote_auth_inline),
                snackbarMessage = UiText.res(R.string.playback_error_remote_auth_snackbar),
            )
        }
        if (messages.any { message ->
                message.contains("Remote playback request is unavailable") ||
                    message.contains("credential is unavailable", ignoreCase = true) ||
                    message.contains("share or configured path is unavailable", ignoreCase = true)
            }
        ) {
            return PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_remote_unavailable_inline),
                snackbarMessage = UiText.res(R.string.playback_error_remote_unavailable_snackbar),
            )
        }
        if (httpCode == 404 || (isRemote && error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)) {
            return PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_remote_not_found_inline),
                snackbarMessage = withSong(songTitle, R.string.playback_error_remote_not_found_snackbar),
            )
        }
        if (httpCode != null || (isRemote && error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)) {
            return PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_remote_server_inline),
                snackbarMessage = UiText.res(R.string.playback_error_remote_server_snackbar),
            )
        }
        if (!remoteTransport) return null
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        ) {
            return null
        }
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
        ) {
            if (messages.any { it.contains("connection failed", ignoreCase = true) }) {
                return networkUnavailable()
            }
            return PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_remote_io_inline),
                snackbarMessage = UiText.res(R.string.playback_error_remote_io_snackbar),
            )
        }
        return null
    }

    private fun usbPresentation(error: Throwable): PlaybackErrorPresentation? {
        val messages = causeMessages(error)
        if (messages.any { it.contains("USB Exact PCM accepts only integer PCM", ignoreCase = true) }) {
            return PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_usb_exact_pcm_inline),
                snackbarMessage = UiText.res(R.string.playback_error_usb_exact_pcm_snackbar),
            )
        }
        val looksUsb = messages.any { message ->
            message.contains("USB", ignoreCase = true) ||
                message.contains("usbfs", ignoreCase = true) ||
                message.contains("SESSION_RETIRED", ignoreCase = true) ||
                message.contains("STALE_SESSION", ignoreCase = true) ||
                message.contains("TARGET_MISSING", ignoreCase = true)
        }
        if (!looksUsb) return null
        val disconnected = messages.any { message ->
            message.contains("No such device", ignoreCase = true) ||
                message.contains("ENODEV", ignoreCase = true) ||
                message.contains("TARGET_MISSING", ignoreCase = true) ||
                message.contains("SESSION_RETIRED", ignoreCase = true) ||
                message.contains("STALE_SESSION", ignoreCase = true)
        }
        return if (disconnected) {
            PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_usb_disconnected_inline),
                snackbarMessage = UiText.res(R.string.playback_error_usb_disconnected_snackbar),
            )
        } else {
            PlaybackErrorPresentation(
                inlineMessage = UiText.res(R.string.playback_error_usb_output_inline),
                snackbarMessage = UiText.res(R.string.playback_error_usb_output_snackbar),
            )
        }
    }

    private fun networkUnavailable(): PlaybackErrorPresentation = PlaybackErrorPresentation(
        inlineMessage = UiText.res(R.string.playback_error_network_inline),
        snackbarMessage = UiText.res(R.string.playback_error_network_snackbar),
    )

    private fun looksRemoteTransport(message: String): Boolean =
        message.contains("SMB ", ignoreCase = true) ||
            message.contains("WebDAV", ignoreCase = true) ||
            message.contains("Navidrome", ignoreCase = true) ||
            message.contains("mica-remote", ignoreCase = true) ||
            message.contains("Remote playback", ignoreCase = true)

    private fun httpResponseCode(messages: List<String>): Int? {
        val pattern = Regex("""Response code:\s*(\d+)""")
        for (message in messages) {
            pattern.find(message)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun causeMessages(error: Throwable): List<String> =
        generateSequence(error) { it.cause }.mapNotNull(Throwable::message).toList()

    private fun withSong(songTitle: String?, @StringRes messageRes: Int): UiText {
        val base = UiText.res(messageRes)
        return songTitle?.takeIf(String::isNotBlank)?.let {
            UiText.res(R.string.playback_error_with_song, it, base)
        } ?: base
    }
}
