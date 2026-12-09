package app.kjvbible

import android.app.Application
import app.kjvbible.data.BibleRepository
import app.kjvbible.data.SettingsRepository
import app.kjvbible.data.UserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import app.kjvbible.data.LastRead
import app.kjvbible.data.ReaderSettings
import kotlinx.coroutines.flow.update
import org.osmdroid.config.Configuration

class BibleApp : Application() {
    val bible by lazy { BibleRepository(this) }
    val user by lazy { UserRepository(this) }
    val settings by lazy { SettingsRepository(this) }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Where the reader is (or should open). */
    lateinit var position: MutableStateFlow<LastRead>
        private set

    /** Reading style, updated instantly in memory and saved shortly after. */
    lateinit var reader: MutableStateFlow<ReaderSettings>
        private set

    fun updateReader(transform: (ReaderSettings) -> ReaderSettings) = reader.update(transform)

    /** A request for the reader to jump somewhere; nonce makes repeated jumps distinct. */
    data class Jump(val book: Int, val chapter: Int, val verse: Int, val nonce: Long = System.nanoTime())

    private val _jump = MutableStateFlow<Jump?>(null)
    val jump: StateFlow<Jump?> = _jump.asStateFlow()

    fun requestJump(book: Int, chapter: Int, verse: Int = 0) {
        position.value = LastRead(book, chapter, maxOf(verse, 1))
        _jump.value = Jump(book, chapter, verse)
    }

    fun consumeJump(j: Jump) {
        if (_jump.value == j) _jump.value = null
    }

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        instance = this
        installCrashRecorder()
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = filesDir.resolve("osmdroid")
            osmdroidTileCache = cacheDir.resolve("osmdroid-tiles")
            tileFileSystemCacheMaxBytes = 300L * 1024 * 1024
        }
        position = MutableStateFlow(runBlocking { settings.lastRead.first() })
        reader = MutableStateFlow(runBlocking { settings.settings.first() })
        appScope.launch {
            reader.drop(1).debounce(300).collect { s -> settings.update { s } }
        }
        appScope.launch { bible.warmUp() }
        appScope.launch {
            position.drop(1).debounce(400).collect { settings.setLastRead(it.book, it.chapter, it.verse) }
        }
    }

    /** Saves the last crash so the next launch can show it (helps diagnose problems without a cable). */
    val crashFile get() = filesDir.resolve("last_crash.txt")

    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val info = packageManager.getPackageInfo(packageName, 0)
                crashFile.writeText(
                    "KJV Bible ${info.versionName} · Android ${android.os.Build.VERSION.RELEASE} · " +
                        "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n" +
                        "Thread: ${thread.name}\n\n" + error.stackTraceToString(),
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        lateinit var instance: BibleApp
            private set
    }
}
