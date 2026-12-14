package com.mica.music.data.remote

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.ListenableWorker.Result
import com.mica.music.data.preferences.RemoteAutoSyncPreferences
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class RemoteAutoSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!RemoteAutoSyncPreferences.enabled(applicationContext)) return Result.success()
        val host = applicationContext as? RemoteRuntimeHost ?: return Result.failure()
        val services = host.remoteRuntimeServices
        val target = inputData.getString(RemoteAutoSyncScheduler.SOURCE_ID)?.let { id ->
            RemoteSyncTarget(
                id,
                inputData.getLong(RemoteAutoSyncScheduler.CONFIG_REVISION, -1),
                inputData.getLong(RemoteAutoSyncScheduler.LAST_SYNC, -1),
            )
        }
        val result = try {
            services.sourceManager.syncEnabledSourcesIfStale(
                staleAfterMs = RemoteAutoSyncScheduler.STALE_AFTER_MS,
                only = target,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            DiagnosticLog.event("RemoteSync", "worker failed error=${error.javaClass.simpleName}")
            return if (remoteRetryAvailable(runAttemptCount, target != null)) Result.retry() else Result.failure()
        }
        DiagnosticLog.event(
            "RemoteSync",
            "attempted=${result.attempted} succeeded=${result.succeeded} failed=${result.failedSourceIds.size} " +
                "retryable=${result.retryTargets.size} authorization=${result.authorizationRequiredIds.size}",
        )
        return result.workerResult(target, runAttemptCount) {
            RemoteAutoSyncScheduler.scheduleRetry(applicationContext, it)
        }
    }
}

internal suspend fun RemoteAutoSyncResult.workerResult(
    target: RemoteSyncTarget?,
    attempt: Int,
    scheduleRetry: suspend (RemoteSyncTarget) -> Unit,
): Result {
    currentCoroutineContext().ensureActive()
    if (failedSourceIds.isEmpty()) return Result.success()
    if (target != null) {
        return if (target in retryTargets && remoteRetryAvailable(attempt, true)) {
            Result.retry()
        } else Result.failure()
    }
    for (retry in retryTargets) {
        currentCoroutineContext().ensureActive()
        scheduleRetry(retry)
    }
    return Result.failure()
}
