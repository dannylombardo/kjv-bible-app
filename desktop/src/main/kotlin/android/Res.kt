@file:Suppress("unused", "PackageDirectoryMismatch")

package android.content.res

import java.io.FileNotFoundException
import java.io.InputStream

/** The Android app's assets folder is on the desktop classpath. */
object AssetManager {
    fun open(name: String): InputStream =
        AssetManager::class.java.classLoader.getResourceAsStream(name) ?: throw FileNotFoundException(name)
}
