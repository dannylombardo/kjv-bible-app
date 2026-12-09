package app.kjvbible.data

import androidx.compose.runtime.Immutable

@Immutable
data class Book(
    val id: Int,
    val name: String,
    val shortName: String,
    val testament: Int,
    val chapters: Int,
) {
    val isOld: Boolean get() = testament == 0
}

@Immutable
data class Verse(val book: Int, val chapter: Int, val verse: Int, val text: String) {
    val id: Int get() = verseId(book, chapter, verse)
}

@Immutable
data class Word(
    val pos: Int,
    val original: String,
    val translit: String,
    val gloss: String,
    val strong: String,
    val morph: String,
)

@Immutable
data class LexEntry(
    val strong: String,
    val lemma: String,
    val translit: String,
    val morph: String,
    val gloss: String,
    val definition: String,
)

@Immutable
data class Place(
    val id: Int,
    val name: String,
    val lat: Double,
    val lon: Double,
    val region: String,
    val description: String,
)

@Immutable
data class ChapterRef(val book: Int, val chapter: Int)

fun verseId(book: Int, chapter: Int, verse: Int) = book * 1_000_000 + chapter * 1000 + verse
fun bookOf(id: Int) = id / 1_000_000
fun chapterOf(id: Int) = (id / 1000) % 1000
fun verseOf(id: Int) = id % 1000

/** One KJV word with its Strong's numbers; italic marks words the translators supplied. */
@Immutable
data class Token(val word: String, val strongs: List<String>, val italic: Boolean, val red: Boolean = false)

@Immutable
data class CrossRef(val start: Int, val end: Int, val votes: Int, val text: String)

@Immutable
data class VocabWord(val word: String, val count: Int, val verses: Int)

@Immutable
data class Rendering(val english: String, val count: Int)

/** A verse in a concordance result, with the KJV words to emphasize. */
@Immutable
data class Hit(val verse: Verse, val words: Set<String>)

@Immutable
data class VersionInfo(val id: Int, val code: String, val name: String, val about: String)

/** A verse in another version, with the KJV key words (blood, Jesus, Christ, Lord, God...) it does not have. */
@Immutable
data class AltVerse(val id: Int, val text: String, val dropped: List<String>, val missing: Boolean)

/** One sense of a word in Webster's 1828 American Dictionary of the English Language. */
@Immutable
data class WebsterSense(val word: String, val pos: String, val etymology: String, val sense: Int, val definition: String)

@Immutable
data class WebsterHit(val word: String, val snippet: String)

/** One bar or point on the timeline. Years are astronomical: 1 BC = 0, 4004 BC = -4003. */
@Immutable
data class TimelineItem(
    val id: Int,
    val kind: String,
    val title: String,
    val start: Double,
    val end: Double,
    val verse: Int,
    val place: Int,
    val note: String,
    val tag: String,
    val writtenStart: Double,
    val writtenEnd: Double,
)

@Immutable
data class Journey(val id: Int, val name: String, val about: String, val color: Long, val start: Double, val end: Double, val verse: Int)

@Immutable
data class JourneyStop(val seq: Int, val name: String, val lat: Double, val lon: Double, val verse: Int, val place: Int, val note: String)

/** "4004 BC", "AD 30". */
/** Prophesied events have no dates: they are stored as years after FUTURE (the Lord's coming for his church). */
const val FUTURE = 10000.0
const val ETERNITY = FUTURE + 1120

fun yearLabel(y: Double): String {
    if (y >= FUTURE - 1) return "Future"
    val n = kotlin.math.floor(y + 1e-6).toInt()
    return if (n <= 0) "${1 - n} BC" else "AD $n"
}

/** "975–958 BC", "4 BC – AD 30", "AD 57". */
fun spanLabel(start: Double, end: Double): String {
    if (start >= FUTURE - 1) return "Future"
    if (end >= FUTURE - 1) return "${yearLabel(start)} – future"
    val a = kotlin.math.floor(start + 1e-6).toInt()
    val b = kotlin.math.floor(end + 1e-6).toInt()
    return when {
        a == b || b < a -> yearLabel(start)
        a <= 0 && b <= 0 -> "${1 - a}–${1 - b} BC"
        a > 0 && b > 0 -> "AD $a–$b"
        else -> "${yearLabel(start)} – ${yearLabel(end)}"
    }
}
