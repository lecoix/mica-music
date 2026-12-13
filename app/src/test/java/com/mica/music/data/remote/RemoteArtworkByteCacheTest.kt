package com.mica.music.data.remote

import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteArtworkByteCacheTest {
    @Test
    fun lateArtworkCannotReachOutputOrDiskAndUnrelatedChangesReuseTaggedArt() = runBlocking {
        val directory = Files.createTempDirectory("mica-art-race").toFile()
        try {
            fun reopen() = RemoteArtworkByteCache(diskCache = RevisionedDiskCache(directory, 4096, 8))
            val cache = reopen()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val output = java.io.ByteArrayOutputStream()
            var revision = 1L
            val old = key().copy(catalogRevision = revision)
            fun guard(key: RemoteArtworkCacheKey): suspend (() -> Unit) -> Unit = { publish ->
                key.requirePublished(revision)
                publish()
            }
            val late = async {
                runCatching {
                    output.write(cache.loadPublished(old, guard(old)) {
                        entered.complete(Unit)
                        release.await()
                        byteArrayOf(1)
                    })
                }
            }
            entered.await()
            revision++
            val fresh = old.copy(catalogRevision = revision)
            output.write(cache.loadPublished(fresh, guard(fresh)) { byteArrayOf(2) })
            release.complete(Unit)
            assertTrue(late.await().isFailure)
            assertArrayEquals(byteArrayOf(2), output.toByteArray())
            assertArrayEquals(byteArrayOf(2), reopen().getOrLoad(fresh) { error("disk miss") })
            assertArrayEquals(byteArrayOf(3), reopen().getOrLoad(old) { byteArrayOf(3) })
            val tagged = fresh.copy(catalogRevision = null, opaqueArtworkId = "tagged")
            cache.loadPublished(tagged, guard(tagged)) { byteArrayOf(4) }
            revision++
            assertArrayEquals(byteArrayOf(4), reopen().loadPublished(tagged, guard(tagged)) { error("miss") })
            assertTrue(runCatching { cache.loadPublished(tagged, { tagged.requirePublished(null) }) { byteArrayOf(5) } }.isFailure)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `same revisioned artwork key loads once`() = runBlocking {
        val cache = RemoteArtworkByteCache(maxBytes = 1024)
        val key = key()
        var loads = 0

        val first = cache.getOrLoad(key) {
            loads += 1
            byteArrayOf(1, 2, 3)
        }
        val second = cache.getOrLoad(key) {
            loads += 1
            byteArrayOf(9)
        }

        assertArrayEquals(first, second)
        assertEquals(1, loads)
    }

    @Test
    fun `concurrent opens coalesce onto one loader`() = runBlocking {
        val cache = RemoteArtworkByteCache(maxBytes = 1024)
        val key = key()
        val loads = AtomicInteger(0)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        val first = async {
            cache.getOrLoad(key) {
                loads.incrementAndGet()
                entered.complete(Unit)
                release.await()
                byteArrayOf(4, 5, 6)
            }
        }
        entered.await()
        val second = async {
            cache.getOrLoad(key) {
                loads.incrementAndGet()
                byteArrayOf(7)
            }
        }
        release.complete(Unit)

        assertArrayEquals(first.await(), second.await())
        assertEquals(1, loads.get())
    }

    @Test
    fun `credential config or catalog revision change cannot reuse stale bytes`() = runBlocking {
        val cache = RemoteArtworkByteCache(maxBytes = 1024)
        val loads = AtomicInteger(0)
        val original = key()
        val changedCredential = original.copy(credentialRevision = original.credentialRevision + 1)
        val changedConfig = original.copy(sourceConfigRevision = original.sourceConfigRevision + 1)
        val changedCatalog = original.copy(catalogRevision = checkNotNull(original.catalogRevision) + 1)

        cache.getOrLoad(original) { byteArrayOf(loads.incrementAndGet().toByte()) }
        cache.getOrLoad(changedCredential) { byteArrayOf(loads.incrementAndGet().toByte()) }
        cache.getOrLoad(changedConfig) { byteArrayOf(loads.incrementAndGet().toByte()) }
        cache.getOrLoad(changedCatalog) { byteArrayOf(loads.incrementAndGet().toByte()) }

        assertEquals(4, loads.get())
    }

    @Test
    fun `least recently used bytes are evicted within budget`() = runBlocking {
        val cache = RemoteArtworkByteCache(maxBytes = 4)
        val loads = AtomicInteger(0)
        val firstKey = key().copy(opaqueArtworkId = "cover-a")
        val secondKey = key().copy(opaqueArtworkId = "cover-b")

        cache.getOrLoad(firstKey) {
            loads.incrementAndGet()
            byteArrayOf(1, 1, 1)
        }
        cache.getOrLoad(secondKey) {
            loads.incrementAndGet()
            byteArrayOf(2, 2, 2)
        }
        cache.getOrLoad(secondKey) {
            loads.incrementAndGet()
            byteArrayOf(8)
        }
        cache.getOrLoad(firstKey) {
            loads.incrementAndGet()
            byteArrayOf(3, 3, 3)
        }

        assertEquals(3, loads.get())
    }

    @Test
    fun `failed load is not cached and can be retried`() = runBlocking {
        val cache = RemoteArtworkByteCache(maxBytes = 1024)
        val key = key()
        var loads = 0

        val firstFailure = runCatching {
            cache.getOrLoad(key) {
                loads += 1
                error("boom")
            }
        }
        val recovered = cache.getOrLoad(key) {
            loads += 1
            byteArrayOf(6)
        }

        assertTrue(firstFailure.isFailure)
        assertArrayEquals(byteArrayOf(6), recovered)
        assertEquals(2, loads)
    }

    @Test
    fun `empty byte payload is rejected and never negative-cached in memory or disk`() = runBlocking {
        val directory = Files.createTempDirectory("mica-remote-artwork-empty").toFile()
        try {
            val cache = RemoteArtworkByteCache(
                maxBytes = 1024,
                diskCache = RevisionedDiskCache(directory, maxBytes = 4096, maxEntries = 8),
            )
            val key = key()
            var loads = 0

            val emptyAttempt = runCatching {
                cache.getOrLoad(key) {
                    loads += 1
                    ByteArray(0)
                }
            }
            val recovered = cache.getOrLoad(key) {
                loads += 1
                byteArrayOf(7, 8, 9)
            }

            assertTrue(emptyAttempt.isFailure)
            assertArrayEquals(byteArrayOf(7, 8, 9), recovered)
            assertEquals(2, loads)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `disk cache survives new artwork cache instance and keeps revision fencing`() = runBlocking {
        val directory = Files.createTempDirectory("mica-remote-artwork").toFile()
        try {
            val loads = AtomicInteger(0)
            val first = RemoteArtworkByteCache(
                maxBytes = 1024,
                diskCache = RevisionedDiskCache(directory, maxBytes = 4096, maxEntries = 8),
            )
            val original = key()
            assertArrayEquals(
                byteArrayOf(1, 2, 3),
                first.getOrLoad(original) {
                    loads.incrementAndGet()
                    byteArrayOf(1, 2, 3)
                },
            )

            val reopened = RemoteArtworkByteCache(
                maxBytes = 1024,
                diskCache = RevisionedDiskCache(directory, maxBytes = 4096, maxEntries = 8),
            )
            assertArrayEquals(
                byteArrayOf(1, 2, 3),
                reopened.getOrLoad(original) {
                    loads.incrementAndGet()
                    byteArrayOf(9)
                },
            )
            assertEquals(1, loads.get())

            reopened.getOrLoad(original.copy(opaqueArtworkId = "cover-new-revision")) {
                loads.incrementAndGet()
                byteArrayOf(4)
            }
            assertEquals(2, loads.get())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `guard skipping publish callback fails closed without leaking inFlight entry`() = runBlocking {
        val cache = RemoteArtworkByteCache(maxBytes = 1024)
        val key = key()
        val skipped = runCatching {
            cache.getOrLoad(key = key, guard = { /* bug: forgot to call it() */ }) {
                byteArrayOf(1, 2, 3)
            }
        }
        assertTrue(skipped.isFailure)

        // Subsequent call must not hang waiting on a leaked CompletableDeferred.
        val recovered = cache.getOrLoad(key) { byteArrayOf(9, 8, 7) }
        assertArrayEquals(byteArrayOf(9, 8, 7), recovered)
    }

    @Test
    fun `disk cache overwrites existing key deterministically`() {
        val directory = Files.createTempDirectory("mica-remote-artwork-overwrite").toFile()
        try {
            val disk = RevisionedDiskCache(directory, maxBytes = 4096, maxEntries = 8)
            disk.put("same-key", byteArrayOf(1, 2, 3))
            assertArrayEquals(byteArrayOf(1, 2, 3), disk.get("same-key"))
            disk.put("same-key", byteArrayOf(4, 5, 6, 7))
            assertArrayEquals(byteArrayOf(4, 5, 6, 7), disk.get("same-key"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `mid stream catalog revision advance retries against fresh revision and fails closed if unpublished`() = runBlocking {
        val cache = RemoteArtworkByteCache(maxBytes = 1024)
        var currentCatalogRevision: Long? = 1L
        val oldKey = key().copy(catalogRevision = 1L)

        val reboundedBytes = loadArtworkWithCatalogRevisionRetry(
            cache = cache,
            initialKey = oldKey,
            initialPlan = RemoteArtworkLoadPlan(
                sourceInstanceId = oldKey.sourceInstanceId,
                sourceConfigRevision = oldKey.sourceConfigRevision,
                credentialRevision = oldKey.credentialRevision,
                load = {
                    // Simulate background two-stage WebDAV checkpoint advancing catalogRevision mid-fetch.
                    currentCatalogRevision = 2L
                    byteArrayOf(10)
                },
            ),
            publishGuard = { candidateKey, publish ->
                candidateKey.requirePublished(currentCatalogRevision)
                publish()
            },
            rebindCurrentKey = {
                val rev = currentCatalogRevision ?: return@loadArtworkWithCatalogRevisionRetry null
                val freshKey = oldKey.copy(catalogRevision = rev)
                freshKey to RemoteArtworkLoadPlan(
                    sourceInstanceId = freshKey.sourceInstanceId,
                    sourceConfigRevision = freshKey.sourceConfigRevision,
                    credentialRevision = freshKey.credentialRevision,
                    load = { byteArrayOf(20, 21) },
                )
            },
        )
        assertArrayEquals(byteArrayOf(20, 21), reboundedBytes)

        // When the artwork is removed or source disabled (currentCatalogRevision == null), fail closed.
        val revokedKey = oldKey.copy(catalogRevision = 2L, opaqueArtworkId = "revoked")
        val revokedAttempt = runCatching {
            loadArtworkWithCatalogRevisionRetry(
                cache = cache,
                initialKey = revokedKey,
                initialPlan = RemoteArtworkLoadPlan(
                    sourceInstanceId = revokedKey.sourceInstanceId,
                    sourceConfigRevision = revokedKey.sourceConfigRevision,
                    credentialRevision = revokedKey.credentialRevision,
                    load = {
                        currentCatalogRevision = null
                        byteArrayOf(99)
                    },
                ),
                publishGuard = { candidateKey, publish ->
                    candidateKey.requirePublished(currentCatalogRevision)
                    publish()
                },
                rebindCurrentKey = { null },
            )
        }
        assertTrue(revokedAttempt.isFailure)
    }

    private fun key() = RemoteArtworkCacheKey(
        sourceInstanceId = "nav-1",
        sourceConfigRevision = 4,
        catalogRevision = 9,
        credentialRevision = 7,
        opaqueArtworkId = "cover-42",
    )
}
