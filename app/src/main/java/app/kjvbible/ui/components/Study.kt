package app.kjvbible.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kjvbible.data.LexEntry
import app.kjvbible.data.Rendering
import app.kjvbible.ui.LocalApp

/** Short Strong's entry used in sheets: word, meaning and how the KJV translated it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StrongSummary(strong: String, onOpen: () -> Unit) {
    val bible = LocalApp.current.bible
    val entry by produceState<LexEntry?>(null, strong) { value = bible.lexicon(strong) }
    val renderings by produceState(emptyList<Rendering>(), strong) { value = bible.renderings(strong) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(entry?.lemma ?: "", fontFamily = FontFamily.Serif, fontSize = 34.sp, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(12.dp))
            StrongBadge(strong)
        }
        entry?.translit?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Text(entry?.gloss ?: "", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        entry?.definition?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(8.dp))
            Text(htmlToAnnotated(it), style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        if (renderings.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                "KJV translates it ${renderings.sumOf { it.count }} times as",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            RenderingChips(renderings.take(12))
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Open in concordance") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenderingChips(renderings: List<Rendering>, onClick: ((String) -> Unit)? = null) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        renderings.forEach { r ->
            Surface(
                onClick = { onClick?.invoke(r.english) },
                enabled = onClick != null,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    buildAnnotatedString {
                        append(r.english)
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.65f), fontSize = 12.sp)) {
                            append("  ${r.count}")
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
fun StrongBadge(strong: String) {
    val label = strong.first() + strong.drop(1).trimStart('0')
    Box(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (strong.startsWith("H")) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (strong.startsWith("H")) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/** Bold-highlights whole words of [text] that appear in [words] (case-insensitive). */
@Composable
fun emphasizeWords(text: String, words: Set<String>): AnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    if (words.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var last = 0
        Regex("[A-Za-z']+").findAll(text).forEach { m ->
            if (m.value.lowercase().trim('\'') in words) {
                append(text.substring(last, m.range.first))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color)) { append(m.value) }
                last = m.range.last + 1
            }
        }
        append(text.substring(last))
    }
}

/** Horizontal bars showing how hits are spread over the books of the Bible. */
@Composable
fun BookDistribution(counts: List<Pair<String, Int>>, onBook: ((String) -> Unit)? = null) {
    val max = counts.maxOfOrNull { it.second } ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        counts.forEach { (name, n) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.weight(1f).height(10.dp)) {
                    Box(
                        Modifier.fillMaxWidth(n.toFloat() / max).height(10.dp).clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
                    )
                }
                Text("$n", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(40.dp).padding(start = 8.dp))
            }
        }
    }
}

@Composable
fun Dot(size: Int = 6) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.outline))
}
