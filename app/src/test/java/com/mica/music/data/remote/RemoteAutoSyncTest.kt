package com.mica.music.data.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteAutoSyncTest {
    private val enabled = RemoteSourceInstance(
        id = "source",
        type = RemoteSourceType.NAVIDROME,
        displayName = "Source",
        endpoint = "https://music.example",
        credentialRef = "credential/source",
        enabled = true,
    )

    @Test
    fun retryBudgetCountsInitialBatchAndTwoTargetedAttempts() {
        assertTrue(remoteRetryAvailable(0, targeted = true))
        assertFalse(remoteRetryAvailable(1, targeted = true))
        assertTrue(remoteRetryAvailable(1, targeted = false))
        assertFalse(remoteRetryAvailable(2, targeted = false))
        assertTrue(RemoteAuthorizationException().syncFailure() == SyncFailure.AUTH)
        assertTrue(java.net.SocketTimeoutException().syncFailure() == SyncFailure.TRANSIENT)
        assertTrue(IllegalArgumentException().syncFailure() == SyncFailure.PERMANENT)
    }

    @Test
    fun neverSyncedAndStaleEnabledSourcesNeedAutomaticSync() {
        assertTrue(status(enabled, lastSyncAtMs = 0L).needsAutomaticSync(nowMs = 10_000L, staleAfterMs = 5_000L))
        assertTrue(status(enabled, lastSyncAtMs = 5_000L).needsAutomaticSync(nowMs = 10_000L, staleAfterMs = 5_000L))
    }

    @Test
    fun freshOrDisabledSourcesDoNotNeedAutomaticSync() {
        assertFalse(status(enabled, lastSyncAtMs = 5_001L).needsAutomaticSync(nowMs = 10_000L, staleAfterMs = 5_000L))
        assertFalse(
            status(enabled.copy(enabled = false), lastSyncAtMs = 0L)
                .needsAutomaticSync(nowMs = 10_000L, staleAfterMs = 5_000L),
        )
    }

    @Test
    fun smbNeverStartsBackgroundCatalogScanEvenWhenNeverSyncedOrStale() {
        val smb = enabled.copy(type = RemoteSourceType.SMB, endpoint = "smb://router/share")
        for (lastSync in listOf(0L, 1L, 9_999L)) {
            assertFalse(status(smb, lastSync).needsAutomaticSync(nowMs = 10_000L, staleAfterMs = 5_000L))
        }
    }

    private fun status(instance: RemoteSourceInstance, lastSyncAtMs: Long) = RemoteSourceStatus(
        instance = instance,
        configRevision = 1L,
        catalogRevision = 0L,
        catalogConfigRevision = 0L,
        lastSyncAtMs = lastSyncAtMs,
        trackCount = 0,
    )
}
