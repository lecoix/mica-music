package com.mica.music.actions

import android.app.Activity
import android.content.ClipData
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.StringRes
import androidx.core.net.toUri
import com.mica.music.R
import com.mica.music.data.DsdSupport
import com.mica.music.data.Song
import com.mica.music.util.DiagnosticLog

internal const val LYRICO_PACKAGE_NAME = "com.lonx.lyrico"
internal const val LYRICO_EDIT_TAG_ACTION = "com.lonx.lyrico.action.EDIT_TAG"
private const val LYRICO_EDIT_TAG_MIME = "audio/*"

internal interface LyricoTagEditorHost {
    fun launchLyricoTagEditor(intent: Intent, songId: String): Boolean
}

fun shareSong(context: Context, song: Song): Boolean {
    val shareText = buildSongShareText(context, song)
    val uri = song.mediaUri.toUri()
    val mime = resolveShareMimeType(context, song, uri)

    if (uri.scheme == "content" || uri.scheme == "file") {
        val streamIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, song.title)
            putExtra(Intent.EXTRA_TEXT, shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, song.title, uri)
        }
        if (launchShareChooser(context, streamIntent)) return true
    }

    val textIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, shareText)
        putExtra(Intent.EXTRA_SUBJECT, song.title)
    }
    return launchShareChooser(context, textIntent)
}

private fun buildSongShareText(context: Context, song: Song): String = buildString {
    append(song.title)
    if (song.artist.isNotBlank()) append(" — ").append(song.artist)
    if (song.album.isNotBlank()) append(context.getString(R.string.song_share_album_line, song.album))
    append("\n")
    append(song.metadata.formatLabel)
    if (song.metadata.sampleRateLabel.isNotBlank()) append(" · ").append(song.metadata.sampleRateLabel)
    if (song.filePath.isNotBlank()) append("\n").append(song.filePath)
}

private fun resolveShareMimeType(context: Context, song: Song, uri: Uri): String {
    song.metadata.playbackMimeType.takeIf { it.isNotBlank() }?.let { return it }
    runCatching { context.contentResolver.getType(uri) }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?.let { return it }
    val path = song.filePath.ifBlank { uri.lastPathSegment.orEmpty() }
    val ext = path.substringAfterLast('.', "")
    if (DsdSupport.isDsdExtension(ext)) {
        return DsdSupport.mimeForExtension(ext)
    }
    return when {
        path.endsWith(".flac", ignoreCase = true) -> "audio/flac"
        path.endsWith(".mp3", ignoreCase = true) -> "audio/mpeg"
        path.endsWith(".wav", ignoreCase = true) -> "audio/wav"
        path.endsWith(".m4a", ignoreCase = true) -> "audio/mp4"
        path.endsWith(".aac", ignoreCase = true) -> "audio/aac"
        path.endsWith(".ogg", ignoreCase = true) -> "audio/ogg"
        else -> "audio/*"
    }
}

private fun launchShareChooser(context: Context, intent: Intent): Boolean =
    runCatching {
        val chooser = Intent.createChooser(intent, context.getString(R.string.song_action_share_chooser))
        if (context !is Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

fun openSongInTagEditor(context: Context, song: Song): Boolean {
    val uri = song.mediaUri.toUri()
    val mime = resolveShareMimeType(context, song, uri)
    val lyricoIntent = buildLyricoEditTagIntent(context, song.title, uri)
    val lyricoActivity = lyricoIntent.resolveActivity(context.packageManager)
    if (lyricoActivity != null) {
        return runCatching {
            val host = context.findLyricoTagEditorHost()
            val launched = host?.launchLyricoTagEditor(lyricoIntent, song.id) ?: run {
                context.startActivity(lyricoIntent.withActivityLaunchFlags(context))
                true
            }
            check(launched)
            true
        }.getOrElse { error ->
            DiagnosticLog.event("TagEditor", "lyrico launch failed song=${song.id} resolved=$lyricoActivity", error)
            false
        }
    }

    val candidates = listOf(
        Intent(Intent.ACTION_EDIT).apply {
            setDataAndType(uri, mime)
            addFlags(tagEditorUriGrantFlags(context, uri))
            clipData = ClipData.newUri(context.contentResolver, song.title, uri)
        },
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(tagEditorUriGrantFlags(context, uri))
            clipData = ClipData.newUri(context.contentResolver, song.title, uri)
        },
    )
    for (intent in candidates) {
        val fallbackActivity = intent.resolveActivity(context.packageManager)
        if (fallbackActivity != null) {
            return runCatching {
                val chooser = Intent.createChooser(intent, context.getString(R.string.song_action_edit_tags_chooser))
                context.startActivity(chooser.withActivityLaunchFlags(context))
                true
            }.getOrElse { error ->
                DiagnosticLog.event(
                    "TagEditor",
                    "fallback launch failed action=${intent.action} song=${song.id} resolved=$fallbackActivity",
                    error,
                )
                false
            }
        }
    }
    DiagnosticLog.important("TagEditor", "no editor available song=${song.id} uri=$uri mime=$mime")
    return false
}

data class DeleteSongResult(
    val fileDeleted: Boolean,
    val libraryRemoved: Boolean,
    val playlistCleanupSucceeded: Boolean,
    val queueChanged: Boolean,
    val playlistCleanupQueued: Boolean = false,
) {
    @get:StringRes
    val messageRes: Int
        get() = when {
            !playlistCleanupSucceeded && playlistCleanupQueued && fileDeleted && libraryRemoved ->
                R.string.song_delete_file_and_lib_playlist_queued
            !playlistCleanupSucceeded && playlistCleanupQueued && fileDeleted ->
                R.string.song_delete_file_only_playlist_queued
            !playlistCleanupSucceeded && playlistCleanupQueued && libraryRemoved ->
                R.string.song_delete_lib_only_playlist_queued
            !playlistCleanupSucceeded && fileDeleted && libraryRemoved ->
                R.string.song_delete_file_and_lib_playlist_failed
            !playlistCleanupSucceeded && fileDeleted ->
                R.string.song_delete_file_only_playlist_failed
            !playlistCleanupSucceeded && libraryRemoved ->
                R.string.song_delete_lib_only_playlist_failed
            fileDeleted && libraryRemoved -> R.string.song_delete_file_and_lib
            fileDeleted -> R.string.song_delete_file_only
            libraryRemoved -> R.string.song_delete_lib_only
            else -> R.string.song_delete_failed
        }

    fun message(context: Context): String = context.getString(messageRes)
}

suspend fun deleteSongEverywhere(
    context: Context,
    song: Song,
    removeFromLibrary: suspend (Song, persistExclusion: Boolean) -> Boolean,
    removeFromAllPlaylists: suspend (String) -> Boolean,
    removeFromQueue: (songId: String) -> Boolean,
    deleteFile: (Context, Song) -> Boolean = ::deleteSongFile,
    enqueuePlaylistCleanupFollowup: (suspend (Song, fileDeleted: Boolean) -> Boolean)? = null,
    removeFromLibraryWithFollowup: (
        suspend (Song, persistExclusion: Boolean) -> com.mica.music.data.MusicLibrary.ManualLibraryRemovalResult
    )? = null,
    acknowledgePlaylistCleanupFollowup: (suspend (String) -> Boolean)? = null,
    target: com.mica.music.data.MusicLibrary.DeletionTarget? = null,
): DeleteSongResult {
    fun isCurrentTarget() = target?.isCurrent?.invoke() != false
    currentCoroutineContext().ensureActive()
    if (!isCurrentTarget()) return DeleteSongResult(false, false, false, false)
    // After unlinking, finish the durable cleanup even if the sheet leaves composition.
    return withContext(NonCancellable) {
        val fileDeleted = if (target == null) {
            withContext(Dispatchers.IO) { deleteFile(context, song) }
        } else {
            target.unlink { deleteFile(context, song) }
                ?: return@withContext DeleteSongResult(false, false, false, false)
        }
        if (!isCurrentTarget()) return@withContext DeleteSongResult(fileDeleted, false, false, false)
        val atomicRemoval = removeFromLibraryWithFollowup?.invoke(song, !fileDeleted)
        val libraryRemoved = atomicRemoval?.removed ?: removeFromLibrary(song, !fileDeleted)
        val committedFollowupEventId = atomicRemoval?.playlistCleanupEventId
        if (!isCurrentTarget()) {
            return@withContext DeleteSongResult(
                fileDeleted, libraryRemoved, playlistCleanupSucceeded = false, queueChanged = false,
                playlistCleanupQueued = committedFollowupEventId != null,
            )
        }
        val shouldRemoveReferences = fileDeleted || libraryRemoved
        val playlistCleanupSucceeded = if (shouldRemoveReferences) {
            removeFromAllPlaylists(song.id)
        } else {
            true
        }
        if (playlistCleanupSucceeded && committedFollowupEventId != null) {
            runCatching { acknowledgePlaylistCleanupFollowup?.invoke(committedFollowupEventId) }
        }
        val playlistCleanupQueued = if (shouldRemoveReferences && !playlistCleanupSucceeded) {
            committedFollowupEventId != null ||
                (isCurrentTarget() && runCatching { enqueuePlaylistCleanupFollowup?.invoke(song, fileDeleted) == true }
                    .getOrDefault(false))
        } else {
            false
        }
        val queueChanged = if (shouldRemoveReferences && isCurrentTarget()) removeFromQueue(song.id) else false
        DeleteSongResult(
            fileDeleted = fileDeleted,
            libraryRemoved = libraryRemoved,
            playlistCleanupSucceeded = playlistCleanupSucceeded,
            queueChanged = queueChanged,
            playlistCleanupQueued = playlistCleanupQueued,
        )
    }
}

internal fun buildLyricoEditTagIntent(
    context: Context,
    title: String,
    uri: Uri,
): Intent =
    Intent(LYRICO_EDIT_TAG_ACTION).apply {
        setPackage(LYRICO_PACKAGE_NAME)
        setDataAndType(uri, LYRICO_EDIT_TAG_MIME)
        addFlags(tagEditorUriGrantFlags(context, uri))
        clipData = ClipData.newUri(context.contentResolver, title, uri)
    }

private fun Intent.withActivityLaunchFlags(context: Context): Intent =
    apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

private fun Context.findLyricoTagEditorHost(): LyricoTagEditorHost? {
    var current: Context = this
    while (true) {
        if (current is LyricoTagEditorHost) return current
        val next = (current as? ContextWrapper)?.baseContext ?: return null
        if (next === current) return null
        current = next
    }
}

/** 尝试从设备删除音频文件；SAF 与 MediaStore 分别处理。 */
fun deleteSongFile(context: Context, song: Song): Boolean {
    val uri = song.mediaUri.toUri()
    return when (uri.scheme) {
        "content" -> {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)
            } else {
                runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            }
        }
        else -> false
    }
}

private fun isDocumentUri(context: Context, uri: Uri): Boolean =
    runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)

private fun tagEditorUriGrantFlags(context: Context, uri: Uri): Int =
    when {
        uri.scheme != "content" -> Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        uri.authority == "media" -> Intent.FLAG_GRANT_READ_URI_PERMISSION
        isDocumentUri(context, uri) -> Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        else -> Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
