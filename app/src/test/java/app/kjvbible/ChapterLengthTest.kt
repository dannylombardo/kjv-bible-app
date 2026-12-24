package app.kjvbible

import app.kjvbible.ui.components.ChapterLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterLengthTest {
    // 40 letters fit on a line of 50 px, and a row adds 10 px.
    private fun height(letters: Int) = if (letters == 0) 200 else (letters + 39) / 40 * 50 + 10
    private fun length(letters: List<Int>) = ChapterLength(letters, lineHeight = 50f, rowPadding = 10f, otherHeight = 100f, lettersPerLine = 30f)

    @Test
    fun `a chapter seen in full has its real height`() {
        val rows = listOf(0, 90, 200, 35, 0)
        val length = length(rows)
        rows.forEachIndexed { i, n -> length.measured(i, height(n)) }
        assertEquals(rows.sumOf(::height).toFloat(), length.total(), 0.01f)
        assertEquals((height(0) + height(90)).toFloat(), length.before(2), 0.01f)
    }

    @Test
    fun `the first screen is enough to tell a long chapter's height`() {
        val rows = listOf(0) + List(176) { 60 + it * 37 % 120 } + 0
        val length = length(rows)
        rows.take(9).forEachIndexed { i, n -> length.measured(i, height(n)) }
        val real = rows.sumOf(::height).toFloat()
        assertEquals(real, length.total(), real * 0.1f)
    }

    @Test
    fun `a row can change its height`() {
        val length = length(listOf(0, 80, 80))
        length.measured(1, 110)
        length.measured(1, 210)
        assertEquals(100f + 210f + 210f, length.total(), 0.01f)
    }

    @Test
    fun `longer chapters are taller before anything is measured`() {
        assertTrue(length(listOf(0, 100, 100, 0)).total() < length(listOf(0, 100, 100, 100, 0)).total())
    }
}
