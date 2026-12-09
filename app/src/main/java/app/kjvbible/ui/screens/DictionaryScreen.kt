package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kjvbible.data.WebsterHit
import app.kjvbible.data.WebsterSense
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import kotlinx.coroutines.delay

@Composable
fun DictionaryScreen(word: String) = BibleReady { DictionaryContent(word) }

@Composable
private fun DictionaryContent(start: String) {
    val bible = LocalApp.current.bible
    var query by rememberSaveable { mutableStateOf(start) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(start) {
        if (start.isNotBlank()) open = bible.websterWord(start) ?: start.lowercase()
    }
    var debounced by remember { mutableStateOf(query) }
    LaunchedEffect(query) { delay(200); debounced = query }
    val hits by produceState(emptyList<WebsterHit>(), debounced) { value = bible.websterSearch(debounced) }

    StudyScaffold("Webster's 1828", open?.replaceFirstChar { it.uppercase() } ?: "American Dictionary of the English Language") { pad ->
        AnimatedContent(open, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "dict", modifier = Modifier.padding(pad)) { word ->
            if (word != null) {
                Entry(word, onBack = { open = null })
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                    item { SearchField(query, "Look up a word, or words in a definition", { query = it }) }
                    if (query.isBlank()) {
                        item {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                                Text(
                                    "Noah Webster's 1828 dictionary defines English words as they were understood close to the time of the King James Bible, often with Scripture as the example.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(12.dp))
                                Text("KJV words worth looking up", style = MaterialTheme.typography.titleSmall)
                            }
                        }
                        items(listOf("charity", "conversation", "prevent", "let", "quick", "meat", "suffer", "peculiar", "atonement", "grace", "faith", "righteousness")) { w ->
                            Text(
                                w.replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().clickable { open = w }.padding(horizontal = 20.dp, vertical = 10.dp),
                            )
                        }
                    }
                    items(hits, key = { it.word }) { h ->
                        Column(Modifier.fillMaxWidth().clickable { open = h.word }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Text(h.word.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
                            Text(h.snippet, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Entry(word: String, onBack: () -> Unit) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val senses by produceState<List<WebsterSense>?>(null, word) { value = bible.webster(word) }
    val kjvCount by produceState(0, word) { value = bible.kjvVerseCount(word) }
    val link = MaterialTheme.colorScheme.primary
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(word.uppercase(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    senses?.firstOrNull()?.let { s ->
                        listOfNotNull(s.pos.ifBlank { null }, s.etymology.ifBlank { null }).forEach {
                            Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
                        }
                    }
                    Row {
                        if (kjvCount > 0) {
                            TextButton(onClick = { nav.go(Routes.concordance(word)) }) {
                                Icon(Icons.Outlined.Spellcheck, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("In $kjvCount KJV verses")
                            }
                        }
                        TextButton(onClick = { nav.go(Routes.ask(0, "What does \"$word\" mean in the King James Bible?")) }) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ask")
                        }
                    }
                }
            }
        }
        val list = senses
        if (list != null && list.isEmpty()) {
            item { Text("No entry for \"$word\".", modifier = Modifier.padding(16.dp)) }
        }
        items(list.orEmpty(), key = { it.sense }) { s ->
            Column(Modifier.padding(vertical = 8.dp)) {
                if (s.sense > 1 && s.pos.isNotBlank() && list!!.getOrNull(s.sense - 2)?.pos != s.pos) {
                    Text(s.pos, style = MaterialTheme.typography.labelLarge, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.secondary)
                }
                val text = remember(s, link) {
                    val base = "${s.sense}. ${s.definition}"
                    buildAnnotatedString {
                        append(base)
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold), 0, "${s.sense}.".length)
                        app.assistant.referenceSpans(base).forEach { (r, id) ->
                            addStyle(SpanStyle(color = link, fontWeight = FontWeight.SemiBold), r.first, r.last + 1)
                            addStringAnnotation("ref", id.toString(), r.first, r.last + 1)
                        }
                    }
                }
                @Suppress("DEPRECATION")
                ClickableText(text, style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)) { off ->
                    text.getStringAnnotations("ref", off, off).firstOrNull()?.item?.toIntOrNull()?.let { id ->
                        nav.read(bookOf(id), chapterOf(id), verseOf(id))
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
        item {
            TextButton(onClick = onBack, modifier = Modifier.padding(top = 8.dp)) { Text("Search another word") }
            Text(
                "Webster's 1828 American Dictionary of the English Language, public domain. Text from an OCR edition and may have small errors.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }
}
