// Desktop stand-ins for the small part of the Android framework that the shared app code uses.
// They keep the Android sources compiling unchanged on the desktop.
@file:Suppress("unused", "PackageDirectoryMismatch")

package android.content

import android.content.pm.PackageManager
import android.content.res.AssetManager
import java.io.File
import java.util.Properties

/** The app's folders on this computer, following each OS's convention. */
object DesktopPaths {
    val dataDir: File by lazy {
        val os = System.getProperty("os.name").lowercase()
        val home = File(System.getProperty("user.home"))
        val base = when {
            os.contains("win") -> System.getenv("APPDATA")?.let(::File) ?: File(home, "AppData/Roaming")
            os.contains("mac") -> File(home, "Library/Application Support")
            else -> System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, ".local/share")
        }
        File(base, "KJV Bible").apply { mkdirs() }
    }
    val cacheDir: File by lazy {
        val os = System.getProperty("os.name").lowercase()
        val home = File(System.getProperty("user.home"))
        val base = when {
            os.contains("win") -> System.getenv("LOCALAPPDATA")?.let { File(it, "KJV Bible/cache") } ?: File(dataDir, "cache")
            os.contains("mac") -> File(home, "Library/Caches/KJV Bible")
            else -> File(System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.cache", "kjv-bible")
        }
        base.apply { mkdirs() }
    }
}

open class Context {
    open val packageName: String get() = "app.kjvbible"
    open val filesDir: File get() = File(DesktopPaths.dataDir, "files").apply { mkdirs() }
    open val cacheDir: File get() = DesktopPaths.cacheDir
    open val packageManager: PackageManager get() = PackageManager
    open val assets: AssetManager get() = AssetManager

    private val databaseDir get() = File(DesktopPaths.dataDir, "databases").apply { mkdirs() }

    fun getDatabasePath(name: String): File = File(databaseDir, name)
    fun databaseList(): Array<String> = databaseDir.list()?.map { it }?.toTypedArray() ?: emptyArray()
    fun deleteDatabase(name: String): Boolean {
        listOf("", "-journal", "-wal", "-shm").forEach { File(databaseDir, name + it).delete() }
        return true
    }

    fun getExternalFilesDir(type: String?): File? = null

    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = SharedPreferencesImpl.get(File(DesktopPaths.dataDir, "prefs/$name.properties"))

    /** Desktop "share": copies the text to the clipboard (see [Intent]). */
    open fun startActivity(intent: Intent) {
        val text = intent.extras[Intent.EXTRA_TEXT] as? String ?: return
        android.desktop.Clipboard.copy(text)
        android.desktop.Toasts.show("Copied to the clipboard")
    }

    companion object {
        const val MODE_PRIVATE = 0
    }
}

class Intent(val action: String? = null) {
    var type: String? = null
    val extras = HashMap<String, Any?>()
    fun putExtra(key: String, value: String?): Intent = apply { extras[key] = value }
    fun getStringExtra(key: String): String? = extras[key] as? String

    companion object {
        const val ACTION_SEND = "android.intent.action.SEND"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        fun createChooser(target: Intent, title: CharSequence?): Intent = target
    }
}

class ContentValues {
    internal val values = LinkedHashMap<String, Any?>()
    fun put(key: String, value: String?) { values[key] = value }
    fun put(key: String, value: Int?) { values[key] = value }
    fun put(key: String, value: Long?) { values[key] = value }
    fun put(key: String, value: Double?) { values[key] = value }
    fun put(key: String, value: Float?) { values[key] = value }
    fun put(key: String, value: Boolean?) { values[key] = value?.let { if (it) 1 else 0 } }
    fun keySet(): Set<String> = values.keys
    fun get(key: String): Any? = values[key]
}

interface SharedPreferences {
    fun getString(key: String, defValue: String?): String?
    fun getLong(key: String, defValue: Long): Long
    fun getInt(key: String, defValue: Int): Int
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun contains(key: String): Boolean
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putLong(key: String, value: Long): Editor
        fun putInt(key: String, value: Int): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun apply()
        fun commit(): Boolean
    }
}

/** A properties file per preferences name, written on every change. */
internal class SharedPreferencesImpl private constructor(private val file: File) : SharedPreferences {
    private val props = Properties().apply { if (file.exists()) runCatching { file.inputStream().use { load(it) } } }

    override fun getString(key: String, defValue: String?) = synchronized(props) { props.getProperty(key) ?: defValue }
    override fun getLong(key: String, defValue: Long) = getString(key, null)?.toLongOrNull() ?: defValue
    override fun getInt(key: String, defValue: Int) = getString(key, null)?.toIntOrNull() ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = getString(key, null)?.toBooleanStrictOrNull() ?: defValue
    override fun contains(key: String) = synchronized(props) { props.containsKey(key) }

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        val changes = LinkedHashMap<String, String?>()
        override fun putString(key: String, value: String?) = apply { changes[key] = value }
        override fun putLong(key: String, value: Long) = apply { changes[key] = value.toString() }
        override fun putInt(key: String, value: Int) = apply { changes[key] = value.toString() }
        override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value.toString() }
        override fun remove(key: String) = apply { changes[key] = null }
        override fun apply() { commit() }
        override fun commit(): Boolean = synchronized(props) {
            changes.forEach { (k, v) -> if (v == null) props.remove(k) else props.setProperty(k, v) }
            runCatching {
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                tmp.outputStream().use { props.store(it, null) }
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            }.isSuccess
        }
    }

    companion object {
        private val cache = HashMap<String, SharedPreferencesImpl>()
        fun get(file: File) = synchronized(cache) { cache.getOrPut(file.path) { SharedPreferencesImpl(file) } }
    }
}
