package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.kjvbible.data.Verse
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.components.BibleReady
import kotlinx.coroutines.delay

@Composable
fun SearchScreen() = BibleReady { SearchContent() }

@Composable
private fun SearchContent() {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    var query by rememberSaveable { mutableStateOf("") }
    var testament by rememberSaveable { mutableIntStateOf(-1) }
    var results by remember { mutableStateOf<List<Verse>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val reference = remember(query) { bible.parseReference(query) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    LaunchedEffect(query, testament) {
        if (query.trim().length < 2) {
            results = null; return@LaunchedEffect
        }
        loading = true
        delay(250)
        results = bible.search(query, testament.takeIf { it >= 0 })
        loading = false
    }
    val terms = remember(query) {
        query.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.length >= 2 }
    }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Search", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Words, a phrase in \"quotes\", or John 3:16") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                AnimatedVisibility(query.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                    IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
        )
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(-1 to "Whole Bible", 0 to "Old Testament", 1 to "New Testament").forEach { (t, label) ->
                FilterChip(selected = testament == t, onClick = { testament = t }, label = { Text(label) })
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom)) {
            if (reference != null) {
                item(key = "ref") {
                    val (b, c, v) = reference
                    Card(
                        onClick = { nav.read(b, c, v ?: 0) },
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).animateItem(),
                    ) {
                        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Go to ${bible.refLabel(b, c, v)}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null)
                        }
                    }
                }
            }
            val list = results
            item(key = "count") {
                AnimatedContent(
                    targetState = list?.size,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                    label = "count",
                ) { n ->
                    when {
                        n == null -> if (query.isBlank()) EmptyHint() else Spacer(Modifier.size(1.dp))
                        n == 0 -> Text("No verses found", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp))
                        else -> Text(
                            if (n >= 1000) "1,000+ verses" else "$n verse${if (n == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            }
            if (list != null) {
                items(list, key = { it.id }) { v ->
                    Card(
                        onClick = { nav.read(v.book, v.chapter, v.verse) },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(bible.refLabel(v.id), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(emphasize(v.text, terms, MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint() {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Search, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
        Text(
            "Search all 31,102 verses of the King James Bible.\nTry: grace, \"the Lord is my shepherd\", or Romans 8.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(24.dp),
        )
    }
}

private fun emphasize(text: String, terms: List<String>, color: androidx.compose.ui.graphics.Color): AnnotatedString {
    if (terms.isEmpty()) return AnnotatedString(text)
    val pattern = Regex("\\b(" + terms.joinToString("|") { Regex.escape(it) } + ")[\\p{L}']*", RegexOption.IGNORE_CASE)
    return buildAnnotatedString {
        var last = 0
        pattern.findAll(text).forEach { m ->
            append(text.substring(last, m.range.first))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color)) { append(m.value) }
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
}
