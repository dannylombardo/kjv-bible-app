@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.datastore.preferences

import android.content.Context
import android.content.DesktopPaths
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.FileDataStore
import androidx.datastore.preferences.core.Preferences
import java.io.File
import kotlin.properties.ReadOnlyProperty

private val stores = HashMap<String, DataStore<Preferences>>()

fun preferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> = ReadOnlyProperty { _, _ ->
    synchronized(stores) { stores.getOrPut(name) { FileDataStore(File(DesktopPaths.dataDir, "datastore/$name.preferences_pb.properties")) } }
}
