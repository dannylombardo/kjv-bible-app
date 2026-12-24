package app.kjvbible.audio

/** One recorded chapter: its file size, how long it plays, and the second each verse starts. */
data class ChapterAudio(val book: Int, val chapter: Int, val bytes: Long, val seconds: Double, val verses: List<Double>) {
    val key get() = book * 1000 + chapter
    val fileName get() = "${two(book)}-${chapter.toString().padStart(3, '0')}.mp3"

    /** The verse being read at [at]; the chapter's announcement counts as verse 1. */
    fun verseAt(at: Double): Int {
        // A player may report a moment just before the point it was asked to jump to.
        val i = verses.indexOfLast { it <= at + 0.05 }
        return maxOf(i, 0) + 1
    }

    fun startOf(verse: Int): Double = if (verse <= 1) 0.0 else verses.getOrElse(verse - 1) { 0.0 }
}

/** The readers. Each has a whole recording of its own, so only the one that is chosen gets downloaded. */
enum class Voice(val key: String, val title: String, val about: String) {
    HEART("heart", "Heart", "Woman, American"),
    MICHAEL("michael", "Michael", "Man, American"),
    GEORGE("george", "George", "Man, British");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: HEART
    }
}

private fun two(n: Int) = n.toString().padStart(2, '0')

/** Where the recording is published, and how its list of chapters is read. Made by tools/record_audio.py. */
object Recording {
    // A GitHub release holds at most 1,000 files and the Bible has 1,189 chapters, so there is one per voice and testament.
    private const val HOME = "https://github.com/dannylombardo/kjv-bible/releases/download"

    /** Tests point this at their own server. */
    internal var home = HOME
    val testaments = listOf("ot", "nt")

    private fun folder(voice: Voice, testament: String) = "$home/audio-${voice.key}-$testament"
    fun url(voice: Voice, audio: ChapterAudio) = "${folder(voice, testaments[if (audio.book < 40) 0 else 1])}/${audio.fileName}"
    fun indexUrl(voice: Voice, testament: String) = "${folder(voice, testament)}/index.json"

    private val entry = Regex("\"(\\d+)-(\\d+)\":\\{\"bytes\":(\\d+),\"seconds\":([\\d.]+),\"verses\":\\[([\\d.,]*)]\\}")

    fun parse(json: String): List<ChapterAudio> = entry.findAll(json).map { m ->
        val (book, chapter, bytes, seconds, verses) = m.destructured
        ChapterAudio(
            book.toInt(), chapter.toInt(), bytes.toLong(), seconds.toDouble(),
            verses.split(',').filter { it.isNotEmpty() }.map { it.toDouble() },
        )
    }.toList()
}
