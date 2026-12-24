@file:Suppress("PackageDirectoryMismatch")

package app.kjvbible.desktop

import androidx.compose.runtime.Composable

/** The desktop map screens ask for the whole window; on iOS every screen already has it. */
object FullWidth {
    @Composable
    fun Request() = Unit
}
