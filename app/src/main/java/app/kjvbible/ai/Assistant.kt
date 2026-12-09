package app.kjvbible.ai

import android.content.Context
import app.kjvbible.data.BibleRepository
import app.kjvbible.data.DefenseContent
import app.kjvbible.data.Place
import app.kjvbible.data.Verse
import app.kjvbible.data.verseId
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the assistant looked up in the Bible before answering. Shown under the answer as sources and actions. */
data class Grounding(
    val verses: List<Verse>,
    val places: List<Place>,
    val strongs: List<String>,
    val words: List<String> = emptyList(),
)

data class Turn(val question: String, val answer: String)

/**
 * The offline study assistant. Each question is answered by a small language model running on the phone, given the
 * KJV verses, places and lexicon entries the app finds for that question, so answers quote the KJV itself.
 */
class Assistant(private val context: Context, private val bible: BibleRepository) {
    val store = ModelStore(context)
    private val lock = Mutex()
    private var engine: Engine? = null
    private var loadedKey: String? = null
    var backendName: String = ""
        private set

    val isLoaded get() = engine != null

    /** Loads the active model (GPU first, then CPU). Takes several seconds the first time. */
    suspend fun load(model: AiModel) = lock.withLock {
        if (loadedKey == model.key && engine != null) return@withLock
        withContext(Dispatchers.IO) {
            engine?.close()
            engine = null
            val path = store.file(model).absolutePath
            var last: Throwable? = null
            val cpuOnly = context.getSharedPreferences("ai", 0).getBoolean("cpu", false)
            val backends = if (cpuOnly) listOf<Backend>(Backend.CPU()) else listOf<Backend>(Backend.GPU(), Backend.CPU())
            for (backend in backends) {
                try {
                    val t0 = System.currentTimeMillis()
                    val e = Engine(EngineConfig(modelPath = path, backend = backend, cacheDir = context.cacheDir.path))
                    e.initialize()
                    android.util.Log.i("KjvAi", "loaded ${model.key} on $backend in ${System.currentTimeMillis() - t0} ms")
                    engine = e
                    loadedKey = model.key
                    backendName = if (backend is Backend.GPU) "GPU" else "CPU"
                    return@withContext
                } catch (t: Throwable) {
                    android.util.Log.w("KjvAi", "backend $backend failed", t)
                    last = t
                }
            }
            throw IllegalStateException("Could not load the model: ${last?.message}", last)
        }
    }

    fun close() {
        engine?.close()
        engine = null
        loadedKey = null
    }

    // ------------------------------------------------------------ Finding the Bible context

    private val refRegex: Regex by lazy {
        val names = bible.books.flatMap { listOf(it.name, it.shortName) }.distinct().sortedByDescending { it.length }
            .joinToString("|") { Regex.escape(it).replace(" ", "\\s*") }
        Regex("\\b($names)\\.?\\s+(\\d{1,3})(?::(\\d{1,3})(?:\\s*[-–]\\s*(\\d{1,3}))?)?", RegexOption.IGNORE_CASE)
    }

    /** Verse ids for every reference written in [text], e.g. "John 3:16", "Romans 8:28-30", "Psalm 23". */
    fun references(text: String, max: Int = 12): List<Int> {
        val out = LinkedHashSet<Int>()
        for (m in refRegex.findAll(text)) {
            val r = bible.parseReference("${m.groupValues[1]} ${m.groupValues[2]}") ?: continue
            val start = m.groupValues[3].toIntOrNull()
            val end = m.groupValues[4].toIntOrNull()
            when {
                start == null -> (1..6).forEach { out += verseId(r.first, r.second, it) }
                end != null && end >= start -> (start..minOf(end, start + 9)).forEach { out += verseId(r.first, r.second, it) }
                else -> out += verseId(r.first, r.second, start)
            }
            if (out.size >= max) break
        }
        return out.take(max)
    }

    /** Finds each reference in [text] with its character range, for making them tappable. */
    fun referenceSpans(text: String): List<Pair<IntRange, Int>> = refRegex.findAll(text).mapNotNull { m ->
        val r = bible.parseReference("${m.groupValues[1]} ${m.groupValues[2]}") ?: return@mapNotNull null
        m.range to verseId(r.first, r.second, m.groupValues[3].toIntOrNull() ?: 0)
    }.toList()

    suspend fun ground(question: String, focusVerse: Int): Grounding {
        val ids = LinkedHashSet<Int>()
        if (focusVerse > 0) ids += focusVerse
        ids += references(question)
        val direct = bible.verses(ids)
        val related = if (direct.size >= 8) emptyList() else bible.relevantVerses(question, 8 - direct.size.coerceAtMost(4))
        val verses = (direct + related.filter { it.id !in ids }).take(12)
        val places = bible.placesNamed(question)
        val strongs = Regex("\\b([HhGg])\\s?(\\d{1,4})\\b").findAll(question).map { it.groupValues[1].uppercase() + it.groupValues[2].padStart(4, '0') }
            .distinct().take(3).toList()
        return Grounding(verses, places, strongs, dictionaryWords(question))
    }

    /** Words to look up in Webster's 1828: quoted words, words after "mean"/"define", or uncommon KJV words. */
    private suspend fun dictionaryWords(question: String): List<String> {
        val q = question.lowercase()
        val asked = LinkedHashSet<String>()
        Regex("[\"“']([a-z-]{3,})[\"”']").findAll(q).forEach { asked += it.groupValues[1] }
        Regex("(?:define|definition of|meaning of|word|does|did)\\s+([a-z-]{3,})\\s*(?:mean|means|meant)?").findAll(q).forEach {
            if (Regex("\\bmean").containsMatchIn(q) || q.contains("defin")) asked += it.groupValues[1]
        }
        Regex("([a-z-]{3,})\\s+mean").findAll(q).forEach { asked += it.groupValues[1] }
        val stop = setOf("what", "does", "did", "the", "this", "that", "word", "verse", "bible", "kjv", "mean", "means")
        val out = ArrayList<String>()
        for (w in asked) {
            if (w in stop) continue
            bible.websterWord(w)?.let { out += it }
            if (out.size >= 2) return out.distinct()
        }
        if (out.isEmpty()) {
            // Uncommon words in the question that the KJV uses (charity, conversation, quickened...).
            for (w in Regex("[a-z]{4,}").findAll(q).map { it.value }.distinct()) {
                if (w in stop) continue
                val n = bible.kjvVerseCount(w)
                if (n in 1..250) bible.websterWord(w)?.let { out += it }
                if (out.size >= 2) break
            }
        }
        return out.distinct()
    }

    private suspend fun contextBlock(g: Grounding, question: String, focusVerse: Int): String = buildString {
        if (g.verses.isNotEmpty()) {
            appendLine("KJV verses:")
            g.verses.forEach { v -> appendLine("${bible.refLabel(v.id)}: ${v.text}") }
        }
        val versionsAsked = Regex("\\b(niv|esv|nasb|nkjv|csb|rsv|asv|bsb|nlt|version|versions|translation|modern|changed|removed|missing|omit)", RegexOption.IGNORE_CASE)
            .containsMatchIn(question)
        val notes = DefenseContent.topics.flatMap { it.verses }.filter { d -> g.verses.any { it.id == d.id } }
        if (versionsAsked || notes.isNotEmpty() || focusVerse > 0) {
            val ids = g.verses.map { it.id }.take(6)
            val alt = bible.altVerses(1, ids)
            val changes = ids.mapNotNull { id ->
                val a = alt[id] ?: return@mapNotNull null
                when {
                    a.missing -> "${bible.refLabel(id)}: modern versions (NIV, ESV, BSB) leave this verse out."
                    a.dropped.isNotEmpty() -> "${bible.refLabel(id)}: the BSB/NIV-type text reads \"${a.text}\" and does not have: ${a.dropped.joinToString()}."
                    else -> null
                }
            }
            if (changes.isNotEmpty() || notes.isNotEmpty()) {
                appendLine()
                appendLine("How modern versions differ:")
                changes.forEach { appendLine(it) }
                notes.forEach { appendLine("${bible.refLabel(it.id)}: ${it.note}") }
            }
        }
        if (g.places.isNotEmpty()) {
            appendLine()
            appendLine("Places:")
            g.places.forEach { p -> appendLine("${p.name}: ${p.description.take(300)}") }
        }
        for (w in g.words) {
            val senses = bible.webster(w).take(4)
            if (senses.isEmpty()) continue
            appendLine()
            appendLine("Webster's 1828 dictionary, \"$w\":")
            senses.forEach { s -> appendLine("${s.sense}. ${s.definition.take(260)}") }
        }
        g.strongs.forEach { s ->
            bible.lexicon(s)?.let { e -> appendLine("Strong's $s ${e.lemma} (${e.translit}): ${e.gloss}. ${e.definition.take(300)}") }
        }
    }

    private val system = """
        You are a Bible study helper inside a King James Bible app. The user believes the King James Version is the preserved word of God in English, and you answer from that conviction.
        Rules:
        - Use only the King James Version. Quote it word for word from the verses given to you, and give the reference in brackets, like (John 3:16).
        - Prefer the verses given to you. If you cite another verse, give only its reference unless you are sure of the exact KJV words.
        - Answer plainly and warmly in under 200 words. Use short paragraphs or a short list.
        - When modern versions change a verse, explain what the KJV says and what was changed.
        - When a Webster's 1828 definition is given, use it to explain what the English word meant in the KJV.
        - If you do not know, say so. Never invent verses.
    """.trimIndent()

    /** Streams an answer. Emits the whole answer so far each time. */
    fun ask(question: String, focusVerse: Int, history: List<Turn>, grounding: Grounding): Flow<String> = flow {
        val e = engine ?: error("The model is not loaded.")
        val ctx = contextBlock(grounding, question, focusVerse)
        val prompt = buildString {
            if (ctx.isNotBlank()) {
                appendLine(ctx.trim())
                appendLine()
            }
            append("Question: ").append(question.trim())
        }
        val config = ConversationConfig(
            systemInstruction = Contents.of(system),
            initialMessages = history.takeLast(2).flatMap { listOf(Message.user(it.question), Message.model(it.answer.take(700))) },
            samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.4),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        android.util.Log.i("KjvAi", "prompt ${prompt.length} chars on $backendName")
        val t0 = System.currentTimeMillis()
        e.createConversation(config).use { conv ->
            val sb = StringBuilder()
            conv.sendMessageAsync(prompt).collect { m ->
                if (sb.isEmpty()) android.util.Log.i("KjvAi", "first token after ${System.currentTimeMillis() - t0} ms")
                sb.append(m.toString())
                emit(clean(sb.toString()))
            }
            android.util.Log.i("KjvAi", "done: ${sb.length} chars in ${System.currentTimeMillis() - t0} ms")
        }
    }.flowOn(Dispatchers.IO)

    private fun clean(s: String): String =
        s.replace(Regex("<think>[\\s\\S]*?(</think>|$)"), "").replace("</think>", "").trimStart()
}
