package app.kjvbible.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.kjvbible.BibleApp
import app.kjvbible.ui.screens.PlansScreen
import app.kjvbible.ui.screens.PlanScreen
import app.kjvbible.ui.screens.PlanCreateScreen
import app.kjvbible.ui.screens.NotesScreen
import app.kjvbible.ui.screens.TimelineScreen
import app.kjvbible.ui.screens.JourneysScreen
import app.kjvbible.ui.screens.NoteScreen
import app.kjvbible.ui.screens.AskScreen
import app.kjvbible.ui.screens.ChangesScreen
import app.kjvbible.ui.screens.CompareScreen
import app.kjvbible.ui.screens.DefenseScreen
import app.kjvbible.ui.screens.DictionaryScreen
import app.kjvbible.ui.screens.DefenseTopicScreen
import app.kjvbible.ui.screens.AboutScreen
import app.kjvbible.ui.screens.BooksScreen
import app.kjvbible.ui.screens.HomeScreen
import app.kjvbible.ui.screens.MapScreen
import app.kjvbible.ui.screens.ReaderScreen
import app.kjvbible.ui.screens.ConcordanceScreen
import app.kjvbible.ui.screens.CrossRefsScreen
import app.kjvbible.ui.screens.FontScreen
import app.kjvbible.ui.screens.LexiconScreen
import app.kjvbible.ui.screens.SavedScreen
import app.kjvbible.ui.screens.StrongsScreen
import app.kjvbible.ui.screens.StudyScreen
import app.kjvbible.ui.screens.SearchScreen
import app.kjvbible.ui.screens.StyleScreen
import app.kjvbible.ui.screens.WordsScreen

val LocalApp = staticCompositionLocalOf<BibleApp> { error("BibleApp not provided") }

/** Controls whether the bars are shown (the reader hides them, and the phone's status bar, while you scroll). */
class ChromeState {
    var visible by mutableStateOf(true)
    var hiddenForSelection by mutableStateOf(false)
    private var travel = 0f

    /** Follows your finger: a little way down the chapter hides the bars, a little way back up shows them again. */
    fun scrolled(up: Float, threshold: Float) {
        if (up == 0f) return
        travel = if (travel * up < 0f) up else travel + up
        if (travel < -threshold) visible = false else if (travel > threshold) visible = true
    }
}

val LocalChrome = staticCompositionLocalOf { ChromeState() }

object Routes {
    const val HOME = "home"
    const val READ = "read"
    const val SEARCH = "search"
    const val STUDY = "study"
    const val SAVED = "saved?tab={tab}"
    const val CONCORDANCE = "concordance?word={word}"
    const val STRONGS = "strongs/{strong}"
    const val LEXICON = "lexicon?q={q}"
    const val XREFS = "xrefs/{verse}"
    const val FONTS = "fonts"
    const val STYLE = "style"
    const val BOOKS = "books"
    const val WORDS = "words/{book}/{chapter}/{verse}"
    const val MAP = "map?book={book}&chapter={chapter}&verse={verse}&place={place}"
    const val ABOUT = "about"
    const val COMPARE = "compare?book={book}&chapter={chapter}&verse={verse}"
    const val DEFENSE = "defense"
    const val DEFENSE_TOPIC = "defense/{key}"
    const val CHANGES = "changes?v={v}&word={word}"
    const val ASK = "ask?verse={verse}&q={q}&auto={auto}"
    const val DICTIONARY = "dictionary?word={word}"
    const val PLANS = "plans"
    const val PLAN = "plan/{id}"
    const val PLAN_NEW = "plan-new"
    const val NOTES = "notes"
    const val TIMELINE = "timeline?item={item}&tab={tab}"
    const val JOURNEYS = "journeys?id={id}"
    const val NOTE = "note?id={id}&verse={verse}&end={end}"

    fun words(book: Int, chapter: Int, verse: Int) = "words/$book/$chapter/$verse"
    fun map(book: Int = 0, chapter: Int = 0, verse: Int = 0, place: Int = 0) = "map?book=$book&chapter=$chapter&verse=$verse&place=$place"
    fun saved(tab: Int) = "saved?tab=$tab"
    fun concordance(word: String) = "concordance?word=${android.net.Uri.encode(word)}"
    fun strongs(strong: String) = "strongs/${android.net.Uri.encode(strong)}"
    fun lexicon(q: String) = "lexicon?q=${android.net.Uri.encode(q)}"
    fun xrefs(verse: Int) = "xrefs/$verse"
    fun compare(book: Int, chapter: Int, verse: Int = 0) = "compare?book=$book&chapter=$chapter&verse=$verse"
    fun defense(key: String) = "defense/$key"
    fun changes(version: Int, word: String) = "changes?v=$version&word=${android.net.Uri.encode(word)}"
    fun dictionary(word: String = "") = "dictionary?word=${android.net.Uri.encode(word)}"
    fun plan(id: Long) = "plan/$id"
    fun timeline(item: Int = 0, tab: Int = 0) = "timeline?item=$item&tab=$tab"
    fun journeys(id: Int = 0) = "journeys?id=$id"
    fun note(id: Long = 0, verse: Int = 0, end: Int = 0) = "note?id=$id&verse=$verse&end=$end"
    fun ask(verse: Int = 0, q: String = "") = "ask?verse=$verse&q=${android.net.Uri.encode(q)}"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    Tab(Routes.READ, "Read", Icons.AutoMirrored.Outlined.MenuBook, Icons.AutoMirrored.Rounded.MenuBook),
    Tab(Routes.SEARCH, "Search", Icons.Outlined.Search, Icons.Rounded.Search),
    Tab(Routes.STUDY, "Study", Icons.Outlined.LocalLibrary, Icons.Rounded.LocalLibrary),
    Tab(Routes.STYLE, "Style", Icons.Outlined.Palette, Icons.Rounded.Palette),
)
private val tabRoutes = tabs.map { it.route }.toSet()

/** Material "emphasized" easing curves. */
val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/** App-wide navigation helpers. */
class Navigator(private val nav: NavHostController, private val app: BibleApp) {
    fun tab(route: String) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /** Opens the reader at a passage. verse = 0 means the top of the chapter. */
    fun read(book: Int, chapter: Int, verse: Int = 0) {
        app.requestJump(book, chapter, verse)
        tab(Routes.READ)
    }

    fun go(route: String) = nav.navigate(route)
    fun back() = nav.popBackStack()
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Navigator not provided") }

/** [onFullScreen] is told when the phone's own status bar should be out of the way, and when it should be back. */
@Composable
fun AppRoot(app: BibleApp, startRoute: String? = null, onFullScreen: (Boolean) -> Unit = {}) {
    val nav = rememberNavController()
    val navigator = remember(nav) { Navigator(nav, app) }
    val chrome = remember { ChromeState() }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = route in tabRoutes && chrome.visible && !chrome.hiddenForSelection
    val fullScreen = !chrome.visible && !chrome.hiddenForSelection
    androidx.compose.runtime.LaunchedEffect(fullScreen) { onFullScreen(fullScreen) }
    androidx.compose.runtime.LaunchedEffect(startRoute) {
        if (!startRoute.isNullOrBlank()) {
            val jump = Regex("^read/(\\d+)/(\\d+)$").find(startRoute)
            when {
                jump != null -> {
                    app.requestJump(jump.groupValues[1].toInt(), jump.groupValues[2].toInt())
                    navigator.tab(Routes.READ)
                }
                startRoute in tabRoutes -> navigator.tab(startRoute)
                else -> navigator.go(startRoute)
            }
        }
    }

    CompositionLocalProvider(LocalApp provides app, LocalNavigator provides navigator, LocalChrome provides chrome) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                NavHost(
                    navController = nav,
                    startDestination = Routes.HOME,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = { enter() },
                    exitTransition = { exit() },
                    popEnterTransition = { popEnter() },
                    popExitTransition = { popExit() },
                ) {
                    composable(Routes.HOME) { HomeScreen() }
                    composable(Routes.READ) { ReaderScreen() }
                    composable(Routes.SEARCH) { SearchScreen() }
                    composable(Routes.STUDY) { StudyScreen() }
                    composable(Routes.FONTS) { FontScreen() }
                    composable(Routes.SAVED, arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })) { e ->
                        SavedScreen(e.arguments?.getInt("tab") ?: 0)
                    }
                    composable(Routes.CONCORDANCE, arguments = listOf(navArgument("word") { type = NavType.StringType; defaultValue = "" })) { e ->
                        ConcordanceScreen(e.arguments?.getString("word").orEmpty())
                    }
                    composable(Routes.LEXICON, arguments = listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" })) { e ->
                        LexiconScreen(e.arguments?.getString("q").orEmpty())
                    }
                    composable(Routes.STRONGS, arguments = listOf(navArgument("strong") { type = NavType.StringType })) { e ->
                        StrongsScreen(e.arguments?.getString("strong").orEmpty())
                    }
                    composable(Routes.XREFS, arguments = listOf(navArgument("verse") { type = NavType.IntType })) { e ->
                        CrossRefsScreen(e.arguments?.getInt("verse") ?: 43003016)
                    }
                    composable(Routes.STYLE) { StyleScreen() }
                    composable(
                        Routes.COMPARE,
                        arguments = listOf(
                            navArgument("book") { type = NavType.IntType; defaultValue = 43 },
                            navArgument("chapter") { type = NavType.IntType; defaultValue = 1 },
                            navArgument("verse") { type = NavType.IntType; defaultValue = 0 },
                        ),
                    ) { e ->
                        val a = e.arguments
                        CompareScreen(a?.getInt("book") ?: 43, a?.getInt("chapter") ?: 1, a?.getInt("verse") ?: 0)
                    }
                    composable(Routes.DEFENSE) { DefenseScreen() }
                    composable(Routes.DICTIONARY, arguments = listOf(navArgument("word") { type = NavType.StringType; defaultValue = "" })) { e ->
                        DictionaryScreen(e.arguments?.getString("word").orEmpty())
                    }
                    composable(Routes.DEFENSE_TOPIC, arguments = listOf(navArgument("key") { type = NavType.StringType })) { e ->
                        DefenseTopicScreen(e.arguments?.getString("key").orEmpty())
                    }
                    composable(
                        Routes.CHANGES,
                        arguments = listOf(
                            navArgument("v") { type = NavType.IntType; defaultValue = 1 },
                            navArgument("word") { type = NavType.StringType; defaultValue = "" },
                        ),
                    ) { e -> ChangesScreen(e.arguments?.getInt("v") ?: 1, e.arguments?.getString("word").orEmpty()) }
                    composable(
                        Routes.ASK,
                        arguments = listOf(
                            navArgument("verse") { type = NavType.IntType; defaultValue = 0 },
                            navArgument("q") { type = NavType.StringType; defaultValue = "" },
                            navArgument("auto") { type = NavType.IntType; defaultValue = 0 },
                        ),
                    ) { e -> AskScreen(e.arguments?.getInt("verse") ?: 0, e.arguments?.getString("q").orEmpty(), e.arguments?.getInt("auto") == 1) }
                    composable(Routes.BOOKS) { BooksScreen() }
                    composable(Routes.PLANS) { PlansScreen() }
                    composable(Routes.PLAN_NEW) { PlanCreateScreen() }
                    composable(Routes.PLAN, arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                        PlanScreen(e.arguments?.getLong("id") ?: 0L)
                    }
                    composable(Routes.NOTES) { NotesScreen() }
                    composable(
                        Routes.TIMELINE,
                        arguments = listOf(
                            navArgument("item") { type = NavType.IntType; defaultValue = 0 },
                            navArgument("tab") { type = NavType.IntType; defaultValue = 0 },
                        ),
                    ) { e -> TimelineScreen(e.arguments?.getInt("item") ?: 0, e.arguments?.getInt("tab") ?: 0) }
                    composable(Routes.JOURNEYS, arguments = listOf(navArgument("id") { type = NavType.IntType; defaultValue = 0 })) { e ->
                        JourneysScreen(e.arguments?.getInt("id") ?: 0)
                    }
                    composable(
                        Routes.NOTE,
                        arguments = listOf(
                            navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                            navArgument("verse") { type = NavType.IntType; defaultValue = 0 },
                            navArgument("end") { type = NavType.IntType; defaultValue = 0 },
                        ),
                    ) { e ->
                        val a = e.arguments
                        NoteScreen(a?.getLong("id") ?: 0L, a?.getInt("verse") ?: 0, a?.getInt("end") ?: 0)
                    }
                    composable(Routes.ABOUT) { AboutScreen() }
                    composable(
                        Routes.WORDS,
                        arguments = listOf(
                            navArgument("book") { type = NavType.IntType },
                            navArgument("chapter") { type = NavType.IntType },
                            navArgument("verse") { type = NavType.IntType },
                        ),
                    ) { e ->
                        val a = e.arguments!!
                        WordsScreen(a.getInt("book"), a.getInt("chapter"), a.getInt("verse"))
                    }
                    composable(
                        Routes.MAP,
                        arguments = listOf(
                            navArgument("book") { type = NavType.IntType; defaultValue = 0 },
                            navArgument("chapter") { type = NavType.IntType; defaultValue = 0 },
                            navArgument("verse") { type = NavType.IntType; defaultValue = 0 },
                            navArgument("place") { type = NavType.IntType; defaultValue = 0 },
                        ),
                    ) { e ->
                        val a = e.arguments!!
                        MapScreen(a.getInt("book"), a.getInt("chapter"), a.getInt("verse"), a.getInt("place"))
                    }
                }

                AnimatedVisibility(
                    visible = showBar,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = slideInVertically(tween(280, easing = EmphasizedDecelerate)) { it } + fadeIn(tween(200)),
                    exit = slideOutVertically(tween(220, easing = EmphasizedAccelerate)) { it } + fadeOut(tween(160)),
                ) {
                    NavigationBar {
                        tabs.forEach { t ->
                            val selected = route == t.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigator.tab(t.route) },
                                icon = { Icon(if (selected) t.selectedIcon else t.icon, contentDescription = t.label) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch() =
    initialState.destination.route in tabRoutes && targetState.destination.route in tabRoutes

private const val DURATION = 380

private fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(): EnterTransition =
    if (isTabSwitch()) {
        fadeIn(tween(220, delayMillis = 70)) + scaleIn(tween(260, delayMillis = 70, easing = EmphasizedDecelerate), initialScale = 0.97f)
    } else {
        slideIntoContainer(
            AnimatedContentTransitionScope.SlideDirection.Start,
            tween<IntOffset>(DURATION, easing = EmphasizedDecelerate),
            initialOffset = { it / 3 },
        ) + fadeIn(tween(DURATION / 2, delayMillis = 60))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(): ExitTransition =
    if (isTabSwitch()) {
        fadeOut(tween(90))
    } else {
        slideOutOfContainer(
            AnimatedContentTransitionScope.SlideDirection.Start,
            tween<IntOffset>(DURATION, easing = EmphasizedDecelerate),
            targetOffset = { it / 8 },
        ) + fadeOut(tween(DURATION / 2))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnter(): EnterTransition =
    if (isTabSwitch()) {
        fadeIn(tween(220, delayMillis = 70))
    } else {
        slideIntoContainer(
            AnimatedContentTransitionScope.SlideDirection.End,
            tween<IntOffset>(DURATION, easing = EmphasizedDecelerate),
            initialOffset = { it / 8 },
        ) + fadeIn(tween(DURATION / 2))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popExit(): ExitTransition =
    if (isTabSwitch()) {
        fadeOut(tween(90))
    } else {
        slideOutOfContainer(
            AnimatedContentTransitionScope.SlideDirection.End,
            tween<IntOffset>(DURATION, easing = EmphasizedAccelerate),
            targetOffset = { it / 3 },
        ) + fadeOut(tween(DURATION / 2))
    }
