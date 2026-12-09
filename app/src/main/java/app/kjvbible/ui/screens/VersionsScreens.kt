package app.kjvbible.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kjvbible.data.AltVerse
import app.kjvbible.data.DefenseContent
import app.kjvbible.data.DefenseTopic
import app.kjvbible.data.DefenseVerse
import app.kjvbible.data.Verse
import app.kjvbible.data.VersionInfo
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseId
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.components.markAdditions
import app.kjvbible.ui.components.markDifferences
import kotlinx.coroutines.delay

/** Words a modern version is marked on: full word diff for the ASV (same old English), key words only for the BSB. */
private fun keyOnly(code: String) = code != "ASV"

@Composable
private fun VersionChips(versions: List<VersionInfo>, selected: Int, onPick: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(versions, key = { it.id }) { v ->
            FilterChip(
                selected = v.id == selected,
                onClick = { onPick(v.id) },
                label = { Text("KJV vs ${v.code}") },
                leadingIcon = if (v.id == selected) ({ Icon(Icons.AutoMirrored.Rounded.CompareArrows, null, Modifier.size(18.dp)) }) else null,
            )
        }
    }
}

/** KJV and another version, one above the other, with the KJV words the other version leaves out marked in red. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompareBlock(kjv: String, alt: AltVerse?, version: VersionInfo?, modifier: Modifier = Modifier) {
    val mark = MaterialTheme.colorScheme.error
    val add = MaterialTheme.colorScheme.tertiary
    val code = version?.code ?: ""
    Column(modifier) {
        if (alt != null && (alt.dropped.isNotEmpty() || alt.missing)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                if (alt.missing) Badge("Verse removed in $code", mark)
                alt.dropped.forEach { Badge("\"$it\" missing", mark) }
            }
        }
        Label("KJV")
        val kjvText = remember(kjv, alt, code) {
            if (alt == null) androidx.compose.ui.text.AnnotatedString(kjv)
            else if (alt.missing) markDifferences(kjv, "", mark)
            else markDifferences(kjv, alt.text, mark, if (keyOnly(code)) alt.dropped.toSet() else null)
        }
        Text(kjvText, style = MaterialTheme.typography.bodyLarge)
        if (version != null) {
            Spacer(Modifier.height(10.dp))
            Label(code)
            if (alt == null || alt.missing) {
                Text(
                    "This verse is not in the ${version.name}.",
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = FontStyle.Italic,
                    color = mark,
                )
            } else {
                val altText = remember(alt, kjv, code) {
                    if (keyOnly(code)) androidx.compose.ui.text.AnnotatedString(alt.text) else markAdditions(alt.text, kjv, add)
                }
                Text(altText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 2.dp),
    )
}

@Composable
private fun Badge(text: String, color: Color) {
    Box(Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

// ---------------------------------------------------------------- Compare a chapter

@Composable
fun CompareScreen(book: Int, chapter: Int, verse: Int) = BibleReady { CompareContent(book, chapter, verse) }

@Composable
private fun CompareContent(startBook: Int, startChapter: Int, startVerse: Int) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    var book by rememberSaveable { mutableIntStateOf(startBook.coerceAtLeast(1)) }
    var chapter by rememberSaveable { mutableIntStateOf(startChapter.coerceAtLeast(1)) }
    var version by rememberSaveable { mutableIntStateOf(1) }
    var onlyDiffs by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val versions by produceState(emptyList<VersionInfo>()) { value = bible.versions() }
    val verses by produceState(emptyList<Verse>(), book, chapter) { value = bible.chapter(book, chapter) }
    val alt by produceState(emptyMap<Int, AltVerse>(), book, chapter, version) { value = bible.altChapter(version, book, chapter) }
    val info = versions.firstOrNull { it.id == version }
    val listState = rememberLazyListState()
    LaunchedEffect(query) {
        val r = bible.parseReference(query) ?: return@LaunchedEffect
        delay(400)
        book = r.first; chapter = r.second
    }
    var scrolled by remember { mutableStateOf(false) }
    LaunchedEffect(verses) {
        if (!scrolled && startVerse > 1 && verses.isNotEmpty() && book == startBook && chapter == startChapter) {
            scrolled = true
            listState.scrollToItem(3 + (startVerse - 1).coerceAtMost(verses.size - 1))
        }
    }
    val shown = if (onlyDiffs) verses.filter { v -> alt[v.verse]?.let { it.missing || it.dropped.isNotEmpty() } == true } else verses
    val refs = bible.chapters
    val idx = bible.chapterIndexOf(book, chapter)

    StudyScaffold("Compare versions", bible.refLabel(book, chapter)) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "field") { SearchField(query, "Go to a chapter, e.g. Colossians 1", { query = it }) }
            item(key = "controls") {
                Column {
                    VersionChips(versions, version) { version = it }
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { refs.getOrNull(idx - 1)?.let { book = it.book; chapter = it.chapter } }, enabled = idx > 0) {
                            Icon(Icons.Rounded.ChevronLeft, "Previous chapter")
                        }
                        Text(bible.refLabel(book, chapter), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        FilterChip(selected = onlyDiffs, onClick = { onlyDiffs = !onlyDiffs }, label = { Text("Only changes") })
                        IconButton(onClick = { refs.getOrNull(idx + 1)?.let { book = it.book; chapter = it.chapter } }, enabled = idx < refs.size - 1) {
                            Icon(Icons.Rounded.ChevronRight, "Next chapter")
                        }
                    }
                }
            }
            item(key = "legend") {
                Text(
                    if (info?.code == "ASV") "Red words are in the KJV but not in the ASV. Underlined words are the ASV's own."
                    else "Red marks the KJV key words (God, Lord, Jesus, Christ, blood...) and verses the ${info?.code ?: ""} leaves out.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            if (shown.isEmpty() && verses.isNotEmpty()) {
                item(key = "none") {
                    Text(
                        "No key words or verses are left out in this chapter.",
                        modifier = Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(shown, key = { it.id }) { v ->
                val a = alt[v.verse]
                val changed = a != null && (a.missing || a.dropped.isNotEmpty())
                Card(
                    onClick = { nav.read(v.book, v.chapter, v.verse) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (changed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).animateItem(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Verse ${v.verse}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 6.dp))
                        CompareBlock(v.text, a, info)
                    }
                }
            }
            if (info != null) {
                item(key = "about") {
                    Text(
                        "${info.name}: ${info.about}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Defending the KJV

@Composable
fun DefenseScreen() = BibleReady { DefenseContentScreen() }

private fun topicIcon(key: String): ImageVector = when (key) {
    "blood" -> Icons.Rounded.WaterDrop
    "jesus" -> Icons.Rounded.Person
    "salvation" -> Icons.Rounded.Favorite
    "words" -> Icons.Rounded.FormatQuote
    else -> Icons.Rounded.DataObject
}

@Composable
private fun DefenseContentScreen() {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    var history by rememberSaveable { mutableStateOf(false) }
    val counts by produceState(emptyMap<String, Int>()) { value = bible.changeCounts(1) }
    StudyScaffold("Defending the KJV") { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item(key = "hero") {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Why the King James Bible", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Spacer(Modifier.height(8.dp))
                        Text(DefenseContent.INTRO, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            item(key = "stats") {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("${counts[""] ?: 16}", "verses removed", Modifier.weight(1f)) { nav.go(Routes.changes(1, "")) }
                    Stat("${counts["blood"] ?: "…"}", "verses without \"blood\"", Modifier.weight(1f)) { nav.go(Routes.changes(1, "blood")) }
                    Stat("${(counts["jesus"] ?: 0) + (counts["christ"] ?: 0)}", "drop \"Jesus\" or \"Christ\"", Modifier.weight(1f)) { nav.go(Routes.changes(1, "christ")) }
                }
                Text(
                    "Counts compare the KJV with the Berean Standard Bible, which follows the same Greek text as the NIV and ESV. Tap to see each verse.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
            item(key = "topics") { Section("The verses") }
            items(DefenseContent.topics, key = { it.key }) { t ->
                NavCard(topicIcon(t.key), t.title, "${t.subtitle} · ${t.verses.size} passages") { nav.go(Routes.defense(t.key)) }
            }
            item(key = "every") {
                NavCard(Icons.Rounded.Search, "Find every change", "Every verse where a modern version drops a key word") {
                    nav.go(Routes.changes(1, "blood"))
                }
            }
            item(key = "compare") {
                NavCard(Icons.AutoMirrored.Rounded.CompareArrows, "Compare any chapter", "KJV side by side with the BSB or ASV") {
                    val p = app.position.value
                    nav.go(Routes.compare(p.book, p.chapter, 0))
                }
            }
            item(key = "why") { Section("Why it matters") }
            items(DefenseContent.arguments, key = { it.title }) { a ->
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(a.title, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(a.text, style = MaterialTheme.typography.bodyMedium)
                        if (a.refs.isNotEmpty()) RefRow(a.refs)
                    }
                }
            }
            item(key = "texts") { Section("Two Greek texts") }
            item(key = "textsBody") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                ) { Text(DefenseContent.TWO_TEXTS, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp)) }
            }
            item(key = "hist") { Section("History") }
            val events = if (history) DefenseContent.history else DefenseContent.history.take(5)
            items(events, key = { it.year + it.title }) { e -> Timeline(e.year, e.title, e.text) }
            if (!history) {
                item(key = "more") {
                    TextButton(onClick = { history = true }, modifier = Modifier.padding(start = 52.dp)) {
                        Icon(Icons.Rounded.History, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Show the full timeline")
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp),
    )
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f), modifier = modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, minLines = 2)
        }
    }
}

@Composable
private fun NavCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Timeline(year: String, title: String, text: String) {
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 6.dp).size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            Box(Modifier.width(2.dp).height(96.dp).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Column(Modifier.weight(1f).padding(bottom = 14.dp)) {
            Text(year, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RefRow(ids: List<Int>) {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
        ids.forEach { id ->
            Surface(
                onClick = { nav.read(bookOf(id), chapterOf(id), verseOf(id)) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.padding(bottom = 6.dp),
            ) {
                Text(app.bible.refLabel(id), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- One topic

@Composable
fun DefenseTopicScreen(key: String) = BibleReady {
    val topic = DefenseContent.topics.firstOrNull { it.key == key } ?: DefenseContent.topics.first()
    TopicContent(topic)
}

@Composable
private fun TopicContent(topic: DefenseTopic) {
    val bible = LocalApp.current.bible
    var version by rememberSaveable { mutableIntStateOf(1) }
    val versions by produceState(emptyList<VersionInfo>()) { value = bible.versions() }
    val ids = remember(topic) {
        topic.verses.flatMap { d -> if (d.end > d.id) (d.id..d.end).filter { verseOf(it) in 1..200 } else listOf(d.id) }
    }
    val kjv by produceState(emptyMap<Int, Verse>(), topic) { value = expandRange(bible, topic.verses).associateBy { it.id } }
    val alt by produceState(emptyMap<Int, AltVerse>(), topic, version) { value = bible.altVerses(version, ids) }
    val info = versions.firstOrNull { it.id == version }
    StudyScaffold(topic.title, "${topic.verses.size} passages") { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "intro") {
                Text(topic.intro, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            item(key = "chips") { VersionChips(versions, version) { version = it } }
            items(topic.verses, key = { it.id }) { d ->
                DefenseVerseCard(d, kjv, alt, info)
            }
        }
    }
}

private suspend fun expandRange(bible: app.kjvbible.data.BibleRepository, list: List<DefenseVerse>): List<Verse> {
    val ids = list.flatMap { d ->
        if (d.end > d.id) {
            // A passage can cross a chapter (John 7:53 to 8:11).
            val out = ArrayList<Int>()
            var id = d.id
            while (id <= d.end) {
                out += id
                id = if (verseOf(id) >= 199) verseId(bookOf(id), chapterOf(id) + 1, 1) else id + 1
            }
            out
        } else listOf(d.id)
    }
    return bible.verses(ids)
}

@Composable
private fun DefenseVerseCard(d: DefenseVerse, kjv: Map<Int, Verse>, alt: Map<Int, AltVerse>, info: VersionInfo?) {
    val bible = LocalApp.current.bible
    val nav = LocalNavigator.current
    var expanded by rememberSaveable(d.id) { mutableStateOf(d.end == 0) }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).animateContentSize(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(
                if (d.end > d.id) "${bible.refLabel(d.id)} to ${bible.refLabel(d.end).substringAfterLast(' ')}" else bible.refLabel(d.id),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(d.title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(d.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            if (d.end > d.id) {
                val first = kjv[d.id]
                if (!expanded && first != null) {
                    CompareBlock(first.text, alt[d.id], info)
                    TextButton(onClick = { expanded = true }) { Text("Show the whole passage") }
                } else {
                    kjv.values.filter { it.id in d.id..d.end }.sortedBy { it.id }.forEach { v ->
                        Text("${chapterOf(v.id)}:${v.verse}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                        CompareBlock(v.text, alt[v.id], info, Modifier.padding(bottom = 10.dp))
                    }
                }
            } else {
                kjv[d.id]?.let { v -> CompareBlock(v.text, alt[d.id], info) }
            }
            Row {
                TextButton(onClick = { nav.read(bookOf(d.id), chapterOf(d.id), verseOf(d.id)) }) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Read")
                }
                TextButton(onClick = { nav.go(Routes.compare(bookOf(d.id), chapterOf(d.id), verseOf(d.id))) }) {
                    Icon(Icons.AutoMirrored.Rounded.CompareArrows, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Compare chapter")
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Every change

private val CHANGE_WORDS = listOf(
    "" to "Removed verses", "blood" to "blood", "jesus" to "Jesus", "christ" to "Christ", "lord" to "Lord", "god" to "God",
    "son" to "Son", "begotten" to "begotten", "firstborn" to "firstborn", "spirit" to "Spirit / Ghost", "father" to "Father",
    "hell" to "hell", "repent" to "repent", "faith" to "faith", "saved" to "saved", "sins" to "sins", "cross" to "cross",
    "virgin" to "virgin", "lucifer" to "Lucifer",
)

@Composable
fun ChangesScreen(version: Int, word: String) = BibleReady { ChangesContent(version, word) }

@Composable
private fun ChangesContent(startVersion: Int, startWord: String) {
    val bible = LocalApp.current.bible
    val nav = LocalNavigator.current
    var version by rememberSaveable { mutableIntStateOf(startVersion) }
    var word by rememberSaveable { mutableStateOf(startWord) }
    val versions by produceState(emptyList<VersionInfo>()) { value = bible.versions() }
    val counts by produceState(emptyMap<String, Int>(), version) { value = bible.changeCounts(version) }
    val ids by produceState<List<Int>?>(null, version, word) { value = bible.changes(version, word) }
    val kjv by produceState(emptyMap<Int, Verse>(), ids) { value = bible.verses(ids.orEmpty().take(400)).associateBy { it.id } }
    val alt by produceState(emptyMap<Int, AltVerse>(), ids, version) { value = bible.altVerses(version, ids.orEmpty().take(400)) }
    val info = versions.firstOrNull { it.id == version }
    val label = CHANGE_WORDS.firstOrNull { it.first == word }?.second ?: word
    StudyScaffold("Every change", info?.let { "KJV vs ${it.name}" }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "v") { VersionChips(versions, version) { version = it } }
            item(key = "w") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(CHANGE_WORDS.filter { (counts[it.first] ?: 0) > 0 }, key = { it.first }) { (k, l) ->
                        FilterChip(selected = k == word, onClick = { word = k }, label = { Text("$l  ${counts[k] ?: 0}") })
                    }
                }
            }
            item(key = "h") {
                Text(
                    when {
                        ids == null -> "Loading…"
                        word.isEmpty() -> "${ids!!.size} verses in the KJV that the ${info?.code ?: ""} leaves out completely"
                        else -> "${ids!!.size} verses where the KJV says \"$label\" and the ${info?.code ?: ""} does not, or says it fewer times"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(ids.orEmpty().take(400), key = { it }) { id ->
                val v = kjv[id] ?: return@items
                Card(
                    onClick = { nav.go(Routes.compare(v.book, v.chapter, v.verse)) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(bible.refLabel(id), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        CompareBlock(v.text, alt[id], info)
                    }
                }
            }
            if ((ids?.size ?: 0) > 400) {
                item(key = "cap") {
                    Text("Showing the first 400.", modifier = Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
