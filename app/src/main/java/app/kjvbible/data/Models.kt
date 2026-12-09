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
