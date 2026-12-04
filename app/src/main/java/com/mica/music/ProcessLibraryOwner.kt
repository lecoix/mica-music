package com.mica.music

/**
 * Tracks started main-activity instances by identity so overlapping activity transitions
 * (`A.onStart -> B.onStart -> A.onStop`) never falsely flip process foreground state to false.
 */
internal class ForegroundActivityTracker {
    private val startedTokens = linkedSetOf<Any>()

    /** Returns true only on the 0 -> 1 transition into foreground. */
    fun onStarted(token: Any): Boolean {
        val enteringForeground = startedTokens.isEmpty()
        startedTokens += token
        return enteringForeground
    }

    /** Returns true only on the 1 -> 0 transition out of foreground. */
    fun onStopped(token: Any): Boolean {
        if (!startedTokens.remove(token)) return false
        return startedTokens.isEmpty()
    }

    val isForeground: Boolean
        get() = startedTokens.isNotEmpty()
}

/**
 * Single-flight gate for process-lifetime library startup bootstrap.
 * Prevents Activity recreation or concurrent ViewModels from restarting full Room cache
 * hydration and startup artwork repair, while allowing retry if an initial bootstrap throws.
 */
internal class SingleFlightLibraryBootstrap {
    private var inFlightOrCompleted = false
    private var completed = false

    fun tryBegin(): Boolean {
        if (inFlightOrCompleted) return false
        inFlightOrCompleted = true
        return true
    }

    fun markCompleted() {
        completed = true
    }

    fun markFailed() {
        if (!completed) {
            inFlightOrCompleted = false
        }
    }

    val isCompleted: Boolean
        get() = completed
}
