@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.activity.compose

import androidx.compose.runtime.Composable

/** On the desktop, Back is the Escape key or a mouse's back button; both go through Compose's back handler. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    @Suppress("DEPRECATION")
    androidx.compose.ui.backhandler.BackHandler(enabled = enabled, onBack = onBack)
}
