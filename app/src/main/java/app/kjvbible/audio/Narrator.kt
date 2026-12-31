package app.kjvbible.audio

import android.content.Context
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What the audio reader is doing. */
data class Narration(
    val book: Int,
    val chapter: Int,
    val phase: Phase,
    /** The verse being read, or 0 before the sound starts. */
    val verse: Int = 0,
    val at: Double = 0.0,
    val length: Double = 0.0,
    val problem: String? = null,
) {
    enum class Phase { LOADING, PLAYING, PAUSED, FAILED }

    val playing get() = phase == Phase.PLAYING
    fun isAt(b: Int, c: Int) = b == book && c == chapter
}

/** A chapter handed to the platform's player; [path] is its file. */
data class Track(val key: Int, val path: String, val title: String)

/**
 * The audio reader. It plays the voices that have been downloaded (see VoiceStore); the next chapter is lined up while one is playing, so reading
 * carries on without a gap. The sound itself is played by AudioEngine, which each platform has its own version of. Used on the main thread only.
 */
class Narrator(context: Context, private val label: (book: Int, chapter: Int) -> String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = context.getSharedPreferences("audio", Context.MODE_PRIVATE)
    internal val engine = AudioEngine(context)
    val voices = VoiceStore(context)

    private val _state = MutableStateFlow<Narration?>(null)
    val state: StateFlow<Narration?> = _state.asStateFlow()

    private val _speed = MutableStateFlow(tidy(prefs.getString("speed", null)?.toFloatOrNull() ?: 1f))
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _voice = MutableStateFlow(Voice.of(prefs.getString("voice", null)))
    val voice: StateFlow<Voice> = _voice.asStateFlow()

    /** Whether the list of voices is open. It opens by itself when there is nothing to read with yet. */
    val choosing = MutableStateFlow(false)

    /** The chosen voice's chapters, or null until they are needed. */
    private var chapters: Map<Int, ChapterAudio>? = null
    private var current: ChapterAudio? = null
    private var queued: ChapterAudio? = null
    private var loading: Job? = null
    private var ticker: Job? = null

    init {
        engine.onPlaying = { playing ->
            val s = _state.value
            if (s != null && s.phase != Narration.Phase.LOADING && s.phase != Narration.Phase.FAILED) {
                _state.value = s.copy(phase = if (playing) Narration.Phase.PLAYING else Narration.Phase.PAUSED)
                if (playing) follow() else ticker?.cancel()
            }
        }
        engine.onAdvanced = {
            queued?.let { started(it, 0.0) }
        }
        engine.onEnded = {
            val next = current?.let { after(it) }
            if (next != null) start(next, 0.0) else stop()
        }
        engine.onSkip = { by -> skip(by) }
        voices.onReady = { if (!voices.isReady(_voice.value)) setVoice(it) }
        engine.onFailed = { fail("This chapter's audio couldn't be played.") }
    }

    /** Reads a chapter aloud, from a verse if one is given. */
    fun play(book: Int, chapter: Int, verse: Int = 0, paused: Boolean = false) {
        val s = _state.value
        val here = current
        if (s != null && here != null && s.isAt(book, chapter) && s.phase in setOf(Narration.Phase.PLAYING, Narration.Phase.PAUSED)) {
            if (verse > 0) seek(here.startOf(verse))
            engine.play()
            return
        }
        if (!voices.isReady(_voice.value)) {
            val other = Voice.entries.firstOrNull { voices.isReady(it) }
            if (other == null) {
                stop()
                choosing.value = true
                return
            }
            choose(other)
        }
        halt()
        _state.value = Narration(book, chapter, Narration.Phase.LOADING)
        loading = scope.launch {
            val all = chapters ?: load(_voice.value).also { chapters = it }
            val audio = all[book * 1000 + chapter]
            if (audio == null) {
                fail("${_voice.value.title} hasn't recorded ${label(book, chapter)} yet.")
            } else {
                start(audio, audio.startOf(verse))
                if (paused) engine.pause()
            }
        }
    }

    fun toggle() {
        val s = _state.value ?: return
        when (s.phase) {
            Narration.Phase.PLAYING -> engine.pause()
            Narration.Phase.PAUSED -> engine.play()
            Narration.Phase.FAILED -> play(s.book, s.chapter)
            Narration.Phase.LOADING -> stop()
        }
    }

    fun seek(to: Double) {
        val s = _state.value ?: return
        val here = current ?: return
        val at = to.coerceIn(0.0, maxOf(0.0, here.seconds - 0.2))
        engine.seek(at)
        _state.value = s.copy(at = at, verse = here.verseAt(at))
    }

    /** One verse back or forward. Going back restarts the verse first, once it is well under way. */
    fun step(by: Int) {
        val here = current ?: return
        val at = engine.position
        val verse = here.verseAt(at)
        val target = if (by < 0 && at - here.startOf(verse) > 2.0) verse else verse + by
        when {
            target < 1 -> seek(0.0)
            target > here.verses.size -> skip(1)
            else -> seek(here.startOf(target))
        }
    }

    /** One chapter back or forward. */
    fun skip(by: Int) {
        val here = current ?: return
        if (by < 0 && engine.position > 5) return seek(0.0)
        val target = if (by > 0) after(here) else before(here)
        if (target != null) start(target, 0.0) else if (by < 0) seek(0.0)
    }

    /** Faster or slower; the players keep the pitch of the voice as it is. */
    fun setSpeed(value: Float) {
        val speed = tidy(value)
        _speed.value = speed
        prefs.edit().putString("speed", speed.toString()).apply()
        engine.setSpeed(speed)
    }

    /** Changes the reader. A chapter being read carries on from the start of the same verse. */
    fun setVoice(value: Voice) {
        if (value == _voice.value) return
        val s = _state.value
        halt()
        choose(value)
        if (s != null) play(s.book, s.chapter, s.verse, paused = s.phase == Narration.Phase.PAUSED)
    }

    private fun choose(value: Voice) {
        _voice.value = value
        prefs.edit().putString("voice", value.key).apply()
        chapters = null
    }

    /** Deletes a downloaded voice. If it was the chosen one, another takes its place. */
    fun delete(value: Voice) {
        if (value == _voice.value) stop()
        voices.delete(value)
        if (value == _voice.value) {
            chapters = null
            Voice.entries.firstOrNull { voices.isReady(it) }?.let { choose(it) }
        }
    }

    fun stop() {
        halt()
        _state.value = null
    }

    private fun halt() {
        loading?.cancel()
        ticker?.cancel()
        engine.stop()
        current = null
        queued = null
    }

    private fun fail(problem: String) {
        val s = _state.value ?: return
        halt()
        _state.value = s.copy(phase = Narration.Phase.FAILED, problem = problem)
    }

    private fun start(audio: ChapterAudio, at: Double) {
        halt()
        engine.load(track(audio), at, _speed.value)
        started(audio, at)
    }

    private fun started(audio: ChapterAudio, at: Double) {
        current = audio
        _state.value = Narration(audio.book, audio.chapter, Narration.Phase.PLAYING, audio.verseAt(at), at, audio.seconds)
        follow()
        queued = after(audio)?.also { engine.setNext(track(it)) }
    }

    private fun track(a: ChapterAudio) = Track(a.key, voices.folder(_voice.value).resolve(a.fileName).path, label(a.book, a.chapter))

    private fun follow() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val s = _state.value
                val here = current
                if (s != null && here != null && s.playing) {
                    val at = engine.position
                    _state.value = s.copy(at = at, verse = here.verseAt(at))
                }
                delay(200)
            }
        }
    }

    private fun after(a: ChapterAudio) = chapters?.get(a.key + 1) ?: (a.book + 1).takeIf { it <= 66 && a.isLast() }?.let { chapters?.get(it * 1000 + 1) }
    private fun before(a: ChapterAudio) =
        if (a.chapter > 1) chapters?.get(a.key - 1) else chapters?.values?.filter { it.book == a.book - 1 }?.maxByOrNull { it.chapter }?.takeIf { it.isLast() }

    private fun ChapterAudio.isLast() = chapter == CHAPTERS[book - 1]

    /** Reads the list of a voice's chapters. */
    private suspend fun load(voice: Voice): Map<Int, ChapterAudio> = withContext(Dispatchers.IO) {
        try {
            Recording.parse(voices.folder(voice).resolve(Recording.INDEX).readText()).associateBy { it.key }
        } catch (e: IOException) {
            emptyMap()
        }
    }

    companion object {
        const val SLOWEST = 0.5f
        const val FASTEST = 2f

        /** Speeds go in tenths. */
        fun tidy(speed: Float) = (speed.coerceIn(SLOWEST, FASTEST) * 10).roundToInt() / 10f

        /** How many chapters each book has, to know when a book ends. */
        private val CHAPTERS = intArrayOf(
            50, 40, 27, 36, 34, 24, 21, 4, 31, 24, 22, 25, 29, 36, 10, 13, 10, 42, 150, 31, 12, 8, 66, 52, 5, 48, 12, 14, 3, 9, 1, 4, 7,
            3, 3, 3, 2, 14, 4, 28, 16, 24, 21, 28, 16, 16, 13, 6, 6, 4, 4, 5, 3, 6, 4, 3, 1, 13, 5, 5, 3, 5, 1, 1, 1, 22,
        )
    }
}
