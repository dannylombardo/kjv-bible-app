@file:Suppress("unused", "PackageDirectoryMismatch")

package android.content.res

import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import platform.Foundation.NSBundle

/** The Android app's assets are plain files in the iOS app bundle. */
object AssetManager {
    fun open(name: String): InputStream = file(name).inputStream()

    fun file(name: String): File =
        NSBundle.mainBundle.pathForResource(name, ofType = null)?.let(::File) ?: throw FileNotFoundException("$name is missing from the app")
}
