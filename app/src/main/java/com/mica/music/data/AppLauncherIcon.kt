package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** 桌面图标配色；每项对应 AndroidManifest 中一个 activity-alias。 */
enum class AppLauncherIcon(
    val aliasClassName: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    DAWN("com.mica.music.MainActivity", R.string.launcher_icon_dawn),
    CREAM("com.mica.music.LauncherIconCream", R.string.launcher_icon_cream),
    PURPLE("com.mica.music.LauncherIconPurple", R.string.launcher_icon_purple),
    MIDNIGHT("com.mica.music.LauncherIconMidnight", R.string.launcher_icon_midnight),
    GOLD("com.mica.music.LauncherIconGold", R.string.launcher_icon_gold),
    TEAL("com.mica.music.LauncherIconTeal", R.string.launcher_icon_teal),
    CORAL("com.mica.music.LauncherIconCoral", R.string.launcher_icon_coral),
    ;

    companion object {
        /** 与 manifest 中唯一 `android:enabled="true"` 的 alias 保持一致。 */
        val DEFAULT = DAWN
    }
}
