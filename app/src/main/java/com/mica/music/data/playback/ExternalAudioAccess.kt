package com.mica.music.data.playback

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/** Reports whether this URI can still be read after the current one-shot intent grant is gone. */
internal fun isExternalAudioUriRestorableNow(context: Context, uri: Uri): Boolean {
    if (uri.scheme != "content") return false
    val resolver = context.contentResolver
    if (resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) return true
    if (uri.authority != "media") return false
    val permission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return Build.VERSION.SDK_INT < 23 ||
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
