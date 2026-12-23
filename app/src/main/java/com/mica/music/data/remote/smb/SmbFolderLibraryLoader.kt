package com.mica.music.data.remote.smb

import android.content.Context
import androidx.annotation.StringRes
import com.mica.music.R
import com.mica.music.data.remote.RemoteCatalogRepository
import com.mica.music.data.remote.remoteTrackCount
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class SmbFolderLoadingState(
    val requestId: Long = 0,
    val entriesReady: Boolean = false,
    val active: Boolean = false,
    val message: String = "",
)

/** One process-owned user import. No Activity callbacks or song payloads are retained. */
internal class SmbFolderLibraryLoader(
    private val repository: RemoteCatalogRepository,
    private val indexer: SmbFolderLibraryIndexer,
    private val scope: CoroutineScope,
    private val context: Context? = null,
) {
    private fun str(@StringRes id: Int, fallback: String, vararg args: Any): String =
        context?.getString(id, *args) ?: fallback.format(java.util.Locale.ROOT, *args)

    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(SmbFolderLoadingState())
    val state = mutableState.asStateFlow()
    private var request: SmbFolderIndexRequest? = null
    private var job: Job? = null

    suspend fun start(sourceId: String, directory: String, includeChildren: Boolean): Long = withContext(NonCancellable) {
        mutex.withLock {
            request?.let { repository.cancelSmbFolderIndex(it) }
            job?.cancel()
            val next = repository.beginSmbFolderIndex(sourceId)
            if (next == null) {
                request = null
                mutableState.value = mutableState.value.copy(
                    active = false,
                    message = str(R.string.smb_loader_unavailable, "Connection unavailable. Check settings and try again."),
                )
                error("SMB source unavailable")
            }
            request = next
            val accepted = repository.publishSmbFolderIndexState(next) {
                mutableState.value = SmbFolderLoadingState(
                    next.id,
                    active = true,
                    message = str(R.string.smb_loader_reading, "Reading folder…"),
                )
            }
            if (!accepted) {
                request = null
                mutableState.value = SmbFolderLoadingState(
                    message = str(R.string.smb_loader_stale_refresh, "Connection changed. Refresh folder to try again."),
                )
                error("Stale folder request")
            }
            job = scope.launch {
                try {
                    var entriesCount = 0
                    val result = indexer.index(
                        request = next,
                        directory = directory,
                        includeSubdirectories = includeChildren,
                        onEntriesPublished = { count ->
                            entriesCount = count
                            update(next) {
                                it.copy(
                                    entriesReady = true,
                                    message = str(R.string.smb_loader_added_probing, "Added %s, fetching metadata…", context.remoteTrackCount(count)),
                                )
                            }
                        },
                        onProbeProgress = { probed, total ->
                            update(next) {
                                it.copy(
                                    entriesReady = true,
                                    message = str(
                                        R.string.smb_loader_added_probing_progress,
                                        "Added %s, fetching metadata (%d/%d)…",
                                        context.remoteTrackCount(entriesCount),
                                        probed,
                                        total,
                                    ),
                                )
                            }
                        },
                    )
                    update(next) {
                        it.copy(active = false, message = when {
                            !result.complete -> str(R.string.smb_loader_incomplete, "Folder read incomplete; library unchanged")
                            !result.published -> str(R.string.smb_loader_stale_refresh, "Connection changed. Refresh folder to try again.")
                            result.metadataFailedCount > 0 -> str(
                                R.string.smb_loader_partial_failed,
                                "Added %s. Missing metadata for %d. Refresh the folder to try again.",
                                context.remoteTrackCount(result.trackCount),
                                result.metadataFailedCount,
                            )
                            else -> str(
                                R.string.smb_loader_updated,
                                "Track info updated (%s)",
                                context.remoteTrackCount(result.trackCount),
                            )
                        })
                    }
                } catch (failure: Exception) {
                    // A stale request may report its own termination, but never replace a newer state.
                    mutex.withLock {
                        if (request === next) mutableState.value = mutableState.value.copy(
                            active = false,
                            message = if (mutableState.value.entriesReady) {
                                str(R.string.smb_loader_stopped_partial, "Metadata fetch stopped. Added entries kept; refresh folder to retry.")
                            } else {
                                str(R.string.smb_loader_stopped_read, "Folder read stopped. Check connection and try again.")
                            },
                        )
                    }
                    if (failure is CancellationException) throw failure
                }
            }
            next.id
        }
    }

    private suspend fun update(next: SmbFolderIndexRequest, transform: (SmbFolderLoadingState) -> SmbFolderLoadingState) {
        mutex.withLock {
            if (request !== next) return
            check(repository.publishSmbFolderIndexState(next) { mutableState.value = transform(mutableState.value) })
        }
    }

    suspend fun cancel() = withContext(NonCancellable) {
        mutex.withLock {
            request?.let { repository.cancelSmbFolderIndex(it) }
            request = null
            job?.cancel()
            job = null
            mutableState.value = mutableState.value.copy(
                active = false,
                message = str(R.string.smb_loader_cancelled, "Stopped. Added entries kept; refresh folder to finish metadata."),
            )
        }
    }
}
