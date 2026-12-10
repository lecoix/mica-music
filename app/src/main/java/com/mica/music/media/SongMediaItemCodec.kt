package com.mica.music.media

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.mica.music.data.LoudnessAnalysis
import com.mica.music.data.LyricsDocument
import com.mica.music.data.PlaybackMimeResolver
import com.mica.music.data.Song
import com.mica.music.data.SongSource
import com.mica.music.data.TrackMetadata
import java.security.MessageDigest

object SongMediaItemCodec {
    private const val PREFIX = "mica.song."
    private const val METADATA_REVISION = "${PREFIX}metadataRevision"
    private const val LYRICS_REVISION = "${PREFIX}lyricsRevision"
    private const val SOURCE = "${PREFIX}source"

    internal fun canonicalTitleExtraKey(): String = "${PREFIX}title"

    fun metadataRevision(song: Song): String =
        metadataRevision(song, lyricsRevision(song))

    private val emptyLyrics = LyricsDocument()

    private fun Song.queueMetadata(): Song = copy(
        playCount = 0,
        totalListenSeconds = 0L,
        lastPlayedAtMs = 0L,
        metadataScanVersion = 0,
        lyricsDocument = emptyLyrics,
        lyricsLoaded = false,
    )

    private fun metadataRevision(song: Song, lyricsRevision: String): String =
        sha256(song.queueMetadata().toString() + lyricsRevision)

    internal fun hasSameQueueMetadata(first: Song, second: Song): Boolean {
        if (first === second) return true
        if (first.isRemote && second.isRemote) return RemoteMediaItemCodec.hasSameMetadata(first, second)
        if (first.queueMetadata() != second.queueMetadata()) return false
        if (first.lyricsLoaded && second.lyricsLoaded) return first.lyricsDocument == second.lyricsDocument
        return lyricsRevision(first) == lyricsRevision(second)
    }

    internal fun matchesQueueMetadata(item: MediaItem, song: Song): Boolean =
        if (song.isRemote) RemoteMediaItemCodec.matchesMetadata(item, song)
        else metadataRevision(item) == metadataRevision(song)

    fun metadataRevision(item: MediaItem): String? = item.mediaMetadata.extras?.getString(METADATA_REVISION)

    internal fun metadataRevisionFromMetadata(metadata: MediaMetadata): String? =
        metadata.extras?.getString(METADATA_REVISION)

    fun lyricsRevision(item: MediaItem): String =
        item.mediaMetadata.extras?.getString(LYRICS_REVISION).orEmpty()

    fun encode(song: Song, includeUri: Boolean = true): MediaItem {
        val artworkUri = song.albumArtUri?.let { raw ->
            runCatching { Uri.parse(raw) }.getOrNull()
        }
        return encode(song, includeUri, artworkUri)
    }

    internal fun encodeForSession(
        context: Context,
        song: Song,
        device: SystemMediaArtworkResolver.DeviceProfile =
            SystemMediaArtworkResolver.DeviceProfile.current(),
        includeUri: Boolean = true,
    ): MediaItem = encode(
        song = song,
        includeUri = includeUri,
        artworkUri = SystemMediaArtworkResolver.resolve(context, song.albumArtUri, device),
    )

    private fun encode(
        song: Song,
        includeUri: Boolean,
        artworkUri: Uri?,
    ): MediaItem {
        val extras = buildExtras(song)
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .setAlbumArtist(song.albumArtist)
            .setDurationMs(song.durationSec.coerceAtLeast(0) * 1000L)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .apply {
                artworkUri?.let(::setArtworkUri)
            }
            .build()
        val builder = MediaItem.Builder()
            .setMediaId(song.id)
            .setMediaMetadata(metadata)
        if (includeUri) {
            val mime = PlaybackMimeResolver.resolve(
                storeMime = song.metadata.playbackMimeType,
                probeMime = song.metadata.playbackMimeType,
                displayName = song.fileName,
                mediaUri = song.mediaUri,
                containerName = song.metadata.containerName,
            )
            builder.setUri(song.mediaUri).setMimeType(mime)
        }
        return builder.build()
    }

    private fun buildExtras(song: Song): Bundle {
        val lyricsRevision = lyricsRevision(song)
        return Bundle().apply {
            putString(canonicalTitleExtraKey(), song.title)
            putString("${PREFIX}artist", song.artist)
            putString("${PREFIX}album", song.album)
            putString("${PREFIX}albumArtist", song.albumArtist)
            putInt("${PREFIX}durationSec", song.durationSec)
            putString("${PREFIX}container", song.metadata.containerName)
            putInt("${PREFIX}sampleRateHz", song.metadata.sampleRateHz)
            putInt("${PREFIX}bitsPerSample", song.metadata.bitsPerSample ?: -1)
            putInt("${PREFIX}bitrateKbps", song.metadata.bitrateKbps)
            putInt("${PREFIX}channelCount", song.metadata.channelCount)
            putString("${PREFIX}mime", song.metadata.playbackMimeType)
            putString("${PREFIX}albumArtUri", song.albumArtUri)
            putString("${PREFIX}videoCoverUri", song.videoCoverUri)
            putString("${PREFIX}videoCoverRevision", song.videoCoverRevision)
            putString(MusicVideoMediaSourceFactory.MUSIC_VIDEO_URI_EXTRA, song.musicVideoUri)
            putString("${PREFIX}musicVideoRevision", song.musicVideoRevision)
            putString(SOURCE, song.source.name)
            putInt("${PREFIX}coverColorArgb", song.coverColorArgb)
            putString("${PREFIX}mediaUri", song.mediaUri)
            putString("${PREFIX}playbackUri", song.playbackUri)
            putString("${PREFIX}fileName", song.fileName)
            putLong("${PREFIX}sizeBytes", song.sizeBytes)
            putInt("${PREFIX}year", song.year)
            putString("${PREFIX}releaseDate", song.releaseDate)
            putInt("${PREFIX}trackNumber", song.trackNumber)
            putInt("${PREFIX}discNumber", song.discNumber)
            putString("${PREFIX}folderPath", song.folderPath)
            putString("${PREFIX}filePath", song.filePath)
            putString("${PREFIX}copyright", song.copyright)
            putString("${PREFIX}codecLabel", song.codecLabel)
            putLong("${PREFIX}dateAddedMs", song.dateAddedMs)
            putLong("${PREFIX}dateModifiedMs", song.dateModifiedMs)
            putString("${PREFIX}externalLyricsSignature", song.externalLyricsSignature)
            putInt("${PREFIX}playCount", song.playCount)
            putLong("${PREFIX}totalListenSeconds", song.totalListenSeconds)
            putLong("${PREFIX}lastPlayedAtMs", song.lastPlayedAtMs)
            song.replayGain.trackGainDb?.let { putFloat("${PREFIX}replayGainTrackDb", it) }
            song.replayGain.trackPeak?.let { putFloat("${PREFIX}replayGainTrackPeak", it) }
            song.replayGain.albumGainDb?.let { putFloat("${PREFIX}replayGainAlbumDb", it) }
            song.replayGain.albumPeak?.let { putFloat("${PREFIX}replayGainAlbumPeak", it) }
            song.loudnessAnalysis.integratedLufs?.let { putFloat("${PREFIX}loudnessIntegratedLufs", it) }
            song.loudnessAnalysis.samplePeak?.let { putFloat("${PREFIX}loudnessSamplePeak", it) }
            song.loudnessAnalysis.trackGainDb?.let { putFloat("${PREFIX}loudnessTrackGainDb", it) }
            putLong("${PREFIX}loudnessSourceSizeBytes", song.loudnessAnalysis.sourceSizeBytes)
            putLong("${PREFIX}loudnessSourceModifiedMs", song.loudnessAnalysis.sourceModifiedMs)
            putInt("${PREFIX}loudnessAnalyzerRevision", song.loudnessAnalysis.analyzerRevision)
            putString(LYRICS_REVISION, lyricsRevision)
            putString(METADATA_REVISION, metadataRevision(song, lyricsRevision))
        }
    }

    private fun lyricsRevision(song: Song): String =
        if (song.lyricsLoaded) sha256(song.lyricsDocument.toString()) else song.lyricsCacheRevision

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(bytes.size * 2) {
            bytes.forEach { byte ->
                val value = byte.toInt() and 0xff
                append(HEX[value ushr 4])
                append(HEX[value and 0x0f])
            }
        }
    }

    private const val HEX = "0123456789abcdef"

    fun decode(item: MediaItem): Song? {
        if (com.mica.music.data.remote.RemoteMediaMetadataExtras.isTrustedProjection(item.mediaMetadata.extras)) {
            return RemoteMediaItemCodec.decode(item)
        }
        if (ExternalMediaItemCodec.isExternal(item)) {
            return ExternalMediaItemCodec.decode(item)
        }
        val metadata = item.mediaMetadata ?: return null
        val extras = metadata.extras ?: return null
        val mediaUri = extras.getString("${PREFIX}mediaUri").orEmpty()
        if (item.mediaId.isBlank() || mediaUri.isBlank()) return null
        val bits = extras.getInt("${PREFIX}bitsPerSample", -1).takeIf { it > 0 }
        return Song(
            id = item.mediaId,
            title = extras.getString(canonicalTitleExtraKey())
                ?: metadata.title?.toString().orEmpty(),
            artist = extras.getString("${PREFIX}artist").orEmpty(),
            album = extras.getString("${PREFIX}album").orEmpty(),
            albumArtist = extras.getString("${PREFIX}albumArtist").orEmpty(),
            durationSec = extras.getInt("${PREFIX}durationSec", 0).coerceAtLeast(0),
            metadata = TrackMetadata(
                containerName = extras.getString("${PREFIX}container").orEmpty(),
                sampleRateHz = extras.getInt("${PREFIX}sampleRateHz", 0),
                bitsPerSample = bits,
                bitrateKbps = extras.getInt("${PREFIX}bitrateKbps", 0),
                channelCount = extras.getInt("${PREFIX}channelCount", 0),
                playbackMimeType = extras.getString("${PREFIX}mime").orEmpty(),
            ),
            albumArtUri = extras.getString("${PREFIX}albumArtUri"),
            videoCoverUri = extras.getString("${PREFIX}videoCoverUri"),
            videoCoverRevision = extras.getString("${PREFIX}videoCoverRevision").orEmpty(),
            musicVideoUri = extras.getString(MusicVideoMediaSourceFactory.MUSIC_VIDEO_URI_EXTRA),
            musicVideoRevision = extras.getString("${PREFIX}musicVideoRevision").orEmpty(),
            coverColorArgb = extras.getInt("${PREFIX}coverColorArgb", 0),
            mediaUri = mediaUri,
            playbackUri = extras.getString("${PREFIX}playbackUri"),
            fileName = extras.getString("${PREFIX}fileName").orEmpty(),
            sizeBytes = extras.getLong("${PREFIX}sizeBytes", 0L),
            year = extras.getInt("${PREFIX}year", 0),
            releaseDate = extras.getString("${PREFIX}releaseDate").orEmpty(),
            trackNumber = extras.getInt("${PREFIX}trackNumber", 0).coerceAtLeast(0),
            discNumber = extras.getInt("${PREFIX}discNumber", 0).coerceAtLeast(0),
            folderPath = extras.getString("${PREFIX}folderPath").orEmpty(),
            filePath = extras.getString("${PREFIX}filePath").orEmpty(),
            copyright = extras.getString("${PREFIX}copyright").orEmpty(),
            codecLabel = extras.getString("${PREFIX}codecLabel").orEmpty(),
            dateAddedMs = extras.getLong("${PREFIX}dateAddedMs", 0L),
            dateModifiedMs = extras.getLong("${PREFIX}dateModifiedMs", 0L),
            externalLyricsSignature = extras.getString("${PREFIX}externalLyricsSignature").orEmpty(),
            playCount = extras.getInt("${PREFIX}playCount", 0),
            totalListenSeconds = extras.getLong("${PREFIX}totalListenSeconds", 0L).coerceAtLeast(0L),
            lastPlayedAtMs = extras.getLong("${PREFIX}lastPlayedAtMs", 0L),
            replayGain = com.mica.music.data.ReplayGainTags(
                trackGainDb = extras.getFloat("${PREFIX}replayGainTrackDb").takeIf {
                    extras.containsKey("${PREFIX}replayGainTrackDb")
                },
                trackPeak = extras.getFloat("${PREFIX}replayGainTrackPeak").takeIf {
                    extras.containsKey("${PREFIX}replayGainTrackPeak")
                },
                albumGainDb = extras.getFloat("${PREFIX}replayGainAlbumDb").takeIf {
                    extras.containsKey("${PREFIX}replayGainAlbumDb")
                },
                albumPeak = extras.getFloat("${PREFIX}replayGainAlbumPeak").takeIf {
                    extras.containsKey("${PREFIX}replayGainAlbumPeak")
                },
            ),
            loudnessAnalysis = LoudnessAnalysis(
                integratedLufs = extras.getFloat("${PREFIX}loudnessIntegratedLufs").takeIf {
                    extras.containsKey("${PREFIX}loudnessIntegratedLufs")
                },
                samplePeak = extras.getFloat("${PREFIX}loudnessSamplePeak").takeIf {
                    extras.containsKey("${PREFIX}loudnessSamplePeak")
                },
                trackGainDb = extras.getFloat("${PREFIX}loudnessTrackGainDb").takeIf {
                    extras.containsKey("${PREFIX}loudnessTrackGainDb")
                },
                sourceSizeBytes = extras.getLong("${PREFIX}loudnessSourceSizeBytes", 0L),
                sourceModifiedMs = extras.getLong("${PREFIX}loudnessSourceModifiedMs", 0L),
                analyzerRevision = extras.getInt("${PREFIX}loudnessAnalyzerRevision", 0),
            ),
            lyricsLoaded = false,
            source = extras.getString(SOURCE)?.let { encoded ->
                runCatching { SongSource.valueOf(encoded) }.getOrNull()
            } ?: SongSource.LIBRARY,
        )
    }
}
