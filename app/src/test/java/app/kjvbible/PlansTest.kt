package app.kjvbible

import app.kjvbible.data.Book
import app.kjvbible.data.ChapterRef
import app.kjvbible.data.PlanBuilder
import app.kjvbible.data.PlanCodec
import app.kjvbible.data.PlanTemplate
import app.kjvbible.data.readingLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlansTest {
    // A small made-up Bible: 3 OT books, 2 NT books.
    private val books = listOf(
        Book(1, "Genesis", "Gen", 0, 50), Book(2, "Exodus", "Exo", 0, 40), Book(19, "Psalms", "Ps", 0, 150),
        Book(40, "Matthew", "Mat", 1, 28), Book(66, "Revelation", "Rev", 1, 22),
    )
    private val chapters = books.flatMap { b -> (1..b.chapters).map { ChapterRef(b.id, it) } }
    private val size: (ChapterRef) -> Int = { if (it.book == 19 && it.chapter == 119) 176 else 25 }

    @Test
    fun spreadCoversEveryChapterInOrder() {
        val days = PlanBuilder.spread(chapters, size, 100)
        assertEquals(100, days.size)
        assertEquals(chapters, days.flatten())
        assertTrue(days.all { it.isNotEmpty() })
        // Psalm 119 is long enough to be a day of its own.
        assertTrue(days.any { it == listOf(ChapterRef(19, 119)) })
    }

    @Test
    fun moreDaysThanChaptersGivesOneChapterADay() {
        val few = chapters.take(10)
        assertEquals(10, PlanBuilder.spread(few, size, 365).size)
    }

    @Test
    fun oldNewReadsBothTestamentsEachDay() {
        val days = PlanBuilder.template(PlanTemplate.OLD_NEW, books, chapters, size)
        assertEquals(chapters.size, days.flatten().size)
        assertTrue(days.first().any { it.book < 40 } && days.first().any { it.book >= 40 })
    }

    @Test
    fun codecRoundTrips() {
        val days = PlanBuilder.spread(chapters, size, 37)
        assertEquals(days, PlanCodec.decode(PlanCodec.encode(days)))
    }

    @Test
    fun labelsJoinRuns() {
        val names = books.associate { it.id to it.name }
        assertEquals("Genesis 1–3", readingLabel(listOf(ChapterRef(1, 1), ChapterRef(1, 2), ChapterRef(1, 3))) { names[it]!! })
        assertEquals("Genesis 50; Exodus 1–2", readingLabel(listOf(ChapterRef(1, 50), ChapterRef(2, 1), ChapterRef(2, 2))) { names[it]!! })
    }

    @Test
    fun behindCountsOnlyPastDays() {
        val days = PlanBuilder.spread(chapters, size, 30)
        val plan = app.kjvbible.data.ReadingPlan(1, "p", "", start = 100, days = days, done = emptySet())
        assertEquals(0, plan.behind(today = 100))
        assertEquals(2, plan.behind(today = 102))
        assertEquals(0, plan.copy(done = setOf(0, 1)).behind(today = 102))
        assertTrue(plan.copy(done = setOf(0)).doneForToday(today = 100))
    }

    @Test
    fun yearLabels() {
        assertEquals("4004 BC", app.kjvbible.data.yearLabel(-4003.0))
        assertEquals("1 BC", app.kjvbible.data.yearLabel(0.0))
        assertEquals("AD 30", app.kjvbible.data.yearLabel(30.3))
        assertEquals("975–958 BC", app.kjvbible.data.spanLabel(-974.0, -957.0))
        assertEquals("4 BC – AD 30", app.kjvbible.data.spanLabel(-3.0, 30.0))
    }
}
