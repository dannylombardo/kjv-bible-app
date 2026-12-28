@file:Suppress("unused", "PackageDirectoryMismatch")

package androidx.datastore.preferences

import android.content.Context
import android.content.IosPaths
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlin.properties.ReadOnlyProperty
import okio.Path.Companion.toPath

/** Android's `by preferencesDataStore(name)`, with the file in the app's data folder. */
fun preferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> {
    val store by lazy {
        PreferenceDataStoreFactory.createWithPath { "${IosPaths.dataDir.path}/datastore/$name.preferences_pb".toPath() }
    }
    return ReadOnlyProperty { _, _ -> store }
}
