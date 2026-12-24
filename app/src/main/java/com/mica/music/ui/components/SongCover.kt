package com.mica.music.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Scale
import com.mica.music.R
import com.mica.music.data.CoverDisplayMode
import com.mica.music.imaging.CoverDecodeTarget
import com.mica.music.imaging.MicaImageLoaders
import com.mica.music.imaging.StandardCoverRequestSpec
import com.mica.music.ui.theme.HifiPalette
import com.mica.music.ui.theme.LocalCoverDisplayMode
import kotlinx.coroutines.launch

private var lastReadyCoverHoldoverUri by mutableStateOf<String?>(null)

internal fun coverHoldoverUri(
    albumArtUri: String?,
    imageReady: Boolean,
    allowSameUri: Boolean = false,
): String? =
    lastReadyCoverHoldoverUri?.takeIf {
        !imageReady && (allowSameUri || it != albumArtUri)
    }

internal fun markCoverHoldoverReady(albumArtUri: String?) {
    if (!albumArtUri.isNullOrBlank()) {
        lastReadyCoverHoldoverUri = albumArtUri
    }
}

@Composable
fun SongCover(
    albumArtUri: String?,
    fallbackColor: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale? = null,
    allowIntrinsicBounds: Boolean = false,
    maxHeight: Dp? = null,
    maxWidth: Dp? = null,
    onAspectRatioChanged: ((Float) -> Unit)? = null,
    letterboxAlpha: Float = 1f,
    crossfadeMillis: Int = 200,
    drawBackdropWhileLoading: Boolean = true,
    onImageReady: () -> Unit = {},
    onImageFailed: () -> Unit = {},
    publishHoldoverOnSuccess: Boolean = false,
    holdoverUntilImageReady: Boolean = false,
    holdoverAlbumArtUri: String? = null,
    stableMemoryCacheKey: String? = null,
    decodeTarget: CoverDecodeTarget? = null,
    allowPreviousImageUnderlay: Boolean = false,
    standardRequestSpec: StandardCoverRequestSpec? = null,
    @DrawableRes noCoverPlaceholderResId: Int = R.drawable.no_cover_placeholder,
) {
    val context = LocalContext.current
    val recoveryScope = rememberCoroutineScope()
    val currentAlbumArtUri by rememberUpdatedState(albumArtUri)
    var repairRetryGeneration by remember(albumArtUri) { mutableIntStateOf(0) }
    var loadFailed by remember(albumArtUri, repairRetryGeneration) { mutableStateOf(false) }
    val displayMode = LocalCoverDisplayMode.current
    val resolvedScale = contentScale ?: when (displayMode) {
        CoverDisplayMode.CROP_FILL -> ContentScale.Crop
        CoverDisplayMode.FIT_ORIGINAL -> ContentScale.Fit
    }
    val memoryCacheKey = stableMemoryCacheKey
        ?: standardRequestSpec?.let { spec -> albumArtUri?.let(spec::memoryCacheKey) }
        ?: decodeTarget?.let { target -> albumArtUri?.let(target::memoryCacheKey) }
        ?: albumArtUri
    val retryCacheSuffix = if (repairRetryGeneration == 0) "" else ":repair:$repairRetryGeneration"
    val requestMemoryCacheKey = memoryCacheKey?.plus(retryCacheSuffix)

    var aspectRatio by remember(albumArtUri) { mutableFloatStateOf(1f) }

    val layoutModifier = when (displayMode) {
        CoverDisplayMode.CROP_FILL -> modifier
        CoverDisplayMode.FIT_ORIGINAL -> {
            if (allowIntrinsicBounds) {
                val maxH = maxHeight
                val maxW = maxWidth
                if (maxH != null && maxW != null) {
                    modifier.intrinsicCoverBox(aspectRatio, maxW, maxH)
                } else {
                    modifier
                }
            } else {
                modifier
            }
        }
    }

    val backdropColor = when (displayMode) {
        CoverDisplayMode.CROP_FILL -> fallbackColor
        CoverDisplayMode.FIT_ORIGINAL ->
            HifiPalette.CoverFitLetterbox.copy(alpha = letterboxAlpha.coerceIn(0f, 1f))
    }

    // 已真正绘上屏的 URI；切换时保留旧图作底，直到新图 onSuccess。
    var lastPaintedUri by remember { mutableStateOf<String?>(null) }
    val isPainted = albumArtUri.isNullOrBlank() || lastPaintedUri == albumArtUri

    LaunchedEffect(albumArtUri) {
        if (albumArtUri.isNullOrBlank()) {
            lastPaintedUri = null
            loadFailed = false
            onImageReady()
        }
    }

    val underlayUri = if (!allowPreviousImageUnderlay) {
        null
    } else {
        when {
            albumArtUri.isNullOrBlank() -> null
            holdoverAlbumArtUri != null && holdoverAlbumArtUri != albumArtUri -> holdoverAlbumArtUri
            lastPaintedUri != null && lastPaintedUri != albumArtUri -> lastPaintedUri
            holdoverUntilImageReady && !isPainted -> coverHoldoverUri(
                albumArtUri = albumArtUri,
                imageReady = false,
                allowSameUri = true,
            )
            else -> null
        }
    }

    val effectiveBackdropColor = when {
        underlayUri != null -> Color.Transparent
        drawBackdropWhileLoading || isPainted -> backdropColor
        else -> Color.Transparent
    }
    val coverImageLoader = remember { MicaImageLoaders.cover }

    Box(modifier = layoutModifier.background(effectiveBackdropColor)) {
        if (albumArtUri.isNullOrBlank() || loadFailed) {
            Image(
                painter = painterResource(noCoverPlaceholderResId),
                contentDescription = contentDescription,
                contentScale = resolvedScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!underlayUri.isNullOrBlank()) {
            val underlayMemoryCacheKey = standardRequestSpec?.memoryCacheKey(underlayUri)
                ?: decodeTarget?.memoryCacheKey(underlayUri)
                ?: underlayUri
            val underlayRequest = remember(
                context,
                underlayUri,
                standardRequestSpec,
                decodeTarget,
                underlayMemoryCacheKey,
            ) {
                standardRequestSpec?.let { spec ->
                    MicaImageLoaders.standardCoverRequest(context, underlayUri, spec)
                } ?: ImageRequest.Builder(context)
                    .data(underlayUri)
                    .crossfade(0)
                    .apply {
                        decodeTarget?.let { target ->
                            size(target.widthPx, target.heightPx)
                            scale(Scale.FILL)
                        }
                        diskCachePolicy(MicaImageLoaders.managedArtworkDiskCachePolicy(context, underlayUri))
                        memoryCacheKey(underlayMemoryCacheKey)
                        placeholderMemoryCacheKey(underlayMemoryCacheKey)
                    }
                    .build()
            }
            AsyncImage(
                model = underlayRequest,
                imageLoader = coverImageLoader,
                contentDescription = null,
                contentScale = resolvedScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!albumArtUri.isNullOrBlank()) {
            val mainRequest = remember(
                context,
                albumArtUri,
                standardRequestSpec,
                decodeTarget,
                crossfadeMillis,
                retryCacheSuffix,
                requestMemoryCacheKey,
            ) {
                standardRequestSpec?.let { spec ->
                    MicaImageLoaders.standardCoverRequest(
                        context = context,
                        albumArtUri = albumArtUri,
                        requestSpec = spec,
                        crossfadeMillis = crossfadeMillis,
                        memoryCacheKeySuffix = retryCacheSuffix,
                    )
                } ?: ImageRequest.Builder(context)
                    .data(albumArtUri)
                    .crossfade(crossfadeMillis)
                    .apply {
                        decodeTarget?.let { target ->
                            size(target.widthPx, target.heightPx)
                            scale(Scale.FILL)
                        }
                        diskCachePolicy(MicaImageLoaders.managedArtworkDiskCachePolicy(context, albumArtUri))
                        if (!requestMemoryCacheKey.isNullOrBlank()) {
                            memoryCacheKey(requestMemoryCacheKey)
                            placeholderMemoryCacheKey(requestMemoryCacheKey)
                        }
                    }
                    .build()
            }
            AsyncImage(
                model = mainRequest,
                imageLoader = coverImageLoader,
                contentDescription = contentDescription,
                contentScale = resolvedScale,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { state ->
                    loadFailed = false
                    lastPaintedUri = albumArtUri
                    if (publishHoldoverOnSuccess) {
                        markCoverHoldoverReady(albumArtUri)
                    }
                    val size = state.painter.intrinsicSize
                    val ratio = coerceCoverAspectRatio(size.width, size.height)
                    cacheCoverAspectRatio(albumArtUri, ratio)
                    if (!allowIntrinsicBounds && onAspectRatioChanged == null) {
                        onImageReady()
                        return@AsyncImage
                    }
                    if (allowIntrinsicBounds && ratio != aspectRatio) {
                        aspectRatio = ratio
                    }
                    onAspectRatioChanged?.invoke(ratio)
                    onImageReady()
                },
                onError = {
                    lastPaintedUri = albumArtUri
                    onImageFailed()
                    val failedUri = albumArtUri
                    if (repairRetryGeneration == 0) {
                        recoveryScope.launch {
                            val recovered = MicaImageLoaders.recoverAfterLoadFailure(context, failedUri)
                            if (currentAlbumArtUri != failedUri) return@launch
                            if (recovered) {
                                repairRetryGeneration++
                            } else {
                                loadFailed = true
                            }
                        }
                    } else {
                        loadFailed = true
                    }
                },
            )
        }
    }
}
