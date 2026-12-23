@file:Suppress("PackageDirectoryMismatch")

package java.util

import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

class Date(val time: Long)

class Locale private constructor(internal val ns: NSLocale) {
    companion object {
        fun getDefault() = Locale(NSLocale.currentLocale)
    }
}
