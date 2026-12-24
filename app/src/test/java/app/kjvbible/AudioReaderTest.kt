package app.kjvbible

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
import app.kjvbible.audio.Voice
import app.kjvbible.data.VerseLayout
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The audio reader downloads a chapter, follows it verse by verse and says so when a chapter isn't recorded. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AudioReaderTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var server: ServerSocket
    private val requests = ArrayList<String>()
    private val usualHome = Recording.home

    /** Silence: MP3 frames of 72 bytes and 72 milliseconds (8 kbit/s). */
    private fun sound(verses: Int): ByteArray {
        val frame = ByteArray(72).also { byteArrayOf(-1, -29, 24, -60).copyInto(it) }
        val out = ByteArray((verses * 8 + 5) * 1000 / 72 * 72)
        for (i in out.indices) out[i] = frame[i % 72]
        return out
    }

    // John 3 and 4, with a verse every 8 seconds.
    private val index = listOf(3 to 36, 4 to 54).joinToString(",", "{\"voice\":\"test\",\"chapters\":{", "}}") { (c, n) ->
        "\"43-$c\":{\"bytes\":${sound(n).size},\"seconds\":${n * 8 + 4.5},\"verses\":[${(0 until n).joinToString(",") { "${it * 8 + 3}.5" }}]}"
    }

    // The same chapter from another voice, which reads the first verse later.
    private val george = "{\"voice\":\"test\",\"chapters\":{\"43-3\":{\"bytes\":${sound(36).size + sound(1).size},\"seconds\":300.0," +
        "\"verses\":[${(0 until 36).joinToString(",") { "${it * 8 + 5}.5" }}]}}}"

    @Before
    fun serve() {
        // Robolectric can't run the background service; the player itself works without it.
        val app = ApplicationProvider.getApplicationContext<BibleApp>()
        shadowOf(app).declareComponentUnbindable(ComponentName(app, NarrationService::class.java))
        server = ServerSocket(0)
        Recording.home = "http://127.0.0.1:${server.localPort}"
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                s.use {
                    val path = it.getInputStream().bufferedReader().readLine()?.split(" ")?.get(1) ?: return@use
                    synchronized(requests) { requests += path }
                    val body = when (path) {
                        "/audio-george-nt/index.json" -> george.toByteArray()
                        "/audio-george-nt/43-003.mp3" -> sound(36) + sound(1)
                        "/audio-heart-nt/index.json" -> index.toByteArray()
                        "/audio-heart-nt/43-003.mp3" -> sound(36)
                        "/audio-heart-nt/43-004.mp3" -> sound(54)
                        else -> null
                    }
                    val head = if (body == null) "404 Not Found" else "200 OK"
                    it.getOutputStream().run {
                        write("HTTP/1.1 $head\r\nContent-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray())
                        body?.let { b -> write(b) }
                        flush()
                    }
                }
            }
        }
    }

    @After
    fun close() {
        server.close()
        Recording.home = usualHome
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
            val view = it.window.decorView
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
        // The next chapter is fetched ahead of time; the one after it isn't recorded.
        rule.waitUntil(20_000) { synchronized(requests) { "/audio-heart-nt/43-004.mp3" in requests } }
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
}
