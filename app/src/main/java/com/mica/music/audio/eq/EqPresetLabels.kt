package com.mica.music.audio.eq

import android.content.Context
import androidx.annotation.StringRes
import com.mica.music.R

/** Android 系统均衡器预设的界面显示名（标准 10 段索引 + 常见英文别名）。 */
object EqPresetLabels {

    private val byIndex = mapOf(
        0 to R.string.eq_preset_normal,
        1 to R.string.eq_preset_classical,
        2 to R.string.eq_preset_dance,
        3 to R.string.eq_preset_flat,
        4 to R.string.eq_preset_folk,
        5 to R.string.eq_preset_heavy_metal,
        6 to R.string.eq_preset_hip_hop,
        7 to R.string.eq_preset_jazz,
        8 to R.string.eq_preset_pop,
        9 to R.string.eq_preset_rock,
    )

    private val byName = mapOf(
        "normal" to R.string.eq_preset_normal,
        "classical" to R.string.eq_preset_classical,
        "dance" to R.string.eq_preset_dance,
        "flat" to R.string.eq_preset_flat,
        "folk" to R.string.eq_preset_folk,
        "heavy metal" to R.string.eq_preset_heavy_metal,
        "hip hop" to R.string.eq_preset_hip_hop,
        "hiphop" to R.string.eq_preset_hip_hop,
        "jazz" to R.string.eq_preset_jazz,
        "pop" to R.string.eq_preset_pop,
        "rock" to R.string.eq_preset_rock,
    )

    @StringRes
    fun labelRes(index: Int, systemName: String): Int? =
        byIndex[index] ?: byName[systemName.trim().lowercase()]

    fun displayName(context: Context, index: Int, systemName: String): String =
        labelRes(index, systemName)?.let(context::getString) ?: systemName
}
