package com.mica.music.media

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.FlagSet
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionArtworkCallbackTest {
    @Test fun publishedStackAloneControlsExternalReadsAndDisconnectRevokesThem() {
        val permissions = mutableSetOf<Pair<String, Uri>>()
        val app = ApplicationProvider.getApplicationContext<Context>()
        val context = object : ContextWrapper(app) {
            override fun grantUriPermission(toPackage: String, uri: Uri, modeFlags: Int) {
                assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, modeFlags)
                permissions += toPackage to uri
            }

            override fun revokeUriPermission(toPackage: String, uri: Uri, modeFlags: Int) {
                assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, modeFlags)
                permissions -= toPackage to uri
            }
        }
        val callback = MicaMediaSessionCallback(context, mockk(relaxed = true), mockk(relaxed = true),
            { null }, { null }, { _, item -> item }, { false }, {})
        val controller = mockk<MediaSession.ControllerInfo>(relaxed = true)
        every { controller.packageName } returns "external.car"
        every { controller.isTrusted } returns false
        every { controller.connectionHints } returns Bundle.EMPTY
        val session = mockk<MediaSession>(relaxed = true)
        val listener = slot<Player.Listener>()
        var reads = 0
        fun cover(index: Int) = Uri.parse("content://${app.packageName}.artwork/song/$index")
        fun player(index: Int): Player {
            val player = mockk<Player>(relaxed = true)
            every { player.mediaItemCount } returns 10_000
            every { player.currentMediaItemIndex } returns index
            every { player.previousMediaItemIndex } returns index - 1
            every { player.nextMediaItemIndex } returns index + 1
            every { player.addListener(capture(listener)) } returns Unit
            every { player.getMediaItemAt(any()) } answers {
                reads++
                MediaItem.Builder().setMediaMetadata(
                    MediaMetadata.Builder().setArtworkUri(cover(firstArg())).build(),
                ).build()
            }
            return player
        }
        val old = player(20)
        every { session.player } returns old
        assertTrue(callback.onConnect(session, controller).isAccepted)
        assertEquals(3, reads)
        assertTrue("external.car" to cover(20) in permissions)
        assertFalse("external.car" to cover(100) in permissions)
        val staleListener = listener.captured
        val next = player(100)
        callback.bindArtworkPlayer(next)
        staleListener.onEvents(old, mockk(relaxed = true))
        assertEquals(6, reads)
        assertFalse("external.car" to cover(20) in permissions)
        assertTrue("external.car" to cover(100) in permissions)
        every { next.currentMediaItemIndex } returns 500
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_MEDIA_ITEM_TRANSITION).build())
        listener.captured.onEvents(next, events)
        assertTrue("external.car" to cover(500) in permissions)
        assertFalse("external.car" to cover(100) in permissions)
        callback.onDisconnected(session, controller)
        assertTrue(permissions.isEmpty())
        callback.releaseArtwork()
    }
}
