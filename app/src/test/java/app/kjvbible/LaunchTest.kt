package app.kjvbible

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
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
        try {
            rule.waitUntil(60_000) {
                rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            val texts = rule.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { root ->
                fun walk(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
                    (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + n.children.flatMap { walk(it) }
                walk(root)
            }
            throw AssertionError("\"$text\" never appeared. On screen: ${texts.take(60)}", e)
        }
    }

    private fun tap(text: String) {
        // Items below the fold of a lazy list are not composed yet, so a short wait then scroll to them.
        runCatching { rule.waitUntil(8_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() } }
        // Scroll only when the item is missing or near the bottom edge (a grid composes items just past it).
        val height = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size.height
        val node = rule.onAllNodesWithText(text).fetchSemanticsNodes().firstOrNull()
        fun scrollable(n: androidx.compose.ui.semantics.SemanticsNode?): Boolean =
            n != null && (n.config.contains(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) || scrollable(n.parent))
        if (node == null || (node.boundsInRoot.bottom > height * 0.82f && scrollable(node.parent))) {
            val count = rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
            for (i in 0 until count) {
                if (runCatching { rule.onAllNodes(hasScrollAction())[i].performScrollToNode(hasText(text)) }.isSuccess) break
            }
            rule.waitForIdle()
        }
        // Click through semantics so an item partly under the navigation bar still gets the click.
        waitFor(text)
        val target = rule.onAllNodesWithText(text).onFirst()
        if (runCatching { target.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) }.isFailure) target.performClick()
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
        waitFor("Concordance")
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

    private fun back() {
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun readingPlansAndNotes() {
        waitFor("VERSE OF THE DAY")
        tap("Reading plans")
        waitFor("Bible in a Year")
        tap("Bible in a Year")
        waitFor("Start")
        tap("Start")
        waitFor("Mark day 1 read")
        waitFor("Genesis 1–3")
        tap("Mark day 1 read")
        waitFor("Mark day 2 read")
        back()
        waitFor("Your plans")
        tap("Make your own plan")
        waitFor("Start plan")
        tap("New Testament")
        waitFor("260 chapters over 260 days", substring = true)
        tap("90 days")
        waitFor("260 chapters over 90 days", substring = true)
        tap("Start plan")
        waitFor("Mark day 1 read")
        back()
        back()

        waitFor("TODAY'S READING")
        tap("Notes")
        tap("Write a note")
        waitFor("Title")
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Prayer list")
        rule.waitForIdle()
        back()
        waitFor("Prayer list")
    }

    @Test
    fun timeline() {
        waitFor("VERSE OF THE DAY")
        tap("Timeline")
        waitFor("Bible timeline")
        waitFor("United Kingdom")
        tap("Kings & prophets")
        waitFor("Saul")
        tap("Books")
        waitFor("When written")
        tap("Genesis")
        waitFor("Moses")
        back()
        back()
        waitFor("Bible atlas")
    }
}
