package com.mica.music.data.local

import android.content.Context
import com.mica.music.R

data class LibrarySyncResult(
    val added: Int,
    val updated: Int,
    val removed: Int,
    val unchanged: Int,
) {
    val hasChanges: Boolean get() = added > 0 || updated > 0 || removed > 0

    fun toSummary(context: Context): String = buildString {
        append(context.getString(R.string.scan_sync_complete))
        if (added > 0) append(context.getString(R.string.scan_sync_added, added))
        if (updated > 0) append(context.getString(R.string.scan_sync_updated, updated))
        if (removed > 0) append(context.getString(R.string.scan_sync_removed, removed))
        if (!hasChanges) append(context.getString(R.string.scan_sync_no_changes))
    }

    fun toSummary(): String = buildString {
        append("Scan complete")
        if (added > 0) append(", $added added")
        if (updated > 0) append(", $updated updated")
        if (removed > 0) append(", $removed removed")
        if (!hasChanges) append(", no changes")
    }
}
