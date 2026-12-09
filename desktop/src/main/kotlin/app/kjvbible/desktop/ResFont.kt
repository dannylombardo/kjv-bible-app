@file:Suppress("PackageDirectoryMismatch")

package app.kjvbible.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.kjvbible.R

private val fontBytes = HashMap<Int, ByteArray>()

private fun bytes(resId: Int): ByteArray = synchronized(fontBytes) {
    fontBytes.getOrPut(resId) {
        val path = R.fontFiles[resId] ?: error("Unknown font resource $resId")
        R::class.java.classLoader.getResourceAsStream(path)?.use { it.readBytes() } ?: error("Missing $path")
    }
}

/** Android's Font(R.font.x, ...) for the desktop: the same font file, loaded from the classpath. */
internal fun resFont(
    resId: Int,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
    variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style),
): Font = androidx.compose.ui.text.platform.Font(
    identity = "${R.fontFiles[resId]}#${weight.weight}${if (style == FontStyle.Italic) "i" else ""}",
    data = bytes(resId),
    weight = weight,
    style = style,
    variationSettings = variationSettings,
)
