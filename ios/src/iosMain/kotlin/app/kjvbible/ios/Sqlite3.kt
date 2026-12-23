package app.kjvbible.ios

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKStringFromUtf8
import kotlinx.cinterop.value
import platform.posix.RTLD_NOW
import platform.posix.dlopen
import platform.posix.dlsym

class SqliteException(message: String) : RuntimeException(message)

/**
 * The few calls the app needs from the SQLite that comes with iOS, looked up by name while running.
 * Linking to SQLite the usual way doesn't work here: MapLibre's library contains its own copy, without
 * full-text search, and the linker would give the app that one.
 */
private object Sqlite3 {
    private val library = dlopen("/usr/lib/libsqlite3.dylib", RTLD_NOW) ?: error("iOS has no SQLite library")

    private fun <F : Function<*>> function(name: String): CPointer<CFunction<F>> =
        (dlsym(library, name) ?: error("SQLite has no $name")).reinterpret()

    val open: CPointer<CFunction<(CPointer<ByteVar>?, CPointer<COpaquePointerVar>?, Int, CPointer<ByteVar>?) -> Int>> =
        function("sqlite3_open_v2")
    val close: CPointer<CFunction<(COpaquePointer?) -> Int>> = function("sqlite3_close_v2")
    val message: CPointer<CFunction<(COpaquePointer?) -> CPointer<ByteVar>?>> = function("sqlite3_errmsg")
    val prepare: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int, CPointer<COpaquePointerVar>?, COpaquePointer?) -> Int>> =
        function("sqlite3_prepare_v2")
    val step: CPointer<CFunction<(COpaquePointer?) -> Int>> = function("sqlite3_step")
    val finalize: CPointer<CFunction<(COpaquePointer?) -> Int>> = function("sqlite3_finalize")
    val bindNull: CPointer<CFunction<(COpaquePointer?, Int) -> Int>> = function("sqlite3_bind_null")
    val bindLong: CPointer<CFunction<(COpaquePointer?, Int, Long) -> Int>> = function("sqlite3_bind_int64")
    val bindDouble: CPointer<CFunction<(COpaquePointer?, Int, Double) -> Int>> = function("sqlite3_bind_double")
    val bindText: CPointer<CFunction<(COpaquePointer?, Int, CPointer<ByteVar>?, Int, COpaquePointer?) -> Int>> =
        function("sqlite3_bind_text")
    val columnCount: CPointer<CFunction<(COpaquePointer?) -> Int>> = function("sqlite3_column_count")
    val columnType: CPointer<CFunction<(COpaquePointer?, Int) -> Int>> = function("sqlite3_column_type")
    val columnLong: CPointer<CFunction<(COpaquePointer?, Int) -> Long>> = function("sqlite3_column_int64")
    val columnDouble: CPointer<CFunction<(COpaquePointer?, Int) -> Double>> = function("sqlite3_column_double")
    val columnText: CPointer<CFunction<(COpaquePointer?, Int) -> CPointer<ByteVar>?>> = function("sqlite3_column_text")

    /** SQLITE_TRANSIENT: SQLite copies the text before the call returns. */
    val transient: COpaquePointer? = (-1L).toCPointer<ByteVar>()

    // From sqlite3.h.
    const val ROW = 100
    const val DONE = 101
    const val OPEN_READONLY = 0x1
    const val OPEN_READWRITE_CREATE = 0x2 or 0x4
    const val OPEN_FULLMUTEX = 0x10000
    const val TYPE_INTEGER = 1
    const val TYPE_FLOAT = 2
    const val TYPE_NULL = 5
}

/** An open database. The app keeps its databases open for as long as it runs. */
class SqliteConnection(path: String, readOnly: Boolean) {
    private val db: COpaquePointer?

    init {
        db = memScoped {
            val out = alloc<COpaquePointerVar>()
            val mode = if (readOnly) Sqlite3.OPEN_READONLY else Sqlite3.OPEN_READWRITE_CREATE
            val code = Sqlite3.open(path.cstr.ptr, out.ptr, mode or Sqlite3.OPEN_FULLMUTEX, null)
            if (code != 0) {
                val e = failure(out.value, code, "open $path")
                Sqlite3.close(out.value)
                throw e
            }
            out.value
        }
    }

    fun prepare(sql: String): SqliteStatement = memScoped {
        val out = alloc<COpaquePointerVar>()
        val code = Sqlite3.prepare(db, sql.cstr.ptr, -1, out.ptr, null)
        if (code != 0) throw failure(db, code, sql)
        SqliteStatement(db, out.value, sql)
    }
}

/** A compiled statement; parameters count from 1 and columns from 0, as in SQLite. */
class SqliteStatement internal constructor(
    private val db: COpaquePointer?,
    private val statement: COpaquePointer?,
    private val sql: String,
) : AutoCloseable {
    private fun check(code: Int) {
        if (code != 0) throw failure(db, code, sql)
    }

    fun bindNull(i: Int) = check(Sqlite3.bindNull(statement, i))
    fun bindLong(i: Int, value: Long) = check(Sqlite3.bindLong(statement, i, value))
    fun bindDouble(i: Int, value: Double) = check(Sqlite3.bindDouble(statement, i, value))
    fun bindText(i: Int, value: String) = memScoped {
        check(Sqlite3.bindText(statement, i, value.cstr.ptr, -1, Sqlite3.transient))
    }

    /** Moves to the next row; false when there are no more. */
    fun step(): Boolean = when (val code = Sqlite3.step(statement)) {
        Sqlite3.ROW -> true
        Sqlite3.DONE -> false
        else -> throw failure(db, code, sql)
    }

    fun getColumnCount(): Int = Sqlite3.columnCount(statement)

    /** Null, Long, Double or String. */
    fun value(i: Int): Any? = when (Sqlite3.columnType(statement, i)) {
        Sqlite3.TYPE_NULL -> null
        Sqlite3.TYPE_INTEGER -> Sqlite3.columnLong(statement, i)
        Sqlite3.TYPE_FLOAT -> Sqlite3.columnDouble(statement, i)
        else -> Sqlite3.columnText(statement, i)?.toKStringFromUtf8().orEmpty()
    }

    override fun close() {
        Sqlite3.finalize(statement)
    }
}

private fun failure(db: COpaquePointer?, code: Int, what: String) =
    SqliteException("${Sqlite3.message(db)?.toKStringFromUtf8()} (code $code): $what")
