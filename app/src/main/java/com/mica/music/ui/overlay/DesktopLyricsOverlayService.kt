package com.mica.music.ui.overlay

import android.app.Service
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.IntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.mica.music.MicaApp
import com.mica.music.data.AppUiSettings
import com.mica.music.data.CustomMicaBackground
import com.mica.music.data.ExternalLyricsColorMode
import com.mica.music.data.ExternalLyricsMode
import com.mica.music.data.ExternalLyricsStyle
import com.mica.music.data.ExternalLyricsVisibilityMode
import com.mica.music.data.LyricTextRole
import com.mica.music.data.LyricsPageAlignment
import com.mica.music.data.LyricsSync
import com.mica.music.data.lyricCueProgress
import com.mica.music.data.preferences.LyricsPreferences
import com.mica.music.externallyrics.ExternalLyricsOverlayControl
import com.mica.music.media.DesktopLyricsOverlayStateStore
import com.mica.music.media.ExternalLyricsLine
import com.mica.music.media.ExternalLyricsSurfaceState
import com.mica.music.media.ExternalLyricsText
import com.mica.music.media.forExternalDisplay
import com.mica.music.ui.components.marqueeHorizontalEdgeFade
import com.mica.music.ui.motion.rememberMicaMotionEnabled
import com.mica.music.ui.screens.classicInterludeVisuals
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.util.DiagnosticLog
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class DesktopLyricsOverlayService : Service() {
    companion object {
        const val ACTION_APPLY_SETTINGS = "com.mica.music.action.APPLY_DESKTOP_LYRICS_SETTINGS"
        private const val CONTROL_PANEL_TIMEOUT_MS = 4_000L
    }

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: ComposeView
    private lateinit var overlayRoot: LinearLayout
    private lateinit var controlPanelView: LinearLayout
    private lateinit var statusBarView: ComposeView
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var statusBarLayoutParams: WindowManager.LayoutParams
    private lateinit var lifecycleOwner: DesktopLyricsOverlayLifecycleOwner
    private lateinit var stateStore: DesktopLyricsOverlayStateStore
    private lateinit var overlayControl: ExternalLyricsOverlayControl
    private var startupFailed = false
    private var touchDownRawX = 0f
    private var touchDownRawY = 0f
    private var touchDownX = 0
    private var touchDownY = 0
    private var touchMoved = false
    private var desktopLocked = false
    private var controlsVisible = false
    private val hideControlsRunnable = Runnable { hideControlPanel() }

    override fun onCreate() {
        super.onCreate()
        val micaApp = application as MicaApp
        overlayControl = micaApp.externalLyricsOverlayControl
        if (!overlayControl.canDrawOverlays()) {
            stopSelf()
            return
        }

        try {
            stateStore = micaApp.desktopLyricsOverlayStateStore
            val uiSettings = AppUiSettings(this)
            windowManager = getSystemService(WindowManager::class.java)
            desktopLocked = LyricsPreferences.desktopLyricsLocked(this)
            val metrics = resources.displayMetrics
            val density = metrics.density
            val defaultY = (metrics.heightPixels * 0.78f).toInt()
            layoutParams = WindowManager.LayoutParams(
                desktopLyricsWindowWidthPx(metrics),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    if (desktopLocked || LyricsPreferences.externalLyricsMode(this) != ExternalLyricsMode.DESKTOP) {
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    } else {
                        0
                    },
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = LyricsPreferences.desktopLyricsX(this@DesktopLyricsOverlayService)
                y = LyricsPreferences.desktopLyricsY(this@DesktopLyricsOverlayService)
                    .takeIf { it >= 0 } ?: defaultY
            }
            statusBarLayoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                statusBarLyricsWindowFlags(),
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = statusBarLyricsX(density)
                y = statusBarLyricsY(density)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }

            lifecycleOwner = DesktopLyricsOverlayLifecycleOwner().also { it.start() }
            overlayView = createComposeView(
                uiSettings = uiSettings,
                stateStore = stateStore,
                surface = ExternalLyricsSurface.DESKTOP,
                screenWidthDp = (metrics.widthPixels / density).dp,
            ).apply { setOnTouchListener(::handleTouch) }
            controlPanelView = createDesktopControlPanel()
            overlayRoot = LinearLayout(this).apply {
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(overlayView)
                addView(
                    controlPanelView,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(4) },
                )
            }
            statusBarView = createComposeView(
                uiSettings = uiSettings,
                stateStore = stateStore,
                surface = ExternalLyricsSurface.STATUS_BAR,
                screenWidthDp = (metrics.widthPixels / density).dp,
            )
            windowManager.addView(overlayRoot, layoutParams)
            windowManager.addView(statusBarView, statusBarLayoutParams)

        } catch (error: Throwable) {
            startupFailed = true
            DiagnosticLog.event("DesktopLyrics", "overlay startup failed", error)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val enabled = LyricsPreferences.externalLyricsMode(this) != ExternalLyricsMode.OFF
        if (!startupFailed &&
            overlayControl.canDrawOverlays() &&
            enabled
        ) {
            updateDesktopWindowWidth()
            applyDesktopTouchMode(LyricsPreferences.desktopLyricsLocked(this))
            if (::statusBarLayoutParams.isInitialized && ::statusBarView.isInitialized) {
                val density = resources.displayMetrics.density
                statusBarLayoutParams.x = statusBarLyricsX(density)
                statusBarLayoutParams.y = statusBarLyricsY(density)
                runCatching { windowManager.updateViewLayout(statusBarView, statusBarLayoutParams) }
            }
            return START_STICKY
        }
        stopSelfResult(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (::overlayRoot.isInitialized && overlayRoot.isAttachedToWindow) {
            windowManager.removeViewImmediate(overlayRoot)
        }
        if (::statusBarView.isInitialized && statusBarView.isAttachedToWindow) {
            windowManager.removeViewImmediate(statusBarView)
        }
        if (::lifecycleOwner.isInitialized) lifecycleOwner.destroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createComposeView(
        uiSettings: AppUiSettings,
        stateStore: DesktopLyricsOverlayStateStore,
        surface: ExternalLyricsSurface,
        screenWidthDp: androidx.compose.ui.unit.Dp,
    ): ComposeView = ComposeView(this).apply {
        setViewTreeLifecycleOwner(lifecycleOwner)
        setViewTreeSavedStateRegistryOwner(lifecycleOwner)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        setContent {
            DesktopLyricsOverlayContent(
                stateStore = stateStore,
                uiSettings = uiSettings,
                surface = surface,
                screenWidthDp = screenWidthDp,
            )
        }
    }

    private fun statusBarLyricsX(density: Float): Int {
        return (LyricsPreferences.statusBarLyricsHorizontalOffsetDp(this) * density).toInt()
    }

    private fun statusBarLyricsY(density: Float): Int {
        return (LyricsPreferences.statusBarLyricsTopOffsetDp(this) * density).toInt()
    }

    private fun desktopLyricsWindowWidthPx(metrics: android.util.DisplayMetrics): Int =
        if (LyricsPreferences.externalLyricsMode(this) != ExternalLyricsMode.DESKTOP) {
            dp(1)
        } else {
            (metrics.widthPixels * LyricsPreferences.desktopLyricsWidthPercent(this) / 100f)
                .roundToInt()
                .coerceAtLeast(dp(1))
        }

    private fun updateDesktopWindowWidth() {
        if (!::layoutParams.isInitialized || !::overlayRoot.isInitialized) return
        val width = desktopLyricsWindowWidthPx(resources.displayMetrics)
        if (layoutParams.width == width) return
        layoutParams.width = width
        if (overlayRoot.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(overlayRoot, layoutParams) }
        }
    }

    private fun createDesktopControlPanel(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        setPadding(dp(4), dp(2), dp(4), dp(2))

        addView(
            ImageButton(this@DesktopLyricsOverlayService).apply {
                setImageResource(com.mica.music.R.drawable.ic_desktop_lock)
                setColorFilter(AndroidColor.WHITE)
                setBackgroundColor(AndroidColor.TRANSPARENT)
                contentDescription = getString(com.mica.music.R.string.external_lyrics_action_lock)
                setOnClickListener { setDesktopLocked(true) }
            },
            LinearLayout.LayoutParams(dp(40), dp(40)),
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun showControlPanel() {
        if (desktopLocked || !::controlPanelView.isInitialized || controlsVisible) return
        controlsVisible = true
        controlPanelView.visibility = View.VISIBLE
        controlPanelView.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(AndroidColor.argb(170, 18, 18, 18))
            setStroke(dp(1), AndroidColor.argb(80, 255, 255, 255))
        }
        controlPanelView.setPadding(dp(10), dp(6), dp(10), dp(6))
        overlayRoot.removeCallbacks(hideControlsRunnable)
        overlayRoot.postDelayed(hideControlsRunnable, CONTROL_PANEL_TIMEOUT_MS)
    }

    private fun hideControlPanel() {
        if (!::controlPanelView.isInitialized || !::overlayRoot.isInitialized) return
        controlsVisible = false
        overlayRoot.removeCallbacks(hideControlsRunnable)
        controlPanelView.visibility = View.GONE
        controlPanelView.background = null
        controlPanelView.setPadding(dp(4), dp(2), dp(4), dp(2))
    }

    private fun setDesktopLocked(locked: Boolean) {
        LyricsPreferences.setDesktopLyricsLocked(this, locked)
        applyDesktopTouchMode(locked)
    }

    private fun handleTouch(view: android.view.View, event: MotionEvent): Boolean {
        if (desktopLocked) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownRawX = event.rawX
                touchDownRawY = event.rawY
                touchDownX = layoutParams.x
                touchDownY = layoutParams.y
                touchMoved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val deltaX = event.rawX - touchDownRawX
                val deltaY = event.rawY - touchDownRawY
                if (!touchMoved &&
                    (abs(deltaX) >= dp(4) || abs(deltaY) >= dp(4))
                ) {
                    touchMoved = true
                }
                if (!touchMoved) return true
                val metrics = resources.displayMetrics
                layoutParams.x = (touchDownX + deltaX)
                    .toInt()
                    .coerceIn(-metrics.widthPixels / 2, metrics.widthPixels / 2)
                layoutParams.y = (touchDownY + deltaY)
                    .toInt()
                    .coerceIn(0, metrics.heightPixels)
                windowManager.updateViewLayout(overlayRoot, layoutParams)
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (touchMoved) {
                    LyricsPreferences.setDesktopLyricsX(this, layoutParams.x)
                    LyricsPreferences.setDesktopLyricsY(this, layoutParams.y)
                } else if (controlsVisible) {
                    hideControlPanel()
                } else {
                    showControlPanel()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (touchMoved) {
                    LyricsPreferences.setDesktopLyricsX(this, layoutParams.x)
                    LyricsPreferences.setDesktopLyricsY(this, layoutParams.y)
                }
                return true
            }
        }
        return false
    }

    private fun applyDesktopTouchMode(locked: Boolean) {
        desktopLocked = locked
        val touchDisabled = locked || LyricsPreferences.externalLyricsMode(this) != ExternalLyricsMode.DESKTOP
        if (touchDisabled) hideControlPanel()
        if (!::layoutParams.isInitialized || !::overlayRoot.isInitialized) return
        val oldFlags = layoutParams.flags
        layoutParams.flags = if (touchDisabled) {
            oldFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            oldFlags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        if (layoutParams.flags != oldFlags && overlayRoot.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(overlayRoot, layoutParams) }
        }
    }

}

internal enum class ExternalLyricsSurface {
    DESKTOP,
    STATUS_BAR,
}

private data class ExternalLyricsOverlayRenderState(
    val surfaceState: ExternalLyricsSurfaceState = ExternalLyricsSurfaceState(),
    val style: ExternalLyricsStyle = ExternalLyricsStyle(),
    val appInForeground: Boolean = false,
)

internal fun statusBarLyricsWindowFlags(): Int =
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

/** Lifecycle bridge required by ComposeView when it is attached to a Service-owned window. */
internal class DesktopLyricsOverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle = registry
    override val savedStateRegistry: SavedStateRegistry = savedStateController.savedStateRegistry

    fun start() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        if (registry.currentState == Lifecycle.State.DESTROYED) return
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        savedStateController.performSave(Bundle())
    }
}

@Composable
internal fun DesktopLyricsOverlayContent(
    stateStore: DesktopLyricsOverlayStateStore,
    uiSettings: AppUiSettings,
    surface: ExternalLyricsSurface,
    screenWidthDp: androidx.compose.ui.unit.Dp,
) {
    val renderState by remember(stateStore, surface) {
        stateStore.state
            .map { state ->
                ExternalLyricsOverlayRenderState(
                    surfaceState = if (surface == ExternalLyricsSurface.DESKTOP) state.desktop else state.statusBar,
                    style = state.style,
                    appInForeground = state.appInForeground,
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = ExternalLyricsOverlayRenderState())
    val surfaceState = renderState.surfaceState
    val style = renderState.style
    val hiddenInApp = style.visibilityMode == ExternalLyricsVisibilityMode.HIDE_WHEN_APP_FOREGROUND &&
        renderState.appInForeground
    val visible = surfaceState.visible && !hiddenInApp
    val originalFontSize = if (surface == ExternalLyricsSurface.DESKTOP) {
        style.desktopOriginalFontSizeSp
    } else {
        style.statusBarOriginalFontSizeSp
    }
    val translationFontSize = if (surface == ExternalLyricsSurface.DESKTOP) {
        style.desktopTranslationFontSizeSp
    } else {
        style.statusBarTranslationFontSizeSp
    }
    val widthPercent = if (surface == ExternalLyricsSurface.DESKTOP) {
        style.desktopWidthPercent
    } else {
        style.statusBarWidthPercent
    }
    val maxWidthDp = screenWidthDp * (widthPercent / 100f)
    val textAlignment = if (surface == ExternalLyricsSurface.STATUS_BAR) {
        style.statusBarTextAlignment
    } else {
        LyricsPageAlignment.CENTER
    }
    val bilingualDisplayMode = if (surface == ExternalLyricsSurface.DESKTOP) {
        style.desktopBilingualDisplayMode
    } else {
        style.statusBarBilingualDisplayMode
    }
    val displayedLine = remember(surfaceState.line, bilingualDisplayMode, uiSettings.lyricReadingEnabled) {
        surfaceState.line?.forExternalDisplay(bilingualDisplayMode, uiSettings.lyricReadingEnabled)
    }

    MicaTheme(
        darkTheme = uiSettings.isDarkTheme(),
        accentColor = uiSettings.accentColor,
        customAccentColorArgb = uiSettings.customAccentColorArgb,
        micaBackgroundPreset = uiSettings.micaBackgroundPreset,
        customMicaBackground = CustomMicaBackground(
            startArgb = uiSettings.customMicaStartArgb,
            endArgb = uiSettings.customMicaEndArgb,
            singleColor = uiSettings.customMicaSingleColor,
        ),
        customWallpaperPath = uiSettings.customWallpaperPath,
        coverDisplayMode = uiSettings.coverDisplayMode,
        lyricSplitEnabled = uiSettings.lyricSplitEnabled,
        lyricLineFillEnabled = uiSettings.lyricLineFillEnabled,
        globalFont = uiSettings.globalFont,
        lyricFont = uiSettings.lyricFont,
    ) {
        val interlude = surfaceState.activeInterlude
        val motionEnabled = rememberMicaMotionEnabled()
        val animate = if (interlude != null) motionEnabled else surfaceState.line?.hasTimedCues == true
        val displayPositionMs = rememberExternalLyricsFramePosition(
            surfaceState = surfaceState,
            active = visible && animate,
        )
        Box(
            modifier = if (visible) {
                Modifier
                    .then(if (surface == ExternalLyricsSurface.DESKTOP) {
                        Modifier.width(maxWidthDp)
                    } else {
                        Modifier.widthIn(max = maxWidthDp).fillMaxWidth()
                    })
                    .padding(horizontal = if (surface == ExternalLyricsSurface.DESKTOP) 5.dp else 8.dp, vertical = 2.dp)
            } else {
                Modifier.size(1.dp)
            },
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
            ) {
                // AnimatedVisibility may keep this content alive during its exit transition,
                // after a song change has already cleared the current lyric line.
                displayedLine?.let { line ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = textAlignment.toHorizontalAlignment(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (interlude != null) {
                            ExternalInterludeDots(
                                startMs = interlude.startMs,
                                endMs = interlude.endMs,
                                positionMs = displayPositionMs,
                                fontSizeSp = originalFontSize,
                                style = style,
                                motionEnabled = motionEnabled,
                            )
                            return@Column
                        }
                        line.rows.forEach { row ->
                            key(line.lineIndex, line.startMs, row.role, row.text.text) {
                                ExternalLyricsLineText(
                                    text = row.text,
                                    line = line,
                                    positionMs = displayPositionMs.intValue,
                                    fontSizeSp = when (row.role) {
                                        LyricTextRole.ORIGINAL, LyricTextRole.EXTRA -> originalFontSize
                                        LyricTextRole.READING, LyricTextRole.TRANSLATION -> translationFontSize
                                    },
                                    style = style,
                                    marquee = true,
                                    textAlign = textAlignment.toTextAlign(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalInterludeDots(
    startMs: Int,
    endMs: Int,
    positionMs: IntState,
    fontSizeSp: Int,
    style: ExternalLyricsStyle,
    motionEnabled: Boolean,
) {
    val em = with(LocalDensity.current) { fontSizeSp.sp.toDp() }
    val interludeCd = stringResource(com.mica.music.R.string.cd_lyrics_interlude)
    Box(
        Modifier
            .size(width = em * 2.1f, height = em * 1.4f)
            .semantics { contentDescription = interludeCd }
            .drawWithCache {
                val brush = externalLyricsBrush(style, size, style.opacityFraction)
                val diameter = size.width / 4.2f
                onDrawBehind {
                    val visuals = if (motionEnabled) {
                        classicInterludeVisuals(startMs, endMs, positionMs.intValue)
                    } else null
                    scale(visuals?.scale ?: 1f) {
                        repeat(3) { index ->
                            drawCircle(
                                brush = brush,
                                radius = diameter / 2f,
                                center = Offset(center.x + (index - 1) * diameter * 1.6f, center.y),
                                alpha = if (visuals == null) 0.85f else visuals.globalAlpha * visuals.dotAlpha[index],
                            )
                        }
                    }
                }
            },
    )
}

@Composable
private fun rememberExternalLyricsFramePosition(
    surfaceState: ExternalLyricsSurfaceState,
    active: Boolean,
): IntState {
    val line = surfaceState.line
    val framePositionMs = remember(line?.lineIndex, line?.startMs, surfaceState.positionMs) {
        mutableIntStateOf(surfaceState.positionMs.coerceAtLeast(0))
    }

    LaunchedEffect(
        surfaceState.positionMs,
        surfaceState.isPlaying,
        surfaceState.playbackSpeed,
        line?.lineIndex,
        line?.startMs,
        active,
    ) {
        val anchorPositionMs = surfaceState.positionMs.toLong()
        framePositionMs.intValue = surfaceState.positionMs.coerceAtLeast(0)
        if (!active || !surfaceState.isPlaying) return@LaunchedEffect

        val anchorFrameNanos = withFrameNanos { it }
        while (true) {
            val frameNanos = withFrameNanos { it }
            framePositionMs.intValue = externalLyricsFramePositionMs(
                anchorPositionMs = anchorPositionMs,
                elapsedFrameNanos = frameNanos - anchorFrameNanos,
                playbackSpeed = surfaceState.playbackSpeed,
            ).toInt()
        }
    }

    return framePositionMs
}

internal fun externalLyricsFramePositionMs(
    anchorPositionMs: Long,
    elapsedFrameNanos: Long,
    playbackSpeed: Float,
): Long {
    val safeSpeed = playbackSpeed
        .takeIf { it.isFinite() && it > 0f }
        ?: 1f
    val advancedMs = (
        elapsedFrameNanos.coerceAtLeast(0L) / 1_000_000.0 * safeSpeed.toDouble()
        ).toLong()
    return (anchorPositionMs.coerceAtLeast(0L) + advancedMs)
        .coerceAtMost(Int.MAX_VALUE.toLong())
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExternalLyricsLineText(
    text: ExternalLyricsText,
    line: ExternalLyricsLine,
    positionMs: Int,
    fontSizeSp: Int,
    style: com.mica.music.data.ExternalLyricsStyle,
    marquee: Boolean,
    textAlign: TextAlign,
) {
    if (text.ruby.isNotEmpty()) {
        ExternalRubyLyricsText(text, line, positionMs, fontSizeSp, style, marquee, textAlign)
        return
    }
    val opacityFraction = style.opacityFraction
    val shadowStrengthFraction = style.shadowStrengthFraction
    val glowStrengthFraction = style.glowStrengthFraction
    val effectTuning = externalLyricsEffectTuning(
        shadowStrengthFraction = shadowStrengthFraction,
        glowStrengthFraction = glowStrengthFraction,
    )
    val textStyle = MicaTheme.typography.lyricCurrent.copy(
        fontSize = fontSizeSp.sp,
        fontWeight = FontWeight.Normal,
        textAlign = textAlign,
        shadow = Shadow(
            color = Color.Black.copy(alpha = effectTuning.shadowAlpha),
            offset = Offset(effectTuning.shadowOffsetX, effectTuning.shadowOffsetY),
            blurRadius = effectTuning.shadowBlurRadius,
        ),
    )
    val renderedFillFraction = externalLyricsFillFraction(text, line, positionMs)
    var textLayout by remember(text.text, fontSizeSp) { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val primaryColor = Color(style.normalizedColors.first())
    val baseColor = Color(style.resolvedUnfilledColorArgb).copy(alpha = style.unfilledOpacityFraction)

    val marqueeModifier = if (marquee) {
        Modifier
            .fillMaxWidth()
            .basicMarquee(
                iterations = Int.MAX_VALUE,
                initialDelayMillis = 1_200,
                repeatDelayMillis = 1_200,
            )
    } else {
        Modifier
    }
    Box(
        modifier = if (marquee) {
            Modifier
                .fillMaxWidth()
                .clipToBounds()
                .marqueeHorizontalEdgeFade()
        } else {
            Modifier
        },
    ) {
        if (glowStrengthFraction > 0f && opacityFraction > 0f) {
            Text(
                text = text.text,
                style = textStyle.copy(
                    color = primaryColor.copy(
                        alpha = effectTuning.glowFillAlpha,
                    ),
                    shadow = Shadow(
                        color = primaryColor.copy(alpha = effectTuning.glowAlpha),
                        offset = Offset(effectTuning.glowOffsetX, effectTuning.glowOffsetY),
                        blurRadius = effectTuning.glowBlurRadius,
                    ),
                ),
                maxLines = if (marquee) 1 else 3,
                softWrap = !marquee,
                overflow = if (marquee) TextOverflow.Visible else TextOverflow.Ellipsis,
                modifier = marqueeModifier,
            )
        }
        Text(
            text = text.text,
            style = textStyle.copy(color = baseColor),
            maxLines = if (marquee) 1 else 3,
            softWrap = !marquee,
            overflow = if (marquee) TextOverflow.Visible else TextOverflow.Ellipsis,
            modifier = marqueeModifier,
        )
        Text(
            text = text.text,
            style = textStyle.copy(color = Color.White),
            maxLines = if (marquee) 1 else 3,
            softWrap = !marquee,
            overflow = if (marquee) TextOverflow.Visible else TextOverflow.Ellipsis,
            onTextLayout = { textLayout = it },
            modifier = marqueeModifier.drawWithContent {
                val layout = textLayout ?: return@drawWithContent
                if (renderedFillFraction <= 0f) return@drawWithContent
                var remainingFillPx = (0 until layout.lineCount).sumOf { index ->
                    (layout.getLineRight(index) - layout.getLineLeft(index)).toDouble()
                }.toFloat() * renderedFillFraction
                val filledPath = androidx.compose.ui.graphics.Path()
                var hasFilledArea = false
                for (index in 0 until layout.lineCount) {
                    val left = layout.getLineLeft(index)
                    val right = layout.getLineRight(index)
                    val width = (right - left).coerceAtLeast(0f)
                    if (width <= 0f || remainingFillPx <= 0f) continue
                    filledPath.addRect(
                        androidx.compose.ui.geometry.Rect(
                            left = left,
                            top = layout.getLineTop(index),
                            right = left + remainingFillPx.coerceAtMost(width),
                            bottom = layout.getLineBottom(index),
                        ),
                    )
                    hasFilledArea = true
                    remainingFillPx -= width
                }
                if (!hasFilledArea) return@drawWithContent
                val layerBounds = androidx.compose.ui.geometry.Rect(
                    left = 0f,
                    top = 0f,
                    right = size.width,
                    bottom = size.height,
                )
                clipPath(filledPath) {
                    drawContext.canvas.saveLayer(layerBounds, androidx.compose.ui.graphics.Paint())
                    this@drawWithContent.drawContent()
                    drawRect(
                        brush = externalLyricsBrush(style, size, opacityFraction),
                        blendMode = BlendMode.SrcIn,
                    )
                    drawContext.canvas.restore()
                }
            },
        )
    }
}

internal data class ExternalLyricsEffectTuning(
    val shadowAlpha: Float,
    val shadowOffsetX: Float,
    val shadowOffsetY: Float,
    val shadowBlurRadius: Float,
    val glowAlpha: Float,
    val glowFillAlpha: Float,
    val glowOffsetX: Float,
    val glowOffsetY: Float,
    val glowBlurRadius: Float,
)

/** Keeps the two effects visually distinct and prevents both halos stacking at full strength. */
internal fun externalLyricsEffectTuning(
    shadowStrengthFraction: Float,
    glowStrengthFraction: Float,
): ExternalLyricsEffectTuning {
    val shadow = shadowStrengthFraction.coerceIn(0f, 1f)
    val glow = glowStrengthFraction.coerceIn(0f, 1f)
    val shadowStackDamping = 1f - 0.28f * glow
    val glowStackDamping = 1f - 0.18f * shadow
    return ExternalLyricsEffectTuning(
        shadowAlpha = 1f * shadow * shadowStackDamping,
        shadowOffsetX = 1.5f,
        shadowOffsetY = 2.5f,
        shadowBlurRadius = 4.5f,
        glowAlpha = 0.72f * glow * glowStackDamping,
        glowFillAlpha = 0.035f * glow * glowStackDamping,
        glowOffsetX = 0f,
        glowOffsetY = 0f,
        glowBlurRadius = 18f,
    )
}

internal fun externalLyricsFilledAlpha(
    @Suppress("UNUSED_PARAMETER") colorArgb: Int,
    opacityFraction: Float,
): Float = opacityFraction.coerceIn(0f, 1f)

internal fun externalLyricsBrush(
    style: com.mica.music.data.ExternalLyricsStyle,
    size: androidx.compose.ui.geometry.Size,
    opacityFraction: Float,
): Brush {
    val colors = style.normalizedColors.map { argb ->
        Color(argb).let { color ->
            color.copy(alpha = externalLyricsFilledAlpha(argb, opacityFraction))
        }
    }
    if (style.colorMode == ExternalLyricsColorMode.SINGLE || colors.size < 2) {
        return SolidColor(colors.first())
    }
    val radians = style.gradientAngleDegrees / 180f * Math.PI.toFloat()
    val direction = Offset(cos(radians), sin(radians))
    val center = Offset(size.width / 2f, size.height / 2f)
    // Project the actual text bounds onto the requested direction. This keeps all color stops
    // visible for both a wide desktop line and a compact two-line status-bar surface.
    val halfLength = (
        kotlin.math.abs(size.width * direction.x) +
            kotlin.math.abs(size.height * direction.y)
        ) / 2f
    return Brush.linearGradient(
        colors = colors,
        start = Offset(center.x - direction.x * halfLength, center.y - direction.y * halfLength),
        end = Offset(center.x + direction.x * halfLength, center.y + direction.y * halfLength),
    )
}

private fun LyricsPageAlignment.toTextAlign(): TextAlign = when (this) {
    LyricsPageAlignment.START -> TextAlign.Start
    LyricsPageAlignment.CENTER -> TextAlign.Center
    LyricsPageAlignment.END -> TextAlign.End
}

private fun LyricsPageAlignment.toHorizontalAlignment(): Alignment.Horizontal = when (this) {
    LyricsPageAlignment.START -> Alignment.Start
    LyricsPageAlignment.CENTER -> Alignment.CenterHorizontally
    LyricsPageAlignment.END -> Alignment.End
}

internal fun externalLyricsFillFraction(
    text: ExternalLyricsText,
    line: ExternalLyricsLine,
    positionMs: Int,
): Float {
    val shiftedPosition = positionMs
    if (text.cues.isEmpty()) {
        // A line-timed lyric is not a sequence of character cues. Once the line is active,
        // reveal the whole line at once so the fallback cannot look like word-by-word karaoke.
        return if (shiftedPosition >= line.startMs) 1f else 0f
    }
    if (shiftedPosition < text.cues.first().timeMs) return 0f
    val cueIndex = text.cues.indexOfLast { it.timeMs <= shiftedPosition }.coerceAtLeast(0)
    val progress = lyricCueProgress(
        text.cues, cueIndex, shiftedPosition, line.endMs, line.nextLineTimeMs, 500,
    )

    // Match the player lyric renderer: progress is measured against the cue's actual character
    // range in the displayed text, not only against the sum of cue text lengths. Otherwise any
    // separator that is not part of a cue (spaces, brackets, punctuation, etc.) permanently shifts
    // the overlay fill behind the player by those characters.
    val cueRange = externalLyricsCueRanges(text).firstOrNull { it.cueIndex == cueIndex }
    if (cueRange == null) {
        return ((cueIndex + 1).toFloat() / text.cues.size.coerceAtLeast(1))
            .coerceIn(0f, 1f)
    }
    val filledCharacters =
        cueRange.start + (cueRange.endExclusive - cueRange.start) * progress
    return (filledCharacters / text.text.length.coerceAtLeast(1).toFloat())
        .coerceIn(0f, 1f)
}

private data class ExternalLyricsCueRange(
    val cueIndex: Int,
    val start: Int,
    val endExclusive: Int,
)

private fun externalLyricsCueRanges(text: ExternalLyricsText): List<ExternalLyricsCueRange> {
    var searchFrom = 0
    return buildList {
        text.cues.forEachIndexed { index, cue ->
            var visible = cue.text
            var start = text.text.indexOf(visible, startIndex = searchFrom)
            if (start < 0) {
                visible = visible.trim()
                start = text.text.indexOf(visible, startIndex = searchFrom)
            }
            if (start < 0 || visible.isEmpty()) return@forEachIndexed
            val end = (start + visible.length).coerceAtMost(text.text.length)
            add(ExternalLyricsCueRange(index, start, end))
            searchFrom = end
        }
    }
}
