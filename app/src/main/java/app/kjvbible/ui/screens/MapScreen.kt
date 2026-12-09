package app.kjvbible.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** OpenFreeMap vector styles: sharp at any zoom and screen density, no API key. */
internal const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
internal const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
private const val ATTRIBUTION = "OpenFreeMap  ·  © OpenMapTiles  ·  © OpenStreetMap contributors"
private const val MANY = 120

private enum class Scope(val label: String, val icon: ImageVector) {
    VERSE("This verse", Icons.Rounded.FormatQuote),
    CHAPTER("This chapter", Icons.Rounded.ViewDay),
    ALL("All places", Icons.Rounded.Public),
}

@Composable
fun MapScreen(book: Int, chapter: Int, verse: Int, place: Int = 0) = BibleReady { MapContent(book, chapter, verse, place) }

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
    val context = LocalContext.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val pinNormal = remember(density) { pin(0xFFEA4335.toInt(), 0xFFB31412.toInt(), density, 1f) }
    val pinSelected = remember(density) { pin(0xFFEA4335.toInt(), 0xFFB31412.toInt(), density, 1.3f) }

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

    // Padding that keeps pins clear of the search bar and the bottom card.
    fun pad() = intArrayOf((48 * density).toInt(), (175 * density).toInt(), (48 * density).toInt(), (230 * density).toInt())

    fun focusOn(p: Place) {
        selected = p
        val m = map ?: return
        val zoom = maxOf(m.cameraPosition.zoom, 9.0)
        val pd = pad()
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                org.maplibre.android.camera.CameraPosition.Builder()
                    .target(LatLng(p.lat, p.lon)).zoom(zoom).padding(0.0, pd[1].toDouble(), 0.0, pd[3].toDouble()).build(),
            ),
            650,
        )
    }

    fun fitAll() {
        val m = map ?: return
        val list = places.orEmpty()
        val pd = pad()
        when {
            list.size == 1 -> m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(list[0].lat, list[0].lon), 9.0), 600)
            list.size in 2..MANY -> {
                val b = LatLngBounds.Builder().apply { list.forEach { include(LatLng(it.lat, it.lon)) } }.build()
                // Stay at region level so a few nearby towns don't drop you into a street map.
                val cp = m.getCameraForLatLngBounds(b, pd)
                if (cp != null) {
                    val target = org.maplibre.android.camera.CameraPosition.Builder(cp).zoom(minOf(cp.zoom, 8.5)).build()
                    m.animateCamera(CameraUpdateFactory.newCameraPosition(target), 650)
                }
            }
            list.size > MANY -> m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(31.6, 35.3), 5.6), 650)
        }
    }

    LaunchedEffect(Unit) {
        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.apply {
                isLogoEnabled = false
                isAttributionEnabled = false
                isTiltGesturesEnabled = false
                compassGravity = Gravity.TOP or Gravity.END
                setCompassMargins(0, (150 * density).toInt(), (16 * density).toInt(), 0)
            }
            m.setMinZoomPreference(2.5)
            m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(31.78, 35.23), 5.8))
            m.addOnMapClickListener { ll ->
                val pt = m.projection.toScreenLocation(ll)
                val r = 22 * density
                val hit = m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "sel-pin", "pins", "dots").firstOrNull()
                val id = hit?.getNumberProperty("id")?.toInt()
                val p = id?.let { i -> places?.firstOrNull { it.id == i } ?: everyPlace.firstOrNull { it.id == i } }
                if (p != null) focusOn(p) else selected = null
                true
            }
        }
    }
    LaunchedEffect(map, dark) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { st ->
            // English place names only, instead of English plus Hebrew/Arabic.
            st.layers.filterIsInstance<SymbolLayer>().forEach { l ->
                val tf = l.textField
                val raw = (tf.expression ?: tf.value)?.toString().orEmpty()
                if ("name" in raw) {
                    l.setProperties(
                        PropertyFactory.textField(
                            Expression.coalesce(Expression.get("name:en"), Expression.get("name:latin"), Expression.get("name")),
                        ),
                    )
                }
            }
            st.addImage("pin", pinNormal)
            st.addImage("pin-sel", pinSelected)
            st.addSource(GeoJsonSource("places"))
            st.addSource(GeoJsonSource("selected"))
            val labelColor = if (dark) "#F1F3F4" else "#3C4043"
            val haloColor = if (dark) "#202124" else "#FFFFFF"
            st.addLayer(
                CircleLayer("dots", "places").withProperties(
                    PropertyFactory.circleRadius(Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(3, 3.5f), Expression.stop(9, 6f))),
                    PropertyFactory.circleColor("#EA4335"),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(1.5f),
                ),
            )
            st.addLayer(
                SymbolLayer("pins", "places").withProperties(
                    PropertyFactory.iconImage("pin"),
                    PropertyFactory.iconAnchor("bottom"),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.textField(Expression.get("name")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(13f),
                    PropertyFactory.textColor(labelColor),
                    PropertyFactory.textHaloColor(haloColor),
                    PropertyFactory.textHaloWidth(1.6f),
                    PropertyFactory.textAnchor("left"),
                    PropertyFactory.textOffset(arrayOf(0.9f, -1.1f)),
                    PropertyFactory.textOptional(true),
                ),
            )
            st.addLayer(
                SymbolLayer("sel-pin", "selected").withProperties(
                    PropertyFactory.iconImage("pin-sel"),
                    PropertyFactory.iconAnchor("bottom"),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.textField(Expression.get("name")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(15f),
                    PropertyFactory.textColor(labelColor),
                    PropertyFactory.textHaloColor(haloColor),
                    PropertyFactory.textHaloWidth(2f),
                    PropertyFactory.textAnchor("left"),
                    PropertyFactory.textOffset(arrayOf(1.0f, -1.3f)),
                    PropertyFactory.textAllowOverlap(true),
                ),
            )
            style = st
        }
    }

    fun feature(p: Place) = Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
        addNumberProperty("id", p.id)
        addStringProperty("name", p.name)
    }

    var fitted by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(style, places) {
        val st = style ?: return@LaunchedEffect
        val list = places ?: return@LaunchedEffect
        val many = list.size > MANY
        val visible = list.filter { it.id != selected?.id }
        st.getSourceAs<GeoJsonSource>("places")?.setGeoJson(FeatureCollection.fromFeatures(visible.map(::feature)))
        st.getLayer("dots")?.setProperties(PropertyFactory.visibility(if (many) "visible" else "none"))
        st.getLayer("pins")?.setProperties(PropertyFactory.visibility(if (many) "none" else "visible"))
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
    LaunchedEffect(style, selected) {
        val st = style ?: return@LaunchedEffect
        val s = selected
        st.getSourceAs<GeoJsonSource>("selected")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(s?.let(::feature))))
        places?.let { list ->
            st.getSourceAs<GeoJsonSource>("places")?.setGeoJson(FeatureCollection.fromFeatures(list.filter { it.id != s?.id }.map(::feature)))
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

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
                MapFab(Icons.Rounded.Add, "Zoom in") { map?.animateCamera(CameraUpdateFactory.zoomIn(), 250) }
                MapFab(Icons.Rounded.Remove, "Zoom out") { map?.animateCamera(CameraUpdateFactory.zoomOut(), 250) }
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
                ATTRIBUTION,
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

/** A Google-style teardrop pin with a dark center, drawn at screen density so it stays crisp. */
private fun pin(fill: Int, stroke: Int, density: Float, scale: Float): Bitmap {
    val w = 26f * density * scale
    val h = 36f * density * scale
    val pad = 3f * density
    val bmp = Bitmap.createBitmap((w + pad * 2).toInt(), (h + pad * 2).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.translate(pad, pad)
    val r = w / 2f
    val path = Path().apply {
        moveTo(r, h)
        cubicTo(r * 0.55f, h * 0.72f, 0f, h * 0.55f, 0f, r)
        arcTo(0f, 0f, w, w, 180f, 180f, false)
        cubicTo(w, h * 0.55f, r * 1.45f, h * 0.72f, r, h)
        close()
    }
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55000000
        maskFilter = android.graphics.BlurMaskFilter(2f * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    c.save(); c.translate(0f, 1.5f * density); c.drawPath(path, shadow); c.restore()
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke; style = Paint.Style.STROKE; strokeWidth = 1f * density })
    c.drawCircle(r, r, r * 0.36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB31412.toInt() })
    // Bottom padding must match the top so iconAnchor("bottom") lands the tip on the point.
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, (h + pad).toInt())
}
