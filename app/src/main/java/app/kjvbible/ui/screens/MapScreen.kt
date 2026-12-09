package app.kjvbible.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.Place
import app.kjvbible.data.bookOf
import app.kjvbible.data.chapterOf
import app.kjvbible.data.verseOf
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.components.BibleReady
import app.kjvbible.ui.theme.isDark
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.TilesOverlay

/** Scope of places shown: 0 = this verse, 1 = this chapter, 2 = every place in the Bible. */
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
    var scope by rememberSaveable { mutableIntStateOf(if (!hasPassage) 2 else if (verse > 0) 0 else 1) }
    var selected by remember { mutableStateOf<Place?>(null) }
    var showVerses by remember { mutableStateOf(false) }

    val places by produceState<List<Place>?>(null, scope) {
        value = when (scope) {
            0 -> bible.placesForVerse(book, chapter, verse)
            1 -> bible.placesForChapter(book, chapter)
            else -> bible.allPlaces()
        }
    }
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val tertiary = MaterialTheme.colorScheme.tertiary.toArgb()
    val density = LocalDensity.current.density
    val context = LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0
            maxZoomLevel = 18.0
            controller.setZoom(6.0)
            controller.setCenter(GeoPoint(31.78, 35.23))
        }
    }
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
    LaunchedEffect(dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) TilesOverlay.INVERTED_COLORS else null)
        mapView.invalidate()
    }
    LaunchedEffect(places, primary) {
        val list = places ?: return@LaunchedEffect
        mapView.overlays.removeAll { it is Marker }
        val small = list.size > 60
        val icon = pinDrawable(context, if (small) tertiary else primary, density, if (small) 9f else 15f)
        list.forEach { p ->
            val m = Marker(mapView).apply {
                position = GeoPoint(p.lat, p.lon)
                title = p.name
                this.icon = icon
                setAnchor(Marker.ANCHOR_CENTER, if (small) Marker.ANCHOR_CENTER else Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { _, mv ->
                    selected = p
                    showVerses = false
                    mv.controller.animateTo(GeoPoint(p.lat, p.lon), maxOf(mv.zoomLevelDouble, 9.0), 600L)
                    true
                }
            }
            mapView.overlays.add(m)
        }
        mapView.invalidate()
        if (list.size == 1) {
            selected = list.first()
            mapView.controller.animateTo(GeoPoint(list[0].lat, list[0].lon), 9.0, 700L)
        } else if (list.size in 2..80) {
            val box = BoundingBox.fromGeoPoints(list.map { GeoPoint(it.lat, it.lon) })
            mapView.post { mapView.zoomToBoundingBox(box.increaseByScale(1.5f), true, (64 * density).toInt(), 10.0, 700L) }
        } else if (list.size > 80) {
            mapView.controller.animateTo(GeoPoint(31.9, 35.5), 6.5, 700L)
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        Column(Modifier.statusBarsPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Spacer(Modifier.size(8.dp))
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f)) {
                    Text(
                        when {
                            !hasPassage -> "Bible atlas"
                            scope == 0 -> bible.refLabel(book, chapter, verse)
                            scope == 1 -> bible.refLabel(book, chapter)
                            else -> "Bible atlas"
                        } + (places?.let { "  ·  ${it.size} place${if (it.size == 1) "" else "s"}" } ?: ""),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            if (hasPassage) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (verse > 0) {
                        FilterChip(scope == 0, onClick = { scope = 0 }, label = { Text("Verse") }, colors = chipColors())
                    }
                    FilterChip(scope == 1, onClick = { scope = 1 }, label = { Text("Chapter") }, colors = chipColors())
                    FilterChip(scope == 2, onClick = { scope = 2 }, label = { Text("All places") }, colors = chipColors())
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val list = places.orEmpty()
            AnimatedVisibility(
                visible = selected == null && list.size in 2..80,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.navigationBarsPadding(),
                ) {
                    items(list, key = { it.id }) { p ->
                        AssistChip(
                            onClick = {
                                selected = p
                                mapView.controller.animateTo(GeoPoint(p.lat, p.lon), 9.0, 600L)
                            },
                            label = { Text(p.name) },
                            leadingIcon = { Icon(Icons.Rounded.Place, null, Modifier.size(18.dp)) },
                            colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        )
                    }
                }
            }
            if (places != null && list.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.navigationBarsPadding().padding(16.dp),
                ) {
                    Text(
                        "No mapped places in this ${if (scope == 0) "verse" else "chapter"}. Try “Chapter” or “All places”.",
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            AnimatedContent(
                targetState = selected,
                transitionSpec = {
                    (slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(250))) togetherWith fadeOut(tween(150))
                },
                label = "place",
            ) { p ->
                if (p != null) {
                    PlaceCard(p, showVerses, onToggleVerses = { showVerses = !showVerses }, onClose = { selected = null }) { id ->
                        nav.read(bookOf(id), chapterOf(id), verseOf(id))
                    }
                } else {
                    Spacer(Modifier.height(0.dp))
                }
            }
        }
    }
}

@Composable
private fun chipColors() = androidx.compose.material3.FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
)

@Composable
private fun PlaceCard(p: Place, showVerses: Boolean, onToggleVerses: () -> Unit, onClose: () -> Unit, onOpen: (Int) -> Unit) {
    val bible = LocalApp.current.bible
    val refs by produceState(emptyList<Int>(), p.id) { value = bible.placeVerses(p.id) }
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.headlineSmall)
                    if (p.region.isNotBlank()) {
                        Text(p.region, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close") }
            }
            if (p.description.isNotBlank()) {
                Text(p.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 12.dp, top = 6.dp))
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onToggleVerses) {
                    Text(if (showVerses) "Hide verses" else "Mentioned in ${refs.size}${if (refs.size >= 400) "+" else ""} verse${if (refs.size == 1) "" else "s"}")
                }
            }
            AnimatedVisibility(showVerses) {
                LazyColumn(Modifier.heightIn(max = 260.dp).padding(top = 8.dp, end = 12.dp)) {
                    items(refs) { id ->
                        Text(
                            bible.refLabel(id),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clickable { onOpen(id) }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun pinDrawable(context: android.content.Context, color: Int, density: Float, radiusDp: Float): BitmapDrawable {
    val r = radiusDp * density
    val size = (r * 2 + 4 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    c.drawCircle(size / 2f, size / 2f, r, fill)
    c.drawCircle(size / 2f, size / 2f, r, stroke)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE }
    c.drawCircle(size / 2f, size / 2f, r * 0.32f, dot)
    return BitmapDrawable(context.resources, bmp)
}
