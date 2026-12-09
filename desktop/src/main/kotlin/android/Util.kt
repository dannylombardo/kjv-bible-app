@file:Suppress("unused", "PackageDirectoryMismatch")

package android.util

object Log {
    private fun out(level: String, tag: String, msg: String, t: Throwable?) {
        System.err.println("$level/$tag: $msg")
        t?.printStackTrace()
    }
    fun v(tag: String, msg: String, t: Throwable? = null): Int { out("V", tag, msg, t); return 0 }
    fun d(tag: String, msg: String, t: Throwable? = null): Int { out("D", tag, msg, t); return 0 }
    fun i(tag: String, msg: String, t: Throwable? = null): Int { out("I", tag, msg, t); return 0 }
    fun w(tag: String, msg: String, t: Throwable? = null): Int { out("W", tag, msg, t); return 0 }
    fun e(tag: String, msg: String, t: Throwable? = null): Int { out("E", tag, msg, t); return 0 }
}
