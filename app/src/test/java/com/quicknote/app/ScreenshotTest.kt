package com.quicknote.app

import android.content.Context
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Renders the real app (seeded with sample notes) to PNGs in app/screenshots, so UI changes can be
 * reviewed without a phone. Run with: ./gradlew testDebugUnitTest --tests '*ScreenshotTest*'
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class ScreenshotTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private fun seed(dark: Boolean = false, key: Boolean = true) {
        val today = LocalDate.now()
        fun d(days: Long) = today.plusDays(days).toString()
        val inTwoHours = LocalDateTime.now().plusHours(2).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val notes = listOf(
            Note(id = "1", createdAt = now - 9_000_000, rawText = "renew passport form", title = "Renew passport",
                body = "Fill in the renewal form and book a photo.", priority = Priority.HIGH, category = "task",
                dueDate = d(-1), folder = "Home", tags = listOf("paperwork"), state = ProcessState.PROCESSED),
            Note(id = "2", createdAt = now - 8_000_000, rawText = "call the dentist about the cleaning tomorrow morning", title = "Call the dentist",
                body = "Ask about moving the cleaning to next week.", priority = Priority.MEDIUM, category = "task",
                dueDate = d(0), dueTime = "10:30", folder = "Home", reminderAt = inTwoHours, state = ProcessState.PROCESSED),
            Note(id = "3", createdAt = now - 7_000_000, rawText = "standup notes", title = "Send sprint recap",
                body = "Summarize the release blockers for the team.", priority = Priority.HIGH, category = "task",
                dueDate = d(0), dueTime = "16:00", calendarEventId = 42, folder = "Work", tags = listOf("team"), state = ProcessState.PROCESSED),
            Note(id = "4", createdAt = now - 6_000_000, rawText = "groceries", title = "Groceries",
                body = "For the weekend\n- Oat milk\n- [x] Lemons\n- Coffee beans\n- Basil", priority = Priority.LOW, category = "shopping",
                dueDate = d(1), folder = "Home", links = listOf("2"), state = ProcessState.PROCESSED),
            Note(id = "5", createdAt = now - 5_000_000, rawText = "app idea", title = "Widget that shows today's notes",
                body = "Home-screen widget with the next three things due.", priority = Priority.MEDIUM, category = "idea",
                folder = "App ideas", tags = listOf("quicknote", "android", "widget"), pinned = true, state = ProcessState.PROCESSED),
            Note(id = "6", createdAt = now - 4_000_000, rawText = "book", title = "Read “The Design of Everyday Things”",
                priority = Priority.LOW, category = "note", tags = listOf("quicknote"), state = ProcessState.PROCESSED),
            Note(id = "8", createdAt = now - 2_000_000, rawText = "visa", title = "Check visa rules for Japan",
                body = "Passport must be valid six months after travel.", category = "task", folder = "Travel",
                tags = listOf("paperwork"), links = listOf("1"), state = ProcessState.PROCESSED),
            Note(id = "9", createdAt = now - 1_000_000, rawText = "share sheet", title = "Share sheet for the widget idea",
                category = "idea", folder = "App ideas", tags = listOf("quicknote", "widget"), state = ProcessState.PROCESSED),
            Note(id = "7", createdAt = now - 3_000_000, rawText = "pay rent", title = "Pay rent", priority = Priority.MEDIUM,
                category = "task", dueDate = d(-2), folder = "Home", done = true, state = ProcessState.PROCESSED),
        )
        File(ctx.filesDir, "notes.json").writeText(JSONArray().apply { notes.forEach { put(it.toJson()) } }.toString())
        ctx.getSharedPreferences("quicknote", Context.MODE_PRIVATE).edit()
            .putString("api_key", if (key) "sk-ant-demo" else "")
            .putBoolean("auto_calendar", false)
            .putBoolean("weekly_tidy", false)
            .putString("folders", JSONArray(listOf("Work", "Home", "App ideas")).toString())
            .putString("folder_styles", """{"app ideas":{"color":4,"emoji":"💡"},"work":{"color":1,"emoji":null}}""")
            .putString("recent_searches", JSONArray(listOf("passport", "#widget")).toString())
            .putString("theme_mode", if (dark) "DARK" else "LIGHT")
            .commit()
        Appearance.loaded = false
    }

    private fun launch(dark: Boolean = false, key: Boolean = true) {
        seed(dark, key)
        ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("screenshots/$name.png")
    }

    /** Holding a note shows its quick actions in place (a plain tap opens the note). */
    private fun showActions(title: String) {
        compose.onNodeWithText(title).performTouchInput { longClick() }
    }

    private fun clickLabelled(label: String) {
        compose.onNode(SemanticsMatcher("click label is $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }).performClick()
    }

    /** One tap on a folder in the sidebar shows all of its notes, related ones together. */
    @Test fun folder_view() {
        launch()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(1000)
        clickLabelled("Show Home")
        compose.mainClock.advanceTimeBy(1500)
        shot("23_folder_view")
    }

    /** One tap on a note opens it. */
    @Test fun tap_opens_note() {
        launch()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Send sprint recap").performClick()
        shotWithoutIdle("24_tap_opens_note")
    }

    @Test fun home_light() { launch(); shot("1_home_light") }

    @Test fun home_dark() { launch(dark = true); shot("2_home_dark") }

    @Test fun note_expanded() {
        launch()
        showActions("Call the dentist")
        compose.mainClock.advanceTimeBy(800)
        shot("3_note_expanded")
    }

    @Test fun folder_switcher() {
        launch()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(1000)
        shot("4_folder_switcher")
    }

    @Test fun composing() {
        launch()
        compose.onNode(hasSetTextAction()).performTextInput("Pick up the dry cleaning tomorrow after work")
        compose.mainClock.advanceTimeBy(800)
        shot("5_composing")
    }

    @Test fun search() {
        launch()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.mainClock.advanceTimeBy(600)
        shot("6_search")
    }

    /**
     * A text field inside a dialog keeps Compose busy under Robolectric (the same happens with the
     * long-standing new-folder dialog), so these two step the clock by hand instead of waiting for idle.
     */
    private fun shotWithoutIdle(name: String) {
        compose.mainClock.advanceTimeBy(800)
        captureScreenRoboImage("screenshots/$name.png")
    }

    @Test fun add_to_idea() {
        // No microphone here, so the box opens ready for typing instead of listening.
        org.robolectric.Shadows.shadowOf(ctx as android.app.Application).denyPermissions(android.Manifest.permission.RECORD_AUDIO)
        launch()
        showActions("Call the dentist")
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Add to this").performClick()
        shotWithoutIdle("10_add_to_idea")
    }

    @Test fun reminder_dialog() {
        launch()
        showActions("Call the dentist")
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("Reminder").performClick()
        compose.mainClock.advanceTimeBy(800)
        shot("11_reminder_dialog")
    }

    @Test fun menu() {
        launch()
        compose.onNodeWithContentDescription("More").performClick()
        compose.mainClock.advanceTimeBy(600)
        shot("13_menu")
    }

    @Test fun folder_colours() {
        launch()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("Folder options for Home").performClick()
        compose.mainClock.advanceTimeBy(800)
        shot("14_folder_colours")
    }

    @Test fun pin_note() {
        launch()
        showActions("Call the dentist")
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("More").performClick()
        compose.mainClock.advanceTimeBy(600)
        shot("15_note_more")
    }

    @Test fun new_folder_dialog() {
        launch()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("New folder").performClick()
        shotWithoutIdle("12_new_folder_dialog")
    }

    @Test fun all_notes() {
        launch()
        compose.onNodeWithText("All").performClick()
        compose.mainClock.advanceTimeBy(800)
        shot("8_all_notes")
    }

    /** The app lands on All; Now (the short list) is one tap away. */
    @Test fun now_view() {
        launch()
        compose.onNodeWithText("Now").performClick()
        compose.mainClock.advanceTimeBy(800)
        shot("25_now_view")
    }

    @Test fun idea_web() {
        launch()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Idea web").performClick()
        compose.mainClock.advanceTimeBy(1000)
        shot("9_idea_web")
    }

    @Test fun settings_dark() {
        launch(dark = true)
        compose.onNodeWithContentDescription("More").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Settings").performClick()
        compose.mainClock.advanceTimeBy(1000)
        shot("7_settings_dark")
    }

    /** Day one, before any Claude key: the app opens on capture with a closable offer, not a setup wall. */
    @Test fun first_run() {
        launch(key = false)
        shot("16_first_run")
    }

    /** A note's own page, here a list that can be ticked and added to. */
    @Test fun note_page() {
        seed()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        scenario.onActivity { it.pageRequest.value = "4" }
        shotWithoutIdle("17_note_page")
    }

    /** The note page's More button: everything beyond Add to this and Remind. */
    @Test fun note_more_menu() {
        seed()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        scenario.onActivity { it.pageRequest.value = "4" }
        compose.mainClock.advanceTimeBy(1500)
        compose.onNodeWithContentDescription("More actions", useUnmergedTree = true).performClick()
        repeat(40) { compose.mainClock.advanceTimeByFrame() }
        shotWithoutIdle("27_note_more_menu")
    }

    /** The weekly folder tidy: look-alike folders, each ticked off before anything moves. */
    @Test fun folder_tidy() {
        seed()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1500)
        compose.waitForIdle()
        scenario.onActivity {
            androidx.lifecycle.ViewModelProvider(it)[NotesViewModel::class.java].previewTidy(listOf(
                FolderMerge("Travel", listOf("Trips", "Japan 2027"), "All about planning trips"),
                FolderMerge("App ideas", listOf("QuickNote"), "Both hold ideas for this app"),
            ))
        }
        compose.mainClock.advanceTimeBy(1000)
        shot("26_folder_tidy")
    }

    /** Pick for me: one thing, full screen, with an optional timer. */
    @Test fun focus() {
        launch()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Pick for me").performClick()
        compose.mainClock.advanceTimeBy(800)
        shot("18_focus")
    }

    @Test fun wrap_up() {
        launch()
        compose.onNodeWithContentDescription("More").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Wrap up the day").performClick()
        compose.mainClock.advanceTimeBy(1000)
        shot("19_wrap_up")
    }

    @Test fun timeline() {
        launch()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Timeline").performClick()
        compose.mainClock.advanceTimeBy(1000)
        shot("20_timeline")
    }

    /** Sage theme with larger text, to show the appearance choices. */
    @Test fun theme_sage() {
        seed()
        ctx.getSharedPreferences("quicknote", Context.MODE_PRIVATE).edit()
            .putString("palette", "SAGE").putFloat("text_scale", 1.15f).commit()
        Appearance.loaded = false
        ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1500)
        shot("21_theme_sage")
    }

    @Test fun low_stimulation() {
        seed()
        ctx.getSharedPreferences("quicknote", Context.MODE_PRIVATE).edit().putBoolean("calm_mode", true).putBoolean("reduce_motion", true).commit()
        Appearance.loaded = false
        ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1500)
        shot("22_low_stimulation")
    }
}
