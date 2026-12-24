package app.kjvbible

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.WindowInsets
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The reader's bars slide away while you scroll into a chapter and come back when you scroll up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderBarsTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>

    private fun open(book: Int, chapter: Int, heading: String) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra("route", "read/$book/$chapter")
        scenario = ActivityScenario.launch(intent)
        rule.waitUntil(60_000) { rule.onAllNodesWithText(heading).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun barShown() = rule.onAllNodesWithContentDescription("Map of this chapter").fetchSemanticsNodes().isNotEmpty()

    private fun statusBarShown(): Boolean {
        var shown = false
        scenario.onActivity { shown = it.window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.statusBars()) }
        return shown
    }

    /** Set READER_SHOTS to a folder to save pictures there. */
    private fun shot(name: String) {
        val folder = System.getenv("READER_SHOTS") ?: return
        scenario.onActivity {
            val view = it.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            File(folder, "$name.png").outputStream().use { out -> image.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }

    private fun drag(from: Float, to: Float) {
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { swipe(center.copy(y = height * from), center.copy(y = height * to), 900) }
        rule.waitForIdle()
    }

    @Test
    fun barsFollowScrolling() {
        open(43, 3, "JOHN")
        assertEquals(true, barShown())
        shot("john3")
        drag(0.7f, 0.4f)
        assertEquals("after scrolling down", false, barShown())
        assertEquals("status bar after scrolling down", false, statusBarShown())
        shot("john3-scrolled")
        drag(0.4f, 0.55f)
        assertEquals("after scrolling back up", true, barShown())
        assertEquals("status bar after scrolling back up", true, statusBarShown())
    }

    @Test
    fun aChapterThatFitsKeepsItsBars() {
        open(19, 117, "PSALMS")
        drag(0.7f, 0.4f)
        assertEquals(true, barShown())
        shot("psalm117")
    }

    @Test
    fun theLongestChapterOpens() {
        open(19, 119, "PSALMS")
        shot("psalm119")
    }
}
