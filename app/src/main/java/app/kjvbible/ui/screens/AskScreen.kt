package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.kjvbible.ai.AiModel
import app.kjvbible.ai.AiModels
import app.kjvbible.ai.Grounding
import app.kjvbible.ai.ModelStore
import app.kjvbible.ai.Turn
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class ChatItem(val question: String) {
    var answer by mutableStateOf("")
    var grounding by mutableStateOf<Grounding?>(null)
    var done by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

@Composable
fun AskScreen(verse: Int, question: String, auto: Boolean = false) = BibleReady { AskContent(verse, question, auto) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AskContent(focusVerse: Int, initialQuestion: String, auto: Boolean) {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val assistant = app.assistant
    val store = assistant.store
    var tick by remember { mutableStateOf(0) }
    val active = remember(tick) { AiModels.byKey(store.activeKey)?.takeIf { store.isReady(it) } ?: store.installed().firstOrNull() }
    var menu by remember { mutableStateOf(false) }
    var setup by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Ask")
                        Text(
                            active?.let { "Offline study assistant · ${it.name}" } ?: "Offline study assistant",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    if (active != null) {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Models") }, onClick = { menu = false; setup = true })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (active == null || setup) {
                ModelSetup(store, onReady = { k -> store.activeKey = k; setup = false; tick++ }, onClose = if (active != null) ({ setup = false }) else null)
            } else {
                Chat(active, focusVerse, initialQuestion, auto)
            }
        }
    }
}

// ------------------------------------------------------------------ Model download

@Composable
private fun ModelSetup(store: ModelStore, onReady: (String) -> Unit, onClose: (() -> Unit)?) {
    var choice by rememberSaveable { mutableStateOf(store.activeKey ?: AiModels.all.first().key) }
    var wifiOnly by rememberSaveable { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(700); tick++ }
    }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)) {
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(8.dp))
                    Text("A study assistant that runs on your phone", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Ask questions about any verse, word or place. It looks up the KJV verses, places and Strong's entries first and answers from them, with links to read, compare, and see places on the map.",
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.height(12.dp))
                    Feature(Icons.Rounded.WifiOff, "Works offline after a one-time download")
                    Feature(Icons.Rounded.Lock, "Private: nothing you ask leaves the phone")
                }
            }
        }
        item { Text("CHOOSE A MODEL", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp)) }
        items(AiModels.all, key = { it.key }) { m ->
            val state = remember(tick, m) { store.state(m) }
            ModelCard(m, choice == m.key, state, onPick = { choice = m.key }, onUse = { onReady(m.key) }, onDelete = { store.delete(m); tick++ }, onCancel = { store.cancel(m); tick++ })
        }
        item {
            val m = AiModels.byKey(choice) ?: AiModels.all.first()
            val state = remember(tick, m) { store.state(m) }
            Column(Modifier.padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
                    Text("Download on Wi-Fi only")
                }
                when (state) {
                    is ModelStore.State.Ready -> Button(onClick = { onReady(m.key) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text("Use ${m.name}")
                    }
                    is ModelStore.State.Running -> Unit
                    else -> Button(onClick = { store.start(m, wifiOnly); tick++ }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(8.dp)); Text("Download ${m.name} (${m.sizeLabel})")
                    }
                }
                onClose?.let { TextButton(onClick = it, modifier = Modifier.align(Alignment.End)) { Text("Back to chat") } }
                Text(
                    "Models: Qwen by Alibaba, Apache 2.0 license, from Hugging Face. Answers come from a small AI model and can be wrong, so check them against the verses it shows.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun ModelCard(
    m: AiModel,
    selected: Boolean,
    state: ModelStore.State,
    onPick: () -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        onClick = onPick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(20.dp)) else Modifier),
    ) {
        Column(Modifier.padding(16.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = onPick)
                Column(Modifier.weight(1f)) {
                    Text("${m.name} · ${m.sizeLabel}", style = MaterialTheme.typography.titleMedium)
                    Text(m.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when (state) {
                is ModelStore.State.Running -> {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { if (state.total > 0) state.done.toFloat() / state.total else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${state.done / (1024 * 1024)} of ${state.total / (1024 * 1024)} MB" + (state.waiting?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                }
                is ModelStore.State.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Downloaded", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    TextButton(onClick = onUse) { Text("Use") }
                    IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Delete model") }
                }
                is ModelStore.State.Failed -> Text(state.reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
                ModelStore.State.None -> Unit
            }
        }
    }
}

// ------------------------------------------------------------------ Chat

private val SUGGESTIONS = listOf(
    "What does the Bible say about the blood of Jesus?",
    "Why does 1 Timothy 3:16 say God was manifest in the flesh?",
    "Where is Bethlehem and what happened there?",
    "What does G26 agape mean in 1 Corinthians 13?",
    "Which verses do modern versions remove?",
    "Explain John 1:1",
    "What does \"conversation\" mean in the KJV?",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chat(model: AiModel, focusVerse: Int, initialQuestion: String, auto: Boolean) {
    val app = LocalApp.current
    val bible = app.bible
    val assistant = app.assistant
    val scope = rememberCoroutineScope()
    val items = remember { mutableStateListOf<ChatItem>() }
    var input by rememberSaveable { mutableStateOf(initialQuestion) }
    var loading by remember { mutableStateOf(!assistant.isLoaded) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val listState = rememberLazyListState()
    val focus by produceState<app.kjvbible.data.Verse?>(null, focusVerse) { value = if (focusVerse > 0) bible.verse(focusVerse) else null }

    LaunchedEffect(model.key) {
        loading = true
        loadError = null
        try {
            assistant.load(model)
        } catch (t: Throwable) {
            loadError = t.message ?: t.toString()
        }
        loading = false
    }

    fun send(q: String) {
        val text = q.trim()
        if (text.isEmpty() || job?.isActive == true || loading || loadError != null) return
        input = ""
        val item = ChatItem(text)
        val history = items.filter { it.done && it.error == null }.map { Turn(it.question, it.answer) }
        items += item
        job = scope.launch {
            try {
                val g = assistant.ground(text, if (items.size == 1) focusVerse else 0)
                item.grounding = g
                assistant.ask(text, if (items.size == 1) focusVerse else 0, history, g).collect { item.answer = it }
            } catch (t: Throwable) {
                if (t !is kotlinx.coroutines.CancellationException) item.error = t.message ?: t.toString()
            } finally {
                item.done = true
            }
        }
    }
    LaunchedEffect(loading, loadError) {
        if (auto && !loading && loadError == null && items.isEmpty() && initialQuestion.isNotBlank()) send(initialQuestion)
    }
    LaunchedEffect(items.size, items.lastOrNull()?.answer?.length) {
        if (items.isNotEmpty()) listState.animateScrollToItem(items.size + 1)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(16.dp)) {
            item(key = "status") {
                AnimatedVisibility(loading || loadError != null, enter = fadeIn(), exit = fadeOut()) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (loadError != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            if (loadError != null) {
                                Text("The model could not start on this phone.", style = MaterialTheme.typography.titleSmall)
                                Text(loadError!!, style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("Loading ${model.name} model…", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
            item(key = "intro") {
                Column {
                    focus?.let { v ->
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Asking about ${bible.refLabel(v.id)}", style = MaterialTheme.typography.labelLarge)
                                Text(v.text, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    if (items.isEmpty()) {
                        Text("Try asking", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                        val sugg = if (focus != null) listOf(
                            "What does this verse mean?",
                            "Do modern versions change this verse?",
                            "What do the Greek or Hebrew words mean here?",
                            "What other verses teach the same thing?",
                        ) else SUGGESTIONS
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            sugg.forEach { s -> SuggestionChip(onClick = { send(s) }, label = { Text(s) }) }
                        }
                    }
                }
            }
            items(items, key = { it.hashCode() }) { item -> ChatBubble(item) }
            item(key = "end") { Spacer(Modifier.height(8.dp)) }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.navigationBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask about a verse, word or place") },
                    shape = RoundedCornerShape(28.dp),
                    maxLines = 4,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                val busy = job?.isActive == true
                FilledIconButton(
                    onClick = { if (busy) job?.cancel() else send(input) },
                    enabled = busy || (input.isNotBlank() && !loading && loadError == null),
                    modifier = Modifier.size(52.dp),
                ) { Icon(if (busy) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send, if (busy) "Stop" else "Send") }
            }
        }
    }
}

/** Light markdown: **bold**, *italic*, and "- " bullets. */
private fun markdown(text: String): AnnotatedString = buildAnnotatedString {
    text.lines().forEachIndexed { li, raw ->
        if (li > 0) append('\n')
        var line = raw.replace(Regex("^#{1,6}\\s*"), "")
        line = line.replace(Regex("^\\s*[-*]\\s+"), "• ")
        var i = 0
        val rx = Regex("\\*\\*(.+?)\\*\\*|\\*(.+?)\\*")
        rx.findAll(line).forEach { m ->
            append(line.substring(i, m.range.first))
            if (m.groupValues[1].isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
            else withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(m.groupValues[2]) }
            i = m.range.last + 1
        }
        append(line.substring(i))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatBubble(item: ChatItem) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp), color = MaterialTheme.colorScheme.primary, modifier = Modifier.widthIn(max = 320.dp)) {
                Text(item.question, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().animateContentSize(),
        ) {
            Column(Modifier.padding(16.dp)) {
                when {
                    item.error != null -> Text(item.error!!, color = MaterialTheme.colorScheme.error)
                    item.answer.isEmpty() && !item.done -> {
                        Text(
                            if (item.grounding == null) "Looking up verses…" else "Reading ${item.grounding!!.verses.size} verses… the first words can take up to a minute",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    else -> {
                        val linkColor = MaterialTheme.colorScheme.primary
                        val text = remember(item.answer, linkColor) {
                            val base = markdown(item.answer)
                            buildAnnotatedString {
                                append(base)
                                app.assistant.referenceSpans(base.text).forEach { (r, id) ->
                                    addStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold), r.first, r.last + 1)
                                    addStringAnnotation("ref", id.toString(), r.first, r.last + 1)
                                }
                            }
                        }
                        @Suppress("DEPRECATION")
                        ClickableText(
                            text,
                            style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        ) { off ->
                            text.getStringAnnotations("ref", off, off).firstOrNull()?.item?.toIntOrNull()?.let { id ->
                                nav.read(bookOf(id), chapterOf(id), verseOf(id))
                            }
                        }
                    }
                }
                val g = item.grounding
                if (g != null && item.done && item.error == null) {
                    val answerRefs = remember(item.answer) { app.assistant.references(item.answer, 6) }
                    val answerPlaces by produceState(emptyList<app.kjvbible.data.Place>(), item.answer) {
                        value = bible.placesNamed(item.answer)
                    }
                    val places = (g.places + answerPlaces).distinctBy { it.id }.take(4)
                    val refs = (answerRefs + g.verses.map { it.id }).distinct().take(6)
                    if (places.isNotEmpty() || refs.isNotEmpty() || g.strongs.isNotEmpty() || g.words.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            places.forEach { p ->
                                AssistChip(
                                    onClick = { nav.go(Routes.map(place = p.id)) },
                                    label = { Text(p.name) },
                                    leadingIcon = { Icon(Icons.Rounded.Map, null, Modifier.size(18.dp)) },
                                )
                            }
                            g.words.forEach { w ->
                                AssistChip(
                                    onClick = { nav.go(Routes.dictionary(w)) },
                                    label = { Text("Webster: $w") },
                                    leadingIcon = { Icon(Icons.Rounded.Language, null, Modifier.size(18.dp)) },
                                )
                            }
                            g.strongs.forEach { s ->
                                AssistChip(onClick = { nav.go(Routes.strongs(s)) }, label = { Text(s) }, leadingIcon = { Icon(Icons.Rounded.Language, null, Modifier.size(18.dp)) })
                            }
                            refs.forEach { id ->
                                AssistChip(
                                    onClick = { nav.read(bookOf(id), chapterOf(id), verseOf(id)) },
                                    label = { Text(bible.refLabel(id)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp)) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
