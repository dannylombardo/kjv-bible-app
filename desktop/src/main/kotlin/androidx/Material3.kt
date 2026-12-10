@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package androidx.compose.material3

import android.content.Context

// Android 12+ wallpaper colors don't exist on the desktop; the shared code never calls these there
// (Build.VERSION.SDK_INT is 0), but they must exist for it to compile.
fun dynamicLightColorScheme(context: Context): ColorScheme = lightColorScheme()
fun dynamicDarkColorScheme(context: Context): ColorScheme = darkColorScheme()
