package com.mica.music.data.remote

import android.content.Context
import com.mica.music.data.DEFAULT_LYRICS_SLOT_PRIORITY
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsHydrationResult
import com.mica.music.data.LyricsSlot
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.Song
import com.mica.music.data.SongSource
import com.mica.music.data.remote.emby.EmbyLyricsLoader
import com.mica.music.data.remote.navidrome.NavidromeHttpExecutor
import com.mica.music.data.remote.navidrome.NavidromeLyricsLoader
import com.mica.music.data.remote.navidrome.NavidromeRequestFactory
import com.mica.music.data.remote.navidrome.UrlConnectionNavidromeHttpExecutor
import com.mica.music.data.remote.smb.SmbLyricsLoader
import com.mica.music.data.remote.smb.SmbStreamRequestResolver
import com.mica.music.data.remote.webdav.WebDavLyricsLoader
import com.mica.music.data.remote.webdav.WebDavStreamRequestResolver
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** On-demand remote lyric hydration. Remote catalog synchronization never downloads lyric payloads. */
class RemoteLyricsRepository internal constructor(
    private val catalogRepository: RemoteCatalogRepository,
    credentialStore: SecureRemoteCredentialStore,
    context: Context? = null,
    navidromeExecutor: NavidromeHttpExecutor = UrlConnectionNavidromeHttpExecutor(),
    navidromeRequestFactory: NavidromeRequestFactory = NavidromeRequestFactory(),
    private val persistentCache: RemoteLyricsDiskCache? = context?.applicationContext?.cacheDir
        ?.resolve("remote_lyrics")
        ?.let(::RemoteLyricsDiskCache),
) {
    private val embyLoader = EmbyLyricsLoader(catalogRepository::sourceOwner, credentialStore)
    private val navidromeLoader = NavidromeLyricsLoader(
        catalogRepository = catalogRepository,
        credentialStore = credentialStore,
        executor = navidromeExecutor,
        requestFactory = navidromeRequestFactory,
    )
    private val embeddedLyricsLoader = context?.applicationContext?.let(::AndroidTagLibEmbeddedLyricsLoader)
    private val webDavLoader = embeddedLyricsLoader?.let { embedded ->
        WebDavLyricsLoader(
            requestResolver = WebDavStreamRequestResolver(catalogRepository::sourceOwner, credentialStore),
            embeddedLoader = embedded,
        )
    }
    private val smbLoader = embeddedLyricsLoader?.let { embedded ->
        SmbLyricsLoader(
            requestResolver = SmbStreamRequestResolver(catalogRepository::sourceOwner, credentialStore),
            embeddedLoader = embedded,
        )
    }

    suspend fun songWithLyrics(
        song: Song,
        isPrefetch: Boolean = false,
    ): Song = songWithLyrics(
        song = song,
        isPrefetch = isPrefetch,
        priority = DEFAULT_LYRICS_SLOT_PRIORITY,
    )

    suspend fun songWithLyrics(
        song: Song,
        isPrefetch: Boolean,
        priority: List<LyricsSlot>,
    ): Song = when (val result = hydrateResult(song, priority, isPrefetch)) {
        is LyricsHydrationResult.Settled -> song.copy(
            lyricsDocument = result.document,
            lyricsLoaded = true,
        )
        is LyricsHydrationResult.TransientUnavailable -> song
    }

    internal suspend fun hydrateResult(
        song: Song,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
        isPrefetch: Boolean = false,
    ): LyricsHydrationResult {
        if (song.lyricsLoaded) return LyricsHydrationResult.Settled(song.lyricsDocument)
        val ref = RemoteMediaIdCodec.decode(song.id)
        if (song.source != SongSource.REMOTE && ref == null) {
            return LyricsHydrationResult.TransientUnavailable(null)
        }
        if (ref == null) {
            return LyricsHydrationResult.Settled(LyricsDocument())
        }
        val status = catalogRepository.sourceStatus(ref.sourceInstanceId)
            ?: return LyricsHydrationResult.Settled(LyricsDocument())
        if (!status.instance.enabled) {
            return LyricsHydrationResult.Settled(LyricsDocument())
        }
        if (isPrefetch && status.instance.type == RemoteSourceType.SMB) {
            return LyricsHydrationResult.TransientUnavailable(null)
        }
        val persistedTrack = catalogRepository.find(listOf(ref))[ref]
        val targetSong = if (
            persistedTrack != null &&
            (song.sizeBytes <= 0L || song.fileName.isBlank())
        ) {
            persistedTrack.toPlaybackSong()
        } else {
            song
        }
        val effectivePriority = priority.ifEmpty { DEFAULT_LYRICS_SLOT_PRIORITY }.distinct()
        val payloadRevision = persistedTrack?.lyricsRevision
            ?.takeIf(String::isNotBlank)
            ?: persistedTrack?.contentRevision.orEmpty()
        val persistentRevisionReady =
            (status.instance.type != RemoteSourceType.SMB && status.instance.type != RemoteSourceType.WEBDAV) ||
                persistedTrack?.lyricsRevision?.isNotBlank() == true
        val revision = buildString {
            append("remote-lyrics-v2:")
            append(status.instance.type.name)
            append(':')
            append(status.configRevision)
            append(':')
            append(status.catalogRevision)
            append(':')
            append(targetSong.lyricsCacheRevision)
            append(':')
            append(payloadRevision)
            if (status.instance.type == RemoteSourceType.EMBY) append(":emby-native-lyrics-v1")
            if (effectivePriority != DEFAULT_LYRICS_SLOT_PRIORITY) {
                append(":slots=")
                append(effectivePriority.joinToString(",") { it.name })
            }
        }
        suspend fun current(publish: () -> Unit = {}) =
            catalogRepository.requireCurrentLyrics(status, ref, persistedTrack, publish)
        val document = try {
            SharedLyricsMemoryCache.load(
                songId = song.id,
                revision = revision,
                lyricsDataVersion = REMOTE_LYRICS_DATA_VERSION,
                isPrefetch = isPrefetch,
                publishIfCurrent = ::current,
            ) {
                current()
                if (persistentRevisionReady && persistentCache != null) {
                    val cached = withContext(Dispatchers.IO) {
                        persistentCache.get(song.id, revision, REMOTE_LYRICS_DATA_VERSION)
                    }
                    if (cached != null) return@load cached
                    current()
                }
                val loaded = when (status.instance.type) {
                    RemoteSourceType.NAVIDROME -> navidromeLoader.load(targetSong)
                    RemoteSourceType.EMBY -> embyLoader.load(targetSong)
                    RemoteSourceType.WEBDAV -> webDavLoader?.load(targetSong, effectivePriority) ?: LyricsDocument()
                    RemoteSourceType.SMB -> com.mica.music.data.remote.smb.SmbOptionalIo.runWhenPlaybackReady(
                        sourceId = ref.sourceInstanceId,
                        mediaId = song.id,
                    ) {
                        smbLoader?.load(targetSong, effectivePriority) ?: LyricsDocument()
                    }
                }
                if (persistentRevisionReady && persistentCache != null) {
                    current()
                    withContext(Dispatchers.IO) {
                        persistentCache.putGuarded(song.id, revision, REMOTE_LYRICS_DATA_VERSION, loaded, ::current)
                    }
                }
                loaded
            }.also { current() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            DiagnosticLog.event(
                "RemoteLyrics",
                "load-failed source=${ref.sourceInstanceId} song=${song.id.takeLast(12)} " +
                    "error=${error.javaClass.simpleName}",
            )
            return LyricsHydrationResult.TransientUnavailable(error)
        }
        return LyricsHydrationResult.Settled(document)
    }

    private companion object {
        const val REMOTE_LYRICS_DATA_VERSION = 4
    }
}
