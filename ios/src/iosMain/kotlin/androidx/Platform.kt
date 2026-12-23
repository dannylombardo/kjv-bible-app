@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/** The app object, which is the iOS Context. Provided by MainViewController. */
val LocalContext = staticCompositionLocalOf { Context() }
