package com.mica.music.ui.screens.tutorial

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.mica.music.R
import com.mica.music.data.preferences.UsageTutorialPreferences
import com.mica.music.data.SongSortField
import com.mica.music.data.SortDirection
import com.mica.music.imaging.MicaImageLoaders
import com.mica.music.ui.components.SongSortChoices
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.screens.settings.SettingsCategoryList
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.ui.theme.micaAppBackground
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalRoborazziApi::class)
class UsageTutorialTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val reviewCaptureOptions = RoborazziOptions(taskType = RoborazziTaskType.Record)

    @Before fun resetTutorial() {
        MicaImageLoaders.init(context)
        context.deleteSharedPreferences("mica_usage_tutorial")
        context.deleteSharedPreferences("mica_settings")
    }

    @Test fun sharedSortChoicesPreserveApplySemantics() {
        var applied: Pair<SongSortField, SortDirection>? = null
        compose.setContent {
            MicaTheme(darkTheme = false) {
                SongSortChoices(SongSortField.CUSTOM, SortDirection.DESC, true, true) { field, direction -> applied = field to direction }
            }
        }
        val lockedLabel = context.getString(R.string.sort_field_locked, context.getString(SongSortField.CUSTOM.labelRes))
        compose.onNodeWithText(lockedLabel).performClick()
        assertEquals(SongSortField.CUSTOM to SortDirection.ASC, applied)
        compose.onNodeWithText(context.getString(SongSortField.TITLE.labelRes)).performClick()
        assertEquals(SongSortField.TITLE to SortDirection.DESC, applied)
    }

    @Test fun freshInstallCompletionAndReplayThroughSettings() {
        UsageTutorialPreferences.initialize(context)
        assertFalse(UsageTutorialPreferences.isCompleted(context))
        var scanning by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = false) {
                    var replay by remember { mutableStateOf(false) }
                    Column { SettingsCategoryList("", {}, { replay = true }) }
                    UsageTutorialScanInvitation(scanInProgress = { scanning })
                    if (replay) UsageTutorialDialog { replay = false }
                }
            }
        }
        val invitePrompt = context.getString(R.string.tutorial_scan_invite_prompt)
        val yesLabel = context.getString(R.string.spatial_audio_yes)
        val nextLabel = context.getString(R.string.tutorial_next)
        val startLabel = context.getString(R.string.tutorial_get_started)
        val closeLabel = context.getString(R.string.action_close)
        compose.onNodeWithText(context.getString(UsageTip.DRAWER.titleRes)).assertDoesNotExist()
        compose.onNodeWithText(invitePrompt).assertDoesNotExist()
        compose.runOnIdle { scanning = true }
        compose.onNodeWithText(invitePrompt).assertIsDisplayed()
        compose.onNodeWithText(yesLabel).performClick()
        UsageTip.entries.forEachIndexed { index, tip ->
            compose.onNodeWithText(context.getString(tip.titleRes)).assertIsDisplayed()
            if (index < UsageTip.entries.lastIndex) {
                compose.onNodeWithText(nextLabel).performClick()
                compose.runOnIdle { assertEquals(index + 1, UsageTutorialPreferences.page(context)) }
            }
        }
        compose.onNodeWithText(startLabel).performClick()
        compose.runOnIdle {
            assertTrue(UsageTutorialPreferences.isCompleted(context))
            UsageTutorialPreferences.savePage(context, 3)
            assertEquals(0, UsageTutorialPreferences.page(context))
            UsageTutorialPreferences.initialize(context)
            assertTrue(UsageTutorialPreferences.isCompleted(context))
        }
        val reviewTutorialLabel = context.getString(R.string.settings_review_tutorial)
        compose.onNodeWithText(reviewTutorialLabel).performClick()
        compose.onNodeWithText(context.getString(UsageTip.DRAWER.titleRes)).assertIsDisplayed()
        compose.onNodeWithText(nextLabel).performClick()
        compose.onNodeWithText(closeLabel).performClick()
        compose.onNodeWithText(reviewTutorialLabel).assertExists()
        assertEquals(0, UsageTutorialPreferences.page(context))
    }

    @Test fun decliningFirstScanInvitationDoesNotStopScanOrAskAgain() {
        UsageTutorialPreferences.initialize(context)
        var scanning by mutableStateOf(false)
        var mount by mutableStateOf(true)
        compose.setContent {
            MicaTheme(darkTheme = false) {
                if (mount) UsageTutorialScanInvitation(scanInProgress = { scanning })
            }
        }
        val invitePrompt = context.getString(R.string.tutorial_scan_invite_prompt)
        val yesLabel = context.getString(R.string.spatial_audio_yes)
        val noLabel = context.getString(R.string.spatial_audio_no)
        compose.onNodeWithText(invitePrompt).assertDoesNotExist()
        compose.runOnIdle { scanning = true }
        compose.onNodeWithText(invitePrompt).assertIsDisplayed()
        assertTrue(compose.onNodeWithText(yesLabel).getUnclippedBoundsInRoot().left < compose.onNodeWithText(noLabel).getUnclippedBoundsInRoot().left)
        compose.onNode(isDialog()).captureRoboImage(
            "../../../build/reports/usage-tutorial/scan-question.png",
            reviewCaptureOptions,
        )
        compose.onNodeWithText(noLabel).performClick()
        assertTrue(scanning)
        assertTrue(UsageTutorialPreferences.isCompleted(context))
        compose.runOnIdle { scanning = false; mount = false }
        compose.runOnIdle { mount = true; scanning = true }
        compose.onNodeWithText(invitePrompt).assertDoesNotExist()
    }

    @Test fun oldInstallAndExternalOpenDoNotShowScanInvitation() {
        UsageTutorialPreferences.initialize(context)
        var enabled by mutableStateOf(false)
        var scanning by mutableStateOf(true)
        compose.setContent { MicaTheme { UsageTutorialScanInvitation({ scanning }, enabled) } }
        val invitePrompt = context.getString(R.string.tutorial_scan_invite_prompt)
        compose.onNodeWithText(invitePrompt).assertDoesNotExist()
        // Disabled collection must not claim the first opportunity; it remains available on normal entry.
        compose.runOnIdle { enabled = true }
        compose.onNodeWithText(invitePrompt).assertIsDisplayed()
        compose.runOnIdle { enabled = false }
        compose.onNodeWithText(invitePrompt).assertDoesNotExist()
        compose.runOnIdle {
            scanning = false
            context.deleteSharedPreferences("mica_usage_tutorial")
            context.getSharedPreferences("mica_settings", Context.MODE_PRIVATE).edit().putBoolean("old", true).commit()
            UsageTutorialPreferences.initialize(context)
        }
        compose.runOnIdle { enabled = true; scanning = true }
        compose.onNodeWithText(invitePrompt).assertDoesNotExist()
    }

    @Test fun scanInvitationAndAcceptedPageSurviveActivityStateRestoration() {
        UsageTutorialPreferences.initialize(context)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = false) { UsageTutorialScanInvitation({ true }) }
            }
        }
        val invitePrompt = context.getString(R.string.tutorial_scan_invite_prompt)
        compose.onNodeWithText(invitePrompt).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(invitePrompt).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.spatial_audio_yes)).performClick()
        compose.onNodeWithText(context.getString(R.string.tutorial_next)).performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(context.getString(UsageTip.ZOOM.titleRes)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.tutorial_skip)).performClick()
        assertFalse(UsageTutorialPreferences.claimScanInvitation(context))
    }

    @Test fun existingInstallationIsNotInterrupted() {
        context.getSharedPreferences("mica_settings", Context.MODE_PRIVATE).edit().putBoolean("existing_setting", true).commit()
        UsageTutorialPreferences.initialize(context)
        assertTrue(UsageTutorialPreferences.isCompleted(context))
    }

    @Test fun interruptedTutorialResumesAndSkipPersists() {
        UsageTutorialPreferences.initialize(context)
        UsageTutorialPreferences.savePage(context, 2)
        compose.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = false) {
                    var open by remember { mutableStateOf(true) }
                    if (open) UsageTutorialDialog(firstRun = true) { open = false }
                }
            }
        }
        compose.onNodeWithText(context.getString(UsageTip.LOCATE.titleRes)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.tutorial_prev)).performClick()
        compose.onNodeWithText(context.getString(UsageTip.ZOOM.titleRes)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.tutorial_skip)).performClick()
        assertTrue(UsageTutorialPreferences.isCompleted(context))
    }

    @Test fun captureAllPagesAtPhoneWidth() = capturePages(dark = false)

    @Test fun captureDarkPages() = capturePages(dark = true)

    @Test fun locateScrollsExistingHighlightedSongIntoView() {
        var time by mutableFloatStateOf(0f)
        compose.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = false) {
                    Box(Modifier.size(360.dp, 420.dp).micaAppBackground()) { TutorialScene(UsageTip.LOCATE, time) }
                }
            }
        }
        val current = compose.onNodeWithContentDescription(
            context.getString(R.string.cd_song_play, context.getString(R.string.tutorial_sample_song_1), "Mica Sessions"),
        )
        current.assertIsSelected().assertIsNotDisplayed()
        compose.runOnIdle { time = .65f }
        current.assertIsSelected()
        compose.runOnIdle { time = 1f }
        current.assertIsSelected().assertIsDisplayed()
        compose.onNodeWithContentDescription(
            context.getString(R.string.cd_song_play, context.getString(R.string.tutorial_locate_song_1), "Mica Sessions"),
        ).assertIsNotDisplayed()
    }

    @Test fun sortMovesTwoSongsThenLocksWithoutResettingOrder() {
        var time by mutableFloatStateOf(0f)
        compose.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = false) {
                    Box(Modifier.size(360.dp, 420.dp).micaAppBackground()) { TutorialScene(UsageTip.SORT, time) }
                }
            }
        }
        fun order(): List<Int> = (0..3).sortedBy { compose.onNodeWithTag("sort-tutorial-$it").getUnclippedBoundsInRoot().top.value }
        val dragCd = context.getString(R.string.cd_drag_reorder)
        val lockedLabel = context.getString(R.string.sort_field_locked, context.getString(SongSortField.CUSTOM.labelRes))
        compose.onAllNodesWithContentDescription(dragCd).assertCountEquals(0)
        compose.runOnIdle { time = .28f }
        compose.onAllNodesWithContentDescription(dragCd).assertCountEquals(4)
        assertEquals(listOf(0, 1, 2, 3), order())
        compose.runOnIdle { time = .47f }
        assertEquals(listOf(1, 2, 0, 3), order())
        compose.runOnIdle { time = .65f }
        assertEquals(listOf(1, 3, 2, 0), order())
        compose.runOnIdle { time = .84f }
        compose.onAllNodesWithText(lockedLabel, useUnmergedTree = true).assertCountEquals(2)
        compose.onAllNodesWithContentDescription(dragCd).assertCountEquals(0)
        compose.runOnIdle { time = 1f }
        assertEquals(listOf(1, 3, 2, 0), order())
        compose.onAllNodesWithContentDescription(dragCd).assertCountEquals(0)
    }

    @Test fun captureLessonStages() {
        var tip by mutableStateOf(UsageTip.SORT)
        var time by mutableFloatStateOf(0f)
        compose.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = false) { UsageTutorialIllustration(tip, previewTime = time) }
            }
        }
        val stages = mapOf(
            UsageTip.SORT to listOf(0f, .16f, .28f, .38f, .47f, .56f, .65f, .77f, .84f, 1f),
            UsageTip.LOCATE to listOf(0f, .6f, 1f),
            UsageTip.MENU to listOf(0f, .36f, 1f),
        )
        stages.forEach { (lesson, times) ->
            times.forEachIndexed { index, frame ->
                compose.runOnIdle { tip = lesson; time = frame }
                compose.onNodeWithContentDescription(
                    context.getString(
                        R.string.tutorial_demo_cd,
                        context.getString(lesson.instructionRes),
                        context.getString(lesson.resultRes),
                    ),
                ).assertExists()
                compose.onRoot().captureRoboImage(
                    "../../../build/reports/usage-tutorial/stage-${lesson.name.lowercase()}-$index.png",
                    reviewCaptureOptions,
                )
            }
        }
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    fun landscapeKeepsNavigationReachable() {
        compose.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = false) { UsageTutorialScreen(0, {}, {}) }
            }
        }
        compose.onNodeWithText(context.getString(R.string.tutorial_next)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.tutorial_skip)).assertIsDisplayed()
    }

    private fun capturePages(dark: Boolean) {
        val preferencesBefore = context.getSharedPreferences("mica_settings", Context.MODE_PRIVATE).all.toMap()
        var page by mutableIntStateOf(0)
        compose.setContent {
            CompositionLocalProvider(MicaMotion.LocalEnabled provides false) {
                MicaTheme(darkTheme = dark) { UsageTutorialScreen(page, { page = it }, {}) }
            }
        }
        UsageTip.entries.forEachIndexed { index, tip ->
            compose.runOnIdle { page = index }
            compose.onNodeWithText(context.getString(tip.titleRes)).assertIsDisplayed()
            compose.onNodeWithText(
                context.getString(if (index == UsageTip.entries.lastIndex) R.string.tutorial_get_started else R.string.tutorial_next),
            ).assertIsDisplayed()
            // Review artifacts, not golden images of an unapproved design.
            val directory = File("build/reports/usage-tutorial").apply { mkdirs() }
            // Project Roborazzi strategy resolves paths from app/src/test/snapshots, even absolute Windows paths.
            compose.onRoot().captureRoboImage(
                "../../../build/reports/usage-tutorial/${if (dark) "dark" else "light"}-$index.png",
                reviewCaptureOptions,
            )
        }
        assertEquals(preferencesBefore, context.getSharedPreferences("mica_settings", Context.MODE_PRIVATE).all)
        assertTrue(tutorialSongs(context).all { it.mediaUri.isEmpty() && it.albumArtUri == null })
    }
}
