package com.mica.music.media

import android.content.Context
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import com.mica.music.R
import com.mica.music.media.dsf.DsfFormat
import com.mica.music.diagnostics.PlaybackCapabilityLine
import com.mica.music.diagnostics.PlaybackCapabilityReport
import com.mica.music.diagnostics.PlaybackCapabilityReportProvider
import com.mica.music.util.DiagnosticLog

/**
 * 汇总 Exo（media3-ffmpeg-decoder）运行时能力，供关于页与诊断日志使用。
 */
@UnstableApi
object PlaybackCapabilityDiagnostics {

    private const val EXO_FFMPEG_COORDINATES = "org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1"

    fun report(context: Context): PlaybackCapabilityReport {
        val lines = mutableListOf<PlaybackCapabilityLine>()
        lines += exoFfmpegLines(context)
        lines += routingLines(context)
        return PlaybackCapabilityReport(lines)
    }

    fun logStartup(context: Context) {
        val report = report(context)
        DiagnosticLog.event("PlaybackCapability", report.asLogText())
    }

    private fun exoFfmpegLines(context: Context): List<PlaybackCapabilityLine> {
        val available = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
        val version = if (available) {
            runCatching { FfmpegLibrary.getVersion() }.getOrNull()
                ?: context.getString(R.string.diag_unknown)
        } else {
            context.getString(R.string.diag_unavailable)
        }
        val dsdNativeSupported = hasNativeDecoder("dsd_lsbf_planar")
        val dsdNative = nativeDecoderSupport(context, "dsd_lsbf_planar", available, dsdNativeSupported)
        val dsdMimeSupported = supportsFormat(DsfFormat.MIME_DSF, available)
        val dsdMime = formatSupport(context, DsfFormat.MIME_DSF)
        val coordinates = when {
            available && dsdNativeSupported && dsdMimeSupported ->
                context.getString(R.string.diag_ffmpeg_local_dsd)
            available -> EXO_FFMPEG_COORDINATES
            else -> context.getString(R.string.diag_ffmpeg_local_missing)
        }
        return listOf(
            PlaybackCapabilityLine(
                context.getString(R.string.diag_label_playback_backend),
                context.getString(R.string.diag_value_playback_backend),
            ),
            PlaybackCapabilityLine(context.getString(R.string.diag_label_exo_ffmpeg), coordinates),
            PlaybackCapabilityLine(
                "libffmpegJNI",
                if (available) {
                    context.getString(R.string.diag_loaded_version, version)
                } else {
                    context.getString(R.string.diag_not_loaded)
                },
            ),
            PlaybackCapabilityLine("Exo · native dsd_lsbf_planar", dsdNative),
            PlaybackCapabilityLine("Exo · DSD (audio/dsd)", dsdMime),
            PlaybackCapabilityLine("Exo · ALAC", formatSupport(context, MimeTypes.AUDIO_ALAC)),
            PlaybackCapabilityLine("Exo · FLAC", formatSupport(context, MimeTypes.AUDIO_FLAC)),
            PlaybackCapabilityLine(
                context.getString(R.string.diag_label_exo_dsf_container),
                formatSupport(context, DsfFormat.MIME_CONTAINER_DSF),
            ),
        )
    }

    private fun hasNativeDecoder(codecName: String): Boolean = runCatching {
        val method = FfmpegLibrary::class.java.getDeclaredMethod(
            "ffmpegHasDecoder",
            String::class.java,
        )
        method.isAccessible = true
        method.invoke(null, codecName) as Boolean
    }.getOrDefault(false)

    private fun nativeDecoderSupport(
        context: Context,
        codecName: String,
        available: Boolean = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false),
        hasDecoder: Boolean = hasNativeDecoder(codecName),
    ): String {
        if (!available) {
            return context.getString(R.string.diag_extension_not_loaded)
        }
        return if (hasDecoder) {
            context.getString(R.string.diag_native_compiled)
        } else {
            context.getString(R.string.diag_native_not_compiled)
        }
    }

    private fun routingLines(context: Context): List<PlaybackCapabilityLine> = listOf(
        PlaybackCapabilityLine(
            context.getString(R.string.diag_label_dsf_route),
            context.getString(R.string.diag_value_dsf_route),
        ),
        PlaybackCapabilityLine(
            context.getString(R.string.diag_label_dff_route),
            context.getString(R.string.diag_value_dff_route),
        ),
        PlaybackCapabilityLine(
            context.getString(R.string.diag_label_alac_route),
            context.getString(R.string.diag_value_alac_route),
        ),
        PlaybackCapabilityLine(
            context.getString(R.string.diag_label_exo_dsd_note),
            context.getString(R.string.diag_value_exo_dsd_note),
        ),
    )

    private fun supportsFormat(mimeType: String?, available: Boolean): Boolean {
        if (mimeType.isNullOrBlank() || !available) return false
        return runCatching { FfmpegLibrary.supportsFormat(mimeType) }.getOrDefault(false)
    }

    private fun formatSupport(context: Context, mimeType: String?): String {
        if (mimeType.isNullOrBlank()) return context.getString(R.string.diag_mime_undefined)
        val available = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
        if (!available) {
            return context.getString(R.string.diag_extension_not_loaded)
        }
        val supported = runCatching { FfmpegLibrary.supportsFormat(mimeType) }.getOrDefault(false)
        return if (supported) {
            context.getString(R.string.diag_supported)
        } else {
            context.getString(R.string.diag_unsupported)
        }
    }
}
internal class MediaPlaybackCapabilityReportProvider(
    private val context: Context,
) : PlaybackCapabilityReportProvider {
    override fun report(): PlaybackCapabilityReport = PlaybackCapabilityDiagnostics.report(context)
}