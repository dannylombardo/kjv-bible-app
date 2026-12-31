package app.kjvbible.ai

import android.content.Context
import android.content.DesktopPaths
import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** A model the study assistant can download and run on this computer. */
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

// Same models as the Android app (LiteRT-LM runs the same .litertlm files on Windows and Linux).
object AiModels {
    val all = listOf(
        AiModel(
            "qwen3-1.7b",
            "Standard",
            "Qwen3 1.7B. Quick on most computers; needs about 2 GB of free memory.",
            "0.9 GB",
            932L * 1024 * 1024,
            "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            "qwen3-1.7b.litertlm",
        ),
        AiModel(
            "qwen3.5-4b",
            "Large",
            "Qwen3.5 4B. Better answers; best with 16 GB of memory or a recent graphics card.",
            "2.7 GB",
            2700L * 1024 * 1024,
            "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4_gpu_composite_v0200.litertlm",
            "qwen3.5-4b.litertlm",
        ),
    )

    fun byKey(key: String?) = all.firstOrNull { it.key == key }
}

/** Downloads models in the background (resuming a partial download), the desktop version of Android's DownloadManager. */
class ModelStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)

    fun file(model: AiModel) = File(File(DesktopPaths.dataDir, model.folder).apply { mkdirs() }, model.fileName)
    private fun part(model: AiModel) = File(file(model).path + ".part")

    private class Job(@Volatile var done: Long, @Volatile var total: Long, val thread: Thread) {
        @Volatile var waiting: String? = "Starting…"
        @Volatile var failed: String? = null
        @Volatile var cancelled = false
    }

    private val jobs = ConcurrentHashMap<String, Job>()

    fun isReady(model: AiModel): Boolean {
        val f = file(model)
        return f.exists() && f.length() > model.bytes / 2 && jobs[model.key].let { it == null || it.failed != null }
    }

    var activeKey: String?
        get() = prefs.getString("active", null)
        set(v) { prefs.edit().putString("active", v).apply() }

    fun installed(): List<AiModel> = AiModels.all.filter { isReady(it) }

    private val client by lazy {
        HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).connectTimeout(Duration.ofSeconds(30)).build()
    }

    @Suppress("UNUSED_PARAMETER")
    fun start(model: AiModel, wifiOnly: Boolean) {
        jobs.remove(model.key)?.let { it.cancelled = true; it.thread.interrupt() }
        lateinit var job: Job
        val t = Thread({ download(model, job) }, "model-download-${model.key}").apply { isDaemon = true }
        job = Job(0, model.bytes, t)
        jobs[model.key] = job
        t.start()
    }

    private fun download(model: AiModel, job: Job) {
        val tmp = part(model)
        var attempt = 0
        while (!job.cancelled) {
            try {
                val have = if (tmp.exists()) tmp.length() else 0L
                val req = HttpRequest.newBuilder(URI(model.url)).GET()
                    .header("User-Agent", "KJV-Bible-Desktop")
                    .apply { if (have > 0) header("Range", "bytes=$have-") }
                    .build()
                val res = client.send(req, HttpResponse.BodyHandlers.ofInputStream())
                val code = res.statusCode()
                if (code !in 200..299) {
                    res.body().close()
                    if (code == 416 && have > 0) break // already complete
                    throw HttpError(code)
                }
                val resumed = code == 206
                val length = res.headers().firstValueAsLong("Content-Length").orElse(-1L)
                job.total = if (length > 0) (if (resumed) have + length else length) else model.bytes
                job.done = if (resumed) have else 0L
                job.waiting = null
                RandomAccessFile(tmp, "rw").use { out ->
                    if (!resumed) out.setLength(0)
                    out.seek(job.done)
                    res.body().use { input ->
                        val buf = ByteArray(1 shl 16)
                        while (!job.cancelled) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            job.done += n
                        }
                    }
                }
                if (job.cancelled) return
                if (job.total > 0 && job.done < job.total) throw java.io.IOException("Connection closed early")
                break
            } catch (e: HttpError) {
                job.failed = if (e.code in 400..599) "The download server answered ${e.code}. Try again later." else "The download failed (${e.code}). Try again."
                return
            } catch (e: Exception) {
                if (job.cancelled) return
                attempt++
                if (attempt > 8) {
                    job.failed = if (e is java.io.IOException && e.message?.contains("space", true) == true) "Not enough free disk space."
                    else "The connection dropped. Try again."
                    return
                }
                job.waiting = "Waiting for a connection"
                runCatching { Thread.sleep(minOf(30_000L, 2_000L * attempt)) }
            }
        }
        if (job.cancelled) return
        val f = file(model)
        f.delete()
        if (!tmp.renameTo(f)) {
            job.failed = "Could not save the model file."
            return
        }
        jobs.remove(model.key)
        if (activeKey == null && model.folder == "models") activeKey = model.key
    }

    private class HttpError(val code: Int) : Exception("HTTP $code")

    fun cancel(model: AiModel) {
        jobs.remove(model.key)?.let { it.cancelled = true; it.thread.interrupt() }
        part(model).delete()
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

    fun state(model: AiModel): State {
        val job = jobs[model.key] ?: return if (isReady(model)) State.Ready else State.None
        job.failed?.let {
            jobs.remove(model.key)
            return State.Failed(it)
        }
        return State.Running(job.done, job.total, job.waiting)
    }
}
