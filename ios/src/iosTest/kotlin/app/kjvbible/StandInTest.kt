package app.kjvbible

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import app.kjvbible.ios.format
import app.kjvbible.ios.toSortedMap
import app.kjvbible.ios.toSortedSet
import java.io.File
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import platform.Foundation.NSTemporaryDirectory

/** The iOS versions of Android and Java calls behave like the originals. */
class StandInTest {
    @Test
    fun formatsLikeJava() {
        assertEquals("1.65", "%.2f".format(1.65f))
        assertEquals("125%", "%.0f%%".format(125f))
        assertEquals("+0.05", "%+.2f".format(0.05f))
        assertEquals("-0.03", "%+.2f".format(-0.03f))
        assertEquals("+0.00", "%+.2f".format(0f))
        assertEquals("3.3", "%.1f".format(3.26f))
        assertEquals("#00AB0F", String.format("#%06X", 0x00AB0FL))
    }

    @Test
    fun encodesLikeAndroid() {
        assertEquals("a%20b%2F%C3%A6'(x)*~", Uri.encode("a b/æ'(x)*~"))
    }

    @Test
    fun sorts() {
        assertEquals(listOf(1, 2, 3), listOf(3, 1, 2, 1).toSortedSet().toList())
        assertEquals(listOf(1, 2), mapOf(2 to "b", 1 to "a").toSortedMap().keys.toList())
    }

    @Test
    fun countsDays() {
        val day = LocalDate.ofEpochDay(20_000)
        assertEquals("2024-10-04", day.toString())
        assertEquals(20_030, day.plusDays(30).toEpochDay())
        assertEquals(day, day.plusDays(1).minusDays(1))
    }

    @Test
    fun unpacksGzip() {
        // gzip of "In the beginning"
        val zipped = GZIPPED.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val src = File(NSTemporaryDirectory(), "t.gz").apply { outputStream().use { it.write(zipped) } }
        val out = File(NSTemporaryDirectory(), "t.txt")
        GZIPInputStream(src.inputStream(), 7).use { input -> out.outputStream().use { input.copyTo(it, 5) } }
        assertEquals("In the beginning", out.readText())
        assertContentEquals("In the beginning".encodeToByteArray(), out.readBytes())
    }

    @Test
    fun databaseSupportsWhatTheAppUses() {
        val context = Context()
        context.deleteDatabase("test.db")
        fun open(version: Int) = object : SQLiteOpenHelper(context, "test.db", null, version) {
            override fun onCreate(db: SQLiteDatabase) = db.execSQL("CREATE TABLE t(id INTEGER PRIMARY KEY, name TEXT)")
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = db.execSQL("CREATE VIRTUAL TABLE f USING fts4(text)")
        }.writableDatabase

        val db = open(1)
        assertEquals(1L, db.insert("t", null, ContentValues().apply { put("name", "a") }))
        assertEquals(-1L, db.insertWithOnConflict("t", null, ContentValues().apply { put("id", 1) }, SQLiteDatabase.CONFLICT_IGNORE))
        assertEquals(1, db.update("t", ContentValues().apply { put("name", "b") }, "id=?", arrayOf("1")))
        db.beginTransaction()
        db.delete("t", null, null)
        db.endTransaction() // not marked successful, so nothing is deleted
        assertEquals("b", db.rawQuery("SELECT name FROM t WHERE id=?", arrayOf("1")).use { it.moveToFirst(); it.getString(0) })

        val upgraded = open(2)
        upgraded.execSQL("INSERT INTO f(text) VALUES (?)", arrayOf("For God so loved the world"))
        assertEquals(1, upgraded.rawQuery("SELECT docid FROM f WHERE f MATCH ?", arrayOf("lov* \"the world\"")).count)
        assertEquals(1, upgraded.rawQuery("SELECT docid FROM f WHERE f MATCH ?", arrayOf("nothing OR god")).count)
    }

    private companion object {
        const val GZIPPED = "1f8b08000000000002fff3cc5328c94855484a4dcfcccbcbcc4b070014837b5e10000000"
    }
}
