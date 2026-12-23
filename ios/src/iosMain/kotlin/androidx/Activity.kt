@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.activity.compose

import androidx.compose.runtime.Composable

/** On iOS, Back is the swipe from the screen's left edge. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    @Suppress("DEPRECATION")
    androidx.compose.ui.backhandler.BackHandler(enabled = enabled, onBack = onBack)
}
