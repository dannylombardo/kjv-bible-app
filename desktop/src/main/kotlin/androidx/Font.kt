@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.compose.ui.text.font

import app.kjvbible.R

private val fontBytes = HashMap<Int, ByteArray>()

private fun bytes(resId: Int): ByteArray = synchronized(fontBytes) {
    fontBytes.getOrPut(resId) {
        val path = R.fontFiles[resId] ?: error("Unknown font resource $resId")
        R::class.java.classLoader.getResourceAsStream(path)?.use { it.readBytes() } ?: error("Missing $path")
    }
}

/** Android's Font(R.font.x, ...) for the desktop: loads the same font file from the classpath. */
fun Font(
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
