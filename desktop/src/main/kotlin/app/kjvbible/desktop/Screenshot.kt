package app.kjvbible.desktop

import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * For automated screenshots (CI and development): run with -Dkjv.shot=out.png [-Dkjv.shotDelay=ms] to save the
 * window after a delay and quit.
 */
object Screenshot {
    suspend fun maybeCapture(window: java.awt.Window) {
        val path = System.getProperty("kjv.shot") ?: return
        delay(System.getProperty("kjv.shotDelay")?.toLongOrNull() ?: 6000)
        // -Dkjv.press=ESCAPE,TAB... presses keys first (development checks of keyboard handling).
        System.getProperty("kjv.press")?.split(',')?.filter { it.isNotBlank() }?.forEach { name ->
            val code = java.awt.event.KeyEvent::class.java.getField("VK_${name.trim().uppercase()}").getInt(null)
            withContext(Dispatchers.IO) {
                Robot().apply { keyPress(code); delay(40); keyRelease(code) }
            }
            delay(1200)
        }
        withContext(Dispatchers.IO) {
            val b = window.bounds
            val img = Robot().createScreenCapture(Rectangle(b.x, b.y, b.width, b.height))
            ImageIO.write(img, "png", File(path))
        }
        exitProcess(0)
    }
}
