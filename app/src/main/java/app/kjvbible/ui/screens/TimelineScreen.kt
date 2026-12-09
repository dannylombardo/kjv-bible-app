package app.kjvbible.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.TimelineItem
import app.kjvbible.data.Verse
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.spanLabel
import app.kjvbible.data.verseOf
import app.kjvbible.data.yearLabel
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.ui.input.pointer.util.VelocityTracker
import app.kjvbible.data.ETERNITY
import app.kjvbible.data.FUTURE
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val FIRST_YEAR = -4010.0
private const val HISTORY_END = 105.0 // last year of the Bible's own history, for the book bars

// The chart squeezes the church age (AD 100 to the Lord's coming, length unknown) into a short gap,
// then lays out the prophesied future in years after his coming.
private const val GAP_START = 100.0
private const val GAP = 220.0
private const val FUTURE_X = GAP_START + GAP
private fun toD(y: Double) = when {
    y <= GAP_START -> y
    y < FUTURE -> GAP_START + (y - GAP_START) / (FUTURE - GAP_START) * GAP
    else -> FUTURE_X + (y - FUTURE)
}
private fun fromD(d: Double) = when {
    d <= GAP_START -> d
    d < FUTURE_X -> FUTURE // inside the gap: the church age, today
    else -> FUTURE + (d - FUTURE_X)
}
private val LAST_YEAR = toD(ETERNITY) + 5

internal val RightColor = Color(0xFF2E7D32)
internal val EvilColor = Color(0xFFC62828)

private val TABS = listOf("Chart", "Events", "Kings & prophets", "Books")

internal fun kindLabel(kind: String) = when (kind) {
    "era" -> "Era"
    "event" -> "Event"
    "person" -> "Lifetime"
    "judah" -> "King of Judah"
    "israel" -> "King of Israel"
    "united" -> "King of all Israel"
    "prophet" -> "Prophet"
    "dispensation" -> "Dispensation"
    "book" -> "Book of the Bible"
    else -> kind
}

/** "40 years", "3 months", "" for a single day. */
internal fun lengthLabel(item: TimelineItem): String {
    val y = item.end - item.start
    return when {
        item.end >= ETERNITY - 1 -> "for ever"
        item.start < FUTURE - 1 && item.end >= FUTURE - 1 -> ""
        y >= 1.5 -> "${Math.round(y)} years"
        y >= 0.95 -> "1 year"
        y >= 1.5 / 12 -> "${Math.round(y * 12)} months"
        else -> ""
    }
}

@Composable
fun TimelineScreen(focus: Int, tab: Int) = BibleReady { TimelineContent(focus, tab) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimelineContent(focusId: Int, initialTab: Int) {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val items by produceState<List<TimelineItem>?>(null) { value = app.bible.timeline() }
    val pager = rememberPagerState(initialPage = initialTab) { TABS.size }
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<TimelineItem?>(null) }
    var chartFocus by remember { mutableStateOf<TimelineItem?>(null) }
    LaunchedEffect(items) {
        val list = items ?: return@LaunchedEffect
        if (focusId > 0) list.firstOrNull { it.id == focusId }?.let { chartFocus = it; detail = it }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("Bible timeline")
                            Text(
                                "Dates after Ussher, as printed in older KJV Bibles",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                    actions = {
                        IconButton(onClick = { nav.go(Routes.journeys()) }) { Icon(Icons.Rounded.Route, "Journeys on the map") }
                    },
                )
                PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.surface) {
                    TABS.forEachIndexed { i, t ->
                        Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }, text = { Text(t) })
                    }
                }
            }
        },
    ) { pad ->
        val list = items
        if (list == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        HorizontalPager(pager, Modifier.fillMaxSize().padding(pad), userScrollEnabled = pager.currentPage != 0, beyondViewportPageCount = 0) { page ->
            when (page) {
                0 -> TimelineChart(list, chartFocus) { detail = it }
                1 -> EventList(list) { detail = it }
                2 -> KingList(list) { detail = it }
                else -> BookList(list) { detail = it }
            }
        }
    }

    detail?.let { item ->
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            ItemSheet(
                item,
                onChart = {
                    detail = null
                    chartFocus = item
                    scope.launch { pager.animateScrollToPage(0) }
                },
            )
        }
    }
}

// ---------------------------------------------------------------- Detail sheet

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemSheet(item: TimelineItem, onChart: () -> Unit) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val verse by produceState<Verse?>(null, item.verse) { value = if (item.verse > 0) bible.verse(item.verse) else null }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
        Text(kindLabel(item.kind).uppercase(), style = MaterialTheme.typography.labelMedium, color = c.primary)
        Text(item.title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        val len = lengthLabel(item)
        Text(
            spanLabel(item.start, item.end) + if (len.isNotEmpty() && item.kind != "book") " · $len" else "",
            style = MaterialTheme.typography.titleMedium,
            color = c.onSurfaceVariant,
        )
        if (item.tag == "right" || item.tag == "evil") {
            Spacer(Modifier.height(8.dp))
            Surface(shape = RoundedCornerShape(8.dp), color = (if (item.tag == "right") RightColor else EvilColor).copy(alpha = 0.14f)) {
                Text(
                    if (item.tag == "right") "Did that which was right in the sight of the LORD" else "Did evil in the sight of the LORD",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (item.tag == "right") RightColor else EvilColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (item.kind == "book") {
            Spacer(Modifier.height(12.dp))
            InfoRow("Written", spanLabel(item.writtenStart, item.writtenEnd))
            InfoRow("Takes place", spanLabel(item.start, item.end))
            InfoRow("Writer", item.note)
            Text(
                "Traditional dates. Book dates are approximate.",
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        } else if (item.note.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(item.note, style = MaterialTheme.typography.bodyLarge)
        }
        verse?.let { v ->
            Spacer(Modifier.height(16.dp))
            Surface(
                onClick = { nav.read(v.book, v.chapter, v.verse) },
                shape = RoundedCornerShape(18.dp),
                color = c.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(bible.refLabel(v.id), style = MaterialTheme.typography.labelLarge, color = c.primary)
                    Text(v.text, style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.verse > 0) {
                Button(onClick = { nav.read(bookOf(item.verse), chapterOf(item.verse), verseOf(item.verse)) }) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Read")
                }
            }
            if (item.place > 0) {
                FilledTonalButton(onClick = { nav.go(Routes.map(place = item.place)) }) {
                    Icon(Icons.Rounded.Place, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Map")
                }
            }
            OutlinedButton(onClick = onChart) {
                Icon(Icons.Rounded.Timeline, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Show on chart")
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------------------------------------------------------------- Chart

private class Lane(val title: String, val rows: Int, val rowHeight: Float)

/** Packs bars into rows so they don't overlap. Returns row per item. */
private fun pack(items: List<TimelineItem>, gapYears: Double, extent: (TimelineItem) -> Pair<Double, Double>): Map<Int, Int> {
    val ends = ArrayList<Double>()
    val out = HashMap<Int, Int>()
    items.sortedBy { extent(it).first }.forEach { it2 ->
        val (s, e) = extent(it2)
        var row = ends.indexOfFirst { it + gapYears <= s }
        if (row < 0) {
            ends += e
            row = ends.size - 1
        } else ends[row] = e
        out[it2.id] = row
    }
    return out
}

@Composable
private fun TimelineChart(all: List<TimelineItem>, focus: TimelineItem?, onPick: (TimelineItem) -> Unit) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val dark = c.background.luminance() < 0.5f

    val eras = remember(all) { all.filter { it.kind == "era" } }
    val dispensations = remember(all) { all.filter { it.kind == "dispensation" } }
    val people = remember(all) { all.filter { it.kind == "person" } }
    val events = remember(all) { all.filter { it.kind == "event" } }
    val judah = remember(all) { all.filter { it.kind == "judah" || it.kind == "united" } }
    val israel = remember(all) { all.filter { it.kind == "israel" } }
    val prophets = remember(all) { all.filter { it.kind == "prophet" } }
    val books = remember(all) { all.filter { it.kind == "book" } }
    val peopleRows = remember(people) { pack(people, 2.0) { it.start to it.end } }
    val prophetRows = remember(prophets) { pack(prophets, 8.0) { it.start to max(it.end, it.start + 18) } }
    val bookRows = remember(books) { pack(books, 6.0) { min(it.start, it.writtenStart) to max(it.end, it.writtenEnd) + 25 } }

    var width by remember { mutableFloatStateOf(0f) }
    var viewStart by remember { mutableDoubleStateOf(FIRST_YEAR) }
    var ppy by remember { mutableDoubleStateOf(0.0) } // pixels per year
    val hits = remember { ArrayList<Pair<Rect, TimelineItem>>() }
    var motion by remember { mutableStateOf<Job?>(null) }

    fun minPpy() = if (width <= 0f) 0.1 else width / (LAST_YEAR - FIRST_YEAR)
    fun maxPpy() = if (width <= 0f) 100.0 else width / 4.0
    fun clamp() {
        ppy = ppy.coerceIn(minPpy(), maxPpy())
        val span = width / ppy
        viewStart = viewStart.coerceIn(FIRST_YEAR, max(FIRST_YEAR, LAST_YEAR - span))
    }
    fun zoomTo(start: Double, end: Double) {
        if (width <= 0f) return
        val pad = (end - start) * 0.08 + 1
        val targetPpy = (width / (end - start + 2 * pad)).coerceIn(minPpy(), maxPpy())
        val targetStart = (start + end) / 2 - width / targetPpy / 2
        val fromPpy = ppy
        val fromStart = viewStart
        motion?.cancel()
        motion = scope.launch {
            animate(0f, 1f, animationSpec = tween(650)) { t, _ ->
                // Interpolate zoom in log space so it feels even.
                ppy = Math.exp(Math.log(fromPpy) + (Math.log(targetPpy) - Math.log(fromPpy)) * t)
                viewStart = fromStart + (targetStart - fromStart) * t
                clamp()
            }
        }
    }
    LaunchedEffect(width) {
        if (width > 0 && ppy == 0.0) {
            ppy = minPpy()
            viewStart = FIRST_YEAR
            // On a phone the whole Bible at once is too dense: open on the first era, readable, and let the user swipe on.
            val first = eras.firstOrNull()
            when {
                focus != null -> zoomTo(toD(focus.start), max(toD(focus.end), toD(focus.start) + 1))
                first != null -> zoomTo(toD(first.start), toD(first.end))
            }
        }
    }
    LaunchedEffect(focus) { if (focus != null && width > 0) zoomTo(toD(focus.start) - 30, max(toD(focus.end), toD(focus.start) + 1) + 30) }

    val labelStyle = TextStyle(fontSize = 12.sp, color = c.onSurface)
    val smallStyle = TextStyle(fontSize = 11.sp, color = c.onSurfaceVariant)
    val laneTitle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.primary, letterSpacing = 0.8.sp)

    val px = with(density) { 1.dp.toPx() }
    val axisH = 30 * px
    val laneGap = 26 * px
    val lanes = listOf(
        Lane("ERAS", 1, 30 * px),
        Lane("DISPENSATIONS", 1, 26 * px),
        Lane("PATRIARCHS", (peopleRows.values.maxOrNull() ?: 0) + 1, 22 * px),
        Lane("EVENTS", 5, 20 * px),
        Lane("KINGS OF JUDAH", 1, 26 * px),
        Lane("KINGS OF ISRAEL", 1, 26 * px),
        Lane("PROPHETS", (prophetRows.values.maxOrNull() ?: 0) + 1, 20 * px),
        Lane("BOOKS: WRITTEN ■  TAKES PLACE ▬", (bookRows.values.maxOrNull() ?: 0) + 1, 20 * px),
    )
    val totalHeight = 8 * px + lanes.sumOf { (laneGap + it.rows * it.rowHeight).toDouble() }.toFloat() + 24 * px

    // The era in the middle of the screen is highlighted, and its chip kept in view, so you always know where you are.
    val centre = if (ppy > 0 && width > 0) fromD(viewStart + width / ppy / 2) else FIRST_YEAR
    val current = eras.lastOrNull { it.start <= centre + 1e-6 }
    val chips = rememberLazyListState()
    LaunchedEffect(current?.id) {
        val i = eras.indexOf(current)
        if (i >= 0 && !chips.isScrollInProgress) chips.animateScrollToItem(max(0, i + 2 - 1))
    }

    Column(Modifier.fillMaxSize()) {
        LazyRow(state = chips, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(selected = false, onClick = { zoomTo(FIRST_YEAR + 6, LAST_YEAR - 5) }, label = { Text("All") }) }
            item { FilterChip(selected = false, onClick = { zoomTo(FIRST_YEAR + 6, HISTORY_END) }, label = { Text("Bible history") }) }
            items(eras, key = { it.id }) { e ->
                FilterChip(selected = e.id == current?.id, onClick = { zoomTo(toD(e.start), toD(e.end)) }, label = { Text(e.title) })
            }
        }
        Text(
            if (ppy > 0) "${spanLabel(fromD(viewStart), fromD(viewStart + width / ppy))} · swipe to move, pinch to zoom, tap for details" else " ",
            style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        // The year axis stays put while the lanes scroll up and down under it.
        Canvas(Modifier.fillMaxWidth().height(with(density) { axisH.toDp() })) {
            if (ppy <= 0.0) return@Canvas
            fun xd(d: Double) = ((d - viewStart) * ppy).toFloat()
            val g1 = xd(GAP_START)
            val g2 = xd(FUTURE_X)
            if (g2 > 0 && g1 < size.width) drawRect(c.primary.copy(alpha = 0.06f), Offset(g1, 0f), Size(g2 - g1, size.height))
            drawAxis(measurer, viewStart, ppy, axisH, smallStyle, c.outlineVariant, labels = true)
        }
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Canvas(
                    Modifier.fillMaxWidth().height(with(density) { totalHeight.toDp() })
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                motion?.cancel() // a touch stops a fling
                                var dragging = false
                                var pinched = false
                                val tracker = VelocityTracker()
                                do {
                                    val ev = awaitPointerEvent()
                                    val pressed = ev.changes.filter { it.pressed }
                                    if (pressed.size >= 2) {
                                        val zoom = ev.calculateZoom()
                                        val centroid = ev.calculateCentroid()
                                        val pan = ev.calculatePan()
                                        val yearAt = viewStart + centroid.x / ppy
                                        ppy *= zoom
                                        clamp()
                                        viewStart = yearAt - centroid.x / ppy - pan.x / ppy
                                        clamp()
                                        ev.changes.forEach { it.consume() }
                                        pinched = true
                                    } else if (pressed.size == 1) {
                                        val ch = pressed[0]
                                        tracker.addPosition(ch.uptimeMillis, ch.position)
                                        if (!ch.isConsumed) {
                                            val d = ch.positionChange()
                                            if (!dragging && abs(d.x) > abs(d.y) && abs(d.x) > 1.5f) dragging = true
                                            if (dragging) {
                                                viewStart -= d.x / ppy
                                                clamp()
                                                ch.consume()
                                            }
                                        }
                                    }
                                } while (ev.changes.any { it.pressed })
                                // Keep gliding after the finger lifts, slowing down like a list does.
                                val v = tracker.calculateVelocity().x
                                if (dragging && !pinched && abs(v) > 150f) {
                                    motion = scope.launch {
                                        var last = 0f
                                        animateDecay(0f, v, FloatExponentialDecaySpec(frictionMultiplier = 0.9f)) { value, _ ->
                                            viewStart -= (value - last) / ppy
                                            last = value
                                            clamp()
                                        }
                                    }
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { o ->
                                    val year = viewStart + o.x / ppy
                                    val span = width / ppy / 2.5
                                    zoomTo(year - span / 2, year + span / 2)
                                },
                                onTap = { o ->
                                    val slop = 10 * px
                                    hits.firstOrNull { (r, _) -> r.inflate(slop).contains(o) }?.second?.let(onPick)
                                },
                            )
                        },
                ) {
                    if (width != size.width) width = size.width
                    if (ppy <= 0.0) return@Canvas
                    hits.clear()
                    fun x(y: Double) = ((toD(y) - viewStart) * ppy).toFloat()
                    fun xd(d: Double) = ((d - viewStart) * ppy).toFloat()
                    // The church age: shaded, since its length is not revealed.
                    val g1 = xd(GAP_START)
                    val g2 = xd(FUTURE_X)
                    if (g2 > 0 && g1 < size.width) {
                        drawRect(c.primary.copy(alpha = 0.06f), Offset(g1, 0f), Size(g2 - g1, size.height))
                        val t = measurer.measure("Church age · today", smallStyle.copy(fontWeight = FontWeight.Bold, color = c.primary),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, constraints = Constraints(maxWidth = max(1, (g2 - g1 - 8 * px).toInt())))
                        if (g2 - g1 > 40 * px) drawText(t, topLeft = Offset((g1 + g2) / 2 - t.size.width / 2f, 6 * px))
                    }
                    drawAxis(measurer, viewStart, ppy, axisH, smallStyle, c.outlineVariant, labels = false)
                    var top = 8 * px
                    val focusId = focus?.id

                    lanes.forEachIndexed { li, lane ->
                        top += laneGap
                        drawText(measurer, lane.title, Offset(12 * px, top - 18 * px), laneTitle)
                        val laneTop = top
                        when (li) {
                            0 -> eras.forEachIndexed { i, e ->
                                val fill = listOf(c.primaryContainer, c.secondaryContainer, c.tertiaryContainer)[i % 3]
                                val ink = listOf(c.onPrimaryContainer, c.onSecondaryContainer, c.onTertiaryContainer)[i % 3]
                                bar(e, x(e.start), x(e.end), laneTop, lane.rowHeight - 4 * px, fill, ink, measurer, labelStyle, hits, e.id == focusId, c.primary)
                            }
                            1 -> dispensations.forEachIndexed { i, d ->
                                val fill = listOf(c.tertiary, c.secondary, c.primary)[i % 3].copy(alpha = if (dark) 0.45f else 0.7f)
                                bar(d, x(d.start), x(d.end), laneTop, lane.rowHeight - 4 * px, fill, Color.White, measurer,
                                    labelStyle.copy(fontWeight = FontWeight.Medium), hits, d.id == focusId, c.primary)
                            }
                            2 -> people.forEach { p ->
                                val r = peopleRows[p.id] ?: 0
                                bar(p, x(p.start), x(p.end), laneTop + r * lane.rowHeight, lane.rowHeight - 4 * px,
                                    c.secondary.copy(alpha = 0.22f), c.onSurface, measurer, labelStyle, hits, p.id == focusId, c.primary)
                            }
                            3 -> drawEvents(events, ::x, laneTop, lane.rowHeight, measurer, labelStyle, c.tertiary, hits, focusId, c.primary, size.width)
                            4, 5 -> (if (li == 4) judah else israel).forEach { k ->
                                val col = when (k.tag) { "right" -> RightColor; "evil" -> EvilColor; else -> c.outline }
                                bar(k, x(k.start), x(k.end), laneTop, lane.rowHeight - 4 * px, col.copy(alpha = if (dark) 0.55f else 0.85f), Color.White,
                                    measurer, labelStyle.copy(fontWeight = FontWeight.Medium), hits, k.id == focusId, c.primary)
                            }
                            6 -> prophets.forEach { p ->
                                val r = prophetRows[p.id] ?: 0
                                val y = laneTop + r * lane.rowHeight
                                val x1 = x(p.start)
                                val x2 = max(x(p.end), x1 + 6 * px)
                                drawRoundRect(c.primary.copy(alpha = 0.75f), Offset(x1, y + 5 * px), Size(x2 - x1, 6 * px), CornerRadius(3 * px))
                                val label = measurer.measure(p.title, labelStyle)
                                if (x2 + 4 * px < size.width && x2 + label.size.width > 0) drawText(label, topLeft = Offset(x2 + 4 * px, y))
                                hits += Rect(x1, y, max(x2, x2 + label.size.width.toFloat()), y + lane.rowHeight) to p
                                if (p.id == focusId) drawRoundRect(c.primary, Offset(x1 - 3 * px, y), Size(x2 - x1 + 6 * px, lane.rowHeight - 2 * px), CornerRadius(4 * px), style = Stroke(2 * px))
                            }
                            else -> books.forEach { b ->
                                val r = bookRows[b.id] ?: 0
                                val y = laneTop + r * lane.rowHeight
                                val e1 = x(b.start)
                                val e2 = max(x(b.end), e1 + 3 * px)
                                drawRoundRect(c.tertiary.copy(alpha = 0.3f), Offset(e1, y + 7 * px), Size(e2 - e1, 4 * px), CornerRadius(2 * px))
                                val w1 = x(b.writtenStart)
                                val w2 = max(x(b.writtenEnd), w1 + 7 * px)
                                drawRoundRect(c.tertiary, Offset(w1, y + 4 * px), Size(w2 - w1, 10 * px), CornerRadius(2 * px))
                                val label = measurer.measure(b.title, labelStyle)
                                val lx = max(w2, e2) + 4 * px
                                if (lx < size.width && lx + label.size.width > 0) drawText(label, topLeft = Offset(lx, y + 1 * px))
                                hits += Rect(min(e1, w1), y, lx + label.size.width, y + lane.rowHeight) to b
                                if (b.id == focusId) drawRoundRect(c.primary, Offset(min(e1, w1) - 3 * px, y), Size(lx + label.size.width - min(e1, w1) + 6 * px, lane.rowHeight), CornerRadius(4 * px), style = Stroke(2 * px))
                            }
                        }
                        top += lane.rows * lane.rowHeight
                    }
                }
            }
            Column(
                Modifier.align(Alignment.BottomEnd).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SmallFloatingActionButton(onClick = {
                    val mid = viewStart + width / ppy / 2
                    val span = width / ppy / 2.5
                    zoomTo(mid - span / 2, mid + span / 2)
                }) { Icon(Icons.Rounded.Add, "Zoom in") }
                SmallFloatingActionButton(onClick = {
                    val mid = viewStart + width / ppy / 2
                    val span = width / ppy * 2.5
                    zoomTo(mid - span / 2, mid + span / 2)
                }) { Icon(Icons.Rounded.Remove, "Zoom out") }
            }
        }
    }
}

private fun DrawScope.drawAxis(measurer: TextMeasurer, viewStart: Double, ppy: Double, h: Float, style: TextStyle, line: Color, labels: Boolean) {
    val span = size.width / ppy
    val steps = intArrayOf(1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000)
    val step = steps.firstOrNull { it * ppy >= 70 * density } ?: 1000
    val end = viewStart + span
    if (labels) drawLine(line, Offset(0f, h - 1), Offset(size.width, h - 1), strokeWidth = density)
    fun tick(astro: Double, label: String) {
        val x = ((astro - viewStart) * ppy).toFloat()
        if (x < -40 || x > size.width + 40) return
        if (!labels) {
            drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.6f * density, alpha = 0.5f)
            return
        }
        drawLine(line, Offset(x, h - 7 * density), Offset(x, h), strokeWidth = 0.6f * density, alpha = 0.5f)
        val t = measurer.measure(label, style)
        drawText(t, topLeft = Offset(x - t.size.width / 2f, 4 * density))
    }
    // BC ticks on round BC years, AD ticks on round AD years.
    if (viewStart <= 0) {
        val bcHigh = floor(1 - viewStart).toInt()
        val bcLow = max(1, ceil(1 - min(end, 0.0)).toInt())
        var bc = (bcHigh / step) * step
        while (bc >= bcLow) {
            if (bc > 0) tick((1 - bc).toDouble(), "$bc BC")
            bc -= step
        }
    }
    if (end > 0 && viewStart < GAP_START) {
        var ad = max(step, (ceil(max(viewStart, 1.0) / step) * step).toInt())
        while (ad <= min(end, GAP_START)) {
            tick(ad.toDouble(), "AD $ad")
            ad += step
        }
    }
    // The future: years counted from the Lord's coming.
    if (end > FUTURE_X) {
        tick(FUTURE_X, "His coming")
        var n = max(step, (ceil(max(viewStart - FUTURE_X, 1.0) / step) * step).toInt())
        while (FUTURE_X + n <= end && n <= 1010) {
            if (n * ppy >= 70 * density) tick(FUTURE_X + n, "+$n yrs")
            n += step
        }
    }
}

private fun DrawScope.bar(
    item: TimelineItem, x1: Float, x2raw: Float, y: Float, h: Float, fill: Color, ink: Color,
    measurer: TextMeasurer, style: TextStyle, hits: MutableList<Pair<Rect, TimelineItem>>, focused: Boolean, ring: Color,
) {
    val x2 = max(x2raw, x1 + 3 * density)
    if (x2 < 0 || x1 > size.width) return
    drawRoundRect(fill, Offset(x1, y), Size(x2 - x1, h), CornerRadius(6 * density))
    val visibleLeft = max(x1, 0f) + 6 * density
    val room = min(x2, size.width) - visibleLeft - 4 * density
    if (room > 24 * density) {
        val t = measurer.measure(item.title, style.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = room.toInt()))
        drawText(t, topLeft = Offset(visibleLeft, y + (h - t.size.height) / 2))
    }
    hits += Rect(x1, y, x2, y + h) to item
    if (focused) drawRoundRect(ring, Offset(x1 - 2 * density, y - 2 * density), Size(x2 - x1 + 4 * density, h + 4 * density), CornerRadius(7 * density), style = Stroke(2.5f * density))
}

private fun DrawScope.drawEvents(
    events: List<TimelineItem>, x: (Double) -> Float, top: Float, rowH: Float, measurer: TextMeasurer, style: TextStyle,
    color: Color, hits: MutableList<Pair<Rect, TimelineItem>>, focusId: Int?, ring: Color, width: Float,
) {
    val rows = 5
    val rowEnd = FloatArray(rows) { -1e9f }
    val dotY = top + 4 * density
    for (e in events) {
        val x1 = x(e.start)
        val x2 = x(e.end)
        if (x2 < -200 || x1 > width + 10) continue
        if (x2 - x1 > 3 * density) drawRoundRect(color.copy(alpha = 0.35f), Offset(x1, dotY - 2 * density), Size(x2 - x1, 4 * density), CornerRadius(2 * density))
        drawCircle(color, 3.5f * density, Offset(x1, dotY))
        hits += Rect(x1 - 4 * density, dotY - 6 * density, max(x2, x1) + 4 * density, dotY + 6 * density) to e
        val row = (0 until rows).firstOrNull { rowEnd[it] < x1 - 6 * density }
        if (row != null && x1 < width) {
            val t = measurer.measure(e.title, style, maxLines = 1, overflow = TextOverflow.Ellipsis, constraints = Constraints(maxWidth = (170 * density).toInt()))
            val ly = top + 10 * density + row * rowH
            drawLine(color.copy(alpha = 0.35f), Offset(x1, dotY), Offset(x1, ly + t.size.height / 2f), strokeWidth = 0.8f * density)
            drawText(t, topLeft = Offset(x1 + 3 * density, ly))
            rowEnd[row] = x1 + t.size.width + 3 * density
            hits += Rect(x1, ly, x1 + t.size.width, ly + t.size.height) to e
        }
        if (e.id == focusId) drawCircle(ring, 8 * density, Offset(x1, dotY), style = Stroke(2.5f * density))
    }
}

// ---------------------------------------------------------------- Lists

@Composable
private fun EventList(all: List<TimelineItem>, onPick: (TimelineItem) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val eras = remember(all) { all.filter { it.kind == "era" } }
    val events = remember(all) { all.filter { it.kind == "event" || it.kind == "person" } }
    val shown = remember(events, query) {
        val q = query.trim()
        if (q.isEmpty()) events else events.filter { it.title.contains(q, ignoreCase = true) || it.note.contains(q, ignoreCase = true) }
    }
    val bible = LocalApp.current.bible
    Column(Modifier.fillMaxSize()) {
        SearchField(query, "Search ${events.size} events", { query = it })
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            var lastEra: TimelineItem? = null
            for (e in shown) {
                val era = eras.lastOrNull { it.start <= e.start + 1e-6 }
                if (era != null && era != lastEra) {
                    lastEra = era
                    item(key = "era${era.id}") {
                        Text(
                            "${era.title} · ${spanLabel(era.start, era.end)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable { onPick(era) }
                                .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
                        )
                    }
                }
                item(key = "e${e.id}") {
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(e) }.padding(horizontal = 20.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            yearLabel(e.start),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(84.dp).padding(top = 2.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(if (e.kind == "person") "Life of ${e.title}" else e.title, style = MaterialTheme.typography.bodyLarge)
                            val len = lengthLabel(e)
                            Text(
                                listOfNotNull(e.verse.takeIf { it > 0 }?.let { bible.refLabel(it) }, len.ifEmpty { null }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KingList(all: List<TimelineItem>, onPick: (TimelineItem) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("all") }
    val bible = LocalApp.current.bible
    val shown = remember(all, filter) {
        all.filter {
            when (filter) {
                "judah" -> it.kind == "judah" || it.kind == "united"
                "israel" -> it.kind == "israel" || it.kind == "united"
                "prophet" -> it.kind == "prophet"
                else -> it.kind in setOf("judah", "israel", "united", "prophet")
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("all" to "All", "judah" to "Judah", "israel" to "Israel", "prophet" to "Prophets")) { (k, label) ->
                FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(label) })
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(RightColor))
            Text(" Did right   ", style = MaterialTheme.typography.labelMedium)
            Box(Modifier.size(10.dp).clip(CircleShape).background(EvilColor))
            Text(" Did evil", style = MaterialTheme.typography.labelMedium)
        }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { k ->
                val col = when (k.tag) { "right" -> RightColor; "evil" -> EvilColor; else -> MaterialTheme.colorScheme.outline }
                Surface(
                    onClick = { onPick(k) },
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(6.dp).fillMaxHeight().background(if (k.kind == "prophet") MaterialTheme.colorScheme.primary else col))
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(k.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text(kindLabel(k.kind), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                listOf(spanLabel(k.start, k.end), lengthLabel(k), if (k.verse > 0) bible.refLabel(k.verse) else "")
                                    .filter { it.isNotEmpty() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (k.tag == "right" || k.tag == "evil") {
                                Text(if (k.tag == "right") "Did right in the sight of the LORD" else "Did evil in the sight of the LORD",
                                    style = MaterialTheme.typography.labelMedium, color = col)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookList(all: List<TimelineItem>, onPick: (TimelineItem) -> Unit) {
    var order by rememberSaveable { mutableStateOf("written") }
    val books = remember(all, order) {
        val list = all.filter { it.kind == "book" }
        when (order) {
            "written" -> list.sortedWith(compareBy({ it.writtenStart }, { it.tag.toInt() }))
            "events" -> list.sortedWith(compareBy({ it.start }, { it.tag.toInt() }))
            else -> list.sortedBy { it.tag.toInt() }
        }
    }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("written" to "When written", "events" to "When it happened", "bible" to "Bible order")) { (k, label) ->
                FilterChip(selected = order == k, onClick = { order = k }, label = { Text(label) })
            }
        }
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 14.dp, height = 8.dp).clip(RoundedCornerShape(2.dp)).background(c.tertiary))
            Text(" Written   ", style = MaterialTheme.typography.labelMedium)
            Box(Modifier.size(width = 14.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(c.tertiary.copy(alpha = 0.35f)))
            Text(" Takes place   ", style = MaterialTheme.typography.labelMedium)
            Text("4004 BC → AD 100", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(books, key = { it.id }) { b ->
                Surface(onClick = { onPick(b) }, shape = RoundedCornerShape(16.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(b.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text("Written ${spanLabel(b.writtenStart, b.writtenEnd)}", style = MaterialTheme.typography.labelMedium, color = c.tertiary)
                        }
                        Text(
                            "Takes place ${spanLabel(b.start, b.end)} · ${b.note}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                            fun x(y: Double) = ((y - FIRST_YEAR) / (HISTORY_END - FIRST_YEAR) * size.width).toFloat()
                            drawRoundRect(c.surfaceContainerHighest, Offset(0f, size.height / 2 - 2 * density), Size(size.width, 4 * density), CornerRadius(2 * density))
                            val cross = x(0.0)
                            drawLine(c.outline, Offset(cross, 0f), Offset(cross, size.height), strokeWidth = density)
                            val e1 = x(b.start)
                            val e2 = max(x(b.end), e1 + 3 * density)
                            drawRoundRect(c.tertiary.copy(alpha = 0.35f), Offset(e1, size.height / 2 - 2 * density), Size(e2 - e1, 4 * density), CornerRadius(2 * density))
                            val w1 = x(b.writtenStart)
                            val w2 = max(x(b.writtenEnd), w1 + 4 * density)
                            drawRoundRect(c.tertiary, Offset(w1, 0f), Size(w2 - w1, size.height), CornerRadius(2 * density))
                        }
                    }
                }
            }
        }
    }
}
