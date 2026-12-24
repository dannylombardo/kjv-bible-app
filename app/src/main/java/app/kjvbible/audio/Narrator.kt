package app.kjvbible.audio

import android.content.Context
import java.io.File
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

/** A chapter handed to the platform's player. */
data class Track(val key: Int, val file: File, val title: String)

/**
 * The audio reader. Each chapter is downloaded the first time it is played and kept, so it plays offline afterwards;
 * the next chapter is fetched while one is playing, so reading carries on without a gap.
 * The sound itself is played by AudioEngine, which each platform has its own version of. Used on the main thread only.
 */
class Narrator(context: Context, private val label: (book: Int, chapter: Int) -> String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = context.getSharedPreferences("audio", Context.MODE_PRIVATE)
    private val home = File(context.filesDir, "audio")
    internal val engine = AudioEngine(context)

    private val _state = MutableStateFlow<Narration?>(null)
    val state: StateFlow<Narration?> = _state.asStateFlow()

    private val _speed = MutableStateFlow(tidy(prefs.getString("speed", null)?.toFloatOrNull() ?: 1f))
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _voice = MutableStateFlow(Voice.of(prefs.getString("voice", null)))
    val voice: StateFlow<Voice> = _voice.asStateFlow()

    /** Each voice keeps its chapters in a folder of its own. */
    private val dir get() = File(home, _voice.value.key).apply { mkdirs() }

    private val downloads = Mutex()
    private var chapters: Map<Int, ChapterAudio> = emptyMap()
    private var indexed = false
    private var current: ChapterAudio? = null
    private var queued: ChapterAudio? = null
    private var loading: Job? = null
    private var prefetch: Job? = null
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
        halt()
        _state.value = Narration(book, chapter, Narration.Phase.LOADING)
        loading = scope.launch {
            val problem = loadIndex()
            val audio = chapters[book * 1000 + chapter]
            if (audio == null) {
                fail(problem ?: "${_voice.value.title} hasn't recorded ${label(book, chapter)} yet.")
            } else {
                fetchAndStart(audio, audio.startOf(verse))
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
        _voice.value = value
        prefs.edit().putString("voice", value.key).apply()
        chapters = emptyMap()
        indexed = false
        if (s != null) play(s.book, s.chapter, s.verse, paused = s.phase == Narration.Phase.PAUSED)
    }

    fun stop() {
        halt()
        _state.value = null
    }

    private fun halt() {
        loading?.cancel()
        prefetch?.cancel()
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
        _state.value = Narration(audio.book, audio.chapter, Narration.Phase.LOADING)
        loading = scope.launch { fetchAndStart(audio, at) }
    }

    private suspend fun fetchAndStart(audio: ChapterAudio, at: Double) {
        try {
            val track = fetch(audio)
            engine.load(track, at, _speed.value)
            started(audio, at)
        } catch (e: IOException) {
            fail(OFFLINE)
        }
    }

    private fun started(audio: ChapterAudio, at: Double) {
        current = audio
        queued = null
        _state.value = Narration(audio.book, audio.chapter, Narration.Phase.PLAYING, audio.verseAt(at), at, audio.seconds)
        follow()
        prefetch?.cancel()
        val next = after(audio) ?: return
        prefetch = scope.launch {
            // Reading on without a connection simply stops at the end of the last chapter that is here.
            val track = try { fetch(next) } catch (e: IOException) { return@launch }
            queued = next
            engine.setNext(track)
        }
    }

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

    private fun after(a: ChapterAudio) = chapters[a.key + 1] ?: (a.book + 1).takeIf { it <= 66 && a.isLast() }?.let { chapters[it * 1000 + 1] }
    private fun before(a: ChapterAudio) =
        if (a.chapter > 1) chapters[a.key - 1] else chapters.values.filter { it.book == a.book - 1 }.maxByOrNull { it.chapter }?.takeIf { it.isLast() }

    private fun ChapterAudio.isLast() = chapter == CHAPTERS[book - 1]

    /** One download at a time: a chapter being fetched ahead may be asked for before it has arrived. */
    private suspend fun fetch(audio: ChapterAudio): Track = downloads.withLock {
        val file = File(dir, audio.fileName)
        val url = Recording.url(_voice.value, audio)
        // A chapter that was recorded again has a different size.
        if (file.length() != audio.bytes) {
            withContext(Dispatchers.IO) { download(url, file) }
            if (file.length() != audio.bytes) {
                file.delete()
                throw IOException("${audio.fileName} arrived incomplete")
            }
        }
        Track(audio.key, file, label(audio.book, audio.chapter))
    }

    /** Reads the list of recorded chapters: from the web once per run, or the last copy when offline. */
    private suspend fun loadIndex(): String? {
        if (indexed) return null
        var reached = 0
        val (voice, folder) = _voice.value to dir
        val all = withContext(Dispatchers.IO) {
            Recording.testaments.flatMap { t ->
                val file = File(folder, "$t.json")
                try {
                    if (download(Recording.indexUrl(voice, t), file)) reached++
                } catch (e: IOException) {
                    // Offline: the copy from last time is still there.
                }
                if (file.exists()) Recording.parse(file.readBytes().decodeToString()) else emptyList()
            }
        }
        chapters = all.associateBy { it.key }
        indexed = reached > 0
        return if (reached == 0 && all.isEmpty()) OFFLINE else null
    }

    companion object {
        const val SLOWEST = 0.5f
        const val FASTEST = 2f

        /** Speeds go in tenths. */
        fun tidy(speed: Float) = (speed.coerceIn(SLOWEST, FASTEST) * 10).roundToInt() / 10f

        private const val OFFLINE = "Couldn't download the audio. Check your connection and try again."

        /** How many chapters each book has, to know when a book ends. */
        private val CHAPTERS = intArrayOf(
            50, 40, 27, 36, 34, 24, 21, 4, 31, 24, 22, 25, 29, 36, 10, 13, 10, 42, 150, 31, 12, 8, 66, 52, 5, 48, 12, 14, 3, 9, 1, 4, 7,
            3, 3, 3, 2, 14, 4, 28, 16, 24, 21, 28, 16, 16, 13, 6, 6, 4, 4, 5, 3, 6, 4, 3, 1, 13, 5, 5, 3, 5, 1, 1, 1, 22,
        )
    }
}
