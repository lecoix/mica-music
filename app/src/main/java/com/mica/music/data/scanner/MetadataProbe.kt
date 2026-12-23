package com.mica.music.data.scanner

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.mica.music.R
import com.mica.music.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MetadataEntry(
    val group: String,
    val key: String,
    val value: String,
)

/**
 * 探测单首歌曲的全部可读元数据（应用内字段、Retriever、ID3 帧、原始标签等）。
 */
object MetadataProbe {

    private val extraRetrieverKeys = listOf(
        "albumartist",
        "album_artist",
        "ALBUMARTIST",
        "discnumber",
        "tracknumber",
        "compilation",
        "date",
        "genre",
        "composer",
        "writer",
        "copyright",
        "encoder",
        "encoder_settings",
        "ENCODERSETTINGS",
        "encodersettings",
        "lyrics",
        "unsyncedlyrics",
        "UNSYNCEDLYRICS",
        "UNSYNCED LYRICS",
        "description",
        "comment",
    )

    suspend fun probe(context: Context, song: Song): List<MetadataEntry> = withContext(Dispatchers.IO) {
        val out = mutableListOf<MetadataEntry>()
        appendSongFields(out, context, song)
        val uri = Uri.parse(song.mediaUri)
        appendRetriever(out, context, uri)
        val bytes = AudioProbeBytes.read(context, uri)
        if (bytes != null) {
            appendId3Frames(out, context, bytes)
            appendRawTags(out, context, bytes)
            appendVorbisComments(out, bytes)
            appendMp4Lyrics(out, bytes, "MP4/M4A window")
        }
        val fastBytes = AudioProbeBytes.readFastForLyrics(
            context = context,
            uri = uri,
            mimeType = song.metadata.playbackMimeType,
            displayName = song.fileName,
        )
        if (fastBytes != null) {
            appendMp4Lyrics(out, fastBytes, "MP4/M4A fast")
        }
        appendDerived(out, context, uri, song)
        out.sortedWith(compareBy({ it.group }, { it.key }))
    }

    private fun appendSongFields(out: MutableList<MetadataEntry>, context: Context, song: Song) {
        val group = context.getString(R.string.metadata_probe_group_in_app)
        out += entry(group, "id", song.id)
        out += entry(group, "title", song.title)
        out += entry(group, "artist", song.artist)
        out += entry(group, "album", song.album)
        out += entry(group, "albumArtist", song.albumArtist)
        out += entry(group, "copyright", song.copyright)
        out += entry(group, "comment", song.comment)
        out += entry(group, "codecLabel", song.codecLabel)
        out += entry(group, "fileName", song.fileName)
        out += entry(group, "filePath", song.filePath)
        out += entry(group, "mediaUri", song.mediaUri)
        out += entry(group, "year", song.year.toString())
        out += entry(group, "releaseDate", song.releaseDate)
        out += entry(group, "discNumber", song.discNumber.toString())
        out += entry(group, "trackNumber", song.trackNumber.toString())
        out += entry(group, "durationSec", song.durationSec.toString())
        out += entry(group, "sizeBytes", song.sizeBytes.toString())
        out += entry(group, "lyrics.lineCount", song.lyricsDocument.lines.size.toString())
        song.lyricsDocument.lines.take(5).forEachIndexed { i, line ->
            val text = line.parts.joinToString(" / ") { it.text }
            out += entry(group, "lyrics[$i]", "[${line.startMs}ms] ${text.take(200)}")
        }
        val m = song.metadata
        out += entry(group, "metadata.containerName", m.containerName)
        out += entry(group, "metadata.playbackMimeType", m.playbackMimeType)
        out += entry(group, "metadata.sampleRateHz", m.sampleRateHz.toString())
        out += entry(group, "metadata.bitsPerSample", m.bitsPerSample?.toString().orEmpty())
        out += entry(group, "metadata.bitrateKbps", m.bitrateKbps.toString())
    }

    private fun appendRetriever(out: MutableList<MetadataEntry>, context: Context, uri: Uri) {
        val retriever = MediaMetadataRetriever()
        try {
            if (uri.scheme == "file") {
                val path = uri.path
                if (!path.isNullOrBlank()) retriever.setDataSource(path)
            } else {
                retriever.setDataSource(context, uri)
            }
            for (key in retrieverMetadataKeys()) {
                val value = extractMetadataString(retriever, key)
                out += entry("MediaMetadataRetriever", key, value ?: "—")
            }
        } catch (e: Exception) {
            out += entry("MediaMetadataRetriever", "error", e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun appendDerived(out: MutableList<MetadataEntry>, context: Context, uri: Uri, song: Song) {
        val parserGroup = context.getString(R.string.metadata_probe_group_parser)
        out += entry(parserGroup, "EncoderSettingsReader", EncoderSettingsReader.read(context, uri).ifBlank { "—" })
        val lyrics = runCatching {
            EmbeddedLyricsReader.readFastEmbeddedDocument(
                context,
                uri,
                song.metadata.playbackMimeType,
                song.fileName,
            )
        }.getOrElse { com.mica.music.data.LyricsDocument() }
        out += entry(parserGroup, "EmbeddedLyricsReader.lines", lyrics.lines.size.toString())
        lyrics.lines.take(3).forEachIndexed { i, line ->
            out += entry(
                parserGroup,
                "EmbeddedLyricsReader[$i]",
                line.parts.joinToString(" / ") { it.text }.take(200),
            )
        }
    }

    private fun appendId3Frames(out: MutableList<MetadataEntry>, context: Context, bytes: ByteArray) {
        val frames = Id3FrameLister.listAll(bytes)
        if (frames.isEmpty()) {
            out += entry("ID3v2", "—", context.getString(R.string.metadata_probe_id3_not_found))
            return
        }
        frames.forEach { frame ->
            val enc = frame.encoding?.toString() ?: "—"
            out += entry(
                "ID3v2",
                "tag${frame.tagIndex} ${frame.frameId} ${frame.size}B enc=$enc",
                frame.preview.ifBlank { "—" },
            )
        }
    }

    private fun appendRawTags(out: MutableList<MetadataEntry>, context: Context, bytes: ByteArray) {
        val group = context.getString(R.string.metadata_probe_group_raw_bytes)
        out += entry(
            group,
            context.getString(R.string.metadata_probe_note_key),
            context.getString(R.string.metadata_probe_raw_bytes_note),
        )
        val prefixes = listOf(
            "ENCODERSETTINGS=",
            "encoder_settings=",
            "UNSYNCEDLYRICS=",
            "UNSYNCED LYRICS=",
            "LYRICS=",
            "USLT",
        )
        for (prefix in prefixes) {
            val pattern = prefix.toByteArray(Charsets.UTF_8)
            var from = 0
            var hits = 0
            while (hits < 2 && from < bytes.size) {
                val idx = Id3Binary.indexOf(bytes, pattern, from)
                if (idx < 0) break
                val preview = Id3Binary.extractTextAfterMarker(bytes, idx + pattern.size).take(200)
                out += entry(group, prefix, "offset=$idx $preview")
                hits++
                from = idx + 1
            }
        }
    }

    private fun appendVorbisComments(out: MutableList<MetadataEntry>, bytes: ByteArray) {
        VorbisCommentLister.listAll(bytes).forEach { (key, value) ->
            out += entry("Vorbis/FLAC", key, value.take(500))
        }
    }

    private fun appendMp4Lyrics(out: MutableList<MetadataEntry>, bytes: ByteArray, group: String) {
        val text = Mp4LyricsReader.read(bytes)
        Mp4LyricsReader.listIlstItems(bytes).take(80).forEachIndexed { index, item ->
            out += entry(
                group,
                "ilst[$index] ${item.key}",
                item.valuePreview.ifBlank { "-" },
            )
        }
        Mp4LyricsReader.scanTextDataAtoms(bytes).take(80).forEachIndexed { index, item ->
            out += entry(
                group,
                "textData[$index] ${item.key}",
                item.valuePreview.ifBlank { "-" },
            )
        }
        out += entry(group, "lyrics (Mp4LyricsReader)", text?.take(500) ?: "-")
        val tool = Mp4AtomTextReader.read(
            bytes,
            listOf(
                byteArrayOf(0xA9.toByte(), 't'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte()),
            ),
        )
        out += entry(group, "tool (encoding tool)", tool?.take(500) ?: "-")
    }

    private fun retrieverMetadataKeys(): List<String> {
        val keys = linkedSetOf<String>()
        runCatching {
            MediaMetadataRetriever::class.java.fields.forEach { field ->
                if (!field.name.startsWith("METADATA_KEY_")) return@forEach
                field.get(null)?.toString()?.let { keys += it }
            }
        }
        keys += extraRetrieverKeys
        return keys.sorted()
    }

    private fun extractMetadataString(retriever: MediaMetadataRetriever, key: String): String? =
        runCatching {
            val method = MediaMetadataRetriever::class.java.getMethod(
                "extractMetadata",
                String::class.java,
            )
            method.invoke(retriever, key) as? String
        }.getOrNull()?.let { MetadataTextFix.normalize(it) }

    private fun entry(group: String, key: String, value: String): MetadataEntry =
        MetadataEntry(group, key, value.ifBlank { "—" })
}
