package com.mica.music.ui.screens.tutorial

import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mica.music.R
import com.mica.music.data.preferences.UsageTutorialPreferences
import com.mica.music.ui.theme.MicaTheme

internal enum class UsageTip(
    @StringRes val titleRes: Int,
    @StringRes val instructionRes: Int,
    @StringRes val detailRes: Int,
    @StringRes val resultRes: Int,
) {
    DRAWER(
        R.string.tutorial_drawer_title,
        R.string.tutorial_drawer_instruction,
        R.string.tutorial_drawer_detail,
        R.string.tutorial_drawer_result,
    ),
    ZOOM(
        R.string.tutorial_zoom_title,
        R.string.tutorial_zoom_instruction,
        R.string.tutorial_zoom_detail,
        R.string.tutorial_zoom_result,
    ),
    LOCATE(
        R.string.tutorial_locate_title,
        R.string.tutorial_locate_instruction,
        R.string.tutorial_locate_detail,
        R.string.tutorial_locate_result,
    ),
    MENU(
        R.string.tutorial_menu_title,
        R.string.tutorial_menu_instruction,
        R.string.tutorial_menu_detail,
        R.string.tutorial_menu_result,
    ),
    FOLDERS(
        R.string.tutorial_folders_title,
        R.string.tutorial_folders_instruction,
        R.string.tutorial_folders_detail,
        R.string.tutorial_folders_result,
    ),
    SORT(
        R.string.tutorial_sort_title,
        R.string.tutorial_sort_instruction,
        R.string.tutorial_sort_detail,
        R.string.tutorial_sort_result,
    ),
}

/** Native dialog window stays above the separate player ComposeView, without changing playback. */
@Composable
internal fun UsageTutorialDialog(firstRun: Boolean = false, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableIntStateOf((if (firstRun) UsageTutorialPreferences.page(context) else 0).coerceIn(UsageTip.entries.indices)) }
    fun finish() {
        if (firstRun) UsageTutorialPreferences.complete(context)
        onDismiss()
    }
    Dialog(
        onDismissRequest = { finish() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        BackHandler {
            if (page > 0) {
                page--
                if (firstRun) UsageTutorialPreferences.savePage(context, page)
            } else finish()
        }
        UsageTutorialScreen(
            page = page.coerceIn(UsageTip.entries.indices),
            onPageChange = {
                page = it
                if (firstRun) UsageTutorialPreferences.savePage(context, it)
            },
            onFinish = ::finish,
            firstRun = firstRun,
        )
    }
}

@Composable
internal fun UsageTutorialScreen(page: Int, onPageChange: (Int) -> Unit, onFinish: () -> Unit, firstRun: Boolean = true) {
    val colors = MicaTheme.colors
    val tip = UsageTip.entries[page]
    Column(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(colors.surfaceCard, colors.accent.copy(alpha = 0.10f).compositeOver(colors.surfaceCard))),
        ).safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.widthIn(max = 568.dp).fillMaxWidth().padding(horizontal = 24.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Text(stringResource(R.string.tutorial_header_brand), color = colors.textSecondary, fontSize = 12.sp, letterSpacing = 1.sp)
            }
            Text("${(page + 1).toString().padStart(2, '0')} / ${UsageTip.entries.size.toString().padStart(2, '0')}", color = colors.accent, fontSize = 13.sp)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = onFinish) {
                    Text(
                        stringResource(if (firstRun) R.string.tutorial_skip else R.string.action_close),
                        color = colors.like,
                    )
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).widthIn(max = 568.dp).fillMaxWidth()) {
            // Keep the ordinary portrait lesson within the screen; short windows / large text can scroll.
            val scrollContent = maxHeight < 480.dp || LocalDensity.current.fontScale > 1.3f
            key(page) {
                Column(
                    Modifier.fillMaxSize().then(if (scrollContent) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                ) {
                    Text(stringResource(tip.titleRes), color = colors.textPrimary, fontSize = 27.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() })
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(tip.instructionRes), color = colors.textPrimary, fontSize = 15.sp, lineHeight = 24.sp, modifier = Modifier.padding(horizontal = 24.dp))
                    Spacer(Modifier.height(16.dp))
                    UsageTutorialIllustration(tip, modifier = (if (scrollContent) Modifier.height(440.dp) else Modifier.weight(1f)).padding(horizontal = 24.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(tip.detailRes), color = colors.textSecondary, fontSize = 14.sp, lineHeight = 23.sp, modifier = Modifier.padding(horizontal = 24.dp))
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        Column(Modifier.widthIn(max = 568.dp).fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = { onPageChange(page - 1) }, enabled = page > 0, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RectangleShape) {
                    Text(stringResource(R.string.tutorial_prev), color = if (page > 0) colors.textPrimary else colors.textTertiary)
                }
                Button(
                    onClick = { if (page == UsageTip.entries.lastIndex) onFinish() else onPageChange(page + 1) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RectangleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = if (colors.accent.luminance() > 0.179f) Color.Black else Color.White),
                ) {
                    Text(
                        stringResource(if (page == UsageTip.entries.lastIndex) R.string.tutorial_get_started else R.string.tutorial_next),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                UsageTip.entries.forEachIndexed { index, _ ->
                    Box(Modifier.weight(1f).height(2.dp).background(if (index <= page) colors.accent else colors.divider))
                }
            }
        }
    }
}
