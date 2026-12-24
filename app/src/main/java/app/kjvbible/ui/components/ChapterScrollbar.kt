package app.kjvbible.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * Works out how tall a chapter is before all of it has been on screen. A lazy list only knows the heights of the rows
 * it shows, so the other rows' heights come from the length of their text and from how the rows seen so far wrapped.
 *
 * @param letters the length of each row's text; 0 for a row that isn't Bible text, such as the heading
 * @param lineHeight the height of a line of text, in pixels
 * @param rowPadding what a row of text adds to the height of its lines, in pixels
 * @param otherHeight the height to assume for a row that isn't Bible text
 * @param lettersPerLine a first guess, until a row has been measured
 */
class ChapterLength(
    private val letters: List<Int>,
    private val lineHeight: Float,
    private val rowPadding: Float,
    private val otherHeight: Float,
    private val lettersPerLine: Float,
) {
    private val heights = IntArray(letters.size) { -1 }
    private var seenLetters = 0
    private var seenLines = 0f

    /** Tells it the real height of a row that is on screen. */
    fun measured(row: Int, height: Int) {
        if (row !in heights.indices || heights[row] == height) return
        if (letters[row] > 0) {
            if (heights[row] >= 0) seenLines -= lines(heights[row]) else seenLetters += letters[row]
            seenLines += lines(height)
        }
        heights[row] = height
    }

    private fun lines(height: Int) = max(0f, height - rowPadding) / lineHeight

    /** The height of all the rows before [row]. */
    fun before(row: Int): Float {
        val perLine = if (seenLines > 0f) seenLetters / seenLines else lettersPerLine
        var sum = 0f
        for (i in 0 until row.coerceAtMost(heights.size)) {
            sum += when {
                heights[i] >= 0 -> heights[i].toFloat()
                letters[i] == 0 -> otherHeight
                else -> max(1f, letters[i] / perLine) * lineHeight + rowPadding
            }
        }
        return sum
    }

    fun total(): Float = before(heights.size)
}

/**
 * A slim bar that is always there, so the length of a chapter shows without scrolling: the longer the chapter, the
 * shorter the handle. When the whole chapter fits on the screen, the handle fills the bar.
 */
@Composable
fun ChapterScrollbar(state: LazyListState, length: ChapterLength, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onBackground
    Canvas(modifier) {
        // Reading the list's position here, not in the composition, keeps scrolling smooth.
        val info = state.layoutInfo
        if (info.visibleItemsInfo.isEmpty()) return@Canvas
        info.visibleItemsInfo.forEach { length.measured(it.index, it.size) }
        val first = info.visibleItemsInfo.first()
        val padding = info.beforeContentPadding + info.afterContentPadding
        val screen = info.viewportSize.height.toFloat()
        val total = max(screen, length.total() + padding)
        val scrolled = length.before(first.index) - first.offset

        val handle = (size.height * screen / total).coerceIn(minOf(16.dp.toPx(), size.height), size.height)
        val place = if (total > screen) (scrolled / (total - screen)).coerceIn(0f, 1f) else 0f
        val round = CornerRadius(size.width / 2)
        drawRoundRect(color.copy(alpha = 0.07f), cornerRadius = round)
        drawRoundRect(color.copy(alpha = 0.38f), Offset(0f, (size.height - handle) * place), Size(size.width, handle), round)
    }
}
