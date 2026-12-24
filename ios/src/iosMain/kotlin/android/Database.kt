@file:Suppress("unused", "PackageDirectoryMismatch")

package android.database

/** A query's rows. Columns the app reads as text are never null in its databases. */
interface Cursor : AutoCloseable {
    val count: Int
    fun moveToNext(): Boolean
    fun moveToFirst(): Boolean
    fun getInt(index: Int): Int
    fun getLong(index: Int): Long
    fun getDouble(index: Int): Double
    fun getString(index: Int): String
}
