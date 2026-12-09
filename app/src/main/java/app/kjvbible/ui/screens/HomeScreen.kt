package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Bookmarks
import app.kjvbible.data.Verse
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.components.SectionTitle
import app.kjvbible.ui.components.shareText
import app.kjvbible.ui.theme.Fonts
import app.kjvbible.ui.theme.highlightColor
import app.kjvbible.ui.theme.isDark
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen() = BibleReady { HomeContent() }

@Composable
private fun HomeContent() {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val settings by app.reader.collectAsStateWithLifecycle()
    val position by app.position.collectAsStateWithLifecycle()
    val highlights by app.user.highlights.collectAsStateWithLifecycle()
    val plans by app.user.plans.collectAsStateWithLifecycle()
    val notes by app.user.notes.collectAsStateWithLifecycle()
    val votd by produceState<Verse?>(null) { value = bible.verseOfTheDay() }
    val recent by produceState(emptyList<Verse>(), highlights) {
        value = bible.verses(highlights.keys.take(5)).sortedBy { v -> highlights.keys.indexOf(v.id) }
    }
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }

    val hour = LocalTime.now().hour
    val greeting = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = top + 16.dp, bottom = bottom)) {
        item {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(greeting, style = MaterialTheme.typography.headlineLarge)
                }
                IconButton(onClick = { nav.go(Routes.ABOUT) }) { Icon(Icons.Outlined.Info, "About") }
            }
        }
        item {
            AnimatedVisibility(
                visible = appeared && votd != null,
                enter = fadeIn(tween(500)) + slideInVertically(tween(500)) { it / 6 },
            ) {
                votd?.let { v -> VerseOfTheDay(v, settings.font, onRead = { nav.read(v.book, v.chapter, v.verse) }, onShare = {
                    shareText(context, "“${v.text}”\n— ${bible.refLabel(v.id)} (KJV)")
                }, onOriginal = { nav.go(Routes.words(v.book, v.chapter, v.verse)) }) }
            }
        }
        val active = plans.filter { !it.finished }.take(2)
        if (active.isNotEmpty()) {
            item { SectionTitle("Today's reading") }
            items(active, key = { "plan${it.id}" }) { p -> TodayReading(p) }
        }
        item {
            Card(
                onClick = { nav.read(position.book, position.chapter, 0) },
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                    Spacer(Modifier.size(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Continue reading", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(bible.refLabel(position.book, position.chapter), style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
        item {
            SectionTitle("Explore")
            // Two per row so every label fits on one line, even with large text.
            val tiles = listOf<Triple<ImageVector, String, () -> Unit>>(
                Triple(Icons.Rounded.AutoStories, "Books") { nav.go(Routes.BOOKS) },
                Triple(Icons.Rounded.Timeline, "Timeline") { nav.go(Routes.timeline()) },
                Triple(Icons.Rounded.Map, "Bible atlas") { nav.go(Routes.map()) },
                Triple(Icons.Rounded.Route, "Journeys") { nav.go(Routes.journeys()) },
                Triple(Icons.Rounded.Translate, "Hebrew & Greek") { nav.go(Routes.words(position.book, position.chapter, maxOf(position.verse, 1))) },
                Triple(Icons.Rounded.CalendarMonth, if (plans.isEmpty()) "Reading plans" else "Plans (${plans.size})") { nav.go(Routes.PLANS) },
                Triple(Icons.Rounded.EditNote, if (notes.isEmpty()) "Notes" else "Notes (${notes.size})") { nav.go(Routes.NOTES) },
                Triple(Icons.Rounded.Bookmarks, "Bookmarks") { nav.go(Routes.saved(0)) },
            )
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { (icon, label, go) -> QuickTile(icon, label, Modifier.weight(1f), go) }
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionTitle("Recent highlights") }
            items(recent, key = { it.id }) { v ->
                val dark = isDark(settings)
                Card(
                    onClick = { nav.read(v.book, v.chapter, v.verse) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                ) {
                    Row(Modifier.padding(16.dp)) {
                        Box(
                            Modifier.size(width = 4.dp, height = 40.dp).clip(CircleShape)
                                .background(highlightColor(highlights[v.id] ?: 0, dark).copy(alpha = 1f)),
                        )
                        Spacer(Modifier.size(12.dp))
                        Column {
                            Text(bible.refLabel(v.id), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(v.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerseOfTheDay(v: Verse, font: String, onRead: () -> Unit, onShare: () -> Unit, onOriginal: () -> Unit) {
    val bible = LocalApp.current.bible
    val c = MaterialTheme.colorScheme
    Card(
        onClick = onRead,
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = c.primaryContainer),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Box(
            Modifier.background(
                Brush.linearGradient(listOf(c.primaryContainer, c.tertiaryContainer.copy(alpha = 0.9f))),
            ),
        ) {
            Column(Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WbSunny, null, tint = c.onPrimaryContainer, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("VERSE OF THE DAY", style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.6.sp), color = c.onPrimaryContainer)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "“${v.text}”",
                    fontFamily = Fonts.family(font),
                    fontSize = 21.sp,
                    lineHeight = 31.sp,
                    fontStyle = FontStyle.Normal,
                    color = c.onPrimaryContainer,
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        bible.refLabel(v.id),
                        style = MaterialTheme.typography.titleMedium,
                        color = c.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalIconButton(onClick = onOriginal) { Icon(Icons.Rounded.Translate, "Hebrew/Greek") }
                    FilledTonalIconButton(onClick = onShare) { Icon(Icons.Outlined.Share, "Share") }
                }
            }
        }
    }
}

@Composable
private fun TodayReading(p: app.kjvbible.data.ReadingPlan) {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val day = p.nextDay
    val c = MaterialTheme.colorScheme
    Card(
        onClick = { nav.go(Routes.plan(p.id)) },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = c.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Row(Modifier.padding(start = 18.dp, top = 14.dp, bottom = 14.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${p.name} · Day ${day + 1} of ${p.total}",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.onSecondaryContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(dayLabel(app.bible, p.days[day]), style = MaterialTheme.typography.titleLarge, color = c.onSecondaryContainer)
                val behind = p.behind()
                if (behind > 0) Text(if (behind == 1) "1 day behind" else "$behind days behind", style = MaterialTheme.typography.labelMedium, color = c.error)
            }
            FilledTonalIconButton(onClick = { p.days[day].firstOrNull()?.let { nav.read(it.book, it.chapter) } }) {
                Icon(Icons.AutoMirrored.Rounded.MenuBook, "Read")
            }
            FilledIconButton(onClick = { app.user.setDayDone(p.id, day, true) }) { Icon(Icons.Rounded.Check, "Mark read") }
        }
    }
}

@Composable
private fun QuickTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.heightIn(min = 60.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.size(12.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
