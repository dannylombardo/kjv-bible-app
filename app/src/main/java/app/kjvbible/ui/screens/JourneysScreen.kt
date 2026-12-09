package app.kjvbible.ui.screens

import android.graphics.RectF
import android.view.Gravity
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

@Composable
fun JourneysScreen(journeyId: Int) = BibleReady { JourneysContent(journeyId) }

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

    val density = LocalDensity.current.density
    val context = LocalContext.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    fun padding() = intArrayOf((40 * density).toInt(), (130 * density).toInt(), (40 * density).toInt(), (250 * density).toInt())

    fun fitRoute() {
        val m = map ?: return
        if (stops.isEmpty()) return
        if (stops.map { it.lat to it.lon }.distinct().size == 1) {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(stops[0].lat, stops[0].lon), 8.0), 700)
            return
        }
        val b = LatLngBounds.Builder().apply { stops.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        m.getCameraForLatLngBounds(b, padding())?.let { cp ->
            m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(cp).zoom(minOf(cp.zoom, 9.0)).build()), 800)
        }
    }

    fun flyTo(s: JourneyStop) {
        val m = map ?: return
        val pd = padding()
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(s.lat, s.lon)).zoom(maxOf(m.cameraPosition.zoom, 7.0).coerceAtMost(9.5))
                    .padding(0.0, pd[1].toDouble(), 0.0, pd[3].toDouble()).build(),
            ),
            700,
        )
    }

    LaunchedEffect(Unit) {
        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.apply {
                isLogoEnabled = false
                isAttributionEnabled = false
                isTiltGesturesEnabled = false
                compassGravity = Gravity.TOP or Gravity.END
                setCompassMargins(0, (140 * density).toInt(), (16 * density).toInt(), 0)
            }
            m.setMinZoomPreference(2.0)
            m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(31.78, 35.23), 4.5))
            m.addOnMapClickListener { ll ->
                val pt = m.projection.toScreenLocation(ll)
                val r = 20 * density
                val hit = m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "stops").firstOrNull()
                val seq = hit?.getNumberProperty("seq")?.toInt()
                if (seq != null) scope.launch { pager.animateScrollToPage(seq + 1) }
                seq != null
            }
        }
    }
    LaunchedEffect(map, dark) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { st ->
            st.layers.filterIsInstance<SymbolLayer>().forEach { l ->
                val tf = l.textField
                val raw = (tf.expression ?: tf.value)?.toString().orEmpty()
                if ("name" in raw) {
                    l.setProperties(PropertyFactory.textField(Expression.coalesce(Expression.get("name:en"), Expression.get("name:latin"), Expression.get("name"))))
                }
            }
            st.addSource(GeoJsonSource("route"))
            st.addSource(GeoJsonSource("stops"))
            st.addSource(GeoJsonSource("current"))
            val halo = if (dark) "#202124" else "#FFFFFF"
            val ink = if (dark) "#F1F3F4" else "#202124"
            st.addLayer(
                LineLayer("route-casing", "route").withProperties(
                    PropertyFactory.lineColor(halo), PropertyFactory.lineWidth(7f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
            st.addLayer(
                LineLayer("route-line", "route").withProperties(
                    PropertyFactory.lineColor(Expression.get("color")), PropertyFactory.lineWidth(4f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    PropertyFactory.lineDasharray(arrayOf(2f, 1.2f)),
                ),
            )
            st.addLayer(
                CircleLayer("current-glow", "current").withProperties(
                    PropertyFactory.circleRadius(22f), PropertyFactory.circleColor(Expression.get("color")), PropertyFactory.circleOpacity(0.25f),
                ),
            )
            st.addLayer(
                CircleLayer("stops", "stops").withProperties(
                    PropertyFactory.circleRadius(11f), PropertyFactory.circleColor(Expression.get("color")),
                    PropertyFactory.circleStrokeColor(halo), PropertyFactory.circleStrokeWidth(2f),
                ),
            )
            st.addLayer(
                SymbolLayer("stop-labels", "stops").withProperties(
                    PropertyFactory.textField(Expression.get("n")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(11f),
                    PropertyFactory.textColor("#FFFFFF"),
                    PropertyFactory.textAllowOverlap(true),
                    PropertyFactory.textIgnorePlacement(true),
                ),
            )
            st.addLayer(
                SymbolLayer("stop-names", "stops").withProperties(
                    PropertyFactory.textField(Expression.get("name")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(12.5f),
                    PropertyFactory.textColor(ink),
                    PropertyFactory.textHaloColor(halo),
                    PropertyFactory.textHaloWidth(1.6f),
                    PropertyFactory.textAnchor("left"),
                    PropertyFactory.textOffset(arrayOf(1.2f, 0f)),
                    PropertyFactory.textOptional(true),
                ),
            )
            style = st
        }
    }

    // Draw the selected journey and fit it on screen.
    LaunchedEffect(style, stops, journey) {
        val st = style ?: return@LaunchedEffect
        val j = journey ?: return@LaunchedEffect
        val color = hex(j.color)
        val line = Feature.fromGeometry(LineString.fromLngLats(stops.map { Point.fromLngLat(it.lon, it.lat) })).apply { addStringProperty("color", color) }
        st.getSourceAs<GeoJsonSource>("route")?.setGeoJson(FeatureCollection.fromFeatures(if (stops.size > 1) listOf(line) else emptyList()))
        // Number each place once, with every visit ("2, 6"), so revisits don't stack.
        val byPlace = LinkedHashMap<Pair<Double, Double>, MutableList<JourneyStop>>()
        stops.forEach { byPlace.getOrPut(it.lat to it.lon) { ArrayList() } += it }
        val pts = byPlace.values.map { visits ->
            val s = visits.first()
            Feature.fromGeometry(Point.fromLngLat(s.lon, s.lat)).apply {
                addNumberProperty("seq", s.seq)
                addStringProperty("n", visits.joinToString(",") { "${it.seq + 1}" }.let { if (it.length > 5) "${visits.first().seq + 1}+" else it })
                addStringProperty("name", s.name)
                addStringProperty("color", color)
            }
        }
        st.getSourceAs<GeoJsonSource>("stops")?.setGeoJson(FeatureCollection.fromFeatures(pts))
        pager.scrollToPage(0)
        fitRoute()
    }
    LaunchedEffect(style, pager.currentPage, stops) {
        val st = style ?: return@LaunchedEffect
        val j = journey ?: return@LaunchedEffect
        val s = stops.getOrNull(pager.currentPage - 1)
        st.getSourceAs<GeoJsonSource>("current")?.setGeoJson(
            FeatureCollection.fromFeatures(listOfNotNull(s?.let { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply { addStringProperty("color", hex(j.color)) } })),
        )
        if (s != null) flyTo(s) else if (map != null && stops.isNotEmpty()) fitRoute()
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
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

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
