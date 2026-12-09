package app.kjvbible.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Read-only access to the bundled Bible database (KJV, interlinear words, lexicon, places). */
class BibleRepository(private val context: Context) {
    private val mutex = Mutex()

    @Volatile
    private var database: SQLiteDatabase? = null

    @Volatile
    var books: List<Book> = emptyList()
        private set

    @Volatile
    var chapters: List<ChapterRef> = emptyList()
        private set

    private val chapterIndex = HashMap<Int, Int>()

    suspend fun db(): SQLiteDatabase = database ?: mutex.withLock {
        database ?: withContext(Dispatchers.IO) { open() }.also { database = it }
    }

    private fun open(): SQLiteDatabase {
        val stamp = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val name = "bible_$stamp.db"
        val file = context.getDatabasePath(name)
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            context.databaseList()
                .filter { it.startsWith("bible_") && it != name }
                .forEach { context.deleteDatabase(it) }
            val tmp = File(file.path + ".tmp")
            GZIPInputStream(context.assets.open("bible.dat").buffered(1 shl 16), 1 shl 16).use { input ->
                tmp.outputStream().buffered(1 shl 16).use { input.copyTo(it, 1 shl 16) }
            }
            tmp.renameTo(file)
        }
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        val list = ArrayList<Book>(66)
        db.rawQuery("SELECT id,name,short_name,testament,chapters FROM books ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                list += Book(c.getInt(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4))
            }
        }
        books = list
        val refs = ArrayList<ChapterRef>(1189)
        list.forEach { b ->
            for (ch in 1..b.chapters) {
                chapterIndex[b.id * 1000 + ch] = refs.size
                refs += ChapterRef(b.id, ch)
            }
        }
        chapters = refs
        return db
    }

    /** Ensures the database is extracted and loaded. */
    suspend fun warmUp() {
        db()
    }

    fun book(id: Int): Book? = books.getOrNull(id - 1)

    fun chapterIndexOf(book: Int, chapter: Int): Int = chapterIndex[book * 1000 + chapter] ?: 0

    fun refLabel(book: Int, chapter: Int, verse: Int? = null): String {
        val name = book(book)?.name ?: "?"
        return if (verse == null) "$name $chapter" else "$name $chapter:$verse"
    }

    fun refLabel(verseId: Int) = refLabel(bookOf(verseId), chapterOf(verseId), verseOf(verseId).takeIf { it > 0 })

    /** Bookmarked verses in the given order. A verse number of 0 is a whole-chapter bookmark, shown with its first verse. */
    suspend fun bookmarkVerses(ids: List<Int>): List<Verse> {
        val found = verses(ids.map { if (verseOf(it) == 0) it + 1 else it }).associateBy { it.id }
        return ids.mapNotNull { id ->
            if (verseOf(id) == 0) found[id + 1]?.copy(verse = 0) else found[id]
        }
    }

    // ------------------------------------------------------------ Timeline and journeys

    @Volatile
    private var timelineCache: List<TimelineItem>? = null

    /** Every timeline item, oldest first. */
    suspend fun timeline(): List<TimelineItem> = timelineCache ?: query(
        "SELECT id,kind,title,start,end,verse,place,note,tag,w_start,w_end FROM tl_item ORDER BY start, id",
    ) { TimelineItem(it.getInt(0), it.getString(1), it.getString(2), it.getDouble(3), it.getDouble(4), it.getInt(5), it.getInt(6), it.getString(7), it.getString(8), it.getDouble(9), it.getDouble(10)) }
        .also { timelineCache = it }

    /** Timeline events whose passage includes this verse. */
    suspend fun timelineForVerse(id: Int): List<TimelineItem> {
        val ids = query("SELECT item FROM tl_verse WHERE verse=?", id) { it.getInt(0) }.toSet()
        return timeline().filter { it.id in ids }
    }

    /** Timeline events told in this chapter, in the order they happened. */
    suspend fun timelineForChapter(book: Int, chapter: Int): List<TimelineItem> {
        val lo = verseId(book, chapter, 0)
        val ids = query("SELECT DISTINCT item FROM tl_verse WHERE verse BETWEEN ? AND ?", lo, lo + 999) { it.getInt(0) }.toSet()
        return timeline().filter { it.id in ids }
    }

    @Volatile
    private var journeyCache: List<Journey>? = null

    suspend fun journeys(): List<Journey> = journeyCache ?: query("SELECT id,name,about,color,start,end,verse FROM journey ORDER BY start, id") {
        Journey(it.getInt(0), it.getString(1), it.getString(2), android.graphics.Color.parseColor(it.getString(3)).toLong() and 0xFFFFFFFFL,
            it.getDouble(4), it.getDouble(5), it.getInt(6))
    }.also { journeyCache = it }

    suspend fun journeyStops(journey: Int): List<JourneyStop> = query(
        "SELECT seq,name,lat,lon,verse,place,note FROM journey_stop WHERE journey=? ORDER BY seq", journey,
    ) { JourneyStop(it.getInt(0), it.getString(1), it.getDouble(2), it.getDouble(3), it.getInt(4), it.getInt(5), it.getString(6)) }

    /** Journeys with a stop told in this chapter. */
    suspend fun journeysForChapter(book: Int, chapter: Int): List<Journey> {
        val lo = verseId(book, chapter, 0)
        val ids = query("SELECT DISTINCT journey FROM journey_stop WHERE verse BETWEEN ? AND ?", lo, lo + 999) { it.getInt(0) }.toSet()
        return journeys().filter { it.id in ids }
    }

    @Volatile
    private var sizes: Map<ChapterRef, Int>? = null

    /** Verse count of every chapter, for balancing reading plans. */
    suspend fun chapterSizes(): Map<ChapterRef, Int> = sizes ?: query(
        "SELECT book,chapter,COUNT(*) FROM verses GROUP BY book,chapter",
    ) { ChapterRef(it.getInt(0), it.getInt(1)) to it.getInt(2) }.toMap().also { sizes = it }

    suspend fun chapter(book: Int, chapter: Int): List<Verse> = query(
        "SELECT book,chapter,verse,text FROM verses WHERE book=? AND chapter=? ORDER BY verse",
        book, chapter,
    ) { it.toVerse() }

    suspend fun verses(ids: Collection<Int>): List<Verse> {
        if (ids.isEmpty()) return emptyList()
        val result = ArrayList<Verse>(ids.size)
        ids.sorted().chunked(500).forEach { chunk ->
            result += query(
                "SELECT book,chapter,verse,text FROM verses WHERE id IN (${chunk.joinToString(",")}) ORDER BY id",
            ) { it.toVerse() }
        }
        return result
    }

    suspend fun verse(id: Int): Verse? = verses(listOf(id)).firstOrNull()

    suspend fun words(book: Int, chapter: Int, verse: Int): List<Word> = query(
        "SELECT pos,original,translit,gloss,strong,morph FROM words WHERE book=? AND chapter=? AND verse=? ORDER BY pos",
        book, chapter, verse,
    ) { Word(it.getInt(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5)) }

    suspend fun lexicon(strong: String): LexEntry? {
        val base = Regex("^[HG]\\d+").find(strong)?.value
        for (key in listOfNotNull(strong, base).distinct()) {
            val hit = query(
                "SELECT strong,lemma,translit,morph,gloss,definition FROM lexicon WHERE strong=?",
                key,
            ) { LexEntry(it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5)) }
            if (hit.isNotEmpty()) return hit.first()
        }
        return null
    }

    /** Verses (in canonical order) that use the given Strong's number. */
    suspend fun occurrences(strong: String, limit: Int = 300): List<Int> = query(
        "SELECT DISTINCT book,chapter,verse FROM words WHERE strong=? ORDER BY book,chapter,verse LIMIT $limit",
        strong,
    ) { verseId(it.getInt(0), it.getInt(1), it.getInt(2)) }

    suspend fun placesForVerse(book: Int, chapter: Int, verse: Int): List<Place> = query(
        "SELECT p.id,p.name,p.lat,p.lon,p.region,p.description FROM place_refs r JOIN places p ON p.id=r.place " +
            "WHERE r.book=? AND r.chapter=? AND r.verse=? GROUP BY p.id ORDER BY p.name",
        book, chapter, verse,
    ) { it.toPlace() }

    suspend fun placesForChapter(book: Int, chapter: Int): List<Place> = query(
        "SELECT p.id,p.name,p.lat,p.lon,p.region,p.description FROM place_refs r JOIN places p ON p.id=r.place " +
            "WHERE r.book=? AND r.chapter=? GROUP BY p.id ORDER BY p.name",
        book, chapter,
    ) { it.toPlace() }

    /** Verse numbers in a chapter that mention at least one mapped place. */
    suspend fun versesWithPlaces(book: Int, chapter: Int): Set<Int> = query(
        "SELECT DISTINCT verse FROM place_refs WHERE book=? AND chapter=?",
        book, chapter,
    ) { it.getInt(0) }.toSet()

    suspend fun allPlaces(): List<Place> = query(
        "SELECT id,name,lat,lon,region,description FROM places ORDER BY name",
    ) { it.toPlace() }

    suspend fun placeVerses(placeId: Int, limit: Int = 400): List<Int> = query(
        "SELECT book,chapter,verse FROM place_refs WHERE place=? ORDER BY book,chapter,verse LIMIT $limit",
        placeId,
    ) { verseId(it.getInt(0), it.getInt(1), it.getInt(2)) }

    /** Full-text search. Words are matched as prefixes; text in quotes is matched as a phrase. */
    suspend fun search(raw: String, testament: Int? = null, limit: Int = 1000): List<Verse> {
        val match = buildFtsQuery(raw) ?: return emptyList()
        val filter = when (testament) {
            0 -> " AND v.book<=39"
            1 -> " AND v.book>=40"
            else -> ""
        }
        return query(
            "SELECT v.book,v.chapter,v.verse,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid " +
                "WHERE verses_fts MATCH ?$filter ORDER BY v.id LIMIT $limit",
            match,
        ) { it.toVerse() }
    }

    /** Parses references such as "John 3:16", "1 cor 13", "ps 23:1". */
    fun parseReference(raw: String): Triple<Int, Int, Int?>? {
        val m = Regex("^\\s*([1-3]?\\s*[a-zA-Z][a-zA-Z .]*?)\\s*(\\d+)(?:\\s*[:.]\\s*(\\d+))?\\s*$").find(raw) ?: return null
        val name = m.groupValues[1].replace(".", "").replace(Regex("\\s+"), "").lowercase()
        if (name.isEmpty()) return null
        val book = books.firstOrNull { b ->
            val full = b.name.replace(" ", "").lowercase()
            val short = b.shortName.replace(" ", "").lowercase()
            full == name || short == name
        } ?: books.firstOrNull { b ->
            val full = b.name.replace(" ", "").lowercase()
            name.length >= 2 && full.startsWith(name)
        } ?: return null
        val chapter = m.groupValues[2].toInt()
        if (chapter !in 1..book.chapters) return null
        val verse = m.groupValues[3].toIntOrNull()
        return Triple(book.id, chapter, verse)
    }

    suspend fun verseOfTheDay(date: LocalDate = LocalDate.now()): Verse? {
        val ids = DAILY_VERSES
        val idx = ((date.toEpochDay() % ids.size) + ids.size) % ids.size
        return verse(ids[idx.toInt()])
    }

    /** Tokens for every verse of a chapter, keyed by verse number. */
    suspend fun markup(book: Int, chapter: Int): Map<Int, List<Token>> {
        val lo = verseId(book, chapter, 0)
        val hi = verseId(book, chapter, 999)
        return query("SELECT id,tokens FROM markup WHERE id BETWEEN ? AND ?", lo, hi) { c ->
            verseOf(c.getInt(0)) to parseTokens(c.getString(1))
        }.toMap()
    }

    suspend fun crossRefs(verseId: Int, limit: Int = 200): List<CrossRef> = query(
        "SELECT x.to_start,x.to_end,x.votes,coalesce(v.text,'') FROM xrefs x LEFT JOIN verses v ON v.id=x.to_start " +
            "WHERE x.from_id=? ORDER BY x.votes DESC LIMIT $limit",
        verseId,
    ) { CrossRef(it.getInt(0), it.getInt(1), it.getInt(2), it.getString(3)) }

    fun rangeLabel(start: Int, end: Int): String {
        if (start == end) return refLabel(start)
        return if (bookOf(start) == bookOf(end) && chapterOf(start) == chapterOf(end)) {
            "${refLabel(start)}–${verseOf(end)}"
        } else if (bookOf(start) == bookOf(end)) {
            "${refLabel(start)}–${chapterOf(end)}:${verseOf(end)}"
        } else {
            "${refLabel(start)} – ${refLabel(end)}"
        }
    }

    suspend fun vocab(prefix: String, limit: Int = 300): List<VocabWord> {
        val p = prefix.trim().lowercase()
        return if (p.isEmpty()) {
            query("SELECT word,count,verses FROM vocab ORDER BY word LIMIT $limit") { VocabWord(it.getString(0), it.getInt(1), it.getInt(2)) }
        } else {
            query(
                "SELECT word,count,verses FROM vocab WHERE word >= ? AND word < ? ORDER BY word LIMIT $limit",
                p, p + "\uffff",
            ) { VocabWord(it.getString(0), it.getInt(1), it.getInt(2)) }
        }
    }

    suspend fun vocabWord(word: String): VocabWord? = query(
        "SELECT word,count,verses FROM vocab WHERE word=?", word.lowercase(),
    ) { VocabWord(it.getString(0), it.getInt(1), it.getInt(2)) }.firstOrNull()

    /** Every verse containing an exact English word. */
    suspend fun wordVerses(word: String): List<Verse> {
        val w = word.lowercase().replace(Regex("[^a-z']"), "")
        if (w.isEmpty()) return emptyList()
        return query(
            "SELECT v.book,v.chapter,v.verse,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid " +
                "WHERE verses_fts MATCH ? ORDER BY v.id",
            "\"$w\"",
        ) { it.toVerse() }.filter { v -> Regex("\\b${Regex.escape(w)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(v.text) }
    }

    /** Strong's numbers the KJV used for an English word, most frequent first. */
    suspend fun strongsForWord(word: String): List<Pair<String, Int>> = query(
        "SELECT strong,count(*) n FROM kjv_strongs WHERE english=? COLLATE NOCASE GROUP BY strong ORDER BY n DESC LIMIT 30",
        word,
    ) { it.getString(0) to it.getInt(1) }

    /** How the KJV translated a Strong's number. */
    suspend fun renderings(strong: String): List<Rendering> = query(
        "SELECT lower(english) e,count(*) n FROM kjv_strongs WHERE strong=? AND english<>'' GROUP BY e ORDER BY n DESC",
        baseStrong(strong),
    ) { Rendering(it.getString(0), it.getInt(1)) }

    /** Every KJV verse where a Strong's number occurs, with the English words used. */
    suspend fun strongsHits(strong: String): List<Hit> {
        val rows = query(
            "SELECT k.verse_id,k.english,v.book,v.chapter,v.verse,v.text FROM kjv_strongs k JOIN verses v ON v.id=k.verse_id " +
                "WHERE k.strong=? ORDER BY k.verse_id",
            baseStrong(strong),
        ) { Triple(it.getInt(0), it.getString(1), Verse(it.getInt(2), it.getInt(3), it.getInt(4), it.getString(5))) }
        val out = LinkedHashMap<Int, Pair<Verse, MutableSet<String>>>()
        rows.forEach { (id, eng, v) -> out.getOrPut(id) { v to mutableSetOf() }.second += eng.lowercase() }
        return out.values.map { Hit(it.first, it.second) }
    }

    suspend fun searchLexicon(raw: String, limit: Int = 150): List<LexEntry> {
        val q = raw.trim()
        if (q.isEmpty()) return emptyList()
        val num = Regex("^([HhGg])\\s*0*(\\d{1,4})$").find(q)
        if (num != null) {
            val key = num.groupValues[1].uppercase() + num.groupValues[2].padStart(4, '0')
            return listOfNotNull(lexicon(key))
        }
        return query(
            "SELECT strong,lemma,translit,morph,gloss,definition FROM lexicon WHERE length(strong)=5 AND " +
                "(gloss LIKE ? OR translit LIKE ? OR lemma LIKE ?) ORDER BY (gloss LIKE ?) DESC, length(gloss) LIMIT $limit",
            "%$q%", "%$q%", "%$q%", "$q%",
        ) { LexEntry(it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5)) }
    }

    suspend fun versions(): List<VersionInfo> = query("SELECT id,code,name,about FROM versions ORDER BY id") {
        VersionInfo(it.getInt(0), it.getString(1), it.getString(2), it.getString(3))
    }

    private suspend fun drops(version: Int, where: String, vararg args: Any): Map<Int, Pair<List<String>, Boolean>> =
        query("SELECT id,words,missing FROM keydiff WHERE version=? AND $where", version, *args) {
            it.getInt(0) to (it.getString(1).split(',').filter { w -> w.isNotEmpty() } to (it.getInt(2) == 1))
        }.toMap()

    /** Another version's text for a chapter, keyed by verse number. */
    suspend fun altChapter(version: Int, book: Int, chapter: Int): Map<Int, AltVerse> {
        val lo = verseId(book, chapter, 0)
        val hi = verseId(book, chapter, 999)
        val d = drops(version, "id BETWEEN ? AND ?", lo, hi)
        val rows = query("SELECT id,text FROM alt WHERE version=? AND id BETWEEN ? AND ?", version, lo, hi) {
            it.getInt(0) to it.getString(1)
        }.toMap()
        val ids = (rows.keys + d.keys).toSortedSet()
        return ids.associate { id ->
            val (w, missing) = d[id] ?: (emptyList<String>() to false)
            verseOf(id) to AltVerse(id, rows[id].orEmpty(), w, missing || rows[id].isNullOrBlank())
        }
    }

    suspend fun altVerses(version: Int, ids: Collection<Int>): Map<Int, AltVerse> {
        if (ids.isEmpty()) return emptyMap()
        val list = ids.joinToString(",")
        val d = drops(version, "id IN ($list)")
        val rows = query("SELECT id,text FROM alt WHERE version=? AND id IN ($list)", version) { it.getInt(0) to it.getString(1) }.toMap()
        return ids.associateWith { id ->
            val (w, missing) = d[id] ?: (emptyList<String>() to false)
            AltVerse(id, rows[id].orEmpty(), w, missing || rows[id].isNullOrBlank())
        }
    }

    /** Verses where a version leaves out a KJV key word ("" = whole verses left out). */
    suspend fun changes(version: Int, word: String): List<Int> =
        if (word.isEmpty()) query("SELECT id FROM keydiff WHERE version=? AND missing=1 ORDER BY id", version) { it.getInt(0) }
        else query(
            "SELECT id FROM keydiff WHERE version=? AND (','||words||',') LIKE ? ORDER BY id",
            version, "%,$word,%",
        ) { it.getInt(0) }

    suspend fun changeCounts(version: Int): Map<String, Int> {
        val out = HashMap<String, Int>()
        query("SELECT words,missing FROM keydiff WHERE version=?", version) { it.getString(0) to it.getInt(1) }.forEach { (w, m) ->
            if (m == 1) out[""] = (out[""] ?: 0) + 1
            w.split(',').filter { it.isNotEmpty() }.forEach { k -> out[k] = (out[k] ?: 0) + 1 }
        }
        return out
    }

    /** Ranked KJV verses for a free-text question (rare words count more). Used to ground the study assistant. */
    suspend fun relevantVerses(question: String, limit: Int = 8): List<Verse> {
        val words = Regex("[A-Za-z]+").findAll(question.lowercase()).map { it.value }
            .filter { it.length > 2 && it !in STOP }.distinct().toList()
        if (words.isEmpty()) return emptyList()
        val weights = HashMap<String, Double>()
        query("SELECT word,verses FROM vocab WHERE word IN (${words.joinToString(",") { "'$it'" }})") {
            it.getString(0) to it.getInt(1)
        }.forEach { (w, n) -> weights[w] = Math.log(31102.0 / (n + 1)) }
        val useful = words.filter { (weights[it] ?: 0.0) > 1.0 }.sortedByDescending { weights[it] }.take(6)
        if (useful.isEmpty()) return emptyList()
        val candidates = query(
            "SELECT v.book,v.chapter,v.verse,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid WHERE verses_fts MATCH ? LIMIT 600",
            useful.joinToString(" OR "),
        ) { it.toVerse() }
        return candidates.map { v ->
            val t = v.text.lowercase()
            v to useful.sumOf { w -> if (Regex("\\b$w\\b").containsMatchIn(t)) weights[w] ?: 0.0 else 0.0 }
        }.sortedByDescending { it.second }.take(limit).map { it.first }.sortedBy { it.id }
    }

    suspend fun placesNamed(text: String): List<Place> {
        val all = allPlaces()
        val lower = text.lowercase()
        return all.filter { p -> p.name.length > 2 && Regex("\\b${Regex.escape(p.name.lowercase())}\\b").containsMatchIn(lower) }
            .sortedByDescending { it.name.length }.take(4)
    }

    /** The Webster's 1828 headword for a word as it appears in the KJV (abaseth -> abase). */
    suspend fun websterWord(raw: String): String? {
        val w = raw.lowercase().filter { it.isLetter() || it == '-' }
        if (w.isEmpty()) return null
        val candidates = buildList {
            add(w)
            query("SELECT root FROM webster_form WHERE form=?", w) { it.getString(0) }.firstOrNull()?.let { add(it) }
            for ((suf, rep) in listOf("eth" to "", "eth" to "e", "est" to "", "est" to "e", "ed" to "", "ed" to "e", "ies" to "y", "es" to "", "s" to "", "ing" to "", "ing" to "e")) {
                if (w.endsWith(suf) && w.length > suf.length + 2) add(w.dropLast(suf.length) + rep)
            }
        }.distinct()
        for (c in candidates) {
            if (query("SELECT 1 FROM webster WHERE word=? LIMIT 1", c) { 1 }.isNotEmpty()) return c
        }
        return null
    }

    suspend fun webster(word: String): List<WebsterSense> = query(
        "SELECT word,pos,etym,sense,def FROM webster WHERE word=? ORDER BY id", word.lowercase(),
    ) { WebsterSense(it.getString(0), it.getString(1), it.getString(2), it.getInt(3), it.getString(4)) }

    /** Headwords starting with [q], or, for several words, headwords whose definitions contain them. */
    suspend fun websterSearch(raw: String, limit: Int = 200): List<WebsterHit> {
        val q = raw.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        if (!q.contains(' ')) {
            val heads = query(
                "SELECT word, def FROM webster WHERE word >= ? AND word < ? AND sense=1 ORDER BY word LIMIT $limit",
                q, q + "\uffff",
            ) { WebsterHit(it.getString(0), it.getString(1)) }
            if (heads.isNotEmpty()) return heads
        }
        val match = q.split(Regex("\\s+")).filter { it.length > 1 }.joinToString(" ") { it.replace("\"", "") }
        if (match.isEmpty()) return emptyList()
        return query(
            "SELECT w.word, w.def FROM webster_fts f JOIN webster w ON w.id=f.docid WHERE webster_fts MATCH ? LIMIT $limit",
            match,
        ) { WebsterHit(it.getString(0), it.getString(1)) }.distinctBy { it.word }
    }

    /** How many verses a word is in, for telling rare KJV words from common ones. */
    suspend fun kjvVerseCount(word: String): Int =
        query("SELECT verses FROM vocab WHERE word=?", word.lowercase()) { it.getInt(0) }.firstOrNull() ?: 0

    suspend fun attribution(): String = query("SELECT value FROM meta WHERE key='attribution'") { it.getString(0) }
        .firstOrNull().orEmpty()

    private suspend fun <T> query(sql: String, vararg args: Any, map: (Cursor) -> T): List<T> {
        val db = db()
        return withContext(Dispatchers.IO) {
            db.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { c ->
                val out = ArrayList<T>(c.count)
                while (c.moveToNext()) out += map(c)
                out
            }
        }
    }

    private fun Cursor.toVerse() = Verse(getInt(0), getInt(1), getInt(2), getString(3))
    private fun Cursor.toPlace() = Place(getInt(0), getString(1), getDouble(2), getDouble(3), getString(4), getString(5))

    companion object {
        fun buildFtsQuery(raw: String): String? {
            val parts = ArrayList<String>()
            Regex("\"([^\"]+)\"|([^\\s\"]+)").findAll(raw).forEach { m ->
                val phrase = m.groupValues[1]
                if (phrase.isNotBlank()) {
                    val words = phrase.split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotBlank() }
                    if (words.isNotEmpty()) parts += "\"" + words.joinToString(" ") + "\""
                } else {
                    val w = m.groupValues[2].replace(Regex("[^\\p{L}\\p{N}']"), "")
                    if (w.isNotBlank()) parts += "$w*"
                }
            }
            return if (parts.isEmpty()) null else parts.joinToString(" ")
        }

        const val TAG_SEP = '\u001f'
        const val ITALIC = '\u001e'
        const val RED = '\u001d'

        fun baseStrong(s: String): String = Regex("^[HG]\\d{4}").find(s)?.value
            ?: Regex("^([HG])(\\d+)").find(s)?.let { it.groupValues[1] + it.groupValues[2].padStart(4, '0') }
            ?: s

        fun parseTokens(raw: String): List<Token> = raw.split(' ').filter { it.isNotEmpty() }.map { t ->
            val red = t.startsWith(RED)
            val t1 = if (red) t.substring(1) else t
            val italic = t1.startsWith(ITALIC)
            val body = if (italic) t1.substring(1) else t1
            val i = body.indexOf(TAG_SEP)
            if (i < 0) Token(body, emptyList(), italic, red) else Token(body.substring(0, i), body.substring(i + 1).split(','), italic, red)
        }

        private val STOP = setOf(
            "the", "and", "that", "what", "who", "why", "how", "does", "did", "for", "with", "about", "this", "from", "was",
            "were", "are", "bible", "verse", "verses", "say", "says", "said", "mean", "means", "tell", "explain", "where",
            "when", "which", "his", "her", "their", "there", "you", "your", "can", "will", "shall", "into", "unto", "have",
            "has", "had", "not", "but", "all", "any", "kjv", "king", "james", "please", "show", "give", "find", "book",
        )

        private val DAILY_VERSES = intArrayOf(
            verseId(43, 3, 16), verseId(19, 23, 1), verseId(20, 3, 5), verseId(23, 40, 31),
            verseId(45, 8, 28), verseId(50, 4, 13), verseId(24, 29, 11), verseId(6, 1, 9),
            verseId(19, 46, 1), verseId(40, 11, 28), verseId(45, 12, 2), verseId(49, 2, 8),
            verseId(58, 11, 1), verseId(19, 119, 105), verseId(46, 13, 13), verseId(48, 5, 22),
            verseId(43, 14, 6), verseId(62, 1, 9), verseId(19, 27, 1), verseId(23, 41, 10),
            verseId(40, 6, 33), verseId(45, 5, 8), verseId(47, 5, 17), verseId(55, 1, 7),
            verseId(19, 37, 4), verseId(25, 3, 22), verseId(43, 16, 33), verseId(59, 1, 5),
            verseId(50, 4, 6), verseId(19, 91, 1), verseId(40, 5, 16), verseId(45, 10, 9),
            verseId(19, 34, 8), verseId(20, 18, 10), verseId(43, 1, 1), verseId(58, 4, 16),
            verseId(19, 118, 24), verseId(23, 26, 3), verseId(51, 3, 23), verseId(60, 5, 7),
            verseId(44, 1, 8), verseId(5, 31, 6), verseId(19, 139, 14), verseId(40, 28, 19),
            verseId(45, 15, 13), verseId(43, 15, 13), verseId(33, 6, 8), verseId(19, 121, 1),
            verseId(49, 6, 10), verseId(66, 21, 4), verseId(19, 103, 1), verseId(41, 10, 27),
            verseId(52, 5, 18), verseId(20, 16, 3), verseId(42, 1, 37), verseId(19, 16, 11),
            verseId(18, 19, 25), verseId(43, 11, 25), verseId(54, 6, 12), verseId(19, 51, 10),
        )
    }
}
