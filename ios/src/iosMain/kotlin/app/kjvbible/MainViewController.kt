package app.kjvbible

import android.content.appWindow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.ThemeMode
import app.kjvbible.ui.AppRoot
import app.kjvbible.ui.theme.KjvTheme
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController

private val app by lazy { BibleApp().apply { onCreate() } }

/**
 * The whole app, hosted by iosApp/KjvBibleApp.swift, which hides the status bar when [onFullScreen] says so.
 * KJV_ROUTE opens a screen directly (used for screenshots).
 */
fun mainViewController(onFullScreen: (Boolean) -> Unit): UIViewController = ComposeUIViewController {
    val settings by app.reader.collectAsStateWithLifecycle()
    // The status bar, keyboard and share sheet follow the theme chosen in the app, not only the phone's.
    LaunchedEffect(settings.themeMode) {
        appWindow()?.overrideUserInterfaceStyle = when (settings.themeMode) {
            ThemeMode.SYSTEM -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            ThemeMode.LIGHT -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
            ThemeMode.DARK -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
        }
    }
    CompositionLocalProvider(LocalContext provides app) {
        KjvTheme(settings) {
            AppRoot(app, remember { NSProcessInfo.processInfo.environment["KJV_ROUTE"] as? String }, onFullScreen)
            CrashReport(app)
        }
    }
}

/** If the app crashed last time, shows the details once so they can be copied and sent (as on Android). */
@Composable
private fun CrashReport(app: BibleApp) {
    var report by remember { mutableStateOf(runCatching { app.crashFile.takeIf { it.exists() }?.readText() }.getOrNull()) }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val text = report ?: return
    fun dismiss() {
        app.crashFile.delete()
        report = null
    }
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text("The app closed unexpectedly last time") },
        text = {
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(text))
                dismiss()
            }) { Text("Copy details") }
        },
        dismissButton = { TextButton(onClick = { dismiss() }) { Text("Dismiss") } },
    )
}
