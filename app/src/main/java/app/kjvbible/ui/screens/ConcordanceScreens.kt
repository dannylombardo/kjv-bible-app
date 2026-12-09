package app.kjvbible.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kjvbible.data.CrossRef
import app.kjvbible.data.Hit
import app.kjvbible.data.LexEntry
import app.kjvbible.data.Rendering
import app.kjvbible.data.Verse
import app.kjvbible.data.VocabWord
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseId
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.components.BookDistribution
import app.kjvbible.ui.components.RenderingChips
import app.kjvbible.ui.components.StrongBadge
import app.kjvbible.ui.components.emphasizeWords
import app.kjvbible.ui.components.htmlToAnnotated
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudyScaffold(title: String, subtitle: String? = null, content: @Composable (PaddingValues) -> Unit) {
    val nav = LocalNavigator.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        subtitle?.let {
                            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
        content = content,
    )
}

@Composable
internal fun SearchField(value: String, placeholder: String, onChange: (String) -> Unit, onSearch: () -> Unit = {}) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            AnimatedVisibility(value.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Clear") }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

private fun bookCounts(bible: app.kjvbible.data.BibleRepository, verses: List<Verse>): List<Pair<String, Int>> =
    verses.groupingBy { it.book }.eachCount().toSortedMap().map { (b, n) -> (bible.book(b)?.name ?: "?") to n }

@Composable
private fun VerseHitCard(v: Verse, words: Set<String>) {
    val bible = LocalApp.current.bible
    val nav = LocalNavigator.current
    Card(
        onClick = { nav.read(v.book, v.chapter, v.verse) },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(bible.refLabel(v.id), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(emphasizeWords(v.text, words), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

// ---------------- English concordance ----------------

@Composable
fun ConcordanceScreen(initial: String) = BibleReady { ConcordanceContent(initial) }

@Composable
private fun ConcordanceContent(initial: String) {
    var word by rememberSaveable { mutableStateOf(initial.trim().lowercase()) }
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = word.isNotEmpty() && initial.isBlank()) { word = "" }
    AnimatedContent(
        targetState = word,
        transitionSpec = {
            val forward = targetState.isNotEmpty()
            (slideInHorizontally(tween(320)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(250))) togetherWith
                (slideOutHorizontally(tween(250)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(150)))
        },
        label = "concordance",
    ) { w ->
        if (w.isEmpty()) {
            WordIndex(query, onQuery = { query = it }) { word = it }
        } else {
            WordDetail(w)
        }
    }
}

@Composable
private fun WordIndex(query: String, onQuery: (String) -> Unit, onPick: (String) -> Unit) {
    val bible = LocalApp.current.bible
    val words by produceState<List<VocabWord>?>(null, query) {
        delay(120)
        value = bible.vocab(query)
    }
    StudyScaffold("Concordance", "12,491 words in the King James Bible") { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SearchField(query, "Find a word", onQuery) { if (query.isNotBlank()) onPick(query.trim().lowercase()) }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(words.orEmpty(), key = { it.word }) { w ->
                    ListItem(
                        headlineContent = { Text(w.word, style = MaterialTheme.typography.titleMedium) },
                        trailingContent = {
                            Text(
                                "${w.count}×  ·  ${w.verses} v",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                        modifier = Modifier.animateItem().clickableRow { onPick(w.word) }.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@Composable
private fun WordDetail(word: String) {
    val bible = LocalApp.current.bible
    val nav = LocalNavigator.current
    val info by produceState<VocabWord?>(null, word) { value = bible.vocabWord(word) }
    val verses by produceState<List<Verse>?>(null, word) { value = bible.wordVerses(word) }
    val strongs by produceState(emptyList<Pair<String, Int>>(), word) { value = bible.strongsForWord(word) }
    var bookFilter by rememberSaveable(word) { mutableStateOf<Int?>(null) }
    var showAllBooks by remember { mutableStateOf(false) }
    val words = remember(word) { setOf(word) }

    StudyScaffold("“$word”", info?.let { "${it.count} times in ${it.verses} verses" }) { pad ->
        val list = verses
        if (list == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@StudyScaffold
        }
        val shown = bookFilter?.let { b -> list.filter { it.book == b } } ?: list
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (strongs.isNotEmpty()) {
                item(key = "strongs") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("Hebrew & Greek behind this word", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(strongs) { (s, n) ->
                                StrongChip(s, n) { nav.go(Routes.strongs(s)) }
                            }
                        }
                    }
                }
            }
            item(key = "dist") {
                val counts = bookCounts(bible, list)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("By book", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    BookDistribution(if (showAllBooks) counts else counts.sortedByDescending { it.second }.take(8))
                    if (counts.size > 8) {
                        TextButton(onClick = { showAllBooks = !showAllBooks }) {
                            Text(if (showAllBooks) "Show top books" else "Show all ${counts.size} books")
                        }
                    }
                }
            }
            item(key = "filter") { BookFilterRow(list, bookFilter) { bookFilter = it } }
            items(shown, key = { it.id }) { v -> VerseHitCard(v, words) }
        }
    }
}

@Composable
private fun BookFilterRow(list: List<Verse>, selected: Int?, onSelect: (Int?) -> Unit) {
    val bible = LocalApp.current.bible
    val books = remember(list) { list.map { it.book }.distinct() }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { FilterChip(selected == null, onClick = { onSelect(null) }, label = { Text("All ${list.size}") }) }
        items(books) { b ->
            FilterChip(
                selected == b,
                onClick = { onSelect(if (selected == b) null else b) },
                label = { Text("${bible.book(b)?.shortName} ${list.count { it.book == b }}") },
            )
        }
    }
}

@Composable
private fun StrongChip(strong: String, count: Int, onClick: () -> Unit) {
    val bible = LocalApp.current.bible
    val entry by produceState<LexEntry?>(null, strong) { value = bible.lexicon(strong) }
    androidx.compose.material3.Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(12.dp).width(132.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StrongBadge(strong)
                Spacer(Modifier.width(6.dp))
                Text("$count×", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text(entry?.lemma ?: "", fontFamily = FontFamily.Serif, fontSize = 20.sp, maxLines = 1)
            Text(entry?.gloss ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------------- Strong's concordance ----------------

@Composable
fun StrongsScreen(strong: String) = BibleReady { StrongsContent(app.kjvbible.data.BibleRepository.baseStrong(strong.uppercase())) }

@Composable
private fun StrongsContent(strong: String) {
    val bible = LocalApp.current.bible
    val entry by produceState<LexEntry?>(null, strong) { value = bible.lexicon(strong) }
    val renderings by produceState(emptyList<Rendering>(), strong) { value = bible.renderings(strong) }
    val hits by produceState<List<Hit>?>(null, strong) { value = bible.strongsHits(strong) }
    var filter by rememberSaveable(strong) { mutableStateOf<String?>(null) }
    var bookFilter by rememberSaveable(strong) { mutableStateOf<Int?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val hebrew = strong.startsWith("H")

    StudyScaffold(
        strong.first() + strong.drop(1).trimStart('0') + (entry?.gloss?.let { " · $it" } ?: ""),
        if (hebrew) "Hebrew · Strong's concordance" else "Greek · Strong's concordance",
    ) { pad ->
        val list = hits
        val shownHits = list.orEmpty()
            .filter { h -> filter == null || filter in h.words }
            .filter { h -> bookFilter == null || h.verse.book == bookFilter }
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "head") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(entry?.lemma ?: "", fontFamily = FontFamily.Serif, fontSize = 40.sp, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(12.dp))
                        StrongBadge(strong)
                    }
                    entry?.translit?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(entry?.gloss ?: "", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    entry?.morph?.takeIf { it.isNotBlank() }?.let {
                        Text(it.substringAfter(':'), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    entry?.definition?.takeIf { it.isNotBlank() }?.let { def ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            htmlToAnnotated(def),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expanded) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.animateContentSize(),
                        )
                        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "Full definition") }
                    }
                }
            }
            if (renderings.isNotEmpty()) {
                item(key = "render") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            "Translated in the KJV (${renderings.sumOf { it.count }} times)",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        RenderingChips(renderings) { e -> filter = if (filter == e) null else e }
                        AnimatedVisibility(filter != null) {
                            TextButton(onClick = { filter = null }) { Text("Showing “$filter” only · show all") }
                        }
                    }
                }
            }
            if (list == null) {
                item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else {
                item(key = "dist") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text("${list.size} verses · by book", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        BookDistribution(bookCounts(bible, list.map { it.verse }).sortedByDescending { it.second }.take(8))
                    }
                }
                item(key = "filter") { BookFilterRow(list.map { it.verse }, bookFilter) { bookFilter = it } }
                items(shownHits, key = { it.verse.id }) { h -> VerseHitCard(h.verse, h.words) }
            }
        }
    }
}

// ---------------- Lexicon search ----------------

@Composable
fun LexiconScreen(initial: String) = BibleReady { LexiconContent(initial) }

@Composable
private fun LexiconContent(initial: String) {
    val bible = LocalApp.current.bible
    val nav = LocalNavigator.current
    var query by rememberSaveable { mutableStateOf(initial) }
    val results by produceState<List<LexEntry>>(emptyList(), query) {
        delay(200)
        value = bible.searchLexicon(query)
    }
    StudyScaffold("Strong's lexicon", "Search by English meaning, transliteration or number") { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SearchField(query, "love, shalom, H7965, G26…", { query = it })
            if (query.isBlank()) {
                Text(
                    "Try a meaning like “grace”, a transliteration like “agape”, or a number like H430.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
                listOf("H0430" to "God (Elohim)", "H3068" to "LORD (YHWH)", "G0026" to "love (agape)", "G5485" to "grace (charis)", "H2617" to "mercy (chesed)", "G4102" to "faith (pistis)").forEach { (s, l) ->
                    ListItem(
                        headlineContent = { Text(l) },
                        leadingContent = { StrongBadge(s) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                        modifier = Modifier.clickableRow { nav.go(Routes.strongs(s)) },
                    )
                }
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(results, key = { it.strong }) { e ->
                    ListItem(
                        leadingContent = { StrongBadge(e.strong) },
                        headlineContent = { Text(e.gloss, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${e.lemma}  ·  ${e.translit}", fontFamily = FontFamily.Serif) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                        modifier = Modifier.animateItem().clickableRow { nav.go(Routes.strongs(e.strong)) },
                    )
                    HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

// ---------------- Cross references ----------------

@Composable
fun CrossRefsScreen(verse: Int) = BibleReady { CrossRefsContent(verse) }

@Composable
private fun CrossRefsContent(start: Int) {
    val bible = LocalApp.current.bible
    val nav = LocalNavigator.current
    var current by rememberSaveable { mutableStateOf(start) }
    var query by rememberSaveable { mutableStateOf("") }
    val verse by produceState<Verse?>(null, current) { value = bible.verse(current) }
    val refs by produceState<List<CrossRef>?>(null, current) { value = bible.crossRefs(current) }
    LaunchedEffect(query) {
        val r = bible.parseReference(query) ?: return@LaunchedEffect
        delay(400)
        current = verseId(r.first, r.second, r.third ?: 1)
    }
    StudyScaffold("Cross references", bible.refLabel(current)) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "field") { SearchField(query, "Look up another verse, e.g. Romans 5:8", { query = it }) }
            item(key = "verse") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text(bible.refLabel(current), style = MaterialTheme.typography.titleMedium)
                        Text(verse?.text ?: "", style = MaterialTheme.typography.bodyLarge)
                        Row {
                            TextButton(onClick = { nav.read(bookOf(current), chapterOf(current), verseOf(current)) }) {
                                Icon(Icons.AutoMirrored.Rounded.MenuBook, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Read")
                            }
                            TextButton(onClick = { nav.go(Routes.words(bookOf(current), chapterOf(current), verseOf(current))) }) {
                                Text("Hebrew / Greek")
                            }
                        }
                    }
                }
            }
            val list = refs
            if (list == null) {
                item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else if (list.isEmpty()) {
                item { Text("No cross references for this verse.", modifier = Modifier.padding(20.dp)) }
            } else {
                item {
                    Text(
                        "${list.size} related passages, most relevant first",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                val top = list.first().votes.coerceAtLeast(1)
                items(list, key = { "${it.start}-${it.end}" }) { x ->
                    Card(
                        onClick = { current = x.start; query = "" },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).animateItem(),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    bible.rangeLabel(x.start, x.end),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                RelevanceBar(x.votes.toFloat() / top)
                                IconButton(onClick = { nav.read(bookOf(x.start), chapterOf(x.start), verseOf(x.start)) }) {
                                    Icon(Icons.AutoMirrored.Rounded.MenuBook, "Read", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(x.text + if (x.end != x.start) " …" else "", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RelevanceBar(f: Float) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(5) { i ->
            Box(
                Modifier.width(5.dp).height(12.dp)
                    .then(
                        Modifier.background(
                            if (f >= (i + 0.5f) / 5f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(2.dp),
                        ),
                    ),
            )
        }
    }
}
