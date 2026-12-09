package app.kjvbible.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Bookmarks and highlights, stored in the app's private user database. */
class UserRepository(context: Context) {
    private val helper = object : SQLiteOpenHelper(context, "user.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE bookmarks(verse_id INTEGER PRIMARY KEY, created INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE highlights(verse_id INTEGER PRIMARY KEY, color INTEGER NOT NULL, created INTEGER NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** verse id -> created time */
    private val _bookmarks = MutableStateFlow<Map<Int, Long>>(emptyMap())
    val bookmarks: StateFlow<Map<Int, Long>> = _bookmarks.asStateFlow()

    /** verse id -> highlight color index */
    private val _highlights = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val highlights: StateFlow<Map<Int, Int>> = _highlights.asStateFlow()

    init {
        scope.launch {
            val db = helper.readableDatabase
            val b = LinkedHashMap<Int, Long>()
            db.rawQuery("SELECT verse_id,created FROM bookmarks ORDER BY created DESC", null).use { c ->
                while (c.moveToNext()) b[c.getInt(0)] = c.getLong(1)
            }
            val h = LinkedHashMap<Int, Int>()
            db.rawQuery("SELECT verse_id,color FROM highlights ORDER BY created DESC", null).use { c ->
                while (c.moveToNext()) h[c.getInt(0)] = c.getInt(1)
            }
            _bookmarks.value = b
            _highlights.value = h
        }
    }

    fun toggleBookmarks(ids: Collection<Int>) {
        val current = _bookmarks.value
        val allMarked = ids.all { it in current }
        if (allMarked) removeBookmarks(ids) else addBookmarks(ids.filter { it !in current })
    }

    fun addBookmarks(ids: Collection<Int>) {
        val now = System.currentTimeMillis()
        _bookmarks.update { old -> LinkedHashMap<Int, Long>().apply { ids.forEach { put(it, now) }; putAll(old) } }
        scope.launch {
            helper.writableDatabase.run {
                beginTransaction()
                try {
                    ids.forEach { id ->
                        insertWithOnConflict("bookmarks", null, ContentValues().apply {
                            put("verse_id", id); put("created", now)
                        }, SQLiteDatabase.CONFLICT_REPLACE)
                    }
                    setTransactionSuccessful()
                } finally {
                    endTransaction()
                }
            }
        }
    }

    fun removeBookmarks(ids: Collection<Int>) {
        _bookmarks.update { it - ids.toSet() }
        scope.launch {
            helper.writableDatabase.delete("bookmarks", "verse_id IN (${ids.joinToString(",")})", null)
        }
    }

    /** color == null removes the highlight. */
    fun setHighlight(ids: Collection<Int>, color: Int?) {
        val now = System.currentTimeMillis()
        _highlights.update { old ->
            if (color == null) old - ids.toSet()
            else LinkedHashMap<Int, Int>().apply { ids.forEach { put(it, color) }; putAll(old - ids.toSet()) }
        }
        scope.launch {
            helper.writableDatabase.run {
                beginTransaction()
                try {
                    if (color == null) {
                        delete("highlights", "verse_id IN (${ids.joinToString(",")})", null)
                    } else {
                        ids.forEach { id ->
                            insertWithOnConflict("highlights", null, ContentValues().apply {
                                put("verse_id", id); put("color", color); put("created", now)
                            }, SQLiteDatabase.CONFLICT_REPLACE)
                        }
                    }
                    setTransactionSuccessful()
                } finally {
                    endTransaction()
                }
            }
        }
    }
}
