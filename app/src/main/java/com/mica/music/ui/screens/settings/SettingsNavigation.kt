package com.mica.music.ui.screens.settings

import androidx.annotation.StringRes
import com.mica.music.R

internal enum class SettingsDetailPage(@StringRes val titleRes: Int) {
    WALLPAPER(R.string.settings_detail_wallpaper),
    MINI_PLAYER(R.string.settings_detail_mini_player),
    PLAYER_INFO(R.string.settings_detail_player_info),
    USB(R.string.settings_detail_usb),
    REMOTE(R.string.settings_detail_remote),
    EXTERNAL_LYRICS(R.string.settings_detail_external_lyrics),
}

/** Stable search IDs also determine the destination; no preference is changed by navigation. */
internal fun SettingsIndexEntry.detailPage(): SettingsDetailPage? = when {
    id.startsWith("appearance.wallpaper") || id == "appearance.restore-wallpaper" -> SettingsDetailPage.WALLPAPER
    target.sectionId == SettingsIndexSections.MINI_PLAYER -> SettingsDetailPage.MINI_PLAYER
    target.sectionId == SettingsIndexSections.PLAYBACK_INFO -> SettingsDetailPage.PLAYER_INFO
    id == "audio.usb-exclusive" -> SettingsDetailPage.USB
    id == "library.remote" -> SettingsDetailPage.REMOTE
    id == "lyrics.external" -> SettingsDetailPage.EXTERNAL_LYRICS
    else -> null
}

/** Whether system back on a settings subpage should be consumed by Settings rather than outer navigation. */
internal fun canSettingsSubpageBack(
    selectedCategory: SettingsCategory?,
    playerOverlayOpen: Boolean,
): Boolean = selectedCategory != null && !playerOverlayOpen

/** Pops from a settings subpage back to the root category list (`null`). */
internal fun consumeSettingsBack(selectedCategory: SettingsCategory?): SettingsCategory? = null

internal enum class SettingsTopBarBackAction {
    ExitSettings,
    PopCategory,
}

/** Top-bar back action: exits settings on the root list, or pops back to the category list from a subpage. */
internal fun resolveSettingsTopBarBackAction(
    selectedCategory: SettingsCategory?,
): SettingsTopBarBackAction = if (selectedCategory == null) {
    SettingsTopBarBackAction.ExitSettings
} else {
    SettingsTopBarBackAction.PopCategory
}

@StringRes
internal fun settingsScreenTitleRes(
    selectedCategory: SettingsCategory?,
    usbHybridSubpageOpen: Boolean = false,
    remoteMusicSubpageOpen: Boolean = false,
    externalLyricsSubpageOpen: Boolean = false,
): Int = when {
    usbHybridSubpageOpen -> R.string.settings_detail_usb
    remoteMusicSubpageOpen -> R.string.settings_detail_remote
    externalLyricsSubpageOpen -> R.string.settings_detail_external_lyrics
    else -> selectedCategory?.titleRes ?: R.string.drawer_item_settings
}

internal fun SettingsIndexEntry.navigateFromSettingsRoot(
    onSelectCategory: (SettingsCategory) -> Unit,
    onOpenUsageTutorial: () -> Unit,
    onOpenEqualizer: () -> Unit,
) {
    when {
        id == "help.tutorial" -> onOpenUsageTutorial()
        target.surface == SettingsIndexSurface.EQUALIZER -> onOpenEqualizer()
        else -> target.category?.let(onSelectCategory)
    }
}
