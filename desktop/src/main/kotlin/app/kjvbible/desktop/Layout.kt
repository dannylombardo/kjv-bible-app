package app.kjvbible.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Screens that want the whole window (the maps) register here while they are shown. */
object FullWidth {
    internal val count = mutableIntStateOf(0)

    @Composable
    fun Request() {
        DisposableEffect(Unit) {
            count.intValue++
            onDispose { count.intValue-- }
        }
    }
}

/** On a wide window the app is a centered column, so lines of text stay a comfortable length. */
@Composable
fun DesktopLayout(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        val full = FullWidth.count.intValue > 0 || maxWidth <= MaxWidth
        Box(
            (if (full) Modifier.fillMaxSize() else Modifier.width(MaxWidth).fillMaxHeight()).align(Alignment.TopCenter),
        ) { content() }
    }
}

private val MaxWidth = 960.dp
