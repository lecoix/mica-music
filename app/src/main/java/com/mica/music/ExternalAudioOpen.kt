package com.mica.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.mica.music.data.Song
import com.mica.music.data.SongSource
import com.mica.music.data.TransientPlaybackCatalog
import com.mica.music.data.scanner.AlbumArtCache
import com.mica.music.data.scanner.AudioMetadataProbe
import com.mica.music.data.scanner.AudioMetadataProbeArtifactPolicy
import com.mica.music.data.scanner.CoverColorExtractor
import com.mica.music.data.scanner.TrackDraft
import java.security.MessageDigest

internal data class ExternalAudioOpenRequest(
    val uri: Uri,
    val mimeType: String?,
)

/**
 * Fences asynchronous external-audio probe completions so a slow older `ACTION_VIEW` resolution
 * (including uncancellable native TagLib IO) can never pollute [TransientPlaybackCatalog], flip
 * URI restorability, or hijack playback after a newer external open has already started.
 */
internal class ExternalAudioOpenGenerationGate {
    @Volatile
    private var latestGeneration: Long = 0L

    fun nextGeneration(): Long = synchronized(this) {
        ++latestGeneration
    }

    fun isCurrent(generation: Long): Boolean = generation == latestGeneration

    fun storeIfCurrent(generation: Long, write: () -> String): String? = synchronized(this) {
        if (isCurrent(generation)) write() else null
    }

    @Synchronized
    fun commitResolvedIfCurrent(
        generation: Long,
        resolvedSong: Song?,
        restorable: Boolean,
        transientCatalog: TransientPlaybackCatalog,
        onPlayPublished: (Song) -> Unit,
        onUnreadable: () -> Unit,
    ): Boolean {
        if (!isCurrent(generation)) return false
        if (resolvedSong == null) {
            onUnreadable()
            return true
        }
        val published = transientCatalog.replace(resolvedSong)
        transientCatalog.markRestorable(published.id, restorable)
        onPlayPublished(published)
        return true
    }
}

internal fun parseExternalAudioOpenRequest(intent: Intent?): ExternalAudioOpenRequest? {
    if (intent?.action != Intent.ACTION_VIEW) return null
    val mimeType = intent.type
    if (mimeType != null && !mimeType.startsWith("audio/", ignoreCase = true)) return null
    val uri = intent.data
        ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        ?: return null
    if (uri.scheme != "content") return null
    return ExternalAudioOpenRequest(uri = uri, mimeType = mimeType)
}

/** Reports whether this URI can still be read after the current one-shot intent grant is gone. */
internal fun isExternalAudioUriRestorableNow(context: Context, uri: Uri): Boolean {
    if (uri.scheme != "content") return false
    val resolver = context.contentResolver
    if (resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) return true
    if (uri.authority != "media") return false
    val permission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return Build.VERSION.SDK_INT < 23 ||
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

/** Persists a provider grant and reports whether this URI can survive a process restart. */
internal fun persistExternalAudioUriPermission(
    context: Context,
    intent: Intent?,
    request: ExternalAudioOpenRequest,
): Boolean {
    if (isExternalAudioUriRestorableNow(context, request.uri)) return true
    if (request.uri.scheme != "content") return false
    val resolver = context.contentResolver
    val flags = intent?.flags ?: 0
    if (flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION == 0) return false
    if (flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) return false
    return runCatching {
        resolver.takePersistableUriPermission(
            request.uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        isExternalAudioUriRestorableNow(context, request.uri)
    }.getOrDefault(false)
}

internal fun mergeExternalAudioProbeResult(existing: Song?, probed: Song): Song {
    if (existing == null) return probed
    return probed.copy(
        albumArtUri = probed.albumArtUri ?: existing.albumArtUri,
        playbackUri = existing.playbackUri,
        videoCoverUri = existing.videoCoverUri,
        videoCoverRevision = existing.videoCoverRevision,
        musicVideoUri = null,
        musicVideoRevision = "",
        playCount = existing.playCount,
        totalListenSeconds = existing.totalListenSeconds,
        lastPlayedAtMs = existing.lastPlayedAtMs,
    )
}

internal fun transientExternalSongId(uri: Uri): String =
    "${TransientPlaybackCatalog.TRANSIENT_ID_PREFIX}${sha256(uri.toString())}"

private fun sha256(value: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return buildString(bytes.size * 2) {
        bytes.forEach { byte ->
            val unsigned = byte.toInt() and 0xff
            append("0123456789abcdef"[unsigned ushr 4])
            append("0123456789abcdef"[unsigned and 0x0f])
        }
    }
}

internal object ExternalAudioSongResolver {

    fun resolve(
        context: Context,
        request: ExternalAudioOpenRequest,
        librarySongs: List<Song>,
        transientCatalog: TransientPlaybackCatalog? = null,
        storeArtwork: (() -> String) -> String? = { it() },
    ): Song? {
        val uriText = request.uri.toString()
        val existing = librarySongs.firstOrNull { it.mediaUri == uriText }

        val resolver = context.contentResolver
        val readable = runCatching {
            resolver.openAssetFileDescriptor(request.uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
        if (!readable) return null

        val openable = queryOpenableMetadata(context, request.uri)
        val displayName = openable.displayName
            ?: request.uri.lastPathSegment?.substringAfterLast('/')
            ?: "audio"
        val sourceMime = firstUsefulMime(
            request.mimeType,
            runCatching { resolver.getType(request.uri) }.getOrNull(),
            existing?.metadata?.playbackMimeType,
        )
        val draft = TrackDraft(
            mediaStoreId = externalMediaStoreId(request.uri) ?: 0L,
            title = existing?.title ?: displayName.substringBeforeLast('.', displayName),
            artist = existing?.artist ?: "未知艺术家",
            album = existing?.album ?: "未知专辑",
            albumId = 0L,
            durationSec = existing?.durationSec ?: 0,
            mimeType = sourceMime,
            displayName = displayName,
            sizeBytes = openable.sizeBytes.takeIf { it > 0L } ?: existing?.sizeBytes ?: 0L,
            bitrateBpsFromStore = existing?.metadata?.bitrateKbps?.coerceAtLeast(0)?.times(1_000) ?: 0,
            mediaUri = uriText,
            coverColorArgb = existing?.coverColorArgb ?: CoverColorExtractor.FALLBACK_ARGB,
            year = existing?.year ?: 0,
            releaseDate = existing?.releaseDate.orEmpty(),
            folderPath = existing?.folderPath.orEmpty(),
            filePath = existing?.filePath?.ifBlank { displayName } ?: displayName,
            albumArtist = existing?.albumArtist.orEmpty(),
            copyright = existing?.copyright.orEmpty(),
            codecLabel = existing?.codecLabel.orEmpty(),
            dateAddedMs = existing?.dateAddedMs ?: 0L,
            dateModifiedMs = existing?.dateModifiedMs ?: 0L,
        )
        val probed = runCatching {
            AudioMetadataProbe.probeTrack(
                context = context,
                draft = draft,
                cachedSong = existing,
                // Do not let a speculative external open populate the scanner thumbnail cache.
                artifactPolicy = AudioMetadataProbeArtifactPolicy.READ_ONLY_CANONICAL,
            ).song
        }.getOrNull()
        val baseSong = probed ?: existing ?: return null
        val transientBase = mergeExternalAudioProbeResult(existing = existing, probed = baseSong)
            .copy(
                id = transientExternalSongId(request.uri),
                source = SongSource.TRANSIENT_EXTERNAL,
                playCount = 0,
                totalListenSeconds = 0L,
                lastPlayedAtMs = 0L,
            )
        var color = transientBase.coverColorArgb
        val artwork = materializeExternalManagedArtwork(
            context, transientBase, storeArtwork = storeArtwork,
            readEmbeddedBytes = { ctx, song ->
                AudioMetadataProbe.readEmbeddedArtworkBytes(ctx, song)?.also { bytes ->
                    color = runCatching { CoverColorExtractor.fromBytes(bytes) }.getOrNull() ?: color
                }
            },
        )
        val transientSong = if (artwork == null) transientBase else {
            transientBase.copy(albumArtUri = artwork, coverColorArgb = color)
        }
        return transientCatalog?.replace(transientSong) ?: transientSong
    }

    /**
     * External opens are not persisted in Room `songs`. Ensure any managed embedded artwork URI
     * carries the canonical `external_` song ID and materializes the full-resolution original into
     * the bounded 48 MiB LRU so NowPlaying hero covers, notifications, and widgets render immediately.
     */
    internal fun materializeExternalManagedArtwork(
        context: Context,
        song: Song,
        storeArtwork: (() -> String) -> String? = { it() },
        readEmbeddedBytes: (Context, Song) -> ByteArray? = AudioMetadataProbe::readEmbeddedArtworkBytes,
    ): String? {
        val currentUri = song.albumArtUri
        val managed = currentUri?.let { AlbumArtCache.parseManagedArtworkUri(context, it) }
        val cachedUri = managed?.let { AlbumArtCache.buildManagedArtworkUri(context, song.id, it.contentKey) }
        if (cachedUri != null && AlbumArtCache.hasResidentOriginalArtwork(context, cachedUri)) return cachedUri

        val bytes = runCatching { readEmbeddedBytes(context, song) }.getOrNull()
        if (bytes == null || bytes.isEmpty()) return cachedUri
        return runCatching {
            storeArtwork { AlbumArtCache.storeManagedArtwork(context, song.id, bytes) }
        }.getOrElse { cachedUri }
    }

    private fun queryOpenableMetadata(context: Context, uri: Uri): OpenableMetadata {
        var displayName: String? = null
        var sizeBytes = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    displayName = cursor.getString(nameIndex)
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    sizeBytes = cursor.getLong(sizeIndex).coerceAtLeast(0L)
                }
            }
        }
        return OpenableMetadata(displayName = displayName, sizeBytes = sizeBytes)
    }

    private fun firstUsefulMime(vararg candidates: String?): String =
        candidates.firstOrNull { !it.isNullOrBlank() && it != "audio/*" }
            ?: candidates.firstOrNull { !it.isNullOrBlank() }
            ?: "audio/*"

    private fun externalMediaStoreId(uri: Uri): Long? =
        if (uri.authority == "media") {
            runCatching { ContentUris.parseId(uri) }.getOrNull()
        } else {
            null
        }

    private data class OpenableMetadata(
        val displayName: String?,
        val sizeBytes: Long,
    )
}
