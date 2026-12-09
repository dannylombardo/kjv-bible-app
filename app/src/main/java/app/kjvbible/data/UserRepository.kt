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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Bookmarks, highlights, notes and reading plans, stored in the app's private user database. */
class UserRepository(context: Context) {
    private val helper = object : SQLiteOpenHelper(context, "user.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE bookmarks(verse_id INTEGER PRIMARY KEY, created INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE highlights(verse_id INTEGER PRIMARY KEY, color INTEGER NOT NULL, created INTEGER NOT NULL)")
            createV2(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createV2(db)
        }

        private fun createV2(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE notes(id INTEGER PRIMARY KEY AUTOINCREMENT, verse_id INTEGER NOT NULL DEFAULT 0, " +
                    "verse_end INTEGER NOT NULL DEFAULT 0, title TEXT NOT NULL DEFAULT '', body TEXT NOT NULL DEFAULT '', " +
                    "created INTEGER NOT NULL, updated INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE plans(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, about TEXT NOT NULL DEFAULT '', " +
                    "start INTEGER NOT NULL, days TEXT NOT NULL, created INTEGER NOT NULL)",
            )
            db.execSQL("CREATE TABLE plan_done(plan_id INTEGER NOT NULL, day INTEGER NOT NULL, PRIMARY KEY(plan_id, day))")
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** verse id -> created time */
    private val _bookmarks = MutableStateFlow<Map<Int, Long>>(emptyMap())
    val bookmarks: StateFlow<Map<Int, Long>> = _bookmarks.asStateFlow()

    /** verse id -> highlight color index */
    private val _highlights = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val highlights: StateFlow<Map<Int, Int>> = _highlights.asStateFlow()

    /** True once notes and plans have been read from disk. */
    val loaded = MutableStateFlow(false)

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    /** All notes, most recently edited first. */
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    private val _plans = MutableStateFlow<List<ReadingPlan>>(emptyList())
    val plans: StateFlow<List<ReadingPlan>> = _plans.asStateFlow()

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
            val n = ArrayList<Note>()
            db.rawQuery("SELECT id,verse_id,verse_end,title,body,created,updated FROM notes ORDER BY updated DESC", null).use { c ->
                while (c.moveToNext()) n += Note(c.getLong(0), c.getInt(1), c.getInt(2), c.getString(3), c.getString(4), c.getLong(5), c.getLong(6))
            }
            _notes.value = n
            val done = HashMap<Long, MutableSet<Int>>()
            db.rawQuery("SELECT plan_id,day FROM plan_done", null).use { c ->
                while (c.moveToNext()) done.getOrPut(c.getLong(0)) { HashSet() } += c.getInt(1)
            }
            val p = ArrayList<ReadingPlan>()
            db.rawQuery("SELECT id,name,about,start,days FROM plans ORDER BY created", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    p += ReadingPlan(id, c.getString(1), c.getString(2), c.getLong(3), PlanCodec.decode(c.getString(4)), done[id].orEmpty())
                }
            }
            _plans.value = p
            loaded.value = true
        }
    }


    // ------------------------------------------------------------------ Notes


    /** Creates or updates a note and returns its id. An empty note is deleted. */
    private val noteLock = kotlinx.coroutines.sync.Mutex()

    /** Saves in the background, for a screen that is closing. */
    fun saveNoteLater(id: Long, verseId: Int, verseEnd: Int, title: String, body: String) {
        scope.launch { saveNote(id, verseId, verseEnd, title, body) }
    }

    suspend fun saveNote(id: Long, verseId: Int, verseEnd: Int, title: String, body: String): Long = noteLock.withLock { saveNoteLocked(id, verseId, verseEnd, title, body) }

    private suspend fun saveNoteLocked(id: Long, verseId: Int, verseEnd: Int, title: String, body: String): Long = withContext(Dispatchers.IO) {
        if (title.isBlank() && body.isBlank()) {
            if (_notes.value.any { it.id == id }) deleteNote(id)
            return@withContext id
        }
        val now = System.currentTimeMillis()
        val created = _notes.value.firstOrNull { it.id == id }?.created ?: now
        helper.writableDatabase.insertWithOnConflict("notes", null, ContentValues().apply {
            put("id", id); put("verse_id", verseId); put("verse_end", verseEnd); put("title", title.trim()); put("body", body.trimEnd())
            put("created", created); put("updated", now)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        val note = Note(id, verseId, verseEnd, title.trim(), body.trimEnd(), created, now)
        _notes.update { list -> listOf(note) + list.filter { it.id != id } }
        id
    }

    /** A fresh id for a note that hasn't been saved yet. */
    fun newNoteId(): Long = maxOf(System.currentTimeMillis(), (_notes.value.maxOfOrNull { it.id } ?: 0L) + 1)

    fun deleteNote(id: Long) {
        _notes.update { list -> list.filter { it.id != id } }
        scope.launch { helper.writableDatabase.delete("notes", "id=?", arrayOf(id.toString())) }
    }

    // ------------------------------------------------------------------ Reading plans


    suspend fun addPlan(name: String, about: String, startEpochDay: Long, days: List<List<ChapterRef>>): Long = withContext(Dispatchers.IO) {
        val id = helper.writableDatabase.insert("plans", null, ContentValues().apply {
            put("name", name); put("about", about); put("start", startEpochDay); put("days", PlanCodec.encode(days)); put("created", System.currentTimeMillis())
        })
        _plans.update { it + ReadingPlan(id, name, about, startEpochDay, days, emptySet()) }
        id
    }

    fun deletePlan(id: Long) {
        _plans.update { list -> list.filter { it.id != id } }
        scope.launch {
            helper.writableDatabase.delete("plans", "id=?", arrayOf(id.toString()))
            helper.writableDatabase.delete("plan_done", "plan_id=?", arrayOf(id.toString()))
        }
    }

    fun setDayDone(planId: Long, day: Int, done: Boolean) {
        _plans.update { list -> list.map { if (it.id == planId) it.copy(done = if (done) it.done + day else it.done - day) else it } }
        scope.launch {
            if (done) {
                helper.writableDatabase.insertWithOnConflict("plan_done", null, ContentValues().apply {
                    put("plan_id", planId); put("day", day)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            } else {
                helper.writableDatabase.delete("plan_done", "plan_id=? AND day=?", arrayOf(planId.toString(), day.toString()))
            }
        }
    }

    /** Moves the plan's schedule so that the first unread day is today. */
    fun catchUp(planId: Long) {
        val plan = _plans.value.firstOrNull { it.id == planId } ?: return
        val start = java.time.LocalDate.now().toEpochDay() - plan.nextDay
        _plans.update { list -> list.map { if (it.id == planId) it.copy(start = start) else it } }
        scope.launch {
            helper.writableDatabase.update("plans", ContentValues().apply { put("start", start) }, "id=?", arrayOf(planId.toString()))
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
