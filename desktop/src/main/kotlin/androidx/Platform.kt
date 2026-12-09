@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/** The app object, which is the desktop Context. Provided by the desktop main window. */
val LocalContext = staticCompositionLocalOf<Context> { Context() }
