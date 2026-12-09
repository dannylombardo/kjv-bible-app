package app.kjvbible.ui.screens

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

internal const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
internal const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

@Composable
fun MapScreen(book: Int, chapter: Int, verse: Int, place: Int = 0) { Text("Map") }
