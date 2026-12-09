@file:Suppress("unused", "PackageDirectoryMismatch")

package android.database.sqlite

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import kotlin.concurrent.withLock

class SQLiteException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** All rows of a query, read up front (results here are small, and Android code reads `count` first). */
internal class RowsCursor(private val columns: List<String>, private val rows: List<Array<Any?>>) : Cursor {
    private var pos = -1
    override fun getCount() = rows.size
    override fun getPosition() = pos
    override fun moveToNext(): Boolean = moveToPosition(pos + 1)
    override fun moveToFirst(): Boolean = moveToPosition(0)
    override fun moveToPosition(position: Int): Boolean {
        pos = position.coerceIn(-1, rows.size)
        return pos in rows.indices
    }
    override fun getColumnCount() = columns.size
    override fun getColumnIndex(name: String) = columns.indexOfFirst { it.equals(name, ignoreCase = true) }
    override fun getColumnIndexOrThrow(name: String) = getColumnIndex(name).also { require(it >= 0) { "column '$name' does not exist" } }
    override fun getColumnName(index: Int) = columns[index]
    private fun v(i: Int): Any? = rows[pos][i]
    override fun isNull(index: Int) = v(index) == null
    override fun getInt(index: Int) = getLong(index).toInt()
    override fun getLong(index: Int): Long = when (val x = v(index)) {
        null -> 0L
        is Number -> x.toLong()
        is String -> x.toLongOrNull() ?: x.toDoubleOrNull()?.toLong() ?: 0L
        else -> 0L
    }
    override fun getShort(index: Int) = getLong(index).toInt().toShort()
    override fun getFloat(index: Int) = getDouble(index).toFloat()
    override fun getDouble(index: Int): Double = when (val x = v(index)) {
        null -> 0.0
        is Number -> x.toDouble()
        is String -> x.toDoubleOrNull() ?: 0.0
        else -> 0.0
    }
    override fun getString(index: Int): String? = when (val x = v(index)) {
        null -> null
        is ByteArray -> String(x)
        is Double -> if (x % 1.0 == 0.0 && kotlin.math.abs(x) < 1e15) x.toLong().toString() + ".0" else x.toString()
        else -> x.toString()
    }
    override fun getBlob(index: Int): ByteArray? = when (val x = v(index)) {
        null -> null
        is ByteArray -> x
        else -> x.toString().toByteArray()
    }
    override fun close() {}
}

/** Android's SQLiteDatabase API on top of the SQLite JDBC driver (the same SQLite engine). */
class SQLiteDatabase private constructor(private val conn: Connection, val path: String) {
    /** Held for every statement, and from beginTransaction to endTransaction (Android transactions are per thread). */
    private val lock = java.util.concurrent.locks.ReentrantLock()
    private var txDepth = 0
    private var txOk = true
    private var txMarked = false

    var version: Int
        get() = lock.withLock { conn.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { if (it.next()) it.getInt(1) else 0 } } }
        set(v) = lock.withLock { conn.createStatement().use { it.execute("PRAGMA user_version = $v") } }

    val isOpen get() = !conn.isClosed

    private fun bind(st: PreparedStatement, args: Array<out Any?>?) {
        args?.forEachIndexed { i, a ->
            when (a) {
                null -> st.setNull(i + 1, Types.NULL)
                is Int -> st.setInt(i + 1, a)
                is Long -> st.setLong(i + 1, a)
                is Double -> st.setDouble(i + 1, a)
                is Float -> st.setDouble(i + 1, a.toDouble())
                is ByteArray -> st.setBytes(i + 1, a)
                is Boolean -> st.setInt(i + 1, if (a) 1 else 0)
                else -> st.setString(i + 1, a.toString())
            }
        }
    }

    private fun read(rs: ResultSet): Cursor {
        val md = rs.metaData
        val n = md.columnCount
        val cols = (1..n).map { md.getColumnLabel(it) }
        val rows = ArrayList<Array<Any?>>()
        while (rs.next()) rows += Array(n) { i -> rs.getObject(i + 1) }
        return RowsCursor(cols, rows)
    }

    fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor = lock.withLock {
        try {
            conn.prepareStatement(sql).use { st ->
                bind(st, selectionArgs)
                st.executeQuery().use(::read)
            }
        } catch (e: java.sql.SQLException) {
            throw SQLiteException("${e.message} (query: $sql)", e)
        }
    }

    fun execSQL(sql: String) = execSQL(sql, null)

    fun execSQL(sql: String, bindArgs: Array<out Any?>?) {
        lock.withLock {
            try {
                conn.prepareStatement(sql).use { st -> bind(st, bindArgs); st.execute() }
            } catch (e: java.sql.SQLException) {
                throw SQLiteException("${e.message} (sql: $sql)", e)
            }
        }
    }

    private fun changes(sql: String, args: Array<out Any?>): Int = lock.withLock {
        try {
            conn.prepareStatement(sql).use { st -> bind(st, args); st.executeUpdate() }
        } catch (e: java.sql.SQLException) {
            throw SQLiteException("${e.message} (sql: $sql)", e)
        }
    }

    private fun lastRowId(): Long = lock.withLock {
        conn.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { if (it.next()) it.getLong(1) else -1L } }
    }

    fun insert(table: String, nullColumnHack: String?, values: ContentValues): Long =
        insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE)

    fun insertWithOnConflict(table: String, nullColumnHack: String?, values: ContentValues, conflictAlgorithm: Int): Long = lock.withLock {
        val keys = values.keySet().toList()
        val verb = when (conflictAlgorithm) {
            CONFLICT_REPLACE -> "INSERT OR REPLACE"
            CONFLICT_IGNORE -> "INSERT OR IGNORE"
            CONFLICT_ABORT -> "INSERT OR ABORT"
            CONFLICT_FAIL -> "INSERT OR FAIL"
            CONFLICT_ROLLBACK -> "INSERT OR ROLLBACK"
            else -> "INSERT"
        }
        val sql = if (keys.isEmpty()) "$verb INTO $table(${nullColumnHack ?: "rowid"}) VALUES (NULL)"
        else "$verb INTO $table(${keys.joinToString(",")}) VALUES (${keys.joinToString(",") { "?" }})"
        return try {
            val n = changes(sql, keys.map { values.get(it) }.toTypedArray())
            if (n > 0) lastRowId() else -1L
        } catch (e: SQLiteException) {
            if (conflictAlgorithm == CONFLICT_NONE) -1L else throw e
        }
    }

    fun update(table: String, values: ContentValues, whereClause: String?, whereArgs: Array<String>?): Int {
        val keys = values.keySet().toList()
        val sql = "UPDATE $table SET ${keys.joinToString(",") { "$it=?" }}" + (whereClause?.let { " WHERE $it" } ?: "")
        return changes(sql, (keys.map { values.get(it) } + whereArgs.orEmpty()).toTypedArray())
    }

    fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int =
        changes("DELETE FROM $table" + (whereClause?.let { " WHERE $it" } ?: ""), whereArgs.orEmpty())

    fun beginTransaction() {
        lock.lock()
        if (txDepth == 0) {
            txOk = true
            lock.withLock { conn.autoCommit = false }
        }
        txDepth++
        txMarked = false
    }

    fun setTransactionSuccessful() {
        txMarked = true
    }

    fun endTransaction() {
        if (!txMarked) txOk = false
        txMarked = false
        txDepth--
        if (txDepth == 0) {
            lock.withLock {
                try {
                    if (txOk) conn.commit() else conn.rollback()
                } finally {
                    conn.autoCommit = true
                }
            }
        }
        lock.unlock()
    }

    fun inTransaction() = txDepth > 0

    fun close() = conn.close()

    companion object {
        const val OPEN_READWRITE = 0
        const val OPEN_READONLY = 1
        const val CREATE_IF_NECESSARY = 0x10000000
        const val NO_LOCALIZED_COLLATORS = 0x10
        const val CONFLICT_NONE = 0
        const val CONFLICT_ROLLBACK = 1
        const val CONFLICT_ABORT = 2
        const val CONFLICT_FAIL = 3
        const val CONFLICT_IGNORE = 4
        const val CONFLICT_REPLACE = 5

        init {
            Class.forName("org.sqlite.JDBC")
        }

        fun openDatabase(path: String, factory: Any?, flags: Int): SQLiteDatabase {
            val config = org.sqlite.SQLiteConfig().apply {
                if (flags and OPEN_READONLY != 0) setReadOnly(true)
                setOpenMode(org.sqlite.SQLiteOpenMode.FULLMUTEX)
            }
            if (flags and OPEN_READONLY == 0) File(path).parentFile?.mkdirs()
            return SQLiteDatabase(DriverManager.getConnection("jdbc:sqlite:$path", config.toProperties()), path)
        }

        fun openOrCreateDatabase(file: File, factory: Any?) = openDatabase(file.path, factory, OPEN_READWRITE or CREATE_IF_NECESSARY)
    }
}

abstract class SQLiteOpenHelper(private val context: Context?, private val name: String?, factory: Any?, private val version: Int) {
    private var db: SQLiteDatabase? = null

    abstract fun onCreate(db: SQLiteDatabase)
    abstract fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int)
    open fun onOpen(db: SQLiteDatabase) {}
    open fun onConfigure(db: SQLiteDatabase) {}

    val databaseName get() = name

    val writableDatabase: SQLiteDatabase get() = open()
    val readableDatabase: SQLiteDatabase get() = open()

    @Synchronized
    private fun open(): SQLiteDatabase {
        db?.let { return it }
        val path = if (name == null) ":memory:" else (context ?: Context()).getDatabasePath(name).path
        val d = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE)
        onConfigure(d)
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
        onOpen(d)
        db = d
        return d
    }

    @Synchronized
    fun close() {
        db?.close()
        db = null
    }
}
