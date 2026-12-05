package com.mica.music.media

/**
 * Fences asynchronous service cold-restore callbacks against user/controller queue mutations
 * (for example: play a new queue then clear it) that occur while Room bootstrap resolution is
 * suspended in flight.
 */
internal class ServiceColdRestoreGate {
    private var queueMutationGeneration: Long = 0L
    private var restoreInFlight: Boolean = false
    private var restoreFinished: Boolean = false
    private var applyingColdRestore: Boolean = false

    val inFlight: Boolean get() = restoreInFlight
    val finished: Boolean get() = restoreFinished
    val currentGeneration: Long get() = queueMutationGeneration

    fun beginSharedRestore(currentItemCount: Int): Long? {
        if (restoreInFlight || restoreFinished) return null
        if (currentItemCount > 0) {
            restoreFinished = true
            return null
        }
        restoreInFlight = true
        return queueMutationGeneration
    }

    fun onQueueMutated(): Boolean {
        if (applyingColdRestore) return false
        queueMutationGeneration += 1L
        restoreFinished = true
        return true
    }

    fun isGenerationCurrent(capturedGeneration: Long): Boolean =
        queueMutationGeneration == capturedGeneration

    fun finishSharedRestore(
        capturedGeneration: Long,
        currentItemCount: Int,
        hasBootstrap: Boolean,
        apply: () -> Unit,
    ): Boolean {
        restoreInFlight = false
        restoreFinished = true
        if (!hasBootstrap || currentItemCount != 0 || queueMutationGeneration != capturedGeneration) {
            return false
        }
        applyingColdRestore = true
        try {
            apply()
        } finally {
            applyingColdRestore = false
        }
        return true
    }

    fun abortSharedRestore() {
        restoreInFlight = false
        restoreFinished = true
    }
}
