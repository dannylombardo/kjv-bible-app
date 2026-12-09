@file:Suppress("unused", "PackageDirectoryMismatch")

package android.app

import android.content.Context

open class Application : Context() {
    open fun onCreate() {}
}
