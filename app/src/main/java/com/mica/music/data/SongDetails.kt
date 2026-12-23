package com.mica.music.data

import android.content.Context
import com.mica.music.R
import com.mica.music.util.MetadataSentinels
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10

data class SongDetailRow(
    val label: String,
    val value: String,
)

object SongDetails {

    fun buildRows(context: Context, song: Song, library: MusicLibrary): List<SongDetailRow> = buildList {
        addAll(listOf(
        SongDetailRow(context.getString(R.string.song_detail_title), MetadataSentinels.displayTitle(context, song.title)),
        SongDetailRow(context.getString(R.string.song_detail_artist), MetadataSentinels.displayArtist(context, ArtistNames.normalizeDisplay(song.artist))),
        SongDetailRow(context.getString(R.string.song_detail_album), MetadataSentinels.displayAlbum(context, song.album)),
        SongDetailRow(context.getString(R.string.song_detail_album_artist), song.albumArtist.ifBlank { "—" }),
        SongDetailRow(context.getString(R.string.song_detail_disc_number), trackNumberLabel(song.discNumber)),
        SongDetailRow(context.getString(R.string.song_detail_track_number), trackNumberLabel(song.trackNumber)),
        SongDetailRow(context.getString(R.string.song_detail_date), releaseDateLabel(song.year, song.releaseDate)),
        SongDetailRow(context.getString(R.string.song_detail_media_source), mediaSourceLabel(context, song, library)),
        SongDetailRow(context.getString(R.string.song_detail_play_count), song.playCount.toString()),
        SongDetailRow(context.getString(R.string.song_detail_total_listen_time), formatListenMinutes(context, song.totalListenSeconds)),
        SongDetailRow(context.getString(R.string.song_detail_duration), song.durationLabel),
        SongDetailRow(context.getString(R.string.song_detail_bitrate), song.metadata.bitrateLabel),
        SongDetailRow(context.getString(R.string.song_detail_sample_rate), sampleRateLabel(song.metadata)),
        SongDetailRow(context.getString(R.string.song_detail_bit_depth), bitDepthLabel(song.metadata.bitsPerSample)),
        SongDetailRow(context.getString(R.string.song_detail_integrated_loudness), loudnessLabel(context, song)),
        SongDetailRow(context.getString(R.string.song_detail_sample_peak), loudnessPeakLabel(song)),
        SongDetailRow(context.getString(R.string.song_detail_normalization_gain), loudnessGainLabel(song)),
        SongDetailRow(context.getString(R.string.song_detail_size), formatFileSize(song.sizeBytes)),
        SongDetailRow(context.getString(R.string.song_detail_format), song.metadata.containerName.ifBlank { "—" }),
        SongDetailRow(context.getString(R.string.song_detail_path), displayPath(song)),
        SongDetailRow(context.getString(R.string.song_detail_file_name), song.fileName.ifBlank { "—" }),
        SongDetailRow(
            context.getString(R.string.song_detail_codec_settings),
            song.codecLabel.ifBlank { song.metadata.playbackMimeType }.ifBlank { "—" },
        ),
        SongDetailRow(context.getString(R.string.song_detail_copyright), song.copyright.ifBlank { "—" }),
        SongDetailRow(context.getString(R.string.song_detail_comment), song.comment.ifBlank { "—" }),
        SongDetailRow(context.getString(R.string.song_detail_date_added), formatTimestamp(song.dateAddedMs)),
        SongDetailRow(context.getString(R.string.song_detail_date_modified), formatTimestamp(song.dateModifiedMs)),
        ))
    }

    fun mediaSourceLabel(context: Context, song: Song, library: MusicLibrary): String = when {
        song.isRemote -> context.getString(R.string.media_source_remote)
        song.id.startsWith("ms_") -> context.getString(R.string.media_source_mediastore)
        song.id.startsWith("doc_") -> {
            val folder = library.libraryFolderLabel
            if (folder.isNullOrBlank()) {
                context.getString(R.string.media_source_folder_saf)
            } else {
                context.getString(R.string.media_source_folder_named, folder)
            }
        }
        library.lastScanSource == ScanSource.FOLDER -> context.getString(R.string.media_source_folder_scan)
        else -> context.getString(R.string.media_source_mediastore)
    }

    private fun sampleRateLabel(metadata: TrackMetadata): String {
        if (DsdSupport.isDsdMetadata(metadata)) {
            return DsdSupport.rateLabel(metadata.sampleRateHz) ?: "—"
        }
        return sampleRateOnly(metadata.sampleRateHz)
    }

    private fun sampleRateOnly(sampleRateHz: Int): String {
        if (sampleRateHz <= 0) return "—"
        val khz = sampleRateHz / 1000.0
        return if (kotlin.math.abs(khz - khz.toInt()) < 0.05) {
            "${khz.toInt()} kHz"
        } else {
            "%.1f kHz".format(khz)
        }
    }

    private fun bitDepthLabel(bits: Int?): String =
        bits?.takeIf { it > 0 }?.let { "$it bit" } ?: "—"

    private fun loudnessLabel(context: Context, song: Song): String =
        song.loudnessAnalysis.takeIf { it.matches(song) }?.integratedLufs
            ?.let { context.getString(R.string.song_detail_loudness_mica, it) }
            ?: "—"

    private fun loudnessPeakLabel(song: Song): String =
        song.loudnessAnalysis.takeIf { it.matches(song) }?.samplePeak
            ?.takeIf { it > 0f }
            ?.let { peak -> "%.2f dBFS".format(20.0 * log10(peak.toDouble())) }
            ?: "—"

    private fun loudnessGainLabel(song: Song): String =
        song.loudnessAnalysis.takeIf { it.matches(song) }?.trackGainDb
            ?.let { "%+.1f dB".format(it) }
            ?: "—"

    fun formatFileSize(bytes: Long): String = when {
        bytes <= 0L -> "—"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }

    fun formatTimestamp(ms: Long): String {
        if (ms <= 0L) return "—"
        val pattern = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return pattern.format(Date(ms))
    }

    fun formatListenMinutes(context: Context, seconds: Long): String {
        val minutes = seconds.coerceAtLeast(0L) / 60L
        return context.resources.getQuantityString(
            R.plurals.song_detail_listen_minutes,
            minutes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            minutes,
        )
    }

    fun trackNumberLabel(trackNumber: Int): String =
        trackNumber.takeIf { it > 0 }?.toString() ?: "—"

    fun releaseDateLabel(year: Int, releaseDate: String): String =
        ReleaseDates.displayLabel(year, releaseDate).ifBlank { "—" }

    fun displayPath(song: Song): String {
        if (song.filePath.isNotBlank()) return song.filePath
        if (song.folderPath.isNotBlank() && song.fileName.isNotBlank()) {
            return "${song.folderPath.trimEnd('/')}/${song.fileName}"
        }
        if (song.folderPath.isNotBlank()) return song.folderPath
        return song.mediaUri
    }
}
