package app.kjvbible.data

import androidx.compose.runtime.Immutable
import java.time.LocalDate

/** A note on a verse (or verse range), or a general note when [verseId] is 0. */
@Immutable
data class Note(
    val id: Long,
    val verseId: Int,
    val verseEnd: Int,
    val title: String,
    val body: String,
    val created: Long,
    val updated: Long,
) {
    val isGeneral: Boolean get() = verseId == 0
}

/** A reading plan: a list of days, each a list of chapters. [start] is the epoch day of day 1. */
@Immutable
data class ReadingPlan(
    val id: Long,
    val name: String,
    val about: String,
    val start: Long,
    val days: List<List<ChapterRef>>,
    val done: Set<Int>,
) {
    val total: Int get() = days.size
    val doneCount: Int get() = done.count { it in days.indices }
    val finished: Boolean get() = doneCount >= total
    /** The first day not yet read. */
    val nextDay: Int get() = days.indices.firstOrNull { it !in done } ?: total
    /** Which day of the plan today is on the schedule (may be past the end or before the start). */
    fun scheduledDay(today: Long = LocalDate.now().toEpochDay()): Int = (today - start).toInt()
    /** Days before today that are still unread (0 when on track or ahead). Today's reading doesn't count yet. */
    fun behind(today: Long = LocalDate.now().toEpochDay()): Int =
        (scheduledDay(today).coerceAtMost(total) - doneCount).coerceAtLeast(0)
    /** True when today's reading (and everything before it) is done. */
    fun doneForToday(today: Long = LocalDate.now().toEpochDay()): Boolean = nextDay > scheduledDay(today)
    fun dateOf(day: Int): LocalDate = LocalDate.ofEpochDay(start + day)
}

/** Stores a plan's days compactly: chapters as book*1000+chapter, "," within a day, "|" between days. */
object PlanCodec {
    fun encode(days: List<List<ChapterRef>>): String =
        days.joinToString("|") { day -> day.joinToString(",") { "${it.book * 1000 + it.chapter}" } }

    fun decode(s: String): List<List<ChapterRef>> =
        if (s.isEmpty()) emptyList()
        else s.split('|').map { day ->
            if (day.isEmpty()) emptyList() else day.split(',').map { val n = it.toInt(); ChapterRef(n / 1000, n % 1000) }
        }
}

/** Ready-made plans the reader can start. */
enum class PlanTemplate(val title: String, val about: String) {
    YEAR("Bible in a Year", "Genesis to Revelation in 365 days, about 85 verses a day."),
    OLD_NEW("Old & New Testament", "A year of daily readings from both testaments side by side."),
    NT90("New Testament in 90 Days", "Matthew to Revelation in three months."),
    GOSPELS("The Gospels in 30 Days", "Matthew, Mark, Luke and John in a month."),
    WISDOM("Psalms & Proverbs", "Psalms and Proverbs in two months."),
}

object PlanBuilder {
    /**
     * Splits chapters, in order, into [days] readings of about equal length.
     * [size] gives each chapter's verse count, so long chapters (Psalm 119) take a day to themselves.
     */
    fun spread(chapters: List<ChapterRef>, size: (ChapterRef) -> Int, days: Int): List<List<ChapterRef>> {
        if (chapters.isEmpty()) return emptyList()
        val n = days.coerceIn(1, chapters.size)
        val total = chapters.sumOf { size(it).toDouble() }
        val out = ArrayList<MutableList<ChapterRef>>(n)
        repeat(n) { out.add(ArrayList()) }
        var acc = 0.0
        var day = 0
        chapters.forEachIndexed { i, c ->
            val w = size(c).toDouble()
            val remainingChapters = chapters.size - i
            val remainingDays = n - day
            // Move to the next day when this one has reached its share, but never leave later days empty.
            if (out[day].isNotEmpty() && day < n - 1 &&
                (acc + w / 2 > total * (day + 1) / n || remainingChapters <= remainingDays - 1)
            ) day++
            out[day].add(c)
            acc += w
        }
        return out.filter { it.isNotEmpty() }
    }

    /** Two lists read in parallel each day (e.g. Old and New Testament). */
    fun parallel(a: List<List<ChapterRef>>, b: List<List<ChapterRef>>): List<List<ChapterRef>> =
        (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { emptyList() } + b.getOrElse(it) { emptyList() } }

    fun template(t: PlanTemplate, books: List<Book>, chapters: List<ChapterRef>, size: (ChapterRef) -> Int): List<List<ChapterRef>> {
        fun of(filter: (Book) -> Boolean): List<ChapterRef> {
            val ids = books.filter(filter).map { it.id }.toSet()
            return chapters.filter { it.book in ids }
        }
        return when (t) {
            PlanTemplate.YEAR -> spread(chapters, size, 365)
            PlanTemplate.OLD_NEW -> parallel(spread(of { it.isOld }, size, 365), spread(of { !it.isOld }, size, 365))
            PlanTemplate.NT90 -> spread(of { !it.isOld }, size, 90)
            PlanTemplate.GOSPELS -> spread(of { it.id in 40..43 }, size, 30)
            PlanTemplate.WISDOM -> spread(of { it.id == 19 || it.id == 20 }, size, 60)
        }
    }
}

/** "Genesis 1–3", "Genesis 50; Exodus 1–2", "Psalm 119". */
fun readingLabel(day: List<ChapterRef>, bookName: (Int) -> String): String {
    if (day.isEmpty()) return ""
    val parts = ArrayList<String>()
    var i = 0
    while (i < day.size) {
        val first = day[i]
        var j = i
        while (j + 1 < day.size && day[j + 1].book == first.book && day[j + 1].chapter == day[j].chapter + 1) j++
        val name = bookName(first.book)
        parts += if (j == i) "$name ${first.chapter}" else "$name ${first.chapter}–${day[j].chapter}"
        i = j + 1
    }
    return parts.joinToString("; ")
}
