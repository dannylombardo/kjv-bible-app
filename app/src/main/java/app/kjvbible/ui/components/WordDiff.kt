package app.kjvbible.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle

private val WORD = Regex("[A-Za-z0-9’']+")

private fun norm(w: String): String {
    val s = w.lowercase().replace("’", "'").filter { it.isLetterOrDigit() }
    return when (s) {
        "ghost" -> "spirit"
        "jehovah" -> "lord"
        else -> s
    }
}

/** For each word of [a], whether it also appears (in order) in [b]. Longest common subsequence on words. */
fun matchedWords(a: List<String>, b: List<String>): BooleanArray {
    val x = a.map(::norm)
    val y = b.map(::norm)
    val n = x.size
    val m = y.size
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
        dp[i][j] = if (x[i] == y[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
    }
    val out = BooleanArray(n)
    var i = 0
    var j = 0
    while (i < n && j < m) {
        when {
            x[i] == y[j] -> { out[i] = true; i++; j++ }
            dp[i + 1][j] >= dp[i][j + 1] -> i++
            else -> j++
        }
    }
    return out
}

/**
 * Marks words of [text] that are missing from [other]. With [onlyKeys], only the given key words are marked
 * (used for modern-English versions, where every "thee" would otherwise differ).
 */
fun markDifferences(text: String, other: String, mark: Color, onlyKeys: Set<String>? = null): AnnotatedString {
    val words = WORD.findAll(text).toList()
    val matched = matchedWords(words.map { it.value }, WORD.findAll(other).map { it.value }.toList())
    return buildAnnotatedString {
        var last = 0
        words.forEachIndexed { i, m ->
            append(text.substring(last, m.range.first))
            val key = norm(m.value)
            val flag = !matched[i] && (onlyKeys == null || key in onlyKeys || (key == "sin" && "sins" in onlyKeys))
            if (flag) {
                withStyle(SpanStyle(color = mark, fontWeight = FontWeight.SemiBold, background = mark.copy(alpha = 0.12f))) { append(m.value) }
            } else {
                append(m.value)
            }
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
}

/** Marks words of a modern version that are not in the KJV (lighter style). */
fun markAdditions(text: String, kjv: String, mark: Color): AnnotatedString {
    val words = WORD.findAll(text).toList()
    val matched = matchedWords(words.map { it.value }, WORD.findAll(kjv).map { it.value }.toList())
    return buildAnnotatedString {
        var last = 0
        words.forEachIndexed { i, m ->
            append(text.substring(last, m.range.first))
            if (!matched[i]) withStyle(SpanStyle(color = mark, textDecoration = TextDecoration.Underline)) { append(m.value) } else append(m.value)
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
}
