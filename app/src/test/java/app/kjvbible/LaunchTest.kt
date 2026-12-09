package app.kjvbible

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Smoke test: the app starts, loads the Bible and every main screen opens without crashing. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class LaunchTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String, substring: Boolean = false) {
        rule.waitUntil(60_000) {
            rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tap(text: String) {
        val scrollers = rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
        if (rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() && scrollers.isNotEmpty()) {
            rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
        }
        rule.onAllNodesWithText(text).onFirst().performClick()
        rule.waitForIdle()
    }

    @Test
    fun opensEveryMainScreen() {
        waitFor("VERSE OF THE DAY")
        waitFor("Continue reading")

        tap("Read")
        waitFor("In the beginning was the Word", substring = true)

        tap("Search")
        waitFor("Search all 31,102 verses", substring = true)

        tap("Study")
        waitFor("Concordance")
        tap("Concordance")
        waitFor("12,491 words", substring = true)
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Strong's lexicon")
        tap("Strong's lexicon")
        waitFor("love (agape)")
        tap("love (agape)")
        waitFor("Translated in the KJV", substring = true)
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        tap("Cross references")
        waitFor("related passages", substring = true)
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Defending the KJV")
        tap("Defending the KJV")
        waitFor("Why the King James Bible")
        tap("The blood")
        waitFor("\"Through his blood\" removed")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Compare versions")
        tap("Compare versions")
        waitFor("Verse 1")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Ask")
        tap("Ask")
        waitFor("CHOOSE A MODEL")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        tap("Webster's 1828")
        waitFor("KJV words worth looking up")
        tap("Charity")
        waitFor("benevolence", substring = true)
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        tap("Style")
        waitFor("Reading style")
        tap("Font")
        waitFor("JOHN 1", substring = true)
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Reading style")

        tap("Home")
        waitFor("Hebrew & Greek")
        tap("Hebrew & Greek")
        waitFor("Greek · Textus Receptus")
    }
}
