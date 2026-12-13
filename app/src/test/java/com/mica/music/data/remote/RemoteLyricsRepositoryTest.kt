package com.mica.music.data.remote

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mica.music.data.SharedLyricsMemoryCache
import com.mica.music.data.local.MicaDatabase
import com.mica.music.data.remote.navidrome.NavidromeHttpExecutor
import com.mica.music.data.remote.navidrome.NavidromeRequestFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteLyricsRepositoryTest {
    private lateinit var database: MicaDatabase
    private lateinit var catalog: RemoteCatalogRepository

    private val source = RemoteSourceInstance(
        id = "nav-cache",
        type = RemoteSourceType.NAVIDROME,
        displayName = "Cache",
        endpoint = "https://music.example",
        credentialRef = "credential-nav-cache",
    )
    private val track = RemoteTrackSummary(
        ref = RemoteTrackRef(source.id, "song-cache"),
        title = "Cache Song",
        artist = "Artist",
        durationSec = 100,
        sizeBytes = 1234,
    )
    private val credential = RemoteCredentialSnapshot(
        credentialRef = source.credentialRef,
        revision = 1,
        material = RemoteCredentialMaterial.UsernamePassword("alice", "password"),
    )

    @Before
    fun setUp() {
        SharedLyricsMemoryCache.clear()
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MicaDatabase::class.java,
        ).allowMainThreadQueries().build()
        catalog = RemoteCatalogRepository(database)
    }

    @After
    fun tearDown() {
        SharedLyricsMemoryCache.clear()
        database.close()
    }

    @Test
    fun staleNetworkLyricsCannotPopulateDiskOrReplaceNewDocument() = runTest {
        publishCatalog()
        val directory = Files.createTempDirectory("mica-lyrics-race").toFile()
        try {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var calls = 0
            val repo = repository(NavidromeHttpExecutor {
                if (++calls == 1) {
                    entered.complete(Unit)
                    release.await()
                    structuredResponse("Old")
                } else structuredResponse("New")
            }, RemoteLyricsDiskCache(directory))
            val song = track.toPlaybackSong()
            val old = async { repo.songWithLyrics(song) }
            entered.await()
            publishCatalog()
            val fresh = repo.songWithLyrics(song)
            release.complete(Unit)
            assertFalse(old.await().lyricsLoaded)
            assertEquals("New", fresh.lyricsDocument.lines.single().parts.single().text)
            assertEquals(1, directory.listFiles()!!.size)
            SharedLyricsMemoryCache.clear()
            assertEquals(fresh, repo.songWithLyrics(song))
            assertEquals(2, calls)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `same catalog revision reuses shared lyrics cache and new catalog revision reloads`() = runTest {
        publishCatalog()
        var calls = 0
        val repository = repository(
            NavidromeHttpExecutor {
                calls++
                structuredResponse("Line $calls")
            },
        )
        val song = track.toPlaybackSong()

        val first = repository.songWithLyrics(song)
        val second = repository.songWithLyrics(song)

        assertEquals(1, calls)
        assertTrue(first.lyricsLoaded)
        assertEquals("Line 1", first.lyricsDocument.lines.single().parts.single().text)
        assertEquals(first.lyricsDocument, second.lyricsDocument)

        publishCatalog()
        val third = repository.songWithLyrics(song)

        assertEquals(2, calls)
        assertEquals("Line 2", third.lyricsDocument.lines.single().parts.single().text)
    }

    @Test
    fun `network or auth failure is not cached as permanent no-lyrics result`() = runTest {
        publishCatalog()
        var calls = 0
        val repository = repository(
            NavidromeHttpExecutor {
                calls++
                """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Auth failed"}}}"""
            },
        )
        val song = track.toPlaybackSong()

        val first = repository.songWithLyrics(song)
        val second = repository.songWithLyrics(song)

        assertEquals(2, calls)
        assertFalse(first.lyricsLoaded)
        assertFalse(second.lyricsLoaded)
        assertTrue(first.lyricsDocument.lines.isEmpty())
    }

    @Test
    fun `successful lyrics survive memory reset through revisioned disk cache`() = runTest {
        publishCatalog()
        val directory = Files.createTempDirectory("mica-remote-lyrics-repository").toFile()
        try {
            var calls = 0
            val diskCache = RemoteLyricsDiskCache(directory)
            val firstRepository = repository(
                executor = NavidromeHttpExecutor {
                    calls++
                    structuredResponse("Persisted")
                },
                persistentCache = diskCache,
            )
            val song = track.toPlaybackSong()

            assertEquals("Persisted", firstRepository.songWithLyrics(song).lyricsDocument.lines.single().parts.single().text)
            assertEquals(1, calls)

            SharedLyricsMemoryCache.clear()
            val reopenedRepository = repository(
                executor = NavidromeHttpExecutor {
                    calls++
                    structuredResponse("Network should not win")
                },
                persistentCache = RemoteLyricsDiskCache(directory),
            )
            val reopened = reopenedRepository.songWithLyrics(song)

            assertEquals(1, calls)
            assertEquals("Persisted", reopened.lyricsDocument.lines.single().parts.single().text)
        } finally {
            directory.deleteRecursively()
        }
    }

    private suspend fun publishCatalog() {
        if (catalog.source(source.id) == null) catalog.upsertSource(source)
        val operation = requireNotNull(catalog.beginOperation(source.id))
        assertTrue(catalog.publishCatalogIfCurrent(operation.token, listOf(track)))
    }

    private fun repository(
        executor: NavidromeHttpExecutor,
        persistentCache: RemoteLyricsDiskCache? = null,
    ): RemoteLyricsRepository = RemoteLyricsRepository(
        catalogRepository = catalog,
        credentialStore = SecureRemoteCredentialStore { credential },
        navidromeExecutor = executor,
        navidromeRequestFactory = NavidromeRequestFactory(saltProvider = { "fixedsalt" }),
        persistentCache = persistentCache,
    )

    private fun structuredResponse(value: String): String =
        """{"subsonic-response":{"status":"ok","lyricsList":{"structuredLyrics":[{"line":[{"start":1000,"value":"$value"}]}]}}}"""
}
