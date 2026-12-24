package app.kjvbible.audio

import java.io.File

/** One recorded chapter: how long it plays, and the second each verse starts. */
data class ChapterAudio(val book: Int, val chapter: Int, val seconds: Double, val verses: List<Double>) {
    val key get() = book * 1000 + chapter
    val fileName get() = "${two(book)}-${chapter.toString().padStart(3, '0')}.$AUDIO_TYPE"

    /** The verse being read at [at]; the chapter's announcement counts as verse 1. */
    fun verseAt(at: Double): Int {
        // A player may report a moment just before the point it was asked to jump to.
        val i = verses.indexOfLast { it <= at + 0.05 }
        return maxOf(i, 0) + 1
    }

    fun startOf(verse: Int): Double = if (verse <= 1) 0.0 else verses.getOrElse(verse - 1) { 0.0 }
}

/** The readers. The app comes with a whole recording by each. */
enum class Voice(val key: String, val title: String, val about: String) {
    HEART("heart", "Heart", "Woman, American"),
    MICHAEL("michael", "Michael", "Man, American"),
    GEORGE("george", "George", "Man, British");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: HEART
    }
}

private fun two(n: Int) = n.toString().padStart(2, '0')

/** Where the recordings are in the app, and how their lists of chapters are read. Made by tools/pack_audio.py. */
object Recording {
    /** Tests put their own recordings here, in place of the app's assets. */
    internal var folder: File? = null

    fun path(voice: Voice, audio: ChapterAudio) = "audio/${voice.key}/${audio.fileName}"
    fun indexPath(voice: Voice) = "audio/${voice.key}/index.json"

    private val entry = Regex("\"(\\d+)-(\\d+)\":\\{\"seconds\":([\\d.]+),\"verses\":\\[([\\d.,]*)]\\}")

    fun parse(json: String): List<ChapterAudio> = entry.findAll(json).map { m ->
        val (book, chapter, seconds, verses) = m.destructured
        ChapterAudio(
            book.toInt(), chapter.toInt(), seconds.toDouble(),
            verses.split(',').filter { it.isNotEmpty() }.map { it.toDouble() },
        )
    }.toList()
}
