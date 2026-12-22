package com.mica.music.data

import android.content.Context
import androidx.annotation.StringRes
import com.mica.music.R

enum class AppFontSource(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    SYSTEM("system", R.string.font_source_system),
    IMPORTED("imported", R.string.font_source_imported),
    ;

    companion object {
        fun fromStorage(value: String?): AppFontSource =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

data class AppFontSelection(
    val source: AppFontSource = AppFontSource.SYSTEM,
    val displayName: String = "",
    val filePath: String = "",
) {
    fun settingsLabel(context: Context): String = when (source) {
        AppFontSource.SYSTEM -> context.getString(AppFontSource.SYSTEM.settingsLabelRes)
        AppFontSource.IMPORTED -> displayName.ifBlank {
            context.getString(AppFontSource.IMPORTED.settingsLabelRes)
        }
    }

    companion object {
        val SystemDefault = AppFontSelection()
    }
}
