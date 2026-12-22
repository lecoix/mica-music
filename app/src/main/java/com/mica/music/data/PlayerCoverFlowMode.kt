package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R

/** Now Playing cover-area visual and interaction modes. */
enum class PlayerCoverFlowMode(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
    val usesCoverFlowStage: Boolean = false,
    val usesParticleCover: Boolean = false,
    val usesPhotoStack: Boolean = false,
    val forcesSquareCrop: Boolean = false,
    val supportsImmersiveLower: Boolean = true,
    val usesHorizontalLyricsPage: Boolean = false,
) {
    STANDARD("standard", R.string.player_cover_mode_standard),

    CUSTOM_STANDARD(
        storageValue = "custom_standard",
        settingsLabelRes = R.string.player_cover_mode_custom_standard,
        supportsImmersiveLower = false,
        usesHorizontalLyricsPage = true,
    ),

    PARTICLE_COVER(
        storageValue = "particle_cover",
        settingsLabelRes = R.string.player_cover_mode_particle,
        usesParticleCover = true,
        forcesSquareCrop = true,
        supportsImmersiveLower = false,
    ),

    PAUSE_FOLD(
        storageValue = "pause_fold",
        settingsLabelRes = R.string.player_cover_mode_pause_fold,
        usesCoverFlowStage = true,
        forcesSquareCrop = true,
    ),

    RETRO_3D(
        storageValue = "retro_3d",
        settingsLabelRes = R.string.player_cover_mode_retro_3d,
        usesCoverFlowStage = true,
        forcesSquareCrop = true,
    ),

    PHOTO_STACK(
        storageValue = "photo_stack",
        settingsLabelRes = R.string.player_cover_mode_photo_stack,
        usesPhotoStack = true,
        forcesSquareCrop = true,
    ),
    ;

    companion object {
        fun fromStorage(value: String?): PlayerCoverFlowMode =
            entries.find { it.storageValue == value } ?: STANDARD
    }
}
