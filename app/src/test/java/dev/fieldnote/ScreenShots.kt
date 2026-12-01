package dev.fieldnote

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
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
    @get:Rule val rule = createComposeRule()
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
        File(out, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun start(sample: Boolean, welcomeDone: Boolean = true) {
        c.prefs().edit().clear().putBoolean("welcome", welcomeDone).putBoolean("sampleHistoryEnabled", sample)
            .putString("goal", "Understand my tired days").putString("profileName", "Nasir").commit()
        rule.mainClock.autoAdvance = false
        rule.setContent { FieldTheme { Fieldnote(0) {} } }
        settle(2500)
    }

    private fun tab(name: String) { rule.onNodeWithContentDescription(name).performClick(); settle(2500) }

    @Test fun today() { start(sample = true); shot("today") }
}
