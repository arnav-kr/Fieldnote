package dev.fieldnote

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Light UI tests for the theme picker, dropdowns and the main options, run on the real composables. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi", application = android.app.Application::class)
class ThemeAndControlsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val c get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun settle(ms: Long = 1200) {
        var t = 0L
        while (t < ms) { rule.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper(); t += 100 }
    }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; settle() }
    private fun SemanticsNodeInteraction.tap() { runCatching { performScrollTo() }; performClick(); settle() }
    private fun click(text: String) = rule.onAllNodesWithText(text).onFirst().tap()
    private fun clickDesc(d: String) = rule.onAllNodesWithContentDescription(d).onFirst().tap()
    private fun has(text: String, substring: Boolean = false) = rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun prefs(theme: String? = null) = c.prefs().edit().clear().apply { theme?.let { putString("uiTheme", it) } }.commit()

    /** The picker with a probe that shows which palette is live. */
    private fun picker() {
        rule.setContent { FieldTheme { androidx.compose.foundation.layout.Column {
            ThemePicker(); Text(if (LocalFieldPalette.current.light) "palette:light" else "palette:dark")
        } } }
        settle()
    }

    @Test fun defaultIsSystemAndPickerAppliesAtOnce() {
        prefs(); FieldAppearance.mode = null
        picker()
        // Default: System; Robolectric's phone is in light mode.
        rule.onNodeWithText("System (follow phone)").assertIsSelected()
        assertTrue(has("palette:light"))
        click("Dark")
        assertEquals("dark", c.prefs().getString("uiTheme", null))
        rule.onNodeWithText("Dark").assertIsSelected()
        assertTrue("dark palette applies without a restart", has("palette:dark"))
        click("Light")
        assertEquals("light", c.prefs().getString("uiTheme", null))
        assertTrue(has("palette:light"))
        click("System (follow phone)")
        assertEquals("system", c.prefs().getString("uiTheme", null))
        assertTrue(has("palette:light"))
    }

    @Test @Config(qualifiers = "+night") fun systemFollowsADarkPhone() {
        prefs("system"); FieldAppearance.mode = null
        picker()
        assertTrue(has("palette:dark"))
        click("Light")
        assertTrue(has("palette:light"))
    }

    @Test fun savedChoiceIsReadOnStart() {
        prefs("dark"); FieldAppearance.mode = null
        picker()
        rule.onNodeWithText("Dark").assertIsSelected()
        assertTrue(has("palette:dark"))
    }

    @Test fun dropdownOpensAndChooses() {
        prefs("light"); FieldAppearance.mode = null
        rule.setContent { FieldTheme {
            var v by remember { mutableStateOf("Sleep") }
            FieldChoice("Metric", v, metricNames, { v = it })
        } }
        settle()
        assertFalse(has("Pickups"))
        click("Sleep")
        assertTrue("menu lists options", has("Pickups") && has("Steps"))
        click("Steps")
        assertTrue(has("Steps")); assertFalse("menu closes", has("Pickups"))
    }

    private fun app(sample: Boolean = true, theme: String = "light") {
        c.prefs().edit().clear().putBoolean("welcome", true).putBoolean("sampleHistoryEnabled", sample)
            .putString("goal", "Understand my tired days").putString("profileName", "Nasir").putString("uiTheme", theme).commit()
        FieldAppearance.mode = null
        rule.mainClock.autoAdvance = false
        rule.setContent { FieldTheme { Fieldnote(0) {} } }
        settle(2500)
    }
    private fun tab(name: String) { rule.onNodeWithContentDescription(name).performClick(); settle(2000) }

    @Test fun youThemeRowAndGoalChoice() {
        app()
        tab("You")
        assertTrue(has("Light"))
        click("Theme"); click("Dark")
        assertEquals("dark", c.prefs().getString("uiTheme", null))
        back()
        click("Your goal"); click("Find time to move")
        assertEquals("Find time to move", c.prefs().getString("goal", null))
    }

    @Test fun providerDropdownAndSharingLevels() {
        app()
        tab("You"); click("Settings"); click("How Momo answers")
        click("No AI (built-in insights)")
        click("Groq · free, fast, doesn't train on your data")
        assertTrue("cloud provider shows the sharing control", has("What Momo's AI can see"))
        // A level above Off asks for consent first; "Not now" leaves it unchanged.
        click(c.shareLevel().label)
        click("Numbers only")
        assertTrue(has("Not now")); click("Not now")
        click(c.shareLevel().label)
        click("Full permission")
        rule.onAllNodesWithText("Allow", substring = true).onFirst().performClick(); settle()
        assertNotEquals(ShareLevel.OFF, c.shareLevel())
        click(c.shareLevel().label); click("Off")
        assertEquals(ShareLevel.OFF, c.shareLevel())
    }

    @Test fun momoSendAndStop() {
        app()
        tab("Momo")
        rule.onNodeWithContentDescription("Message Momo").performTextInput("How did I sleep?")
        settle(300)
        clickDesc("Send message")
        settle(4000)
        assertTrue("question shows in the chat", has("How did I sleep?"))
        if (rule.onAllNodesWithContentDescription("Stop reply").fetchSemanticsNodes().isNotEmpty()) clickDesc("Stop reply")
        settle(1500)
        assertTrue("composer is ready again", rule.onAllNodesWithContentDescription("Send message").fetchSemanticsNodes().isNotEmpty())
        click("How has my week changed?")
        settle(4000)
        assertTrue(has("How has my week changed?"))
    }

    /** The replay is a WebView (Robolectric cannot run it), so check its light stylesheet instead of tapping Play. */
    @Test fun replayFollowsTheTheme() {
        assertEquals("", replayThemeCss(false))
        val css = replayThemeCss(true)
        assertTrue(css.contains("body,main{background:#f4f4f7;color:#111114}"))
        assertTrue("play button uses the accent", css.contains(".play{background:#6c4dff"))
        assertEquals("balanced braces", css.count { it == '{' }, css.count { it == '}' })
    }

    @Test fun exitAndReenterSampleMode() {
        app()
        click("Exit example")
        settle(2000)
        assertFalse(c.prefs().getBoolean("sampleHistoryEnabled", true))
        tab("You"); click("Settings"); click("Appearance")
        assertTrue("theme picker is in Settings too", has("System (follow phone)"))
        click("Explore sample history")
        settle(2000)
        assertTrue(c.prefs().getBoolean("sampleHistoryEnabled", false))
    }

    @Test fun weekTileOpensMetricPageWithDayPickerAndCompare() {
        app(theme = "dark")
        repeat(40) { if (!has("This week")) { Thread.sleep(100); settle(200) } }
        rule.onAllNodesWithContentDescription("Sleep:", substring = true).onFirst().tap()
        assertTrue("metric page opened", has("Daily average"))
        click("Arrival home")
        assertTrue("compare menu lists metrics", has("Steps"))
        click("Steps")
        assertFalse("menu closes", has("Arrival home"))
        // The 7 day bars are the day picker: the caption follows the tapped day.
        rule.onAllNodesWithText("MO").onFirst().tap()
        assertTrue("the day card follows the tapped bar", has("Compare with"))
        back()
        assertTrue("back to Today", has("This week"))
    }

    /** Discover keeps animating, so tap without performScrollTo (it waits for idle and never returns there). */
    private fun press(text: String) { rule.onAllNodesWithText(text).onFirst().performClick(); settle() }
    private fun waitFor(text: String) = repeat(40) { if (!has(text, substring = true)) { Thread.sleep(100); settle(200) } }

    @Test fun discoverGoalChipsAndScienceSheet() {
        app()
        tab("Discover")
        waitFor("Your goal this week")
        press("Focus")
        assertEquals("Make more room for focus", c.prefs().getString("goal", null))
        waitFor("unlocks a day")
        assertTrue("goal header follows the chip", has("unlocks a day", substring = true))
        press("Move")
        assertEquals("Find time to move", c.prefs().getString("goal", null))
        waitFor("steps a day")
        assertTrue(has("steps a day", substring = true))
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * .8f, endY = top + 80f) }; settle()
        val chips = rule.onAllNodesWithContentDescription("The science behind this", substring = true)
        val h = rule.onRoot().fetchSemanticsNode().size.height
        val i = chips.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.top > 0f && it.boundsInRoot.bottom < h - 200f }
        assertTrue("a science chip is on screen", i >= 0)
        chips[i].performClick(); settle(2000)
        assertTrue("science sheet opens", has("In plain words") && has("Not medical advice"))
    }

    @Test fun replayHeroOpensAndReturns() {
        app()
        rule.onAllNodesWithContentDescription("Replay your day").onFirst().performClick()
        settle(2000)
        assertFalse("left Today", has("This week"))
        back()
        assertTrue("back on Today", has("This week"))
    }
}
