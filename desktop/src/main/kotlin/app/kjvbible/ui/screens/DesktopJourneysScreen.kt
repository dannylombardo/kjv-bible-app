// Desktop copy of app/src/main/java/app/kjvbible/ui/screens/JourneysScreen.kt: the same screen, with the map drawn by
// maplibre-compose (MapLibre Native for desktop) instead of the Android MapView. Keep the UI in step with Android.
package app.kjvbible.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.Journey
import app.kjvbible.data.JourneyStop
import app.kjvbible.data.Verse
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.spanLabel
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.theme.isDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.serialization.json.put
import org.maplibre.compose.camera.CameraAnimation
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.convertToColor
import org.maplibre.compose.expressions.dsl.convertToString
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.textOffset
import org.maplibre.compose.expressions.value.LineCap
import org.maplibre.compose.expressions.value.LineJoin
import org.maplibre.compose.expressions.value.SymbolAnchor
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.Position

import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

@Composable
fun JourneysScreen(journeyId: Int) = BibleReady {
    app.kjvbible.desktop.FullWidth.Request()
    if (MapSupport.available) JourneysContent(journeyId) else NoMap(Modifier.fillMaxSize(), "The map needs the installed app (it uses Java 25).")
}

private fun hex(c: Long) = String.format("#%06X", c and 0xFFFFFF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JourneysContent(initialId: Int) {
    val app = LocalApp.current
    val bible = app.bible
    val nav = LocalNavigator.current
    val settings by app.reader.collectAsStateWithLifecycle()
    val dark = isDark(settings)
    val journeys by produceState(emptyList<Journey>()) { value = bible.journeys() }
    var journeyId by rememberSaveable { mutableIntStateOf(initialId) }
    LaunchedEffect(journeys) { if (journeyId == 0 && journeys.isNotEmpty()) journeyId = journeys.first().id }
    val journey = journeys.firstOrNull { it.id == journeyId }
    val stops by produceState(emptyList<JourneyStop>(), journeyId) { value = if (journeyId > 0) bible.journeyStops(journeyId) else emptyList() }
    var picking by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    val pager = rememberPagerState { stops.size + 1 }
    val scope = rememberCoroutineScope()

    val baseStyle by produceState<BaseStyle>(BaseStyle.Empty, dark) { value = MapStyles.load(if (dark) STYLE_DARK else STYLE_LIGHT) }
    val halo = if (dark) Color(0xFF202124) else Color.White
    val ink = if (dark) Color(0xFFF1F3F4) else Color(0xFF202124)
    val color = journey?.let { hex(it.color) } ?: "#888888"
    val routeJson = remember(stops, color) {
        featureCollection(if (stops.size > 1) listOf(kotlinx.serialization.json.JsonObject(line(stops.map { it.lon to it.lat }) + ("properties" to kotlinx.serialization.json.buildJsonObject { put("color", color) }))) else emptyList())
    }
    // Number each place once, with every visit ("2, 6"), so revisits don't stack.
    val stopsJson = remember(stops, color) {
        val byPlace = LinkedHashMap<Pair<Double, Double>, MutableList<JourneyStop>>()
        stops.forEach { byPlace.getOrPut(it.lat to it.lon) { ArrayList() } += it }
        featureCollection(
            byPlace.values.map { visits ->
                val s = visits.first()
                point(s.lon, s.lat) {
                    put("seq", s.seq)
                    put("n", visits.joinToString(",") { "${it.seq + 1}" }.let { if (it.length > 5) "${visits.first().seq + 1}+" else it })
                    put("name", s.name)
                    put("color", color)
                }
            },
        )
    }
    val current = stops.getOrNull(pager.currentPage - 1)
    val currentJson = remember(current, color) { featureCollection(listOfNotNull(current?.let { point(it.lon, it.lat) { put("color", color) } })) }

    val mapState = rememberMapState(
        baseStyle = baseStyle,
        initialCameraPosition = org.maplibre.compose.camera.CameraPosition(center = Position(35.23, 31.78), zoom = 4.5),
    ) {
        val route = rememberGeoJsonSource(GeoJsonData.JsonString(routeJson))
        val stopSrc = rememberGeoJsonSource(GeoJsonData.JsonString(stopsJson))
        val cur = rememberGeoJsonSource(GeoJsonData.JsonString(currentJson))
        LineLayer("route-casing", route, color = const(halo), width = const(7.dp), cap = const(LineCap.Round), join = const(LineJoin.Round))
        LineLayer(
            "route-line", route, color = feature["color"].convertToColor(), width = const(4.dp),
            cap = const(LineCap.Round), join = const(LineJoin.Round), dasharray = const(listOf(2f, 1.2f)),
        )
        CircleLayer("current-glow", cur, radius = const(22.dp), color = feature["color"].convertToColor(), opacity = const(0.25f))
        CircleLayer(
            "stops", stopSrc, radius = const(11.dp), color = feature["color"].convertToColor(),
            strokeColor = const(halo), strokeWidth = const(2.dp), hitPadding = 8.dp,
            onClick = { f ->
                val seq = f.firstOrNull()?.properties.intProp("seq")
                if (seq != null) scope.launch { pager.animateScrollToPage(seq + 1) }
                if (seq != null) ClickResult.Consume else ClickResult.Pass
            },
        )
        SymbolLayer(
            "stop-labels", stopSrc,
            textField = feature["n"].convertToString().cast(),
            textFont = const(listOf("Noto Sans Bold")),
            textSize = const(11.sp),
            textColor = const(Color.White),
            textAllowOverlap = const(true),
            textIgnorePlacement = const(true),
        )
        SymbolLayer(
            "stop-names", stopSrc,
            textField = feature["name"].convertToString().cast(),
            textFont = const(listOf("Noto Sans Bold")),
            textSize = const(12.5.sp),
            textColor = const(ink),
            textHaloColor = const(halo),
            textHaloWidth = const(1.6.dp),
            textAnchor = const(SymbolAnchor.Left),
            textOffset = textOffset(1.2.em, 0.em),
            textOptional = const(true),
        )
    }

    fun fitRoute() {
        if (stops.isEmpty()) return
        scope.launch {
            runCatching {
                if (stops.map { it.lat to it.lon }.distinct().size == 1) {
                    mapState.animateCamera(CameraUpdate(center = Position(stops[0].lon, stops[0].lat), zoom = 8.0), CameraAnimation.Ease { duration = 700.milliseconds })
                } else {
                    val cp = mapState.cameraForCoordinates(stops.map { Position(it.lon, it.lat) }, CameraFit(fitPadding = DpPadding(40.dp, 40.dp, 40.dp, 40.dp)))
                    if (cp != null) mapState.animateCamera(CameraUpdate(center = cp.center, zoom = minOf(cp.zoom, 9.0)), CameraAnimation.Ease { duration = 800.milliseconds })
                }
            }
        }
    }

    fun flyTo(s: JourneyStop) {
        scope.launch {
            runCatching {
                mapState.animateCamera(
                    CameraUpdate(center = Position(s.lon, s.lat), zoom = maxOf(mapState.cameraPosition.zoom, 7.0).coerceAtMost(9.5)),
                    CameraAnimation.Ease { duration = 700.milliseconds },
                )
            }
        }
    }

    // Fit the selected journey on screen.
    LaunchedEffect(stops, journey) {
        if (journey == null) return@LaunchedEffect
        pager.scrollToPage(0)
        fitRoute()
    }
    LaunchedEffect(pager.currentPage, stops) {
        if (journey == null) return@LaunchedEffect
        val s = stops.getOrNull(pager.currentPage - 1)
        if (s != null) flyTo(s) else if (stops.isNotEmpty()) fitRoute()
    }
    LaunchedEffect(playing, stops) {
        if (!playing) return@LaunchedEffect
        if (pager.currentPage >= stops.size) pager.scrollToPage(0)
        while (playing && pager.currentPage < stops.size) {
            delay(if (pager.currentPage == 0) 900 else 2600)
            pager.animateScrollToPage(pager.currentPage + 1)
        }
        playing = false
    }

    Box(Modifier.fillMaxSize()) {
        MapOrNote(Modifier.fillMaxSize()) { MaplibreMap(
            modifier = Modifier.fillMaxSize(),
            state = mapState,
            viewportInsets = PaddingValues(top = 130.dp, bottom = 250.dp),
            overlay = {},
        ) }

        // Top: journey name and picker
        Surface(
            onClick = { picking = true },
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = 6.dp,
            modifier = Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
        ) {
            Row(Modifier.padding(start = 4.dp, end = 12.dp).height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(journey?.color ?: 0xFF888888)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(journey?.name ?: "Journeys", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        journey?.let { "${spanLabel(it.start, it.end)} · ${stops.size} stops · tap to change" } ?: "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Rounded.ExpandMore, "Choose a journey")
            }
        }

        // Bottom: play button and stop cards
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ExtendedFloatingActionButton(
                    onClick = { playing = !playing },
                    icon = { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null) },
                    text = { Text(if (playing) "Pause" else "Follow the journey") },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                )
                Spacer(Modifier.weight(1f))
                if (pager.currentPage > 0) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 3.dp) {
                        Text(
                            "${pager.currentPage} of ${stops.size}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            HorizontalPager(
                pager,
                contentPadding = PaddingValues(horizontal = 20.dp),
                pageSpacing = 10.dp,
                modifier = Modifier.fillMaxWidth().height(176.dp),
            ) { page ->
                if (page == 0) {
                    JourneyIntro(journey, stops)
                } else {
                    stops.getOrNull(page - 1)?.let { StopCard(it, journey) }
                }
            }
        }
    }

    if (picking) {
        ModalBottomSheet(onDismissRequest = { picking = false }) {
            Text("Journeys", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 24.dp))
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)) {
                items(journeys, key = { it.id }) { j ->
                    Surface(
                        onClick = { picking = false; playing = false; journeyId = j.id },
                        shape = RoundedCornerShape(18.dp),
                        color = if (j.id == journeyId) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(j.color)))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(j.name, style = MaterialTheme.typography.titleMedium)
                                Text("${spanLabel(j.start, j.end)} · ${j.about}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JourneyIntro(j: Journey?, stops: List<JourneyStop>) {
    val nav = LocalNavigator.current
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Route, null, tint = Color(j?.color ?: 0xFF888888))
                Spacer(Modifier.width(8.dp))
                Text(j?.name ?: "", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Text(j?.about ?: "", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Text(
                stops.joinToString(" → ") { it.name },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text("Swipe to follow each stop", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun StopCard(s: JourneyStop, j: Journey?) {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val verse by produceState<Verse?>(null, s.verse) { value = app.bible.verse(s.verse) }
    Card(
        onClick = { nav.read(bookOf(s.verse), chapterOf(s.verse), verseOf(s.verse)) },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(Color(j?.color ?: 0xFF888888)), contentAlignment = Alignment.Center) {
                    Text("${s.seq + 1}", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                Text(s.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app.bible.refLabel(s.verse), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (s.note.isNotBlank()) {
                Text(s.note, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                verse?.text ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp).weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text("Tap to read", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (s.place > 0) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { nav.go(Routes.map(place = s.place)) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("About ${s.name}") }
                }
            }
        }
    }
}
