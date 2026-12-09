package app.kjvbible.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.kjvbible.ui.LocalApp

/** Renders a tiny subset of HTML (<b>, <i>, <strong>, <em>) into styled text. */
fun htmlToAnnotated(html: String): AnnotatedString = buildAnnotatedString {
    var bold = 0
    var italic = 0
    var i = 0
    val text = html.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "‹").replace("&gt;", "›")
    while (i < text.length) {
        if (text[i] == '<') {
            val end = text.indexOf('>', i)
            if (end > i) {
                when (text.substring(i + 1, end).trim().lowercase()) {
                    "b", "strong" -> bold++
                    "/b", "/strong" -> bold = maxOf(0, bold - 1)
                    "i", "em" -> italic++
                    "/i", "/em" -> italic = maxOf(0, italic - 1)
                }
                i = end + 1
                continue
            }
        }
        val next = text.indexOf('<', i).let { if (it < 0) text.length else it }
        val chunk = text.substring(i, if (next == i) i + 1 else next)
        if (bold > 0 || italic > 0) {
            pushStyle(
                SpanStyle(
                    fontWeight = if (bold > 0) FontWeight.SemiBold else null,
                    fontStyle = if (italic > 0) FontStyle.Italic else null,
                ),
            )
            append(chunk)
            pop()
        } else {
            append(chunk)
        }
        i += chunk.length
    }
}

fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, null))
}

/** Waits until the Bible database is ready, showing a friendly first-run message. */
@Composable
fun BibleReady(content: @Composable () -> Unit) {
    val app = LocalApp.current
    val ready = produceState(app.bible.books.isNotEmpty()) {
        app.bible.warmUp()
        value = true
    }
    if (ready.value) {
        content()
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text(
                    "Preparing your Bible…",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }
    }
}
