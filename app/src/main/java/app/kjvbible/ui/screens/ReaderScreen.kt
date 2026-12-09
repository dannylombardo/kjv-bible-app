package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.ChapterRef
import app.kjvbible.data.LastRead
import app.kjvbible.data.ReaderSettings
import app.kjvbible.data.Verse
import app.kjvbible.data.VerseLayout
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseId
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalChrome
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.components.FontPicker
import app.kjvbible.ui.components.LabeledSlider
import app.kjvbible.ui.components.PalettePicker
import app.kjvbible.ui.components.SectionTitle
import app.kjvbible.ui.components.ThemeModePicker
import app.kjvbible.ui.components.shareText
import app.kjvbible.ui.theme.HighlightColors
import app.kjvbible.ui.theme.highlightColor
import app.kjvbible.ui.theme.isDark
import app.kjvbible.ui.theme.readerTextStyle
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ReaderScreen() = BibleReady { ReaderContent() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderContent() {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val chrome = LocalChrome.current
    val scope = rememberCoroutineScope()
    val settings by app.reader.collectAsStateWithLifecycle()
    val highlights by app.user.highlights.collectAsStateWithLifecycle()
    val bookmarks by app.user.bookmarks.collectAsStateWithLifecycle()
    val dark = isDark(settings)

    val start = remember { app.position.value }
    val pagerState = rememberPagerState(initialPage = bible.chapterIndexOf(start.book, start.chapter)) { bible.chapters.size }
    var flashTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var selected by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var showStyle by remember { mutableStateOf(false) }

    val jump by app.jump.collectAsStateWithLifecycle()
    LaunchedEffect(jump) {
        val j = jump ?: return@LaunchedEffect
        val page = bible.chapterIndexOf(j.book, j.chapter)
        if (abs(page - pagerState.currentPage) <= 2) pagerState.animateScrollToPage(page) else pagerState.scrollToPage(page)
        flashTarget = if (j.verse > 0) page to j.verse else null
        app.consumeJump(j)
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { p ->
            val r = bible.chapters[p]
            val cur = app.position.value
            if (cur.book != r.book || cur.chapter != r.chapter) app.position.value = LastRead(r.book, r.chapter, 1)
            selected = selected.filter { bookOf(it) == r.book && chapterOf(it) == r.chapter }
        }
    }

    var lastSelection by remember { mutableStateOf(listOf<Int>()) }
    LaunchedEffect(selected) { if (selected.isNotEmpty()) lastSelection = selected }
    SideEffect { chrome.hiddenForSelection = selected.isNotEmpty() }
    DisposableEffect(Unit) {
        onDispose {
            chrome.visible = true
            chrome.hiddenForSelection = false
        }
    }
    val scrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -12f) chrome.visible = false else if (available.y > 12f) chrome.visible = true
                return Offset.Zero
            }
        }
    }

    val current = bible.chapters[pagerState.currentPage]
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            key = { it },
            modifier = Modifier.fillMaxSize().nestedScroll(scrollConnection),
        ) { page ->
            val ref = bible.chapters[page]
            ChapterPage(
                ref = ref,
                settings = settings,
                dark = dark,
                highlights = highlights,
                bookmarks = bookmarks.keys,
                selected = selected,
                flashVerse = flashTarget?.takeIf { it.first == page }?.second,
                onFlashDone = { flashTarget = null },
                onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                onOpenMap = { v -> nav.go(Routes.map(ref.book, ref.chapter, v)) },
                onPrev = { scope.launch { pagerState.animateScrollToPage(page - 1) } },
                onNext = { scope.launch { pagerState.animateScrollToPage(page + 1) } },
                hasPrev = page > 0,
                hasNext = page < bible.chapters.size - 1,
            )
        }

        // Floating top bar that slides away while reading.
        AnimatedVisibility(
            visible = chrome.visible || selected.isNotEmpty(),
            enter = slideInVertically(tween(260)) { -it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { -it } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(color = MaterialTheme.colorScheme.background.copy(alpha = 0.97f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { nav.go(Routes.BOOKS) }) { Icon(Icons.Rounded.GridView, "Books") }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = current,
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
                            label = "title",
                        ) { r ->
                            Surface(
                                onClick = { nav.go(Routes.BOOKS) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    bible.refLabel(r.book, r.chapter),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                    IconButton(onClick = { nav.go(Routes.map(current.book, current.chapter, 0)) }) {
                        Icon(Icons.Outlined.Map, "Map of this chapter")
                    }
                    IconButton(onClick = { showStyle = true }) { Icon(Icons.Rounded.TextFields, "Text style") }
                }
            }
        }

        // Selection actions
        AnimatedVisibility(
            visible = selected.isNotEmpty(),
            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            SelectionBar(
                selected = selected.ifEmpty { lastSelection },
                bookmarked = selected.isNotEmpty() && selected.all { it in bookmarks },
                onClear = { selected = emptyList() },
            )
        }
    }

    if (showStyle) {
        ModalBottomSheet(onDismissRequest = { showStyle = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            QuickStyle(settings) {
                showStyle = false
                nav.tab(Routes.STYLE)
            }
        }
    }
}

@Composable
private fun ChapterPage(
    ref: ChapterRef,
    settings: ReaderSettings,
    dark: Boolean,
    highlights: Map<Int, Int>,
    bookmarks: Set<Int>,
    selected: List<Int>,
    flashVerse: Int?,
    onFlashDone: () -> Unit,
    onToggle: (Int) -> Unit,
    onOpenMap: (Int) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    hasPrev: Boolean,
    hasNext: Boolean,
) {
    val app = LocalApp.current
    val bible = app.bible
    val verses by produceState<List<Verse>?>(null, ref) { value = bible.chapter(ref.book, ref.chapter) }
    val placeVerses by produceState(emptySet<Int>(), ref) { value = bible.versesWithPlaces(ref.book, ref.chapter) }
    val listState = rememberLazyListState()
    val style = readerTextStyle(settings)
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 110.dp

    LaunchedEffect(verses, flashVerse) {
        val v = flashVerse ?: return@LaunchedEffect
        if (verses != null && settings.layout == VerseLayout.VERSE_PER_LINE) {
            listState.scrollToItem((v).coerceAtMost(verses!!.size))
        }
    }

    val list = verses ?: run {
        Box(Modifier.fillMaxSize())
        return
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = settings.margin.dp, end = settings.margin.dp, top = top, bottom = bottom),
    ) {
        item(key = "header") { ChapterHeader(ref) }
        if (settings.layout == VerseLayout.VERSE_PER_LINE) {
            itemsIndexed(list, key = { _, v -> v.verse }) { _, v ->
                VerseRow(
                    verse = v,
                    style = style,
                    settings = settings,
                    highlight = highlights[v.id]?.let { highlightColor(it, dark) },
                    selected = v.id in selected,
                    bookmarked = v.id in bookmarks,
                    hasPlace = v.verse in placeVerses,
                    flash = flashVerse == v.verse,
                    onFlashDone = onFlashDone,
                    onClick = { onToggle(v.id) },
                    onOpenMap = { onOpenMap(v.verse) },
                )
            }
        } else {
            item(key = "paragraph") {
                ParagraphChapter(list, style, settings, dark, highlights, bookmarks, selected, onToggle)
                if (flashVerse != null) LaunchedEffect(Unit) { onFlashDone() }
            }
        }
        item(key = "footer") {
            Row(
                Modifier.fillMaxWidth().padding(top = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (hasPrev) {
                    OutlinedButton(onClick = onPrev) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Previous")
                    }
                } else {
                    Spacer(Modifier)
                }
                if (hasNext) {
                    FilledTonalButton(onClick = onNext) {
                        Text("Next chapter")
                        Spacer(Modifier.size(8.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterHeader(ref: ChapterRef) {
    val bible = LocalApp.current.bible
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            (bible.book(ref.book)?.name ?: "").uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 3.sp),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            "${ref.chapter}",
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 52.sp, fontWeight = FontWeight.Light),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Box(
            Modifier.padding(top = 6.dp).size(width = 36.dp, height = 3.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        )
    }
}

/** Appends KJV text, rendering [bracketed] supplied words in italics. */
private fun AnnotatedString.Builder.appendKjv(text: String) {
    var i = 0
    while (i < text.length) {
        val open = text.indexOf('[', i)
        if (open < 0) {
            append(text.substring(i)); return
        }
        val close = text.indexOf(']', open)
        if (close < 0) {
            append(text.substring(i)); return
        }
        append(text.substring(i, open))
        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(open + 1, close)) }
        i = close + 1
    }
}

@Composable
private fun VerseRow(
    verse: Verse,
    style: TextStyle,
    settings: ReaderSettings,
    highlight: Color?,
    selected: Boolean,
    bookmarked: Boolean,
    hasPlace: Boolean,
    flash: Boolean,
    onFlashDone: () -> Unit,
    onClick: () -> Unit,
    onOpenMap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val flashAlpha = remember { Animatable(0f) }
    LaunchedEffect(flash) {
        if (flash) {
            flashAlpha.animateTo(1f, tween(280))
            delay(900)
            flashAlpha.animateTo(0f, tween(900))
            onFlashDone()
        }
    }
    val bg by animateColorAsState(
        when {
            selected -> colors.primary.copy(alpha = 0.12f)
            highlight != null -> highlight
            else -> Color.Transparent
        },
        tween(250),
        label = "verseBg",
    )
    val dropCap = settings.dropCap && verse.verse == 1
    val text = buildAnnotatedString {
        if (dropCap) {
            withStyle(SpanStyle(fontSize = 2.1.em, fontWeight = FontWeight.SemiBold, color = colors.primary)) {
                append(verse.text.take(1))
            }
            appendKjv(verse.text.drop(1))
        } else {
            if (settings.showVerseNumbers) {
                withStyle(
                    SpanStyle(
                        fontSize = 0.62.em,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                        baselineShift = BaselineShift(0.35f),
                    ),
                ) { append("${verse.verse}") }
                append(" ")
            }
            appendKjv(verse.text)
        }
        if (bookmarked) {
            append(" ")
            appendInlineContent("bm", "[bookmark]")
        }
        if (hasPlace) {
            append(" ")
            appendInlineContent("pin", "[map]")
        }
    }
    val inline = mapOf(
        "pin" to InlineTextContent(Placeholder(1.05.em, 1.05.em, PlaceholderVerticalAlign.TextCenter)) {
            Icon(
                Icons.Rounded.Place,
                contentDescription = "Show on map",
                tint = colors.tertiary,
                modifier = Modifier.fillMaxSize().clip(CircleShape).clickable(onClick = onOpenMap),
            )
        },
        "bm" to InlineTextContent(Placeholder(0.9.em, 0.9.em, PlaceholderVerticalAlign.TextCenter)) {
            Icon(Icons.Rounded.Bookmark, contentDescription = "Bookmarked", tint = colors.primary, modifier = Modifier.fillMaxSize())
        },
    )
    Text(
        text = text,
        inlineContent = inline,
        style = style.copy(
            color = colors.onBackground,
            textAlign = if (settings.justify) TextAlign.Justify else TextAlign.Start,
            textDecoration = if (selected) TextDecoration.Underline else null,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = (settings.verseSpacing / 2).dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .background(colors.tertiary.copy(alpha = 0.22f * flashAlpha.value))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun ParagraphChapter(
    verses: List<Verse>,
    style: TextStyle,
    settings: ReaderSettings,
    dark: Boolean,
    highlights: Map<Int, Int>,
    bookmarks: Set<Int>,
    selected: List<Int>,
    onToggle: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ranges = remember(verses) { ArrayList<Pair<IntRange, Int>>() }
    val text = buildAnnotatedString {
        ranges.clear()
        verses.forEachIndexed { i, v ->
            val start = length
            val hl = highlights[v.id]?.let { highlightColor(it, dark) }
            val sel = v.id in selected
            withStyle(
                SpanStyle(
                    background = when {
                        sel -> colors.primary.copy(alpha = 0.14f)
                        hl != null -> hl
                        else -> Color.Unspecified
                    },
                    textDecoration = if (sel) TextDecoration.Underline else null,
                ),
            ) {
                if (settings.dropCap && i == 0) {
                    withStyle(SpanStyle(fontSize = 2.1.em, fontWeight = FontWeight.SemiBold, color = colors.primary)) {
                        append(v.text.take(1))
                    }
                    appendKjv(v.text.drop(1))
                } else {
                    if (settings.showVerseNumbers) {
                        withStyle(
                            SpanStyle(
                                fontSize = 0.62.em,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                                baselineShift = BaselineShift(0.35f),
                                background = Color.Unspecified,
                            ),
                        ) { append("${v.verse}") }
                        append(" ")
                    }
                    appendKjv(v.text)
                }
                if (v.id in bookmarks) append(" ✦")
            }
            ranges += (start until length) to v.id
            append(" ")
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        style = style.copy(
            color = colors.onBackground,
            textAlign = if (settings.justify) TextAlign.Justify else TextAlign.Start,
        ),
        onTextLayout = { layout = it },
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(verses) {
                detectTapGestures { pos ->
                    val l = layout ?: return@detectTapGestures
                    val offset = l.getOffsetForPosition(pos)
                    ranges.firstOrNull { offset in it.first }?.let { onToggle(it.second) }
                }
            },
    )
}

@Composable
private fun SelectionBar(selected: List<Int>, bookmarked: Boolean, onClear: () -> Unit) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sorted = selected.sorted()
    if (sorted.isEmpty()) return
    val label = remember(sorted) { selectionLabel(bible.refLabel(bookOf(sorted.first()), chapterOf(sorted.first())), sorted) }

    suspend fun selectedText(): String {
        val verses = bible.verses(sorted)
        val body = verses.joinToString(" ") { if (verses.size > 1) "${it.verse} ${it.text}" else it.text }
        return "“$body”\n— $label (KJV)"
    }

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 8.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, "Clear selection") }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(HighlightColors) { i, c ->
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(c)
                            .clickable { app.user.setHighlight(sorted, i); onClear() },
                    )
                }
                item {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { app.user.setHighlight(sorted, null); onClear() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.FormatColorReset, "Remove highlight", Modifier.size(20.dp)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ActionButton(if (bookmarked) Icons.Rounded.BookmarkRemove else Icons.Outlined.BookmarkAdd, if (bookmarked) "Unsave" else "Save") {
                    app.user.toggleBookmarks(sorted); onClear()
                }
                ActionButton(Icons.Outlined.ContentCopy, "Copy") {
                    scope.launch { clipboard.setText(AnnotatedString(selectedText())); onClear() }
                }
                ActionButton(Icons.Outlined.Share, "Share") {
                    scope.launch { shareText(context, selectedText()) }
                }
                ActionButton(Icons.Outlined.Translate, "Original") {
                    val id = sorted.first()
                    nav.go(Routes.words(bookOf(id), chapterOf(id), verseOf(id)))
                }
                ActionButton(Icons.Outlined.Map, "Map") {
                    val id = sorted.first()
                    nav.go(Routes.map(bookOf(id), chapterOf(id), if (sorted.size == 1) verseOf(id) else 0))
                }
            }
        }
    }
}

private fun selectionLabel(chapterLabel: String, ids: List<Int>): String {
    val nums = ids.map { verseOf(it) }
    val parts = ArrayList<String>()
    var i = 0
    while (i < nums.size) {
        var j = i
        while (j + 1 < nums.size && nums[j + 1] == nums[j] + 1) j++
        parts += if (j > i) "${nums[i]}–${nums[j]}" else "${nums[i]}"
        i = j + 1
    }
    return "$chapterLabel:${parts.joinToString(", ")}"
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label)
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun QuickStyle(settings: ReaderSettings, onMore: () -> Unit) {
    val app = LocalApp.current
    Column(Modifier.padding(bottom = 24.dp)) {
        LabeledSlider("Text size", settings.fontSize, "${settings.fontSize.toInt()}", 12f..40f) { v ->
            app.updateReader { it.copy(fontSize = v) }
        }
        LabeledSlider("Line spacing", settings.lineHeight, "%.2f".format(settings.lineHeight), 1.1f..2.4f) { v ->
            app.updateReader { it.copy(lineHeight = v) }
        }
        SectionTitle("Font")
        FontPicker(settings) { k -> app.updateReader { it.copy(font = k) } }
        SectionTitle("Colors")
        PalettePicker(settings) { k -> app.updateReader { it.copy(palette = k) } }
        Spacer(Modifier.height(16.dp))
        ThemeModePicker(settings) { m -> app.updateReader { it.copy(themeMode = m) } }
        TextButton(onClick = onMore, modifier = Modifier.align(Alignment.End).padding(end = 12.dp, top = 8.dp)) {
            Text("All style options")
        }
    }
}
