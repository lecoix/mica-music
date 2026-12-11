package com.mica.music.data.remote.smb

import com.mica.music.data.DEFAULT_LYRICS_SLOT_PRIORITY
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsSlot
import com.mica.music.data.LyricsSlots
import com.mica.music.data.Song
import com.mica.music.data.remote.RemoteEmbeddedLyricsLoader
import com.mica.music.data.scanner.ExternalLyricsReader
import com.mica.music.data.scanner.LyricsSanitizer
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException

/** On-demand file lyrics over SMB. Catalog sync never opens lyric payloads. */
internal class SmbLyricsLoader(
    private val requestResolver: SmbPlaybackRequestResolver,
    private val embeddedLoader: RemoteEmbeddedLyricsLoader,
    private val sessionFactory: SmbSessionFactory = SmbjSessionFactory(),
) {
    suspend fun load(
        song: Song,
        priority: List<LyricsSlot> = DEFAULT_LYRICS_SLOT_PRIORITY,
    ): LyricsDocument {
        val request = requestResolver.resolve(song.id) ?: return LyricsDocument()
        val effectivePriority = priority.ifEmpty { DEFAULT_LYRICS_SLOT_PRIORITY }.distinct()
        return withContext(Dispatchers.IO) {
            var session: SmbSessionHandle? = null
            try {
                session = sessionFactory.open(request.endpoint, request.login)
                val parentPath = request.relativePath.substringBeforeLast('/', "")
                val audioName = request.relativePath.substringAfterLast('/')
                val baseName = audioName.substringBeforeLast('.').trim()
                val coroutine = currentCoroutineContext()
                if (session.supportsDirectOpenLookup) {
                    // Fast path: probe same-stem sidecars (lowercase + uppercase extensions for
                    // case-sensitive Linux Samba shares) in user-configured slot priority order
                    // without enumerating the entire parent directory.
                    for (slot in effectivePriority) {
                        coroutine.ensureActive()
                        when (slot) {
                            LyricsSlot.EXTERNAL_TTML -> if (baseName.isNotEmpty()) {
                                tryReadDirectSidecarCandidates(
                                    session = session,
                                    endpoint = request.endpoint,
                                    parentPath = parentPath,
                                    baseName = baseName,
                                    extensions = TTML_EXTENSIONS,
                                )?.let { return@withContext LyricsSlots(externalTtml = it).selected( listOf(LyricsSlot.EXTERNAL_TTML) ) }
                            }
                            LyricsSlot.EXTERNAL_LRC -> if (baseName.isNotEmpty()) {
                                tryReadDirectSidecarCandidates(
                                    session = session,
                                    endpoint = request.endpoint,
                                    parentPath = parentPath,
                                    baseName = baseName,
                                    extensions = LRC_EXTENSIONS,
                                )?.let { return@withContext LyricsSlots(externalLrc = it).selected( listOf(LyricsSlot.EXTERNAL_LRC) ) }
                            }
                            LyricsSlot.EMBEDDED -> {
                                readEmbeddedLyrics(session, request, song)
                                    .takeIf { it.lines.isNotEmpty() }
                                    ?.let { return@withContext it }
                            }
                        }
                    }
                    LyricsDocument()
                } else {
                    val needSidecars = baseName.isNotEmpty() && effectivePriority.any {
                        it == LyricsSlot.EXTERNAL_TTML || it == LyricsSlot.EXTERNAL_LRC
                    }
                    val sidecars = if (needSidecars) {
                        enumerateMatchingSidecars(
                            session = session,
                            endpoint = request.endpoint,
                            parentPath = parentPath,
                            baseName = baseName,
                        )
                    } else {
                        emptyList()
                    }

                    for (slot in effectivePriority) {
                        coroutine.ensureActive()
                        when (slot) {
                            LyricsSlot.EXTERNAL_TTML -> if (sidecars.isNotEmpty()) {
                                val ttml = readSidecars(
                                    session = session,
                                    endpoint = request.endpoint,
                                    parentPath = parentPath,
                                    entries = sidecars.filter { it.name.endsWith(".ttml", ignoreCase = true) },
                                )
                                LyricsSanitizer.pickBestDocument(ttml)
                                    ?.let { return@withContext LyricsSlots(externalTtml = it).selected(listOf(LyricsSlot.EXTERNAL_TTML)) }
                            }
                            LyricsSlot.EXTERNAL_LRC -> if (sidecars.isNotEmpty()) {
                                val lrc = readSidecars(
                                    session = session,
                                    endpoint = request.endpoint,
                                    parentPath = parentPath,
                                    entries = sidecars.filter { it.name.endsWith(".lrc", ignoreCase = true) },
                                )
                                LyricsSanitizer.pickBestDocument(lrc)
                                    ?.let { return@withContext LyricsSlots(externalLrc = it).selected(listOf(LyricsSlot.EXTERNAL_LRC)) }
                            }
                            LyricsSlot.EMBEDDED -> {
                                readEmbeddedLyrics(session, request, song)
                                    .takeIf { it.lines.isNotEmpty() }
                                    ?.let { return@withContext it }
                            }
                        }
                    }
                    LyricsDocument()
                }
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                throw if (failure is IOException) failure else IOException("SMB lyrics read failed", failure)
            } finally {
                runCatching { session?.close() }
            }
        }
    }

    private suspend fun enumerateMatchingSidecars(
        session: SmbSessionHandle,
        endpoint: SmbEndpoint,
        parentPath: String,
        baseName: String,
    ): List<SmbDirectoryEntry> {
        val coroutine = currentCoroutineContext()
        val entries = ArrayList<SmbDirectoryEntry>()
        var visited = 0
        session.visit(endpoint.serverPath(parentPath)) { entry ->
            coroutine.ensureActive()
            if (++visited > SmbDirectoryBrowser.MAX_VISITED_ENTRIES) {
                throw IOException("SMB lyric directory exceeds budget")
            }
            if (!entry.isDirectory && (entry.name.equals("$baseName.lrc", true) || entry.name.equals("$baseName.ttml", true))) {
                if (entries.size >= 16) throw IOException("Too many ambiguous lyric sidecars")
                entries += entry
            }
            true
        }
        return entries
            .asSequence()
            .filterNot(SmbDirectoryEntry::isDirectory)
            .filter { entry ->
                entry.name.equals("$baseName.lrc", ignoreCase = true) ||
                    entry.name.equals("$baseName.ttml", ignoreCase = true)
            }
            .sortedWith(
                compareBy<SmbDirectoryEntry> {
                    if (it.name.endsWith(".ttml", ignoreCase = true)) 0 else 1
                }.thenBy { it.name.lowercase() },
            )
            .toList()
    }

    private suspend fun readEmbeddedLyrics(
        session: SmbSessionHandle,
        request: SmbPlaybackRequest,
        song: Song,
    ): LyricsDocument {
        val embedded = SmbSeekableByteSource(
            session.openFile(request.endpoint.serverPath(request.relativePath)),
        ).use { source ->
            embeddedLoader.load(source, song.fileName, song.metadata.playbackMimeType)
        }
        return LyricsSlots(embedded = embedded).selected(listOf(LyricsSlot.EMBEDDED))
    }

    private fun readSidecars(
        session: SmbSessionHandle,
        endpoint: SmbEndpoint,
        parentPath: String,
        entries: List<SmbDirectoryEntry>,
    ): List<LyricsDocument> = entries.mapNotNull { entry ->
        val relativePath = SmbPathCodec.normalizeRelativePath(
            if (parentPath.isBlank()) entry.name else "$parentPath/${entry.name}",
        )
        readSidecar(session, endpoint.serverPath(relativePath))
    }

    private suspend fun tryReadDirectSidecarCandidates(
        session: SmbSessionHandle,
        endpoint: SmbEndpoint,
        parentPath: String,
        baseName: String,
        extensions: List<String>,
    ): LyricsDocument? {
        val coroutine = currentCoroutineContext()
        for (extension in extensions) {
            coroutine.ensureActive()
            tryReadDirectSidecar(session, endpoint, parentPath, "$baseName.$extension")
                ?.let { return it }
        }
        return null
    }

    private fun tryReadDirectSidecar(
        session: SmbSessionHandle,
        endpoint: SmbEndpoint,
        parentPath: String,
        fileName: String,
    ): LyricsDocument? {
        val relativePath = SmbPathCodec.normalizeRelativePath(
            if (parentPath.isBlank()) fileName else "$parentPath/$fileName",
        )
        val file = session.openFileIfExists(endpoint.serverPath(relativePath)) ?: return null
        val doc = readOpenedSidecar(file) ?: return null
        return LyricsSanitizer.pickBestDocument(listOf(doc))
    }

    private fun readSidecar(session: SmbSessionHandle, serverPath: String): LyricsDocument? =
        readOpenedSidecar(session.openFile(serverPath))

    private fun readOpenedSidecar(file: SmbRandomAccessFile): LyricsDocument? =
        file.use { input ->
            val length = input.length
            if (length < 0L || length > ExternalLyricsReader.MAX_EXTERNAL_LYRICS_BYTES || length > Int.MAX_VALUE) {
                throw IOException("SMB lyrics exceeds size limit")
            }
            val bytes = ByteArray(length.toInt())
            var offset = 0
            while (offset < bytes.size) {
                val read = input.read(offset.toLong(), bytes, offset, bytes.size - offset)
                if (read < 0) throw IOException("SMB lyrics ended before declared length")
                if (read == 0) throw IOException("SMB lyrics read made no progress")
                offset += read
            }
            ExternalLyricsReader.parseRemoteDocument(bytes)
        }

    private companion object {
        val TTML_EXTENSIONS = listOf("ttml", "TTML")
        val LRC_EXTENSIONS = listOf("lrc", "LRC")
    }
}
