package com.mica.music.data.remote

import com.mica.music.data.PlayStats

internal fun mergePlayStats(first: PlayStats?, second: PlayStats?): PlayStats {
    val a = first ?: EmptyPlayStats
    val b = second ?: EmptyPlayStats
    return PlayStats(
        count = maxOf(a.count, b.count),
        lastPlayedAtMs = maxOf(a.lastPlayedAtMs, b.lastPlayedAtMs),
        totalListenSeconds = maxOf(a.totalListenSeconds, b.totalListenSeconds),
    )
}

private val EmptyPlayStats = PlayStats(count = 0, lastPlayedAtMs = 0L, totalListenSeconds = 0L)
