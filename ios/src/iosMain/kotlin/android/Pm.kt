@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.content.pm

import android.content.res.AssetManager
import platform.Foundation.NSBundle

class PackageInfo(val versionName: String, val lastUpdateTime: Long)

object PackageManager {
    private fun info(key: String) = NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? String

    /** lastUpdateTime names the unpacked Bible database, so it changes with each build or new database. */
    fun getPackageInfo(packageName: String, flags: Int) = PackageInfo(
        versionName = info("CFBundleShortVersionString") ?: "?",
        lastUpdateTime = (info("CFBundleVersion")?.toLongOrNull() ?: 0L) * 1_000_000_000L + AssetManager.file("bible.dat").length(),
    )
}
