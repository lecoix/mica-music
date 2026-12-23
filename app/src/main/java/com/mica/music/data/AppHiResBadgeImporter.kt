package com.mica.music.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.mica.music.R
import java.io.File
import java.io.FileOutputStream

object AppHiResBadgeImporter {
    private const val BADGE_DIR = "hi_res_badge"
    /** 24dp 标志在 xxhdpi 下约 72px；解码上限留足余量。 */
    private const val MAX_DECODE_SIDE_PX = 256

    data class ImportResult(
        val path: String?,
        val message: String,
    )

    fun importBadge(context: Context, uri: Uri): ImportResult {
        val appContext = context.applicationContext
        val dir = File(appContext.filesDir, BADGE_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            return ImportResult(null, appContext.getString(R.string.import_badge_dir_failed))
        }

        val fileStamp = System.currentTimeMillis()
        val tempFile = File(dir, "badge.$fileStamp.importing.png")
        val finalFile = File(dir, "badge.$fileStamp.png")

        return try {
            val bitmap = decodeScaledBitmap(appContext, uri)
                ?: return ImportResult(null, appContext.getString(R.string.import_image_read_failed))
            val saved = FileOutputStream(tempFile).use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            bitmap.recycle()
            if (!saved) {
                tempFile.delete()
                return ImportResult(null, appContext.getString(R.string.import_badge_save_failed))
            }

            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            dir.listFiles()?.forEach { file ->
                if (file != finalFile) file.delete()
            }

            ImportResult(finalFile.absolutePath, appContext.getString(R.string.import_badge_success))
        } catch (_: Exception) {
            tempFile.delete()
            ImportResult(null, appContext.getString(R.string.import_badge_load_failed))
        }
    }

    fun clearBadge(context: Context) {
        File(context.applicationContext.filesDir, BADGE_DIR)
            .listFiles()
            ?.forEach { it.delete() }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
        }
        return context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        }
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        var currentWidth = width
        var currentHeight = height
        while (currentWidth > MAX_DECODE_SIDE_PX || currentHeight > MAX_DECODE_SIDE_PX) {
            sample *= 2
            currentWidth /= 2
            currentHeight /= 2
        }
        return sample
    }
}
