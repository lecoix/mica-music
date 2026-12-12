package com.mica.music.util

import java.security.MessageDigest

/**
 * Sparse, always-on restart evidence. Never includes media IDs, filenames or full playlists.
 * A digest is for correlating queue versions, not for reconstructing their contents.
 */
internal object ShuffleRestoreTrace {
    fun orderKey(ids: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        ids.forEach { id ->
            digest.update(id.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        val abbreviated = digest.digest().take(6).joinToString("") { "%02x".format(it) }
        return "${ids.size}:$abbreviated"
    }

    fun record(stage: String, fields: String) {
        DiagnosticLog.important("ShuffleRestore", "$stage $fields")
    }
}
