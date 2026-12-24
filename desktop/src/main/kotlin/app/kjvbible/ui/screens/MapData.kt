package app.kjvbible.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import app.kjvbible.data.Place
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// Map pieces with no platform code in them. The iOS build compiles this file too (see ios/build.gradle.kts).

/** Shown instead of a map where the map engine can't run. */
@androidx.compose.runtime.Composable
internal fun NoMap(modifier: androidx.compose.ui.Modifier, text: String) {
    androidx.compose.foundation.layout.Box(
        modifier.then(androidx.compose.ui.Modifier.background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer)),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        androidx.compose.material3.Text(
            text,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = androidx.compose.ui.Modifier.padding(horizontal = 80.dp, vertical = 32.dp).widthIn(max = 560.dp),
        )
    }
}

/** OpenFreeMap vector styles: sharp at any zoom and screen density, no API key (same as Android). */
internal const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
internal const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

/** Labels in English first, whatever language the map data has. */
private val english = buildJsonArray {
    add(JsonPrimitive("coalesce"))
    add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("name:en")) })
    add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("name:latin")) })
    add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("name")) })
}

/** Rewrites a map style's labels to English only, as the Android app does after loading. */
internal fun englishLabels(style: JsonObject): JsonObject {
    val layers = style["layers"] as? JsonArray ?: return style
    val patched = JsonArray(
        layers.map { l ->
            val layer = l as? JsonObject ?: return@map l
            val layout = layer["layout"] as? JsonObject
            val tf = layout?.get("text-field")
            if (layer["type"]?.jsonPrimitive?.contentOrNull == "symbol" && tf != null && "name" in tf.toString()) {
                JsonObject(layer + ("layout" to JsonObject(layout + ("text-field" to english))))
            } else layer
        },
    )
    return JsonObject(style + ("layers" to patched))
}

/** A GeoJSON FeatureCollection of points with an id and a name. */
internal fun placesGeoJson(list: List<Place>): String = featureCollection(
    list.map { p ->
        point(p.lon, p.lat) {
            put("id", p.id)
            put("name", p.name)
        }
    },
)

internal fun point(lon: Double, lat: Double, props: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject {
    put("type", "Feature")
    put("geometry", buildJsonObject {
        put("type", "Point")
        put("coordinates", buildJsonArray { add(JsonPrimitive(lon)); add(JsonPrimitive(lat)) })
    })
    put("properties", buildJsonObject(props))
}

internal fun line(coords: List<Pair<Double, Double>>): JsonObject = buildJsonObject {
    put("type", "Feature")
    put("geometry", buildJsonObject {
        put("type", "LineString")
        put("coordinates", buildJsonArray { coords.forEach { (lon, lat) -> add(buildJsonArray { add(JsonPrimitive(lon)); add(JsonPrimitive(lat)) }) } })
    })
    put("properties", buildJsonObject {})
}

internal fun featureCollection(features: List<JsonElement>): String = buildJsonObject {
    put("type", "FeatureCollection")
    put("features", JsonArray(features))
}.toString()

internal fun JsonObject?.intProp(name: String): Int? = this?.get(name)?.jsonPrimitive?.intOrNull
    ?: this?.get(name)?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toInt()

/** A Google-style teardrop pin with a dark center (the Android pin, drawn with Compose graphics). */
internal fun pinBitmap(density: Float, scale: Float): ImageBitmap {
    val w = 26f * density * scale
    val h = 36f * density * scale
    val pad = 3f * density
    val bmp = ImageBitmap((w + pad * 2).toInt(), (h + pad).toInt())
    val c = Canvas(bmp)
    c.translate(pad, pad)
    val r = w / 2f
    val path = Path().apply {
        moveTo(r, h)
        cubicTo(r * 0.55f, h * 0.72f, 0f, h * 0.55f, 0f, r)
        arcTo(Rect(0f, 0f, w, w), 180f, 180f, false)
        cubicTo(w, h * 0.55f, r * 1.45f, h * 0.72f, r, h)
        close()
    }
    c.save()
    c.translate(0f, 1.5f * density)
    c.drawPath(path, Paint().apply { color = Color(0x33000000); isAntiAlias = true })
    c.restore()
    c.drawPath(path, Paint().apply { color = Color(0xFFEA4335); isAntiAlias = true })
    c.drawPath(path, Paint().apply { color = Color(0xFFB31412); style = PaintingStyle.Stroke; strokeWidth = 1f * density; isAntiAlias = true })
    c.drawCircle(androidx.compose.ui.geometry.Offset(r, r), r * 0.36f, Paint().apply { color = Color(0xFFB31412); isAntiAlias = true })
    return bmp
}

internal val MapAttributionText = "OpenFreeMap  ·  © OpenMapTiles  ·  © OpenStreetMap contributors"

