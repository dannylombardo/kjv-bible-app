// iOS versions of the small part of the Android framework that the shared app code uses, so the Android sources
// compile for iOS unchanged. The desktop build does the same (desktop/src/main/kotlin/android).
@file:Suppress("unused", "PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.content

import android.content.pm.PackageManager
import android.content.res.AssetManager
import java.io.File
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.numberWithBool
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController

object IosPaths {
    private fun folder(which: NSSearchPathDirectory) =
        File(NSSearchPathForDirectoriesInDomains(which, NSUserDomainMask, true).first() as String).apply { mkdirs() }

    /** Kept between updates and included in the phone's backup. */
    val dataDir: File by lazy { folder(NSApplicationSupportDirectory) }
    val cacheDir: File by lazy { folder(NSCachesDirectory) }

    /** Keeps large files that can be made or downloaded again out of iCloud backups. */
    fun skipBackup(file: File) {
        NSURL.fileURLWithPath(file.path).setResourceValue(NSNumber.numberWithBool(true), NSURLIsExcludedFromBackupKey, null)
    }
}

open class Context {
    val packageName: String get() = "app.kjvbible"
    val filesDir: File get() = File(IosPaths.dataDir, "files").apply { mkdirs() }
    val cacheDir: File get() = IosPaths.cacheDir
    val packageManager: PackageManager get() = PackageManager
    val assets: AssetManager get() = AssetManager

    private val databaseDir get() = File(IosPaths.dataDir, "databases").apply { mkdirs() }

    fun getDatabasePath(name: String): File = File(databaseDir, name)
    fun databaseList(): Array<String> = databaseDir.list() ?: emptyArray()
    fun deleteDatabase(name: String): Boolean {
        listOf("", "-journal", "-wal", "-shm").forEach { File(databaseDir, name + it).delete() }
        return true
    }

    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = UserDefaultsPreferences(name)

    /** Android's share chooser is the iOS share sheet. */
    fun startActivity(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val top = topViewController() ?: return
        @Suppress("CAST_NEVER_SUCCEEDS")
        val sheet = UIActivityViewController(activityItems = listOf(text as NSString), applicationActivities = null)
        // On iPad the sheet is a popover and must point at something: the middle of the screen's lower edge.
        sheet.popoverPresentationController?.let { p ->
            p.sourceView = top.view
            p.sourceRect = top.view.bounds.useContents { CGRectMake(size.width / 2, size.height - 80, 1.0, 1.0) }
        }
        top.presentViewController(sheet, animated = true, completion = null)
    }

    companion object {
        const val MODE_PRIVATE = 0
    }
}

/** The app's window, in whichever scene is on screen. */
internal fun appWindow(): UIWindow? {
    val scenes = UIApplication.sharedApplication.connectedScenes.mapNotNull { it as? UIWindowScene }
    val scene = scenes.firstOrNull { it.activationState == UISceneActivationStateForegroundActive } ?: scenes.firstOrNull()
    return scene?.windows?.mapNotNull { it as? UIWindow }?.let { w -> w.firstOrNull { it.isKeyWindow() } ?: w.firstOrNull() }
}

private fun topViewController(): UIViewController? {
    var top = appWindow()?.rootViewController ?: return null
    while (true) top = top.presentedViewController ?: return top
}

class Intent(val action: String? = null) {
    var type: String? = null
    private val extras = HashMap<String, String?>()
    fun putExtra(key: String, value: String?): Intent = apply { extras[key] = value }
    fun getStringExtra(key: String): String? = extras[key]

    companion object {
        const val ACTION_SEND = "android.intent.action.SEND"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        fun createChooser(target: Intent, title: CharSequence?): Intent = target
    }
}

class ContentValues {
    internal val values = LinkedHashMap<String, Any?>()
    fun put(key: String, value: String?) { values[key] = value }
    fun put(key: String, value: Int?) { values[key] = value }
    fun put(key: String, value: Long?) { values[key] = value }
}

interface SharedPreferences {
    fun getString(key: String, defValue: String?): String?
    fun getLong(key: String, defValue: Long): Long
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putLong(key: String, value: Long): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun apply()
    }
}

/** Preferences kept in the app's user defaults, with the file name as a prefix. */
private class UserDefaultsPreferences(private val file: String) : SharedPreferences {
    private val store = NSUserDefaults.standardUserDefaults
    private fun id(key: String) = "$file.$key"

    override fun getString(key: String, defValue: String?) = store.stringForKey(id(key)) ?: defValue
    override fun getLong(key: String, defValue: Long) = if (store.objectForKey(id(key)) == null) defValue else store.integerForKey(id(key))
    override fun getBoolean(key: String, defValue: Boolean) = if (store.objectForKey(id(key)) == null) defValue else store.boolForKey(id(key))

    override fun edit() = object : SharedPreferences.Editor {
        private val changes = ArrayList<() -> Unit>()
        override fun putString(key: String, value: String?) = apply { changes += { store.setObject(value, id(key)) } }
        override fun putLong(key: String, value: Long) = apply { changes += { store.setInteger(value, id(key)) } }
        override fun putBoolean(key: String, value: Boolean) = apply { changes += { store.setBool(value, id(key)) } }
        override fun remove(key: String) = apply { changes += { store.removeObjectForKey(id(key)) } }
        override fun apply() = changes.forEach { it() }
    }
}
