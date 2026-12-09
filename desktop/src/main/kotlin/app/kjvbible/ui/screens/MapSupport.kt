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
