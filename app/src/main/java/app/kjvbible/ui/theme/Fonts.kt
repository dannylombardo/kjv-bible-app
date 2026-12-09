@file:OptIn(ExperimentalTextApi::class)

package app.kjvbible.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.kjvbible.R

data class FontOption(val key: String, val label: String, val description: String)

object Fonts {
    private val weights = listOf(300, 400, 500, 600, 700, 800)

    private fun variable(res: Int): FontFamily = FontFamily(
        weights.map { w ->
            Font(res, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
        },
    )

    val literata = variable(R.font.literata)
    val lora = variable(R.font.lora)
    val garamond = variable(R.font.eb_garamond)
    val crimson = variable(R.font.crimson_pro)
    val nunito = variable(R.font.nunito)
    val inter = variable(R.font.inter)
    val atkinson = FontFamily(
        Font(R.font.atkinson_regular, FontWeight.Normal),
        Font(R.font.atkinson_bold, FontWeight.Bold),
    )

    val options = listOf(
        FontOption("literata", "Literata", "Designed for long reading"),
        FontOption("lora", "Lora", "Warm, calligraphic serif"),
        FontOption("garamond", "EB Garamond", "Classic book typeface"),
        FontOption("crimson", "Crimson Pro", "Elegant old-style serif"),
        FontOption("serif", "Noto Serif", "Android's system serif"),
        FontOption("inter", "Inter", "Clean modern sans"),
        FontOption("nunito", "Nunito", "Soft, rounded sans"),
        FontOption("atkinson", "Atkinson Hyperlegible", "Maximum legibility"),
        FontOption("sans", "Roboto", "Android's system sans"),
        FontOption("mono", "Monospace", "Typewriter style"),
        FontOption("cursive", "Cursive", "Handwritten feel"),
    )

    fun family(key: String): FontFamily = when (key) {
        "literata" -> literata
        "lora" -> lora
        "garamond" -> garamond
        "crimson" -> crimson
        "inter" -> inter
        "nunito" -> nunito
        "atkinson" -> atkinson
        "serif" -> FontFamily.Serif
        "sans" -> FontFamily.SansSerif
        "mono" -> FontFamily.Monospace
        "cursive" -> FontFamily.Cursive
        else -> literata
    }
}
