package app.kjvbible.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.maplibre.compose.style.BaseStyle
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithURL

/** Every iPhone and iPad that runs the app can draw the map (it uses Metal). */
object MapSupport {
    const val available = true
}

@Composable
internal fun MapOrNote(@Suppress("UNUSED_PARAMETER") modifier: Modifier, map: @Composable () -> Unit) = map()

/** Loads a map style with English labels. Styles are kept for the session, and by the system between sessions. */
internal object MapStyles {
    private val cache = HashMap<String, BaseStyle>()

    /** Called from the UI thread. */
    suspend fun load(url: String): BaseStyle = cache[url] ?: runCatching {
        val style = Json.parseToJsonElement(checkNotNull(fetch(url)) { "No map style" }) as JsonObject
        BaseStyle.Json(englishLabels(style).toString()).also { cache[url] = it }
    }.getOrElse {
        if (it is kotlinx.coroutines.CancellationException) throw it
        BaseStyle.Uri(url)
    }

    private suspend fun fetch(url: String): String? = suspendCancellableCoroutine { c ->
        val task = NSURLSession.sharedSession.dataTaskWithURL(NSURL.URLWithString(url)!!) { data, response, _ ->
            val ok = (response as? NSHTTPURLResponse)?.statusCode == 200L
            c.resume(if (ok && data != null) NSString.create(data, NSUTF8StringEncoding)?.toString() else null)
        }
        c.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}
