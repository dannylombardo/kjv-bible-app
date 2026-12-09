package app.kjvbible.desktop

import androidx.compose.runtime.Composable

/** The whole window is the app; the shared screens already adapt to their width. */
@Composable
fun DesktopLayout(content: @Composable () -> Unit) = content()
