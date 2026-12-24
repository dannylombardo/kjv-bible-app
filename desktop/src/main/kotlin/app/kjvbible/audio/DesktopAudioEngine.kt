package app.kjvbible.audio

import android.content.Context
import java.io.File
import java.io.IOException

/** No sound here: this build only checks that the shared code compiles. The native desktop apps have their own player. */
class AudioEngine(@Suppress("UNUSED_PARAMETER") context: Context) {
    var onPlaying: (Boolean) -> Unit = {}
    var onAdvanced: () -> Unit = {}
    var onEnded: () -> Unit = {}
    var onSkip: (Int) -> Unit = {}
    var onFailed: () -> Unit = {}
    val position: Double get() = 0.0

    fun load(track: Track, at: Double, speed: Float) = onFailed()
    fun setNext(track: Track) {}
    fun play() {}
    fun pause() {}
    fun seek(to: Double) {}
    fun setSpeed(value: Float) {}
    fun stop() {}
}

internal fun download(url: String, to: File): Boolean = throw IOException("No audio in this build: $url, ${to.name}")
