package app.kjvbible.audio

import app.kjvbible.ai.AiModel
import java.io.File
import java.io.IOException
import java.io.InputStream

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

/** The readers. Each is a recording of the whole Bible, downloaded in the app when it is wanted. */
enum class Voice(val key: String, val title: String, val about: String, private val megabytes: Int) {
    HEART("heart", "Heart", "Woman, American", 560),
    MICHAEL("michael", "Michael", "Man, American", 630),
    GEORGE("george", "George", "Man, British", 600);

    /** Made by tools/release/publish-voices.sh. A new recording needs a new name there and here. */
    val download
        get() = AiModel(
            "voice-$key", title, about, "$megabytes MB", megabytes * 1_000_000L,
            "https://github.com/dannylombardo/kjv-bible-app/releases/download/voices/kjv-voice-$key-${if (AUDIO_TYPE == "caf") "apple" else AUDIO_TYPE}.tar",
            "$key.tar", folder = "voices",
        )

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: HEART
    }
}

private fun two(n: Int) = n.toString().padStart(2, '0')

/** The downloaded file is damaged, as opposed to a phone that is full. */
class BadArchive : IOException("Not a complete recording")

/** How a voice's file is unpacked and its list of chapters read. */
object Recording {
    const val INDEX = "index.json"
    private val fileName = Regex("\\d\\d-\\d\\d\\d\\.$AUDIO_TYPE|index\\.json")

    /** Unpacks a plain tar file of chapters. Their list comes last, so a file that was cut short is noticed. */
    fun unpack(tar: InputStream, to: File) {
        val head = ByteArray(512)
        val buffer = ByteArray(1 shl 16)
        var last = ""
        while (tar.fill(head, 512) && head[0] != 0.toByte()) {
            last = head.text(0, 100)
            val size = head.text(124, 12).trim().toLongOrNull(8)
            if (size == null || !fileName.matches(last)) throw BadArchive()
            to.resolve(last).outputStream().use { out ->
                var left = size
                while (left > 0) {
                    val n = tar.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (n < 0) throw BadArchive()
                    out.write(buffer, 0, n)
                    left -= n
                }
            }
            val padding = ((512 - size % 512) % 512).toInt()
            if (padding > 0 && !tar.fill(buffer, padding)) throw BadArchive()
        }
        if (last != INDEX) throw BadArchive()
    }

    private fun InputStream.fill(b: ByteArray, count: Int): Boolean {
        var at = 0
        while (at < count) {
            val n = read(b, at, count - at)
            if (n < 0) return false
            at += n
        }
        return true
    }

    private fun ByteArray.text(at: Int, length: Int) = decodeToString(at, at + length).substringBefore('\u0000')

    private val entry = Regex("\"(\\d+)-(\\d+)\":\\{\"seconds\":([\\d.]+),\"verses\":\\[([\\d.,]*)]\\}")

    fun parse(json: String): List<ChapterAudio> = entry.findAll(json).map { m ->
        val (book, chapter, seconds, verses) = m.destructured
        ChapterAudio(
            book.toInt(), chapter.toInt(), seconds.toDouble(),
            verses.split(',').filter { it.isNotEmpty() }.map { it.toDouble() },
        )
    }.toList()
}
