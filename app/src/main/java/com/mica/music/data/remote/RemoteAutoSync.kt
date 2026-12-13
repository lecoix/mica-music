package com.mica.music.data.remote

import com.mica.music.data.remote.navidrome.NavidromeException
import com.mica.music.data.remote.navidrome.NavidromeFailureKind
import com.mica.music.data.remote.webdav.WebDavException
import com.mica.music.data.remote.webdav.WebDavFailureKind
import java.io.IOException

internal data class RemoteSyncTarget(val sourceId: String, val configRevision: Long, val lastSyncAtMs: Long)

internal fun RemoteSourceStatus.syncTarget() = RemoteSyncTarget(instance.id, configRevision, lastSyncAtMs)

internal class RemoteAuthorizationException : IOException("Remote login information is missing or rejected")

internal enum class SyncFailure { TRANSIENT, AUTH, OBSOLETE, PERMANENT }

internal fun Exception.syncFailure(): SyncFailure = when (this) {
    is RemoteAuthorizationException -> SyncFailure.AUTH
    is NavidromeException -> when (kind) {
        NavidromeFailureKind.AUTH -> SyncFailure.AUTH
        NavidromeFailureKind.STALE_OPERATION -> SyncFailure.OBSOLETE
        NavidromeFailureKind.HTTP, NavidromeFailureKind.INVALID_RESPONSE -> SyncFailure.TRANSIENT
        else -> SyncFailure.PERMANENT
    }
    is WebDavException -> when (kind) {
        WebDavFailureKind.AUTH -> SyncFailure.AUTH
        WebDavFailureKind.STALE_OPERATION -> SyncFailure.OBSOLETE
        WebDavFailureKind.HTTP, WebDavFailureKind.RATE_LIMITED -> SyncFailure.TRANSIENT
        else -> SyncFailure.PERMANENT
    }
    is IOException -> SyncFailure.TRANSIENT
    else -> SyncFailure.PERMANENT
}

// Initial batch, then a delayed source-specific job with at most one WorkManager retry.
internal fun remoteRetryAvailable(attempt: Int, targeted: Boolean) = attempt < if (targeted) 1 else 2

internal data class RemoteAutoSyncResult(
    val attempted: Int,
    val succeeded: Int,
    val failedSourceIds: List<String>,
    val retryTargets: List<RemoteSyncTarget>,
    val authorizationRequiredIds: List<String>,
)

internal fun RemoteSourceStatus.needsAutomaticSync(
    nowMs: Long,
    staleAfterMs: Long,
): Boolean {
    if (!instance.enabled || instance.type == RemoteSourceType.SMB) return false
    if (lastSyncAtMs <= 0L) return true
    return nowMs - lastSyncAtMs >= staleAfterMs.coerceAtLeast(0L)
}
