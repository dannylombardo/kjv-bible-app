package app.kjvbible.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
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
import androidx.compose.ui.graphics.toArgb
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
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.theme.isDark
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

/** Esri basemaps (no API key needed): a clean street map in light mode, dark gray canvas plus labels in dark mode. */
private class EsriSource(name: String, service: String, maxZoom: Int) : OnlineTileSourceBase(
    name, 1, maxZoom, 256, "",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$service/MapServer/tile/"),
    "Esri, HERE, Garmin, © OpenStreetMap contributors",
) {
    override fun getTileURLString(index: Long): String =
        baseUrl + MapTileIndex.getZoom(index) + "/" + MapTileIndex.getY(index) + "/" + MapTileIndex.getX(index)
}

private val LightStreets = EsriSource("EsriWorldStreet", "World_Street_Map", 19)
private val DarkBase = EsriSource("EsriDarkGrayBase", "Canvas/World_Dark_Gray_Base", 16)
private val DarkLabels = EsriSource("EsriDarkGrayLabels", "Canvas/World_Dark_Gray_Reference", 16)

private enum class Scope(val label: String, val icon: ImageVector) {
    VERSE("This verse", Icons.Rounded.FormatQuote),
    CHAPTER("This chapter", Icons.Rounded.ViewDay),
    ALL("All places", Icons.Rounded.Public),
}

@Composable
fun MapScreen(book: Int, chapter: Int, verse: Int) = BibleReady { MapContent(book, chapter, verse) }

@Composable
private fun MapContent(book: Int, chapter: Int, verse: Int) {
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

    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val density = LocalDensity.current.density
    val context = LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            minZoomLevel = 3.0
            maxZoomLevel = 18.0
            controller.setZoom(6.5)
            controller.setCenter(GeoPoint(31.78, 35.23))
        }
    }
    val markers = remember { HashMap<Int, Marker>() }
    val pinNormal = remember(density) { pin(context, 0xFFEA4335.toInt(), 0xFFB31412.toInt(), density, 1f) }
    val pinSelected = remember(density) { pin(context, 0xFFEA4335.toInt(), 0xFFB31412.toInt(), density, 1.35f) }
    val dot = remember(density, primary) { dot(context, primary, density) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onDetach()
        }
    }
    val labels = remember {
        TilesOverlay(MapTileProviderBasic(context, DarkLabels), context).apply {
            setLoadingBackgroundColor(android.graphics.Color.TRANSPARENT)
            setLoadingLineColor(android.graphics.Color.TRANSPARENT)
        }
    }
    LaunchedEffect(dark) {
        mapView.setTileSource(if (dark) DarkBase else LightStreets)
        mapView.maxZoomLevel = if (dark) 16.0 else 18.0
        mapView.overlays.remove(labels)
        if (dark) mapView.overlays.add(0, labels)
        mapView.invalidate()
    }

    fun focusOn(p: Place) {
        selected = p
        mapView.controller.animateTo(GeoPoint(p.lat - 0.04, p.lon), maxOf(mapView.zoomLevelDouble, 10.0), 650L)
    }

    fun fitAll() {
        val list = places.orEmpty()
        when {
            list.size == 1 -> mapView.controller.animateTo(GeoPoint(list[0].lat, list[0].lon), 10.0, 600L)
            list.size in 2..120 -> {
                val box = BoundingBox.fromGeoPoints(list.map { GeoPoint(it.lat, it.lon) })
                mapView.post { mapView.zoomToBoundingBox(box.increaseByScale(1.4f), true, (72 * density).toInt(), 11.0, 650L) }
            }
            list.size > 120 -> mapView.controller.animateTo(GeoPoint(31.6, 35.3), 6.6, 650L)
        }
    }

    LaunchedEffect(places, dot) {
        val list = places ?: return@LaunchedEffect
        mapView.overlays.removeAll { it is Marker }
        if (dark && labels !in mapView.overlays) mapView.overlays.add(0, labels)
        markers.clear()
        val many = list.size > 120
        list.forEach { p ->
            val m = Marker(mapView).apply {
                position = GeoPoint(p.lat, p.lon)
                title = p.name
                icon = if (many) dot else pinNormal
                setAnchor(Marker.ANCHOR_CENTER, if (many) Marker.ANCHOR_CENTER else Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { _, _ ->
                    focusOn(p)
                    true
                }
            }
            markers[p.id] = m
            mapView.overlays.add(m)
        }
        mapView.invalidate()
        if (list.size == 1) selected = list.first()
        fitAll()
    }
    LaunchedEffect(selected) {
        val many = (places?.size ?: 0) > 120
        markers.forEach { (id, m) ->
            val sel = id == selected?.id
            m.icon = if (sel) pinSelected else if (many) dot else pinNormal
            m.setAnchor(Marker.ANCHOR_CENTER, if (sel || !many) Marker.ANCHOR_BOTTOM else Marker.ANCHOR_CENTER)
        }
        selected?.let { s -> markers[s.id]?.let { mapView.overlays.remove(it); mapView.overlays.add(it) } }
        mapView.invalidate()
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
                MapFab(Icons.Rounded.FilterCenterFocus, "Show all") { fitAll() }
                MapFab(Icons.Rounded.Add, "Zoom in") { mapView.controller.zoomIn(250L) }
                MapFab(Icons.Rounded.Remove, "Zoom out") { mapView.controller.zoomOut(250L) }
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
                "Esri, HERE, Garmin, © OpenStreetMap contributors",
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

/** A Google-style teardrop pin with a white center. */
private fun pin(context: android.content.Context, fill: Int, stroke: Int, density: Float, scale: Float): BitmapDrawable {
    val w = 26f * density * scale
    val h = 36f * density * scale
    val bmp = Bitmap.createBitmap(w.toInt() + 2, h.toInt() + 2, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val r = w / 2f
    val path = Path().apply {
        moveTo(r, h)
        cubicTo(r * 0.55f, h * 0.72f, 0f, h * 0.55f, 0f, r)
        arcTo(0f, 0f, w, w, 180f, 180f, false)
        cubicTo(w, h * 0.55f, r * 1.45f, h * 0.72f, r, h)
        close()
    }
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40000000; maskFilter = null }
    c.save(); c.translate(1f, 1.5f); c.drawPath(path, shadow); c.restore()
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke; style = Paint.Style.STROKE; strokeWidth = 1.2f * density })
    c.drawCircle(r, r, r * 0.36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB31412.toInt() })
    return BitmapDrawable(context.resources, bmp)
}

private fun dot(context: android.content.Context, color: Int, density: Float): BitmapDrawable {
    val r = 4.5f * density
    val size = (r * 2 + 4 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawCircle(size / 2f, size / 2f, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    c.drawCircle(size / 2f, size / 2f, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = android.graphics.Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 1.5f * density
    })
    return BitmapDrawable(context.resources, bmp)
}
