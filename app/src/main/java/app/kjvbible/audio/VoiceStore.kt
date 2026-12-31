package app.kjvbible.audio

import android.content.Context
import app.kjvbible.ai.ModelStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface VoiceState {
    data object None : VoiceState
    data class Downloading(val done: Long, val total: Long, val waiting: String?) : VoiceState
    data object Unpacking : VoiceState
    data class Failed(val reason: String) : VoiceState
    data object Ready : VoiceState
}

/**
 * The voices on this phone. Each is one file, downloaded the way the assistant's models are, and then unpacked into a
 * folder of chapters. A download carries on without the app; it is unpacked when the app is next open. Used on the main thread only.
 */
class VoiceStore(context: Context) {
    private val downloads = ModelStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching: Job? = null

    /** Told when a voice can be used. */
    var onReady: (Voice) -> Unit = {}

    private val _states = MutableStateFlow<Map<Voice, VoiceState>>(
        Voice.entries.associateWith { if (folder(it).resolve(Recording.INDEX).exists()) VoiceState.Ready else VoiceState.None },
    )
    val states: StateFlow<Map<Voice, VoiceState>> = _states.asStateFlow()

    init {
        watch()
    }

    fun folder(voice: Voice) = File(downloads.file(voice.download).path.removeSuffix(".tar"))

    fun isReady(voice: Voice) = _states.value[voice] == VoiceState.Ready

    fun download(voice: Voice, wifiOnly: Boolean) {
        // The whole file is here when only unpacking it went wrong.
        if (downloads.isReady(voice.download)) return unpack(voice)
        downloads.start(voice.download, wifiOnly)
        set(voice, VoiceState.Downloading(0, voice.download.bytes, "Starting…"))
        watch()
    }

    /** Deletes a voice, or stops its download. */
    fun delete(voice: Voice) {
        downloads.cancel(voice.download)
        set(voice, VoiceState.None)
        // The list goes first: a folder without one doesn't count as a voice.
        folder(voice).resolve(Recording.INDEX).delete()
        val old = folder(voice)
        scope.launch(Dispatchers.IO) { if (!old.resolve(Recording.INDEX).exists()) wipe(old) }
    }

    private fun set(voice: Voice, state: VoiceState) {
        _states.value = _states.value + (voice to state)
    }

    /** Follows the downloads until there are none left, starting with those of an earlier visit to the app. */
    private fun watch() {
        if (watching?.isActive == true) return
        watching = scope.launch {
            do {
                for (voice in Voice.entries) {
                    if (_states.value[voice] !is VoiceState.Downloading && _states.value[voice] != VoiceState.None) continue
                    when (val s = downloads.state(voice.download)) {
                        ModelStore.State.None -> set(voice, VoiceState.None)
                        is ModelStore.State.Running -> set(voice, VoiceState.Downloading(s.done, s.total, s.waiting))
                        is ModelStore.State.Failed -> set(voice, VoiceState.Failed(s.reason))
                        ModelStore.State.Ready -> unpack(voice)
                    }
                }
                delay(700)
            } while (_states.value.values.any { it is VoiceState.Downloading })
        }
    }

    private fun unpack(voice: Voice) {
        set(voice, VoiceState.Unpacking)
        scope.launch {
            val problem = withContext(Dispatchers.IO) {
                val tar = downloads.file(voice.download)
                val folder = folder(voice)
                val part = File(folder.path + ".part")
                try {
                    wipe(part)
                    part.mkdirs()
                    tar.inputStream().use { Recording.unpack(it, part) }
                    wipe(folder)
                    if (!part.renameTo(folder)) throw IOException("Could not rename $part")
                    null
                } catch (e: BadArchive) {
                    wipe(part)
                    tar.delete()
                    "The download was damaged. Try again."
                } catch (e: IOException) {
                    wipe(part)
                    "Couldn't save the voice. Make about ${voice.download.sizeLabel} of free space, then try again."
                }
            }
            if (problem == null) {
                downloads.cancel(voice.download) // Only deletes the downloaded file, which isn't needed any more.
                set(voice, VoiceState.Ready)
                onReady(voice)
            } else {
                set(voice, VoiceState.Failed(problem))
            }
        }
    }

    private fun wipe(folder: File) {
        folder.list()?.forEach { folder.resolve(it).delete() }
        folder.delete()
    }
}
