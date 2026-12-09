package app.kjvbible.ui

import androidx.savedstate.SavedState
import androidx.savedstate.read

// The shared AppRoot reads navigation arguments the Android way (Bundle.getInt etc.). On the desktop the
// arguments are a multiplatform SavedState, so these give it the same calls. They live in AppRoot's package
// so no import is needed there.
internal fun SavedState.getInt(key: String): Int = read { if (contains(key)) getInt(key) else 0 }
internal fun SavedState.getLong(key: String): Long = read { if (contains(key)) getLong(key) else 0L }
internal fun SavedState.getString(key: String): String? = read { if (contains(key)) getStringOrNull(key) else null }
