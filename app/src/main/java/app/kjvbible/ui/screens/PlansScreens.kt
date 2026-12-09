package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.Book
import app.kjvbible.data.ChapterRef
import app.kjvbible.data.PlanBuilder
import app.kjvbible.data.PlanTemplate
import app.kjvbible.data.ReadingPlan
import app.kjvbible.data.readingLabel
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val shortDate = DateTimeFormatter.ofPattern("MMM d")
private val longDate = DateTimeFormatter.ofPattern("MMMM d, yyyy")

/** Book names as plan labels use them: "Psalm 23" for one psalm. */
internal fun planBookName(bible: app.kjvbible.data.BibleRepository, id: Int): String = bible.book(id)?.name ?: "?"

internal fun dayLabel(bible: app.kjvbible.data.BibleRepository, day: List<ChapterRef>): String =
    readingLabel(day) { planBookName(bible, it) }

// ---------------------------------------------------------------- Plan list

@Composable
fun PlansScreen() = BibleReady { PlansContent() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlansContent() {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val plans by app.user.plans.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf<PlanTemplate?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reading plans") },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.go(Routes.PLAN_NEW) },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text("Make your own") },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (plans.isNotEmpty()) {
                item { PlansHeading("Your plans") }
                items(plans, key = { it.id }) { p ->
                    PlanCard(p, Modifier.animateItem()) { nav.go(Routes.plan(p.id)) }
                }
            }
            item { PlansHeading(if (plans.isEmpty()) "Start a plan" else "Start another plan") }
            item {
                Surface(
                    onClick = { nav.go(Routes.PLAN_NEW) },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.tertiary),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onTertiary) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Make your own plan", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Text(
                                "Choose the books, how many days or chapters a day, and when to start.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                            )
                        }
                    }
                }
            }
            items(PlanTemplate.entries.toList(), key = { it.name }) { t ->
                Surface(
                    onClick = { starting = t },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Outlined.CalendarMonth, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.titleMedium)
                            Text(t.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    starting?.let { t ->
        AlertDialog(
            onDismissRequest = { starting = null },
            title = { Text("Start ${t.title}?") },
            text = { Text("${t.about}\n\nDay 1 is today. You can mark days as read, and catch up any time if you fall behind.") },
            confirmButton = {
                TextButton(onClick = {
                    starting = null
                    scope.launch {
                        val sizes = app.bible.chapterSizes()
                        val days = PlanBuilder.template(t, app.bible.books, app.bible.chapters) { sizes[it] ?: 25 }
                        val id = app.user.addPlan(t.title, t.about, LocalDate.now().toEpochDay(), days)
                        withContext(Dispatchers.Main.immediate) { nav.go(Routes.plan(id)) }
                    }
                }) { Text("Start") }
            },
            dismissButton = { TextButton(onClick = { starting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlansHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
internal fun PlanCard(plan: ReadingPlan, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bible = LocalApp.current.bible
    val progress by animateFloatAsState(if (plan.total == 0) 0f else plan.doneCount.toFloat() / plan.total, label = "progress")
    val behind = plan.behind()
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(plan.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(10.dp))
            if (plan.finished) {
                Text("Finished. Well done!", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    "Day ${plan.nextDay + 1} of ${plan.total}: ${dayLabel(bible, plan.days[plan.nextDay])}",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        behind == 1 -> "1 day behind"
                        behind > 1 -> "$behind days behind"
                        plan.nextDay > plan.scheduledDay() + 1 -> "Ahead of schedule"
                        plan.doneForToday() -> "Done for today"
                        else -> "On track"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (behind > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- One plan

@Composable
fun PlanScreen(id: Long) = BibleReady { PlanContent(id) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PlanContent(id: Long) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val plans by app.user.plans.collectAsStateWithLifecycle()
    val loaded by app.user.loaded.collectAsStateWithLifecycle()
    val plan = plans.firstOrNull { it.id == id }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (plan == null) {
        if (loaded) LaunchedEffect(Unit) { nav.back() }
        return
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 0)
    val next = plan.nextDay
    val behind = plan.behind()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(plan.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Started ${plan.dateOf(0).format(longDate)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Make today day ${next + 1}") },
                            leadingIcon = { Icon(Icons.Outlined.Restore, null) },
                            onClick = { menu = false; app.user.catchUp(plan.id) },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete plan") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menu = false; confirmDelete = true },
                        )
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 32.dp),
        ) {
            item(key = "summary") {
                val progress by animateFloatAsState(plan.doneCount.toFloat() / plan.total.coerceAtLeast(1), label = "p")
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.size(84.dp),
                            strokeWidth = 8.dp,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                        Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${plan.doneCount} of ${plan.total} days read", style = MaterialTheme.typography.titleMedium)
                        val end = LocalDate.now().plusDays((plan.total - plan.doneCount - 1).toLong().coerceAtLeast(0))
                        Text(
                            if (plan.finished) "Finished" else "Finish ${end.format(longDate)} at one day a day",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (behind > 0 && !plan.finished) {
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (behind == 1) "1 day behind" else "$behind days behind",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Spacer(Modifier.width(8.dp))
                                AssistChip(
                                    onClick = { app.user.catchUp(plan.id) },
                                    label = { Text("Catch up") },
                                    leadingIcon = { Icon(Icons.Rounded.EventRepeat, null, Modifier.size(18.dp)) },
                                )
                            }
                        }
                    }
                }
                if (plan.about.isNotBlank()) {
                    Text(plan.about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!plan.finished) {
                item(key = "next") {
                    val day = plan.days[next]
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
                    ) {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "DAY ${next + 1} · ${plan.dateOf(next).format(shortDate).uppercase()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(dayLabel(bible, day), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Spacer(Modifier.height(12.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                day.forEach { c ->
                                    SuggestionChip(
                                        onClick = { nav.read(c.book, c.chapter) },
                                        label = { Text(bible.refLabel(c.book, c.chapter)) },
                                        icon = { Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(16.dp)) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { app.user.setDayDone(plan.id, next, true) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Check, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Mark day ${next + 1} read")
                            }
                        }
                    }
                }
            }
            item(key = "all") {
                Text(
                    "All days",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp),
                )
            }
            itemsIndexed(plan.days, key = { i, _ -> "d$i" }) { i, day ->
                DayRow(
                    index = i,
                    date = plan.dateOf(i),
                    label = dayLabel(bible, day),
                    done = i in plan.done,
                    today = i == plan.scheduledDay(),
                    onToggle = { app.user.setDayDone(plan.id, i, i !in plan.done) },
                    onOpen = { day.firstOrNull()?.let { nav.read(it.book, it.chapter) } },
                )
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${plan.name}?") },
            text = { Text("Your progress in this plan will be removed.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; app.user.deletePlan(plan.id); nav.back() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DayRow(index: Int, date: LocalDate, label: String, done: Boolean, today: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (done) c.primary else Color.Transparent, label = "fill")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (today) c.surfaceContainerHigh else Color.Transparent)
            .clickable(onClick = onOpen)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(fill)
                .then(if (done) Modifier else Modifier.background(c.surfaceContainerHighest))
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Rounded.Check, "Read", tint = c.onPrimary, modifier = Modifier.size(18.dp))
            else Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (done) c.onSurfaceVariant else c.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Day ${index + 1} · ${date.format(shortDate)}" + if (today) " · Today" else "",
                style = MaterialTheme.typography.labelSmall,
                color = if (today) c.primary else c.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- Make your own

private enum class PlanScope(val label: String) { ALL("Whole Bible"), OLD("Old Testament"), NEW("New Testament"), PICK("Choose books") }

@Composable
fun PlanCreateScreen() = BibleReady { PlanCreateContent() }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PlanCreateContent() {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val sizes by produceState<Map<ChapterRef, Int>>(emptyMap()) { value = bible.chapterSizes() }

    var name by rememberSaveable { mutableStateOf("") }
    var what by rememberSaveable { mutableStateOf(PlanScope.ALL) }
    var picked by rememberSaveable { mutableStateOf(setOf<Int>()) }
    var mixed by rememberSaveable { mutableStateOf(false) }
    var byChapters by rememberSaveable { mutableStateOf(false) }
    var daysText by rememberSaveable { mutableStateOf("365") }
    var perDayText by rememberSaveable { mutableStateOf("3") }
    var startTomorrow by rememberSaveable { mutableStateOf(false) }

    val books: List<Book> = when (what) {
        PlanScope.ALL -> bible.books
        PlanScope.OLD -> bible.books.filter { it.isOld }
        PlanScope.NEW -> bible.books.filter { !it.isOld }
        PlanScope.PICK -> bible.books.filter { it.id in picked }
    }
    val bookIds = books.map { it.id }.toSet()
    val chapters = bible.chapters.filter { it.book in bookIds }
    val hasBoth = books.any { it.isOld } && books.any { !it.isOld }
    val days = if (byChapters) {
        val per = perDayText.toIntOrNull()?.coerceAtLeast(1) ?: 0
        if (per == 0) 0 else (chapters.size + per - 1) / per
    } else daysText.toIntOrNull()?.coerceIn(1, 3650) ?: 0
    val effectiveDays = days.coerceAtMost(chapters.size)
    val verses = chapters.sumOf { sizes[it] ?: 0 }
    val valid = chapters.isNotEmpty() && effectiveDays > 0

    fun build(): List<List<ChapterRef>> {
        val size: (ChapterRef) -> Int = { sizes[it] ?: 25 }
        if (byChapters) {
            // Exact chapters per day, in order.
            val per = perDayText.toIntOrNull()?.coerceAtLeast(1) ?: 1
            return chapters.chunked(per)
        }
        return if (mixed && hasBoth) {
            PlanBuilder.parallel(
                PlanBuilder.spread(chapters.filter { bible.book(it.book)?.isOld == true }, size, effectiveDays),
                PlanBuilder.spread(chapters.filter { bible.book(it.book)?.isOld == false }, size, effectiveDays),
            )
        } else PlanBuilder.spread(chapters, size, effectiveDays)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Make a reading plan") },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.navigationBarsPadding().padding(16.dp)) {
                    Text(
                        if (!valid) "Pick what to read and how long."
                        else "${chapters.size} chapters over $effectiveDays days · about ${"%.1f".format(chapters.size.toFloat() / effectiveDays)} chapters (${verses / effectiveDays} verses) a day",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = valid,
                        onClick = {
                            scope.launch {
                                val title = name.trim().ifEmpty {
                                    when (what) {
                                        PlanScope.PICK -> if (books.size <= 3) books.joinToString(", ") { it.name } else "My reading plan"
                                        else -> what.label
                                    } + " in $effectiveDays days"
                                }
                                val about = buildString {
                                    append(if (what == PlanScope.PICK) books.joinToString(", ") { it.name } else what.label)
                                    if (mixed && hasBoth && !byChapters) append(", Old and New Testament each day")
                                    append(".")
                                }
                                val start = LocalDate.now().toEpochDay() + if (startTomorrow) 1 else 0
                                val id = app.user.addPlan(title, about, start, build())
                                withContext(Dispatchers.Main.immediate) {
                                    nav.back()
                                    nav.go(Routes.plan(id))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Start plan") }
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            CreateHeading("What to read")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanScope.entries.forEach { s ->
                    FilterChip(selected = what == s, onClick = { what = s }, label = { Text(s.label) })
                }
            }
            AnimatedVisibility(what == PlanScope.PICK, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${picked.size} books",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { picked = (40..43).toSet() }) { Text("Gospels") }
                        TextButton(onClick = { picked = (45..57).toSet() }) { Text("Paul") }
                        TextButton(onClick = { picked = emptySet() }) { Text("Clear") }
                    }
                    listOf("Old Testament" to bible.books.filter { it.isOld }, "New Testament" to bible.books.filter { !it.isOld }).forEach { (title, list) ->
                        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            list.forEach { b ->
                                val on = b.id in picked
                                FilterChip(
                                    selected = on,
                                    onClick = { picked = if (on) picked - b.id else picked + b.id },
                                    label = { Text(b.name) },
                                )
                            }
                        }
                    }
                }
            }
            CreateHeading("How long")
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !byChapters, onClick = { byChapters = false }, label = { Text("Number of days") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = byChapters, onClick = { byChapters = true }, label = { Text("Chapters a day") })
            }
            Spacer(Modifier.height(8.dp))
            if (!byChapters) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 90, 180, 365, 730).forEach { d ->
                        FilterChip(
                            selected = daysText == "$d",
                            onClick = { daysText = "$d" },
                            label = { Text(if (d == 365) "1 year" else if (d == 730) "2 years" else "$d days") },
                        )
                    }
                }
                OutlinedTextField(
                    value = daysText,
                    onValueChange = { daysText = it.filter(Char::isDigit).take(4) },
                    label = { Text("Days") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(160.dp).padding(top = 4.dp),
                )
                AnimatedVisibility(hasBoth) {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Old and New Testament each day", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Read both side by side instead of front to back",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = mixed, onCheckedChange = { mixed = it })
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).forEach { n ->
                        FilterChip(selected = perDayText == "$n", onClick = { perDayText = "$n" }, label = { Text("$n") })
                    }
                }
                OutlinedTextField(
                    value = perDayText,
                    onValueChange = { perDayText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Chapters a day") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(160.dp).padding(top = 4.dp),
                )
            }
            CreateHeading("Start")
            Row {
                FilterChip(selected = !startTomorrow, onClick = { startTomorrow = false }, label = { Text("Today") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = startTomorrow, onClick = { startTomorrow = true }, label = { Text("Tomorrow") })
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CreateHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}
