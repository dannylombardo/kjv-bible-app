package app.kjvbible.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File

/** A large file the app can download: a model the study assistant runs on the phone, or a voice of the audio reader. */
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

object AiModels {
    val all = listOf(
        AiModel(
            "qwen3-1.7b",
            "Standard",
            "Qwen3 1.7B. Quick on most phones from the last few years.",
            "0.9 GB",
            932L * 1024 * 1024,
            "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            "qwen3-1.7b.litertlm",
        ),
        AiModel(
            "qwen3.5-4b",
            "Large",
            "Qwen3.5 4B. Better answers, but needs a recent flagship phone with 8 GB of memory or more.",
            "2.7 GB",
            2700L * 1024 * 1024,
            "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4_gpu_composite_v0200.litertlm",
            "qwen3.5-4b.litertlm",
        ),
    )

    fun byKey(key: String?) = all.firstOrNull { it.key == key }
}

/** Downloads models with Android's DownloadManager so a large download survives leaving the app. */
class ModelStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    private val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    fun file(model: AiModel) = File(File(context.getExternalFilesDir(null) ?: context.filesDir, model.folder).apply { mkdirs() }, model.fileName)

    fun isReady(model: AiModel): Boolean {
        val f = file(model)
        return f.exists() && f.length() > model.bytes / 2 && downloadId(model) == null
    }

    var activeKey: String?
        get() = prefs.getString("active", null)
        set(v) { prefs.edit().putString("active", v).apply() }

    fun installed(): List<AiModel> = AiModels.all.filter { isReady(it) }

    private fun downloadId(model: AiModel): Long? = prefs.getLong("dl_${model.key}", -1L).takeIf { it >= 0 }

    fun start(model: AiModel, wifiOnly: Boolean) {
        cancel(model)
        val req = DownloadManager.Request(Uri.parse(model.url))
            .setTitle(if (model.folder == "models") "KJV Bible study assistant" else "KJV Bible audio")
            .setDescription("${model.name}, ${model.sizeLabel}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setAllowedOverMetered(!wifiOnly)
            .setAllowedOverRoaming(false)
            .setDestinationUri(Uri.fromFile(file(model)))
        prefs.edit().putLong("dl_${model.key}", dm.enqueue(req)).apply()
    }

    fun cancel(model: AiModel) {
        downloadId(model)?.let { dm.remove(it) }
        prefs.edit().remove("dl_${model.key}").apply()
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
        val id = downloadId(model) ?: return if (isReady(model)) State.Ready else State.None
        dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) {
                prefs.edit().remove("dl_${model.key}").apply()
                return if (isReady(model)) State.Ready else State.None
            }
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).takeIf { it > 0 } ?: model.bytes
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    prefs.edit().remove("dl_${model.key}").apply()
                    if (activeKey == null && model.folder == "models") activeKey = model.key
                    State.Ready
                }
                DownloadManager.STATUS_FAILED -> {
                    prefs.edit().remove("dl_${model.key}").apply()
                    State.Failed(
                        when (reason) {
                            DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough free space on the phone."
                            DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_CANNOT_RESUME -> "The connection dropped. Try again."
                            in 400..599 -> "The download server answered $reason. Try again later."
                            else -> "The download failed ($reason). Try again."
                        },
                    )
                }
                DownloadManager.STATUS_PAUSED -> State.Running(
                    done, total,
                    when (reason) {
                        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi"
                        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for a connection"
                        else -> "Paused, will resume"
                    },
                )
                else -> State.Running(done, total, if (status == DownloadManager.STATUS_PENDING) "Starting…" else null)
            }
        }
    }
}
