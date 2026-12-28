package app.kjvbible.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
            // LWJGL loads the Vulkan loader when VK is first touched; failing that means no driver.
            System.err.println("Vulkan check: $t")
            false
        }
    }
}

private object VulkanProbe {
    fun works(): Boolean {
        // VK creates itself (loads vulkan-1.dll / libvulkan.so.1) the first time it is used.
        org.lwjgl.vulkan.VK.getFunctionProvider()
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
}
