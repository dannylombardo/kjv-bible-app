package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.LexEntry
import app.kjvbible.data.Morph
import app.kjvbible.data.Verse
import app.kjvbible.data.Word
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseOf
import app.kjvbible.data.verseId
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.components.htmlToAnnotated
import app.kjvbible.ui.theme.Fonts
import kotlinx.coroutines.launch

private data class Ref(val book: Int, val chapter: Int, val verse: Int)

@Composable
fun WordsScreen(book: Int, chapter: Int, verse: Int) = BibleReady { WordsContent(book, chapter, verse) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WordsContent(startBook: Int, startChapter: Int, startVerse: Int) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val settings by app.reader.collectAsStateWithLifecycle()
    var bookN by rememberSaveable { mutableStateOf(startBook) }
    var chapterN by rememberSaveable { mutableStateOf(startChapter) }
    var verseN by rememberSaveable { mutableStateOf(startVerse) }
    var forward by remember { mutableStateOf(true) }
    var selectedWord by remember { mutableStateOf<Word?>(null) }
    val scope = rememberCoroutineScope()
    val ref = Ref(bookN, chapterN, verseN)
    val isHebrew = bookN <= 39

    fun go(delta: Int) {
        scope.launch {
            forward = delta > 0
            val count = bible.chapter(bookN, chapterN).size
            var b = bookN
            var c = chapterN
            var v = verseN + delta
            if (v < 1) {
                val idx = bible.chapterIndexOf(b, c) - 1
                if (idx < 0) return@launch
                val r = bible.chapters[idx]
                b = r.book; c = r.chapter; v = bible.chapter(b, c).size
            } else if (v > count) {
                val idx = bible.chapterIndexOf(b, c) + 1
                if (idx >= bible.chapters.size) return@launch
                val r = bible.chapters[idx]
                b = r.book; c = r.chapter; v = 1
            }
            bookN = b; chapterN = c; verseN = v
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(bible.refLabel(bookN, chapterN, verseN))
                        Text(
                            if (isHebrew) "Hebrew · reads right to left" else "Greek · Textus Receptus",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { nav.read(bookN, chapterN, verseN) }) { Icon(Icons.AutoMirrored.Rounded.MenuBook, "Open in reader") }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(onClick = { go(-1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous verse") }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        FilterChip(
                            selected = settings.showTranslit,
                            onClick = { app.updateReader { it.copy(showTranslit = !it.showTranslit) } },
                            label = { Text("Pronunciation") },
                        )
                    }
                    FilledTonalIconButton(onClick = { go(1) }) { Icon(Icons.Rounded.ChevronRight, "Next verse") }
                }
            }
        },
    ) { pad ->
        AnimatedContent(
            targetState = ref,
            transitionSpec = {
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(320)) { dir * it / 4 } + fadeIn(tween(260))) togetherWith
                    (slideOutHorizontally(tween(260)) { -dir * it / 4 } + fadeOut(tween(160)))
            },
            modifier = Modifier.padding(pad),
            label = "verse",
        ) { r ->
            val words by produceState<List<Word>?>(null, r) { value = bible.words(r.book, r.chapter, r.verse) }
            val verse by produceState<Verse?>(null, r) { value = bible.verse(verseId(r.book, r.chapter, r.verse)) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        verse?.text ?: "",
                        fontFamily = Fonts.family(settings.font),
                        fontSize = 18.sp,
                        lineHeight = 28.sp,
                        modifier = Modifier.padding(18.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
                val list = words
                if (list != null && list.isEmpty()) {
                    Text("No original-language words are linked to this verse.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (list != null) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (isHebrew) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            list.forEach { w ->
                                WordCard(w, settings.originalScale, settings.showTranslit, isHebrew) { selectedWord = w }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    "Tap any word for its dictionary entry. Hebrew, Greek and glosses: STEPBible.org (Tyndale House), CC BY 4.0.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    selectedWord?.let { w ->
        ModalBottomSheet(
            onDismissRequest = { selectedWord = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        ) {
            LexiconSheet(w, isHebrew, settings.originalScale) { id ->
                selectedWord = null
                nav.read(bookOf(id), chapterOf(id), verseOf(id))
            }
        }
    }
}

@Composable
private fun WordCard(w: Word, scale: Float, translit: Boolean, hebrew: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.widthIn(min = 64.dp),
    ) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                w.original,
                fontFamily = FontFamily.Serif,
                fontSize = (22 * scale).sp,
                lineHeight = (34 * scale).sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (translit && w.translit.isNotBlank()) {
                Text(
                    w.translit,
                    style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                w.gloss,
                style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Text(
                w.strong.ifBlank { " " },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    } }
}

@Composable
private fun LexiconSheet(w: Word, hebrew: Boolean, scale: Float, onOpen: (Int) -> Unit) {
    val bible = LocalApp.current.bible
    val entry by produceState<LexEntry?>(null, w.strong) { value = bible.lexicon(w.strong) }
    var showOccurrences by remember { mutableStateOf(false) }
    val occurrences by produceState(emptyList<Int>(), w.strong, showOccurrences) {
        if (showOccurrences) value = bible.occurrences(w.strong)
    }
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        item {
            Text(
                entry?.lemma?.ifBlank { null } ?: w.original,
                fontFamily = FontFamily.Serif,
                fontSize = (34 * scale).sp,
                lineHeight = (46 * scale).sp,
            )
            Text(
                listOfNotNull(entry?.translit?.ifBlank { null }, w.strong).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text(entry?.gloss ?: w.gloss, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("In this verse", style = MaterialTheme.typography.labelMedium)
                    Text("${w.original}  ·  ${w.gloss}", style = MaterialTheme.typography.bodyLarge)
                    val m = Morph.describe(w.morph)
                    if (m.isNotBlank()) Text(m, style = MaterialTheme.typography.bodyMedium)
                    Text(w.morph, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f))
                }
            }
            Spacer(Modifier.height(16.dp))
            entry?.definition?.takeIf { it.isNotBlank() }?.let { def ->
                Text("Definition", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(htmlToAnnotated(def), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
            }
            HorizontalDivider()
            TextButton(onClick = { showOccurrences = !showOccurrences }) {
                Text(if (showOccurrences) "Hide other verses" else "Find every verse with this word")
            }
        }
        if (showOccurrences) {
            item {
                Text(
                    if (occurrences.size >= 300) "First 300 verses" else "${occurrences.size} verses",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(occurrences) { id ->
                AssistChip(onClick = { onOpen(id) }, label = { Text(bible.refLabel(id)) }, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}
