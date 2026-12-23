@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.database.sqlite

import android.content.ContentValues
import android.content.Context
import android.content.IosPaths
import android.database.Cursor
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_CREATE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_FULLMUTEX
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import java.io.File
import platform.Foundation.NSRecursiveLock

private inline fun <T> NSRecursiveLock.withLock(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}

/** All rows of a query, read up front (results here are small, and the shared code reads `count` first). */
private class RowsCursor(private val rows: List<Array<Any?>>) : Cursor {
    private var pos = -1
    override val count get() = rows.size
    override fun moveToNext() = ++pos < rows.size
    override fun moveToFirst(): Boolean {
        pos = 0
        return rows.isNotEmpty()
    }

    private fun v(i: Int): Any? = rows[pos][i]
    override fun getInt(index: Int) = getLong(index).toInt()
    override fun getLong(index: Int): Long = when (val x = v(index)) {
        is Number -> x.toLong()
        is String -> x.toLongOrNull() ?: x.toDoubleOrNull()?.toLong() ?: 0L
        else -> 0L
    }
    override fun getDouble(index: Int): Double = when (val x = v(index)) {
        is Number -> x.toDouble()
        is String -> x.toDoubleOrNull() ?: 0.0
        else -> 0.0
    }
    override fun getString(index: Int): String = v(index)?.toString().orEmpty()
    override fun close() {}
}

/** Android's SQLiteDatabase calls on the SQLite that androidx ships (with full-text search built in). */
class SQLiteDatabase private constructor(private val conn: SQLiteConnection) {
    /** Held for every statement, and from beginTransaction to endTransaction (Android transactions are per thread). */
    private val lock = NSRecursiveLock()
    private var committed = false

    var version: Int
        get() = rawQuery("PRAGMA user_version", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        set(v) = execSQL("PRAGMA user_version = $v")

    private fun <T> run(sql: String, args: Array<out Any?>?, block: (SQLiteStatement) -> T): T = lock.withLock {
        conn.prepare(sql).use { st ->
            args?.forEachIndexed { i, a ->
                when (a) {
                    null -> st.bindNull(i + 1)
                    is Int -> st.bindLong(i + 1, a.toLong())
                    is Long -> st.bindLong(i + 1, a)
                    is Double -> st.bindDouble(i + 1, a)
                    else -> st.bindText(i + 1, a.toString())
                }
            }
            block(st)
        }
    }

    fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor = run(sql, selectionArgs) { st ->
        val rows = ArrayList<Array<Any?>>()
        while (st.step()) {
            rows += Array(st.getColumnCount()) { i ->
                when (st.getColumnType(i)) {
                    SQLITE_DATA_NULL -> null
                    SQLITE_DATA_INTEGER -> st.getLong(i)
                    SQLITE_DATA_FLOAT -> st.getDouble(i)
                    else -> st.getText(i)
                }
            }
        }
        RowsCursor(rows)
    }

    fun execSQL(sql: String) = execSQL(sql, null)
    fun execSQL(sql: String, bindArgs: Array<out Any?>?) {
        run(sql, bindArgs) { st -> while (st.step()) { // run to the end
            }
        }
    }

    private fun number(sql: String): Long = rawQuery(sql, null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    private fun changes(sql: String, args: Array<out Any?>?): Int = lock.withLock {
        execSQL(sql, args)
        number("SELECT changes()").toInt()
    }

    /** Like Android's insert: -1 instead of an exception when the row can't be added. */
    fun insert(table: String, nullColumnHack: String?, values: ContentValues): Long =
        runCatching { insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE) }.getOrDefault(-1L)

    fun insertWithOnConflict(table: String, nullColumnHack: String?, values: ContentValues, conflictAlgorithm: Int): Long = lock.withLock {
        val keys = values.values.keys.toList()
        val verb = when (conflictAlgorithm) {
            CONFLICT_REPLACE -> "INSERT OR REPLACE"
            CONFLICT_IGNORE -> "INSERT OR IGNORE"
            else -> "INSERT"
        }
        val n = changes("$verb INTO $table(${keys.joinToString(",")}) VALUES (${keys.joinToString(",") { "?" }})", values.values.values.toTypedArray())
        if (n > 0) number("SELECT last_insert_rowid()") else -1L
    }

    fun update(table: String, values: ContentValues, whereClause: String?, whereArgs: Array<String>?): Int = changes(
        "UPDATE $table SET ${values.values.keys.joinToString(",") { "$it=?" }}" + (whereClause?.let { " WHERE $it" } ?: ""),
        (values.values.values + whereArgs.orEmpty()).toTypedArray(),
    )

    fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int =
        changes("DELETE FROM $table" + (whereClause?.let { " WHERE $it" } ?: ""), whereArgs)

    // The app never nests transactions.
    fun beginTransaction() {
        lock.lock()
        committed = false
        try {
            execSQL("BEGIN IMMEDIATE")
        } catch (e: Throwable) {
            lock.unlock()
            throw e
        }
    }

    fun setTransactionSuccessful() {
        committed = true
    }

    fun endTransaction() {
        try {
            execSQL(if (committed) "COMMIT" else "ROLLBACK")
        } finally {
            lock.unlock()
        }
    }

    companion object {
        const val OPEN_READWRITE = 0
        const val OPEN_READONLY = 1
        const val CONFLICT_NONE = 0
        const val CONFLICT_IGNORE = 4
        const val CONFLICT_REPLACE = 5

        private val driver = BundledSQLiteDriver()

        fun openDatabase(path: String, factory: Any?, flags: Int): SQLiteDatabase {
            val readOnly = flags and OPEN_READONLY != 0
            // The read-only database is the unpacked Bible, which every install can unpack again.
            if (readOnly) IosPaths.skipBackup(File(path))
            val mode = if (readOnly) SQLITE_OPEN_READONLY else SQLITE_OPEN_READWRITE or SQLITE_OPEN_CREATE
            return SQLiteDatabase(driver.open(path, mode or SQLITE_OPEN_FULLMUTEX))
        }
    }
}

abstract class SQLiteOpenHelper(private val context: Context, private val name: String, factory: Any?, private val version: Int) {
    private val lock = NSRecursiveLock()
    private var db: SQLiteDatabase? = null

    abstract fun onCreate(db: SQLiteDatabase)
    abstract fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int)

    val writableDatabase: SQLiteDatabase get() = open()
    val readableDatabase: SQLiteDatabase get() = open()

    private fun open(): SQLiteDatabase = lock.withLock {
        db ?: SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).also { d ->
            val current = d.version
            if (current != version) {
                d.beginTransaction()
                try {
                    if (current == 0) onCreate(d) else onUpgrade(d, current, version)
                    d.version = version
                    d.setTransactionSuccessful()
                } finally {
                    d.endTransaction()
                }
            }
            db = d
        }
    }
}
