@file:Suppress("PackageDirectoryMismatch")

package android.desktop

import androidx.compose.runtime.mutableStateListOf
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

object Clipboard {
    fun copy(text: String) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
    }
}

/** Short messages shown at the bottom of the window (the desktop version of Android toasts). */
object Toasts {
    val messages = mutableStateListOf<Pair<Long, String>>()
    fun show(text: String) {
        messages += System.nanoTime() to text
    }
}
