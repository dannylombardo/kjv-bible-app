package app.kjvbible.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import app.kjvbible.data.Place
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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
import org.maplibre.compose.style.BaseStyle

/** Whether the MapLibre engine can run here: it needs Java 25 (bundled with the installers). -Dkjv.noMap turns it off. */
object MapSupport {
    val available: Boolean = Runtime.version().feature() >= 25 && System.getProperty("kjv.noMap") == null

    /**
     * Whether the window draws with the graphics card (null until known). The map draws into the window's GPU
     * context, so with software rendering (no usable graphics driver) it can't be shown.
     */
    var gpu by androidx.compose.runtime.mutableStateOf<Boolean?>(null)

    /** Whether a Vulkan driver is installed (the map engine draws with Vulkan). Null until checked. */
    var vulkan by androidx.compose.runtime.mutableStateOf<Boolean?>(null)

    /** Creates and destroys a Vulkan instance once. Run off the UI thread at startup. */
    fun checkVulkan() {
        if (!available || System.getProperty("kjv.mapRuntime", "vulkan") != "vulkan") {
            vulkan = true
            return
        }
        vulkan = try {
            VulkanProbe.works()
        } catch (t: Throwable) {
            System.err.println("Vulkan check: $t")
            // Only a missing loader or driver means no map; anything else, let the map try.
            !(t is UnsatisfiedLinkError || t.message.orEmpty().contains("vulkan", ignoreCase = true))
        }
    }
}

private object VulkanProbe {
    fun works(): Boolean {
        // Run before any window exists, so the map engine hasn't loaded Vulkan yet.
        org.lwjgl.vulkan.VK.create()
        try {
            org.lwjgl.system.MemoryStack.stackPush().use { st ->
                val info = org.lwjgl.vulkan.VkInstanceCreateInfo.calloc(st)
                    .sType(org.lwjgl.vulkan.VK10.VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO)
                val p = st.mallocPointer(1)
                val r = org.lwjgl.vulkan.VK10.vkCreateInstance(info, null, p)
                if (r != org.lwjgl.vulkan.VK10.VK_SUCCESS) {
                    System.err.println("Vulkan check: vkCreateInstance returned $r")
                    return false
                }
                org.lwjgl.vulkan.VK10.vkDestroyInstance(org.lwjgl.vulkan.VkInstance(p.get(0), info), null)
                return true
            }
        } finally {
            org.lwjgl.vulkan.VK.destroy()
        }
    }
}

/** The map, or a note explaining why it can't be shown on this computer. */
@androidx.compose.runtime.Composable
internal fun MapOrNote(modifier: androidx.compose.ui.Modifier, map: @androidx.compose.runtime.Composable () -> Unit) {
    when {
        !MapSupport.available -> NoMap(modifier, "The map needs the installed app (it uses Java 25).")
        MapSupport.gpu == false -> NoMap(
            modifier,
            "The map needs graphics acceleration, and this window is drawn without it. Updating the graphics driver usually fixes this.",
        )
        MapSupport.vulkan == false -> NoMap(
            modifier,
            "The map needs Vulkan graphics, which this computer's graphics driver doesn't provide. Installing the latest driver from your graphics card or PC maker usually adds it.",
        )
        MapSupport.gpu == null || MapSupport.vulkan == null -> androidx.compose.foundation.layout.Box(modifier)
        else -> map()
    }
}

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
            modifier = androidx.compose.ui.Modifier.padding(32.dp),
        )
    }
}

/** OpenFreeMap vector styles: sharp at any zoom and screen density, no API key (same as Android). */
internal const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
internal const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

/** Loads a map style and rewrites its labels to English only, as the Android app does after loading. */
internal object MapStyles {
    private val cache = ConcurrentHashMap<String, BaseStyle>()
    private val client by lazy { HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build() }

    suspend fun load(url: String): BaseStyle = cache[url] ?: withContext(Dispatchers.IO) {
        runCatching {
            val res = client.send(HttpRequest.newBuilder(URI(url)).header("User-Agent", "KJV-Bible-Desktop").build(), HttpResponse.BodyHandlers.ofString())
            check(res.statusCode() == 200) { "HTTP ${res.statusCode()}" }
            BaseStyle.Json(englishLabels(Json.parseToJsonElement(res.body()) as JsonObject).toString()).also { cache[url] = it }
        }.getOrElse { BaseStyle.Uri(url) }
    }

    private val english = buildJsonArray {
        add(JsonPrimitive("coalesce"))
        add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("name:en")) })
        add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("name:latin")) })
        add(buildJsonArray { add(JsonPrimitive("get")); add(JsonPrimitive("name")) })
    }

    private fun englishLabels(style: JsonObject): JsonObject {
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

