package com.mica.music.util

internal fun isWallpaperBarAnchorValid(
    sliceTopPx: Float,
    sliceHeightPx: Float,
    viewportTopPx: Float,
    viewportHeightPx: Float,
): Boolean {
    if (sliceTopPx.isNaN() || sliceHeightPx <= 0f || viewportHeightPx <= 0f) return false
    val sliceBottomPx = sliceTopPx + sliceHeightPx
    val viewportBottomPx = viewportTopPx + viewportHeightPx
    val barCenterPx = (sliceTopPx + sliceBottomPx) / 2f
    return barCenterPx >= viewportTopPx + viewportHeightPx * 0.6f &&
        sliceBottomPx <= viewportBottomPx + 1f
}

/** Uses the last valid bar anchor while a wrap-content overlay is between layout frames. */
internal fun effectiveWallpaperBarSliceAnchor(
    liveTopPx: Float,
    liveHeightPx: Float,
    cachedTopPx: Float,
    cachedHeightPx: Float,
    viewportTopPx: Float,
    viewportHeightPx: Float,
): Pair<Float, Float> {
    if (isWallpaperBarAnchorValid(
            sliceTopPx = liveTopPx,
            sliceHeightPx = liveHeightPx,
            viewportTopPx = viewportTopPx,
            viewportHeightPx = viewportHeightPx,
        )
    ) {
        return liveTopPx to liveHeightPx
    }
    if (isWallpaperBarAnchorValid(
            sliceTopPx = cachedTopPx,
            sliceHeightPx = cachedHeightPx,
            viewportTopPx = viewportTopPx,
            viewportHeightPx = viewportHeightPx,
        )
    ) {
        return cachedTopPx to cachedHeightPx
    }
    return liveTopPx to liveHeightPx
}
