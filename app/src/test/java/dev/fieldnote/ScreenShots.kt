package dev.fieldnote

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Renders the real app (sample history) at phone size, for design reviews. Off by default; run with
 * ./gradlew :app:testDebugUnitTest -PfieldnoteShots=/some/dir --tests 'dev.fieldnote.ScreenShots'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi", application = android.app.Application::class)
class ScreenShots {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val out = System.getProperty("fieldnote.shots")?.let(::File)
    private val c get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun only() { assumeTrue(out != null) }

    private fun settle(ms: Long = 1500) {
        var t = 0L
        while (t < ms) {
            rule.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper(); Thread.sleep(15); t += 100
        }
    }

    private fun shot(name: String) {
        settle(400)
        out!!.mkdirs()
        File(out, "$name.png").outputStream().use { rule.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun start(sample: Boolean, welcomeDone: Boolean = true, theme: String = "dark") {
        c.prefs().edit().clear().putBoolean("welcome", welcomeDone).putBoolean("sampleHistoryEnabled", sample)
            .putString("goal", "Understand my tired days").putString("profileName", "Nasir").putString("uiTheme", theme).commit()
        FieldAppearance.mode = theme
        rule.mainClock.autoAdvance = false
        rule.setContent { FieldTheme { Fieldnote(0) {} } }
        settle(2500)
    }

    private fun tab(name: String) { rule.onNodeWithContentDescription(name).performClick(); settle(2500) }
    private fun up() { rule.onRoot().performTouchInput { swipeUp(startY = bottom * .8f, endY = top + 80f) }; settle(1200) }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }
    private val missed = mutableListOf<String>()
    private fun step(name: String, block: () -> Unit) { runCatching(block).onFailure { missed += "$name: ${it.message?.take(120)}" } }

    private fun tour(t: String) {
        start(sample = true, theme = t)
        shot("$t-today")
        step("today-lower") { up(); shot("$t-today-2"); up(); shot("$t-today-3") }
        step("twin") { tab("Twin"); shot("$t-twin"); up(); shot("$t-twin-2") }
        step("discover") { tab("Discover"); shot("$t-discover"); up(); shot("$t-discover-2") }
        step("science") {
            val chips = rule.onAllNodesWithContentDescription("The science behind this", substring = true)
            val h = rule.onRoot().fetchSemanticsNode().size.height
            val i = chips.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.top > 0f && it.boundsInRoot.bottom < h - 200f }
            chips[i].performClick()
            settle(2000)
            shot("$t-science"); back(); settle(1200)
        }
        step("momo") { tab("Momo"); shot("$t-momo") }
        step("momo-chat") {
            rule.onNodeWithContentDescription("Message Momo").performTextInput("How did I sleep this week?"); settle(300)
            rule.onNodeWithContentDescription("Send message").performClick(); settle(5000); shot("$t-momo-chat")
        }
        step("you") { tab("You"); shot("$t-you") }
        step("theme") { rule.onNodeWithText("Theme").performClick(); settle(); shot("$t-you-theme"); back(); settle() }
        step("settings") { rule.onNodeWithText("Settings").performClick(); settle(); shot("$t-settings") }
        step("settings-sharing") { rule.onNodeWithText("Data and sharing").performClick(); settle(); shot("$t-settings-sharing"); back(); settle() }
        step("settings-momo") {
            rule.onNodeWithText("How Momo answers").performClick(); settle(); shot("$t-settings-models")
            rule.onAllNodesWithText("No AI (built-in insights)").onFirst().performClick(); settle(); shot("$t-dropdown")
            rule.onAllNodesWithText("Groq", substring = true).onLast().performClick(); settle(); shot("$t-settings-cloud")
            rule.onAllNodesWithText("Off").onFirst().performClick(); settle()
            rule.onAllNodesWithText("Full permission").onLast().performClick(); settle(); shot("$t-consent")
            rule.onNodeWithText("Not now").performClick(); settle()
            rule.onAllNodesWithText("Groq", substring = true).onFirst().performClick(); settle()
            rule.onAllNodesWithText("No AI (built-in insights)").onLast().performClick(); settle()
            back(); settle()
        }
        step("settings-checkins") { rule.onNodeWithText("Check-ins").performClick(); settle(); shot("$t-settings-checkins"); back(); settle() }
        step("settings-sources") { rule.onNodeWithText("Connected sources").performClick(); settle(); shot("$t-settings-sources"); back(); settle() }
        File(out, "$t-missed.txt").writeText(missed.joinToString("\n"))
    }

    @Test fun today() { start(sample = true); shot("today") }

    @Test fun report() {
        val rows = sampleHistory(System.currentTimeMillis())
        val d = weeklyReportData(rows, dayOf(System.currentTimeMillis(), java.time.ZoneId.systemDefault()).minusDays(1))
        val bmp = Bitmap.createBitmap(595 * 2, 842 * 2, Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp); cv.scale(2f, 2f)
        WeeklyReportPdf.draw(cv, c, d, "Nasir", true)
        out!!.mkdirs(); File(out, "report.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The replay's data for yesterday, so the web scene can be checked in a browser.
        val day = dayOf(System.currentTimeMillis(), java.time.ZoneId.systemDefault()).minusDays(1)
        val (t, st) = replayData(rows, day)
        File(out, "replay-data.json").writeText("[$t,$st]")
        File(out, "replay-stops.txt").writeText(googleMapsRoute(dayStops(rows, day)))
    }

    @Test fun customGoal() {
        start(sample = true, theme = "light")
        c.prefs().saveGoal("Sleep before midnight on weekdays")
        tab("Discover"); shot("light-discover-custom")
    }
    private fun small() { rule.onRoot().performTouchInput { swipeUp(startY = bottom * .75f, endY = bottom * .4f, durationMillis = 600) }; settle(1200) }
    @Test fun heartCard() {
        for (t in listOf("light")) {
            FieldAppearance.mode = t
            val rows = sampleHistory(System.currentTimeMillis())
            val s = normalSummary(rows, "", dayOf(System.currentTimeMillis(), java.time.ZoneId.systemDefault()).minusDays(1), java.time.ZoneId.systemDefault())
            rule.mainClock.autoAdvance = false
            if (t == "light") rule.setContent { FieldTheme { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.ui.graphics.Color(0xffeeeef2)).padding(16.dp)) { HeartNormalCard(s, rows) } } }
            settle(800); shot("$t-heart")
        }
    }
    @Test fun twinAndPlans() {
        start(sample = true, theme = "light")
                tab("Discover")
        for (chip in listOf("Move", "Focus", "Sleep")) {
            rule.onNodeWithText(chip).performClick(); settle(2000)
            repeat(4) { i -> shot("light-plan-$chip-$i"); small() }
            rule.onRoot().performTouchInput { swipeDown(startY = top + 100f, endY = bottom * .9f) }; settle(800)
            rule.onRoot().performTouchInput { swipeDown(startY = top + 100f, endY = bottom * .9f) }; settle(800)
            rule.onRoot().performTouchInput { swipeDown(startY = top + 100f, endY = bottom * .9f) }; settle(800)
        }
    }
    @Test fun light() = tour("light")
    @Test fun dark() = tour("dark")
    @Test fun welcomeLight() { start(sample = false, welcomeDone = false, theme = "light"); shot("light-welcome") }
    @Test fun welcomeDark() { start(sample = false, welcomeDone = false, theme = "dark"); shot("dark-welcome") }
}
