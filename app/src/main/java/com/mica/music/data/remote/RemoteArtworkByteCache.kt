package com.mica.music.data.remote

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred

internal class StaleRemoteArtworkPublicationException(
    val expectedCatalogRevision: Long,
    val actualCatalogRevision: Long,
) : IllegalStateException(
    "Remote artwork catalogRevision advanced from $expectedCatalogRevision to $actualCatalogRevision",
)

internal data class RemoteArtworkCacheKey(
    val sourceInstanceId: String,
    val sourceConfigRevision: Long,
    // Null only for immutable, tag-qualified resources. Still require a published reference.
    val catalogRevision: Long? = 0L,
    val validationWindow: Long = 0L,
    val credentialRevision: Long,
    val opaqueArtworkId: String,
) {
    fun requirePublished(current: Long?) {
        check(current != null) { "Remote artwork is no longer published for sourceConfigRevision=$sourceConfigRevision" }
        if (catalogRevision != null && current != catalogRevision) {
            throw StaleRemoteArtworkPublicationException(
                expectedCatalogRevision = catalogRevision,
                actualCatalogRevision = current,
            )
        }
    }
}

/**
 * Bounded in-process cache for authenticated remote artwork bytes.
 *
 * The key intentionally includes source/config/credential revisions so an edited source can never
 * reuse bytes fetched under stale routing or credentials. Concurrent opens for the same key share a
 * single loader; SystemUI commonly opens the same MediaSession artwork URI several times.
 */
internal class RemoteArtworkByteCache(
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val diskCache: RevisionedDiskCache? = null,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<RemoteArtworkCacheKey, ByteArray>(16, 0.75f, true)
    private val inFlight = mutableMapOf<RemoteArtworkCacheKey, CompletableDeferred<ByteArray>>()
    private var residentBytes = 0L

    init {
        require(maxBytes >= 0L) { "Remote artwork cache budget must be non-negative" }
    }

    suspend fun loadPublished(
        key: RemoteArtworkCacheKey,
        guard: suspend (() -> Unit) -> Unit,
        loader: suspend () -> ByteArray,
    ): ByteArray {
        val bytes = getOrLoad(key, guard, loader)
        // RAM/disk hits and followers of a shared request need their own output check.
        guard {}
        return bytes
    }

    suspend fun getOrLoad(
        key: RemoteArtworkCacheKey,
        guard: suspend (() -> Unit) -> Unit = { it() },
        loader: suspend () -> ByteArray,
    ): ByteArray {
        var ownsLoad = false
        val pending = synchronized(lock) {
            entries[key]?.let { return it }
            inFlight[key]?.let { return@synchronized it }
            CompletableDeferred<ByteArray>().also { created ->
                inFlight[key] = created
                ownsLoad = true
            }
        }
        if (!ownsLoad) return pending.await()

        return try {
            val bytes = diskCache?.get(key.diskKey())?.takeIf(ByteArray::isNotEmpty) ?: run {
                guard {}
                val loaded = loader()
                if (loaded.isEmpty()) throw IOException("Remote artwork payload is empty")
                guard {}
                diskCache?.putGuarded(key.diskKey(), loaded, guard)
                loaded
            }
            var published = false
            guard {
                published = true
                synchronized(lock) {
                    cacheLocked(key, bytes)
                    inFlight.remove(key)
                }
            }
            check(published) { "Remote artwork publication guard skipped publish callback" }
            pending.complete(bytes)
            bytes
        } catch (failure: Throwable) {
            synchronized(lock) { inFlight.remove(key) }
            pending.completeExceptionally(failure)
            throw failure
        }
    }

    private fun cacheLocked(key: RemoteArtworkCacheKey, bytes: ByteArray) {
        val byteCount = bytes.size.toLong()
        if (byteCount > maxBytes) return

        entries.remove(key)?.let { previous -> residentBytes -= previous.size.toLong() }
        entries[key] = bytes
        residentBytes += byteCount
        while (residentBytes > maxBytes && entries.isNotEmpty()) {
            val eldest = entries.entries.iterator().next()
            entries.remove(eldest.key)
            residentBytes -= eldest.value.size.toLong()
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 16L * 1024L * 1024L
        const val DEFAULT_DISK_MAX_BYTES = 100L * 1024L * 1024L
        const val DEFAULT_DISK_MAX_ENTRIES = 512
    }

    private fun RemoteArtworkCacheKey.diskKey(): String =
        "remote-art-v2|$validationWindow|$sourceInstanceId|$sourceConfigRevision|$catalogRevision|" +
            "$credentialRevision|$opaqueArtworkId"
}
