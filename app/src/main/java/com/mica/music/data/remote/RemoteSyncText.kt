package com.mica.music.data.remote

import android.content.Context
import com.mica.music.R
import com.mica.music.data.remote.webdav.WebDavException

internal fun Context?.remoteTrackCount(count: Int): String =
    this?.resources?.getQuantityString(R.plurals.track_count_short, count, count)
        ?: if (count == 1) "1 track" else "$count tracks"

internal fun Throwable.remoteFailureDetail(context: Context?): String =
    (this as? WebDavException)?.directoryLimit?.let { context?.getString(R.string.webdav_error_dir_limit, it) }
        ?: message?.takeIf(String::isNotBlank)
        ?: javaClass.simpleName
