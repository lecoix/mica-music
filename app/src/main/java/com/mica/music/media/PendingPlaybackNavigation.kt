package com.mica.music.media

import androidx.media3.common.MediaItem

/**
 * App 进程内、跨 MediaController binder 的短暂导航意图。
 *
 * 生产代码统一经 [InProcessPlaybackBridge.pendingNavigation] 注入；本单例仅作为无 Context 测试的默认通道转发。
 */
internal object PendingPlaybackNavigation {
    data class NavigationOverride(
        val queue: PlaybackQueueSnapshot,
        val targetSongId: String?,
    )

    fun prepare(targetSongId: String, items: List<MediaItem>) {
        InProcessPlaybackBridge.processDefault.pendingNavigation.prepare(targetSongId, items)
    }

    fun clear() {
        InProcessPlaybackBridge.processDefault.pendingNavigation.clear()
    }

    fun consumeNavigationOverride(): NavigationOverride? =
        InProcessPlaybackBridge.processDefault.pendingNavigation.consumeNavigationOverride()
}

internal data class PendingNavigationPayload(
    val targetSongId: String,
    val items: List<MediaItem>,
) {
    fun toNavigationOverride(): PendingPlaybackNavigation.NavigationOverride? {
        if (items.isEmpty()) return null
        val index = items.indexOfFirst { it.mediaId == targetSongId }
            .takeIf { it >= 0 }
            ?: 0
        return PendingPlaybackNavigation.NavigationOverride(
            queue = PlaybackQueueSnapshot(items, index, revision = Long.MAX_VALUE),
            targetSongId = targetSongId,
        )
    }
}
