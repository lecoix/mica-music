package com.mica.music.data

/**
 * 全局一体化界面主题：允许现行「经典云母」与新「瑞士一镜（Spatial Continuity）」双外壳共存。
 */
enum class AppShellTheme(
    val storageValue: String,
    val settingsLabel: String,
) {
    CLASSIC("classic", "经典云母"),
    SPATIAL("spatial", "瑞士一镜"),
    ;

    companion object {
        fun fromStorage(value: String?): AppShellTheme =
            entries.firstOrNull { it.storageValue == value } ?: CLASSIC
    }
}

/** 瑞士一镜模式下磁吸播放行的吸附策略。 */
enum class SpatialDockPolicy(
    val storageValue: String,
    val settingsLabel: String,
) {
    BOTH("both", "双向磁吸"),
    BOTTOM_ONLY("bottom", "单向底吸"),
    ;

    companion object {
        fun fromStorage(value: String?): SpatialDockPolicy =
            entries.firstOrNull { it.storageValue == value } ?: BOTH
    }
}

/** 瑞士一镜模式下的全局墨色来源。 */
enum class SpatialAccentSource(
    val storageValue: String,
    val settingsLabel: String,
) {
    COVER_INK("cover_ink", "封面取墨"),
    MICA_PURPLE("mica_purple", "云母紫"),
    TEAL("teal", "青釉"),
    FOLLOW_APP("follow_app", "跟随强调色"),
    ;

    companion object {
        fun fromStorage(value: String?): SpatialAccentSource =
            entries.firstOrNull { it.storageValue == value } ?: COVER_INK
    }
}

/** 瑞士一镜模式下的画布底色模式。 */
enum class SpatialCanvasMode(
    val storageValue: String,
    val settingsLabel: String,
) {
    TINTED("tinted", "微染画布"),
    DARKROOM_BLACK("darkroom_black", "暗房纯黑"),
    ;

    companion object {
        fun fromStorage(value: String?): SpatialCanvasMode =
            entries.firstOrNull { it.storageValue == value } ?: TINTED
    }
}

/** 瑞士一镜模式下的播放页封面框样式。 */
enum class SpatialCoverFrameStyle(
    val storageValue: String,
    val settingsLabel: String,
) {
    SHARP_0DP("sharp_0dp", "0dp 锐利"),
    INSET_BORDER("inset_border", "内嵌细框"),
    ;

    companion object {
        fun fromStorage(value: String?): SpatialCoverFrameStyle =
            entries.firstOrNull { it.storageValue == value } ?: SHARP_0DP
    }
}
