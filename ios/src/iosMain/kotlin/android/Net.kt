@file:Suppress("unused", "PackageDirectoryMismatch")

package android.net

object Uri {
    private const val PLAIN = "_-!.~'()*"

    /** Like Android's Uri.encode: percent-encodes everything except letters, digits and _-!.~'()* */
    fun encode(s: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in PLAIN) append(c)
            else append('%').append((b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
        }
    }
}
