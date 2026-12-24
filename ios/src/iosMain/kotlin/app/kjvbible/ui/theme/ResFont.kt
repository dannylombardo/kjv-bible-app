package app.kjvbible.ui.theme

import android.content.res.AssetManager
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.kjvbible.R

/** One lazily read copy of each font file, shared by all its weights. */
private val fontBytes: Map<Int, Lazy<ByteArray>> = R.fontFiles.mapValues { (_, name) -> lazy { AssetManager.file(name).readBytes() } }

/** Android's Font(R.font.x, ...) for iOS: the same font file, read from the app bundle. */
internal fun resFont(
    resId: Int,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
    variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style),
): Font = androidx.compose.ui.text.platform.Font(
    identity = "${R.fontFiles[resId]}#${weight.weight}${if (style == FontStyle.Italic) "i" else ""}",
    getData = { fontBytes.getValue(resId).value },
    weight = weight,
    style = style,
    variationSettings = variationSettings,
)
