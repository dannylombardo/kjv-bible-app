package app.kjvbible.desktop

import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities

/** A mouse's Back button goes back, like Escape (which Compose navigation already handles). */
object MouseBack {
    fun install(window: java.awt.Window): () -> Unit {
        val listener = AWTEventListener { e ->
            if (e is MouseEvent && e.id == MouseEvent.MOUSE_PRESSED && e.button == 4 && (e.component as? java.awt.Window ?: SwingUtilities.getWindowAncestor(e.component)) === window) {
                val target = window.focusOwner ?: window
                val now = System.currentTimeMillis()
                target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_PRESSED, now, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED))
                target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_RELEASED, now, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED))
            }
        }
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.MOUSE_EVENT_MASK)
        return { Toolkit.getDefaultToolkit().removeAWTEventListener(listener) }
    }
}
