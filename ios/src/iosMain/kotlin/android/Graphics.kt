@file:Suppress("unused", "PackageDirectoryMismatch")

package android.graphics

object Color {
    /** Android's Color.parseColor for #RRGGBB and #AARRGGBB. */
    fun parseColor(s: String): Int {
        val hex = s.removePrefix("#")
        val v = hex.toLong(16)
        return when (hex.length) {
            6 -> (0xFF000000 or v).toInt()
            8 -> v.toInt()
            else -> throw IllegalArgumentException("Unknown color $s")
        }
    }
}
