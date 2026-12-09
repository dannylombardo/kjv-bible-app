package app.kjvbible.ui.screens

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.verseId
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady

private val FULL = setOf("Concordance", "Ask", "Webster's 1828")

@Composable
fun StudyScreen() = BibleReady { StudyContent() }

private data class StudyCard(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tint: @Composable () -> Color,
    val onClick: () -> Unit,
)

@Composable
private fun StudyContent() {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val pos by app.position.collectAsStateWithLifecycle()
    val bookmarks by app.user.bookmarks.collectAsStateWithLifecycle()
    val highlights by app.user.highlights.collectAsStateWithLifecycle()
    val plans by app.user.plans.collectAsStateWithLifecycle()
    val notes by app.user.notes.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val here = verseId(pos.book, pos.chapter, maxOf(pos.verse, 1))
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp

    fun submit() {
        val q = query.trim()
        if (q.isEmpty()) return
        val strong = Regex("^[HhGg]\\s*\\d{1,4}$").matches(q)
        val ref = bible.parseReference(q)
        when {
            strong -> nav.go(Routes.strongs(q.replace(" ", "").uppercase()))
            ref != null -> nav.go(Routes.xrefs(verseId(ref.first, ref.second, ref.third ?: 1)))
            q.contains(' ') -> nav.go(Routes.lexicon(q))
            else -> nav.go(Routes.concordance(q))
        }
    }

    val cards = listOf(
        StudyCard("Ask", "Your offline study assistant: questions, verses, places", Icons.Outlined.AutoAwesome, { MaterialTheme.colorScheme.primary }) {
            nav.go(Routes.ask())
        },
        StudyCard("Defending the KJV", "History, manuscripts, and what modern versions change", Icons.Outlined.Shield, { MaterialTheme.colorScheme.error }) {
            nav.go(Routes.DEFENSE)
        },
        StudyCard("Compare versions", "KJV beside the BSB or ASV, ${bible.refLabel(pos.book, pos.chapter)}", Icons.AutoMirrored.Outlined.CompareArrows, { MaterialTheme.colorScheme.secondary }) {
            nav.go(Routes.compare(pos.book, pos.chapter, 0))
        },
        StudyCard("Timeline", "Events, kings, prophets and when each book was written", Icons.Outlined.Timeline, { MaterialTheme.colorScheme.secondary }) {
            nav.go(Routes.timeline())
        },
        StudyCard("Journeys", "Abraham, the Exodus, Jesus, Paul and more on the map", Icons.Outlined.Route, { MaterialTheme.colorScheme.error }) {
            nav.go(Routes.journeys())
        },
        StudyCard("Reading plans", if (plans.isEmpty()) "Bible in a year, or make your own" else "${plans.size} active", Icons.Outlined.CalendarMonth, { MaterialTheme.colorScheme.primary }) {
            nav.go(Routes.PLANS)
        },
        StudyCard("Notes", if (notes.isEmpty()) "Notes on verses and general notes" else "${notes.size} notes", Icons.Outlined.EditNote, { MaterialTheme.colorScheme.tertiary }) {
            nav.go(Routes.NOTES)
        },
        StudyCard("Concordance", "Every word in the KJV and every verse it's in", Icons.Outlined.Spellcheck, { MaterialTheme.colorScheme.primary }) {
            nav.go(Routes.concordance(""))
        },
        StudyCard("Webster's 1828", "Word definitions from the 1828 dictionary", Icons.AutoMirrored.Outlined.MenuBook, { MaterialTheme.colorScheme.tertiary }) {
            nav.go(Routes.dictionary())
        },
        StudyCard("Strong's lexicon", "Hebrew & Greek words, meanings and KJV usage", Icons.Outlined.Language, { MaterialTheme.colorScheme.tertiary }) {
            nav.go(Routes.lexicon(""))
        },
        StudyCard("Cross references", bible.refLabel(here), Icons.AutoMirrored.Outlined.CallSplit, { MaterialTheme.colorScheme.secondary }) {
            nav.go(Routes.xrefs(here))
        },
        StudyCard("Original text", bible.refLabel(here), Icons.Outlined.Translate, { MaterialTheme.colorScheme.primary }) {
            nav.go(Routes.words(pos.book, pos.chapter, maxOf(pos.verse, 1)))
        },
        StudyCard("Bookmarks", "${bookmarks.size} saved", Icons.Outlined.Bookmarks, { MaterialTheme.colorScheme.tertiary }) {
            nav.go(Routes.saved(0))
        },
        StudyCard("Highlights", "${highlights.size} highlighted", Icons.Outlined.BorderColor, { MaterialTheme.colorScheme.secondary }) {
            nav.go(Routes.saved(1))
        },
        StudyCard("Bible atlas", "Places in ${bible.refLabel(pos.book, pos.chapter)}", Icons.Outlined.Map, { MaterialTheme.colorScheme.primary }) {
            nav.go(Routes.map(pos.book, pos.chapter, 0))
        },
    )

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottom),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            Column {
                Text("Study", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("A word, H430 / G26, or John 3:16") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Words open the concordance, numbers open Strong's, references open cross references.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 6.dp),
                )
            }
        }
        items(cards, span = { if (it.title in FULL) GridItemSpan(2) else GridItemSpan(1) }) { c ->
            val tint = c.tint()
            Surface(
                onClick = c.onClick,
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().height(if (c.title in FULL) 120.dp else 136.dp),
            ) {
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(c.icon, null, tint = tint) }
                    Column {
                        Text(c.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            c.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
