@file:Suppress("unused", "PackageDirectoryMismatch")

package android.util

object Log {
    fun i(tag: String, msg: String) = println("I/$tag: $msg")
    fun w(tag: String, msg: String, t: Throwable? = null) = println("W/$tag: $msg" + (t?.let { "\n" + it.stackTraceToString() } ?: ""))
}
