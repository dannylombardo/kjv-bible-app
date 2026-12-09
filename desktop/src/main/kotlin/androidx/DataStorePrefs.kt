@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.datastore.preferences.core

import androidx.datastore.core.DataStore
import java.io.File
import java.util.Properties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

abstract class Preferences internal constructor() {
    class Key<T> internal constructor(val name: String, internal val type: Char) {
        override fun equals(other: Any?) = other is Key<*> && other.name == name
        override fun hashCode() = name.hashCode()
        override fun toString() = name
    }

    abstract operator fun <T> get(key: Key<T>): T?
    abstract operator fun <T> contains(key: Key<T>): Boolean
    abstract fun asMap(): Map<Key<*>, Any>
    fun toMutablePreferences() = MutablePreferences(LinkedHashMap(asMap()))
}

class MutablePreferences internal constructor(internal val map: MutableMap<Key<*>, Any> = LinkedHashMap()) : Preferences() {
    @Suppress("UNCHECKED_CAST")
    override fun <T> get(key: Key<T>): T? = map[key] as T?
    override fun <T> contains(key: Key<T>) = map.containsKey(key)
    override fun asMap(): Map<Key<*>, Any> = map.toMap()
    operator fun <T> set(key: Key<T>, value: T) {
        if (value == null) map.remove(key) else map[key] = value as Any
    }
    fun <T> remove(key: Key<T>): T? {
        @Suppress("UNCHECKED_CAST")
        return map.remove(key) as T?
    }
    fun clear() = map.clear()
    override fun equals(other: Any?) = other is MutablePreferences && other.map == map
    override fun hashCode() = map.hashCode()
}

fun stringPreferencesKey(name: String) = Preferences.Key<String>(name, 's')
fun intPreferencesKey(name: String) = Preferences.Key<Int>(name, 'i')
fun longPreferencesKey(name: String) = Preferences.Key<Long>(name, 'l')
fun floatPreferencesKey(name: String) = Preferences.Key<Float>(name, 'f')
fun doublePreferencesKey(name: String) = Preferences.Key<Double>(name, 'd')
fun booleanPreferencesKey(name: String) = Preferences.Key<Boolean>(name, 'b')
fun stringSetPreferencesKey(name: String) = Preferences.Key<Set<String>>(name, 'S')

fun emptyPreferences(): Preferences = MutablePreferences()

suspend fun DataStore<Preferences>.edit(transform: suspend (MutablePreferences) -> Unit): Preferences =
    updateData { it.toMutablePreferences().apply { transform(this) } }

/** Preferences kept in a properties file; each value is stored with a one-letter type prefix. */
internal class FileDataStore(private val file: File) : DataStore<Preferences> {
    private val mutex = Mutex()
    private val state = MutableStateFlow<Preferences>(load())
    override val data: Flow<Preferences> = state.asStateFlow()

    private fun load(): Preferences {
        val p = MutablePreferences()
        if (!file.exists()) return p
        val props = Properties()
        runCatching { file.inputStream().use { props.load(it) } }
        for (name in props.stringPropertyNames()) {
            val raw = props.getProperty(name)
            if (raw.length < 2 || raw[1] != ':') continue
            val v = raw.substring(2)
            when (raw[0]) {
                's' -> p.map[Preferences.Key<String>(name, 's')] = v
                'i' -> v.toIntOrNull()?.let { p.map[Preferences.Key<Int>(name, 'i')] = it }
                'l' -> v.toLongOrNull()?.let { p.map[Preferences.Key<Long>(name, 'l')] = it }
                'f' -> v.toFloatOrNull()?.let { p.map[Preferences.Key<Float>(name, 'f')] = it }
                'd' -> v.toDoubleOrNull()?.let { p.map[Preferences.Key<Double>(name, 'd')] = it }
                'b' -> p.map[Preferences.Key<Boolean>(name, 'b')] = v == "true"
                'S' -> p.map[Preferences.Key<Set<String>>(name, 'S')] = if (v.isEmpty()) emptySet<String>() else v.split('\u001f').toSet()
            }
        }
        return p
    }

    private fun save(p: Preferences) {
        val props = Properties()
        p.asMap().forEach { (k, v) ->
            val s = if (v is Set<*>) v.joinToString("\u001f") else v.toString()
            props.setProperty(k.name, "${k.type}:$s")
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { props.store(it, null) }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = mutex.withLock {
        val next = transform(state.value)
        withContext(Dispatchers.IO) { runCatching { save(next) } }
        state.value = next
        next
    }
}
