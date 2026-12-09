package app.kjvbible

import android.app.Application
import app.kjvbible.data.BibleRepository
import app.kjvbible.data.SettingsRepository
import app.kjvbible.data.UserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration

class BibleApp : Application() {
    val bible by lazy { BibleRepository(this) }
    val user by lazy { UserRepository(this) }
    val settings by lazy { SettingsRepository(this) }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = filesDir.resolve("osmdroid")
            osmdroidTileCache = cacheDir.resolve("osmdroid-tiles")
            tileFileSystemCacheMaxBytes = 300L * 1024 * 1024
        }
        appScope.launch { bible.warmUp() }
    }

    companion object {
        lateinit var instance: BibleApp
            private set
    }
}
