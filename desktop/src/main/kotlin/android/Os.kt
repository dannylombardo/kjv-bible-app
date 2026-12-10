@file:Suppress("unused", "PackageDirectoryMismatch")

package android.os

object Build {
    val MANUFACTURER: String = System.getProperty("os.name") ?: "Desktop"
    val MODEL: String = System.getProperty("os.arch") ?: ""

    object VERSION {
        /** Below every Android version check, so Android-only branches (dynamic color) are skipped. */
        const val SDK_INT = 0
        val RELEASE: String = "n/a (desktop, ${System.getProperty("os.name")} ${System.getProperty("os.version")}, Java ${System.getProperty("java.version")})"
    }

    object VERSION_CODES {
        const val O = 26
        const val P = 28
        const val Q = 29
        const val R = 30
        const val S = 31
        const val TIRAMISU = 33
    }
}
