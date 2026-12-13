package com.mica.music.media

import android.net.Uri

internal class ArtworkWindow(val current: Uri?, val adjacent: Set<Uri>) {
    companion object {
        val Empty = ArtworkWindow(null, emptySet())
    }
}

/** Media3's navigation indices follow the accepted order, including a shuffled queue. */
internal fun artworkWindow(
    count: Int,
    current: Int,
    previous: Int,
    next: Int,
    artworkAt: (Int) -> Uri?,
): ArtworkWindow {
    if (current !in 0 until count) return ArtworkWindow.Empty
    val neighbors = buildSet {
        if (previous in 0 until count && previous != current) artworkAt(previous)?.let(::add)
        if (next in 0 until count && next != current && next != previous) artworkAt(next)?.let(::add)
    }
    return ArtworkWindow(artworkAt(current), neighbors)
}

/**
 * Confined to the session application looper. Android grants belong to a package, so a
 * disconnect only removes permissions that no remaining controller of that package needs.
 */
internal class SessionArtworkGrants<C : Any>(
    private val ownPackage: String,
    private val grant: (String, Uri) -> Boolean,
    private val revoke: (String, Uri) -> Boolean,
) {
    private class Recipient(val name: String, val timeline: Boolean)
    private val controllers = mutableMapOf<C, Recipient>()
    private val held = mutableSetOf<Pair<String, Uri>>()
    private var window = ArtworkWindow.Empty
    private var generation = 0L
    private var closed = false
    val hasControllers get() = controllers.isNotEmpty()

    fun connect(controller: C, name: String, timeline: Boolean) {
        if (closed || name == ownPackage || name.isBlank()) return
        controllers[controller] = Recipient(name, timeline)
        reconcile()
    }

    fun disconnect(controller: C) {
        if (controllers.remove(controller) == null) return
        if (controllers.isEmpty()) {
            generation++
            window = ArtworkWindow.Empty
        }
        reconcile()
    }

    fun beginWindow(): Long = ++generation

    fun publish(request: Long, next: ArtworkWindow) {
        if (closed || request != generation) return
        window = next
        reconcile()
    }

    fun release() {
        closed = true
        generation++
        window = ArtworkWindow.Empty
        controllers.clear()
        reconcile()
    }

    private fun reconcile() {
        val wanted = buildSet {
            for (recipient in controllers.values) {
                fun include(uri: Uri) {
                    if (ArtworkUriGrantPolicy.isGrantable(ownPackage, uri)) add(recipient.name to uri)
                }
                window.current?.let(::include)
                if (recipient.timeline) window.adjacent.forEach(::include)
            }
        }
        // Never mark a failed Binder call as granted. A later refresh can retry it.
        for (entry in wanted) {
            if (entry !in held && grant(entry.first, entry.second)) held.add(entry)
        }
        val iterator = held.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry !in wanted && revoke(entry.first, entry.second)) iterator.remove()
        }
    }
}
