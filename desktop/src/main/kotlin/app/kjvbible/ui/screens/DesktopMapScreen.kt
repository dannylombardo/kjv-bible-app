// Desktop copy of app/src/main/java/app/kjvbible/ui/screens/MapScreen.kt: the same screen, with the map drawn by
// maplibre-compose (MapLibre Native for desktop) instead of the Android MapView. Keep the UI in step with Android.
package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterCenterFocus
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.Place
import app.kjvbible.data.Verse
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.theme.isDark

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.launch
import org.maplibre.compose.camera.CameraAnimation
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.convertToString
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.image
import org.maplibre.compose.expressions.dsl.interpolate
import org.maplibre.compose.expressions.dsl.linear
import org.maplibre.compose.expressions.dsl.textOffset
import org.maplibre.compose.expressions.dsl.zoom
import org.maplibre.compose.expressions.value.SymbolAnchor
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.Position
import androidx.compose.ui.unit.em

private const val MANY = 120

private enum class Scope(val label: String, val icon: ImageVector) {
    VERSE("This verse", Icons.Rounded.FormatQuote),
    CHAPTER("This chapter", Icons.Rounded.ViewDay),
    ALL("All places", Icons.Rounded.Public),
}

@Composable
fun MapScreen(book: Int, chapter: Int, verse: Int, place: Int = 0) = BibleReady {
    app.kjvbible.desktop.FullWidth.Request()
    if (MapSupport.available) MapContent(book, chapter, verse, place) else NoMap(Modifier.fillMaxSize(), "The map needs the installed app (it uses Java 25).")
}

@Composable
private fun MapContent(book: Int, chapter: Int, verse: Int, place: Int) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val settings by app.reader.collectAsStateWithLifecycle()
    val dark = isDark(settings)
    val hasPassage = book > 0 && chapter > 0
    var scope by rememberSaveable { mutableStateOf(if (!hasPassage) Scope.ALL else if (verse > 0) Scope.VERSE else Scope.CHAPTER) }
    var selected by remember { mutableStateOf<Place?>(null) }
    var focusOnPlace: (Place) -> Unit = {}
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    val places by produceState<List<Place>?>(null, scope) {
        value = when (scope) {
            Scope.VERSE -> bible.placesForVerse(book, chapter, verse)
            Scope.CHAPTER -> bible.placesForChapter(book, chapter)
            Scope.ALL -> bible.allPlaces()
        }
    }
    val everyPlace by produceState(emptyList<Place>()) { value = bible.allPlaces() }
    val suggestions = remember(query, everyPlace) {
        val q = query.trim()
        if (q.length < 2) emptyList() else everyPlace.filter { it.name.contains(q, ignoreCase = true) }
            .sortedBy { if (it.name.startsWith(q, ignoreCase = true)) 0 else 1 }.take(30)
    }

    val density = LocalDensity.current.density
    val cs = rememberCoroutineScope()
    val baseStyle by produceState<BaseStyle>(BaseStyle.Empty, dark) { value = MapStyles.load(if (dark) STYLE_DARK else STYLE_LIGHT) }
    val pinNormal = remember(density) { pinBitmap(density, 1f) }
    val pinSelected = remember(density) { pinBitmap(density, 1.3f) }
    val many = (places?.size ?: 0) > MANY
    val placesJson = remember(places, selected) { placesGeoJson(places.orEmpty().filter { it.id != selected?.id }) }
    val selectedJson = remember(selected) { placesGeoJson(listOfNotNull(selected)) }
    val labelColor = if (dark) Color(0xFFF1F3F4) else Color(0xFF3C4043)
    val haloColor = if (dark) Color(0xFF202124) else Color.White

    fun pick(props: kotlinx.serialization.json.JsonObject?): ClickResult {
        val id = props.intProp("id") ?: return ClickResult.Pass
        val p = places?.firstOrNull { it.id == id } ?: everyPlace.firstOrNull { it.id == id } ?: return ClickResult.Pass
        focusOnPlace(p)
        return ClickResult.Consume
    }

    val mapState = rememberMapState(
        baseStyle = baseStyle,
        initialCameraPosition = CameraPosition(center = Position(35.23, 31.78), zoom = 5.8),
    ) {
        val src = rememberGeoJsonSource(GeoJsonData.JsonString(placesJson))
        val sel = rememberGeoJsonSource(GeoJsonData.JsonString(selectedJson))
        CircleLayer(
            "dots", src, visible = many,
            radius = interpolate(linear(), zoom(), 3 to const(3.5.dp), 9 to const(6.dp)),
            color = const(Color(0xFFEA4335)),
            strokeColor = const(Color.White),
            strokeWidth = const(1.5.dp),
            hitPadding = 10.dp,
            onClick = { f -> pick(f.firstOrNull()?.properties) },
        )
        SymbolLayer(
            "pins", src, visible = !many,
            iconImage = image(pinNormal),
            iconAnchor = const(SymbolAnchor.Bottom),
            iconAllowOverlap = const(true),
            textField = feature["name"].convertToString().cast(),
            textFont = const(listOf("Noto Sans Bold")),
            textSize = const(13.sp),
            textColor = const(labelColor),
            textHaloColor = const(haloColor),
            textHaloWidth = const(1.6.dp),
            textAnchor = const(SymbolAnchor.Left),
            textOffset = textOffset(0.9.em, (-1.1).em),
            textOptional = const(true),
            hitPadding = 6.dp,
            onClick = { f -> pick(f.firstOrNull()?.properties) },
        )
        SymbolLayer(
            "sel-pin", sel,
            iconImage = image(pinSelected),
            iconAnchor = const(SymbolAnchor.Bottom),
            iconAllowOverlap = const(true),
            textField = feature["name"].convertToString().cast(),
            textFont = const(listOf("Noto Sans Bold")),
            textSize = const(15.sp),
            textColor = const(labelColor),
            textHaloColor = const(haloColor),
            textHaloWidth = const(2.dp),
            textAnchor = const(SymbolAnchor.Left),
            textOffset = textOffset(1.0.em, (-1.3).em),
            textAllowOverlap = const(true),
        )
    }

    fun focusOn(p: Place) {
        selected = p
        cs.launch {
            runCatching {
                mapState.animateCamera(
                    CameraUpdate(center = Position(p.lon, p.lat), zoom = maxOf(mapState.cameraPosition.zoom, 9.0)),
                    CameraAnimation.Ease { duration = 650.milliseconds },
                )
            }
        }
    }
    focusOnPlace = ::focusOn

    fun fitAll() {
        val list = places.orEmpty()
        cs.launch {
            runCatching {
                when {
                    list.size == 1 -> mapState.animateCamera(CameraUpdate(center = Position(list[0].lon, list[0].lat), zoom = 9.0), CameraAnimation.Ease { duration = 600.milliseconds })
                    list.size in 2..MANY -> {
                        // Stay at region level so a few nearby towns don't drop you into a street map.
                        val cp = mapState.cameraForCoordinates(list.map { Position(it.lon, it.lat) }, CameraFit(fitPadding = DpPadding(48.dp, 48.dp, 48.dp, 48.dp)))
                        if (cp != null) mapState.animateCamera(CameraUpdate(center = cp.center, zoom = minOf(cp.zoom, 8.5)), CameraAnimation.Ease { duration = 650.milliseconds })
                    }
                    list.size > MANY -> mapState.animateCamera(CameraUpdate(center = Position(35.3, 31.6), zoom = 5.6), CameraAnimation.Ease { duration = 650.milliseconds })
                }
            }
        }
    }

    fun zoomBy(d: Double) {
        cs.launch { runCatching { mapState.animateCamera(CameraUpdate(zoom = mapState.cameraPosition.zoom + d), CameraAnimation.Ease { duration = 250.milliseconds }) } }
    }

    var fitted by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(places) {
        val list = places ?: return@LaunchedEffect
        if (fitted !== list) {
            val first = fitted == null
            fitted = list
            val target = if (first && place > 0) list.firstOrNull { it.id == place } else null
            when {
                target != null -> focusOn(target)
                else -> {
                    if (list.size == 1) selected = list.first()
                    fitAll()
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        MapOrNote(Modifier.fillMaxSize()) { MaplibreMap(
            modifier = Modifier.fillMaxSize(),
            state = mapState,
            viewportInsets = PaddingValues(top = 150.dp, bottom = 210.dp),
            interactions = MapInteractions { callbacks { click { onUnhandled { selected = null; ClickResult.Consume } } } },
            overlay = {},
        ) }

        // Floating search bar, Google Maps style.
        Column(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                    IconButton(onClick = {
                        if (searching || query.isNotEmpty()) {
                            query = ""; searching = false; focus.clearFocus()
                        } else nav.back()
                    }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                when {
                                    scope == Scope.VERSE && hasPassage -> "Places in ${bible.refLabel(book, chapter, verse)}"
                                    scope == Scope.CHAPTER && hasPassage -> "Places in ${bible.refLabel(book, chapter)}"
                                    else -> "Search Bible places"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it; searching = true },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                    } else {
                        Box(
                            Modifier.padding(end = 8.dp).size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${places?.size ?: "…"}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontSize = if ((places?.size ?: 0) > 99) 11.sp else 13.sp,
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(suggestions.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    LazyColumn(Modifier.heightIn(max = 340.dp)) {
                        items(suggestions, key = { it.id }) { p ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    query = ""; searching = false; focus.clearFocus()
                                    if (scope != Scope.ALL && places?.none { it.id == p.id } == true) scope = Scope.ALL
                                    focusOn(p)
                                }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                                Spacer(Modifier.width(14.dp))
                                Column {
                                    Text(p.name, style = MaterialTheme.typography.bodyLarge)
                                    if (p.region.isNotBlank()) {
                                        Text(p.region, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (suggestions.isEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val options = if (!hasPassage) listOf(Scope.ALL) else if (verse > 0) Scope.entries else listOf(Scope.CHAPTER, Scope.ALL)
                    items(options) { o ->
                        val on = scope == o
                        Surface(
                            onClick = { scope = o; selected = null },
                            shape = CircleShape,
                            color = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                            shadowElevation = 3.dp,
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(o.icon, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(o.label, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        // Bottom area: map controls, nearby list or the selected place's card.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Column(
                Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MapFab(Icons.Rounded.Route, "Journeys") { nav.go(Routes.journeys()) }
                MapFab(Icons.Rounded.FilterCenterFocus, "Show all") { fitAll() }
                MapFab(Icons.Rounded.Add, "Zoom in") { zoomBy(1.0) }
                MapFab(Icons.Rounded.Remove, "Zoom out") { zoomBy(-1.0) }
            }
            AnimatedContent(
                targetState = selected,
                transitionSpec = {
                    (slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(250))) togetherWith
                        (slideOutVertically(tween(220)) { it / 2 } + fadeOut(tween(150)))
                },
                label = "sheet",
            ) { p ->
                if (p != null) {
                    PlaceSheet(p, onClose = { selected = null }) { id -> nav.read(bookOf(id), chapterOf(id), verseOf(id)) }
                } else {
                    PlacesStrip(places, scope) { focusOn(it) }
                }
            }
        }
    }
}

@Composable
private fun MapFab(icon: ImageVector, label: String, onClick: () -> Unit) {
    SmallFloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
    ) { Icon(icon, label) }
}

@Composable
private fun PlacesStrip(places: List<Place>?, scope: Scope, onPick: (Place) -> Unit) {
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.navigationBarsPadding().padding(top = 10.dp, bottom = 12.dp)) {
            Handle()
            val list = places.orEmpty()
            Text(
                when {
                    places == null -> "Loading places…"
                    list.isEmpty() -> "No mapped places here. Try “This chapter” or “All places”."
                    scope == Scope.ALL -> "${list.size} places · tap a pin or search"
                    else -> "${list.size} place${if (list.size == 1) "" else "s"} mentioned"
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            if (list.isNotEmpty() && scope != Scope.ALL) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(list, key = { it.id }) { p ->
                        Surface(
                            onClick = { onPick(p) },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.width(200.dp),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Place, null, tint = androidx.compose.ui.graphics.Color(0xFFEA4335), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(
                                    p.description.ifBlank { p.region },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    minLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Text(
                MapAttributionText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(start = 20.dp, top = 8.dp),
            )
        }
    }
}

@Composable
private fun Handle() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

@Composable
private fun PlaceSheet(p: Place, onClose: () -> Unit, onOpen: (Int) -> Unit) {
    val bible = LocalApp.current.bible
    val refs by produceState(emptyList<Int>(), p.id) { value = bible.placeVerses(p.id) }
    val verses by produceState(emptyList<Verse>(), refs) { value = bible.verses(refs.take(60)) }
    var showAll by remember(p.id) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.navigationBarsPadding().padding(top = 10.dp, bottom = 12.dp)) {
            Handle()
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        listOfNotNull(p.region.ifBlank { null }, "${refs.size}${if (refs.size >= 400) "+" else ""} verses").joinToString("  ·  "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close") }
            }
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { refs.firstOrNull()?.let(onOpen) }, enabled = refs.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("First mention")
                }
                OutlinedButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Hide verses" else "All verses") }
            }
            if (p.description.isNotBlank()) {
                Text(
                    p.description,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp),
                    maxLines = if (showAll) 3 else 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AnimatedVisibility(showAll) {
                LazyColumn(Modifier.heightIn(max = 300.dp).padding(top = 8.dp)) {
                    items(verses, key = { it.id }) { v ->
                        Column(Modifier.fillMaxWidth().clickable { onOpen(v.id) }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Text(bible.refLabel(v.id), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(v.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}
