package app.kjvbible

import android.app.DownloadManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.kjvbible.audio.Narration
import app.kjvbible.audio.NarrationService
import app.kjvbible.audio.Narrator
import app.kjvbible.audio.Recording
import app.kjvbible.audio.BadArchive
import app.kjvbible.audio.Voice
import app.kjvbible.data.VerseLayout
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** The audio reader downloads a voice, plays it, follows it verse by verse and says so when a chapter isn't recorded. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AudioReaderTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>
    private val folder get() = ApplicationProvider.getApplicationContext<BibleApp>().getExternalFilesDir(null)!!.resolve("voices")

    /** Silence with a verse every 8 seconds, starting at [first]. */
    private fun chapter(voice: String, chapter: Int, verses: Int, first: Double): String {
        val sound = javaClass.getResource("/silence.webm")!!.readBytes()
        folder.resolve(voice).apply { mkdirs() }.resolve("43-00$chapter.webm").writeBytes(sound)
        return "\"43-$chapter\":{\"seconds\":${verses * 8 + 12.0},\"verses\":[${(0 until verses).joinToString(",") { "${it * 8 + first}" }}]}"
    }

    private fun list(voice: String, vararg chapters: String) =
        folder.resolve("$voice/index.json").writeText(chapters.joinToString(",", "{\"chapters\":{", "}}"))

    @Before
    fun record() {
        // Robolectric can't run the background service; the player itself works without it.
        val app = ApplicationProvider.getApplicationContext<BibleApp>()
        shadowOf(app).declareComponentUnbindable(ComponentName(app, NarrationService::class.java))
        list("heart", chapter("heart", 3, 36, 3.5), chapter("heart", 4, 54, 3.5))
        list("george", chapter("george", 3, 36, 5.5))
    }

    @After
    fun close() {
        folder.deleteRecursively()
    }

    private fun open(chapter: Int) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra("route", "read/43/$chapter")
        scenario = ActivityScenario.launch(intent)
        rule.waitUntil(60_000) { rule.onAllNodesWithText("JOHN").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun onNarrator(block: (Narrator) -> Unit) = scenario.onActivity { block((it.application as BibleApp).narrator) }

    private fun state(): Narration? {
        var s: Narration? = null
        onNarrator { s = it.state.value }
        return s
    }

    private fun shot(name: String) {
        val folder = System.getenv("READER_SHOTS") ?: return
        rule.waitForIdle()
        scenario.onActivity {
            // A sheet is a window of its own.
            val view = ShadowDialog.getLatestDialog()?.takeIf { d -> d.isShowing }?.window?.decorView ?: it.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            File(folder, "$name.png").outputStream().use { out -> image.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }

    @Test
    fun readsAChapter() {
        open(3)
        rule.onNodeWithContentDescription("Listen to this chapter").performClick()
        rule.waitUntil(20_000) { (state()?.length ?: 0.0) > 0 }
        assertEquals(1, state()?.verse)
        onNarrator { it.seek(8 * 15 + 4.0) }
        assertEquals(16, state()?.verse)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Verse 16", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_500)
        shot("audio-john3")
        onNarrator { it.step(1) }
        assertEquals(17, state()?.verse)
        onNarrator { it.skip(1) }
        rule.waitUntil(20_000) { state()?.let { it.chapter == 4 && it.length > 0 } == true }
        rule.waitUntil(20_000) { rule.onAllNodesWithText("John 4").fetchSemanticsNodes().size >= 2 }
        shot("audio-john4")
        rule.onNodeWithContentDescription("Stop reading aloud").performClick()
        assertEquals(null, state())
    }

    @Test
    fun followsInParagraphsToo() {
        open(3)
        onNarrator { (ApplicationProvider.getApplicationContext<BibleApp>()).updateReader { it.copy(layout = VerseLayout.PARAGRAPH) } }
        onNarrator { it.play(43, 3, 30) }
        rule.waitUntil(20_000) { state()?.verse == 30 }
        rule.mainClock.advanceTimeBy(1_500)
        shot("audio-paragraphs")
        rule.onNodeWithText("He must increase", substring = true).performTouchInput { longClick(center) }
        rule.mainClock.advanceTimeBy(1_500)
        shot("audio-paragraphs-selected")
    }

    @Test
    fun changesTheVoiceAndTheSpeed() {
        open(3)
        onNarrator { it.play(43, 3, 16) }
        rule.waitUntil(20_000) { state()?.let { it.verse == 16 && it.playing } == true }
        rule.onNodeWithContentDescription("Voice and speed: Heart, 1×").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Man, British").fetchSemanticsNodes().isNotEmpty() }
        repeat(2) { rule.onNodeWithContentDescription("Slower").performClick() }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Heart 0.8×").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("George").performClick()
        // It carries on from the same verse, in the other recording.
        rule.waitUntil(20_000) { state()?.let { it.length == 300.0 && it.verse == 16 && it.at >= 125.5 } == true }
        rule.mainClock.advanceTimeBy(1_500)
        shot("audio-voices")
        onNarrator {
            assertEquals(0.8f, it.speed.value)
            it.setSpeed(0.1f)
            assertEquals(Narrator.SLOWEST, it.speed.value)
        }
        // The choice is remembered.
        assertEquals(Voice.GEORGE, Narrator(ApplicationProvider.getApplicationContext()) { _, _ -> "" }.voice.value)
    }

    @Test
    fun saysWhenAChapterIsNotRecorded() {
        open(9)
        rule.onNodeWithContentDescription("Listen to this chapter").performClick()
        rule.waitUntil(20_000) { state()?.phase == Narration.Phase.FAILED }
        assertEquals("Heart hasn't recorded John 9 yet.", state()?.problem)
        shot("audio-missing")
    }

    /** What tools/release/publish-voices.sh makes, with only John 3 in it. */
    private fun pack(voice: String): ByteArray {
        val files = folder.resolve(voice).list()!!.sorted() // index.json is last
        val tar = ProcessBuilder(listOf("tar", "--format=ustar", "-C", folder.resolve(voice).path, "-cf", "-") + files).start()
        return tar.inputStream.readBytes().also { folder.resolve(voice).deleteRecursively() }
    }

    @Test
    fun offersVoicesToDownload() {
        val george = pack("george")
        folder.resolve("heart").deleteRecursively()
        open(3)
        rule.onNodeWithContentDescription("Listen to this chapter").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Hear the whole Bible", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(null, state())
        rule.mainClock.advanceTimeBy(1_500)
        shot("audio-download")

        val manager = shadowOf(ApplicationProvider.getApplicationContext<BibleApp>().getSystemService(DownloadManager::class.java))
        rule.onNodeWithContentDescription("Download George", substring = true).performClick()
        rule.waitUntil(5_000) { manager.requestCount == 1 }
        val request = shadowOf(manager.getRequest(0))
        assertEquals(Voice.GEORGE.download.url, request.uri.toString())
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Cancel").fetchSemanticsNodes().isNotEmpty() }
        shot("audio-downloading")

        File(request.destination.path!!).writeBytes(george)
        request.status = DownloadManager.STATUS_SUCCESSFUL
        rule.waitUntil(20_000) { rule.onAllNodesWithContentDescription("Delete George").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(false, File(request.destination.path!!).exists())
        onNarrator {
            assertEquals(Voice.GEORGE, it.voice.value)
            it.choosing.value = false
            it.play(43, 3, 16)
        }
        rule.waitUntil(20_000) { state()?.let { it.verse == 16 && it.at >= 125.5 } == true }

        // Deleting the only voice stops the reading, and Listen offers them again.
        onNarrator { it.delete(Voice.GEORGE) }
        assertEquals(null, state())
        onNarrator {
            it.play(43, 3)
            assertEquals(true, it.choosing.value)
        }
    }

    @Test
    fun noticesADamagedDownload() {
        val whole = pack("heart")
        val to = folder.resolve("part").apply { mkdirs() }
        Recording.unpack(whole.inputStream(), to)
        assertEquals(listOf("43-003.webm", "43-004.webm", "index.json"), to.list()!!.sorted())
        assertArrayEquals(javaClass.getResource("/silence.webm")!!.readBytes(), to.resolve("43-004.webm").readBytes())
        for (cut in listOf(0, 100, whole.size / 3, whole.size / 2)) {
            assertThrows(BadArchive::class.java) { Recording.unpack(whole.copyOf(cut).inputStream(), to) }
        }
        assertThrows(BadArchive::class.java) { Recording.unpack("<html>Not found</html>".repeat(100).byteInputStream(), to) }
    }
}
