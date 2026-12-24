@file:Suppress("unused", "PackageDirectoryMismatch")

package android.os

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname

object Build {
    const val MANUFACTURER = "Apple"

    /** Apple's model code, such as iPhone17,1. */
    val MODEL: String by lazy {
        memScoped {
            val u = alloc<utsname>()
            uname(u.ptr)
            u.machine.toKString()
        }
    }

    object VERSION {
        /** Below every Android version check, so Android-only branches (wallpaper colors) are skipped. */
        const val SDK_INT = 0
        val RELEASE: String get() = UIDevice.currentDevice.systemVersion
    }

    object VERSION_CODES {
        const val S = 31
    }
}
