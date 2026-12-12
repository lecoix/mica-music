package com.mica.music.data.playback

import com.mica.music.audio.AudioQualityMode

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.mica.music.data.PlaybackTuning
import com.mica.music.data.ReplayGainTags
import com.mica.music.data.Song
import com.mica.music.data.SongSource
import com.mica.music.data.TrackMetadata
import com.mica.music.data.TransientPlaybackCatalog
import com.mica.music.data.remote.RemoteArtworkUriCodec
import com.mica.music.data.remote.RemoteMediaIdCodec
import com.mica.music.data.remote.RemoteMediaMetadataExtras
import com.mica.music.data.remote.RemotePlaybackUriCodec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight metadata needed to recreate the currently persisted external queue after a
 * process restart. Lyrics and playback statistics deliberately stay out of this snapshot.
 */
data class ServiceExternalSongSnapshot(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val durationSec: Int,
    val containerName: String,
    val sampleRateHz: Int,
    val bitsPerSample: Int?,
    val bitrateKbps: Int,
    val channelCount: Int,
    val playbackMimeType: String,
    val albumArtUri: String?,
    val coverColorArgb: Int,
    val mediaUri: String,
    val playbackUri: String?,
    val fileName: String,
    val sizeBytes: Long,
    val year: Int,
    val releaseDate: String,
    val trackNumber: Int,
    val discNumber: Int,
    val folderPath: String,
    val filePath: String,
    val copyright: String,
    val codecLabel: String,
    val dateAddedMs: Long,
    val dateModifiedMs: Long,
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val replayGainAlbumPeak: Float? = null,
) {
    fun toSong(): Song = Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        durationSec = durationSec,
        metadata = TrackMetadata(
            containerName = containerName,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            bitrateKbps = bitrateKbps,
            channelCount = channelCount,
            playbackMimeType = playbackMimeType,
        ),
        albumArtUri = albumArtUri,
        coverColorArgb = coverColorArgb,
        mediaUri = mediaUri,
        playbackUri = playbackUri,
        fileName = fileName,
        sizeBytes = sizeBytes,
        year = year,
        releaseDate = releaseDate,
        trackNumber = trackNumber,
        discNumber = discNumber,
        folderPath = folderPath,
        filePath = filePath,
        copyright = copyright,
        codecLabel = codecLabel,
        dateAddedMs = dateAddedMs,
        dateModifiedMs = dateModifiedMs,
        replayGain = ReplayGainTags(
            trackGainDb = replayGainTrackDb,
            trackPeak = replayGainTrackPeak,
            albumGainDb = replayGainAlbumDb,
            albumPeak = replayGainAlbumPeak,
        ),
        lyricsLoaded = false,
        source = SongSource.TRANSIENT_EXTERNAL,
    )

    companion object {
        fun from(song: Song): ServiceExternalSongSnapshot = ServiceExternalSongSnapshot(
            id = song.id,
            title = song.title,
            artist = song.artist,
            album = song.album,
            albumArtist = song.albumArtist,
            durationSec = song.durationSec,
            containerName = song.metadata.containerName,
            sampleRateHz = song.metadata.sampleRateHz,
            bitsPerSample = song.metadata.bitsPerSample,
            bitrateKbps = song.metadata.bitrateKbps,
            channelCount = song.metadata.channelCount,
            playbackMimeType = song.metadata.playbackMimeType,
            albumArtUri = song.albumArtUri,
            coverColorArgb = song.coverColorArgb,
            mediaUri = song.mediaUri,
            playbackUri = song.playbackUri,
            fileName = song.fileName,
            sizeBytes = song.sizeBytes,
            year = song.year,
            releaseDate = song.releaseDate,
            trackNumber = song.trackNumber,
            discNumber = song.discNumber,
            folderPath = song.folderPath,
            filePath = song.filePath,
            copyright = song.copyright,
            codecLabel = song.codecLabel,
            dateAddedMs = song.dateAddedMs,
            dateModifiedMs = song.dateModifiedMs,
            replayGainTrackDb = song.replayGain.trackGainDb,
            replayGainTrackPeak = song.replayGain.trackPeak,
            replayGainAlbumDb = song.replayGain.albumGainDb,
            replayGainAlbumPeak = song.replayGain.albumPeak,
        )
    }
}

/** Safe persisted UI/queue projection for a remote track. Contains no endpoint or credential data. */
data class ServiceRemoteSongSnapshot(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val durationSec: Int,
    val containerName: String,
    val playbackMimeType: String,
    val mediaUri: String,
    val albumArtUri: String? = null,
    val fileName: String = "",
    val sizeBytes: Long = 0L,
    val year: Int = 0,
    val trackNumber: Int = 0,
    val discNumber: Int = 0,
) {
    init {
        val trackRef = RemoteMediaIdCodec.decode(id)
            ?: throw IllegalArgumentException("Remote snapshot requires a remote media id")
        require(mediaUri == RemotePlaybackUriCodec.encode(id)) {
            "Remote snapshot URI must be the stable Mica remote URI"
        }
        require(
            albumArtUri == null ||
                RemoteArtworkUriCodec.decodeForSource(albumArtUri, trackRef.sourceInstanceId) != null,
        ) {
            "Remote snapshot artwork must use the stable Mica artwork URI for its source"
        }
    }

    fun toSong(): Song = Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        durationSec = durationSec.coerceAtLeast(0),
        metadata = TrackMetadata(
            containerName = containerName,
            sampleRateHz = 0,
            bitsPerSample = null,
            bitrateKbps = 0,
            channelCount = 0,
            playbackMimeType = playbackMimeType,
        ),
        albumArtUri = albumArtUri,
        coverColorArgb = 0,
        mediaUri = mediaUri,
        playbackUri = null,
        fileName = fileName,
        sizeBytes = sizeBytes.coerceAtLeast(0L),
        year = year.coerceAtLeast(0),
        trackNumber = trackNumber.coerceAtLeast(0),
        discNumber = discNumber.coerceAtLeast(0),
        lyricsLoaded = false,
        source = SongSource.REMOTE,
    )

    companion object {
        fun from(song: Song): ServiceRemoteSongSnapshot {
            require(song.source == SongSource.REMOTE) { "Only remote songs can create remote snapshots" }
            val trackRef = RemoteMediaIdCodec.decode(song.id)
                ?: throw IllegalArgumentException("Remote song id is invalid")
            val stableUri = RemotePlaybackUriCodec.encode(song.id)
            require(song.mediaUri == stableUri && song.playbackUri == null) {
                "Remote song must not contain a transport/authenticated URI"
            }
            require(
                song.albumArtUri == null ||
                    RemoteArtworkUriCodec.decodeForSource(song.albumArtUri, trackRef.sourceInstanceId) != null,
            ) {
                "Remote song artwork must use the stable Mica artwork URI for its source"
            }
            return ServiceRemoteSongSnapshot(
                id = song.id,
                title = song.title,
                artist = song.artist,
                album = song.album,
                albumArtist = song.albumArtist,
                durationSec = song.durationSec,
                containerName = song.metadata.containerName,
                playbackMimeType = song.metadata.playbackMimeType,
                mediaUri = stableUri,
                albumArtUri = song.albumArtUri,
                fileName = song.fileName,
                sizeBytes = song.sizeBytes,
                year = song.year,
                trackNumber = song.trackNumber,
                discNumber = song.discNumber,
            )
        }

        fun fromMediaItem(item: MediaItem): ServiceRemoteSongSnapshot? {
            val trackRef = RemoteMediaIdCodec.decode(item.mediaId) ?: return null
            val id = item.mediaId
            val metadata = item.mediaMetadata
            val extras = metadata.extras
            if (!RemoteMediaMetadataExtras.isTrustedProjection(extras)) return null
            val mimeType = RemoteMediaMetadataExtras.mimeType(extras)
                .ifBlank { item.localConfiguration?.mimeType.orEmpty() }
            val suffix = RemoteMediaMetadataExtras.suffix(extras)
            val stableUri = RemotePlaybackUriCodec.encode(id)
            val stableArtworkUri = metadata.artworkUri?.toString()?.let { artworkUri ->
                RemoteArtworkUriCodec.decodeForSource(artworkUri, trackRef.sourceInstanceId)
                    ?.let { artworkUri }
                    ?: return null
            }
            return ServiceRemoteSongSnapshot(
                id = id,
                title = RemoteMediaMetadataExtras.title(extras).ifBlank { metadata.title?.toString().orEmpty() },
                artist = RemoteMediaMetadataExtras.artist(extras).ifBlank { metadata.artist?.toString().orEmpty() },
                album = RemoteMediaMetadataExtras.album(extras).ifBlank { metadata.albumTitle?.toString().orEmpty() },
                albumArtist = RemoteMediaMetadataExtras.albumArtist(extras)
                    .ifBlank { metadata.albumArtist?.toString().orEmpty() },
                durationSec = ((metadata.durationMs ?: 0L).coerceAtLeast(0L) / 1000L).toInt(),
                containerName = suffix.ifBlank { mimeType.substringAfter('/', "") }.uppercase(),
                playbackMimeType = mimeType,
                mediaUri = stableUri,
                albumArtUri = stableArtworkUri,
                fileName = RemoteMediaMetadataExtras.fileName(extras),
                sizeBytes = RemoteMediaMetadataExtras.sizeBytes(extras),
                year = RemoteMediaMetadataExtras.year(extras),
                trackNumber = RemoteMediaMetadataExtras.trackNumber(extras),
                discNumber = RemoteMediaMetadataExtras.discNumber(extras),
            )
        }
    }
}

data class ServicePlaybackSnapshot(
    val queueSongIds: List<String>,
    val currentIndex: Int,
    val positionMs: Long,
    val repeatMode: Int,
    val shuffleEnabled: Boolean,
    val playWhenReady: Boolean,
    val qualityMode: AudioQualityMode,
    val playbackTuning: PlaybackTuning = PlaybackTuning(),
    val queueRevision: Long = 0L,
    val currentSongId: String = queueSongIds.getOrNull(currentIndex).orEmpty(),
    val externalSongs: List<ServiceExternalSongSnapshot> = emptyList(),
    val remoteSongs: List<ServiceRemoteSongSnapshot> = emptyList(),
    val playbackOrderIds: List<String> = emptyList(),
    val sourceOrderIds: List<String> = emptyList(),
)

internal data class ServiceQueueSnapshot(
    val songIds: List<String>,
    val revision: Long,
    val externalSongs: List<ServiceExternalSongSnapshot> = emptyList(),
    val remoteSongs: List<ServiceRemoteSongSnapshot> = emptyList(),
    val playbackOrderIds: List<String> = emptyList(),
    val sourceOrderIds: List<String> = emptyList(),
    val appShuffleEnabled: Boolean? = null,
    val orderCurrentSongId: String? = null,
)

internal data class ServicePlaybackCursor(
    val currentSongId: String,
    val positionMs: Long,
    val repeatMode: Int,
    val shuffleEnabled: Boolean,
    val playWhenReady: Boolean,
    val qualityMode: AudioQualityMode,
    val playbackTuning: PlaybackTuning = PlaybackTuning(),
    val queueRevision: Long,
)

internal data class ServicePlaybackRestore(
    val currentIndex: Int,
    val positionMs: Long,
    val repeatMode: Int,
    val shuffleEnabled: Boolean,
    val playbackTuning: PlaybackTuning = PlaybackTuning(),
)

internal object ServicePlaybackRestoreResolver {
    fun resolve(
        snapshot: ServicePlaybackSnapshot,
        availableSongIds: List<String>,
    ): ServicePlaybackRestore? {
        if (availableSongIds.isEmpty()) return null
        val savedSongId = snapshot.queueSongIds.getOrNull(snapshot.currentIndex)
        val restoredIndex = savedSongId
            ?.let(availableSongIds::indexOf)
            ?.takeIf { it >= 0 }
            ?: return null
        return ServicePlaybackRestore(
            currentIndex = restoredIndex,
            positionMs = snapshot.positionMs.coerceAtLeast(0L),
            repeatMode = snapshot.repeatMode.takeIf {
                it == Player.REPEAT_MODE_OFF ||
                    it == Player.REPEAT_MODE_ONE ||
                    it == Player.REPEAT_MODE_ALL
            } ?: Player.REPEAT_MODE_OFF,
            shuffleEnabled = snapshot.shuffleEnabled,
            playbackTuning = snapshot.playbackTuning,
        )
    }
}

class ServicePlaybackStateStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    fun save(snapshot: ServicePlaybackSnapshot, sync: Boolean = false) {
        saveQueue(
            ServiceQueueSnapshot(
                songIds = snapshot.queueSongIds,
                revision = snapshot.queueRevision,
                externalSongs = snapshot.externalSongs,
                remoteSongs = snapshot.remoteSongs,
                playbackOrderIds = snapshot.playbackOrderIds,
                sourceOrderIds = snapshot.sourceOrderIds,
                appShuffleEnabled = snapshot.shuffleEnabled.takeIf { snapshot.playbackOrderIds.isNotEmpty() },
                orderCurrentSongId = snapshot.currentSongId.takeIf { snapshot.playbackOrderIds.isNotEmpty() },
            ),
            sync,
        )
        saveCursor(
            ServicePlaybackCursor(
                currentSongId = snapshot.currentSongId.ifBlank {
                    snapshot.queueSongIds.getOrNull(snapshot.currentIndex).orEmpty()
                },
                positionMs = snapshot.positionMs,
                repeatMode = snapshot.repeatMode,
                shuffleEnabled = snapshot.shuffleEnabled,
                playWhenReady = snapshot.playWhenReady,
                qualityMode = snapshot.qualityMode,
                playbackTuning = snapshot.playbackTuning,
                queueRevision = snapshot.queueRevision,
            ),
            sync,
        )
    }

    internal fun saveQueue(snapshot: ServiceQueueSnapshot, sync: Boolean = false) {
        val queue = JSONArray()
        snapshot.songIds.filter(String::isNotBlank).forEach(queue::put)
        val json = JSONObject()
            .put(KEY_QUEUE, queue)
            .put("playback_order", JSONArray(snapshot.playbackOrderIds))
            .put("source_order", JSONArray(snapshot.sourceOrderIds))
        snapshot.appShuffleEnabled?.let { json.put("app_shuffle", it) }
        snapshot.orderCurrentSongId?.let { json.put("order_current_id", it) }
        json
            .put(KEY_QUEUE_REVISION, snapshot.revision)
            .put(
                KEY_EXTERNAL_SONGS,
                JSONArray().apply {
                    snapshot.externalSongs
                        .filter {
                            TransientPlaybackCatalog.isTransientId(it.id) &&
                                it.mediaUri.isNotBlank()
                        }
                        .forEach { put(it.toJson()) }
                },
            )
            .put(
                KEY_REMOTE_SONGS,
                JSONArray().apply {
                    snapshot.remoteSongs
                        .filter { remote ->
                            RemoteMediaIdCodec.isRemoteId(remote.id) &&
                                remote.mediaUri == RemotePlaybackUriCodec.encode(remote.id)
                        }
                        .forEach { put(it.toJson()) }
                },
            )
        val editor = prefs.edit().putString(KEY_QUEUE_SNAPSHOT, json.toString())
        if (sync) editor.commit() else editor.apply()
        clearLegacy()
    }

    internal fun saveCursor(cursor: ServicePlaybackCursor, sync: Boolean = false) {
        val json = JSONObject()
            .put(KEY_CURRENT_SONG_ID, cursor.currentSongId)
            .put(KEY_POSITION_MS, cursor.positionMs.coerceAtLeast(0L))
            .put(KEY_REPEAT_MODE, cursor.repeatMode)
            .put(KEY_SHUFFLE_ENABLED, cursor.shuffleEnabled)
            .put(KEY_PLAY_WHEN_READY, cursor.playWhenReady)
            .put(KEY_QUALITY_MODE, cursor.qualityMode.name)
            .put(KEY_PLAYBACK_SPEED, cursor.playbackTuning.speed.toDouble())
            .put(KEY_PLAYBACK_PITCH_SEMITONES, cursor.playbackTuning.pitchSemitones.toDouble())
            .put(KEY_QUEUE_REVISION, cursor.queueRevision)
        val editor = prefs.edit().putString(KEY_CURSOR_SNAPSHOT, json.toString())
        if (sync) editor.commit() else editor.apply()
        clearLegacy()
    }

    internal fun loadExternalSongs(): List<ServiceExternalSongSnapshot> {
        val persisted = prefs.all
        val queue = if (persisted[KEY_CURSOR_SNAPSHOT] is String) {
            persisted[KEY_QUEUE_SNAPSHOT] as? String
        } else null
        val raw = queue ?: persisted[KEY_SNAPSHOT] as? String ?: return emptyList()
        // saveQueue writes a compact empty array for library-only queues. Avoid decoding
        // thousands of IDs and both permutations just to discover that there is nothing to restore.
        if (raw.contains("\"$KEY_EXTERNAL_SONGS\":[]")) return emptyList()
        return load(persisted)?.externalSongs.orEmpty()
    }

    fun load(): ServicePlaybackSnapshot? = load(prefs.all)

    private fun load(persisted: Map<String, *>): ServicePlaybackSnapshot? {
        val queueRaw = persisted[KEY_QUEUE_SNAPSHOT] as? String
        val cursorRaw = persisted[KEY_CURSOR_SNAPSHOT] as? String
        if (queueRaw == null || cursorRaw == null) {
            return loadCombinedSnapshot() ?: loadLegacySnapshot()
        }
        return runCatching {
            val queueJsonObject = JSONObject(queueRaw)
            val cursorJson = JSONObject(cursorRaw)
            val queueJson = queueJsonObject.getJSONArray(KEY_QUEUE)
            val queue = buildList {
                for (index in 0 until queueJson.length()) {
                    queueJson.optString(index).takeIf(String::isNotBlank)?.let(::add)
                }
            }
            if (queue.isEmpty()) return null
            val externalSongs = parseExternalSongs(queueJsonObject.optJSONArray(KEY_EXTERNAL_SONGS))
            val remoteSongs = parseRemoteSongs(queueJsonObject.optJSONArray(KEY_REMOTE_SONGS))
            val queueRevision = queueJsonObject.optLong(KEY_QUEUE_REVISION, 0L)
            val cursorRevision = cursorJson.optLong(KEY_QUEUE_REVISION, -1L)
            val acceptedOrder = readOrder(queueJsonObject, "playback_order", queue)
            val hasAcceptedOrder = acceptedOrder.isNotEmpty()
            val cursorMatches = queueRevision == cursorRevision
            val currentSongId = if (hasAcceptedOrder && !cursorMatches) {
                queueJsonObject.optString("order_current_id", queue.first())
            } else cursorJson.optString(KEY_CURRENT_SONG_ID)
            val currentIndex = currentSongId
                .takeIf(String::isNotBlank)
                ?.let(queue::indexOf)
                ?.takeIf { it >= 0 }
                ?: 0
            ServicePlaybackSnapshot(
                queueSongIds = queue,
                currentIndex = currentIndex,
                positionMs = if (hasAcceptedOrder && !cursorMatches) 0L
                    else cursorJson.optLong(KEY_POSITION_MS, 0L).coerceAtLeast(0L),
                repeatMode = cursorJson.optInt(KEY_REPEAT_MODE, Player.REPEAT_MODE_OFF),
                shuffleEnabled = queueJsonObject.optBoolean("app_shuffle",
                    cursorJson.optBoolean(KEY_SHUFFLE_ENABLED, false)),
                playWhenReady = cursorJson.optBoolean(KEY_PLAY_WHEN_READY, false),
                qualityMode = runCatching {
                    AudioQualityMode.valueOf(
                        cursorJson.optString(KEY_QUALITY_MODE, AudioQualityMode.HIFI.name),
                    )
                }.getOrDefault(AudioQualityMode.HIFI),
                playbackTuning = PlaybackTuning.coerced(
                    speed = cursorJson.optDouble(
                        KEY_PLAYBACK_SPEED,
                        PlaybackTuning.DEFAULT_SPEED.toDouble(),
                    ).toFloat(),
                    pitchSemitones = cursorJson.optDouble(
                        KEY_PLAYBACK_PITCH_SEMITONES,
                        PlaybackTuning.DEFAULT_PITCH_SEMITONES.toDouble(),
                    ).toFloat(),
                ),
                queueRevision = queueRevision,
                currentSongId = currentSongId,
                externalSongs = externalSongs,
                remoteSongs = remoteSongs,
                playbackOrderIds = acceptedOrder,
                sourceOrderIds = readOrder(queueJsonObject, "source_order", queue),
            )
                .takeIf { queueRevision == cursorRevision || currentSongId in queue }
        }.getOrNull()
    }

    private fun readOrder(json: JSONObject, key: String, physical: List<String>): List<String> {
        val array = json.optJSONArray(key) ?: return emptyList()
        val order = List(array.length()) { array.optString(it) }
        return order.takeIf { it.size == physical.size && it.toSet() == physical.toSet() }
            ?: emptyList()
    }

    private fun loadCombinedSnapshot(): ServicePlaybackSnapshot? {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val queueJson = json.getJSONArray(KEY_QUEUE)
            val queue = buildList {
                for (index in 0 until queueJson.length()) {
                    queueJson.optString(index).takeIf(String::isNotBlank)?.let(::add)
                }
            }
            if (queue.isEmpty()) return null
            val externalSongs = parseExternalSongs(json.optJSONArray(KEY_EXTERNAL_SONGS))
            val remoteSongs = parseRemoteSongs(json.optJSONArray(KEY_REMOTE_SONGS))
            val currentIndex = json.optInt(KEY_CURRENT_INDEX, 0).coerceIn(0, queue.lastIndex)
            ServicePlaybackSnapshot(
                queueSongIds = queue,
                currentIndex = currentIndex,
                positionMs = json.optLong(KEY_POSITION_MS, 0L).coerceAtLeast(0L),
                repeatMode = json.optInt(KEY_REPEAT_MODE, Player.REPEAT_MODE_OFF),
                shuffleEnabled = json.optBoolean(KEY_SHUFFLE_ENABLED, false),
                playWhenReady = json.optBoolean(KEY_PLAY_WHEN_READY, false),
                qualityMode = runCatching {
                    AudioQualityMode.valueOf(
                        json.optString(KEY_QUALITY_MODE, AudioQualityMode.HIFI.name),
                    )
                }.getOrDefault(AudioQualityMode.HIFI),
                playbackTuning = PlaybackTuning.coerced(
                    speed = json.optDouble(
                        KEY_PLAYBACK_SPEED,
                        PlaybackTuning.DEFAULT_SPEED.toDouble(),
                    ).toFloat(),
                    pitchSemitones = json.optDouble(
                        KEY_PLAYBACK_PITCH_SEMITONES,
                        PlaybackTuning.DEFAULT_PITCH_SEMITONES.toDouble(),
                    ).toFloat(),
                ),
                currentSongId = queue[currentIndex],
                externalSongs = externalSongs,
                remoteSongs = remoteSongs,
            )
        }.getOrNull()
    }

    private fun loadLegacySnapshot(): ServicePlaybackSnapshot? {
        val legacy = appContext.getSharedPreferences(
            LEGACY_PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        val songId = legacy.getString(LEGACY_KEY_SONG_ID, null)
            ?.takeIf(String::isNotBlank)
            ?.takeUnless(TransientPlaybackCatalog::isTransientId)
            ?.takeUnless(RemoteMediaIdCodec::isRemoteId)
            ?: return null
        return ServicePlaybackSnapshot(
            queueSongIds = listOf(songId),
            currentIndex = 0,
            positionMs = legacy.getInt(LEGACY_KEY_POSITION_MS, 0).toLong().coerceAtLeast(0L),
            repeatMode = Player.REPEAT_MODE_OFF,
            shuffleEnabled = false,
            playWhenReady = false,
            qualityMode = AudioQualityMode.HIFI,
            playbackTuning = PlaybackTuning(),
        )
    }

    fun clearLegacy() {
        appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(LEGACY_KEY_SONG_ID)
            .remove(LEGACY_KEY_POSITION_MS)
            .apply()
    }

    fun clear(sync: Boolean = false) {
        val editor = prefs.edit()
            .remove(KEY_SNAPSHOT)
            .remove(KEY_QUEUE_SNAPSHOT)
            .remove(KEY_CURSOR_SNAPSHOT)
        if (sync) editor.commit() else editor.apply()
    }

    internal fun migrateSongIds(mapping: Map<String, String>) {
        if (mapping.isEmpty()) return
        val snapshot = load() ?: return
        val queue = snapshot.queueSongIds.map { mapping[it] ?: it }
        val current = mapping[snapshot.currentSongId] ?: snapshot.currentSongId
        if (queue == snapshot.queueSongIds && current == snapshot.currentSongId) return
        save(
            snapshot.copy(
                queueSongIds = queue,
                currentSongId = current,
                playbackOrderIds = snapshot.playbackOrderIds.map { mapping[it] ?: it },
                sourceOrderIds = snapshot.sourceOrderIds.map { mapping[it] ?: it },
            ),
            sync = true,
        )
    }

    private fun parseExternalSongs(json: JSONArray?): List<ServiceExternalSongSnapshot> {
        if (json == null) return emptyList()
        return buildList {
            for (index in 0 until json.length()) {
                json.optJSONObject(index)?.toExternalSongOrNull()?.let(::add)
            }
        }
    }

    private fun parseRemoteSongs(json: JSONArray?): List<ServiceRemoteSongSnapshot> {
        if (json == null) return emptyList()
        return buildList {
            for (index in 0 until json.length()) {
                json.optJSONObject(index)?.toRemoteSongOrNull()?.let(::add)
            }
        }
    }

    private companion object {
        const val PREFS_NAME = "mica_service_playback_state"
        const val KEY_SNAPSHOT = "snapshot"
        const val KEY_QUEUE_SNAPSHOT = "queue_snapshot"
        const val KEY_CURSOR_SNAPSHOT = "cursor_snapshot"
        const val KEY_QUEUE = "queue"
        const val KEY_EXTERNAL_SONGS = "external_songs"
        const val KEY_REMOTE_SONGS = "remote_songs"
        const val KEY_CURRENT_INDEX = "current_index"
        const val KEY_CURRENT_SONG_ID = "current_song_id"
        const val KEY_QUEUE_REVISION = "queue_revision"
        const val KEY_POSITION_MS = "position_ms"
        const val KEY_REPEAT_MODE = "repeat_mode"
        const val KEY_SHUFFLE_ENABLED = "shuffle_enabled"
        const val KEY_PLAY_WHEN_READY = "play_when_ready"
        const val KEY_QUALITY_MODE = "quality_mode"
        const val KEY_PLAYBACK_SPEED = "playback_speed"
        const val KEY_PLAYBACK_PITCH_SEMITONES = "playback_pitch_semitones"
        const val LEGACY_PREFS_NAME = "mica_playback_session"
        const val LEGACY_KEY_SONG_ID = "song_id"
        const val LEGACY_KEY_POSITION_MS = "position_ms"
    }
}

private fun ServiceRemoteSongSnapshot.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("title", title)
    put("artist", artist)
    put("album", album)
    put("album_artist", albumArtist)
    put("duration_sec", durationSec)
    put("container", containerName)
    put("mime", playbackMimeType)
    put("media_uri", mediaUri)
    albumArtUri?.let { put("album_art_uri", it) }
    put("file_name", fileName)
    put("size_bytes", sizeBytes)
    put("year", year)
    put("track_number", trackNumber)
    put("disc_number", discNumber)
}

private fun JSONObject.toRemoteSongOrNull(): ServiceRemoteSongSnapshot? {
    val id = optString("id").takeIf(RemoteMediaIdCodec::isRemoteId) ?: return null
    val expectedUri = RemotePlaybackUriCodec.encode(id)
    val mediaUri = optString("media_uri").takeIf { it == expectedUri } ?: return null
    return runCatching {
        ServiceRemoteSongSnapshot(
            id = id,
            title = optString("title"),
            artist = optString("artist"),
            album = optString("album"),
            albumArtist = optString("album_artist"),
            durationSec = optInt("duration_sec", 0).coerceAtLeast(0),
            containerName = optString("container"),
            playbackMimeType = optString("mime"),
            mediaUri = mediaUri,
            albumArtUri = optString("album_art_uri").takeIf(String::isNotBlank),
            fileName = optString("file_name"),
            sizeBytes = optLong("size_bytes", 0L).coerceAtLeast(0L),
            year = optInt("year", 0).coerceAtLeast(0),
            trackNumber = optInt("track_number", 0).coerceAtLeast(0),
            discNumber = optInt("disc_number", 0).coerceAtLeast(0),
        )
    }.getOrNull()
}

private fun ServiceExternalSongSnapshot.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("title", title)
    put("artist", artist)
    put("album", album)
    put("album_artist", albumArtist)
    put("duration_sec", durationSec)
    put("container", containerName)
    put("sample_rate_hz", sampleRateHz)
    put("bits_per_sample", bitsPerSample ?: -1)
    put("bitrate_kbps", bitrateKbps)
    put("channel_count", channelCount)
    put("mime", playbackMimeType)
    put("album_art_uri", albumArtUri)
    put("cover_color_argb", coverColorArgb)
    put("media_uri", mediaUri)
    put("playback_uri", playbackUri)
    put("file_name", fileName)
    put("size_bytes", sizeBytes)
    put("year", year)
    put("release_date", releaseDate)
    put("track_number", trackNumber)
    put("disc_number", discNumber)
    put("folder_path", folderPath)
    put("file_path", filePath)
    put("copyright", copyright)
    put("codec_label", codecLabel)
    put("date_added_ms", dateAddedMs)
    put("date_modified_ms", dateModifiedMs)
    replayGainTrackDb?.let { put("replay_gain_track_db", it.toDouble()) }
    replayGainTrackPeak?.let { put("replay_gain_track_peak", it.toDouble()) }
    replayGainAlbumDb?.let { put("replay_gain_album_db", it.toDouble()) }
    replayGainAlbumPeak?.let { put("replay_gain_album_peak", it.toDouble()) }
}

private fun JSONObject.toExternalSongOrNull(): ServiceExternalSongSnapshot? {
    val id = optString("id").takeIf(String::isNotBlank) ?: return null
    if (!TransientPlaybackCatalog.isTransientId(id)) return null
    val mediaUri = optString("media_uri").takeIf(String::isNotBlank) ?: return null
    return ServiceExternalSongSnapshot(
        id = id,
        title = optString("title"),
        artist = optString("artist"),
        album = optString("album"),
        albumArtist = optString("album_artist"),
        durationSec = optInt("duration_sec", 0).coerceAtLeast(0),
        containerName = optString("container"),
        sampleRateHz = optInt("sample_rate_hz", 0).coerceAtLeast(0),
        bitsPerSample = optInt("bits_per_sample", -1).takeIf { it > 0 },
        bitrateKbps = optInt("bitrate_kbps", 0).coerceAtLeast(0),
        channelCount = optInt("channel_count", 0).coerceAtLeast(0),
        playbackMimeType = optString("mime"),
        albumArtUri = optNullableString("album_art_uri"),
        coverColorArgb = optInt("cover_color_argb", 0),
        mediaUri = mediaUri,
        playbackUri = optNullableString("playback_uri"),
        fileName = optString("file_name"),
        sizeBytes = optLong("size_bytes", 0L).coerceAtLeast(0L),
        year = optInt("year", 0),
        releaseDate = optString("release_date"),
        trackNumber = optInt("track_number", 0).coerceAtLeast(0),
        discNumber = optInt("disc_number", 0).coerceAtLeast(0),
        folderPath = optString("folder_path"),
        filePath = optString("file_path"),
        copyright = optString("copyright"),
        codecLabel = optString("codec_label"),
        dateAddedMs = optLong("date_added_ms", 0L),
        dateModifiedMs = optLong("date_modified_ms", 0L),
        replayGainTrackDb = optFiniteFloat("replay_gain_track_db"),
        replayGainTrackPeak = optFiniteFloat("replay_gain_track_peak"),
        replayGainAlbumDb = optFiniteFloat("replay_gain_album_db"),
        replayGainAlbumPeak = optFiniteFloat("replay_gain_album_peak"),
    )
}

private fun JSONObject.optNullableString(key: String): String? =
    takeIf { has(key) && !isNull(key) }?.optString(key)?.takeIf(String::isNotBlank)

private fun JSONObject.optFiniteFloat(key: String): Float? =
    takeIf { has(key) && !isNull(key) }
        ?.optDouble(key)
        ?.takeIf(Double::isFinite)
        ?.toFloat()
