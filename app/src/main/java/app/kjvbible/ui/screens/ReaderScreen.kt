package app.kjvbible.ui.screens

import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AssistChip
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatColorReset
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.ChapterRef
import app.kjvbible.data.LastRead
import app.kjvbible.data.ReaderSettings
import app.kjvbible.data.Token
import app.kjvbible.data.Verse
import app.kjvbible.data.TimelineItem
import app.kjvbible.data.Journey
import app.kjvbible.data.yearLabel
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
import app.kjvbible.ui.components.ChapterLength
import app.kjvbible.ui.components.ChapterScrollbar
import app.kjvbible.ui.components.FontPicker
import app.kjvbible.ui.components.LabeledSlider
import app.kjvbible.ui.components.PalettePicker
import app.kjvbible.ui.components.SectionTitle
import app.kjvbible.ui.components.StrongSummary
import app.kjvbible.ui.components.ThemeModePicker
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.FormatListNumbered
import app.kjvbible.ui.components.shareText
import app.kjvbible.ui.theme.HighlightColors
import app.kjvbible.ui.theme.highlightColor
import app.kjvbible.ui.theme.isDark
import app.kjvbible.ui.theme.readerTextStyle
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.rounded.Headphones
import app.kjvbible.ui.components.AudioBar
import app.kjvbible.ui.components.ListenButton
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    val allNotes by app.user.notes.collectAsStateWithLifecycle()
    val noted = remember(allNotes) { notesByVerse(allNotes) }
    val dark = isDark(settings)

    val start = remember { app.position.value }
    val pagerState = rememberPagerState(initialPage = bible.chapterIndexOf(start.book, start.chapter)) { bible.chapters.size }
    var flashTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var selected by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var showStyle by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var strongSheet by remember { mutableStateOf<String?>(null) }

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
    val threshold = with(LocalDensity.current) { 12.dp.toPx() }
    // Only your own scrolling comes through here, not the app moving the page itself.
    val scrollConnection = remember(threshold) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Pulling down at the top of a chapter counts too, or the bars could not be brought back there.
                chrome.scrolled(consumed.y + available.y.coerceAtLeast(0f), threshold)
                return Offset.Zero
            }
        }
    }
    // The room above the text stays as it is while the status bar is hidden, so the page doesn't jump.
    val statusBarNow = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var statusBar by remember(LocalWindowInfo.current.containerSize.width) { mutableStateOf(statusBarNow) }
    if (statusBarNow > statusBar) statusBar = statusBarNow

    // The verse being read aloud, as a verse id. When the reading moves on to the next chapter, the page turns with it.
    val reading by remember(app) {
        app.narrator.state.map { n -> n?.takeIf { it.verse > 0 }?.let { verseId(it.book, it.chapter, it.verse) } ?: 0 }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(0)
    var readChapter by remember { mutableStateOf(0) }
    LaunchedEffect(reading / 1000) {
        val before = readChapter
        readChapter = reading / 1000
        val shown = bible.chapters[pagerState.currentPage]
        if (reading != 0 && before != 0 && before == verseId(shown.book, shown.chapter, 0) / 1000) {
            pagerState.animateScrollToPage(bible.chapterIndexOf(bookOf(reading), chapterOf(reading)))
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
                top = statusBar + 72.dp,
                settings = settings,
                dark = dark,
                highlights = highlights,
                bookmarks = bookmarks.keys,
                noted = noted,
                onOpenNote = { nav.go(Routes.note(it)) },
                selected = selected,
                reading = reading,
                flashVerse = flashTarget?.takeIf { it.first == page }?.second,
                onFlashDone = { flashTarget = null },
                onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                onOpenMap = { v -> nav.go(Routes.map(ref.book, ref.chapter, v)) },
                onStrong = { strongSheet = it },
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
                    val chapterMarked = verseId(current.book, current.chapter, 0) in bookmarks
                    IconButton(onClick = { showBookmarks = true }) {
                        AnimatedContent(chapterMarked, label = "ribbon") { on ->
                            Icon(
                                if (on) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                "Bookmarks",
                                tint = if (on) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                            )
                        }
                    }
                    ListenButton(current.book, current.chapter)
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                    IconButton(onClick = {
                        app.updateReader {
                            it.copy(layout = if (it.layout == VerseLayout.PARAGRAPH) VerseLayout.VERSE_PER_LINE else VerseLayout.PARAGRAPH)
                        }
                    }) {
                        AnimatedContent(settings.layout, label = "layoutIcon") { l ->
                            Icon(
                                if (l == VerseLayout.PARAGRAPH) Icons.AutoMirrored.Rounded.Notes else Icons.Rounded.FormatListNumbered,
                                if (l == VerseLayout.PARAGRAPH) "Switch to verse by verse" else "Switch to paragraphs",
                            )
                        }
                    }
                    IconButton(onClick = { nav.go(Routes.map(current.book, current.chapter, 0)) }) {
                        Icon(Icons.Outlined.Map, "Map of this chapter")
                    }
                    IconButton(onClick = { showStyle = true }) { Icon(Icons.Rounded.TextFields, "Text style") }
                }
            }
        }

        // The bottom navigation bar slides away while you scroll; the player moves down into its place.
        val barsShown = chrome.visible && !chrome.hiddenForSelection
        val playerBottom by animateDpAsState(if (barsShown) 80.dp else 0.dp, tween(260), label = "playerBottom")
        AudioBar(
            visible = selected.isEmpty(),
            onOpenChapter = { b, c -> scope.launch { pagerState.scrollToPage(bible.chapterIndexOf(b, c)) } },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = playerBottom),
        )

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

    strongSheet?.let { strong ->
        ModalBottomSheet(onDismissRequest = { strongSheet = null }) {
            StrongSummary(strong) {
                strongSheet = null
                nav.go(Routes.strongs(strong))
            }
        }
    }

    if (showBookmarks) {
        ModalBottomSheet(onDismissRequest = { showBookmarks = false }) {
            BookmarkSheet(current, bookmarks) { b, c, v ->
                showBookmarks = false
                nav.read(b, c, v)
            }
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
    top: Dp,
    settings: ReaderSettings,
    dark: Boolean,
    highlights: Map<Int, Int>,
    bookmarks: Set<Int>,
    noted: Map<Int, Long>,
    onOpenNote: (Long) -> Unit,
    selected: List<Int>,
    reading: Int,
    flashVerse: Int?,
    onFlashDone: () -> Unit,
    onToggle: (Int) -> Unit,
    onOpenMap: (Int) -> Unit,
    onStrong: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    hasPrev: Boolean,
    hasNext: Boolean,
) {
    val app = LocalApp.current
    val bible = app.bible
    val verses by produceState<List<Verse>?>(null, ref) { value = bible.chapter(ref.book, ref.chapter) }
    val placeVerses by produceState(emptySet<Int>(), ref) { value = bible.versesWithPlaces(ref.book, ref.chapter) }
    val markup by produceState<Map<Int, List<Token>>>(emptyMap(), ref) { value = bible.markup(ref.book, ref.chapter) }
    val listState = rememberLazyListState()
    val style = readerTextStyle(settings)
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 110.dp

    LaunchedEffect(verses, flashVerse) {
        val v = flashVerse ?: return@LaunchedEffect
        if (verses != null && settings.layout == VerseLayout.VERSE_PER_LINE) {
            listState.scrollToItem((v).coerceAtMost(verses!!.size))
        }
    }

    val room = with(LocalDensity.current) { (top + 24.dp).roundToPx() }
    var readingAt by remember { mutableStateOf<Float?>(null) }
    val readingHere = if (reading / 1000 == verseId(ref.book, ref.chapter, 0) / 1000) verseOf(reading) else 0
    // Where the reading was a moment ago: a verse, or a height in the paragraphs.
    var readBefore by remember(ref, settings.layout) { mutableStateOf<Float?>(null) }
    LaunchedEffect(readingHere, readingAt, settings.layout) {
        val y = if (settings.layout == VerseLayout.PARAGRAPH) readingAt else readingHere.toFloat()
        if (readingHere == 0) readBefore = null else if (y != null) {
            val before = readBefore
            readBefore = y
            listState.follow(settings.layout == VerseLayout.PARAGRAPH, y, before, room)
        }
    }

    val list = verses ?: run {
        Box(Modifier.fillMaxSize())
        return
    }
    Box(Modifier.fillMaxSize()) {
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
                        tokens = markup[v.verse],
                        style = style,
                        settings = settings,
                        highlight = highlights[v.id]?.let { highlightColor(it, dark) },
                        selected = v.id in selected,
                        reading = v.verse == readingHere,
                        bookmarked = v.id in bookmarks,
                        noteId = noted[v.id],
                        onOpenNote = onOpenNote,
                        hasPlace = v.verse in placeVerses,
                        flash = flashVerse == v.verse,
                        onFlashDone = onFlashDone,
                        onClick = { onToggle(v.id) },
                        onStrong = onStrong,
                        onOpenMap = { onOpenMap(v.verse) },
                    )
                }
            } else {
                item(key = "paragraph") {
                    ParagraphChapter(list, markup, style, settings, dark, highlights, bookmarks, noted.keys, selected, reading, { readingAt = it }, onToggle, onStrong)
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
        ChapterScrollbar(
            listState,
            rememberChapterLength(list, markup, settings),
            Modifier.align(Alignment.TopEnd).padding(top = top, bottom = bottom, end = 3.dp).width(4.dp).fillMaxHeight(),
        )
    }
}

/**
 * Scrolls along with the reading. [to] and [from] are verse numbers, or heights in the text when it is set as paragraphs.
 * If you have scrolled away from the verse being read, the page stays where you put it.
 */
private suspend fun LazyListState.follow(paragraphs: Boolean, to: Float, from: Float?, room: Int) {
    val height = layoutInfo.viewportSize.height
    if (height == 0 || isScrollInProgress) return
    fun place(p: Float): Float? {
        val key: Any = if (paragraphs) "paragraph" else p.toInt()
        val item = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return null
        return item.offset - layoutInfo.viewportStartOffset + if (paragraphs) p else 0f
    }
    if (from != null) {
        val was = place(from)
        if (was == null || was > height || (paragraphs && was < -height / 2)) return
    }
    val at = place(to)
    if (at != null && at >= room && at <= height * 0.6f) return
    val lower = layoutInfo.beforeContentPadding - room
    when {
        at != null -> animateScrollBy(at - room)
        paragraphs -> animateScrollToItem(1, to.toInt() + lower) // The heading is item 0.
        else -> animateScrollToItem(to.toInt(), lower)
    }
}

/** The rows of [ChapterPage]'s list, for its scroll bar: heading, verses (or one block of paragraphs), and the buttons below. */
@Composable
private fun rememberChapterLength(verses: List<Verse>, markup: Map<Int, List<Token>>, settings: ReaderSettings): ChapterLength {
    val density = LocalDensity.current
    val width = LocalWindowInfo.current.containerSize.width
    return remember(verses, markup, settings, density, width) {
        val byVerse = settings.layout == VerseLayout.VERSE_PER_LINE
        val letters = verses.map { it.text.length + 1 }
        with(density) {
            ChapterLength(
                letters = listOf(0) + (if (byVerse) letters else listOf(letters.sum())) + 0,
                lineHeight = (settings.fontSize * settings.lineHeight).sp.toPx(),
                rowPadding = if (byVerse) (settings.verseSpacing + 4).dp.toPx() else 0f,
                otherHeight = 100.dp.toPx(),
                lettersPerLine = ((width - 2 * settings.margin.dp.toPx()) / (settings.fontSize * 0.48f).sp.toPx()).coerceAtLeast(1f),
            )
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
        ChapterLinks(ref)
    }
}

/** When this chapter happened and the journeys it's part of, as small tappable chips. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ChapterLinks(ref: ChapterRef) {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val events by produceState(emptyList<TimelineItem>(), ref) { value = app.bible.timelineForChapter(ref.book, ref.chapter) }
    val journeys by produceState(emptyList<Journey>(), ref) { value = app.bible.journeysForChapter(ref.book, ref.chapter) }
    if (events.isEmpty() && journeys.isEmpty()) return
    androidx.compose.foundation.layout.FlowRow(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        events.firstOrNull()?.let { e ->
            AssistChip(
                onClick = { nav.go(Routes.timeline(e.id)) },
                label = { Text("${yearLabel(e.start)} · ${e.title}", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Timeline, null, Modifier.size(16.dp)) },
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }
        journeys.take(2).forEach { j ->
            AssistChip(
                onClick = { nav.go(Routes.journeys(j.id)) },
                label = { Text(j.name, maxLines = 1) },
                leadingIcon = { Icon(Icons.Rounded.Route, null, Modifier.size(16.dp), tint = Color(j.color)) },
            )
        }
    }
}

/** Red-letter ink that reads well on the current page color. */
private fun redInk(background: Color): Color =
    if (background.luminance() > 0.45f) Color(0xFFB3261E) else Color(0xFFFF8A80)

/** Builds a verse's styled text. Returns the text and, for tagged words, their character ranges and Strong's numbers. */
private fun AnnotatedString.Builder.appendVerse(
    verse: Verse,
    tokens: List<Token>?,
    settings: ReaderSettings,
    accent: Color,
    strongColor: Color,
    first: Boolean,
    hits: MutableList<Pair<IntRange, String>>,
    redInk: Color = Color.Unspecified,
) {
    val dropCap = settings.dropCap && first
    if (!dropCap && settings.showVerseNumbers) {
        withStyle(SpanStyle(fontSize = 0.62.em, fontWeight = FontWeight.Bold, color = accent, baselineShift = BaselineShift(0.35f), background = Color.Unspecified)) {
            append("${verse.verse}")
        }
        append("\u2009")
    }
    val list = tokens ?: verse.text.split(' ').map { Token(it, emptyList(), false) }
    list.forEachIndexed { i, t ->
        if (i > 0) append(' ')
        val begin = length
        val italic = settings.showItalics && t.italic
        val red = settings.redLetters && t.red
        val wordStyle = SpanStyle(
            fontStyle = if (italic) FontStyle.Italic else null,
            color = if (red) redInk else Color.Unspecified,
        )
        if (dropCap && i == 0) {
            withStyle(SpanStyle(fontSize = 2.1.em, fontWeight = FontWeight.SemiBold, color = if (red) redInk else accent)) { append(t.word.take(1)) }
            withStyle(wordStyle) { append(t.word.drop(1)) }
        } else if (italic || red) {
            withStyle(wordStyle) { append(t.word) }
        } else {
            append(t.word)
        }
        if (t.strongs.isNotEmpty()) {
            hits += (begin until length) to t.strongs.first()
            if (settings.showStrongs) {
                withStyle(SpanStyle(fontSize = 0.5.em, color = strongColor, baselineShift = BaselineShift(0.45f), fontWeight = FontWeight.Medium)) {
                    append(t.strongs.joinToString(" ") { it.first() + it.drop(1).trimStart('0') })
                }
            }
        }
    }
}

@Composable
private fun VerseRow(
    verse: Verse,
    tokens: List<Token>?,
    style: TextStyle,
    settings: ReaderSettings,
    highlight: Color?,
    selected: Boolean,
    reading: Boolean,
    bookmarked: Boolean,
    noteId: Long?,
    onOpenNote: (Long) -> Unit,
    hasPlace: Boolean,
    flash: Boolean,
    onFlashDone: () -> Unit,
    onClick: () -> Unit,
    onStrong: (String) -> Unit,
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
            reading -> colors.tertiary.copy(alpha = 0.18f)
            highlight != null -> highlight
            else -> Color.Transparent
        },
        tween(250),
        label = "verseBg",
    )
    val hits = remember(verse, tokens, settings) { ArrayList<Pair<IntRange, String>>() }
    val text = remember(verse, tokens, settings, colors.primary, colors.tertiary, colors.background, bookmarked, hasPlace, noteId) {
        hits.clear()
        buildAnnotatedString {
            appendVerse(verse, tokens, settings, colors.primary, colors.tertiary, verse.verse == 1, hits, redInk(colors.background))
            if (bookmarked) {
                append(" ")
                appendInlineContent("bm", "[bookmark]")
            }
            if (noteId != null) {
                append(" ")
                appendInlineContent("note", "[note]")
            }
            if (hasPlace) {
                append(" ")
                appendInlineContent("pin", "[map]")
            }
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
        "note" to InlineTextContent(Placeholder(1.05.em, 1.05.em, PlaceholderVerticalAlign.TextCenter)) {
            Icon(
                Icons.Outlined.EditNote,
                contentDescription = "Open note",
                tint = colors.secondary,
                modifier = Modifier.fillMaxSize().clip(CircleShape).clickable { noteId?.let(onOpenNote) },
            )
        },
        "bm" to InlineTextContent(Placeholder(0.9.em, 0.9.em, PlaceholderVerticalAlign.TextCenter)) {
            Icon(Icons.Rounded.Bookmark, contentDescription = "Bookmarked", tint = colors.primary, modifier = Modifier.fillMaxSize())
        },
    )
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val strongMode = settings.showStrongs
    Text(
        text = text,
        inlineContent = inline,
        onTextLayout = { layout = it },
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
            .pointerInput(strongMode, verse) {
                detectTapGestures(
                    onLongPress = { onClick() },
                    onTap = { pos ->
                        val l = layout
                        val strong = if (strongMode && l != null) {
                            val o = l.getOffsetForPosition(pos)
                            hits.firstOrNull { o in it.first || o == it.first.last + 1 }?.second
                        } else null
                        if (strong != null) onStrong(strong) else onClick()
                    },
                )
            }
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun ParagraphChapter(
    verses: List<Verse>,
    markup: Map<Int, List<Token>>,
    style: TextStyle,
    settings: ReaderSettings,
    dark: Boolean,
    highlights: Map<Int, Int>,
    bookmarks: Set<Int>,
    noted: Set<Int>,
    selected: List<Int>,
    reading: Int,
    onReadingAt: (Float?) -> Unit,
    onToggle: (Int) -> Unit,
    onStrong: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ranges = remember { ArrayList<Pair<IntRange, Int>>() }
    val hits = remember { ArrayList<Pair<IntRange, String>>() }
    val text = buildAnnotatedString {
        ranges.clear()
        hits.clear()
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
                appendVerse(v, markup[v.verse], settings, colors.primary, colors.tertiary, i == 0, hits, redInk(colors.background))
                if (v.id in bookmarks) append(" ✦")
                if (v.id in noted) withStyle(SpanStyle(color = colors.secondary)) { append(" ✎") }
            }
            ranges += (start until length) to v.id
            append(" ")
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(reading, layout) {
        val at = ranges.firstOrNull { it.second == reading }?.first?.first
        val l = layout
        onReadingAt(if (at != null && l != null && at < l.layoutInput.text.length) l.getLineTop(l.getLineForOffset(at)) else null)
    }
    val strongMode = settings.showStrongs
    Text(
        text = text,
        style = style.copy(
            color = colors.onBackground,
            textAlign = if (settings.justify) TextAlign.Justify else TextAlign.Start,
        ),
        onTextLayout = { layout = it },
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val l = layout ?: return@drawBehind
                val r = ranges.firstOrNull { it.second == reading }?.first ?: return@drawBehind
                if (r.last < l.layoutInput.text.length) drawPath(l.getPathForRange(r.first, r.last + 1), colors.tertiary.copy(alpha = 0.18f))
            }
            .pointerInput(verses, strongMode) {
                fun verseAt(pos: Offset): Pair<Int?, String?> {
                    val l = layout ?: return null to null
                    val offset = l.getOffsetForPosition(pos)
                    val strong = if (strongMode) hits.firstOrNull { offset in it.first }?.second else null
                    return ranges.firstOrNull { offset in it.first }?.second to strong
                }
                detectTapGestures(
                    onLongPress = { pos -> verseAt(pos).first?.let(onToggle) },
                    onTap = { pos ->
                        val (id, strong) = verseAt(pos)
                        if (strong != null) onStrong(strong) else id?.let(onToggle)
                    },
                )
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
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ActionButton(if (bookmarked) Icons.Rounded.BookmarkRemove else Icons.Outlined.BookmarkAdd, if (bookmarked) "Remove" else "Bookmark") {
                    app.user.toggleBookmarks(sorted); onClear()
                }
                ActionButton(Icons.Rounded.Headphones, "Listen") {
                    val id = sorted.first()
                    app.narrator.play(bookOf(id), chapterOf(id), verseOf(id))
                    onClear()
                }
                ActionButton(Icons.Outlined.EditNote, "Note") {
                    val existing = app.user.notes.value.firstOrNull { it.verseId == sorted.first() && (sorted.size == 1 || it.verseEnd == sorted.last()) }
                    nav.go(if (existing != null) Routes.note(existing.id) else Routes.note(0, sorted.first(), if (sorted.size > 1) sorted.last() else 0))
                    onClear()
                }
                ActionButton(Icons.Outlined.ContentCopy, "Copy") {
                    scope.launch { clipboard.setText(AnnotatedString(selectedText())); onClear() }
                }
                ActionButton(Icons.Outlined.Share, "Share") {
                    scope.launch { shareText(context, selectedText()) }
                }
                ActionButton(Icons.Outlined.AutoAwesome, "Ask") {
                    nav.go(Routes.ask(sorted.first()))
                }
                ActionButton(Icons.AutoMirrored.Outlined.CompareArrows, "Compare") {
                    val id = sorted.first()
                    nav.go(Routes.compare(bookOf(id), chapterOf(id), verseOf(id)))
                }
                ActionButton(Icons.Rounded.Timeline, "Timeline") {
                    val id = sorted.first()
                    scope.launch {
                        val hit = bible.timelineForVerse(id).firstOrNull() ?: bible.timelineForChapter(bookOf(id), chapterOf(id)).firstOrNull()
                        val book = bible.timeline().firstOrNull { it.kind == "book" && it.tag == "${bookOf(id)}" }
                        nav.go(Routes.timeline((hit ?: book)?.id ?: 0))
                    }
                }
                ActionButton(Icons.AutoMirrored.Outlined.CallSplit, "Cross refs") {
                    nav.go(Routes.xrefs(sorted.first()))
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
        QuickSwitch("Strong's numbers", "Tap a word to study the Hebrew or Greek behind it", settings.showStrongs) { v ->
            app.updateReader { it.copy(showStrongs = v) }
        }
        QuickSwitch("Words of Christ in red", "Red-letter edition", settings.redLetters) { v ->
            app.updateReader { it.copy(redLetters = v) }
        }
        QuickSwitch("Paragraph layout", "Off shows one verse per line", settings.layout == VerseLayout.PARAGRAPH) { v ->
            app.updateReader { it.copy(layout = if (v) VerseLayout.PARAGRAPH else VerseLayout.VERSE_PER_LINE) }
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

@Composable
private fun QuickSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.material3.ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange) },
        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

/** The reader's bookmark ribbon: bookmark this chapter, and jump to any bookmark. */
@Composable
private fun BookmarkSheet(current: ChapterRef, bookmarks: Map<Int, Long>, onOpen: (Int, Int, Int) -> Unit) {
    val app = LocalApp.current
    val bible = app.bible
    val chapterId = verseId(current.book, current.chapter, 0)
    val marked = chapterId in bookmarks
    val list by produceState(emptyList<Verse>(), bookmarks) { value = bible.bookmarkVerses(bookmarks.keys.toList()) }
    val fmt = remember { java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()) }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text("Bookmarks", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 24.dp))
        Spacer(Modifier.height(12.dp))
        val label = bible.refLabel(current.book, current.chapter)
        if (marked) {
            OutlinedButton(
                onClick = { app.user.removeBookmarks(listOf(chapterId)) },
                modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.Rounded.BookmarkRemove, null)
                Spacer(Modifier.width(8.dp))
                Text("Remove bookmark on $label")
            }
        } else {
            Button(
                onClick = { app.user.addBookmarks(listOf(chapterId)) },
                modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.Outlined.BookmarkAdd, null)
                Spacer(Modifier.width(8.dp))
                Text("Bookmark $label")
            }
        }
        Text(
            "To bookmark one verse, tap it and choose Bookmark.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
        )
        if (list.isEmpty()) {
            Text(
                "No bookmarks yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
            )
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(list, key = { it.id }) { v ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(v.book, v.chapter, v.verse) }
                            .padding(start = 24.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Bookmark,
                            null,
                            tint = if (v.verse == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(bible.refLabel(v.id), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                                bookmarks[v.id]?.let { t ->
                                    Text(
                                        "  ·  " + fmt.format(java.util.Date(t)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                v.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { app.user.removeBookmarks(listOf(v.id)) }) {
                            Icon(Icons.Rounded.Close, "Remove bookmark", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
