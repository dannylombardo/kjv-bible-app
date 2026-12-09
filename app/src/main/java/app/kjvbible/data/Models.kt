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
