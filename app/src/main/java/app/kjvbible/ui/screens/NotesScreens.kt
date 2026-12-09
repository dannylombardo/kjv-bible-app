package app.kjvbible.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.Note
import app.kjvbible.data.Verse
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.components.shareText
import app.kjvbible.ui.theme.Fonts
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "John 3:16", "John 3:16-18", or "" for a general note. */
internal fun noteRef(bible: app.kjvbible.data.BibleRepository, n: Note): String = noteRef(bible, n.verseId, n.verseEnd)

internal fun noteRef(bible: app.kjvbible.data.BibleRepository, start: Int, end: Int): String = when {
    start == 0 -> ""
    end > start && chapterOf(end) == chapterOf(start) && bookOf(end) == bookOf(start) -> "${bible.refLabel(start)}-${verseOf(end)}"
    end > start -> "${bible.refLabel(start)} – ${bible.refLabel(end)}"
    else -> bible.refLabel(start)
}

private fun whenLabel(millis: Long): String {
    val d = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    return when (d.toLocalDate()) {
        today -> d.format(DateTimeFormatter.ofPattern("h:mm a"))
        today.minusDays(1) -> "Yesterday"
        else -> if (d.year == today.year) d.format(DateTimeFormatter.ofPattern("MMM d")) else d.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
    }
}

// ---------------------------------------------------------------- All notes

private enum class NoteFilter(val label: String) { ALL("All"), VERSES("On verses"), GENERAL("General") }

@Composable
fun NotesScreen() = BibleReady { NotesContent() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotesContent() {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val notes by app.user.notes.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(NoteFilter.ALL) }

    val shown = remember(notes, query, filter) {
        val q = query.trim().lowercase()
        notes.filter { n ->
            when (filter) {
                NoteFilter.ALL -> true
                NoteFilter.VERSES -> !n.isGeneral
                NoteFilter.GENERAL -> n.isGeneral
            } && (q.isEmpty() || n.title.lowercase().contains(q) || n.body.lowercase().contains(q) || noteRef(bible, n).lowercase().contains(q))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notes") },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.go(Routes.note()) },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text("New note") },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
            SearchField(query, "Search your notes", { query = it })
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NoteFilter.entries.forEach { f ->
                    val count = when (f) {
                        NoteFilter.ALL -> notes.size
                        NoteFilter.VERSES -> notes.count { !it.isGeneral }
                        NoteFilter.GENERAL -> notes.count { it.isGeneral }
                    }
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.label} ($count)") })
                }
            }
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.EditNote, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (notes.isEmpty()) "No notes yet. Tap New note for a general note, or tap a verse while reading and choose Note."
                            else "No notes match.",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (notes.isEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            FilledTonalButton(onClick = { nav.go(Routes.note()) }) { Text("Write a note") }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = pad.calculateBottomPadding() + 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(shown, key = { it.id }) { n -> NoteCard(n, Modifier.animateItem()) { nav.go(Routes.note(n.id)) } }
                }
            }
        }
    }
}

@Composable
internal fun NoteCard(n: Note, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bible = LocalApp.current.bible
    val ref = noteRef(bible, n)
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ref.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            ref,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Spacer(Modifier.weight(1f))
                Text(whenLabel(n.updated), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (n.title.isNotBlank()) {
                Text(n.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }
            if (n.body.isNotBlank()) {
                Text(
                    n.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = if (n.title.isBlank()) 8.dp else 2.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Writing a note

@Composable
fun NoteScreen(id: Long, verse: Int, end: Int) = BibleReady { NoteContent(id, verse, end) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteContent(initialId: Long, verseParam: Int, endParam: Int) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val settings by app.reader.collectAsStateWithLifecycle()
    val notes by app.user.notes.collectAsStateWithLifecycle()
    val existing = remember { notes.firstOrNull { it.id == initialId } }

    val noteId = rememberSaveable { existing?.id ?: app.user.newNoteId() }
    val verseId = existing?.verseId ?: verseParam
    val verseEnd = existing?.verseEnd ?: endParam
    var title by rememberSaveable { mutableStateOf(existing?.title ?: "") }
    var body by rememberSaveable { mutableStateOf(existing?.body ?: "") }
    var deleted by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    val verses by produceState(emptyList<Verse>(), verseId, verseEnd) {
        value = when {
            verseId == 0 -> emptyList()
            verseEnd > verseId -> bible.verses((verseId..verseEnd).toList())
            else -> listOfNotNull(bible.verse(verseId))
        }
    }

    // Save as you type, and once more on the way out. Opening a note without changing it saves nothing.
    var saved by remember { mutableStateOf((existing?.title ?: "") to (existing?.body ?: "")) }
    LaunchedEffect(title, body) {
        if (saved == (title to body)) return@LaunchedEffect
        delay(700)
        if (!deleted) {
            app.user.saveNote(noteId, verseId, verseEnd, title, body)
            saved = title to body
        }
    }
    val latest by rememberUpdatedState(Triple(noteId, title, body))
    val savedNow by rememberUpdatedState(saved)
    DisposableEffect(Unit) {
        onDispose {
            val (i, t, b) = latest
            if (!deleted && savedNow != (t to b)) app.user.saveNoteLater(i, verseId, verseEnd, t, b)
        }
    }
    LaunchedEffect(Unit) { if (existing == null) runCatching { focus.requestFocus() } }
    BackHandler { nav.back() }

    val ref = noteRef(bible, verseId, verseEnd)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (existing == null) "New note" else "Note")
                        if (ref.isNotEmpty()) Text(ref, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = {
                        val quote = verses.joinToString(" ") { it.text }
                        val text = buildString {
                            if (title.isNotBlank()) appendLine(title.trim()).appendLine()
                            if (quote.isNotEmpty()) appendLine("“$quote” — $ref (KJV)").appendLine()
                            append(body.trim())
                        }
                        shareText(context, text)
                    }) { Icon(Icons.Outlined.Share, "Share") }
                    if (existing != null || saved.first.isNotBlank() || saved.second.isNotBlank()) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete") }
                    IconButton(onClick = { nav.back() }) { Icon(Icons.Rounded.Check, "Done") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            if (verses.isNotEmpty()) {
                Surface(
                    onClick = { nav.read(bookOf(verseId), chapterOf(verseId), verseOf(verseId)) },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                ) {
                    Row(Modifier.padding(16.dp)) {
                        Box(Modifier.width(4.dp).height(44.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                verses.joinToString(" ") { if (verses.size > 1) "${it.verse} ${it.text}" else it.text },
                                fontFamily = Fonts.family(settings.font),
                                fontSize = 17.sp,
                                lineHeight = 26.sp,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text("Open $ref", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            val fieldColors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            )
            TextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text("Title") },
                textStyle = MaterialTheme.typography.headlineSmall,
                colors = fieldColors,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = body,
                onValueChange = { body = it },
                placeholder = {
                    Text(
                        if (verseId == 0) "Write anything: a sermon outline, prayer list, study notes…" else "What does this verse say to you?",
                        fontStyle = FontStyle.Italic,
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                colors = fieldColors,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp).focusRequester(focus),
            )
            if (existing != null) {
                Text(
                    "Written ${whenLabel(existing.created)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this note?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleted = true
                    app.user.deleteNote(noteId)
                    nav.back()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** Notes on this chapter, shown under the reader's selection bar and in the notes sheet. */
internal fun notesByVerse(notes: List<Note>): Map<Int, Long> {
    val out = HashMap<Int, Long>()
    notes.forEach { n -> if (!n.isGeneral && n.verseId !in out) out[n.verseId] = n.id }
    return out
}
