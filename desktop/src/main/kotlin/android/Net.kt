@file:Suppress("unused", "PackageDirectoryMismatch")

package android.net

import java.io.File
import java.net.URLEncoder

class Uri private constructor(private val value: String) {
    override fun toString() = value

    companion object {
        /** Like Android's Uri.encode: percent-encodes everything except letters, digits and _-!.~'()* */
        fun encode(s: String?): String? = s?.let {
            URLEncoder.encode(it, Charsets.UTF_8).replace("+", "%20").replace("%21", "!").replace("%27", "'")
                .replace("%28", "(").replace("%29", ")").replace("%7E", "~").replace("*", "*")
        }
        fun decode(s: String?): String? = s?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), Charsets.UTF_8) }
        fun parse(s: String) = Uri(s)
        fun fromFile(f: File) = Uri(f.toURI().toString())
    }
}
