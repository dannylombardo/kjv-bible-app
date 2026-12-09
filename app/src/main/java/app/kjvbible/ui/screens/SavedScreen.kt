package app.kjvbible.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.Verse
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.theme.HighlightColors
import kotlinx.coroutines.launch

@Composable
fun SavedScreen(initialTab: Int = 0) = BibleReady { SavedContent(initialTab) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedContent(initialTab: Int) {
    val app = LocalApp.current
    val bookmarks by app.user.bookmarks.collectAsStateWithLifecycle()
    val highlights by app.user.highlights.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = initialTab) { 2 }
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()

    val bookmarkVerses by produceState(emptyList<Verse>(), bookmarks) {
        val order = bookmarks.keys.toList()
        value = app.bible.verses(order).sortedBy { order.indexOf(it.id) }
    }
    val highlightVerses by produceState(emptyList<Verse>(), highlights) {
        val order = highlights.keys.toList()
        value = app.bible.verses(order).sortedBy { order.indexOf(it.id) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp)) {
            IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Saved & highlighted", style = MaterialTheme.typography.headlineSmall)
        }
        PrimaryTabRow(selectedTabIndex = pager.currentPage, containerColor = MaterialTheme.colorScheme.background) {
            Tab(selected = pager.currentPage == 0, onClick = { scope.launch { pager.animateScrollToPage(0) } },
                text = { Text("Bookmarks (${bookmarks.size})") })
            Tab(selected = pager.currentPage == 1, onClick = { scope.launch { pager.animateScrollToPage(1) } },
                text = { Text("Highlights (${highlights.size})") })
        }
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            if (page == 0) {
                VerseList(bookmarkVerses, null, Icons.Outlined.BookmarkBorder, "Tap a verse while reading, then Save, to bookmark it.") {
                    app.user.removeBookmarks(listOf(it))
                }
            } else {
                VerseList(highlightVerses, highlights, Icons.Outlined.DriveFileRenameOutline, "Tap a verse while reading and pick a color to highlight it.") {
                    app.user.setHighlight(listOf(it), null)
                }
            }
        }
    }
}

@Composable
private fun VerseList(
    verses: List<Verse>,
    colors: Map<Int, Int>?,
    emptyIcon: ImageVector,
    emptyText: String,
    onDelete: (Int) -> Unit,
) {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
    if (verses.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(emptyIcon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.size(12.dp))
                Text(emptyText, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottom)) {
        items(verses, key = { it.id }) { v ->
            Card(
                onClick = { nav.read(v.book, v.chapter, v.verse) },
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).animateItem(),
            ) {
                Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp)) {
                    colors?.get(v.id)?.let { c ->
                        Box(Modifier.padding(top = 4.dp).size(12.dp).clip(CircleShape).background(HighlightColors.getOrElse(c) { HighlightColors[0] }))
                        Spacer(Modifier.size(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(app.bible.refLabel(v.id), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(v.text, style = MaterialTheme.typography.bodyLarge)
                    }
                    IconButton(onClick = { onDelete(v.id) }) { Icon(Icons.Outlined.Delete, "Remove") }
                }
            }
        }
    }
}
