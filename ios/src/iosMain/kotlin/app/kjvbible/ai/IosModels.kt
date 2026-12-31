package app.kjvbible.ai

import android.content.Context
import android.content.IosPaths
import app.kjvbible.audio.Voice
import java.io.File
import kotlin.concurrent.Volatile
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDownloadDelegateProtocol
import platform.Foundation.NSURLSessionDownloadTask
import platform.Foundation.NSURLSessionTask
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** A large file the app can download: a model the study assistant runs on this device, or a voice of the audio reader. */
data class AiModel(
    val key: String,
    val name: String,
    val summary: String,
    val sizeLabel: String,
    val bytes: Long,
    val url: String,
    val fileName: String,
    /** Voices of the audio reader are downloaded the same way, into a folder of their own. */
    val folder: String = "models",
)

// Same models as the Android app (LiteRT-LM runs the same .litertlm files on iOS).
object AiModels {
    val all = listOf(
        AiModel(
            "qwen3-1.7b",
            "Standard",
            "Qwen3 1.7B. Quick on most iPhones from the last few years.",
            "0.9 GB",
            932L * 1024 * 1024,
            "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            "qwen3-1.7b.litertlm",
        ),
        AiModel(
            "qwen3.5-4b",
            "Large",
            "Qwen3.5 4B. Better answers, but needs an iPhone or iPad with 8 GB of memory or more.",
            "2.7 GB",
            2700L * 1024 * 1024,
            "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4_gpu_composite_v0200.litertlm",
            "qwen3.5-4b.litertlm",
        ),
    )

    fun byKey(key: String?) = all.firstOrNull { it.key == key }
}

private fun downloadable(key: String?) = AiModels.byKey(key) ?: Voice.entries.map { it.download }.firstOrNull { it.key == key }

/** Downloads models with a background URL session, so a large download carries on after leaving the app. */
class ModelStore(context: Context) {
    private val prefs = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)

    private fun dir(name: String): File = File(IosPaths.dataDir, name).apply {
        if (!exists()) {
            mkdirs()
            IosPaths.skipBackup(this)
        }
    }

    fun file(model: AiModel) = File(dir(model.folder), model.fileName)

    fun isReady(model: AiModel): Boolean {
        val f = file(model)
        return f.exists() && f.length() > model.bytes / 2 && !downloading(model)
    }

    var activeKey: String?
        get() = prefs.getString("active", null)
        set(v) { prefs.edit().putString("active", v).apply() }

    fun installed(): List<AiModel> = AiModels.all.filter { isReady(it) }

    /** Remembered between launches, because iOS may finish the download while the app is closed. */
    private fun downloading(model: AiModel) = prefs.getBoolean("dl_${model.key}", false)
    private fun setDownloading(model: AiModel, on: Boolean) =
        prefs.edit().run { if (on) putBoolean("dl_${model.key}", true) else remove("dl_${model.key}") }.apply()

    fun start(model: AiModel, wifiOnly: Boolean) {
        cancel(model)
        setDownloading(model, true)
        ModelDownloads.start(model, file(model), wifiOnly)
    }

    fun cancel(model: AiModel) {
        ModelDownloads.cancel(model.key)
        setDownloading(model, false)
        file(model).delete()
    }

    fun delete(model: AiModel) {
        cancel(model)
        if (activeKey == model.key) activeKey = null
    }

    sealed interface State {
        data object None : State
        data class Running(val done: Long, val total: Long, val waiting: String?) : State
        data class Failed(val reason: String) : State
        data object Ready : State
    }

    /** Called from the UI thread, once a second while a download is showing. */
    fun state(model: AiModel): State {
        if (!downloading(model)) return if (isReady(model)) State.Ready else State.None
        ModelDownloads.connect()
        val p = ModelDownloads.progress[model.key]
        return when {
            p?.failed != null -> {
                setDownloading(model, false)
                State.Failed(p.failed)
            }
            p?.finished == true || (p == null && file(model).exists()) -> {
                setDownloading(model, false)
                if (activeKey == null && model.folder == "models") activeKey = model.key
                State.Ready
            }
            // iOS has no record of the download (for example, the app was force-quit, which stops it).
            p == null && ModelDownloads.restored -> {
                setDownloading(model, false)
                State.Failed("The download was stopped. Try again.")
            }
            else -> State.Running(p?.done ?: 0L, p?.total ?: model.bytes, if (p == null || p.done == 0L) "Starting…" else null)
        }
    }
}

/** The app's one background download session. [progress] is only touched on the main thread. */
object ModelDownloads {
    data class Progress(val done: Long, val total: Long, val finished: Boolean = false, val failed: String? = null)

    internal val progress = HashMap<String, Progress>()

    /** Whether downloads from an earlier launch have been looked up. */
    @Volatile
    internal var restored = false

    /** Given by iOS when it wakes the app to finish a download; called once everything has been handled. */
    private var wakeDone: (() -> Unit)? = null

    private fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue(), block)

    private val delegate = object : NSObject(), NSURLSessionDownloadDelegateProtocol {
        override fun URLSession(
            session: NSURLSession,
            downloadTask: NSURLSessionDownloadTask,
            didWriteData: Long,
            totalBytesWritten: Long,
            totalBytesExpectedToWrite: Long,
        ) {
            val model = downloadable(downloadTask.taskDescription) ?: return
            val total = totalBytesExpectedToWrite.takeIf { it > 0 } ?: model.bytes
            onMain { progress[model.key] = Progress(totalBytesWritten, total) }
        }

        override fun URLSession(session: NSURLSession, downloadTask: NSURLSessionDownloadTask, didFinishDownloadingToURL: NSURL) {
            val model = downloadable(downloadTask.taskDescription) ?: return
            val code = (downloadTask.response as? NSHTTPURLResponse)?.statusCode ?: 0L
            // iOS deletes the temporary file when this returns, so move it now.
            val dest = File(IosPaths.dataDir, "${model.folder}/${model.fileName}")
            val result = when {
                code !in 200L..299L -> Progress(0, model.bytes, failed = "The download server answered $code. Try again later.")
                didFinishDownloadingToURL.path?.let { File(it).renameTo(dest) } != true ->
                    Progress(0, model.bytes, failed = "Could not save the file.")
                else -> Progress(model.bytes, model.bytes, finished = true)
            }
            onMain { progress[model.key] = result }
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            val error = didCompleteWithError ?: return
            val model = downloadable(task.taskDescription) ?: return
            if (error.domain == NSURLErrorDomain && error.code == NSURLErrorCancelled) return
            val full = error.code == NO_SPACE || error.localizedDescription.contains("space", ignoreCase = true)
            val reason = if (full) "Not enough free space on this device." else "The connection dropped. Try again."
            onMain { progress[model.key] = Progress(0, model.bytes, failed = reason) }
        }

        override fun URLSessionDidFinishEventsForBackgroundURLSession(session: NSURLSession) {
            onMain {
                wakeDone?.invoke()
                wakeDone = null
            }
        }
    }

    private val session: NSURLSession by lazy {
        val config = NSURLSessionConfiguration.backgroundSessionConfigurationWithIdentifier("app.kjvbible.models").apply {
            sessionSendsLaunchEvents = true
            discretionary = false
        }
        NSURLSession.sessionWithConfiguration(config, delegate, NSOperationQueue().apply { maxConcurrentOperationCount = 1 })
    }

    private var connecting = false

    /** Picks up downloads that an earlier launch started. */
    internal fun connect() {
        if (connecting) return
        connecting = true
        session.getAllTasksWithCompletionHandler { tasks ->
            onMain {
                tasks.orEmpty().mapNotNull { it as? NSURLSessionTask }.forEach { t ->
                    val model = downloadable(t.taskDescription) ?: return@forEach
                    if (model.key !in progress) progress[model.key] = Progress(t.countOfBytesReceived, model.bytes)
                }
                restored = true
            }
        }
    }

    internal fun start(model: AiModel, dest: File, wifiOnly: Boolean) {
        connecting = true
        restored = true
        dest.parentFile?.mkdirs()
        progress[model.key] = Progress(0, model.bytes)
        val request = NSMutableURLRequest(uRL = NSURL.URLWithString(model.url)!!).apply { setAllowsCellularAccess(!wifiOnly) }
        session.downloadTaskWithRequest(request).apply {
            taskDescription = model.key
            resume()
        }
    }

    internal fun cancel(key: String) {
        progress.remove(key)
        session.getAllTasksWithCompletionHandler { tasks ->
            tasks.orEmpty().mapNotNull { it as? NSURLSessionTask }.filter { it.taskDescription == key }.forEach { it.cancel() }
        }
    }

    /** From the app delegate, when iOS wakes the app because a download finished. */
    fun handleWake(done: () -> Unit) {
        wakeDone = done
        connect()
    }

    private const val NO_SPACE = 28L // ENOSPC
}
